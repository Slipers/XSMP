package fr.slipers.xsmp.dungeon;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.boss.Fx;
import fr.slipers.xsmp.doom.Doom;
import fr.slipers.xsmp.rig.Rig;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Les lieux qu'on visite dans le monde des donjons, communs à tous : la salle du trône de Doom et le musée. Bâtis à la
 * première visite ; leurs décors ne sont là que quand quelqu'un y est. On y entre avec ses affaires, on ne s'y blesse pas,
 * on ressort par le portail là où on était.
 */
public final class Halls {

    public enum Hall {
        THRONE(Lair.CITADELLE, "<#3dff8e>La salle du trône", "<gray>Il n'y a plus personne dessus"),
        MUSEUM(Lair.CARRIERE, "<#ffd35c>Le musée du serveur", "<gray>Le nom de ceux qui ont trouvé en premier");

        final Lair lair;
        final String title;
        final String sub;

        Hall(Lair lair, String title, String sub) {
            this.lair = lair;
            this.title = title;
            this.sub = sub;
        }
    }

    private static final int Y = 64;
    private static final int BLOCKS_PER_TICK = 4000;
    /** Sans visiteur pendant ce temps, les décors s'en vont. */
    private static final int LINGER = 40 * 20;

    private static final class Visit {
        final UUID id;
        final Keep keep;
        ForgeStand forge;
        final List<Entity> own = new ArrayList<>();
        Interaction throne;
        int ticks;

        Visit(UUID id, Keep keep) {
            this.id = id;
            this.keep = keep;
        }
    }

    private final class Place {
        final Hall hall;
        final int ox;
        final int length;
        Blueprint plan;
        boolean loading;
        boolean built;
        boolean open;
        Iterator<Blueprint.Cell> cells;
        final List<Rig> rigs = new ArrayList<>();
        final Map<UUID, Visit> visits = new LinkedHashMap<>();
        final Set<UUID> waiting = new HashSet<>();
        int empty;

        Place(Hall hall) {
            this.hall = hall;
            this.ox = Dungeons.SPACING * hall.lair.ordinal();
            this.length = hall == Hall.THRONE ? 188 : Architect.galleryLength(plugin.museum() == null ? 0 : plugin.museum().size()) + 2;
        }

        Location loc(double x, double y, double z) {
            return new Location(world(), ox + x, Y + y, z);
        }

        Location entrance(int i) {
            Location l = loc(0.5 + (i % 3 - 1) * 1.2, 0, (hall == Hall.THRONE ? 144 : 4.5));
            l.setYaw(0);
            return l;
        }

        int from() {
            return hall == Hall.THRONE ? 134 : -4;
        }
    }

    private final XSMPPlugin plugin;
    private final Dungeons dungeons;
    private final Map<Hall, Place> places = new EnumMap<>(Hall.class);
    private int ticks;

    Halls(XSMPPlugin plugin, Dungeons dungeons) {
        this.plugin = plugin;
        this.dungeons = dungeons;
    }

    private World world() {
        return dungeons.world();
    }

    private Place place(Player p) {
        for (Place pl : places.values()) {
            if (pl.visits.containsKey(p.getUniqueId())) {
                return pl;
            }
        }
        return null;
    }

    public boolean in(Player p) {
        return place(p) != null;
    }

    /** Dans cette salle-ci. */
    public boolean in(Player p, Hall hall) {
        Place pl = places.get(hall);
        return pl != null && pl.visits.containsKey(p.getUniqueId());
    }

    boolean waiting(Player p) {
        return places.values().stream().anyMatch(pl -> pl.waiting.contains(p.getUniqueId()));
    }

    // ───────────────────────────── Entrer ─────────────────────────────

    /** Emmène ce joueur dans cette salle. Renvoie la raison si c'est impossible. */
    public String visit(Player p, Hall hall) {
        String no = dungeons.refuse(p);
        if (no != null) {
            return no;
        }
        if (in(p, hall)) {
            return "Tu y es déjà.";
        }
        if (in(p)) {
            return "Sors d'abord d'ici, par le portail.";
        }
        if (waiting(p)) {
            return null;
        }
        Place pl = places.computeIfAbsent(hall, Place::new);
        pl.waiting.add(p.getUniqueId());
        if (pl.open) {
            welcome(pl);
        } else {
            open(pl);
        }
        return null;
    }

