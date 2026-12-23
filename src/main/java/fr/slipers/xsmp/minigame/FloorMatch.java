package fr.slipers.xsmp.minigame;

import fr.slipers.xsmp.gui.Holo;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.block.BlockPredicate;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemAdventurePredicate;
import io.papermc.paper.datacomponent.item.Tool;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.TypedKey;
import io.papermc.paper.registry.set.RegistrySet;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.block.Block;
import org.bukkit.block.BlockType;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Spleef et TNT Run : trois sols l'un sous l'autre, en manches. Au Spleef on creuse sous les autres (et on leur lance des
 * boules de neige) ; au TNT Run chaque bloc touché disparaît. Le dernier encore debout gagne la manche.
 */
final class FloorMatch extends MiniMatch {

    /** Le double saut du TNT Run : vers le haut, et vers où l'on regarde. */
    static final double HOP_UP = 0.74;
    static final double HOP_SIDE = 0.42;
    static final int HOPS = 3;
    /** Demi-largeur de la grille d'un sol. */
    static final int S = 21;
    /** TNT Run : ticks entre le premier pas et la disparition, et répit au départ. */
    static final int FUSE = 8;
    private static final int GRACE = 30;
    /** Quand chaque sol commence à disparaître par le bord (Spleef, puis TNT Run), et en combien de temps (ticks). */
    private static final int[] MELT_AT = {50 * 20, 88 * 20, 124 * 20};
    private static final int[] MELT_AT_TNT = {75 * 20, 110 * 20, 145 * 20};
    private static final int MELT_TIME = 32 * 20;
    private static final int BREAK = 80;

    private static final class Cell {
        final int floor;
        final int x;
        final int z;
        final BlockData data;
        final BlockData under;
        final double far;
        boolean gone;
        /** Tick où il disparaît (−1 : rien de prévu). */
        int at = -1;

        Cell(int floor, Plan.Cell c, Random r) {
            this.floor = floor;
            this.x = c.x();
            this.z = c.z();
            this.data = c.data();
            this.under = c.under();
            this.far = Math.hypot(x + 0.5, z + 0.5) + r.nextDouble() * 1.6;
        }
    }

    private final List<Cell[][]> grids = new ArrayList<>();
    private final List<Cell> cells = new ArrayList<>();
    private int[] heights = {};
    private final List<Cell> marked = new ArrayList<>();
    private final Map<UUID, Vector> before = new HashMap<>();
    private final Map<UUID, Vector> moved = new HashMap<>();
    private final Random random = new Random();
    private final BossBar bar = BossBar.bossBar(net.kyori.adventure.text.Component.empty(), 1, BossBar.Color.WHITE, BossBar.Overlay.PROGRESS);
    private final boolean tnt;
    private ItemStack shovel;
    private int round;
    private int field;

    FloorMatch(MiniGames games, int id, Party party, Stage stage, Ground ground) {
        super(games, id, party, stage, ground);
        this.tnt = stage.game == Game.TNT_RUN;
        bar.color(tnt ? BossBar.Color.RED : BossBar.Color.BLUE);
        if (party.training && party.rival != null) {
            for (String n : MiniBot.names(3)) {
                MiniBot b = new MiniBot(party.rival.level(), n);
                seats.add(new Seat(b.id, n, party.rival.level().color, b));
            }
        }
    }

    // ───────────────────────────── Les sols ─────────────────────────────

    @Override
    void build() {
        Random r = new Random(5);
        heights = new int[ground.plan.floors.size()];
        for (Plan.Floor f : ground.plan.floors) {
            Cell[][] g = new Cell[S * 2 + 1][S * 2 + 1];
            int i = grids.size();
            heights[i] = f.y();
            for (Plan.Cell c : f.cells()) {
                Cell cell = new Cell(i, c, r);
                g[c.x() + S][c.z() + S] = cell;
                cells.add(cell);
            }
            grids.add(g);
        }
        restore();
    }

    /** Remet tous les sols comme neufs. */
    private void restore() {
        marked.clear();
        for (Cell c : cells) {
            c.gone = false;
            c.at = -1;
            put(c, 0, c.data);
            if (c.under != null) {
                put(c, -1, c.under);
            }
        }
    }

