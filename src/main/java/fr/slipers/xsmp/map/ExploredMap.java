package fr.slipers.xsmp.map;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.event.packet.PlayerChunkLoadEvent;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.scheduler.BukkitTask;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Carte web personnelle (façon Dynmap) : chaque joueur ne voit que les chunks qu'il a lui-même chargés en jouant,
 * jamais la carte du serveur entier (ce serait de la triche). Le terrain est dessiné une seule fois pour tout le
 * serveur (1 pixel = 1 bloc, une image PNG par région de 32×32 chunks) ; à l'envoi, on efface tout ce que le
 * joueur n'a pas exploré. Le lien de chacun est privé (/carte) et la position affichée est seulement la sienne.
 */
public final class ExploredMap implements Listener {

    static final int REGION = 32;
    private static final int WORDS = REGION * REGION / 64;
    private static final int MAGIC = 0x58534d50;
    /** Couleur de l'eau sur les cartes du jeu. */
    private static final int WATER = 0x4040ff;
    private static final Pattern TILE = Pattern.compile("^/c/([A-Za-z0-9_-]{20,64})/t/([a-z0-9_-]{1,40})/(-?\\d{1,6})/(-?\\d{1,6})\\.png$");
    private static final Pattern PAGE = Pattern.compile("^/c/([A-Za-z0-9_-]{20,64})(/|/api)?$");

    /** Un monde affiché sur la carte. */
    public record MapWorld(String id, String name, String env) {
    }

    private record ChunkRef(String world, int x, int z) {
    }

    private record Painted(int cx, int cz, int[] argb) {
    }

    /** Un ami sur la carte d'un joueur. */
    record Marker(String name, String world, double x, double z) {
    }

    record Pos(String world, double x, double z, float yaw) {
    }

    /** Les chunks vus par un joueur : monde → région → 1 bit par chunk. */
    static final class Explored {
        final Map<String, Map<Long, long[]>> worlds = new HashMap<>();
        volatile long lastUse = System.currentTimeMillis();
        boolean dirty;

        synchronized void add(String world, int cx, int cz) {
            long[] bits = worlds.computeIfAbsent(world, k -> new HashMap<>()).computeIfAbsent(regionKey(cx >> 5, cz >> 5), k -> new long[WORDS]);
            int i = index(cx, cz);
            if ((bits[i >> 6] & (1L << (i & 63))) == 0) {
                bits[i >> 6] |= 1L << (i & 63);
                dirty = true;
            }
        }

        synchronized long[] bits(String world, long region) {
            Map<Long, long[]> w = worlds.get(world);
            long[] b = w == null ? null : w.get(region);
            return b == null ? null : b.clone();
        }

        synchronized List<Long> regions(String world) {
            Map<Long, long[]> w = worlds.get(world);
            return w == null ? List.of() : new ArrayList<>(w.keySet());
        }

        synchronized int chunks() {
            int n = 0;
            for (Map<Long, long[]> w : worlds.values()) {
                for (long[] b : w.values()) {
                    for (long l : b) {
                        n += Long.bitCount(l);
                    }
                }
            }
            return n;
        }
    }

    private final XSMPPlugin plugin;
    private final File root;
    private final File tilesDir;
    private final File playersDir;
    private final File linksFile;
    private final SecureRandom random = new SecureRandom();
    private final Object[] locks = new Object[64];

    private final Map<UUID, Explored> explored = new ConcurrentHashMap<>();
    private final Map<String, Map<Long, long[]>> rendered = new ConcurrentHashMap<>();
    private final Set<String> renderedDirty = ConcurrentHashMap.newKeySet();
    private final ConcurrentLinkedQueue<ChunkRef> queue = new ConcurrentLinkedQueue<>();
    private final Set<ChunkRef> queued = ConcurrentHashMap.newKeySet();
    private final Set<ChunkRef> modified = ConcurrentHashMap.newKeySet();
    /** Chunks dessinés pas encore écrits dans les images (thread de la carte seulement). */
    private final Map<String, Map<Long, List<Painted>>> pending = new HashMap<>();
    private final Map<String, UUID> owners = new ConcurrentHashMap<>();
    private final Map<UUID, String> tokens = new ConcurrentHashMap<>();
    private final Map<UUID, String> names = new ConcurrentHashMap<>();
    private final Map<UUID, Pos> positions = new ConcurrentHashMap<>();
    /** Pour chaque joueur, ses amis visibles sur sa carte (recalculé toutes les 5 s, lu par le serveur web). */
    private volatile Map<UUID, List<Marker>> friendMarkers = Map.of();
    private volatile List<MapWorld> worlds = List.of();
    private volatile String httpError;

    private ExecutorService worker;
    private HttpServer http;
    private BukkitTask tickTask;
    private BukkitTask slowTask;
    private byte[] page;
    private final GitHubMapSync github;
    private volatile boolean githubActive;

