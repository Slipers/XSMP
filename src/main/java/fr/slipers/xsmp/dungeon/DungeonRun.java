package fr.slipers.xsmp.dungeon;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.boss.Arpenteur;
import fr.slipers.xsmp.boss.Bolt;
import fr.slipers.xsmp.boss.Creature;
import fr.slipers.xsmp.boss.Fx;
import fr.slipers.xsmp.cosmetic.Cosmetics;
import fr.slipers.xsmp.rig.Ease;
import fr.slipers.xsmp.rig.Rig;
import fr.slipers.xsmp.util.BossBars;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.EntityEffect;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Un donjon en cours : son lieu, ses joueurs, ses manches. On entre, le chef touche l'autel, puis salle après salle : des
 * manches de créatures, un bonus à choisir, la porte s'ouvre ; au bout, l'Arpenteur Spectral, puis la salle du trésor. On
 * n'y meurt pas : à zéro cœur on est K.O. (un allié peut relever, sinon on revient à la manche suivante).
 */
public final class DungeonRun implements DungeonMob.Arena {

    public enum State { BUILDING, LOBBY, WAVE, BREAK, WALK, BOSS, TREASURE, ENDED }

    /** {@code rounds} : 5, 10, 15, ou 0 pour un donjon sans fin. */
    public record Settings(Lair lair, int rounds, Difficulty difficulty, Loadout loadout) {
        public boolean endless() {
            return rounds <= 0;
        }

        public String roundsLabel() {
            return endless() ? "Sans fin" : rounds + " manches";
        }
    }

    /** Ce qu'a un joueur le temps de ce donjon. */
    static final class Fighter {
        final UUID id;
        final String name;
        boolean down;
        /** Parti (déconnecté) : il a un moment pour revenir. */
        int away;
        int revives;
        final Map<Blessing, Integer> blessings = new EnumMap<>(Blessing.class);
        int kills;
        int downs;
        double dealt;
        int hits;
        int coins;
        boolean opened;
        Cards cards;
        Location fell;
        TextDisplay mark;
        double lifted;
        int shield;
        long staff;
        long nova;
        long heal;

        Fighter(UUID id, String name) {
            this.id = id;
            this.name = name;
        }

        int level(Blessing b) {
            return blessings.getOrDefault(b, 0);
        }

        Player player() {
            return away > 0 ? null : Bukkit.getPlayer(id);
        }
    }

    private enum Twist {
        NONE(""), HORDE("Horde"), ELITE("Élites");

        final String label;

        Twist(String label) {
            this.label = label;
        }
    }

    static final int Y = 64;
    /** Pas encore ouvert au bout de ce temps : on abandonne. */
    private static final int STUCK = 45 * 20;
    private static final NamespacedKey BONUS = new NamespacedKey("xsmp", "donjon_bonus");
    /** Temps pour choisir un bonus. */
    private static final int CHOOSE = 15 * 20;
    private static final int REVIVE = 60;
    private static final int GRACE = 90 * 20;

    private final XSMPPlugin plugin;
    private final Dungeons dungeons;
    final Settings settings;
    final Lair lair;
    final World world;
    private final int ox;
    UUID leader;
    private Blueprint plan;
    /** Ses tronçons : combien, et combien sont déjà là. */
    private int tiles;
    private int loaded;
    final Map<UUID, Fighter> fighters = new LinkedHashMap<>();
    private State state = State.BUILDING;
    private int room;
    private int round;
    private int ticks;
    private int timer;
    private int started;
    private int fightTicks;
    private boolean won;
    private final Map<Integer, List<Rig>> shown = new HashMap<>();
    private final Rig[] gates = new Rig[5];
    private final double[] gateOpen = new double[5];
    private final boolean[] gateWant = new boolean[5];
    private final Set<Entity> entities = new HashSet<>();
    private final List<Creature> creatures = new ArrayList<>();
    final Map<UUID, UUID> lastHit = new HashMap<>();
    private final List<Bolt> bolts = new ArrayList<>();
    private final List<Orb> orbs = new ArrayList<>();
    private final List<Beast> queue = new ArrayList<>();
    private final Map<Beast, Integer> eliteQueue = new EnumMap<>(Beast.class);
    private int nextSpawn;
    private int waveSize;
    private Twist twist = Twist.NONE;
    private Arpenteur boss;
    private Interaction altar;
    private Interaction chest;
    private TextDisplay altarText;
    private double lid;
    private boolean lidWant;
    private int chestAt = -1;
    private final BossBar bar;

    DungeonRun(Dungeons dungeons, XSMPPlugin plugin, World world, int ox, Settings settings, UUID leader) {
        this.dungeons = dungeons;
        this.plugin = plugin;
        this.world = world;
        this.ox = ox;
        this.settings = settings;
        this.lair = settings.lair();
        this.leader = leader;
        this.bar = BossBar.bossBar(Text.mm(lair.colored()), 1f, switch (lair) {
            case CARRIERE -> BossBar.Color.PURPLE;
            case CRYPTE -> BossBar.Color.BLUE;
            case FONDERIE -> BossBar.Color.YELLOW;
            case CITADELLE -> BossBar.Color.GREEN;
        }, BossBar.Overlay.PROGRESS);
    }

    public State state() {
        return state;
    }

    /** Pas encore lancé : on peut y entrer. */
    boolean waits() {
        return state == State.BUILDING || state == State.LOBBY;
    }

    public Settings settings() {
        return settings;
    }

    public int round() {
        return round;
    }

    int ox() {
        return ox;
    }

    /** Un tronçon de plus à attendre. */
    void expect() {
        tiles++;
    }

    void arrived() {
        loaded++;
    }

    /** Ce qui est prêt du donjon, de 0 à 1. */
    double progress() {
        return state != State.BUILDING ? 1 : loaded / (double) Math.max(1, tiles);
    }

    /** Les tronçons autour de l'entrée : ce que son jeu doit avoir reçu avant qu'un joueur y ouvre les yeux. */
    long[] doorstep() {
        long[] all = new long[24];
        for (int i = 0; i < all.length; i++) {
            all[i] = Chunk.getChunkKey((ox >> 4) - 3 + i % 6, i / 6 - 1);
        }
        return all;
    }

    /** Le lieu est là, peint par le monde : ses portes, les décors de l'entrée et l'autel. */
    void ready(Blueprint plan) {
        this.plan = plan;
        for (Blueprint.Gate g : plan.gates) {
            gates[g.room()] = rig(lair.prop("porte"), loc(0.5, 0, g.z() + 0.5), 0, 1);
        }
        show(Architect.ENTRANCE);
        altar();
        to(State.LOBBY);
    }

    Location loc(double x, double y, double z) {
        return new Location(world, ox + x, Y + y, z);
    }

    private Location loc(double[] at) {
        return loc(at[0], at[1], at[2]);
    }

    /** L'entrée, face à l'autel. */
    Location entrance(int i) {
        return new Location(world, ox + 0.5 + (i % 3 - 1) * 1.5, Y, 3.5 + i / 3 * 1.3, 0, 0);
    }

    private Blueprint.Room here() {
        return plan.rooms.get(room);
    }

    // ───────────────────────────── Terrain des créatures ─────────────────────────────

    @Override
    public Location center() {
        Blueprint.Room r = here();
        return loc(r.cx(), 0, r.cz());
    }

    @Override
    public double radius() {
        return here().radius() + 4;
    }

    @Override
    public List<Player> fighters() {
        List<Player> list = new ArrayList<>();
        for (Fighter f : fighters.values()) {
            Player p = f.down || dungeons.arriving(f.id) ? null : f.player();
            if (p != null && p.getWorld() == world && !p.isDead()) {
                list.add(p);
            }
        }
        return list;
    }

    @Override
    public Collection<? extends Player> viewers() {
        List<Player> list = new ArrayList<>();
        for (Fighter f : fighters.values()) {
            Player p = f.player();
            if (p != null && !dungeons.arriving(f.id)) {
                list.add(p);
            }
        }
        return list;
    }

    @Override
    public void tag(Entity e) {
        entities.add(e);
        e.addScoreboardTag(Dungeons.TAG);
    }

    @Override
    public boolean ally(Entity e) {
        return entities.contains(e);
    }

    @Override
    public Location spot(double min, double max) {
        List<double[]> list = new ArrayList<>();
        Blueprint.Room r = here();
        for (double[] s : r.spots()) {
            double d = Math.hypot(s[0] - r.cx(), s[2] - r.cz());
            if (d >= min && d <= max) {
                list.add(s);
            }
        }
        return list.isEmpty() ? center() : loc(list.get(ThreadLocalRandom.current().nextInt(list.size())));
    }

