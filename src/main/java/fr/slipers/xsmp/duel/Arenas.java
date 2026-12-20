package fr.slipers.xsmp.duel;

import fr.slipers.xsmp.XSMPPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Les arènes du lobby, dans leurs propres mondes vides (normal, Nether, End) : jamais dans les mondes du lobby, donc
 * personne n'y apparaît par hasard. Les mondes sont refaits à neuf à chaque démarrage ; une arène est construite la
 * première fois qu'on en a besoin (quelques milliers de blocs par tick), puis remise à neuf après chaque duel.
 */
public final class Arenas implements Listener {

    private static final int OPS_PER_TICK = 4000;
    private static final int SPACING = 160;

    private final XSMPPlugin plugin;
    private final List<Arena> all = new ArrayList<>();
    private final Deque<Job> jobs = new ArrayDeque<>();
    private BukkitTask task;

    private record Job(Arena arena, Iterator<Map.Entry<Arena.Pos, BlockData>> ops, Runnable done) {
    }

    public Arenas(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        // Les arènes repartent toujours de rien : le jeu enregistre quand même ces mondes à l'arrêt du serveur, et un
        // reste d'une ancienne version (décor, terrain) se retrouverait sur les trappes
        for (World.Environment env : List.of(World.Environment.NORMAL, World.Environment.NETHER, World.Environment.THE_END)) {
            String name = ArenaTheme.at(env, 0).worldName();
            if (Bukkit.getWorld(name) == null) {
                for (File dir : storage(name)) {
                    if (dir.isDirectory()) {
                        deleteFolder(dir);
                        plugin.getLogger().info("Arènes : ancien monde effacé (" + dir.getPath() + ").");
                    }
                }
            }
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        // Les 3 mondes des arènes sont créés au démarrage, un par seconde : créer un monde fige le serveur un instant,
        // mieux vaut que ce soit avant que les joueurs arrivent qu'au début d'un duel
        long delay = 40L;
        for (World.Environment env : List.of(World.Environment.NORMAL, World.Environment.NETHER, World.Environment.THE_END)) {
            ArenaTheme theme = ArenaTheme.at(env, 0);
            Bukkit.getScheduler().runTaskLater(plugin, () -> world(theme), delay);
            delay += 20L;
        }
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
        }
    }

    /** Où le jeu range ce monde : à côté du monde principal (avant), ou dans son dossier dimensions (Paper 26). */
    private static List<File> storage(String name) {
        List<File> list = new ArrayList<>();
        list.add(new File(Bukkit.getWorldContainer(), name));
        if (!Bukkit.getWorlds().isEmpty()) {
            File main = Bukkit.getWorlds().getFirst().getWorldFolder();
            list.add(new File(main, "dimensions" + File.separator + "minecraft" + File.separator + name));
        }
        return list;
    }