    private Block block(Cell c, int dy) {
        return ground.world.getBlockAt(ground.ox + c.x, heights[c.floor] + dy, ground.oz + c.z);
    }

    private void put(Cell c, int dy, BlockData d) {
        Block b = block(c, dy);
        if (!b.getBlockData().equals(d)) {
            b.setBlockData(d, false);
        }
    }

    private Cell cell(int floor, int x, int z) {
        return floor < 0 || floor >= grids.size() || Math.abs(x) > S || Math.abs(z) > S ? null : grids.get(floor)[x + S][z + S];
    }

    int floors() {
        return heights.length;
    }

    /** Ticks pendant lesquels cette case tient encore (0 : il n'y a plus rien). */
    int left(int floor, int x, int z) {
        Cell c = cell(floor, x, z);
        return c == null || c.gone ? 0 : c.at < 0 ? Integer.MAX_VALUE : Math.max(0, c.at - clock);
    }

    /** Le dessus de ce sol. */
    double top(int floor) {
        return heights[floor] + 1;
    }

    /** Le sol sur lequel (ou au-dessus duquel) on est à cette hauteur ; −1 : sous le dernier. */
    int floorAt(double y) {
        for (int i = 0; i < heights.length; i++) {
            if (y > heights[i] + 0.4) {
                return i;
            }
        }
        return -1;
    }

    /** Un bloc tient encore ici, et ne va pas disparaître. */
    boolean solid(int floor, double x, double z) {
        Cell c = cell(floor, (int) Math.floor(x), (int) Math.floor(z));
        return c != null && !c.gone && c.at < 0;
    }

