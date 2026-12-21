package fr.slipers.xsmp.duel;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.VoidGenerator;
import fr.slipers.xsmp.util.VoidWorlds;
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
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.generator.BiomeProvider;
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
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Les arènes du lobby, dans leurs propres mondes vides (normal, Nether, End) : jamais dans les mondes du lobby, donc
 * personne n'y apparaît par hasard. Les mondes sont refaits à neuf à chaque démarrage ; une arène est construite la
 * première fois qu'on en a besoin (quelques milliers de blocs par tick), puis remise à neuf après chaque duel.
 */
public final class Arenas implements Listener {

    private static final int OPS_PER_TICK = 4000;
    /** Pas plus de ce temps par tick à poser des blocs (en ns) : les autres duels ne doivent rien sentir. */
    private static final long TIME_PER_TICK = 15_000_000L;
    private static final int SPACING = 160;
    /** Entre deux exemplaires d'une grande carte (on ne voit pas l'autre à l'horizon). */
    private static final int WIDE_SPACING = 480;

    /** Les plateformes de sumo, à l'écart : une arène reprend la place d'une autre oubliée, qui doit être la même. */
    private static final int SUMO_Z = 2048;

    /** Arènes libres gardées prêtes ; au-delà, la plus ancienne est oubliée (elle se reconstruit en quelques instants). */
    private static final int KEEP_READY = 2;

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
        // reste d'une ancienne version (décor, terrain) se retrouverait sur les trappes. Après une mise à jour à chaud,
        // les mondes de l'ancienne version sont encore ouverts : on en prend de tout neufs, et les anciens sont fermés
        ArenaTheme.series = VoidWorlds.freeSeries(ArenaTheme.WORLDS);
        for (String base : ArenaTheme.WORLDS) {
            for (int n = 1; n <= Math.max(9, ArenaTheme.series); n++) {
                erase(VoidWorlds.name(base, n));
            }
        }
        VoidWorlds.retire(plugin, ArenaTheme.WORLDS, ArenaTheme.series, this::erase);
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

    /** Efface ce monde d'arènes du disque, s'il n'est pas ouvert. */
    private void erase(String name) {
        if (Bukkit.getWorld(name) != null) {
            return;
        }
        for (File dir : storage(name)) {
            if (dir.isDirectory()) {
                deleteFolder(dir);
                plugin.getLogger().info("Arènes : ancien monde effacé (" + dir.getPath() + ").");
            }
        }
    }