    private void open(Place pl) {
        if (pl.loading) {
            return;
        }
        pl.loading = true;
        World w = world();
        List<CompletableFuture<?>> work = new ArrayList<>();
        CompletableFuture<Blueprint> plan = pl.plan != null ? CompletableFuture.completedFuture(pl.plan)
                : CompletableFuture.supplyAsync(() -> pl.hall == Hall.THRONE ? Architect.throne(11) : Architect.gallery(plugin.museum().size(), 5));
        work.add(plan);
        chunks(pl, (x, z) -> work.add(w.getChunkAtAsync(x, z).thenAccept(c -> w.addPluginChunkTicket(x, z, plugin))));
        CompletableFuture.allOf(work.toArray(CompletableFuture[]::new)).whenComplete((ok, ex) -> Bukkit.getScheduler().runTask(plugin, () -> {
            pl.loading = false;
            if (ex != null) {
                plugin.getLogger().warning("Salle : " + ex);
                pl.waiting.clear();
                return;
            }
            pl.plan = plan.join();
            if (pl.built) {
                dress(pl);
            } else {
                pl.cells = pl.plan.cells().iterator();
            }
        }));
    }

    private interface Each {
        void at(int x, int z);
    }

    private void chunks(Place pl, Each each) {
        for (int cx = pl.ox - 32 >> 4; cx <= pl.ox + 32 >> 4; cx++) {
            for (int cz = pl.from() >> 4; cz <= pl.length + 4 >> 4; cz++) {
                each.at(cx, cz);
            }
        }
    }

    /** Pose les décors 3D, puis laisse entrer. */
    private void dress(Place pl) {
        for (Blueprint.Prop p : pl.plan.props) {
            boolean hangs = p.model().startsWith("lustre");
            pl.rigs.add(new Rig(p.model(), pl.loc(p.x(), p.y(), p.z()), p.yaw(), p.scale(), d -> {
                d.setViewRange(1.3f);
                d.setBrightness(new Display.Brightness(pl.hall == Hall.MUSEUM ? 14 : 11, 0));
                d.addScoreboardTag(Dungeons.TAG);
                d.setDisplayWidth(hangs ? 0 : 7 * p.scale());
                d.setDisplayHeight(hangs ? 0 : 10 * p.scale());
            }));
        }
        if (pl.hall == Hall.MUSEUM) {
            plugin.museum().open(pl.loc(0, 0, 0), Architect::galleryAt);
        }
        pl.open = true;
        pl.empty = 0;
        welcome(pl);
    }

    private void close(Place pl) {
        pl.open = false;
        pl.rigs.forEach(Rig::remove);
        pl.rigs.clear();
        if (pl.hall == Hall.MUSEUM) {
            plugin.museum().close();
        }
        World w = world();
        chunks(pl, (x, z) -> w.removePluginChunkTicket(x, z, plugin));
    }

    private void welcome(Place pl) {
        for (UUID id : List.copyOf(pl.waiting)) {
            pl.waiting.remove(id);
            Player p = Bukkit.getPlayer(id);
            if (p == null) {
                continue;
            }
            String no = dungeons.refuse(p);
            if (no != null) {
                Text.send(p, "<prefix><red>" + no);
                continue;
            }
            enter(p, pl);
        }
    }

    private void enter(Player p, Place pl) {
        plugin.worldMenus().leaveInPlace(p);
        p.closeInventory();
        p.leaveVehicle();
        Keep keep = Keep.of(p, false);
        if (!keep.save()) {
            Text.send(p, "<prefix><red>Impossible d'y aller pour le moment.");
            return;
        }
        UUID id = p.getUniqueId();
        Visit v = new Visit(id, keep);
        pl.visits.put(id, v);
        dungeons.move(p, pl.entrance(pl.visits.size() - 1), ok -> {
            if (!p.isOnline() || pl.visits.get(id) != v) {
                return;
            }
            if (!ok) {
                leave(p, false);
                Text.send(p, "<prefix><red>Impossible d'y aller pour le moment.");
                return;
            }
            p.setGameMode(GameMode.ADVENTURE);
            p.setAllowFlight(false);
            p.setGliding(false);
            p.setFireTicks(0);
            p.setFallDistance(0);
            p.playSound(p, Sound.BLOCK_PORTAL_TRAVEL, 0.2f, 1.5f);
            DungeonRun.title(p, pl.hall.title, pl.hall.sub, 400, 2200, 600);
            if (pl.hall == Hall.THRONE && plugin.doom() != null) {
                v.forge = new ForgeStand(plugin, p, pl.loc(0, 0, 0));
                throne(p, pl, v);
            }
        });
    }