    /** Quelqu'un debout ici, dans {@code t} ticks, serait-il encore porté ? (un bloc sous l'un de ses côtés suffit) */
    boolean holds(int floor, double x, double z, int t) {
        for (int i = -1; i <= 1; i += 2) {
            for (int j = -1; j <= 1; j += 2) {
                Cell c = cell(floor, (int) Math.floor(x + i * 0.22), (int) Math.floor(z + j * 0.22));
                if (c != null && !c.gone && (c.at < 0 || c.at > clock + t)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Part des blocs encore là autour de cet endroit, de 0 à 1. */
    double open(int floor, double x, double z) {
        int cx = (int) Math.floor(x);
        int cz = (int) Math.floor(z);
        int n = 0;
        for (int i = -3; i <= 3; i++) {
            for (int j = -3; j <= 3; j++) {
                Cell c = cell(floor, cx + i, cz + j);
                if (c != null && !c.gone && c.at < 0) {
                    n++;
                }
            }
        }
        return n / 49.0;
    }

    /** Part des {@code max} blocs voulus que l'on peut encore atteindre à pied d'ici (petits trous sautés), de 0 à 1. */
    double region(int floor, double x, double z, int max) {
        int n = S * 2 + 1;
        java.util.BitSet seen = new java.util.BitSet(n * n);
        java.util.ArrayDeque<Integer> todo = new java.util.ArrayDeque<>();
        int first = ((int) Math.floor(x) + S) * n + (int) Math.floor(z) + S;
        if (cell(floor, (int) Math.floor(x), (int) Math.floor(z)) == null) {
            return 0;
        }
        todo.add(first);
        seen.set(first);
        int count = 0;
        while (!todo.isEmpty() && count < max) {
            int k = todo.poll();
            int cx = k / n - S;
            int cz = k % n - S;
            count++;
            for (int d = 0; d < 4; d++) {
                int dx = d == 0 ? 1 : d == 1 ? -1 : 0;
                int dz = d == 2 ? 1 : d == 3 ? -1 : 0;
                for (int s = 1; s <= 3; s++) {
                    if (solid(floor, cx + dx * s + 0.5, cz + dz * s + 0.5)) {
                        int to = (cx + dx * s + S) * n + cz + dz * s + S;
                        if (!seen.get(to)) {
                            seen.set(to);
                            todo.add(to);
                        }
                        break;
                    }
                }
            }
        }
        return count / (double) max;
    }

    /** L'endroit solide le mieux entouré à moins de {@code r} blocs (null : aucun). */
    double[] shelter(int floor, double x, double z, double r) {
        double[] best = null;
        double top = -1;
        for (int i = (int) -r; i <= r; i++) {
            for (int j = (int) -r; j <= r; j++) {
                double cx = Math.floor(x) + i + 0.5;
                double cz = Math.floor(z) + j + 0.5;
                double d = Math.hypot(cx - x, cz - z);
                if (d > r || d < 1.2 || !solid(floor, cx, cz)) {
                    continue;
                }
                double s = open(floor, cx, cz) - Math.abs(d - 2.6) * 0.12;
                if (s > top) {
                    top = s;
                    best = new double[]{cx, cz};
                }
            }
        }
        return best;
    }

    /** Une case solide à côté de celle-ci, du côté de {@code v} (null : aucune). */
    int[] beside(int floor, int x, int z, Vector v) {
        int[] best = null;
        double top = -1e9;
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                if ((i != 0 || j != 0) && solid(floor, x + i + 0.5, z + j + 0.5)) {
                    double s = i * v.getX() * 6 + j * v.getZ() * 6 - Math.abs(i * j) * 0.4 + random.nextDouble() * 0.3;
                    if (s > top) {
                        top = s;
                        best = new int[]{x + i, z + j};
                    }
                }
            }
        }
        return best;
    }

    /** Creuse ce bloc du sol. */
    boolean dig(int floor, int x, int z) {
        Cell c = cell(floor, x, z);
        if (state != State.PLAYING || c == null || c.gone) {
            return false;
        }
        vanish(c, true);
        return true;
    }

    private void vanish(Cell c, boolean loud) {
        if (c.gone) {
            return;
        }
        c.gone = true;
        Block b = block(c, 0);
        b.setBlockData(Material.AIR.createBlockData(), false);
        if (c.under != null) {
            block(c, -1).setBlockData(Material.AIR.createBlockData(), false);
        }
        if (loud || random.nextInt(3) == 0) {
            Location at = b.getLocation().add(0.5, 0.6, 0.5);
            ground.world.spawnParticle(Particle.BLOCK, at, loud ? 10 : 5, 0.25, 0.2, 0.25, 0, c.data);
            ground.world.playSound(at, tnt ? Sound.ENTITY_ITEM_PICKUP : c.data.getSoundGroup().getBreakSound(), SoundCategory.BLOCKS, tnt ? 0.12f : 0.6f, tnt ? 0.5f : 1f);
        }
    }

    private static final BlockData WARN_TNT = Material.RED_CONCRETE.createBlockData();

    /** Ce bloc va disparaître : il change de couleur d'abord. */
    private void mark(Cell c, int delay) {
        if (c.gone || c.at >= 0) {
            return;
        }
        c.at = clock + delay;
        marked.add(c);
        block(c, 0).setBlockData(tnt ? WARN_TNT : (stage == Stage.VOLCAN ? Material.MAGMA_BLOCK : Material.BLUE_ICE).createBlockData(), false);
    }

    // ───────────────────────────── Manches ─────────────────────────────

    /** Répartis en rond ; chaque manche, tout le monde se décale d'une place. */
    @Override
    Plan.Spot spot(Seat s) {
        List<Plan.Spot> all = ground.plan.starts;
        return all.get((seats.indexOf(s) * all.size() / Math.max(1, seats.size()) + round) % all.size());
    }

    @Override
    void seated(Seat s) {
        Location at = at(spot(s));
        s.alive = !s.gone;
        s.off = 0;
        s.jumps = HOPS;
        s.dug = 0;
        if (s.bot != null) {
            s.bot.place(at, MiniBot.hand(stage.game));
            return;
        }
        Player p = player(s);
        if (p == null) {
            s.alive = false;
            return;
        }
        games.ready(p);
        freeze(p, true);
        p.teleport(at);
        kit(s, p);
        show(s, bar);
    }

    private void kit(Seat s, Player p) {
        p.getInventory().clear();
        if (tnt) {
            hops(s, p);
        } else {
            p.getInventory().setItem(0, shovel());
        }
        p.getInventory().setHeldItemSlot(0);
        games.quitItem(p);
    }

    /** Une pelle qui casse d'un coup, et seulement les blocs des sols. */
    private ItemStack shovel() {
        if (shovel == null) {
            Set<TypedKey<BlockType>> types = new LinkedHashSet<>();
            for (Cell c : cells) {
                types.add(TypedKey.create(RegistryKey.BLOCK, c.data.getMaterial().getKey()));
            }
            types.add(TypedKey.create(RegistryKey.BLOCK, Material.BLUE_ICE.getKey()));
            types.add(TypedKey.create(RegistryKey.BLOCK, Material.MAGMA_BLOCK.getKey()));
            ItemStack it = new ItemStack(Material.DIAMOND_SHOVEL);
            var meta = it.getItemMeta();
            meta.displayName(Text.mm("<!italic><#9edcff>Pelle de Spleef"));
            meta.setUnbreakable(true);
            it.setItemMeta(meta);
            it.setData(DataComponentTypes.TOOL, Tool.tool().defaultMiningSpeed(2000f).damagePerBlock(0).build());
            it.setData(DataComponentTypes.CAN_BREAK, ItemAdventurePredicate.itemAdventurePredicate(List.of(BlockPredicate.predicate().blocks(RegistrySet.keySet(RegistryKey.BLOCK, types)).build())));
            it.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay().addHiddenComponents(DataComponentTypes.CAN_BREAK, DataComponentTypes.TOOL, DataComponentTypes.UNBREAKABLE,
                    DataComponentTypes.ATTRIBUTE_MODIFIERS).build());
            shovel = it;
        }
        return shovel.clone();
    }

    private void hops(Seat s, Player p) {
        ItemStack it = s.jumps <= 0 ? null : new ItemStack(Material.FEATHER, s.jumps);
        if (it != null) {
            it.editMeta(m -> m.displayName(Text.mm("<!italic><#ff6b81>Double saut <gray>(saute en l'air)")));
        }
        p.getInventory().setItem(0, it);
        p.setAllowFlight(s.jumps > 0 && state == State.PLAYING);
    }

    @Override
    String subtitle() {
        return party.rounds > 1 ? "<gray>Manche " + (round + 1) + " / " + party.rounds : tnt ? "<gray>Ne t'arrête jamais" : "<gray>Creuse sous les autres";
    }

    @Override
    void waiting() {
        for (Seat s : seats) {
            if (s.bot != null) {
                s.bot.stayAwake();
            }
        }
    }

    @Override
    void go() {
        field = (int) seats.stream().filter(s -> s.alive).count();
        before.clear();
        moved.clear();
        if (tnt) {
            for (Seat s : seats) {
                Player p = player(s);
                if (p != null) {
                    hops(s, p);
                }
            }
        }
    }

    // ───────────────────────────── Jouer ─────────────────────────────

    Location where(Seat s) {
        if (s.bot != null) {
            return s.bot.present() ? s.bot.body().getLocation() : null;
        }
        Player p = player(s);
        return p == null ? null : p.getLocation();
    }

    /** Son mouvement au dernier tick. */
    Vector speed(Seat s) {
        return moved.getOrDefault(s.id, new Vector());
    }

    /** L'adversaire encore en jeu le plus proche, de préférence sur le même sol. */
    Seat nearest(Seat me, Location l) {
        Seat best = null;
        double top = 1e9;
        for (Seat s : seats) {
            Location o = s == me || !s.alive ? null : where(s);
            if (o != null) {
                double d = o.distance(l) + (floorAt(o.getY()) == floorAt(l.getY()) ? 0 : 60);
                if (d < top) {
                    top = d;
                    best = s;
                }
            }
        }
        return best;
    }

    @Override
    void play() {
        for (int i = marked.size() - 1; i >= 0; i--) {
            Cell c = marked.get(i);
            if (c.gone || clock >= c.at) {
                marked.remove(i);
                vanish(c, false);
            }
        }
        melt();
        for (Seat s : seats) {
            Location l = s.alive ? where(s) : null;
            if (l == null) {
                continue;
            }
            Vector v = l.toVector();
            Vector old = before.put(s.id, v);
            moved.put(s.id, old == null || old.distanceSquared(v) > 4 ? new Vector() : v.clone().subtract(old));
            if (tnt && clock > GRACE) {
                trample(l);
            }
            if (s.bot == null) {
                recharge(s);
            }
        }
        for (Seat s : seats) {
            if (s.alive && s.bot != null) {
                s.bot.tick(this, s);
            }
        }
        fallen();
        if (state == State.PLAYING) {
            check();
        }
    }

    /** Les sols s'en vont par le bord, de haut en bas, pour que ça finisse toujours. */
    private void melt() {
        if (clock % 4 != 0) {
            return;
        }
        int[] when = tnt ? MELT_AT_TNT : MELT_AT;
        for (int i = 0; i < Math.min(when.length, heights.length); i++) {
            int t = clock - when[i];
            if (t < 0 || t > MELT_TIME + 40) {
                continue;
            }
            double left = (FloorMaps.R + 1.6) * (1 - t / (double) MELT_TIME);
            for (Cell c : cells) {
                if (c.floor == i && !c.gone && c.at < 0 && c.far > left) {
                    mark(c, 24 + random.nextInt(8));
                }
            }
            if (t == 0) {
                for (Player p : players()) {
                    p.playSound(p, Sound.BLOCK_GLASS_BREAK, 0.6f, 0.5f);
                    p.sendActionBar(Text.mm(Holo.tech("<#ffb35c>" + (i == 0 ? "Le sol du haut " : i == heights.length - 1 ? "Le dernier sol " : "Le sol suivant ") + (tnt ? "s'effondre" : "fond") + " par le bord !")));
                }
            }
        }
    }

    /** TNT Run : les blocs qui le portent vont disparaître. */
    private void trample(Location l) {
        int f = floorAt(l.getY());
        if (f < 0 || l.getY() - top(f) > 0.2) {
            return;
        }
        double x = l.getX() - ground.ox;
        double z = l.getZ() - ground.oz;
        Cell under = cell(f, (int) Math.floor(x), (int) Math.floor(z));
        if (under != null && !under.gone) {
            mark(under, FUSE);
            return;
        }
        // Posé sur un bord : ce sont les blocs sous ses côtés qui le portent
        for (int i = -1; i <= 1; i += 2) {
            for (int j = -1; j <= 1; j += 2) {
                Cell c = cell(f, (int) Math.floor(x + i * 0.3), (int) Math.floor(z + j * 0.3));
                if (c != null) {
                    mark(c, FUSE);
                }
            }
        }
    }

    /** Un double saut se recharge en touchant le sol. */
    private void recharge(Seat s) {
        Player p = player(s);
        if (tnt && p != null && s.jumps > 0 && !p.getAllowFlight() && clock > s.jumpAt + 6) {
            p.setAllowFlight(true);
        }
    }

    /** Le joueur vient d'appuyer deux fois sur Saut. */
    void hop(Seat s, Player p) {
        if (!tnt || state != State.PLAYING || !s.alive || s.jumps <= 0 || clock < s.jumpAt + 6) {
            return;
        }
        s.jumps--;
        s.jumpAt = clock;
        Vector d = p.getLocation().getDirection().setY(0);
        d = d.lengthSquared() < 1e-4 ? new Vector() : d.normalize().multiply(HOP_SIDE);
        p.setVelocity(d.setY(HOP_UP));
        p.setFallDistance(0);
        hopEffect(p.getLocation());
        hops(s, p);
        p.setAllowFlight(false);
    }

    void hopEffect(Location at) {
        at.getWorld().spawnParticle(Particle.CLOUD, at, 10, 0.25, 0.05, 0.25, 0.03);
        at.getWorld().playSound(at, Sound.ENTITY_BREEZE_JUMP, SoundCategory.PLAYERS, 0.7f, 1.3f);
    }

    /** Un joueur creuse ce bloc du monde. */
    boolean broke(Player p, Block b) {
        Seat s = seat(p.getUniqueId());
        int f = -1;
        for (int i = 0; i < heights.length; i++) {
            if (heights[i] == b.getY()) {
                f = i;
            }
        }
        if (tnt || s == null || !s.alive || f < 0 || !dig(f, b.getX() - ground.ox, b.getZ() - ground.oz)) {
            return false;
        }
        if (++s.dug % 2 == 0) {
            ItemStack balls = p.getInventory().getItem(1);
            int n = balls == null ? 0 : balls.getAmount();
            if (n < 16) {
                ItemStack it = new ItemStack(Material.SNOWBALL, n + 1);
                it.editMeta(m -> m.displayName(Text.mm("<!italic><#9edcff>Boule de neige <gray>(casse le sol, pousse les autres)")));
                p.getInventory().setItem(1, it);
            }
        }
        return true;
    }

    /** Une boule de neige arrive : elle casse le sol ou pousse celui qu'elle touche. */
    void snowball(Entity ball, Block hit, Entity target) {
        if (state != State.PLAYING || tnt) {
            return;
        }
        if (hit != null) {
            for (int i = 0; i < heights.length; i++) {
                if (heights[i] == hit.getY()) {
                    dig(i, hit.getX() - ground.ox, hit.getZ() - ground.oz);
                }
            }
        }
        if (target != null) {
            Seat s = seats.stream().filter(o -> o.alive && (o.bot != null ? o.bot.body() == target : o.id.equals(target.getUniqueId()))).findFirst().orElse(null);
            Vector v = ball.getVelocity().setY(0);
            if (s != null && v.lengthSquared() > 1e-4) {
                Vector push = v.normalize().multiply(0.46).setY(0.26);
                target.setVelocity(target.getVelocity().multiply(0.4).add(push));
                target.getWorld().playSound(target.getLocation(), Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, SoundCategory.PLAYERS, 0.5f, 1.4f);
            }
        }
    }

    // ───────────────────────────── Éliminations ─────────────────────────────

    /** Ceux qui sont tombés, du plus bas au plus haut : à égalité, le plus haut a tenu plus longtemps. */
    private void fallen() {
        List<Seat> out = new ArrayList<>();
        for (Seat s : seats) {
            if (!s.alive) {
                continue;
            }
            Location l = where(s);
            if (l == null) {
                out.add(s);
                continue;
            }
            int f = floorAt(l.getY());
            double far = Math.hypot(l.getX() - ground.ox, l.getZ() - ground.oz);
            Entity e = s.bot != null ? s.bot.body() : player(s);
            boolean lost = f < 0 && l.getY() < heights[heights.length - 1] - 3 || far > FloorMaps.R + 6;
            // Posé sur le décor : ça ne compte pas
            boolean beside = e != null && e.isOnGround() && far > FloorMaps.R + 1.6;
            s.off = beside ? s.off + 1 : 0;
            if (s.off == 12 && s.bot == null) {
                Player p = player(s);
                if (p != null) {
                    p.sendActionBar(Text.mm(Holo.tech("<#ff6b81>Reviens sur le sol !")));
                }
            }
            if (lost || s.off > 40 || l.getY() < ground.plan.low) {
                out.add(s);
            }
        }
        out.sort(Comparator.comparingDouble(s -> {
            Location l = where(s);
            return l == null ? -1000 : l.getY();
        }));
        for (Seat s : out) {
            eliminate(s);
        }
    }

    private int alive() {
        return (int) seats.stream().filter(s -> s.alive).count();
    }

    private void eliminate(Seat s) {
        int place = alive();
        s.alive = false;
        s.last = place;
        Location l = where(s);
        if (l != null) {
            ground.world.spawnParticle(stage == Stage.VOLCAN ? Particle.LAVA : Particle.CLOUD, l.clone().add(0, 1, 0), 16, 0.3, 0.5, 0.3, 0.05);
        }
        if (s.bot != null) {
            s.bot.remove();
        }
        for (Player p : players()) {
            boolean me = p.getUniqueId().equals(s.id);
            if (!me) {
                p.playSound(p, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.35f, 1.7f);
            }
        }
        if (place > 1) {
            chat("<dark_gray>▸</dark_gray> " + s.colored() + " <gray>est tombé" + (place > 2 ? " <dark_gray>·</dark_gray> <gray>encore <white>" + (place - 1) : ""));
        }
        Player p = player(s);
        if (p != null && place > 1) {
            watch(p, at(ground.plan.view));
            title(p, "<#ff6b81>Éliminé", "<gray>" + place + "e sur " + field, 50, 1400, 300);
            p.playSound(p, Sound.ENTITY_PLAYER_HURT, 0.7f, 0.8f);
        }
    }

    private void check() {
        int left = alive();
        boolean human = seats.stream().anyMatch(s -> s.alive && s.bot == null);
        if (left > 1 && human) {
            return;
        }
        // Plus que des bots : au plus haut placé d'abord
        if (left > 1) {
            List<Seat> rest = new ArrayList<>(seats.stream().filter(s -> s.alive).toList());
            java.util.Collections.shuffle(rest, random);
            for (int i = 0; i < rest.size() - 1; i++) {
                rest.get(i).last = rest.size() - i;
                rest.get(i).alive = false;
            }
        }
        seats.stream().filter(s -> s.alive).forEach(s -> s.last = 1);
        Seat winner = null;
        for (Seat s : seats) {
            if (s.gone && s.last == 0) {
                continue;
            }
            s.points += Math.max(0, field - s.last) + (s.last == 1 ? 1 : 0);
            if (s.last == 1) {
                s.wins++;
                winner = s;
            }
        }
        round++;
        boolean over = round >= party.rounds || humans() == 0 || !party.training && seats.stream().filter(s -> !s.gone).count() < 2 || decided();
        for (Seat s : seats) {
            Player p = player(s);
            if (p != null) {
                p.setAllowFlight(p.getGameMode() == org.bukkit.GameMode.SPECTATOR);
            }
        }
        if (over) {
            rank();
            finale();
            end();
            return;
        }
        to(State.PAUSE);
        for (Seat s : seats) {
            Player p = player(s);
            if (p != null) {
                title(p, winner == null ? "<white>Égalité" : winner == s ? "<#8dffb0>Manche gagnée !" : winner.colored(), winner == s || winner == null ? table() : "<gray>gagne la manche", 50, 2400, 300);
                p.playSound(p, winner == s ? Sound.ENTITY_PLAYER_LEVELUP : Sound.BLOCK_NOTE_BLOCK_BELL, 0.7f, 1.2f);
            }
        }
    }

    /** Plus personne ne peut rattraper le premier. */
    private boolean decided() {
        List<Seat> all = new ArrayList<>(seats);
        all.sort(ORDER);
        int left = party.rounds - round;
        return all.size() > 1 && all.get(0).points > all.get(1).points + left * all.size();
    }

    private String table() {
        List<Seat> all = new ArrayList<>(seats);
        all.sort(ORDER);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(3, all.size()); i++) {
            b.append(i == 0 ? "" : " <dark_gray>·</dark_gray> ").append(all.get(i).colored()).append(" <white>").append(all.get(i).points);
        }
        return b.toString();
    }