    /** Où le jeu range ce monde : à côté du monde principal (avant), ou dans son dossier dimensions (Paper 26). */
    private static List<File> storage(String name) {
        List<File> list = new ArrayList<>();
        list.add(new File(Bukkit.getWorldContainer(), name));
        if (!Bukkit.getWorlds().isEmpty()) {
            File main = Bukkit.getWorlds().getFirst().getWorldFolder();
            list.add(new File(main, "dimensions" + File.separator + "minecraft" + File.separator + name));
            // Les derniers Paper donnent directement world/dimensions/minecraft/overworld : le nôtre est juste à côté
            if (main.getParentFile() != null && main.getParentFile().getName().equals("minecraft")) {
                list.add(new File(main.getParentFile(), name));
            }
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

    private static final class Void extends VoidGenerator {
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
        w.setAutoSave(true); // sans enregistrement, le jeu ne décharge jamais un tronçon : la mémoire se remplit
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

    /**
     * Une arène libre de ce thème, prête (construite au besoin) : {@code ready} est appelé quand on peut y aller. Renvoie
     * celle qui se prépare (null si c'est impossible), pour suivre son avancement.
     */
    public Arena acquire(ArenaTheme theme, boolean sumo, Consumer<Arena> ready) {
        for (Arena a : all) {
            if (a.theme == theme && a.sumo == sumo && !a.busy && a.ready) {
                a.busy = true;
                Bukkit.getScheduler().runTask(plugin, () -> ready.accept(a));
                return a;
            }
        }
        World w = world(theme);
        if (w == null) {
            ready.accept(null);
            return null;
        }
        // La première place libre de ce thème (une arène oubliée laisse la sienne)
        ArenaTheme.Model model = theme.model(sumo);
        int step = model != null && model.caged() ? WIDE_SPACING : SPACING;
        int x = theme.baseX();
        while (taken(theme, sumo, x, step)) {
            x += step;
        }
        Arena a = new Arena(theme, sumo, w, x, sumo ? SUMO_Z : 0);
        a.busy = true;
        all.add(a);
        // Le plan et les tronçons se préparent à côté : une grande carte figerait le serveur une demi-seconde
        CompletableFuture<?> plan = CompletableFuture.supplyAsync(a::plan);
        CompletableFuture.allOf(keepLoaded(a), plan).whenComplete((ok, ex) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (ex != null) {
                plugin.getLogger().warning("Arène " + theme.label + " : " + ex);
                all.remove(a);
                ready.accept(null);
                return;
            }
            a.toBuild = a.plan().size();
            jobs.add(new Job(a, a.plan().entrySet().iterator(), () -> {
                a.dress();
                a.ready = true;
                ready.accept(a);
            }));
        }));
        return a;
    }

    /** Une arène de ce thème est-elle à moins de {@code step} blocs de cette place ? */
    private boolean taken(ArenaTheme theme, boolean sumo, int x, int step) {
        return all.stream().anyMatch(a -> a.theme == theme && a.sumo == sumo && Math.abs(a.cx - x) < step);
    }

    /** Trop d'arènes libres : les plus anciennement utilisées rendent leur mémoire et leurs tronçons. */
    private void trim() {
        List<Arena> idle = new ArrayList<>(all.stream().filter(a -> a.ready && !a.busy).sorted(Comparator.comparingLong(a -> a.used)).toList());
        while (idle.size() > KEEP_READY) {
            Arena a = idle.removeFirst();
            all.remove(a);
            int r = a.reach() + 8;
            for (int x = (a.cx - r) >> 4; x <= (a.cx + r) >> 4; x++) {
                for (int z = (a.cz - r) >> 4; z <= (a.cz + r) >> 4; z++) {
                    a.world.removePluginChunkTicket(x, z, plugin);
                }
            }
        }
    }

    /** Garde chargés les tronçons de l'arène, tant qu'elle est prête. */
    private CompletableFuture<?> keepLoaded(Arena a) {
        List<CompletableFuture<?>> chunks = new ArrayList<>();
        int r = a.reach() + 8;
        for (int x = (a.cx - r) >> 4; x <= (a.cx + r) >> 4; x++) {
            for (int z = (a.cz - r) >> 4; z <= (a.cz + r) >> 4; z++) {
                int cx = x;
                int cz = z;
                chunks.add(a.world.getChunkAtAsync(cx, cz).thenAccept(c -> a.world.addPluginChunkTicket(cx, cz, plugin)));
            }
        }
        return CompletableFuture.allOf(chunks.toArray(CompletableFuture[]::new));
    }

    /** Fin du duel : on enlève ce que les joueurs ont ajouté, les entités restées là, puis on repose le plan. */
    public void release(Arena a) {
        if (a == null) {
            return;
        }
        resetNow(a);
        Map<Arena.Pos, BlockData> plan = a.plan();
        jobs.add(new Job(a, plan.entrySet().iterator(), () -> {
            a.busy = false;
            a.used = System.nanoTime();
            trim();
        }));
    }

    /** Entre deux manches : blocs posés retirés tout de suite, arène refaite (sans attendre). */
    public void resetNow(Arena a) {
        for (Entity e : a.world.getEntities()) {
            if (!(e instanceof Player) && !e.getScoreboardTags().contains(Bot.TAG) && a.inside(e.getLocation()) && !(e instanceof org.bukkit.entity.Display)) {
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
        long end = System.nanoTime() + TIME_PER_TICK;
        while (budget > 0 && !jobs.isEmpty()) {
            Job job = jobs.peek();
            while (budget > 0 && job.ops().hasNext()) {
                Map.Entry<Arena.Pos, BlockData> e = job.ops().next();
                Arena.Pos p = e.getKey();
                job.arena().world.getBlockAt(p.x(), p.y(), p.z()).setBlockData(e.getValue(), false);
                job.arena().built++;
                budget--;
                if ((budget & 63) == 0 && System.nanoTime() > end) {
                    budget = 0;
                }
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

    // ───────────────────────────── Vérification (/xsmp arenes) ─────────────────────────────

    /** Différences entre une arène et son plan : blocs en trop (par sorte), blocs manquants ou changés. */
    private record Check(Map<Arena.Pos, BlockData> fix, Map<Material, Integer> extra, int extraCount, int missing) {
    }

    /**
     * Compare chaque arène construite à son plan, bloc par bloc, dans toute sa zone et toute la hauteur du monde :
     * terrain naturel, restes d'une ancienne version, blocs perdus. Les arènes libres sont réparées tout de suite ;
     * celles en plein duel sont seulement signalées. {@code say} reçoit le compte rendu (une ligne par arène, puis le
     * total).
     */
    public void verify(Consumer<String> say) {
        List<Arena> list = all.stream().filter(a -> a.ready).toList();
        if (list.isEmpty()) {
            say.accept("<gray>Aucune arène construite pour le moment : chacune se construit au premier duel sur sa map.");
            say.accept("<gray>Arènes vérifiées : <white>0</white>, blocs en trop : <white>0</white>, manquants : <white>0</white>.");
            return;
        }
        say.accept("<gray>Vérification de <white>" + list.size() + "</white> arène" + (list.size() > 1 ? "s" : "") + "…");
        List<CompletableFuture<int[]>> all = new ArrayList<>();
        for (Arena a : list) {
            int r = a.reach() + 8;
            Map<Long, org.bukkit.ChunkSnapshot> shots = new java.util.HashMap<>();
            for (int x = (a.cx - r) >> 4; x <= (a.cx + r) >> 4; x++) {
                for (int z = (a.cz - r) >> 4; z <= (a.cz + r) >> 4; z++) {
                    // Les tronçons d'une arène construite restent chargés (voir keepLoaded)
                    shots.put(key(x, z), a.world.getChunkAt(x, z).getChunkSnapshot(true, false, false));
                }
            }
            List<Arena> near = this.all.stream().filter(o -> o != a && o.world == a.world).toList();
            int minY = a.world.getMinHeight();
            boolean free = !a.busy;
            CompletableFuture<int[]> done = new CompletableFuture<>();
            all.add(done);
            CompletableFuture.supplyAsync(() -> compare(a, near, shots, r, minY)).whenComplete((c, ex) -> Bukkit.getScheduler().runTask(plugin, () -> {
                if (ex != null || c == null) {
                    say.accept("<red>" + a.theme.label + " : vérification impossible (" + ex + ").");
                    done.complete(new int[]{0, 0});
                    return;
                }
                String where = a.theme.label + (a.sumo ? " (sumo)" : "") + " <dark_gray>x " + a.cx;
                if (c.fix().isEmpty()) {
                    say.accept("<green>✔ <white>" + where + "</white> <gray>: conforme.");
                } else {
                    StringBuilder kinds = new StringBuilder();
                    c.extra().entrySet().stream().sorted((p, q) -> q.getValue() - p.getValue()).limit(4)
                            .forEach(e -> kinds.append(kinds.isEmpty() ? "" : ", ").append(e.getKey().getKey().getKey()).append(" ×").append(e.getValue()));
                    boolean repair = free && !a.busy;
                    say.accept("<yellow>⚠ <white>" + where + "</white> <gray>: <white>" + c.extraCount() + "</white> bloc" + (c.extraCount() > 1 ? "s" : "")
                            + " en trop" + (kinds.isEmpty() ? "" : " <dark_gray>(" + kinds + ")") + "<gray>, <white>" + c.missing() + "</white> manquant"
                            + (c.missing() > 1 ? "s" : "") + " ou changé" + (c.missing() > 1 ? "s" : "") + (repair ? " <green>→ réparée." : " <gray>(en plein duel : refais la vérification après)."));
                    plugin.getLogger().warning("Arène " + a.theme.label + " (x " + a.cx + ") : " + c.extraCount() + " blocs en trop, " + c.missing() + " manquants"
                            + (repair ? ", réparée." : "."));
                    if (repair) {
                        a.busy = true;
                        jobs.add(new Job(a, c.fix().entrySet().iterator(), () -> {
                            a.dress();
                            a.busy = false;
                        }));
                    }
                }
                done.complete(new int[]{c.extraCount(), c.missing()});
            }));
        }
        CompletableFuture.allOf(all.toArray(CompletableFuture[]::new)).thenRun(() -> Bukkit.getScheduler().runTask(plugin, () -> {
            int extra = all.stream().mapToInt(f -> f.join()[0]).sum();
            int missing = all.stream().mapToInt(f -> f.join()[1]).sum();
            say.accept("<gray>Arènes vérifiées : <white>" + list.size() + "</white>, blocs en trop : <white>" + extra + "</white>, manquants : <white>" + missing + "</white>.");
        }));
    }

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    /** Sur un autre fil : chaque colonne de la zone, du bas du monde jusqu'à son plus haut bloc. */
    private static Check compare(Arena a, List<Arena> near, Map<Long, org.bukkit.ChunkSnapshot> shots, int r, int minY) {
        Map<Arena.Pos, BlockData> plan = a.plan();
        Map<Arena.Pos, BlockData> fix = new java.util.LinkedHashMap<>();
        Map<Material, Integer> extra = new java.util.EnumMap<>(Material.class);
        BlockData air = Material.AIR.createBlockData();
        int extraCount = 0;
        int missing = 0;
        for (int x = a.cx - r; x <= a.cx + r; x++) {
            for (int z = a.cz - r; z <= a.cz + r; z++) {
                org.bukkit.ChunkSnapshot s = shots.get(key(x >> 4, z >> 4));
                if (s == null) {
                    continue;
                }
                int top = s.getHighestBlockYAt(x & 15, z & 15);
                for (int y = minY; y <= top; y++) {
                    Material have = s.getBlockType(x & 15, y, z & 15);
                    if (have.isAir()) {
                        continue;
                    }
                    Arena.Pos p = new Arena.Pos(x, y, z);
                    if (plan.containsKey(p) || near.stream().anyMatch(o -> o.plan().containsKey(p))) {
                        continue;
                    }
                    fix.put(p, air);
                    extra.merge(have, 1, Integer::sum);
                    extraCount++;
                }
            }
        }
        for (Map.Entry<Arena.Pos, BlockData> e : plan.entrySet()) {
            Arena.Pos p = e.getKey();
            org.bukkit.ChunkSnapshot s = shots.get(key(p.x() >> 4, p.z() >> 4));
            if (s == null || p.y() < minY) {
                continue;
            }
            Material have = s.getBlockType(p.x() & 15, p.y(), p.z() & 15);
            Material want = e.getValue().getMaterial();
            if (have != want && !(have.isAir() && want.isAir())) {
                fix.put(p, e.getValue());
                if (!want.isAir()) {
                    missing++;
                } else {
                    extra.merge(have, 1, Integer::sum);
                    extraCount++;
                }
            }
        }
        return new Check(fix, extra, extraCount, missing);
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
        Arena.Pos pos = new Arena.Pos(b.getX(), b.getY(), b.getZ());
        if (a == null || !a.touched.contains(pos)) {
            return false;
        }
        // Posé à la place d'une herbe ou d'un vide du plan : cassable aussi
        BlockData d = a.plan().get(pos);
        return d == null || d.getMaterial() != b.getType();
    }

    @EventHandler(ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        if (!isArenaWorld(event.getBlock().getWorld())) {
            return;
        }
        // Un liquide qui sort de l'arène ne serait jamais nettoyé
        if (arenaAt(event.getToBlock()) == null) {
            event.setCancelled(true);
        } else {
            touch(event.getToBlock());
        }
    }

    /** Portes, lits, grandes plantes : l'autre moitié se nettoie aussi. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMultiPlace(BlockMultiPlaceEvent event) {
        if (isArenaWorld(event.getBlock().getWorld())) {
            event.getReplacedBlockStates().forEach(s -> touch(s.getBlock()));
        }
    }

    // Stuff du SMP : rien ne déplace ni ne crée de blocs hors de ce qui est suivi

    @EventHandler(ignoreCancelled = true)
    public void onPush(BlockPistonExtendEvent event) {
        if (isArenaWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPull(BlockPistonRetractEvent event) {
        if (isArenaWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        if (isArenaWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFertilize(BlockFertilizeEvent event) {
        if (isArenaWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onGrow(StructureGrowEvent event) {
        if (isArenaWorld(event.getWorld())) {
            event.setCancelled(true);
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