    public ExploredMap(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.root = new File(plugin.getDataFolder(), "carte");
        this.tilesDir = new File(root, "tuiles");
        this.playersDir = new File(root, "joueurs");
        this.linksFile = new File(root, "liens.yml");
        for (int i = 0; i < locks.length; i++) {
            locks[i] = new Object();
        }
        this.github = new GitHubMapSync(plugin, this, root);
    }

    // ───────────────────────────── Réglages ─────────────────────────────

    private FileConfiguration cfg() {
        return plugin.getConfig();
    }

    public boolean enabled() {
        return cfg().getBoolean("map.enabled", false);
    }

    public int port() {
        return Math.max(1, Math.min(65535, cfg().getInt("map.port", 8100)));
    }

    /** Adresse publique de la carte (ex. : http://mon-serveur.fr:8100) ; vide = devinée. */
    public String publicUrl() {
        String url = cfg().getString("map.url", "");
        if (url != null && !url.isBlank()) {
            url = url.strip();
            return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        }
        String ip = Bukkit.getIp();
        return "http://" + (ip == null || ip.isBlank() || ip.equals("0.0.0.0") ? "localhost" : ip) + ":" + port();
    }

    public boolean urlConfigured() {
        String url = cfg().getString("map.url", "");
        return url != null && !url.isBlank();
    }

    private int chunksPerTick() {
        return Math.max(1, Math.min(32, cfg().getInt("map.chunks-per-tick", 6)));
    }

    /** Cartes publiées sur GitHub (par défaut) plutôt que par le petit site du plugin. */
    public boolean onGitHub() {
        return !"SERVEUR".equalsIgnoreCase(cfg().getString("map.hosting", "GITHUB").strip());
    }

    /** La carte marche-t-elle ? Sinon {@link #error()} dit pourquoi. */
    public boolean running() {
        return githubActive ? github.error() == null : http != null;
    }

    public String error() {
        return githubActive ? github.error() : httpError;
    }

    // ───────────────────────────── GitHub (menus) ─────────────────────────────

    public String githubRepository() {
        return github.repository();
    }

    public int githubInterval() {
        return github.intervalMinutes();
    }

    public boolean githubConfigured() {
        return github.configured();
    }

    public long githubLastSync() {
        return github.lastSync();
    }

    public int githubLastUploads() {
        return github.lastUploads();
    }

    public int githubBacklog() {
        return github.backlog();
    }

    public boolean githubSyncing() {
        return github.syncing();
    }

    /** Envoie les cartes sur GitHub dans la minute. */
    public void githubSyncSoon() {
        github.requestSoon();
    }

    // ───────────────────────────── Démarrage / arrêt ─────────────────────────────

