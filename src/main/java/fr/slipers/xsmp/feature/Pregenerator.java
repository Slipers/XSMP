package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Pré-génération des chunks (/xsmp optimiser &lt;rayon&gt;) : génère à l'avance tous les chunks d'un carré autour du
 * spawn, en spirale, pour que les joueurs n'aient plus à attendre (ni à faire laguer) la création du terrain.
 * <p>
 * Tourne aussi avec des joueurs connectés : le rythme s'adapte au temps de calcul d'un tick (mspt). La progression est
 * gardée dans pregeneration.yml et reprend toute seule après un redémarrage. Les admins la suivent dans une boss bar.
 */
public final class Pregenerator {

    private static final String FILE = "pregeneration.yml";
    /** Rayon maximal accepté, en blocs. */
    public static final int MAX_RADIUS = 20_000;
    /** Vérifications « déjà généré ? » au plus par tick (lecture des fichiers de région). */
    private static final int CHECKS_PER_TICK = 200;

    /** Un travail de pré-génération : carré de {@code radius} chunks autour du chunk (cx, cz). */
    public record Job(String world, int cx, int cz, int radius) {
        public long total() {
            long side = 2L * radius + 1;
            return side * side;
        }
    }

    private final XSMPPlugin plugin;
    private Job job;
    private Spiral spiral;
    private boolean paused;
    private BukkitTask task;
    private BossBar bar;
    private final Set<UUID> barHidden = new HashSet<>();
    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicLong generated = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private long processedBase;
    private long existing;
    private int limit = 8;
    private long ticks;
    private long lastProcessed;
    private double rate;
    private int lastLoggedStep = -1;