    /** Où faire apparaître une créature : pas sur un joueur, ni à l'autre bout de la salle. */
    private Location spawnSpot() {
        List<Player> targets = fighters();
        List<double[]> good = new ArrayList<>();
        List<double[]> ok = new ArrayList<>();
        for (double[] s : here().spots()) {
            double near = 99;
            Location l = loc(s);
            for (Player p : targets) {
                near = Math.min(near, p.getLocation().distance(l));
            }
            if (near >= 7 && near <= 20) {
                good.add(s);
            } else if (near >= 5) {
                ok.add(s);
            }
        }
        List<double[]> from = !good.isEmpty() ? good : !ok.isEmpty() ? ok : here().spots();
        return from.isEmpty() ? center() : loc(from.get(ThreadLocalRandom.current().nextInt(from.size())));
    }

    @Override
    public void shoot(Bolt bolt) {
        bolts.add(bolt);
    }

    @Override
    public boolean raise(Beast beast, Location at) {
        if (alive() >= cap() + 3) {
            return false;
        }
        Block feet = at.getBlock();
        spawn(beast, null, feet.isPassable() && !feet.getRelative(0, -1, 0).isPassable() ? at : spawnSpot());
        return true;
    }

    /** Le boss appelle des renforts. */
    @Override
    public void minions(Location near, int perCall) {
        int n = 2 + fighters().size();
        for (int i = 0; i < n; i++) {
            Beast b = beasts().get(i % 3 == 2 ? 1 : 0);
            spawn(b, null, spot(5, 15));
        }
    }

    // ───────────────────────────── Tour de jeu ─────────────────────────────

    void tick() {
        ticks++;
        if (state == State.BUILDING) {
            if (ticks > STUCK) {
                dungeons.cancel(this);
            }
            return;
        }
        if (state == State.ENDED) {
            return;
        }
        creaturesTick();
        bolts.removeIf(b -> !b.tick());
        orbs.removeIf(o -> !o.tick());
        decor();
        people();
        if (state == State.ENDED) {
            return;
        }
        timer++;
        switch (state) {
            case LOBBY -> lobby();
            case WAVE -> wave();
            case BREAK -> pause();
            case WALK -> walk();
            case BOSS -> bossTick();
            case TREASURE -> treasure();
            default -> {
            }
        }
        if (ticks % 5 == 0) {
            bar();
        }
    }

    private void to(State s) {
        state = s;
        timer = 0;
    }

    private void people() {
        for (Fighter f : List.copyOf(fighters.values())) {
            if (f.away > 0) {
                if (++f.away > GRACE) {
                    dungeons.drop(f.id, this);
                }
                continue;
            }
            Player p = Bukkit.getPlayer(f.id);
            if (p == null || dungeons.arriving(f.id)) {
                continue;
            }
            if (f.shield > 0) {
                f.shield--;
            }
            if (f.cards != null) {
                f.cards.tick();
                if (f.cards.done()) {
                    f.cards = null;
                }
            }
            if (f.down) {
                fallen(f, p);
            }
            if (ticks % 10 == 0) {
                bounds(f, p);
            }
        }
        if (fighters.isEmpty()) {
            if (!dungeons.awaits(this)) {
                end();
            }
        } else if (!fighters.containsKey(leader)) {
            leader = fighters.keySet().iterator().next();
        }
    }

    /** Personne ne sort des salles ouvertes : ni tombé dans le vide, ni passé à travers un mur en spectateur. */
    private void bounds(Fighter f, Player p) {
        if (p.getWorld() != world) {
            return;
        }
        Location l = p.getLocation();
        Blueprint.Room r = here();
        double x = l.getX() - ox;
        double y = l.getY() - Y;
        int from = state == State.WALK || state == State.LOBBY ? plan.rooms.get(Math.max(0, room - 1)).z0() : r.z0() - 3;
        boolean next = state == State.WALK || state == State.TREASURE && room < Architect.TREASURE;
        int to = next ? plan.rooms.get(Math.min(plan.rooms.size() - 1, room + 1)).z1() + 1 : r.z1() + 3;
        if (y < -8 || y > 34 || Math.abs(x) > 28 || l.getZ() < from - 2 || l.getZ() > to + 2) {
            p.setFallDistance(0);
            p.teleport(f.down ? center().add(0, 3, 0) : safe());
        }
    }

    /** Un point sûr de la salle : près d'un joueur debout, sinon au milieu. */
    private Location safe() {
        if (state == State.LOBBY) {
            return entrance(0);
        }
        List<double[]> spots = here().spots();
        Location c = center();
        double[] best = null;
        double bd = 1e9;
        for (double[] s : spots) {
            double d = loc(s).distanceSquared(c);
            if (d < bd) {
                bd = d;
                best = s;
            }
        }
        return best == null ? c : loc(best);
    }

    // ───────────────────────────── Entrée ─────────────────────────────