    public void start() {
        stop();
        if (!enabled()) {
            return;
        }
        root.mkdirs();
        tilesDir.mkdirs();
        playersDir.mkdirs();
        loadLinks();
        refreshWorlds();
        for (MapWorld w : worlds) {
            loadRendered(w.id());
        }
        try (InputStream in = plugin.getResource("carte/index.html")) {
            page = in == null ? "<h1>Carte</h1>".getBytes(StandardCharsets.UTF_8) : in.readAllBytes();
        } catch (IOException e) {
            page = "<h1>Carte</h1>".getBytes(StandardCharsets.UTF_8);
        }
        worker = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "XSMP-Carte");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
        for (Player p : Bukkit.getOnlinePlayers()) {
            explored.computeIfAbsent(p.getUniqueId(), this::loadPlayer);
            names.put(p.getUniqueId(), p.getName());
        }
        tickTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 1L);
        slowTask = Bukkit.getScheduler().runTaskTimer(plugin, this::slow, 100L, 100L);
        if (onGitHub()) {
            githubActive = true;
            github.start();
            String problem = github.setupProblem();
            plugin.getLogger().info("Carte : publiée sur GitHub (" + github.repository() + ", toutes les " + github.intervalMinutes() + " min)"
                    + (problem == null ? "." : " — " + problem + "."));
        } else {
            startHttp();
        }
    }

    private void startHttp() {
        httpError = null;
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(port()), 16);
            server.createContext("/", this::handle);
            server.setExecutor(Executors.newFixedThreadPool(2, r -> {
                Thread t = new Thread(r, "XSMP-Carte-Web");
                t.setDaemon(true);
                return t;
            }));
            server.start();
            http = server;
            plugin.getLogger().info("Carte web en ligne sur le port " + port() + ".");
        } catch (IOException | RuntimeException e) {
            httpError = "port " + port() + " indisponible (" + e.getMessage() + ")";
            plugin.getLogger().warning("Carte web : " + httpError);
        }
    }

    public void stop() {
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        if (slowTask != null) {
            slowTask.cancel();
            slowTask = null;
        }
        if (http != null) {
            http.stop(0);
            http = null;
        }
        github.stop();
        githubActive = false;
        if (worker != null) {
            ExecutorService w = worker;
            worker = null;
            w.execute(this::flush);
            w.shutdown();
            try {
                w.awaitTermination(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        for (Map.Entry<UUID, Explored> e : explored.entrySet()) {
            savePlayer(e.getKey(), e.getValue());
        }
        for (String world : rendered.keySet()) {
            saveRendered(world);
        }
        explored.clear();
        rendered.clear();
        queue.clear();
        queued.clear();
        positions.clear();
    }

    // ───────────────────────────── Mondes ─────────────────────────────

    private void refreshWorlds() {
        List<MapWorld> list = new ArrayList<>();
        Map<World.Environment, Integer> seen = new HashMap<>();
        for (World w : Bukkit.getWorlds()) {
            if (w.getName().equalsIgnoreCase(plugin.applications().worldName()) || fr.slipers.xsmp.util.VoidWorlds.ours(w)) {
                continue;
            }
            int n = seen.merge(w.getEnvironment(), 1, Integer::sum);
            String label = switch (w.getEnvironment()) {
                case NETHER -> "Nether";
                case THE_END -> "End";
                default -> "Monde";
            };
            String env = switch (w.getEnvironment()) {
                case NETHER -> "nether";
                case THE_END -> "end";
                default -> "normal";
            };
            list.add(new MapWorld(idOf(w), n > 1 ? label + " (" + w.getName() + ")" : label, env));
        }
        worlds = List.copyOf(list);
    }

    static String idOf(World w) {
        String s = w.getName().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
        return s.length() > 40 ? s.substring(0, 40) : s;
    }

    private String mapped(World w) {
        if (w == null) {
            return null;
        }
        String id = idOf(w);
        for (MapWorld m : worlds) {
            if (m.id().equals(id)) {
                return id;
            }
        }
        return null;
    }

    private World worldOf(String id) {
        for (World w : Bukkit.getWorlds()) {
            if (idOf(w).equals(id)) {
                return w;
            }
        }
        return null;
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        if (tickTask != null) {
            refreshWorlds();
            String id = mapped(event.getWorld());
            if (id != null) {
                loadRendered(id);
            }
        }
    }

    @EventHandler
    public void onWorldUnload(WorldUnloadEvent event) {
        if (tickTask != null) {
            Bukkit.getScheduler().runTask(plugin, this::refreshWorlds);
        }
    }

    // ───────────────────────────── Bits ─────────────────────────────

    static long regionKey(int rx, int rz) {
        return ((long) rx << 32) | (rz & 0xffffffffL);
    }

    static int regionX(long key) {
        return (int) (key >> 32);
    }

    static int regionZ(long key) {
        return (int) key;
    }

    /** Position d'un chunk dans sa région (0..1023). */
    static int index(int cx, int cz) {
        return ((cz & 31) << 5) | (cx & 31);
    }

    private boolean isRendered(String world, int cx, int cz) {
        Map<Long, long[]> w = rendered.get(world);
        if (w == null) {
            return false;
        }
        long[] bits = w.get(regionKey(cx >> 5, cz >> 5));
        if (bits == null) {
            return false;
        }
        int i = index(cx, cz);
        synchronized (bits) {
            return (bits[i >> 6] & (1L << (i & 63))) != 0;
        }
    }

    private void markRendered(String world, int cx, int cz) {
        long[] bits = rendered.computeIfAbsent(world, k -> new ConcurrentHashMap<>())
                .computeIfAbsent(regionKey(cx >> 5, cz >> 5), k -> new long[WORDS]);
        int i = index(cx, cz);
        synchronized (bits) {
            bits[i >> 6] |= 1L << (i & 63);
        }
        renderedDirty.add(world);
    }

    // ───────────────────────────── Ce que voit chaque joueur ─────────────────────────────

    @EventHandler
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (tickTask != null && event.getLoginResult() == AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            explored.computeIfAbsent(event.getUniqueId(), this::loadPlayer);
        }
    }

    /** Un chunk envoyé à un joueur : il l'a « vu », il apparaîtra sur sa carte. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkSent(PlayerChunkLoadEvent event) {
        if (tickTask == null) {
            return;
        }
        Player p = event.getPlayer();
        if (plugin.applications().isWaiting(p)) {
            return;
        }
        Chunk c = event.getChunk();
        String world = mapped(c.getWorld());
        if (world == null) {
            return;
        }
        Explored ex = explored.computeIfAbsent(p.getUniqueId(), this::loadPlayer);
        ex.lastUse = System.currentTimeMillis();
        ex.add(world, c.getX(), c.getZ());
        ChunkRef ref = new ChunkRef(world, c.getX(), c.getZ());
        if (!isRendered(world, c.getX(), c.getZ()) || modified.remove(ref)) {
            enqueue(ref);
        }
    }

    private void enqueue(ChunkRef ref) {
        if (queued.add(ref)) {
            queue.add(ref);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        positions.remove(id);
        Explored ex = explored.get(id);
        ExecutorService ws = worker;
        if (ex != null && ws != null) {
            ws.execute(() -> savePlayer(id, ex));
        }
    }

    // Les constructions changent le terrain : le chunk sera redessiné (tout de suite s'il est chargé)

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        touched(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        touched(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        if (!event.blockList().isEmpty()) {
            touched(event.blockList().getFirst());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        if (!event.blockList().isEmpty()) {
            touched(event.blockList().getFirst());
        }
    }

    private void touched(Block b) {
        if (tickTask == null) {
            return;
        }
        String world = mapped(b.getWorld());
        if (world != null && isRendered(world, b.getX() >> 4, b.getZ() >> 4)) {
            modified.add(new ChunkRef(world, b.getX() >> 4, b.getZ() >> 4));
        }
    }

    // ───────────────────────────── Dessin ─────────────────────────────

    /** Chaque tick : quelques chunks sont copiés (instantané) puis dessinés hors du thread principal. */
    private void tick() {
        int budget = chunksPerTick();
        ExecutorService ws = worker;
        while (budget > 0 && ws != null) {
            ChunkRef ref = queue.poll();
            if (ref == null) {
                break;
            }
            queued.remove(ref);
            World w = worldOf(ref.world());
            if (w == null || !w.isChunkLoaded(ref.x(), ref.z())) {
                continue;
            }
            budget--;
            ChunkSnapshot snap = w.getChunkAt(ref.x(), ref.z()).getChunkSnapshot(true, false, false);
            markRendered(ref.world(), ref.x(), ref.z());
            World.Environment env = w.getEnvironment();
            int minY = w.getMinHeight();
            int maxY = w.getMaxHeight();
            ws.execute(() -> paint(ref, snap, env, minY, maxY));
        }
    }

    /** Toutes les 5 s : positions des joueurs, chunks modifiés à redessiner, écriture des images. */
    private void slow() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            String world = mapped(p.getWorld());
            names.put(p.getUniqueId(), p.getName());
            if (world == null || plugin.applications().isWaiting(p)) {
                positions.remove(p.getUniqueId());
                continue;
            }
            Location l = p.getLocation();
            positions.put(p.getUniqueId(), new Pos(world, l.getX(), l.getZ(), l.getYaw()));
        }
        fr.slipers.xsmp.social.Friends friends = plugin.friends();
        Map<UUID, List<Marker>> markers = new HashMap<>();
        if (friends != null) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                Pos pos = positions.get(p.getUniqueId());
                if (pos == null || !friends.onFriendsMaps(p)) {
                    continue;
                }
                for (UUID owner : friends.friendIds(p.getUniqueId())) {
                    markers.computeIfAbsent(owner, k -> new ArrayList<>()).add(new Marker(p.getName(), pos.world(), pos.x(), pos.z()));
                }
            }
        }
        friendMarkers = Map.copyOf(markers);
        for (ChunkRef ref : List.copyOf(modified)) {
            World w = worldOf(ref.world());
            if (w != null && w.isChunkLoaded(ref.x(), ref.z())) {
                modified.remove(ref);
                enqueue(ref);
            }
        }
        ExecutorService ws = worker;
        if (ws == null) {
            return;
        }
        ws.execute(this::flush);
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, Explored> e : explored.entrySet()) {
            UUID id = e.getKey();
            Explored ex = e.getValue();
            boolean online = Bukkit.getPlayer(id) != null;
            if (!online && now - ex.lastUse > 600_000) {
                // Plus personne ne l'utilise : on l'enregistre et on libère la mémoire
                explored.remove(id, ex);
                ws.execute(() -> savePlayer(id, ex));
            } else if (ex.dirty && now - ex.lastUse > 60_000) {
                ws.execute(() -> savePlayer(id, ex));
            }
        }
    }

    /** Couleurs d'un chunk, ombrées comme les cartes du jeu (pente vers le nord, profondeur de l'eau). Thread de la carte. */
    private void paint(ChunkRef ref, ChunkSnapshot snap, World.Environment env, int minY, int maxY) {
        int[] argb = new int[256];
        int[] heights = new int[256];
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int y = env == World.Environment.NETHER ? netherFloor(snap, x, z, minY, maxY)
                        : Math.min(maxY - 1, snap.getHighestBlockYAt(x, z));
                int rgb = 0;
                int depth = 0;
                while (y >= minY) {
                    BlockData d = snap.getBlockData(x, y, z);
                    Material m = d.getMaterial();
                    if (m == Material.WATER || isPlant(m)) {
                        // Eau (et algues dedans) : couleur de l'eau, plus sombre quand c'est profond
                        rgb = WATER;
                        depth = 1;
                        int yy = y - 1;
                        while (yy >= minY && depth < 12 && isWaterLike(snap.getBlockType(x, yy, z))) {
                            depth++;
                            yy--;
                        }
                        break;
                    }
                    if (!m.isAir()) {
                        Color c = d.getMapColor();
                        if (c != null && c.asRGB() != 0) {
                            rgb = c.asRGB();
                            break;
                        }
                    }
                    y--;
                }
                heights[z * 16 + x] = y;
                if (rgb == 0) {
                    continue;
                }
                double f;
                if (depth > 0) {
                    f = depth <= 2 ? 1.0 : depth <= 6 ? 0.86 : 0.71;
                } else {
                    int north = z > 0 ? heights[(z - 1) * 16 + x] : y;
                    f = y > north ? 1.0 : y == north ? 0.86 : 0.71;
                }
                int r = (int) (((rgb >> 16) & 0xff) * f);
                int g = (int) (((rgb >> 8) & 0xff) * f);
                int b = (int) ((rgb & 0xff) * f);
                argb[z * 16 + x] = 0xff000000 | (r << 16) | (g << 8) | b;
            }
        }
        pending.computeIfAbsent(ref.world(), k -> new HashMap<>())
                .computeIfAbsent(regionKey(ref.x() >> 5, ref.z() >> 5), k -> new ArrayList<>())
                .add(new Painted(ref.x(), ref.z(), argb));
    }

    private static boolean isPlant(Material m) {
        return m == Material.SEAGRASS || m == Material.TALL_SEAGRASS || m == Material.KELP || m == Material.KELP_PLANT;
    }

    private static boolean isWaterLike(Material m) {
        return m == Material.WATER || isPlant(m);
    }

    /** Nether : le sol sous le plafond de bedrock (on descend jusqu'au premier vide, puis jusqu'au premier bloc). */
    private static int netherFloor(ChunkSnapshot snap, int x, int z, int minY, int maxY) {
        int y = Math.min(maxY - 1, 120);
        while (y > minY && !snap.getBlockType(x, y, z).isAir()) {
            y--;
        }
        while (y > minY && snap.getBlockType(x, y, z).isAir()) {
            y--;
        }
        return y;
    }

    /** Écrit les chunks dessinés dans les images des régions. Thread de la carte. */
    private void flush() {
        for (Map.Entry<String, Map<Long, List<Painted>>> w : pending.entrySet()) {
            File dir = new File(tilesDir, w.getKey());
            dir.mkdirs();
            for (Map.Entry<Long, List<Painted>> r : w.getValue().entrySet()) {
                File file = new File(dir, regionX(r.getKey()) + "_" + regionZ(r.getKey()) + ".png");
                synchronized (lock(w.getKey(), r.getKey())) {
                    try {
                        BufferedImage img = file.isFile() ? ImageIO.read(file) : null;
                        if (img == null || img.getType() != BufferedImage.TYPE_INT_ARGB) {
                            BufferedImage fresh = new BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB);
                            if (img != null) {
                                fresh.getGraphics().drawImage(img, 0, 0, null);
                            }
                            img = fresh;
                        }
                        for (Painted p : r.getValue()) {
                            img.setRGB((p.cx() & 31) * 16, (p.cz() & 31) * 16, 16, 16, p.argb(), 0, 16);
                        }
                        File tmp = new File(dir, file.getName() + ".tmp");
                        ImageIO.write(img, "png", tmp);
                        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException | RuntimeException e) {
                        plugin.getLogger().log(Level.WARNING, "Carte : impossible d'écrire " + file.getName(), e);
                    }
                }
            }
        }
        pending.clear();
        for (String world : List.copyOf(renderedDirty)) {
            renderedDirty.remove(world);
            saveRendered(world);
        }
    }

    private Object lock(String world, long region) {
        return locks[Math.floorMod(world.hashCode() * 31 + Long.hashCode(region), locks.length)];
    }

    // ───────────────────────────── Fichiers ─────────────────────────────

    private Explored loadPlayer(UUID id) {
        try {
            return readPlayer(id);
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().warning("Carte : lecture impossible de " + id + ".bin");
            return new Explored();
        }
    }

    private Explored readPlayer(UUID id) throws IOException {
        Explored ex = new Explored();
        File f = new File(playersDir, id + ".bin");
        if (!f.isFile()) {
            return ex;
        }
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(Files.newInputStream(f.toPath())))) {
            if (in.readInt() == MAGIC) {
                readWorlds(in, ex.worlds);
            }
        }
        return ex;
    }

    // ───────────────────────────── Pour l'envoi sur GitHub ─────────────────────────────

    /** Les chunks explorés d'un joueur, sans le garder en mémoire s'il n'y est pas (null si son fichier est illisible). */
    Explored peekExplored(UUID id) {
        Explored ex = explored.get(id);
        if (ex != null) {
            return ex;
        }
        try {
            return readPlayer(id);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    Map<UUID, String> linksSnapshot() {
        return Map.copyOf(tokens);
    }

    List<MapWorld> worldList() {
        return worlds;
    }

    File tileFile(String world, int rx, int rz) {
        return new File(new File(tilesDir, world), rx + "_" + rz + ".png");
    }

    Pos position(UUID id) {
        return positions.get(id);
    }

    String nameOf(UUID id) {
        return names.getOrDefault(id, "");
    }

    private void savePlayer(UUID id, Explored ex) {
        synchronized (ex) {
            if (!ex.dirty) {
                return;
            }
            playersDir.mkdirs();
            File f = new File(playersDir, id + ".bin");
            File tmp = new File(playersDir, id + ".bin.tmp");
            try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(tmp.toPath())))) {
                out.writeInt(MAGIC);
                writeWorlds(out, ex.worlds);
            } catch (IOException e) {
                plugin.getLogger().warning("Carte : écriture impossible de " + f.getName());
                return;
            }
            try {
                Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
                ex.dirty = false;
            } catch (IOException e) {
                plugin.getLogger().warning("Carte : écriture impossible de " + f.getName());
            }
        }
    }

    private void loadRendered(String world) {
        if (rendered.containsKey(world)) {
            return;
        }
        Map<Long, long[]> map = new ConcurrentHashMap<>();
        File f = new File(new File(tilesDir, world), "dessines.bin");
        if (f.isFile()) {
            try (DataInputStream in = new DataInputStream(new GZIPInputStream(Files.newInputStream(f.toPath())))) {
                if (in.readInt() == MAGIC) {
                    Map<String, Map<Long, long[]>> one = new HashMap<>();
                    readWorlds(in, one);
                    one.values().forEach(map::putAll);
                }
            } catch (IOException | RuntimeException e) {
                plugin.getLogger().warning("Carte : lecture impossible de " + world + "/dessines.bin");
            }
        }
        rendered.put(world, map);
    }

    private void saveRendered(String world) {
        Map<Long, long[]> map = rendered.get(world);
        if (map == null) {
            return;
        }
        File dir = new File(tilesDir, world);
        dir.mkdirs();
        Map<Long, long[]> copy = new HashMap<>();
        for (Map.Entry<Long, long[]> e : map.entrySet()) {
            synchronized (e.getValue()) {
                copy.put(e.getKey(), e.getValue().clone());
            }
        }
        File f = new File(dir, "dessines.bin");
        File tmp = new File(dir, "dessines.bin.tmp");
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(tmp.toPath())))) {
            out.writeInt(MAGIC);
            writeWorlds(out, Map.of(world, copy));
        } catch (IOException e) {
            plugin.getLogger().warning("Carte : écriture impossible de " + world + "/dessines.bin");
            return;
        }
        try {
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            plugin.getLogger().warning("Carte : écriture impossible de " + world + "/dessines.bin");
        }
    }

    static void readWorlds(DataInputStream in, Map<String, Map<Long, long[]>> into) throws IOException {
        int worldCount = in.readInt();
        for (int w = 0; w < worldCount; w++) {
            String name = in.readUTF();
            int n = in.readInt();
            Map<Long, long[]> regions = new HashMap<>();
            for (int i = 0; i < n; i++) {
                long key = in.readLong();
                long[] bits = new long[WORDS];
                for (int j = 0; j < WORDS; j++) {
                    bits[j] = in.readLong();
                }
                regions.put(key, bits);
            }
            into.put(name, regions);
        }
    }

    static void writeWorlds(DataOutputStream out, Map<String, Map<Long, long[]>> worlds) throws IOException {
        out.writeInt(worlds.size());
        for (Map.Entry<String, Map<Long, long[]>> w : worlds.entrySet()) {
            out.writeUTF(w.getKey());
            out.writeInt(w.getValue().size());
            for (Map.Entry<Long, long[]> r : w.getValue().entrySet()) {
                out.writeLong(r.getKey());
                for (long l : r.getValue()) {
                    out.writeLong(l);
                }
            }
        }
    }

    // ───────────────────────────── Liens privés ─────────────────────────────

    private void loadLinks() {
        owners.clear();
        tokens.clear();
        if (!linksFile.isFile()) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(linksFile);
        for (String key : y.getKeys(false)) {
            try {
                UUID id = UUID.fromString(key);
                String token = y.getString(key);
                if (token != null && token.length() >= 20) {
                    owners.put(token, id);
                    tokens.put(id, token);
                }
            } catch (IllegalArgumentException ignored) {
                // ligne invalide : ignorée
            }
        }
    }

    private void saveLinks() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Liens privés de la carte web (un par joueur). Supprimer une ligne = nouveau lien."));
        for (Map.Entry<UUID, String> e : tokens.entrySet()) {
            y.set(e.getKey().toString(), e.getValue());
        }
        try {
            root.mkdirs();
            y.save(linksFile);
        } catch (IOException e) {
            plugin.getLogger().warning("Carte : impossible d'enregistrer liens.yml");
        }
    }

    /** Le lien privé de la carte d'un joueur ({@code renew} : un nouveau lien, l'ancien ne marche plus). */
    public String link(Player p, boolean renew) {
        String token = tokens.get(p.getUniqueId());
        if (token == null || renew) {
            if (token != null) {
                owners.remove(token);
            }
            byte[] b = new byte[24];
            random.nextBytes(b);
            token = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
            tokens.put(p.getUniqueId(), token);
            owners.put(token, p.getUniqueId());
            saveLinks();
            if (githubActive) {
                github.requestSoon();
            }
        }
        return githubActive ? github.link(token) : publicUrl() + "/c/" + token + "/";
    }

    /** Nombre de chunks explorés par un joueur (pour les menus). */
    public int exploredChunks(Player p) {
        Explored ex = explored.get(p.getUniqueId());
        return ex == null ? 0 : ex.chunks();
    }

    /** Envoie le lien de la carte dans le chat. */
    public void sendLink(Player p, boolean renew) {
        if (!enabled()) {
            Text.send(p, "<prefix><gray>La carte web n'est pas activée sur ce serveur.");
            return;
        }
        if (githubActive && !github.configured()) {
            Text.send(p, "<prefix><gray>La carte n'est pas encore reliée à GitHub" + (p.hasPermission(fr.slipers.xsmp.Perms.ADMIN)
                    ? " : " + Text.escape(github.setupProblem()) + "." : " : un admin doit finir de la régler."));
            return;
        }
        boolean fresh = !tokens.containsKey(p.getUniqueId()) || renew;
        String url = link(p, renew);
        if (githubActive && fresh) {
            Text.send(p, "<prefix><gray>Ta carte se prépare : elle arrive dans une à deux minutes, puis se met à jour toutes les "
                    + github.intervalMinutes() + " min.");
        }
        Text.send(p, "<prefix>" + (renew ? "<green>Nouveau lien créé (l'ancien ne marche plus). " : "")
                + "<gray>Ta carte : <click:open_url:'" + url + "'><hover:show_text:'<gray>Ouvrir ta carte dans le navigateur'>"
                + "<#7fe7ff><bold>[Ouvrir ma carte]</bold></hover></click> <dark_gray>— <gray>tu n'y vois que ce que tu as exploré.");
        Text.send(p, "<dark_gray>  Ce lien est à toi seul : ne le partage pas. <click:run_command:'/carte nouveau'>"
                + "<hover:show_text:'<gray>Créer un nouveau lien (l\\'ancien ne marchera plus)'><gray>[Nouveau lien]</hover></click>");
    }

    // ───────────────────────────── Serveur web ─────────────────────────────

    private void handle(HttpExchange ex) throws IOException {
        try {
            if (!"GET".equals(ex.getRequestMethod()) && !"HEAD".equals(ex.getRequestMethod())) {
                send(ex, 405, "text/plain", new byte[0]);
                return;
            }
            String path = ex.getRequestURI().getPath();
            ex.getResponseHeaders().set("X-Robots-Tag", "noindex, nofollow");
            ex.getResponseHeaders().set("Referrer-Policy", "no-referrer");
            ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            Matcher tile = TILE.matcher(path);
            if (tile.matches()) {
                UUID owner = owners.get(tile.group(1));
                byte[] png = owner == null ? null
                        : tile(owner, tile.group(2), Integer.parseInt(tile.group(3)), Integer.parseInt(tile.group(4)));
                if (png == null) {
                    send(ex, 404, "text/plain", new byte[0]);
                    return;
                }
                ex.getResponseHeaders().set("Cache-Control", "private, max-age=20");
                send(ex, 200, "image/png", png);
                return;
            }
            Matcher pageMatch = PAGE.matcher(path);
            UUID owner = pageMatch.matches() ? owners.get(pageMatch.group(1)) : null;
            if (owner == null) {
                send(ex, 404, "text/html; charset=utf-8", notFound());
                return;
            }
            String rest = pageMatch.group(2);
            ex.getResponseHeaders().set("Cache-Control", "no-store");
            if (rest == null) {
                ex.getResponseHeaders().set("Location", path + "/");
                send(ex, 302, "text/plain", new byte[0]);
            } else if (rest.equals("/api")) {
                send(ex, 200, "application/json; charset=utf-8", api(owner).getBytes(StandardCharsets.UTF_8));
            } else {
                send(ex, 200, "text/html; charset=utf-8", page);
            }
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.FINE, "Carte web", e);
            send(ex, 500, "text/plain", new byte[0]);
        } finally {
            ex.close();
        }
    }

    private static byte[] notFound() {
        return ("<!doctype html><meta charset=utf-8><meta name=robots content=noindex><title>Carte</title>"
                + "<body style=\"background:#14151c;color:#ddd;font-family:sans-serif;display:grid;place-items:center;height:100vh;margin:0\">"
                + "<div style=\"text-align:center\"><h2>Carte introuvable</h2><p>Tape <b>/carte</b> en jeu pour obtenir ton lien.</p></div>")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static void send(HttpExchange ex, int code, String type, byte[] body) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        boolean head = "HEAD".equals(ex.getRequestMethod());
        ex.sendResponseHeaders(code, head || body.length == 0 ? -1 : body.length);
        if (!head && body.length > 0) {
            try (OutputStream out = ex.getResponseBody()) {
                out.write(body);
            }
        }
    }

    private Explored exploredOf(UUID id) {
        Explored ex = explored.computeIfAbsent(id, this::loadPlayer);
        ex.lastUse = System.currentTimeMillis();
        return ex;
    }

    /** Région masquée : seuls les chunks explorés par le joueur restent visibles. */
    private byte[] tile(UUID owner, String world, int rx, int rz) throws IOException {
        long[] bits = exploredOf(owner).bits(world, regionKey(rx, rz));
        return bits == null ? null : maskedTile(bits, world, rx, rz);
    }

    /** L'image d'une région où ne restent que les chunks de {@code bits} (null si la région n'est pas dessinée). */
    byte[] maskedTile(long[] bits, String world, int rx, int rz) throws IOException {
        long key = regionKey(rx, rz);
        File file = tileFile(world, rx, rz);
        BufferedImage src;
        synchronized (lock(world, key)) {
            if (!file.isFile()) {
                return null;
            }
            src = ImageIO.read(file);
        }
        if (src == null) {
            return null;
        }
        BufferedImage out = new BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB);
        int[] buf = new int[256];
        for (int i = 0; i < REGION * REGION; i++) {
            if ((bits[i >> 6] & (1L << (i & 63))) == 0) {
                continue;
            }
            int x = (i & 31) * 16;
            int z = (i >> 5) * 16;
            src.getRGB(x, z, 16, 16, buf, 0, 16);
            out.setRGB(x, z, 16, 16, buf, 0, 16);
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(64 * 1024);
        ImageIO.write(out, "png", bytes);
        return bytes.toByteArray();
    }

    /** Données de la page : mondes, régions explorées (avec leur version) et la position du joueur. */
    private String api(UUID owner) {
        Explored ex = exploredOf(owner);
        StringBuilder sb = new StringBuilder(4096);
        sb.append("{\"name\":").append(json(names.getOrDefault(owner, ""))).append(",\"worlds\":[");
        boolean firstWorld = true;
        for (MapWorld w : worlds) {
            if (!firstWorld) {
                sb.append(',');
            }
            firstWorld = false;
            sb.append("{\"id\":").append(json(w.id())).append(",\"name\":").append(json(w.name()))
                    .append(",\"env\":").append(json(w.env())).append(",\"regions\":[");
            boolean first = true;
            File dir = new File(tilesDir, w.id());
            for (long key : ex.regions(w.id())) {
                long version = new File(dir, regionX(key) + "_" + regionZ(key) + ".png").lastModified() / 1000;
                if (version == 0) {
                    continue;
                }
                if (!first) {
                    sb.append(',');
                }
                first = false;
                sb.append('[').append(regionX(key)).append(',').append(regionZ(key)).append(',').append(version).append(']');
            }
            sb.append("]}");
        }
        sb.append("],\"me\":");
        Pos pos = positions.get(owner);
        if (pos == null) {
            sb.append("null");
        } else {
            sb.append("{\"world\":").append(json(pos.world())).append(",\"x\":").append(Math.round(pos.x() * 10) / 10.0)
                    .append(",\"z\":").append(Math.round(pos.z() * 10) / 10.0).append(",\"yaw\":").append(Math.round(pos.yaw())).append('}');
        }
        sb.append(",\"friends\":[");
        boolean firstFriend = true;
        for (Marker m : friendMarkers(owner)) {
            if (!firstFriend) {
                sb.append(',');
            }
            firstFriend = false;
            sb.append("{\"name\":").append(json(m.name())).append(",\"world\":").append(json(m.world()))
                    .append(",\"x\":").append(Math.round(m.x())).append(",\"z\":").append(Math.round(m.z())).append('}');
        }
        sb.append(']');
        sb.append(",\"chunks\":").append(ex.chunks()).append('}');
        return sb.toString();
    }

    /** Amis visibles sur la carte de ce joueur. */
    List<Marker> friendMarkers(UUID owner) {
        return friendMarkers.getOrDefault(owner, List.of());
    }

    static String json(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '<' -> sb.append("\\u003c");
                case '>' -> sb.append("\\u003e");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }

    // ───────────────────────────── Pour les menus admin ─────────────────────────────

    public int links() {
        return tokens.size();
    }

    public long renderedChunks() {
        long n = 0;
        for (Map<Long, long[]> w : rendered.values()) {
            for (long[] bits : w.values()) {
                synchronized (bits) {
                    for (long l : bits) {
                        n += Long.bitCount(l);
                    }
                }
            }
        }
        return n;
    }

    public int queueSize() {
        return queue.size();
    }
}