    /** Au plus de points ; à égalité, plus de manches gagnées, puis la dernière manche. */
    private static final Comparator<Seat> ORDER = Comparator.comparing((Seat s) -> s.gone).thenComparing(s -> -s.points).thenComparing(s -> -s.wins).thenComparing(s -> s.last);

    private void rank() {
        List<Seat> all = new ArrayList<>(seats);
        all.sort(ORDER);
        for (int i = 0; i < all.size(); i++) {
            all.get(i).place = i + 1;
        }
    }

    private void finale() {
        for (Seat s : seats) {
            Player p = player(s);
            if (p == null) {
                continue;
            }
            boolean won = s.place == 1;
            title(p, won ? "<#8dffb0>Victoire !" : "<white>" + s.place + "e sur " + seats.size(), party.rounds > 1 ? table() : won ? "<gray>Dernier debout" : "<gray>Gagné par " + winnerName(), 80, 3400, 400);
            p.playSound(p, won ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.BLOCK_BEACON_DEACTIVATE, 0.8f, won ? 1f : 1.3f);
        }
        if (!tnt) {
            return;
        }
        marked.forEach(c -> c.at = Integer.MAX_VALUE); // le sol du gagnant ne se dérobe plus
    }

    private String winnerName() {
        return seats.stream().filter(s -> s.place == 1).findFirst().map(Seat::colored).orElse("?");
    }