    /** Le trône : ce qu'il dit à ce joueur, et où il le touche. */
    private void throne(Player p, Place pl, Visit v) {
        v.throne = p.getWorld().spawn(pl.loc(0.5, 0.6, 175.4), Interaction.class, i -> {
            i.setInteractionWidth(3.4f);
            i.setInteractionHeight(3.4f);
            i.setPersistent(false);
            i.addScoreboardTag(Dungeons.TAG);
        });
        int ch = plugin.doom().story(p.getUniqueId()).chapter();
        TextDisplay t = p.getWorld().spawn(pl.loc(0.5, 4.2, 173.6), TextDisplay.class, d -> {
            d.setPersistent(false);
            d.setVisibleByDefault(false);
            d.addScoreboardTag(Dungeons.TAG);
            d.setBillboard(Display.Billboard.VERTICAL);
            d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            d.setShadowed(true);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(0.7f, 0.7f, 0.7f), new Quaternionf()));
            d.text(Text.mm(throneText(ch)));
        });
        p.showEntity(plugin, t);
        v.own.add(t);
        v.own.add(v.throne);
    }

    private static String throneText(int chapter) {
        return chapter < 4 ? "<gray>Le trône attend une armure complète"
                : (chapter == 4 ? "<#3dff8e><bold>L'épreuve</bold>" : "<gradient:#3dff8e:#e2c46a><bold>La Citadelle</bold></gradient>") + "\n<gray>Dix manches, en <#ff5e62>Cauchemar</#ff5e62>\n<white>Touche le trône";
    }

    // ───────────────────────────── Sortir ─────────────────────────────

    private Visit forget(Player p) {
        Place pl = place(p);
        Visit v = pl == null ? null : pl.visits.remove(p.getUniqueId());
        if (v != null) {
            if (v.forge != null) {
                v.forge.remove();
            }
            v.own.forEach(Entity::remove);
        }
        return v;
    }

    /** Le ramène là d'où il venait. */
    void leave(Player p, boolean now) {
        places.values().forEach(pl -> pl.waiting.remove(p.getUniqueId()));
        Visit v = forget(p);
        if (v != null) {
            dungeons.restore(p, v.keep, now, true);
            p.playSound(p, Sound.BLOCK_PORTAL_TRAVEL, 0.15f, 1.7f);
        }
    }

    /** D'où il venait vraiment, s'il est dans une salle (sinon null). */
    Keep keep(Player p) {
        Place pl = place(p);
        return pl == null ? null : pl.visits.get(p.getUniqueId()).keep;
    }

    /** Il passe de cette salle à un donjon. */
    void take(Player p) {
        forget(p);
    }

    /** Parti autrement (téléporté par un admin…) : rien à lui rendre que son mode de jeu. */
    void gone(Player p) {
        Visit v = forget(p);
        if (v != null) {
            dungeons.restore(p, v.keep, true, false);
        }
    }

    /** Déconnecté : il sera ramené à sa prochaine connexion. */
    void quit(Player p) {
        places.values().forEach(pl -> pl.waiting.remove(p.getUniqueId()));
        forget(p);
    }

    void shutdown() {
        for (Place pl : places.values()) {
            for (UUID id : List.copyOf(pl.visits.keySet())) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    leave(p, true);
                }
            }
            if (pl.open) {
                close(pl);
            }
        }
        places.clear();
    }

    // ───────────────────────────── Tour de jeu ─────────────────────────────

    void tick() {
        ticks++;
        for (Place pl : places.values()) {
            if (pl.cells != null) {
                build(pl);
                continue;
            }
            if (!pl.open) {
                continue;
            }
            if (pl.visits.isEmpty() && pl.waiting.isEmpty()) {
                if (++pl.empty > LINGER) {
                    close(pl);
                }
                continue;
            }
            pl.empty = 0;
            if (ticks % 2 == 0) {
                double t = ticks / 20.0;
                for (Rig r : pl.rigs) {
                    switch (r.name()) {
                        case "portail" -> r.frame(r.yaw(), x -> x.rot("ring_a", 0, 0, t * 40).rot("ring_b", 0, 0, -t * 65).size("veil", 0.96 + 0.05 * Math.sin(t * 2.2)));
                        case "forge_doom" -> r.frame(r.yaw(), x -> x.rot("core", 0, t * 55, 0).move("core", 0, Math.sin(t * 1.5) * 1.6, 0));
                        default -> {
                        }
                    }
                }
            }
            if (pl.hall == Hall.MUSEUM) {
                plugin.museum().tick();
            }
            for (Visit v : List.copyOf(pl.visits.values())) {
                Player p = Bukkit.getPlayer(v.id);
                if (p != null && p.getWorld() == world()) {
                    guest(pl, v, p);
                }
            }
        }
    }

    private void build(Place pl) {
        World w = world();
        for (int n = 0; n < BLOCKS_PER_TICK && pl.cells.hasNext(); n++) {
            Blueprint.Cell c = pl.cells.next();
            w.getBlockAt(pl.ox + c.x(), Y + c.y(), c.z()).setBlockData(c.data(), false);
        }
        if (!pl.cells.hasNext()) {
            pl.cells = null;
            pl.built = true;
            dress(pl);
        }
    }

    private void guest(Place pl, Visit v, Player p) {
        v.ticks++;
        Location l = p.getLocation();
        double x = l.getX() - pl.ox;
        double door = pl.hall == Hall.THRONE ? 141.9 : 2.3;
        if (v.ticks > 30 && Math.abs(x - 0.5) < 1.5 && l.getZ() < door && l.getY() < Y + 3.5) {
            leave(p, false);
            return;
        }
        if (v.ticks % 10 == 0 && (l.getY() < Y - 6 || l.getY() > Y + 40 || Math.abs(x) > 34 || l.getZ() < pl.from() || l.getZ() > pl.length + 6)) {
            p.setFallDistance(0);
            dungeons.move(p, pl.entrance(0), ok -> {
            });
        }
        if (v.forge != null) {
            v.forge.tick();
        }
        if (pl.hall == Hall.THRONE && v.ticks % 40 == 0) {
            p.spawnParticle(Particle.DUST, l.clone().add(0, 3, 0), 10, 8, 2.5, 8, 0, Fx.dust(DoomGreen.RGB, 1));
            if (v.ticks % 120 == 0) {
                p.playSound(pl.loc(0.5, 2, 176), Sound.BLOCK_RESPAWN_ANCHOR_AMBIENT, 1.6f, 0.6f);
            }
        }
    }

    private static final class DoomGreen {
        static final int RGB = 0x3dff8e;
    }

    /** Il touche quelque chose dans cette salle. */
    boolean touch(Player p, Entity e) {
        Place pl = place(p);
        if (pl == null) {
            return false;
        }
        Visit v = pl.visits.get(p.getUniqueId());
        if (v.forge != null && v.forge.click(e)) {
            return true;
        }
        if (e.equals(v.throne)) {
            Doom doom = plugin.doom();
            String no = doom.trial(p);
            if (no != null) {
                p.sendActionBar(Text.mm("<#ff8f95>" + no));
                p.playSound(p, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, 0.8f, 0.6f);
            } else {
                p.playSound(p, Sound.BLOCK_END_PORTAL_SPAWN, 0.5f, 0.7f);
            }
            return true;
        }
        return pl.hall == Hall.MUSEUM && plugin.museum().touch(p, e);
    }

    /** Un objet montré debout dans une salle. */
    static ItemDisplay.ItemDisplayTransform standing() {
        return ItemDisplay.ItemDisplayTransform.FIXED;
    }
}