    private static void deleteFolder(File dir) {
        if (!dir.isDirectory()) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir.toPath())) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // fichier verrouillé : on fera avec
                }
            });
        } catch (IOException ignored) {
            // rien à effacer
        }
    }

    // ───────────────────────────── Mondes ─────────────────────────────

    private static final class Void extends ChunkGenerator {
        @Override
        public BiomeProvider getDefaultBiomeProvider(@NotNull WorldInfo info) {
            return new BiomeProvider() {
                @Override
                public @NotNull Biome getBiome(@NotNull WorldInfo w, int x, int y, int z) {
                    return ArenaTheme.at(w.getEnvironment(), x).biome;
                }

                @Override
                public @NotNull List<Biome> getBiomes(@NotNull WorldInfo w) {
                    List<Biome> list = new ArrayList<>();
                    for (ArenaTheme t : ArenaTheme.values()) {
                        if (t.environment == w.getEnvironment() && !list.contains(t.biome)) {
                            list.add(t.biome);
                        }
                    }
                    return list;
                }
            };
        }
    }

    World world(ArenaTheme theme) {
        World w = Bukkit.getWorld(theme.worldName());
        if (w != null) {
            return w;
        }
        w = new WorldCreator(theme.worldName()).generator(new Void()).environment(theme.environment).generateStructures(false).createWorld();
        if (w == null) {
            return null;
        }
        w.setDifficulty(Difficulty.NORMAL);
        w.setAutoSave(false);
        w.setSpawnLocation(new Location(w, 0, Arena.SURFACE, 0));
        w.setGameRule(GameRules.ADVANCE_TIME, false);
        w.setGameRule(GameRules.ADVANCE_WEATHER, false);
        w.setGameRule(GameRules.SPAWN_MOBS, false);
        w.setGameRule(GameRules.SPAWN_MONSTERS, false);
        w.setGameRule(GameRules.SPAWN_PHANTOMS, false);
        w.setGameRule(GameRules.SPAWN_PATROLS, false);
        w.setGameRule(GameRules.SPAWN_WANDERING_TRADERS, false);
        w.setGameRule(GameRules.SPAWN_WARDENS, false);
        w.setGameRule(GameRules.RANDOM_TICK_SPEED, 0); // ni neige qui fond, ni corail qui meurt, ni herbe qui pousse
        w.setGameRule(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, 0);
        w.setGameRule(GameRules.SHOW_DEATH_MESSAGES, false);
        w.setGameRule(GameRules.SHOW_ADVANCEMENT_MESSAGES, false);
        w.setGameRule(GameRules.LOCATOR_BAR, false);
        w.setGameRule(GameRules.KEEP_INVENTORY, true);
        w.setGameRule(GameRules.PVP, true);
        w.setGameRule(GameRules.BLOCK_DROPS, false);
        w.setGameRule(GameRules.ENTITY_DROPS, false);
        w.setGameRule(GameRules.MOB_GRIEFING, false);
        w.setGameRule(GameRules.IMMEDIATE_RESPAWN, true);
        w.setGameRule(GameRules.WATER_SOURCE_CONVERSION, false);
        w.setGameRule(GameRules.LAVA_SOURCE_CONVERSION, false);
        w.setGameRule(GameRules.PVP, true);
        try {
            w.setTime(6000);
        } catch (IllegalArgumentException ignored) {
            // Nether et End : pas d'horloge
        }
        w.setStorm(false);
        return w;
    }

    public boolean isArenaWorld(World w) {
        return w != null && w.getName().startsWith("xsmp_arenes");
    }

    // ───────────────────────────── Arènes ─────────────────────────────

    /** Une arène libre de ce thème, prête (construite au besoin) : {@code ready} est appelé quand on peut y aller. */
    public void acquire(ArenaTheme theme, boolean sumo, Consumer<Arena> ready) {
        for (Arena a : all) {
            if (a.theme == theme && a.sumo == sumo && !a.busy && a.ready) {
                a.busy = true;
                Bukkit.getScheduler().runTask(plugin, () -> ready.accept(a));
                return;
            }
        }
        World w = world(theme);
        if (w == null) {
            ready.accept(null);
            return;
        }
        int n = (int) all.stream().filter(a -> a.theme == theme).count();
        Arena a = new Arena(theme, sumo, w, theme.baseX() + n * SPACING, 0);
        a.busy = true;
        all.add(a);
        keepLoaded(a);
        jobs.add(new Job(a, a.plan().entrySet().iterator(), () -> {
            a.ready = true;
            ready.accept(a);
        }));
    }

    /** Garde chargés les tronçons de l'arène (le monde ne s'enregistre pas : sinon, ils repartiraient vides). */
    private void keepLoaded(Arena a) {
        int r = Arena.R + 8;
        for (int x = (a.cx - r) >> 4; x <= (a.cx + r) >> 4; x++) {
            for (int z = (a.cz - r) >> 4; z <= (a.cz + r) >> 4; z++) {
                a.world.addPluginChunkTicket(x, z, plugin);
            }
        }
    }

    /** Fin du duel : on enlève ce que les joueurs ont ajouté, les entités restées là, puis on repose le plan. */
    public void release(Arena a) {
        if (a == null) {
            return;
        }
        resetNow(a);
        Map<Arena.Pos, BlockData> plan = a.plan();
        jobs.add(new Job(a, plan.entrySet().iterator(), () -> a.busy = false));
    }

    /** Entre deux manches : blocs posés retirés tout de suite, arène refaite (sans attendre). */
    public void resetNow(Arena a) {
        for (Entity e : a.world.getEntities()) {
            if (!(e instanceof Player) && a.inside(e.getLocation()) && !(e instanceof org.bukkit.entity.Display)) {
                e.remove();
            }
        }
        Map<Arena.Pos, BlockData> plan = a.plan();
        for (Arena.Pos p : List.copyOf(a.touched)) {
            BlockData d = plan.get(p);
            Block b = a.world.getBlockAt(p.x(), p.y(), p.z());
            if (d != null) {
                b.setBlockData(d, false);
            } else if (!b.getType().isAir()) {
                b.setType(Material.AIR, false);
            }
        }
        a.touched.clear();
    }

    public Arena arenaAt(Location l) {
        if (l == null || !isArenaWorld(l.getWorld())) {
            return null;
        }
        for (Arena a : all) {
            if (a.inside(l)) {
                return a;
            }
        }
        return null;
    }

    private Arena arenaAt(Block b) {
        if (!isArenaWorld(b.getWorld())) {
            return null;
        }
        for (Arena a : all) {
            if (a.world == b.getWorld() && a.insideBlock(b.getX(), b.getZ())) {
                return a;
            }
        }
        return null;
    }

    private void tick() {
        int budget = OPS_PER_TICK;
        while (budget > 0 && !jobs.isEmpty()) {
            Job job = jobs.peek();
            while (budget > 0 && job.ops().hasNext()) {
                Map.Entry<Arena.Pos, BlockData> e = job.ops().next();
                Arena.Pos p = e.getKey();
                job.arena().world.getBlockAt(p.x(), p.y(), p.z()).setBlockData(e.getValue(), false);
                budget--;
            }
            if (!job.ops().hasNext()) {
                jobs.poll();
                try {
                    job.done().run();
                } catch (RuntimeException ex) {
                    plugin.getLogger().warning("Arène : " + ex);
                }
            }
        }
    }

    // ───────────────────────────── Ce qui change pendant un duel ─────────────────────────────

    /** Un joueur a posé ou cassé ce bloc (autorisé par le duel) : à remettre en fin de duel. */
    public void touch(Block b) {
        Arena a = arenaAt(b);
        if (a != null) {
            a.touched.add(new Arena.Pos(b.getX(), b.getY(), b.getZ()));
        }
    }

    /** Ce bloc fait-il partie de ce que les joueurs ont posé (cassable) ? */
    public boolean placed(Block b) {
        Arena a = arenaAt(b);
        return a != null && a.touched.contains(new Arena.Pos(b.getX(), b.getY(), b.getZ()))
                && !a.plan().containsKey(new Arena.Pos(b.getX(), b.getY(), b.getZ()));
    }

    @EventHandler(ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        if (isArenaWorld(event.getBlock().getWorld())) {
            touch(event.getToBlock());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onForm(BlockFormEvent event) {
        if (isArenaWorld(event.getBlock().getWorld())) {
            touch(event.getBlock());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFade(BlockFadeEvent event) {
        if (isArenaWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent event) {
        if (isArenaWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (isArenaWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent event) {
        if (isArenaWorld(event.getBlock().getWorld()) && event.getCause() != BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDecay(LeavesDecayEvent event) {
        if (isArenaWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFall(EntityChangeBlockEvent event) {
        if (isArenaWorld(event.getBlock().getWorld()) && !(event.getEntity() instanceof Player)) {
            event.setCancelled(true);
        }
    }

    /** Explosions (cristaux) : elles ne cassent que ce que les joueurs ont posé. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        if (isArenaWorld(event.getLocation().getWorld())) {
            event.blockList().removeIf(b -> !placed(b));
            event.blockList().forEach(this::touch);
            event.setYield(0);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        if (isArenaWorld(event.getBlock().getWorld())) {
            event.blockList().removeIf(b -> !placed(b));
            event.blockList().forEach(this::touch);
            event.setYield(0);
        }
    }
}