    public Pregenerator(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    // ───────────────────────── Cycle de vie ─────────────────────────

    /** Reprend la pré-génération laissée en cours (30 s après le démarrage, le temps que tout se charge). */
    public void start() {
        load();
        if (job != null && !paused) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (job != null && !paused && task == null) {
                    plugin.getLogger().info("Pré-génération reprise : " + describe() + ".");
                    run();
                }
            }, 600L);
        }
    }

    public void shutdown() {
        stopTask();
        if (job != null) {
            save();
        }
        hideBar();
    }

    // ───────────────────────── Commandes ─────────────────────────

    /** Lance une pré-génération. Renvoie un message d'erreur, ou null si c'est parti. */
    public String begin(World world, int radiusBlocks) {
        if (job != null) {
            return "Une pré-génération est déjà en cours (" + describe() + "). Arrête-la d'abord.";
        }
        if (radiusBlocks < 16 || radiusBlocks > MAX_RADIUS) {
            return "Rayon entre 16 et " + MAX_RADIUS + " blocs.";
        }
        Location center = world.getSpawnLocation();
        WorldBorder border = world.getWorldBorder();
        int radius = (radiusBlocks + 15) >> 4;
        String clamped = null;
        if (border.getSize() < 1_000_000) {
            // Bordure posée : on ne génère pas au-delà (centre et rayon de la bordure)
            center = border.getCenter();
            int borderRadius = (int) Math.ceil(border.getSize() / 2 / 16);
            if (radius > borderRadius) {
                radius = borderRadius;
                clamped = "limité à la bordure du monde";
            }
        }
        job = new Job(world.getName(), center.getBlockX() >> 4, center.getBlockZ() >> 4, radius);
        spiral = new Spiral();
        processedBase = 0;
        existing = 0;
        generated.set(0);
        failed.set(0);
        paused = false;
        lastLoggedStep = -1;
        rate = 0;
        lastProcessed = 0;
        save();
        plugin.getLogger().info("Pré-génération lancée : " + describe() + (clamped != null ? " (" + clamped + ")" : "") + ".");
        run();
        return null;
    }

    public boolean pause() {
        if (job == null || paused) {
            return false;
        }
        paused = true;
        stopTask();
        save();
        updateBar();
        plugin.getLogger().info("Pré-génération en pause à " + percent() + " %.");
        return true;
    }

    public boolean resume() {
        if (job == null || !paused) {
            return false;
        }
        paused = false;
        save();
        run();
        plugin.getLogger().info("Pré-génération reprise à " + percent() + " %.");
        return true;
    }

    public boolean cancel() {
        if (job == null) {
            return false;
        }
        stopTask();
        plugin.getLogger().info("Pré-génération arrêtée à " + percent() + " % (" + describe() + ").");
        job = null;
        spiral = null;
        hideBar();
        new File(plugin.getDataFolder(), FILE).delete();
        return true;
    }

    /** L'admin cache ou réaffiche la boss bar de la pré-génération (pour lui seul). Renvoie true si elle est visible. */
    public boolean toggleBar(Player player) {
        boolean visible = !barHidden.remove(player.getUniqueId());
        if (visible) {
            barHidden.add(player.getUniqueId());
            if (bar != null) {
                player.hideBossBar(bar);
            }
        } else {
            updateBar();
        }
        return !visible;
    }

    // ───────────────────────── État ─────────────────────────

    public boolean running() {
        return job != null;
    }

    public boolean paused() {
        return paused;
    }

    public Job job() {
        return job;
    }

    public long processed() {
        return spiral == null ? 0 : processedBase + spiral.index - inFlight.get();
    }

    public int percent() {
        return job == null ? 0 : (int) Math.min(100, processed() * 100 / Math.max(1, job.total()));
    }

    /** Chunks traités par seconde (moyenne glissante). */
    public double rate() {
        return rate;
    }

    public long remainingSeconds() {
        if (job == null || rate < 0.5) {
            return -1;
        }
        return (long) ((job.total() - processed()) / rate);
    }

    public long generated() {
        return generated.get();
    }

    public long existing() {
        return existing;
    }

    /** « monde, carré de 6 000 blocs autour de 0 0 ». */
    public String describe() {
        if (job == null) {
            return "aucune";
        }
        int side = (2 * job.radius + 1) * 16;
        return job.world + ", carré de " + SurvivalStats.thousands(side) + " blocs autour de " + (job.cx * 16 + 8) + " " + (job.cz * 16 + 8);
    }

    /** Lignes d'état (MiniMessage) pour la commande et le menu. */
    public java.util.List<String> statusLines() {
        java.util.List<String> lines = new java.util.ArrayList<>();
        if (job == null) {
            lines.add("<gray>Aucune pré-génération en cours.");
            return lines;
        }
        lines.add("<gray>Zone : <white>" + Text.escape(describe()));
        lines.add("<gray>Avancement : <white>" + percent() + " %</white> <dark_gray>(" + SurvivalStats.thousands(processed()) + " / "
                + SurvivalStats.thousands(job.total()) + " chunks)");
        lines.add("<gray>Générés : <white>" + SurvivalStats.thousands(generated()) + "</white> <dark_gray>· déjà là : " + SurvivalStats.thousands(existing)
                + (failed.get() > 0 ? " · erreurs : " + failed.get() : ""));
        if (paused) {
            lines.add("<gold>⏸ En pause");
        } else {
            long left = remainingSeconds();
            lines.add("<gray>Vitesse : <white>" + Math.round(rate) + " chunks/s</white>" + (left >= 0 ? " <dark_gray>· reste environ " + Durations.formatLong(left) : "")
                    + " <dark_gray>· " + limit + " en parallèle");
        }
        return lines;
    }

    // ───────────────────────── Génération ─────────────────────────

    private void run() {
        stopTask();
        ticks = 0;
        lastProcessed = processed();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        updateBar();
    }

    private void stopTask() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    private void tick() {
        if (job == null || paused) {
            stopTask();
            return;
        }
        World world = Bukkit.getWorld(job.world);
        if (world == null) {
            plugin.getLogger().warning("Pré-génération en pause : le monde " + job.world + " n'est pas chargé.");
            pause();
            return;
        }
        ticks++;
        if (ticks % 20 == 0) {
            adapt();
        }
        int checks = 0;
        while (inFlight.get() < limit && spiral.index < job.total() && checks < CHECKS_PER_TICK) {
            int x = job.cx + spiral.dx;
            int z = job.cz + spiral.dz;
            spiral.next();
            checks++;
            if (world.isChunkGenerated(x, z)) {
                existing++;
                continue;
            }
            inFlight.incrementAndGet();
            world.getChunkAtAsync(x, z, true).whenComplete((chunk, error) -> {
                if (error != null) {
                    failed.incrementAndGet();
                } else {
                    generated.incrementAndGet();
                }
                inFlight.decrementAndGet();
            });
        }
        if (spiral.index >= job.total() && inFlight.get() == 0) {
            finish();
            return;
        }
        if (ticks % 200 == 0) {
            save();
        }
        if (ticks % 20 == 0) {
            updateBar();
            int step = percent() / 10;
            if (step > lastLoggedStep) {
                lastLoggedStep = step;
                if (step > 0) {
                    plugin.getLogger().info("Pré-génération : " + percent() + " % (" + Math.round(rate) + " chunks/s).");
                }
            }
        }
    }

    /** Toutes les secondes : plus de chunks en parallèle si le serveur suit, moins s'il rame. */
    private void adapt() {
        long now = processed();
        double instant = now - lastProcessed;
        lastProcessed = now;
        rate = rate <= 0 ? instant : rate * 0.8 + instant * 0.2;
        double mspt = Bukkit.getServer().getAverageTickTime();
        boolean players = !Bukkit.getOnlinePlayers().isEmpty();
        int max = players ? 24 : 64;
        if (mspt > 50) {
            limit = 0;
        } else if (mspt > 42) {
            limit = Math.max(1, limit / 2);
        } else if (mspt < (players ? 30 : 40)) {
            limit = Math.min(max, Math.max(1, limit + (players ? 2 : 8)));
        }
        limit = Math.min(limit, max);
    }

    private void finish() {
        stopTask();
        String summary = describe();
        long made = generated.get();
        job = null;
        spiral = null;
        hideBar();
        new File(plugin.getDataFolder(), FILE).delete();
        String message = "<prefix><green>Pré-génération terminée</green> <gray>: " + Text.escape(summary) + " <dark_gray>(" + SurvivalStats.thousands(made) + " chunks créés)";
        plugin.getLogger().info("Pré-génération terminée : " + summary + " (" + made + " chunks créés).");
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission(Perms.ADMIN)) {
                Text.send(p, message);
            }
        }
    }

    // ───────────────────────── Boss bar ─────────────────────────

    private void updateBar() {
        if (job == null) {
            hideBar();
            return;
        }
        long left = remainingSeconds();
        String name = paused ? "<gold>⏸ Pré-génération en pause</gold> <gray>· " + percent() + " %"
                : "<green>Pré-génération</green> <white>" + percent() + " %</white> <gray>· " + Math.round(rate) + " chunks/s"
                + (left >= 0 ? " · reste " + Durations.formatLong(left) : "");
        float progress = (float) Math.min(1.0, processed() / (double) Math.max(1, job.total()));
        if (bar == null) {
            bar = BossBar.bossBar(Text.mm(name), progress, BossBar.Color.GREEN, BossBar.Overlay.PROGRESS);
        }
        bar.name(Text.mm(name));
        bar.progress(progress);
        bar.color(paused ? BossBar.Color.YELLOW : BossBar.Color.GREEN);
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission(Perms.ADMIN) && !barHidden.contains(p.getUniqueId())) {
                p.showBossBar(bar);
            } else {
                p.hideBossBar(bar);
            }
        }
    }

    private void hideBar() {
        if (bar != null) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.hideBossBar(bar);
            }
            bar = null;
        }
    }

    // ───────────────────────── Sauvegarde ─────────────────────────

    private void save() {
        if (job == null) {
            return;
        }
        YamlConfiguration yml = new YamlConfiguration();
        yml.options().setHeader(java.util.List.of("Pré-génération en cours (/xsmp optimiser <rayon>) : reprise automatique au démarrage."));
        yml.set("world", job.world);
        yml.set("center-x", job.cx);
        yml.set("center-z", job.cz);
        yml.set("radius", job.radius);
        // Marge : les chunks lancés mais pas encore finis seront refaits (ils sont vite passés s'ils existent déjà)
        yml.set("index", Math.max(0, processedBase + spiral.index - 128));
        yml.set("generated", generated.get());
        yml.set("existing", existing);
        yml.set("paused", paused);
        try {
            yml.save(new File(plugin.getDataFolder(), FILE));
        } catch (IOException e) {
            plugin.getLogger().warning("Impossible d'enregistrer " + FILE + " : " + e.getMessage());
        }
    }

    private void load() {
        File f = new File(plugin.getDataFolder(), FILE);
        if (!f.isFile()) {
            return;
        }
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(f);
        String world = yml.getString("world");
        int radius = yml.getInt("radius", 0);
        if (world == null || radius <= 0) {
            return;
        }
        job = new Job(world, yml.getInt("center-x"), yml.getInt("center-z"), radius);
        spiral = new Spiral();
        long index = Math.min(job.total(), Math.max(0, yml.getLong("index")));
        for (long i = 0; i < index; i++) {
            spiral.next();
        }
        processedBase = 0;
        generated.set(yml.getLong("generated"));
        existing = yml.getLong("existing");
        paused = yml.getBoolean("paused");
        lastLoggedStep = percent() / 10;
    }

    /** Lecture d'un rayon : « 3000 », « 3k », « 3 000 ». */
    public static int parseRadius(String input) {
        String s = input.toLowerCase(Locale.ROOT).replace(" ", "").replace("_", "");
        int mult = 1;
        if (s.endsWith("k")) {
            mult = 1000;
            s = s.substring(0, s.length() - 1);
        }
        try {
            return (int) Math.round(Double.parseDouble(s.replace(',', '.')) * mult);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * Spirale carrée autour de (0, 0) : le centre, puis chaque anneau k (8k chunks) en partant du coin (-k, -k).
     */
    static final class Spiral {
        long index;
        int dx;
        int dz;
        private int ring;
        private int side;
        private int step;

        void next() {
            index++;
            if (ring == 0) {
                ring = 1;
                side = 0;
                step = 0;
                dx = -1;
                dz = -1;
                return;
            }
            switch (side) {
                case 0 -> dx++;
                case 1 -> dz++;
                case 2 -> dx--;
                default -> dz--;
            }
            step++;
            if (step == 2 * ring) {
                step = 0;
                side++;
                if (side == 4) {
                    ring++;
                    side = 0;
                    dx = -ring;
                    dz = -ring;
                }
            }
        }
    }
}
