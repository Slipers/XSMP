package fr.slipers.xsmp.minigame;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.gui.HoloBoard;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Un exemplaire d'une map, prêt à jouer : ses tronçons restent en mémoire tant qu'il sert, avec ses néons, ses panneaux et
 * ses anneaux. Les courses se partagent le même ; chaque partie sur un sol qui se casse a le sien.
 */
final class Ground {

    /** Un anneau de la course en élytres : bien visible quand c'est le prochain, discret quand il vient après. */
    static final class Gate {
        final HoloBoard near;
        final HoloBoard far;

        Gate(HoloBoard near, HoloBoard far) {
            this.near = near;
            this.far = far;
        }
    }

    /** Blocs par unité de menu : l'anneau (0,6875 unité) entoure alors le passage. */
    private static final double RING_UNIT = 0.6875;
    private static final int PARADE = 8;

    final Stage stage;
    final int copy;
    final World world;
    final int ox;
    final int oz;
    private final XSMPPlugin plugin;
    Plan plan;
    final List<Gate> gates = new ArrayList<>();
    private Scenery scenery;
    private int[] columns = {};
    private int loaded;
    private boolean ready;
    private boolean closed;
    private boolean loading;
    private record Wait(Runnable then, Consumer<String> failed) {
    }
    private final List<Wait> waiting = new ArrayList<>();
    /** Pour le survol d'arrivée, cherchés une seule fois : le tour des plateaux (rayon, hauteur), le début du parcours. */
    double[] tour;
    List<org.bukkit.util.Vector> way;
    /** Parties qui s'en servent, et depuis quand plus aucune. */
    int users;
    long idleSince = System.currentTimeMillis();

    Ground(XSMPPlugin plugin, World world, Stage stage, int copy) {
        this.plugin = plugin;
        this.world = world;
        this.stage = stage;
        this.copy = copy;
        this.ox = stage.ox();
        this.oz = copy * Stage.COPIES_SPACING;
    }

    double progress() {
        return ready ? 1 : columns.length == 0 ? 0.03 : 0.05 + 0.95 * loaded / (columns.length / 2.0);
    }

    boolean ready() {
        return ready;
    }

    /** Prépare la map (dessin, tronçons, décor lumineux), puis lance la suite sur le fil principal. */
    void open(Runnable then, Consumer<String> failed) {
        if (ready) {
            then.run();
            return;
        }
        waiting.add(new Wait(then, failed));
        if (loading) {
            return;
        }
        loading = true;
        MiniWorld.Sketch sketch = MiniWorld.sketch(stage);
        CompletableFuture.supplyAsync(() -> sketch.canvas().columns()).whenComplete((cols, e) -> main(() -> {
            if (e != null) {
                fail(e);
            } else {
                plan = sketch.plan();
                columns = cols;
                load();
            }
        }));
    }

    private void main(Runnable r) {
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, r);
        }
    }

    private void fail(Throwable e) {
        plugin.getLogger().warning("Mini-jeux, map " + stage.key + " : " + e);
        List<Wait> all = List.copyOf(waiting);
        close();
        all.forEach(w -> w.failed().accept("La map ne se prépare pas, réessaie."));
    }

    private void load() {
        int total = columns.length / 2;
        for (int i = 0; i < total; i++) {
            int cx = columns[i * 2] + (ox >> 4);
            int cz = columns[i * 2 + 1] + (oz >> 4);
            world.getChunkAtAsync(cx, cz).whenComplete((c, e) -> {
                if (closed) {
                    return;
                }
                if (e != null) {
                    main(() -> {
                        if (!closed) {
                            fail(e);
                        }
                    });
                    return;
                }
                world.addPluginChunkTicket(cx, cz, plugin);
                if (++loaded == total) {
                    main(this::finish);
                }
            });
        }
    }

    private void finish() {
        if (closed || ready) {
            return;
        }
        scenery = new Scenery(world, plan, ox, oz, d -> d.setPersistent(false));
        for (Plan.Ring r : plan.rings) {
            float yaw = (float) Math.toDegrees(Math.atan2(r.dx(), -r.dz())); // face à celui qui arrive
            Location at = new Location(world, ox + r.x(), r.y(), oz + r.z(), yaw, 0);
            double unit = r.r() * 2.2 / RING_UNIT;
            HoloBoard near = new HoloBoard(at, unit, Ground::hidden);
            near.spin(near.image(0, 0, 0, "anneau", rgb(stage.color), 1), 18, 10);
            near.spin(near.image(0, 0, 0.004, "anneau_fin", Color.WHITE, 1.16), -30, 10);
            HoloBoard far = new HoloBoard(at, unit, Ground::hidden);
            far.image(0, 0, 0, "anneau_fin", Color.fromRGB(0x9fb0cc), 1.2);
            gates.add(new Gate(near, far));
        }
        ready = true;
        List<Wait> all = List.copyOf(waiting);
        waiting.clear();
        all.forEach(w -> w.then().run());
    }

    private static void hidden(Display d) {
        d.setVisibleByDefault(false);
        d.setViewRange(6);
    }

    static Color rgb(String hex) {
        return Color.fromRGB(Integer.parseInt(hex.substring(1), 16));
    }

    /** Tous les tronçons de la map. */
    long[] area() {
        long[] all = new long[columns.length / 2];
        for (int i = 0; i < all.length; i++) {
            all[i] = Chunk.getChunkKey(columns[i * 2] + (ox >> 4), columns[i * 2 + 1] + (oz >> 4));
        }
        return all;
    }

    /** Pendant le survol, les premiers anneaux brillent tous pour lui. */
    void parade(Player p) {
        for (int i = 0; i < Math.min(PARADE, gates.size()); i++) {
            show(p, gates.get(i).near, true);
        }
    }

    /** Montre à ce joueur le prochain anneau et les deux d'après ({@code next} : −1 pour tout cacher). */
    void gates(Player p, int next) {
        for (int i = 0; i < gates.size(); i++) {
            Gate g = gates.get(i);
            show(p, g.near, next >= 0 && i == next);
            show(p, g.far, next >= 0 && (i == next + 1 || i == next + 2));
        }
    }

    private void show(Player p, HoloBoard b, boolean on) {
        b.displays().forEach(d -> {
            if (on) {
                p.showEntity(plugin, d);
            } else {
                p.hideEntity(plugin, d);
            }
        });
    }

    void tick() {
        if (!ready || users == 0) {
            return;
        }
        scenery.boards.forEach(HoloBoard::tick);
        gates.forEach(g -> g.near.tick());
    }

    void close() {
        closed = true;
        ready = false;
        waiting.clear();
        if (scenery != null) {
            scenery.remove();
        }
        gates.forEach(g -> {
            g.near.remove();
            g.far.remove();
        });
        gates.clear();
        for (int i = 0; i + 1 < columns.length; i += 2) {
            world.removePluginChunkTicket(columns[i] + (ox >> 4), columns[i + 1] + (oz >> 4), plugin);
        }
    }
}