    @Override
    void pause() {
        if (age == BREAK - 30) {
            restore();
        }
        if (age >= BREAK) {
            for (Seat s : seats) {
                s.last = 0;
                if (!s.gone) {
                    seated(s);
                }
            }
            start(3);
        }
    }

    @Override
    void after() {
        // Le gagnant ne retombe pas pendant les résultats
        if (age % 6 == 0) {
            for (Seat s : seats) {
                Location l = s.place == 1 ? where(s) : null;
                if (l != null && age < 60) {
                    ground.world.spawnParticle(Particle.FIREWORK, l.clone().add(0, 2.2, 0), 14, 0.5, 0.4, 0.5, 0.08);
                }
                Player p = player(s);
                if (p != null && p.getGameMode() != org.bukkit.GameMode.SPECTATOR && p.getLocation().getY() < heights[heights.length - 1] - 3) {
                    watch(p, at(ground.plan.view));
                }
            }
        }
    }

    // ───────────────────────────── Affichage ─────────────────────────────

    @Override
    void bars() {
        if (state == State.LOADING) {
            return;
        }
        StringBuilder b = new StringBuilder("<" + stage.game.color + ">" + stage.game.label);
        if (party.rounds > 1) {
            b.append(" <dark_gray>·</dark_gray> <gray>Manche <white>").append(Math.min(party.rounds, round + (state == State.PLAYING || state == State.COUNTDOWN ? 1 : 0))).append("</white>/").append(party.rounds);
        }
        if (state == State.PLAYING) {
            b.append(" <dark_gray>·</dark_gray> <gray>En jeu <white>").append(alive()).append(" <dark_gray>·</dark_gray> <white>").append(clock / 1200).append(":").append(String.format("%02d", clock / 20 % 60));
        }
        bar.name(Text.mm(Holo.tech(b.toString())));
        bar.progress(state == State.PLAYING ? Math.max(0, Math.min(1, alive() / (float) Math.max(1, field))) : 1);
    }