    private void altar() {
        altar = world.spawn(loc(0.5, 0, 10.5), Interaction.class, i -> {
            i.setInteractionWidth(2.2f);
            i.setInteractionHeight(2.8f);
            i.setPersistent(false);
            tag(i);
        });
        altarText = world.spawn(loc(0.5, 3.55, 10.5), TextDisplay.class, t -> {
            t.setPersistent(false);
            t.setBillboard(Display.Billboard.VERTICAL);
            t.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            t.setShadowed(true);
            t.setLineWidth(400);
            t.setBrightness(new Display.Brightness(15, 15));
            t.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(0.8f, 0.8f, 0.8f), new Quaternionf()));
            tag(t);
        });
        altarLabel();
    }

    private void altarLabel() {
        if (altarText != null && altarText.isValid()) {
            altarText.text(Text.mm("<" + lair.color + "><bold>" + lair.label + "</bold>\n<gray>" + settings.roundsLabel() + " · " + settings.difficulty().colored()
                    + "\n<white>Touche l'autel pour commencer"));
        }
    }

    private void lobby() {
        if (timer % 20 == 0) {
            world.spawnParticle(lair.particle, loc(0.5, 2.3, 10.5), 6, 0.4, 0.4, 0.4, 0.02);
        }
    }

    /** Un clic sur l'autel. Le chef lance ; les autres aussi, s'il tarde trop. */
    void altarClick(Player p) {
        if (state != State.LOBBY) {
            return;
        }
        Fighter chief = fighters.get(leader);
        if (!p.getUniqueId().equals(leader) && chief != null && chief.player() != null && timer < 45 * 20) {
            p.sendActionBar(Text.mm("<gray>C'est à <white>" + Text.escape(chief.name) + "</white> de lancer le donjon."));
            return;
        }
        if (fighters.keySet().stream().anyMatch(dungeons::arriving)) {
            p.sendActionBar(Text.mm("<gray>Encore quelques secondes : un joueur arrive."));
            return;
        }
        begin();
    }

    void begin() {
        if (state != State.LOBBY) {
            return;
        }
        started = ticks;
        hideSeals();
        if (altar != null) {
            altar.remove();
        }
        if (altarText != null) {
            altarText.remove();
        }
        world.playSound(loc(0.5, 1, 10.5), Sound.BLOCK_BEACON_ACTIVATE, 1.5f, 0.8f);
        world.playSound(loc(0.5, 1, 10.5), Sound.BLOCK_TRIAL_SPAWNER_OMINOUS_ACTIVATE, 1.2f, 1f);
        world.spawnParticle(Particle.END_ROD, loc(0.5, 2.3, 10.5), 60, 0.2, 0.3, 0.2, 0.18);
        dungeons.started(this);
        advance();
    }

    // ───────────────────────────── Salles et portes ─────────────────────────────

    private Rig rig(String model, Location at, float yaw, float scale) {
        Rig r = new Rig(model, at, yaw, scale, d -> {
            d.setViewRange(1.3f);
            d.setBrightness(new Display.Brightness(11, 0));
            tag(d);
        });
        return r;
    }

    private void show(int i) {
        if (i < 0 || i >= plan.rooms.size() || shown.containsKey(i)) {
            return;
        }
        List<Rig> list = new ArrayList<>();
        for (Blueprint.Prop p : plan.props) {
            if (p.room() == i) {
                Rig r = rig(p.model(), loc(p.x(), p.y(), p.z()), p.yaw(), p.scale());
                boolean hangs = p.model().startsWith("lustre");
                for (ItemDisplay d : r.displays()) {
                    // Hors de l'écran, le jeu ne le dessine pas (un lustre pend sous son point : il est toujours gardé)
                    d.setDisplayWidth(hangs ? 0 : 7 * p.scale());
                    d.setDisplayHeight(hangs ? 0 : 10 * p.scale());
                }
                list.add(r);
            }
        }
        shown.put(i, list);
        for (Seal s : seals) {
            if ((int) s.at[4] == i) {
                showSeal(s);
            }
        }
    }

    private void hide(int i) {
        List<Rig> list = shown.remove(i);
        if (list != null) {
            list.forEach(Rig::remove);
        }
        for (Seal s : seals) {
            if ((int) s.at[4] == i && s.rig != null) {
                s.rig.remove();
                s.box.remove();
                s.rig = null;
                if (!s.lit && !settings.endless()) {
                    for (Player p : viewers()) {
                        if (plugin.doom().seeks(p.getUniqueId(), lair)) {
                            Text.send(p, "<prefix><gray>Un sceau de Doom est resté derrière toi, dans l'autre salle.");
                        }
                    }
                }
            }
        }
    }

    // ───────────────────────────── Sceaux de Doom ─────────────────────────────

    /** Un sceau caché contre un mur ({@code at} : x, y, z, orientation, salle). */
    private static final class Seal {
        final double[] at;
        Rig rig;
        Interaction box;
        boolean lit;

        Seal(double[] at) {
            this.at = at;
        }
    }

    private static final Color SEALED = Color.fromRGB(0x55605c);
    /** Vide : personne ici ne cherche la relique de ce lieu. */
    private final List<Seal> seals = new ArrayList<>();

    /** Un sceau par grande salle, si quelqu'un cherche la relique de ce lieu et que le donjon est assez dur. */
    private void hideSeals() {
        if (settings.difficulty().ordinal() < Difficulty.DIFFICILE.ordinal() || fighters.keySet().stream().noneMatch(id -> plugin.doom().seeks(id, lair))) {
            return;
        }
        for (int r = Architect.NAVE; r <= Architect.BRIDGES; r++) {
            int in = r;
            List<double[]> spots = plan.seals.stream().filter(s -> (int) s[4] == in).toList();
            if (!spots.isEmpty()) {
                seals.add(new Seal(spots.get(ThreadLocalRandom.current().nextInt(spots.size()))));
            }
        }
        if (seals.size() < 3) {
            seals.clear();
            return;
        }
        for (Player p : viewers()) {
            if (plugin.doom().seeks(p.getUniqueId(), lair)) {
                Text.send(p, "<prefix><#3dff8e>Tu sens sa présence.</#3dff8e> <gray>Trois sceaux de Doom sont cachés ici, un par grande salle.");
            }
        }
    }

    private void showSeal(Seal s) {
        Location l = loc(s.at);
        s.rig = rig("rune_doom", l, (float) s.at[3], 1);
        s.rig.tint(s.lit ? null : SEALED);
        for (ItemDisplay d : s.rig.displays()) {
            d.setBrightness(new Display.Brightness(s.lit ? 15 : 7, 0));
        }
        s.box = world.spawn(l.clone().subtract(0, 0.65, 0), Interaction.class, i -> {
            i.setInteractionWidth(1.3f);
            i.setInteractionHeight(1.3f);
            i.setPersistent(false);
            tag(i);
        });
    }

    /** Une lueur à qui passe tout près. */
    private void seals() {
        for (Seal s : seals) {
            if (s.rig == null || s.lit) {
                continue;
            }
            Location l = loc(s.at);
            for (Player p : fighters()) {
                double d = p.getLocation().distance(l);
                if (d < 9) {
                    p.spawnParticle(Particle.DUST, l, d < 5 ? 3 : 1, 0.35, 0.35, 0.35, 0, Fx.dust(0x3dff8e, 0.8));
                    if (ticks % 40 == 0) {
                        p.playSound(l, Sound.BLOCK_RESPAWN_ANCHOR_AMBIENT, 0.6f, 1.5f);
                    }
                }
            }
        }
    }

    boolean sealClick(Player p, Entity e) {
        for (Seal s : seals) {
            if (!e.equals(s.box)) {
                continue;
            }
            if (!s.lit) {
                s.lit = true;
                s.rig.tint(null);
                for (ItemDisplay d : s.rig.displays()) {
                    d.setBrightness(new Display.Brightness(15, 15));
                }
                Location l = loc(s.at);
                world.playSound(l, Sound.BLOCK_RESPAWN_ANCHOR_SET_SPAWN, 1.2f, 0.7f);
                world.playSound(l, Sound.BLOCK_TRIAL_SPAWNER_OMINOUS_ACTIVATE, 1f, 1.2f);
                world.spawnParticle(Particle.DUST, l, 40, 0.5, 0.5, 0.5, 0, Fx.dust(0x3dff8e, 1.3));
                long n = seals.stream().filter(o -> o.lit).count();
                title("", n < 3 ? "<#3dff8e>Sceau de Doom <white>" + n + "</white> / 3" : "<#3dff8e>Les trois sceaux sont levés · <white>sa relique t'attend au bout", 150, 2200, 500);
            }
            return true;
        }
        return false;
    }

    /** Les trois sceaux sont levés : le coffre rend la relique du lieu. */
    boolean unsealed() {
        return seals.size() == 3 && seals.stream().allMatch(s -> s.lit);
    }

    private void open(int gate) {
        gateWant[gate] = true;
        Location at = loc(0.5, 2, plan.gates.get(gate).z() + 0.5);
        world.playSound(at, Sound.BLOCK_IRON_DOOR_OPEN, 1.6f, 0.5f);
        world.playSound(at, Sound.BLOCK_CHAIN_PLACE, 2f, 0.6f);
        world.playSound(at, Sound.BLOCK_PISTON_CONTRACT, 1.4f, 0.5f);
    }

    private void close(int gate) {
        gateWant[gate] = false;
        barrier(gate, true);
        Location at = loc(0.5, 2, plan.gates.get(gate).z() + 0.5);
        world.playSound(at, Sound.BLOCK_IRON_DOOR_CLOSE, 1.6f, 0.5f);
        world.playSound(at, Sound.BLOCK_ANVIL_LAND, 0.7f, 0.5f);
    }

    private void barrier(int gate, boolean on) {
        BlockData d = on ? Material.BARRIER.createBlockData() : Material.AIR.createBlockData();
        int z = plan.gates.get(gate).z();
        for (int x = -Architect.DOOR_W; x <= Architect.DOOR_W; x++) {
            for (int y = 0; y < Architect.DOOR_H; y++) {
                world.getBlockAt(ox + x, Y + y, z).setBlockData(d, false);
            }
        }
    }

    /** Ce qui bouge tout seul : portes, cœur de l'autel, portails, couvercle du coffre. */
    private void decor() {
        for (int i = 0; i < gates.length; i++) {
            double want = gateWant[i] ? 1 : 0;
            if (gates[i] == null || gateOpen[i] == want) {
                continue;
            }
            double before = gateOpen[i];
            gateOpen[i] = Ease.clamp(gateOpen[i] + (want > gateOpen[i] ? 1 / 36.0 : -1 / 9.0), 0, 1);
            if (before < 0.6 && gateOpen[i] >= 0.6) {
                barrier(i, false);
            }
            if (ticks % 2 == 0 || gateOpen[i] == want) {
                double k = gateOpen[i] * gateOpen[i] * (3 - 2 * gateOpen[i]);
                gates[i].frame(0, p -> p.move("gate", 0, 96 * k, 0).rot("wheel", 0, 0, 540 * k));
            }
        }
        if (ticks % 10 == 0) {
            seals();
        }
        if (ticks % 2 != 0) {
            return;
        }
        double t = ticks / 20.0;
        for (List<Rig> list : shown.values()) {
            for (Rig r : list) {
                switch (r.name()) {
                    case "portail" -> r.frame(r.yaw(), p -> p.rot("ring_a", 0, 0, t * 40).rot("ring_b", 0, 0, -t * 65).size("veil", 0.96 + 0.05 * Math.sin(t * 2.2)));
                    case "coffre" -> {
                        if (lid != (lidWant ? 1 : 0)) {
                            lid = Ease.clamp(lid + (lidWant ? 0.07 : -0.07), 0, 1);
                            double k = Ease.key(lid, 0, 0, 0.8, 1.08, 1, 1);
                            r.frame(r.yaw(), p -> p.rot("lid", 105 * k, 0, 0));
                        }
                    }
                    default -> {
                        if (r.name().startsWith("autel_")) {
                            r.frame(r.yaw(), p -> p.rot("core", 0, t * 50, 0).move("core", 0, Math.sin(t * 1.7) * 1.3, 0));
                        }
                    }
                }
            }
        }
        if (ticks % 40 == 0) {
            ambience();
        }
    }

    private void ambience() {
        for (Player p : viewers()) {
            if (ThreadLocalRandom.current().nextInt(4) == 0) {
                p.playSound(p.getLocation().add(ThreadLocalRandom.current().nextInt(-8, 9), 3, ThreadLocalRandom.current().nextInt(-8, 9)), lair.ambience, 0.6f, 0.7f + ThreadLocalRandom.current().nextFloat() * 0.5f);
            }
            p.spawnParticle(lair.particle, p.getLocation().add(0, 2.5, 0), 5, 7, 2.5, 7, 0.01);
        }
    }

    /** La porte de la salle s'ouvre : on avance. */
    private void advance() {
        show(room + 1);
        open(room);
        to(State.WALK);
        title("", "<" + lair.color + ">La porte s'ouvre", 200, 1300, 400);
    }

    private void walk() {
        double z = plan.gates.get(room).z();
        if (timer % 12 == 0 && gateOpen[room] > 0.5) {
            // Un fil de lumière montre le chemin
            for (Player p : fighters()) {
                if (p.getZ() < z + 1) {
                    Vector from = p.getLocation().add(0, 0.3, 0).toVector();
                    Vector to = loc(0.5, 1.5, z + 3).toVector();
                    Vector d = to.clone().subtract(from);
                    double len = d.length();
                    for (double k = 1.5; k < Math.min(len, 12); k += 0.8) {
                        Vector v = from.clone().add(d.clone().multiply(k / len));
                        p.spawnParticle(Particle.DUST, v.getX(), v.getY(), v.getZ(), 1, 0, 0, 0, 0, Fx.dust(lair.rgbInt(), 0.8));
                    }
                }
            }
        }
        List<Player> up = fighters();
        if (up.isEmpty()) {
            return;
        }
        long in = up.stream().filter(p -> p.getZ() > z + 2.6).count();
        if (in > 0 && lateAt < 0) {
            lateAt = timer;
        }
        if (in == up.size() || lateAt >= 0 && timer - lateAt > 12 * 20 || timer > 60 * 20) {
            lateAt = -1;
            for (Player p : up) {
                if (p.getZ() <= z + 2.6) {
                    p.teleport(at(loc(0.5, 0, z + 4.5), 0));
                }
            }
            close(room);
            hide(room);
            room++;
            if (settings.loadout().lent() && room > Architect.NAVE && room <= Architect.BOSS) {
                upgrade();
            }
            to(State.BREAK);
            pauseFor = 50;
            if (room == Architect.BOSS) {
                title("", lair == Lair.CITADELLE ? "<#3dff8e>Quelqu'un est assis sur le trône…" : "<#7fe9ff>Quelque chose t'attend ici…", 300, 1500, 500);
                pauseFor = 70;
            }
        }
    }

    private int lateAt = -1;
    private int pauseFor;

    private static Location at(Location l, float yaw) {
        l.setYaw(yaw);
        l.setPitch(0);
        return l;
    }

    /** Le palier de l'équipement prêté (0 : celui du départ, ou son propre équipement). */
    private int tier;

    private void upgrade() {
        tier = Math.min(3, (settings.endless() ? (round / 5) * 3 : 0) + room - Architect.NAVE);
        for (Player p : viewers()) {
            settings.loadout().give(p, tier);
            p.playSound(p, Sound.BLOCK_SMITHING_TABLE_USE, 1f, 1.1f);
            Text.send(p, "<prefix><gray>Ton équipement s'améliore <white>(palier " + (tier + 1) + ")");
        }
    }

    // ───────────────────────────── Manches ─────────────────────────────

    /** La salle où se joue cette manche. */
    private int roomFor(int r) {
        int[] perRoom = settings.endless() || settings.rounds() <= 5 ? new int[]{2, 1, 1, 1} : settings.rounds() <= 10 ? new int[]{3, 3, 3, 1} : new int[]{5, 5, 4, 1};
        int i = settings.endless() ? (r - 1) % 5 : r - 1;
        for (int k = 0; k < perRoom.length; k++) {
            if (i < perRoom[k]) {
                return Architect.NAVE + k;
            }
            i -= perRoom[k];
        }
        return Architect.BOSS;
    }

    private int players() {
        return Math.max(1, fighters.size());
    }

    private int cap() {
        return Math.min(12, 5 + 2 * players());
    }

    private int alive() {
        int n = 0;
        for (Creature c : creatures) {
            if (!c.dead() && c != boss) {
                n++;
            }
        }
        return n;
    }

    private void startWave() {
        round++;
        queue.clear();
        eliteQueue.clear();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        twist = round % 5 == 3 ? Twist.HORDE : round % 5 == 4 || round > 5 && round % 5 == 2 ? Twist.ELITE : Twist.NONE;
        double budget = (3 + 1.3 * Math.min(round, 25)) * (0.75 + 0.45 * (players() - 1) + 0.25) * settings.difficulty().count;
        List<Beast> kinds = beasts();
        Beast small = kinds.get(0);
        Beast mid = kinds.get(1);
        Beast big = kinds.get(2);
        if (twist == Twist.HORDE) {
            for (double b = budget * 1.25; b > 0; b -= 1) {
                queue.add(b > budget * 0.8 && r.nextInt(3) == 0 && round > 4 ? mid : small);
            }
        } else {
            while (budget > 0) {
                int roll = r.nextInt(100);
                Beast b = round >= 2 && roll < 12 + Math.min(18, round * 2) && budget >= 2 ? big : roll < 60 && budget >= 1.5 ? mid : small;
                queue.add(b);
                budget -= b.cost;
            }
            if (twist == Twist.ELITE) {
                int n = 1 + (players() - 1) / 2 + (round > 9 ? 1 : 0);
                for (int i = 0; i < n; i++) {
                    Beast b = i % 2 == 0 ? mid : big;
                    queue.add(b);
                    eliteQueue.merge(b, 1, Integer::sum);
                }
            }
        }
        Collections.shuffle(queue, r);
        waveSize = queue.size();
        nextSpawn = 14;
        to(State.WAVE);
        String of = settings.endless() ? "" : "<gray> / " + settings.rounds();
        title("<" + lair.color + ">Manche " + round + of, twist == Twist.NONE ? "" : "<white>" + twist.label, 200, 1400, 400);
        for (Player p : viewers()) {
            p.playSound(p, Sound.EVENT_RAID_HORN, 60f, 1.1f);
        }
    }

    /** Les créatures de cette manche ; à la Citadelle, celles des trois lieux à tour de rôle. */
    private List<Beast> beasts() {
        return lair == Lair.CITADELLE ? Lair.OPEN.get(Math.floorMod(round - 1, 3)).beasts : lair.beasts;
    }

    private void wave() {
        fightTicks++;
        if (!queue.isEmpty() && --nextSpawn <= 0 && alive() < cap()) {
            Beast b = queue.removeLast();
            Affix affix = null;
            Integer left = eliteQueue.get(b);
            if (left != null && left > 0) {
                eliteQueue.put(b, left - 1);
                affix = Affix.values()[ThreadLocalRandom.current().nextInt(Affix.values().length)];
            }
            spawn(b, affix, spawnSpot());
            nextSpawn = alive() < 3 ? 6 : 12 + ThreadLocalRandom.current().nextInt(12);
        }
        if (queue.isEmpty() && creatures.stream().allMatch(Creature::dead)) {
            cleared();
        }
    }

    private void spawn(Beast b, Affix affix, Location at) {
        at.setYaw(ThreadLocalRandom.current().nextFloat() * 360);
        Difficulty d = settings.difficulty();
        creatures.add(new DungeonMob(plugin, this, b, affix, at, d.health * (1 + 0.06 * (round - 1)) * (1 + 0.12 * (players() - 1)), d.damage(tier) * (1 + 0.03 * (round - 1))));
    }

    private void creaturesTick() {
        for (Iterator<Creature> it = List.copyOf(creatures).iterator(); it.hasNext(); ) {
            Creature c = it.next();
            boolean was = c.dead();
            c.update();
            if (!was && c.dead() && c.killed()) {
                credit(c);
            }
            if (c.finished()) {
                creatures.remove(c);
                lastHit.remove(c.body().getUniqueId());
            }
        }
        if (ticks % 100 == 0) {
            entities.removeIf(e -> !e.isValid());
        }
    }

    private void credit(Creature c) {
        UUID by = lastHit.get(c.body().getUniqueId());
        Fighter f = by == null ? null : fighters.get(by);
        if (f == null) {
            return;
        }
        f.kills++;
        Player p = f.player();
        int harvest = f.level(Blessing.MOISSON);
        if (p != null && harvest > 0 && !f.down) {
            heal(p, harvest);
        }
    }

    static void heal(Player p, double amount) {
        AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
        double m = max == null ? 20 : max.getValue();
        if (!p.isDead() && p.getHealth() < m) {
            p.setHealth(Math.min(m, p.getHealth() + amount));
        }
    }

    /** La manche est finie : tout le monde se relève, puis un bonus, puis la suite. */
    private void cleared() {
        clearShots();
        for (Fighter f : fighters.values()) {
            Player p = f.player();
            f.coins += (int) Math.round(2 * settings.difficulty().reward);
            if (p == null) {
                f.down = false;
                continue;
            }
            if (f.down) {
                raise(f, p, 0.6, null);
            } else {
                heal(p, 6);
            }
            p.playSound(p, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.5f, 1.5f);
        }
        dungeons.roundDone(this);
        boolean lastBefore = roomFor(round + 1) != room;
        boolean cards = settings.endless() || settings.rounds() <= 5 || round % 2 == 0 || lastBefore;
        to(State.BREAK);
        pauseFor = cards ? CHOOSE : 60;
        if (cards) {
            title("", "<#7bed9f>Manche terminée · choisis un bonus", 200, 1800, 400);
            for (Fighter f : fighters.values()) {
                offer(f);
            }
        } else {
            title("", "<#7bed9f>Manche terminée", 200, 1300, 400);
        }
    }

    private void offer(Fighter f) {
        Player p = f.player();
        if (p == null) {
            return;
        }
        List<Blessing> pool = new ArrayList<>();
        for (Blessing b : Blessing.values()) {
            if (f.level(b) < b.max && !(b == Blessing.SOUFFLE && f.revives > 1)) {
                pool.add(b);
            }
        }
        Collections.shuffle(pool);
        List<Cards.Card> cards = new ArrayList<>();
        for (Blessing b : pool.subList(0, Math.min(3, pool.size()))) {
            int now = f.level(b);
            cards.add(new Cards.Card(b.label, b.color, b.description, now == 0 ? "" : "Niveau " + (now + 1), b.icon, () -> bless(f, b)));
        }
        if (!cards.isEmpty()) {
            f.cards = new Cards(plugin, p, cards, this::tag);
        }
    }

    private void bless(Fighter f, Blessing b) {
        f.blessings.merge(b, 1, Integer::sum);
        Player p = f.player();
        if (p == null) {
            return;
        }
        if (b == Blessing.SOUFFLE) {
            f.revives++;
        }
        attributes(f, p);
        if (b == Blessing.VIGUEUR) {
            heal(p, 4);
        }
        p.sendActionBar(Text.mm("<" + b.color + ">✦ " + b.label));
        world.spawnParticle(Particle.DUST, p.getLocation().add(0, 1, 0), 24, 0.4, 0.7, 0.4, 0, Fx.dust(Integer.parseInt(b.color.substring(1), 16), 1.1));
    }

    /** Les bonus qui changent le corps du joueur (retirés à la sortie). */
    private void attributes(Fighter f, Player p) {
        modifier(p, Attribute.MAX_HEALTH, f.level(Blessing.VIGUEUR) * 4.0, AttributeModifier.Operation.ADD_NUMBER);
        modifier(p, Attribute.MOVEMENT_SPEED, f.level(Blessing.CELERITE) * 0.10, AttributeModifier.Operation.MULTIPLY_SCALAR_1);
        modifier(p, Attribute.ATTACK_SPEED, f.level(Blessing.CELERITE) * 0.10, AttributeModifier.Operation.MULTIPLY_SCALAR_1);
    }

    private static void modifier(Player p, Attribute attribute, double value, AttributeModifier.Operation op) {
        AttributeInstance a = p.getAttribute(attribute);
        if (a == null) {
            return;
        }
        a.removeModifier(BONUS);
        if (value != 0) {
            a.addTransientModifier(new AttributeModifier(BONUS, value, op));
        }
    }

    static void clearAttributes(Player p) {
        modifier(p, Attribute.MAX_HEALTH, 0, AttributeModifier.Operation.ADD_NUMBER);
        modifier(p, Attribute.MOVEMENT_SPEED, 0, AttributeModifier.Operation.ADD_NUMBER);
        modifier(p, Attribute.ATTACK_SPEED, 0, AttributeModifier.Operation.ADD_NUMBER);
    }

    private void pause() {
        boolean choosing = fighters.values().stream().anyMatch(f -> f.cards != null);
        if (choosing && timer < pauseFor) {
            if (timer % 20 == 0) {
                int left = (pauseFor - timer) / 20;
                for (Fighter f : fighters.values()) {
                    Player p = f.player();
                    if (p != null && f.cards != null && left <= 5) {
                        p.sendActionBar(Text.mm("<gray>Encore <white>" + left + " s</white> pour choisir"));
                    }
                }
            }
            settle = timer;
            return;
        }
        for (Fighter f : fighters.values()) {
            if (f.cards != null) {
                f.cards.random();
                f.cards = null;
            }
        }
        // Un souffle après le dernier choix
        if (timer < Math.min(pauseFor, settle + 30)) {
            return;
        }
        settle = 0;
        int next = round + 1;
        if (room == Architect.BOSS) {
            startBoss();
        } else if (roomFor(next) != room) {
            advance();
        } else {
            startWave();
        }
    }

    private int settle;

    // ───────────────────────────── Boss ─────────────────────────────

    private void startBoss() {
        round++;
        Difficulty d = settings.difficulty();
        int cycle = settings.endless() ? (round - 1) / 5 : 0;
        double length = settings.endless() || settings.rounds() <= 5 ? 1 : settings.rounds() <= 10 ? 1.35 : 1.7;
        boolean crowned = lair == Lair.CITADELLE;
        double health = 560 * (1 + 0.55 * (players() - 1)) * d.health * length * (1 + 0.45 * cycle) * (crowned ? 1.6 : 1);
        double damage = 0.62 * d.damage(tier) * (1 + 0.12 * cycle) * (crowned ? 1.1 : 1);
        Location at = center();
        at.setYaw(180);
        boss = new Arpenteur(plugin, this, at, new Arpenteur.Strength(health, damage, crowned ? 1.3f : 1.12f), crowned);
        creatures.add(boss);
        to(State.BOSS);
        title(boss.title(), crowned ? "<gray>Doom lui a laissé sa couronne" : "<gray>Le premier arpenteur garde le trésor", 400, 2600, 600);
    }

    private void bossTick() {
        fightTicks++;
        if (boss == null) {
            return;
        }
        if (boss.dead()) {
            if (timer < 1_000_000) {
                timer = 1_000_000;
                won = true;
                clearShots();
                for (Creature c : creatures) {
                    if (c != boss && !c.dead()) {
                        c.body().setHealth(0);
                    }
                }
                for (Fighter f : fighters.values()) {
                    Player p = f.player();
                    if (p != null && f.down) {
                        raise(f, p, 0.6, null);
                    }
                }
                dungeons.bossDown(this);
            }
            if (boss.finished() && timer > 1_000_060) {
                boss = null;
                show(Architect.TREASURE);
                chest();
                open(Architect.BOSS);
                to(State.TREASURE);
                title("<#ffd35c>Victoire", "<gray>Le trésor est à toi", 300, 2400, 600);
                for (Player p : viewers()) {
                    p.playSound(p, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
                }
            }
        } else if (boss.finished()) {
            // Parti avec son tronçon : il revient
            creatures.remove(boss);
            round--;
            startBoss();
        }
    }

    // ───────────────────────────── Trésor ─────────────────────────────

    private void chest() {
        Blueprint.Room r = plan.rooms.get(Architect.TREASURE);
        chest = world.spawn(loc(0.5, 1, r.z0() + 8.5), Interaction.class, i -> {
            i.setInteractionWidth(3.2f);
            i.setInteractionHeight(2.4f);
            i.setPersistent(false);
            tag(i);
        });
    }

    /** Un clic sur le coffre : chacun reçoit son propre butin. */
    void chestClick(Player p) {
        Fighter f = fighters.get(p.getUniqueId());
        if (state != State.TREASURE || f == null || f.opened || f.down) {
            return;
        }
        f.opened = true;
        Location at = chest.getLocation();
        if (!lidWant) {
            lidWant = true;
            chestAt = timer;
            world.playSound(at, Sound.BLOCK_ENDER_CHEST_OPEN, 1.4f, 0.7f);
            world.playSound(at, Sound.BLOCK_VAULT_OPEN_SHUTTER, 1.2f, 0.8f);
            world.spawnParticle(Particle.END_ROD, at.clone().add(0, 1.4, 0), 50, 0.6, 0.3, 0.6, 0.12);
        }
        dungeons.reward(this, f, p, at.clone().add(0, 1.6, 0));
    }

    /** Le butin s'élève du coffre en éventail, visible de lui seul, puis file vers lui. */
    void fountain(Player p, Location from, List<ItemStack> loot) {
        int n = loot.size();
        for (int i = 0; i < n; i++) {
            ItemStack item = loot.get(i);
            double a = (i - (n - 1) / 2.0) * 0.34;
            int delay = 6 + i * 3;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline() || p.getWorld() != world) {
                    return;
                }
                ItemDisplay d = world.spawn(from, ItemDisplay.class, e -> {
                    e.setVisibleByDefault(false);
                    e.setPersistent(false);
                    e.setItemStack(item);
                    e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GROUND);
                    e.setBillboard(Display.Billboard.VERTICAL);
                    e.setBrightness(new Display.Brightness(15, 15));
                    e.setTeleportDuration(12);
                    e.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(0.9f, 0.9f, 0.9f), new Quaternionf()));
                    tag(e);
                });
                p.showEntity(plugin, d);
                p.playSound(from, Sound.ENTITY_ITEM_PICKUP, 0.7f, 0.7f + 0.06f * (item.getAmount() % 10));
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (d.isValid()) {
                        d.teleport(from.clone().add(Math.sin(a) * 2.2, 0.6 + Math.cos(a) * 1.1, 0));
                    }
                }, 2);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (d.isValid() && p.isOnline() && p.getWorld() == world) {
                        d.setTeleportDuration(8);
                        d.teleport(p.getLocation().add(0, 0.9, 0));
                        p.playSound(p, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.3f);
                    }
                }, 46);
                Bukkit.getScheduler().runTaskLater(plugin, d::remove, 55);
            }, delay);
        }
    }

    private void treasure() {
        double gate = plan.gates.get(Architect.BOSS).z();
        if (room == Architect.BOSS) {
            // La salle du boss reste ouverte ; on passe dans celle du trésor en franchissant la porte
            if (fighters().stream().anyMatch(p -> p.getZ() > gate + 2)) {
                room = Architect.TREASURE;
                timer = 0;
            } else if (timer > 60 * 20) {
                fighters().forEach(p -> p.teleport(at(loc(0.5, 0, gate + 3.5), 0)));
            }
            return;
        }
        Location exit = loc(0.5, 1, plan.rooms.get(Architect.TREASURE).z1() - 0.4);
        if (timer % 6 == 0) {
            world.spawnParticle(Particle.REVERSE_PORTAL, exit, 6, 0.7, 0.9, 0.2, 0.03);
        }
        boolean all = fighters.values().stream().allMatch(f -> f.opened || f.player() == null);
        for (Fighter f : List.copyOf(fighters.values())) {
            Player p = f.player();
            if (p == null || f.down) {
                continue;
            }
            Location l = p.getLocation();
            boolean at = l.getWorld() == world && Math.abs(l.getX() - exit.getX()) < 1.5 && l.getZ() > exit.getZ() - 1.3;
            if (at && !f.opened) {
                if (timer % 30 == 0) {
                    p.sendActionBar(Text.mm("<#ffd35c>Ouvre d'abord le coffre !"));
                }
                continue;
            }
            if (settings.endless()) {
                if (at || all && chestAt >= 0 && timer - chestAt > 70) {
                    again(f, p);
                }
            } else if (at) {
                dungeons.leave(p, false);
            }
        }
        if (settings.endless()) {
            endless(all);
        } else if (timer > 180 * 20) {
            viewers().forEach(p -> dungeons.leave(p, false));
        } else if (all && timer % 100 == 0) {
            for (Player p : viewers()) {
                p.sendActionBar(Text.mm("<gray>Le portail derrière le coffre te ramène chez toi"));
            }
        }
    }

    // ───────────────────────────── Sans fin ─────────────────────────────

    private final Map<UUID, Boolean> onward = new HashMap<>();

    private void again(Fighter f, Player p) {
        if (f.cards != null || onward.containsKey(f.id)) {
            return;
        }
        f.cards = new Cards(plugin, p, List.of(
                new Cards.Card("Continuer", "#ff8a3c", "Cinq manches de plus,\nplus dures", "", "i_infini", () -> onward.put(f.id, true)),
                new Cards.Card("Rentrer", "#7bed9f", "Repartir avec\nton butin", "", "i_maison", () -> onward.put(f.id, false))), this::tag);
    }

    private void endless(boolean all) {
        for (Map.Entry<UUID, Boolean> e : Map.copyOf(onward).entrySet()) {
            if (!e.getValue()) {
                onward.remove(e.getKey());
                Player p = Bukkit.getPlayer(e.getKey());
                if (p != null) {
                    dungeons.leave(p, false);
                }
            }
        }
        if (fighters.isEmpty()) {
            return;
        }
        boolean decided = fighters.values().stream().allMatch(f -> f.player() == null || onward.containsKey(f.id));
        if (!onward.isEmpty() && decided || timer > 180 * 20) {
            for (Fighter f : List.copyOf(fighters.values())) {
                Player p = f.player();
                if (p != null && !onward.getOrDefault(f.id, false)) {
                    dungeons.leave(p, false);
                }
            }
            if (fighters.isEmpty()) {
                return;
            }
            onward.clear();
            loop();
        }
    }

    /** On repart pour un tour, dans la nef. */
    private void loop() {
        close(Architect.BOSS);
        hide(Architect.TREASURE);
        hide(Architect.BOSS);
        if (chest != null) {
            chest.remove();
        }
        lid = 0;
        lidWant = false;
        chestAt = -1;
        won = false;
        room = Architect.NAVE;
        show(room);
        int i = 0;
        for (Fighter f : fighters.values()) {
            f.opened = false;
            if (f.cards != null) {
                f.cards.remove();
                f.cards = null;
            }
            Player p = f.player();
            if (p != null) {
                p.teleport(at(loc(0.5 + (i++ % 3 - 1) * 1.6, 0, plan.rooms.get(room).z0() + 3.5), 0));
                heal(p, 40);
                p.playSound(p, Sound.BLOCK_PORTAL_TRAVEL, 0.25f, 1.6f);
            }
        }
        to(State.BREAK);
        pauseFor = 60;
    }

    // ───────────────────────────── K.O. ─────────────────────────────

    boolean fighting() {
        return state == State.WAVE || state == State.BOSS && !won;
    }

    /** Il n'a plus de vie : relevé sur-le-champ s'il lui reste un second souffle, sinon K.O. */
    void down(Player p) {
        Fighter f = fighters.get(p.getUniqueId());
        if (f == null || f.down) {
            return;
        }
        p.setFireTicks(0);
        p.setFallDistance(0);
        if (f.revives > 0) {
            f.revives--;
            f.shield = 60;
            AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
            p.setHealth((max == null ? 20 : max.getValue()) * 0.6);
            p.playEffect(EntityEffect.TOTEM_RESURRECT);
            p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 60, 3, false, false, true));
            p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 100, 1, false, false, true));
            shove(p.getLocation(), 6, 1.1);
            title(p, "<#ffcf5c>Second souffle", f.revives > 0 ? "<gray>Encore " + f.revives : "", 100, 1200, 300);
            return;
        }
        f.down = true;
        f.downs++;
        f.lifted = 0;
        f.fell = p.getLocation();
        if (f.fell.getY() < Y - 1) {
            f.fell = safe();
        }
        p.setHealth(Math.max(1, Math.min(6, p.getHealth())));
        if (f.cards != null) {
            f.cards.remove();
            f.cards = null;
        }
        p.setGameMode(GameMode.SPECTATOR);
        world.playSound(f.fell, Sound.ENTITY_PLAYER_DEATH, 1f, 0.7f);
        world.playSound(f.fell, Sound.BLOCK_BEACON_DEACTIVATE, 1f, 0.7f);
        world.spawnParticle(Particle.SOUL, f.fell.clone().add(0, 1, 0), 30, 0.3, 0.6, 0.3, 0.05);
        if (fighters().isEmpty()) {
            defeat();
            return;
        }
        title(p, "<#ff5e62>K.O.", "<gray>Un allié peut te relever", 100, 2200, 400);
        f.mark = world.spawn(f.fell.clone().add(0, 1.6, 0), TextDisplay.class, t -> {
            t.setPersistent(false);
            t.setBillboard(Display.Billboard.CENTER);
            t.setSeeThrough(true);
            t.setBackgroundColor(Color.fromARGB(110, 60, 0, 8));
            t.setBrightness(new Display.Brightness(15, 15));
            t.text(Text.mm("<#ff8f95> ✚ " + Text.escape(f.name) + " "));
            tag(t);
        });
        for (Player o : fighters()) {
            o.playSound(o, Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.6f);
            o.sendActionBar(Text.mm("<#ff8f95>" + Text.escape(f.name) + " est K.O. <gray>· reste près de lui pour le relever"));
        }
    }

    /** Un K.O. : un allié resté trois secondes à côté le relève. */
    private void fallen(Fighter f, Player p) {
        if (p.getGameMode() != GameMode.SPECTATOR) {
            p.setGameMode(GameMode.SPECTATOR);
        }
        if (f.fell == null || !fighting()) {
            return;
        }
        Player by = null;
        for (Player o : fighters()) {
            if (o.getLocation().distanceSquared(f.fell) < 5.3) {
                by = o;
            }
        }
        f.lifted = by != null ? f.lifted + 1 : Math.max(0, f.lifted - 2);
        if (ticks % 4 == 0) {
            Fx.ring(f.fell, 1.1, Fx.dust(by != null ? 0x7bed9f : 0xff5e62, 0.9), 0.5);
            if (f.mark != null && f.mark.isValid()) {
                int n = (int) (f.lifted / REVIVE * 8);
                f.mark.text(Text.mm("<#ff8f95> ✚ " + Text.escape(f.name) + " " + (f.lifted > 0 ? "\n<#7bed9f>" + "■".repeat(n) + "<dark_gray>" + "■".repeat(8 - n) : "")));
            }
        }
        if (by != null && f.lifted % 12 == 0) {
            world.playSound(f.fell, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f, 0.8f + (float) f.lifted / REVIVE);
        }
        if (f.lifted >= REVIVE) {
            raise(f, p, 0.5, f.fell);
            by.sendActionBar(Text.mm("<#7bed9f>Tu as relevé " + Text.escape(f.name)));
        }
    }

    /** Il se relève, avec cette part de sa vie. */
    private void raise(Fighter f, Player p, double part, Location at) {
        f.down = false;
        f.fell = null;
        f.shield = 50;
        if (f.mark != null) {
            f.mark.remove();
            f.mark = null;
        }
        Location to = at != null ? at.clone() : p.getLocation();
        if (at == null) {
            List<Player> up = fighters();
            up.remove(p);
            to = up.isEmpty() ? safe() : up.getFirst().getLocation();
        }
        to.setYaw(p.getLocation().getYaw());
        to.setPitch(0);
        p.teleport(to);
        p.setGameMode(GameMode.ADVENTURE);
        p.setAllowFlight(false);
        AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
        p.setHealth(Math.max(1, (max == null ? 20 : max.getValue()) * part));
        p.setFoodLevel(Math.max(14, p.getFoodLevel()));
        p.setFallDistance(0);
        p.setFireTicks(0);
        world.playSound(to, Sound.ITEM_TOTEM_USE, 0.5f, 1.5f);
        world.spawnParticle(Particle.TOTEM_OF_UNDYING, to.clone().add(0, 1, 0), 30, 0.4, 0.6, 0.4, 0.3);
    }

    /** Repousse les créatures autour de ce point. */
    void shove(Location at, double range, double force) {
        for (Creature c : creatures) {
            if (c != boss && !c.dead() && c.location().distance(at) < range) {
                c.body().setVelocity(Fx.flat(at, c.location()).multiply(force).setY(0.35));
            }
        }
        Fx.ring(at, range * 0.7, Fx.dust(0xffe9a8, 1.4), 0.5);
    }

    private void defeat() {
        clearShots();
        to(State.ENDED);
        for (Creature c : List.copyOf(creatures)) {
            c.remove();
        }
        creatures.clear();
        title("<#ff5e62>Défaite", "<gray>Manche " + round + (settings.endless() ? "" : " / " + settings.rounds()), 200, 2400, 500);
        for (Player p : viewers()) {
            p.playSound(p, Sound.ENTITY_WITHER_DEATH, 0.35f, 0.6f);
        }
        dungeons.lost(this);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            viewers().forEach(p -> dungeons.leave(p, false));
            end();
        }, 70L);
    }

    // ───────────────────────────── Bonus en combat ─────────────────────────────

    /** Un joueur frappe une créature : ses bonus. Renvoie ce que vaut le coup. */
    double strike(Fighter f, Player p, double damage, boolean ranged) {
        double k = 1 + 0.15 * f.level(Blessing.LAME);
        if (ranged) {
            k += 0.25 * f.level(Blessing.CHASSEUR);
        }
        AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
        if (f.level(Blessing.ADRENALINE) > 0 && p.getHealth() < (max == null ? 20 : max.getValue()) * 0.4) {
            k += 0.3 * f.level(Blessing.ADRENALINE);
        }
        return damage * k;
    }

    /** Le coup a porté. */
    void struck(Fighter f, Player p, LivingEntity body, double dealt) {
        f.dealt += dealt;
        lastHit.put(body.getUniqueId(), f.id);
        int leech = f.level(Blessing.SANGSUE);
        if (leech > 0) {
            heal(p, Math.min(1.5, dealt * 0.06 * leech));
        }
        int frost = f.level(Blessing.GIVRE);
        if (frost > 0) {
            body.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, frost, false, false, false));
            world.spawnParticle(Particle.SNOWFLAKE, body.getLocation().add(0, 1, 0), 6, 0.3, 0.4, 0.3, 0.01);
        }
        int storm = f.level(Blessing.FOUDRE);
        if (storm > 0 && !arcing && ++f.hits % 5 == 0) {
            arcing = true;
            try {
                Location at = body.getLocation().add(0, 1, 0);
                int left = 3;
                for (Creature c : List.copyOf(creatures)) {
                    if (left > 0 && !c.dead() && !c.asleep() && c.location().add(0, 1, 0).distance(at) < 7) {
                        left--;
                        Fx.line(world, at.toVector(), c.location().add(0, 1, 0).toVector(), Fx.dust(0xffe066, 1.1), 0.3);
                        c.body().setNoDamageTicks(0);
                        c.body().damage(3 + 3 * storm, p);
                    }
                }
                world.playSound(at, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.6f, 1.6f);
            } finally {
                arcing = false;
            }
        }
    }

    private boolean arcing;

    /** Un joueur reçoit un coup : ce qu'il en reste avec ses bonus. */
    double taken(Fighter f, double damage) {
        return damage * Math.pow(0.88, f.level(Blessing.CARAPACE));
    }

    void thorns(Fighter f, Player p, Entity from, double damage) {
        int n = f.level(Blessing.EPINES);
        Creature c = n == 0 ? null : creatures.stream().filter(k -> k.is(from)).findFirst().orElse(null);
        if (c != null && !c.dead()) {
            c.body().setNoDamageTicks(0);
            arcing = true;
            try {
                c.body().damage(damage * 0.35 * n, p);
            } finally {
                arcing = false;
            }
        }
    }

    // ───────────────────────────── Mage ─────────────────────────────

    void cast(Player p, int tier) {
        Fighter f = fighters.get(p.getUniqueId());
        if (f == null || f.down) {
            return;
        }
        long now = ticks;
        double haste = 1 - 0.1 * f.level(Blessing.CELERITE);
        if (p.isSneaking()) {
            if (now < f.nova) {
                p.sendActionBar(Text.mm("<gray>Onde de choc : encore <white>" + (f.nova - now) / 20 + " s"));
                return;
            }
            f.nova = now + (long) (160 * haste);
            Location at = p.getLocation();
            world.playSound(at, Sound.ENTITY_BREEZE_WIND_BURST, 1f, 0.7f);
            world.playSound(at, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1.5f, 0.6f);
            for (double r = 1; r <= 5.5; r += 1.5) {
                Fx.ring(at, r, Fx.dust(0xc79bff, 1.6), 0.45);
            }
            for (Creature c : List.copyOf(creatures)) {
                if (!c.dead() && !c.asleep() && c.location().distance(at) < 5.8) {
                    magic(c, p, Loadout.damage(tier) * 0.9);
                }
            }
            shove(at, 5.8, 1.15);
            return;
        }
        if (now < f.staff) {
            return;
        }
        f.staff = now + (long) (10 * haste);
        orbs.add(new Orb(p, tier));
        p.swingMainHand();
        world.playSound(p.getLocation(), Sound.ENTITY_ILLUSIONER_CAST_SPELL, 0.6f, 1.7f);
    }

    /** Le coup d'un sort : compté comme un coup à distance du joueur. */
    private void magic(Creature c, Player p, double damage) {
        magic = true;
        try {
            c.body().setNoDamageTicks(0);
            c.body().damage(damage, p);
        } finally {
            magic = false;
        }
    }

    boolean magic;

    void bookHeal(Player p) {
        Fighter f = fighters.get(p.getUniqueId());
        if (f == null || f.down) {
            return;
        }
        if (ticks < f.heal) {
            p.sendActionBar(Text.mm("<gray>Soin : encore <white>" + (f.heal - ticks) / 20 + " s"));
            return;
        }
        f.heal = ticks + 18 * 20;
        Fx.ring(p.getLocation(), 6, Fx.dust(0x7bed9f, 1.4), 0.5);
        world.playSound(p.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.6f);
        for (Player o : fighters()) {
            if (o.getLocation().distance(p.getLocation()) < 8) {
                heal(o, 8);
                world.spawnParticle(Particle.HEART, o.getLocation().add(0, 1.8, 0), 6, 0.4, 0.3, 0.4, 0);
            }
        }
    }

    /** Une orbe du bâton : tout droit, éclate sur la première créature. */
    private final class Orb {
        private final Player owner;
        private final double damage;
        private final Vector at;
        private final Vector step;
        private final ItemDisplay display;
        private int age;

        Orb(Player owner, int tier) {
            this.owner = owner;
            this.damage = Loadout.damage(tier);
            Location eye = owner.getEyeLocation();
            this.step = eye.getDirection().multiply(1.25);
            this.at = eye.toVector().add(eye.getDirection().multiply(0.6)).add(new Vector(0, -0.15, 0));
            this.display = world.spawn(at.toLocation(world), ItemDisplay.class, d -> {
                d.setPersistent(false);
                d.setItemStack(Rig.item("objet/trait_rune/root", null));
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                d.setBrightness(new Display.Brightness(15, 15));
                d.setTeleportDuration(1);
                Quaternionf q = new Quaternionf().rotationTo(new Vector3f(0, 0, 1), step.toVector3f().normalize());
                d.setTransformation(new Transformation(new Vector3f(), q, new Vector3f(0.75f, 0.75f, 0.75f), new Quaternionf()));
                tag(d);
            });
        }

        boolean tick() {
            if (!display.isValid() || !owner.isOnline() || ++age > 26) {
                display.remove();
                return false;
            }
            Vector small = step.clone().multiply(0.25);
            for (int i = 0; i < 4; i++) {
                at.add(small);
                if (!world.getBlockAt(at.getBlockX(), at.getBlockY(), at.getBlockZ()).isPassable()) {
                    burst(null);
                    return false;
                }
                for (Creature c : creatures) {
                    if (!c.dead() && !c.asleep() && c.body().getBoundingBox().expand(0.35).contains(at)) {
                        burst(c);
                        return false;
                    }
                }
            }
            display.teleport(at.toLocation(world));
            world.spawnParticle(Particle.DUST, at.getX(), at.getY(), at.getZ(), 2, 0.05, 0.05, 0.05, 0, Fx.dust(0xc79bff, 0.9));
            return true;
        }

        private void burst(Creature hit) {
            display.remove();
            Location l = at.toLocation(world);
            world.spawnParticle(Particle.DUST, l, 16, 0.35, 0.35, 0.35, 0, Fx.dust(0xe2c8ff, 1.2));
            world.playSound(l, Sound.BLOCK_AMETHYST_BLOCK_BREAK, 0.9f, 1.4f);
            if (hit != null) {
                magic(hit, owner, damage);
            }
            for (Creature c : List.copyOf(creatures)) {
                if (c != hit && !c.dead() && !c.asleep() && c.location().add(0, 0.8, 0).distance(l) < 2.1) {
                    magic(c, owner, damage * 0.45);
                }
            }
        }
    }

    // ───────────────────────────── Affichage ─────────────────────────────

    private void bar() {
        String text = switch (state) {
            case LOBBY -> lair.colored() + " <gray>· " + fighters.size() + (fighters.size() > 1 ? " joueurs" : " joueur");
            case WAVE -> "<" + lair.color + ">Manche " + round + (settings.endless() ? "" : "<gray> / " + settings.rounds()) + "</" + lair.color + "> <gray>· <white>" + (queue.size() + alive()) + "</white> restants";
            case BOSS -> boss == null ? lair.colored() : boss.title();
            case TREASURE -> "<#ffd35c>Salle du trésor";
            default -> lair.colored() + (round > 0 ? " <gray>· manche " + round + (settings.endless() ? "" : " / " + settings.rounds()) : "");
        };
        bar.name(Text.mm(text));
        bar.progress(state == State.BOSS && boss != null ? boss.progress() : state == State.WAVE ? (float) Ease.clamp((queue.size() + alive()) / (double) Math.max(1, waveSize), 0, 1) : 1f);
        for (Player p : viewers()) {
            BossBars.show(p, bar);
        }
    }

    void hideBar(Player p) {
        BossBars.hide(p, bar);
    }

    private void title(String title, String sub, int in, int stay, int out) {
        for (Player p : viewers()) {
            title(p, title, sub, in, stay, out);
        }
    }

    static void title(Player p, String title, String sub, int in, int stay, int out) {
        p.showTitle(Title.title(Text.mm(title), Text.mm(sub), Title.Times.times(Duration.ofMillis(in), Duration.ofMillis(stay), Duration.ofMillis(out))));
    }

    // ───────────────────────────── Fin ─────────────────────────────

    int seconds() {
        return (ticks - started) / 20;
    }

    int fightSeconds() {
        return fightTicks / 20;
    }

    boolean won() {
        return won;
    }

    Interaction altarEntity() {
        return altar;
    }

    Interaction chestEntity() {
        return chest;
    }

    private void clearShots() {
        bolts.forEach(Bolt::remove);
        bolts.clear();
        orbs.forEach(o -> o.display.remove());
        orbs.clear();
    }

    /** Un joueur quitte ce donjon (sa remise en état est faite par {@link Dungeons}). */
    void forget(UUID id) {
        Fighter f = fighters.remove(id);
        onward.remove(id);
        if (f != null) {
            if (f.cards != null) {
                f.cards.remove();
            }
            if (f.mark != null) {
                f.mark.remove();
            }
        }
        if (state != State.ENDED && state != State.BUILDING && !fighters.isEmpty() && fighting() && fighters().isEmpty()
                && fighters.values().stream().noneMatch(o -> o.away > 0)) {
            defeat();
        }
    }

    /** Range tout : créatures, décors, objets tombés (rendus à ceux qui les ont jetés). */
    void end() {
        if (ended) {
            return;
        }
        ended = true;
        state = State.ENDED;
        clearShots();
        for (Creature c : List.copyOf(creatures)) {
            c.remove();
        }
        creatures.clear();
        for (Entity e : List.copyOf(entities)) {
            e.remove();
        }
        entities.clear();
        shown.clear();
        BossBars.hideEverywhere(bar);
        dungeons.closed(this);
    }

    private boolean ended;

    /** Les objets au sol, avec celui qui les a jetés. */
    List<Item> dropped() {
        List<Item> list = new ArrayList<>();
        for (Item i : world.getEntitiesByClass(Item.class)) {
            if (Math.abs(i.getLocation().getX() - ox) < 60) {
                list.add(i);
            }
        }
        return list;
    }

    List<Creature> creatures() {
        return creatures;
    }

    int coinsFor(Fighter f) {
        return f.coins + (won ? (int) Math.round(Math.max(5, settings.endless() ? 5 : settings.rounds()) * 5 * settings.difficulty().reward) : 0);
    }

    static String coin() {
        return Cosmetics.COIN;
    }
}