    @Override
    void left(Seat s) {
        if (s.alive && state == State.PLAYING) {
            s.last = alive();
        }
        s.alive = false;
        boolean alone = humans() == 0 || !party.training && seats.stream().filter(o -> !o.gone).count() < 2;
        if (alone && state != State.OVER && inside()) {
            if (humans() == 0) {
                games.abort(this);
            } else if (state != State.PLAYING) { // en jeu, check() s'en charge
                round = party.rounds;
                seats.stream().filter(o -> !o.gone).forEach(o -> o.points++);
                rank();
                finale();
                end();
            }
        }
    }

    @Override
    Outcome outcome(Seat me, int coins, String origin) {
        List<Seat> all = new ArrayList<>(seats);
        all.sort(Comparator.comparingInt(s -> s.place));
        List<Outcome.Row> rows = new ArrayList<>();
        for (Seat s : all) {
            rows.add(new Outcome.Row(s.id, s.name, s.color, s.bot != null, party.rounds > 1 ? s.points + " pts" : s.place == 1 ? "Gagné" : "", s.place));
        }
        return new Outcome(stage.game, stage, party.training, party.rival, party.rounds, rows, me.place, null, coins, origin, System.currentTimeMillis());
    }

    @Override
    void clear() {
        for (Seat s : seats) {
            if (s.bot != null) {
                s.bot.remove();
            }
        }
        fr.slipers.xsmp.util.BossBars.hideEverywhere(bar);
        restore();
    }

    /** Pour les tests : la partie, telle qu'elle est. */
    int round() {
        return round;
    }
}
