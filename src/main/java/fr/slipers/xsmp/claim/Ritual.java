package fr.slipers.xsmp.claim;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.type.CopperBulb;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Le rituel de l'Étoile. Un seul Observatoire du Géomètre est intact à la fois : de nuit, un joueur y jette une Étoile du
 * Nether (avec un autre membre de sa faction) ; les gardiens la défendent, puis le territoire reçoit des crédits et le
 * joueur le Compas du Géomètre. Chaque cérémonie (étoile ou palier, réussi ou raté, et Passage du Compas) use l'autel
 * d'un cran, une fois achevée : la 1re le brise (plus d'étoile ; une météorite fait tomber un nouvel autel intact, à
 * 1000–1500 blocs, dans un sanctuaire doré), la 3e l'épuise (plus de paliers), la 4e le tue (la magnétite éclate, les
 * ruines ne sont plus qu'un décor que les joueurs peuvent démonter). Les boussoles pointent vers l'autel intact ; les
 * autels vivants sont protégés et le « Traité de l'Arpenteur » est donné aux joueurs.
 */
public final class Ritual implements Listener {

    private static final double PRESENCE_RADIUS = 12;
    private static final double TRACK_RADIUS = 24;
    /** Durée de l'élévation de l'offrande, puis du final (en ticks). */
    private static final int ASCEND = 110;
    private static final int FINALE = 50;
    /** Rayon du sanctuaire doré peint autour d'un autel tombé du ciel. */
    private static final int SANCTUARY_RADIUS = 40;
    private static final Color COPPER = Color.fromRGB(0xe0a96d);
    private static final List<String> DEFAULT_BIOMES = List.of("plains", "sunflower_plains", "meadow", "cherry_grove", "flower_forest");

    private final XSMPPlugin plugin;
    private final GeometerCompass compass;
    private final File file;

    private final List<Altar> altars = new ArrayList<>();
    private final Map<Integer, AltarSnapshot> snapshots = new HashMap<>();
    private int nextId = 1;
    private final Set<UUID> bookGiven = ConcurrentHashMap.newKeySet();
    private final Set<UUID> owedCompass = ConcurrentHashMap.newKeySet();

    /** Un nouvel autel intact doit tomber du ciel ; la recherche part de ce point (l'autel brisé). */
    private boolean pending;
    private String pendingWorld;
    private int pendingX;
    private int pendingZ;
    /** Change à chaque nouvelle recherche (les réponses d'une recherche abandonnée sont ignorées). */
    private int searchGen;
    private AltarSite search;
    private AltarSite.Site site;
    /** Les autels qui s'effondrent ou s'usent en ce moment (animation en cours). */
    private final Set<Altar> collapsing = new LinkedHashSet<>();
    private Meteor meteor;
    private final List<Chunk> held = new ArrayList<>();
    private boolean stopping;

    /** Étoiles jetées près d'un autel : entité → lanceur. */
    private final Map<UUID, UUID> tracked = new HashMap<>();
    private final Map<UUID, Long> trackedSince = new HashMap<>();
    private final Map<UUID, Long> lastMessage = new HashMap<>();
    private BukkitTask watchTask;
    private BukkitTask ambientTask;
    private Performance current;
    private RitualBattle battle;
    private CompassPassage passage;

    public Ritual(XSMPPlugin plugin, GeometerCompass compass) {
        this.plugin = plugin;
        this.compass = compass;
        this.file = new File(plugin.getDataFolder(), "ritual.yml");
    }

    // ───────────────────────────── Réglages ─────────────────────────────

    private FileConfiguration cfg() {
        return plugin.getConfig();
    }

    /** L'objet à offrir à l'autel (Étoile du Nether par défaut). */
    public Material item() {
        return ClaimManager.material(cfg().getString("claims.ritual.item", "NETHER_STAR"));
    }

    public int creditsPerItem() {
        return Math.max(1, Math.min(10_000, cfg().getInt("claims.ritual.credits-per-item", 32)));
    }

    public boolean nightOnly() {
        return cfg().getBoolean("claims.ritual.night-only", true);
    }

    /** Membres de la faction près de l'autel (limité à la taille de la faction, 1 pour un joueur solo). */
    public int minMembers() {
        return Math.max(1, Math.min(10, cfg().getInt("claims.ritual.min-members", 2)));
    }

    public boolean announce() {
        return cfg().getBoolean("claims.ritual.announce", true);
    }

    public boolean lightning() {
        return cfg().getBoolean("claims.ritual.lightning", true);
    }

    public boolean compasses() {
        return cfg().getBoolean("claims.ritual.compasses", true);
    }

    public boolean bookEnabled() {
        return cfg().getBoolean("claims.ritual.book", true);
    }

    /** Crédits donnés par chaque palier après l'Étoile. */
    public int creditsPerTier() {
        return Math.max(0, Math.min(10_000, cfg().getInt("claims.ritual.credits-per-tier", RitualTiers.CREDITS)));
    }

    /** Les paliers après l'Étoile (claims.ritual.tiers ; au-delà du dernier, il est redemandé). */
    public List<RitualTiers.Offering> tiers() {
        return RitualTiers.parse(cfg().getStringList("claims.ritual.tiers"), creditsPerTier());
    }

    /** Ce que l'autel demande maintenant à ce territoire. */
    public RitualTiers.Offering offering(String owner) {
        return RitualTiers.at(plugin.claims().stage(owner), tiers(), item(), creditsPerItem());
    }

    /** Ce que l'autel demande à un stade donné (menus). */
    public RitualTiers.Offering offeringAt(int stage) {
        return RitualTiers.at(stage, tiers(), item(), creditsPerItem());
    }

    /** Les gardiens de l'autel (3 vagues) défendent-ils chaque offrande ? */
    public boolean battle() {
        return cfg().getBoolean("claims.ritual.battle", true);
    }

    /** Taille des vagues de gardiens, en % (100 = normal). */
    public int battleSize() {
        return Math.max(25, Math.min(400, cfg().getInt("claims.ritual.battle-size", 100)));
    }

    /** Heures entre deux Passages du Compas d'un même territoire (0 = sans attente). */
    public int passageCooldownHours() {
        return Math.max(0, Math.min(720, cfg().getInt("claims.ritual.passage-cooldown-hours", 24)));
    }

    /** Distance minimale (blocs) entre l'autel brisé et le nouvel autel. */
    public int siteMin() {
        return Math.max(100, Math.min(20_000, cfg().getInt("claims.ritual.altars.min-distance", 1000)));
    }

    /** Distance maximale (blocs) entre l'autel brisé et le nouvel autel. */
    public int siteMax() {
        return Math.max(siteMin(), Math.min(30_000, cfg().getInt("claims.ritual.altars.max-distance", 1500)));
    }

    /** Peindre le biome Sanctuaire du Géomètre autour des autels tombés du ciel ? */
    public boolean sanctuary() {
        return cfg().getBoolean("claims.ritual.altars.sanctuary", true);
    }

    /** Les beaux biomes où le nouvel autel tombe de préférence. */
    private Set<Biome> niceBiomes() {
        List<String> names = cfg().isList("claims.ritual.altars.biomes") ? cfg().getStringList("claims.ritual.altars.biomes") : DEFAULT_BIOMES;
        Registry<Biome> registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.BIOME);
        Set<Biome> set = new LinkedHashSet<>();
        for (String name : names) {
            String id = name.toLowerCase(Locale.ROOT).strip();
            NamespacedKey key = NamespacedKey.fromString(id.contains(":") ? id : "minecraft:" + id);
            Biome b = key == null ? null : registry.get(key);
            if (b != null) {
                set.add(b);
            }
        }
        return set;
    }

    /** Le Passage du Compas (null avant le démarrage). */
    public CompassPassage passage() {
        return passage;
    }

    GeometerCompass compass() {
        return compass;
    }

    // ───────────────────────────── Fichier ─────────────────────────────

    public void load() {
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        altars.clear();
        snapshots.clear();
        nextId = Math.max(1, yml.getInt("prochain-autel", 1));
        ConfigurationSection section = yml.getConfigurationSection("autels");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                ConfigurationSection s = section.getConfigurationSection(key);
                int id;
                try {
                    id = Integer.parseInt(key);
                } catch (NumberFormatException e) {
                    continue;
                }
                if (s == null || s.getString("monde") == null) {
                    continue;
                }
                nextId = Math.max(nextId, id + 1);
                Altar a = Altar.read(id, s);
                if (a.wear >= Altar.DEAD) {
                    continue; // mort : ses ruines ne sont plus qu'un décor
                }
                altars.add(a);
            }
            altars.sort(Comparator.comparingInt(Altar::id));
        } else if (yml.isSet("altar.world")) {
            // Ancien format (un seul autel, bâti avant la 1.7.5) : il reste intact, sans terrain d'origine connu
            altars.add(new Altar(nextId++, yml.getString("altar.world"), yml.getInt("altar.x"), yml.getInt("altar.y"), yml.getInt("altar.z"),
                    0L, "admin", false));
        }
        pending = yml.getBoolean("nouvel-autel.attendu");
        pendingWorld = yml.getString("nouvel-autel.monde");
        pendingX = yml.getInt("nouvel-autel.x");
        pendingZ = yml.getInt("nouvel-autel.z");
        bookGiven.clear();
        owedCompass.clear();
        readUuids(yml.getStringList("book-given"), bookGiven);
        readUuids(yml.getStringList("owed-compass"), owedCompass);
    }

    private static void readUuids(List<String> lines, Set<UUID> into) {
        for (String s : lines) {
            try {
                into.add(UUID.fromString(s));
            } catch (IllegalArgumentException ignored) {
                // ligne invalide
            }
        }
    }

    public void save() {
        YamlConfiguration yml = new YamlConfiguration();
        yml.options().setHeader(List.of("Autels du rituel des claims (/xsmp rituel), livres déjà donnés, compas à rendre.",
                "Le terrain d'origine de chaque autel est dans autels/<numéro>.terrain.gz (pour le supprimer proprement)."));
        yml.set("prochain-autel", nextId);
        for (Altar a : altars) {
            a.write(yml.createSection("autels." + a.id()));
        }
        if (pending) {
            yml.set("nouvel-autel.attendu", true);
            yml.set("nouvel-autel.monde", pendingWorld);
            yml.set("nouvel-autel.x", pendingX);
            yml.set("nouvel-autel.z", pendingZ);
        }
        yml.set("book-given", bookGiven.stream().map(UUID::toString).toList());
        yml.set("owed-compass", owedCompass.stream().map(UUID::toString).toList());
        try {
            yml.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Rituel : impossible d'enregistrer ritual.yml (" + e.getMessage() + ")");
        }
    }

    private File terrainFile(int id) {
        return new File(plugin.getDataFolder(), "autels/" + id + ".terrain.gz");
    }

    private AltarSnapshot snapshot(Altar a) {
        return snapshots.computeIfAbsent(a.id(), id -> AltarSnapshot.load(terrainFile(id)));
    }

    /** Note le terrain d'origine avant chaque changement (rien pour un autel bâti avant la 1.7.5). */
    private Consumer<Block> recorder(Altar a) {
        if (!a.terrain) {
            return b -> {
            };
        }
        AltarSnapshot s = snapshot(a);
        return s::block;
    }

    private void saveSnapshot(Altar a) {
        if (!a.terrain) {
            return;
        }
        try {
            snapshot(a).save(terrainFile(a.id()));
        } catch (IOException e) {
            plugin.getLogger().warning("Rituel : terrain de l'autel #" + a.id() + " non enregistré (" + e.getMessage() + ")");
        }
    }

    public void start() {
        stopping = false;
        if (battle == null) {
            battle = new RitualBattle(plugin);
            Bukkit.getPluginManager().registerEvents(battle, plugin);
        }
        if (passage == null) {
            passage = new CompassPassage(plugin, this, compass);
            Bukkit.getPluginManager().registerEvents(passage, plugin);
        }
        if (ambientTask == null) {
            ambientTask = Bukkit.getScheduler().runTaskTimer(plugin, this::ambient, 40L, 20L);
        }
        boolean written = Sanctuary.install(plugin);
        if (!Sanctuary.active()) {
            plugin.getLogger().info("Biome « Sanctuaire du Géomètre » " + (written ? "installé" : "en place") + " dans le monde principal : "
                    + "redémarre le serveur pour l'activer (les autels tombés du ciel seront entourés d'un sanctuaire doré).");
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            applyCompass(p);
        }
        if (pending && search == null && meteor == null) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (pending && search == null && meteor == null && site == null) {
                    startSearch();
                }
            }, 200L);
        }
    }

    /**
     * Arrêt du serveur : un rituel dont les gardiens sont vaincus est accompli tout de suite ; sinon il est interrompu
     * et l'offrande rendue. Un effondrement se termine d'un coup, une météorite en vol pose son autel. Un Passage du
     * Compas en cours est annulé (le compas reste à son arpenteur).
     */
    public void shutdown() {
        stopping = true;
        if (current != null) {
            if (current.phase == Phase.FINALE) {
                complete(current, false);
            } else {
                abort(current, "redémarrage du serveur");
            }
        }
        for (Altar a : List.copyOf(collapsing)) {
            // L'animation n'ira pas au bout : le cran est posé d'un coup
            collapsing.remove(a);
            AltarCollapse.apply(a, a.wear, recorder(a));
            if (a.wear >= Altar.DEAD) {
                forget(a);
            } else {
                saveSnapshot(a);
            }
        }
        if (meteor != null) {
            Meteor m = meteor;
            m.finishNow();
            meteor = null;
        }
        if (search != null) {
            search.cancel();
            search = null;
        }
        releaseChunks();
        if (passage != null) {
            passage.shutdown();
        }
        if (watchTask != null) {
            watchTask.cancel();
            watchTask = null;
        }
        if (ambientTask != null) {
            ambientTask.cancel();
            ambientTask = null;
        }
        tracked.clear();
        trackedSince.clear();
        save();
    }

    // ───────────────────────────── Les autels ─────────────────────────────

    /** Tous les autels, intact et brisés, du plus ancien au plus récent. */
    public List<Altar> altars() {
        return List.copyOf(altars);
    }

    public Altar altar(int id) {
        for (Altar a : altars) {
            if (a.id() == id) {
                return a;
            }
        }
        return null;
    }

    /** L'autel intact (le seul qui accepte l'Étoile, celui des boussoles), ou null. */
    public Altar intact() {
        for (Altar a : altars) {
            if (a.wear == 0 && a.world() != null) {
                return a;
            }
        }
        return null;
    }

    /** Y a-t-il un autel intact ? */
    public boolean placed() {
        return intact() != null;
    }

    /** Y a-t-il au moins un autel (intact ou brisé) ? */
    public boolean hasAltars() {
        for (Altar a : altars) {
            if (a.world() != null) {
                return true;
            }
        }
        return false;
    }

    /** « x, y, z (monde) » de l'autel intact, ou null. */
    public String altarLabel() {
        Altar a = intact();
        return a == null ? null : a.label();
    }

    /** Au-dessus de la magnétite de l'autel intact, ou null. */
    public Location altarLocation() {
        Altar a = intact();
        return a == null ? null : a.location();
    }

    /** L'autel le plus proche de ce point, à moins de {@code radius} blocs (null sinon). */
    public Altar altarNear(Location l, double radius) {
        Altar best = null;
        double bestDist = radius * radius;
        for (Altar a : altars) {
            double d = a.distanceSquared(l);
            if (d <= bestDist) {
                best = a;
                bestDist = d;
            }
        }
        return best;
    }

    /** Cet autel est-il en train de s'effondrer ou de s'user (animation en cours) ? */
    public boolean settling(Altar a) {
        return a != null && collapsing.contains(a);
    }

    /** Ce joueur est-il près d'un autel (intact ou brisé) ? */
    public boolean nearAltar(Player p, double radius) {
        return altarNear(p.getLocation(), radius) != null;
    }

    /** Ce bloc fait-il partie de la zone protégée d'un autel ? */
    public boolean inZone(Block b) {
        for (Altar a : altars) {
            if (a.inZone(b)) {
                return true;
            }
        }
        return false;
    }

    /** Ce chunk touche-t-il un autel ? (personne ne peut le claim) */
    public boolean altarChunk(String w, int cx, int cz) {
        for (Altar a : altars) {
            if (a.touchesChunk(w, cx, cz)) {
                return true;
            }
        }
        return false;
    }

    public boolean isLodestone(Block b) {
        return lodestoneAltar(b) != null;
    }

    private Altar lodestoneAltar(Block b) {
        for (Altar a : altars) {
            if (a.isLodestone(b)) {
                return a;
            }
        }
        return null;
    }

    private Altar daisAltar(Location l) {
        for (Altar a : altars) {
            if (a.onDais(l)) {
                return a;
            }
        }
        return null;
    }

    /** Où en est le prochain autel intact (menu admin), ou null si rien n'est attendu. */
    public String pendingState() {
        if (!pending) {
            return null;
        }
        if (!collapsing.isEmpty()) {
            return "l'autel s'effondre…";
        }
        if (meteor != null) {
            return "la météorite tombe…";
        }
        if (search != null) {
            return "recherche d'un emplacement…";
        }
        if (site != null) {
            return "emplacement trouvé, chargement…";
        }
        return "en attente (aucun emplacement trouvé : relance la chute)";
    }

    public boolean isNight() {
        Altar a = intact();
        World w = a == null ? null : a.world();
        return w != null && isNight(w);
    }

    public static boolean isNight(World w) {
        long t = w.getTime() % 24000;
        return t >= 12542 && t <= 23459;
    }

    /** Un compas à rendre à ce joueur à sa prochaine connexion. */
    void oweCompass(UUID player) {
        owedCompass.add(player);
        save();
    }

    // ───────────────────────────── Bâtir, briser, restaurer, supprimer ─────────────────────────────

    /**
     * Bâtit l'autel intact sous les pieds de l'admin (son sol devient celui de l'autel). Rend une erreur ou null.
     * L'ancien autel intact (s'il y en avait un) se brise et reste en ruine.
     */
    public String place(Player admin) {
        Location l = admin.getLocation();
        String error = place(l.getWorld(), l.getBlockX(), l.getBlockY() - 1, l.getBlockZ(), admin.getName());
        if (error == null) {
            Altar a = intact();
            if (a != null) {
                admin.teleport(a.viewpoint());
            }
        }
        return error;
    }

    /** Bâtit l'autel intact avec son sol à cette hauteur (console : /xsmp rituel placer x y z). Rend une erreur ou null. */
    public String place(World w, int bx, int by, int bz, String author) {
        if (w.getName().equalsIgnoreCase(plugin.applications().worldName())) {
            return "Pas dans la salle d'attente des candidats.";
        }
        if (by <= w.getMinHeight() || by + AltarStructure.CLEAR_HEIGHT + 2 >= w.getMaxHeight()) {
            return "Trop près du fond ou du plafond du monde.";
        }
        String busy = busy();
        if (busy != null) {
            return busy;
        }
        for (Altar other : altars) {
            if (other.flatDistance(w.getName(), bx, bz) < 2 * Altar.ZONE + 2) {
                return "Trop près de l'autel #" + other.id() + " : éloigne-toi un peu.";
            }
        }
        cancelPending();
        Altar old = intact();
        if (old != null) {
            ruin(old, "remplacé par " + author, true, false, 0);
        }
        Altar a = build(w, bx, by, bz, "admin");
        plugin.getLogger().info("Autel du rituel #" + a.id() + " bâti par " + author + " en " + a.label() + ".");
        for (Player p : Bukkit.getOnlinePlayers()) {
            offerBook(p);
        }
        refreshCompasses();
        return null;
    }

    /** Pourquoi on ne peut pas toucher aux autels maintenant (null = libre). */
    private String busy() {
        if (current != null) {
            return "Un rituel est en cours : attends qu'il se termine.";
        }
        if (passage != null && passage.busy()) {
            return "Un Passage du Compas est en cours : attends qu'il se termine.";
        }
        if (!collapsing.isEmpty()) {
            return "Un autel s'effondre : attends quelques secondes.";
        }
        return null;
    }

    /** Construit l'autel intact (fondations, vide au-dessus, plan) en notant le terrain d'origine, et l'ajoute. */
    private Altar build(World w, int bx, int by, int bz, String origin) {
        Altar a = new Altar(nextId++, w.getName(), bx, by, bz, System.currentTimeMillis(), origin, true);
        AltarSnapshot snap = new AltarSnapshot();
        snapshots.put(a.id(), snap);
        construct(w, bx, by, bz, snap::block);
        altars.add(a);
        saveSnapshot(a);
        save();
        w.playSound(new Location(w, bx + 0.5, by + 2, bz + 0.5), Sound.BLOCK_BEACON_POWER_SELECT, 1.2f, 0.8f);
        return a;
    }

    /** Pose les blocs de l'autel intact (sur des ruines, les relève). */
    private static void construct(World w, int bx, int by, int bz, Consumer<Block> record) {
        for (int dx = -AltarStructure.RADIUS; dx <= AltarStructure.RADIUS; dx++) {
            for (int dz = -AltarStructure.RADIUS; dz <= AltarStructure.RADIUS; dz++) {
                if (!AltarStructure.inDisc(dx, dz)) {
                    continue;
                }
                for (int d = 1; d <= AltarStructure.FOUNDATION_DEPTH && by - d >= w.getMinHeight(); d++) {
                    Block b = w.getBlockAt(bx + dx, by - d, bz + dz);
                    if (b.getType().isSolid()) {
                        break;
                    }
                    AltarCollapse.set(b, Material.STONE_BRICKS, null, record);
                }
                for (int dy = 1; dy <= AltarStructure.CLEAR_HEIGHT; dy++) {
                    AltarCollapse.set(w.getBlockAt(bx + dx, by + dy, bz + dz), Material.AIR, null, record);
                }
            }
        }
        for (AltarStructure.Piece piece : AltarStructure.pieces()) {
            AltarCollapse.set(w.getBlockAt(bx + piece.dx(), by + piece.dy(), bz + piece.dz()), piece.material(), null, record);
        }
    }

    /**
     * L'autel se brise : il reste en ruine (protégé, les paliers s'y font encore). {@code animate} : l'effondrement se joue
     * (après {@code delay} ticks) ; {@code spawnNext} : une météorite fera tomber un nouvel autel intact.
     */
    private void ruin(Altar a, String cause, boolean animate, boolean spawnNext, long delay) {
        if (a.wear > 0) {
            return;
        }
        a.wear = 1;
        a.brokenAt = System.currentTimeMillis();
        a.brokenBy = cause;
        if (spawnNext) {
            pending = true;
            pendingWorld = a.worldName();
            pendingX = a.x();
            pendingZ = a.z();
        }
        save();
        plugin.getLogger().info("L'autel #" + a.id() + " (" + a.label() + ") se brise : " + cause + "." + (spawnNext ? " Un nouvel autel va tomber du ciel." : ""));
        Consumer<Block> record = recorder(a);
        World w = a.world();
        if (animate && !stopping && w != null && a.chunkLoaded()) {
            collapsing.add(a);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!collapsing.contains(a)) {
                    return;
                }
                tellNear(a, "<prefix><#ffd27f>✦ L'Observatoire se brise… (usure 1/" + Altar.DEAD + ")</#ffd27f> <gray>Ses ruines n'accepteront plus "
                        + "d'étoile, mais elles entendent encore les paliers.");
                AltarCollapse.play(plugin, a, record, () -> {
                    if (collapsing.remove(a)) {
                        saveSnapshot(a);
                    }
                    landIfReady();
                });
            }, Math.max(1L, delay));
        } else if (w != null) {
            AltarCollapse.apply(a, 1, record);
            saveSnapshot(a);
        }
        if (spawnNext && !stopping) {
            startSearch();
        }
        refreshCompasses();
    }

    /** Un message aux joueurs à moins de 64 blocs de l'autel. */
    private static void tellNear(Altar a, String message) {
        Location c = a.location();
        if (c == null) {
            return;
        }
        for (Player p : c.getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(c) < 64 * 64) {
                Text.send(p, message);
            }
        }
    }

    /**
     * Une cérémonie s'est achevée sur cet autel (rituel réussi ou raté, Passage du Compas) : il s'use d'un cran.
     * Intact, il se brise (une météorite fait tomber un nouvel autel) ; au 3e cran il n'entend plus les paliers ; au 4e il
     * meurt : la magnétite éclate et les ruines ne sont plus qu'un décor, sans protection. {@code animate} : l'usure se
     * voit (après {@code delay} ticks) ; sinon (arrêt du serveur) elle est posée d'un coup.
     */
    void wear(Altar a, String cause, boolean animate, long delay) {
        if (a == null || !altars.contains(a) || collapsing.contains(a)) {
            return;
        }
        if (a.wear == 0) {
            ruin(a, cause, animate, true, delay);
            return;
        }
        a.wear = Math.min(Altar.DEAD, a.wear + 1);
        a.wornAt = System.currentTimeMillis();
        a.wornBy = cause;
        int stage = a.wear;
        save();
        plugin.getLogger().info("L'autel #" + a.id() + " (" + a.label() + ") s'use : " + Altar.stateName(stage) + " (" + stage + "/" + Altar.DEAD
                + ", " + cause + ")." + (stage >= Altar.DEAD ? " Ses ruines ne sont plus protégées." : ""));
        Consumer<Block> record = recorder(a);
        World w = a.world();
        Runnable settle = () -> {
            if (stage >= Altar.DEAD) {
                forget(a);
                tellNear(a, "<prefix><gray>Les ruines ne sont plus qu'un décor : <white>chacun peut en récupérer les pierres</white>.");
            } else {
                saveSnapshot(a);
            }
        };
        if (animate && !stopping && w != null && a.chunkLoaded()) {
            collapsing.add(a);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!collapsing.contains(a)) {
                    return;
                }
                tellNear(a, wearMessage(stage));
                AltarCollapse.decay(plugin, a, stage, record, () -> {
                    if (collapsing.remove(a)) {
                        settle.run();
                    }
                    landIfReady();
                });
            }, Math.max(1L, delay));
        } else {
            if (w != null) {
                AltarCollapse.apply(a, stage, record);
            }
            settle.run();
        }
    }

    private static String wearMessage(int stage) {
        String n = " (usure " + stage + "/" + Altar.DEAD + ")";
        return switch (stage) {
            case 2 -> "<prefix><#ffd27f>✦ L'Observatoire s'use…" + n + "</#ffd27f> <gray>Ses piliers s'effritent et la mousse gagne. "
                    + "Il entend encore les paliers et le Passage du Compas.";
            case 3 -> "<prefix><#ffd27f>✦ L'Observatoire s'épuise…" + n + "</#ffd27f> <gray>Il n'entendra plus les paliers : "
                    + "seul le Passage du Compas s'y fera encore, une dernière fois.";
            default -> "<prefix><#ffd27f>✦ La magnétite éclate : l'Observatoire s'éteint pour de bon." + n + "</#ffd27f>";
        };
    }

    /** Ce que la prochaine cérémonie fera à cet autel ({@code what} : « ce rituel », « ce passage »). */
    public String wearWarning(Altar a, String what) {
        String subject = what.isEmpty() ? what : Character.toUpperCase(what.charAt(0)) + what.substring(1);
        return switch (a == null ? 0 : a.wear) {
            case 0 -> subject + " brisera l'autel : il n'acceptera plus d'étoile, et une météorite en fera tomber un nouveau, ailleurs.";
            case 1 -> subject + " usera encore l'autel (usure 2/" + Altar.DEAD + ") ; il entendra encore les paliers.";
            case 2 -> subject + " épuisera l'autel (usure 3/" + Altar.DEAD + ") : il n'entendra plus les paliers, seulement le Passage du Compas.";
            default -> subject + " sera le dernier : l'autel tombera en ruines pour de bon (usure " + Altar.DEAD + "/" + Altar.DEAD + ").";
        };
    }

    /** L'autel est mort : il n'est plus gardé (ni protégé, ni compté), ses ruines restent comme simple décor. */
    private void forget(Altar a) {
        altars.remove(a);
        snapshots.remove(a.id());
        File f = terrainFile(a.id());
        if (f.isFile() && !f.delete()) {
            plugin.getLogger().warning("Rituel : " + f.getName() + " n'a pas pu être effacé.");
        }
        save();
        plugin.getLogger().info("L'autel #" + a.id() + " (" + a.label() + ") est mort : ses ruines sont un simple décor, que les joueurs peuvent démonter.");
    }

    /** Cherche l'emplacement du nouvel autel (à partir de l'autel brisé). */
    private void startSearch() {
        if (stopping) {
            return;
        }
        if (search != null) {
            search.cancel();
        }
        site = null;
        int gen = ++searchGen;
        World w = pendingWorld == null ? null : Bukkit.getWorld(pendingWorld);
        if (w == null) {
            w = Bukkit.getWorlds().getFirst();
        }
        search = new AltarSite(plugin, w, pendingX, pendingZ, siteMin(), siteMax(), List.copyOf(altars), niceBiomes(), found -> {
            if (gen != searchGen || !pending) {
                return;
            }
            search = null;
            if (found == null) {
                plugin.getLogger().warning("Aucun emplacement trouvé pour le nouvel autel autour de " + pendingX + ", " + pendingZ + ".");
                for (Player admin : Bukkit.getOnlinePlayers()) {
                    if (admin.hasPermission(Perms.ADMIN)) {
                        Text.send(admin, "<prefix><gold>⚠ Aucun emplacement trouvé pour le nouvel autel.</gold> <gray>Relance la chute ou bâtis-le à la main "
                                + "<dark_gray>(/xsmp rituel)");
                    }
                }
                return;
            }
            site = found;
            plugin.getLogger().info("Nouvel autel : emplacement en " + found.x() + ", " + (found.y() + 1) + ", " + found.z() + " (" + found.world().getName()
                    + ", " + found.biome().getKey().getKey() + ").");
            landIfReady();
        });
        search.start();
    }

    /** Dès que l'autel s'est effondré et que l'emplacement est connu : la météorite part (chunks du sanctuaire chargés et retenus). */
    private void landIfReady() {
        if (!pending || site == null || !collapsing.isEmpty() || meteor != null || stopping) {
            return;
        }
        AltarSite.Site s = site;
        int gen = searchGen;
        int r = SANCTUARY_RADIUS + 4;
        List<CompletableFuture<Chunk>> futures = new ArrayList<>();
        for (int cx = (s.x() - r) >> 4; cx <= (s.x() + r) >> 4; cx++) {
            for (int cz = (s.z() - r) >> 4; cz <= (s.z() + r) >> 4; cz++) {
                futures.add(s.world().getChunkAtAsync(cx, cz));
            }
        }
        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).whenComplete((v, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (gen != searchGen || !pending || site != s || meteor != null || stopping) {
                return;
            }
            for (CompletableFuture<Chunk> f : futures) {
                Chunk c = f.getNow(null);
                if (c != null && c.addPluginChunkTicket(plugin)) {
                    held.add(c);
                }
            }
            Vector from = new Vector(pendingX - s.x(), 0, pendingZ - s.z());
            meteor = new Meteor(plugin, s.ground(), from, () -> land(s));
            meteor.start();
        }));
    }

    private void releaseChunks() {
        for (Chunk c : held) {
            c.removePluginChunkTicket(plugin);
        }
        held.clear();
    }

    /** Annule le prochain autel (recherche, météorite) : un admin a bâti, restauré ou supprimé un autel. */
    private void cancelPending() {
        pending = false;
        site = null;
        searchGen++;
        if (search != null) {
            search.cancel();
            search = null;
        }
        if (meteor != null) {
            meteor.stop();
            meteor = null;
        }
        releaseChunks();
    }

    /** La météorite touche le sol : l'autel se bâtit au cœur de son sanctuaire doré. */
    private void land(AltarSite.Site s) {
        meteor = null;
        site = null;
        pending = false;
        if (intact() != null) {
            releaseChunks();
            save();
            return;
        }
        Altar a = build(s.world(), s.x(), s.y(), s.z(), "météorite");
        AltarSnapshot snap = snapshot(a);
        if (sanctuary()) {
            Biome biome = Sanctuary.biome();
            if (biome != null) {
                Sanctuary.paint(s.world(), s.x(), s.y(), s.z(), SANCTUARY_RADIUS, biome, snap);
            }
            Sanctuary.decorate(s.world(), s.x(), s.z(), SANCTUARY_RADIUS, snap);
            saveSnapshot(a);
        }
        releaseChunks();
        save();
        refreshCompasses();
        plugin.getLogger().info("Nouvel autel #" + a.id() + " tombé du ciel en " + a.label() + ".");
        if (stopping) {
            return;
        }
        Location c = a.location();
        for (Player p : Bukkit.getOnlinePlayers()) {
            String where = c != null && p.getWorld().equals(c.getWorld()) ? " vers le <white>" + cardinal(p.getLocation(), c) + "</white><#ffd27f>" : "";
            Text.send(p, "<prefix><#ffd27f>✦ Un nouvel Observatoire du Géomètre est tombé du ciel" + where + ".</#ffd27f> <gray>Les boussoles pointent "
                    + "vers lui : lui seul accepte l'étoile.");
            if (p.hasPermission(Perms.ADMIN)) {
                Text.send(p, "<prefix><dark_gray>Autel #" + a.id() + " : " + Text.escape(a.label()) + " <click:run_command:'/xsmp rituel tp " + a.id()
                        + "'><#ffd27f>[Y aller]</click>");
            }
        }
    }

    /** « nord », « sud-est »… de {@code from} vers {@code to}. */
    public static String cardinal(Location from, Location to) {
        double deg = Math.toDegrees(Math.atan2(to.getX() - from.getX(), from.getZ() - to.getZ()));
        String[] names = {"nord", "nord-est", "est", "sud-est", "sud", "sud-ouest", "ouest", "nord-ouest"};
        return names[Math.floorMod(Math.round(deg / 45.0), 8)];
    }

    /**
     * Admin : brise l'autel intact et fait tomber un nouvel autel ailleurs (sans autel intact : relance la chute).
     * Rend une erreur ou null.
     */
    public String relocate(String by) {
        String why = busy();
        if (why != null) {
            return why;
        }
        Altar a = intact();
        if (a != null) {
            ruin(a, "brisé par " + by, true, true, 0);
            return null;
        }
        if (meteor != null || search != null) {
            return "Un nouvel autel est déjà en route.";
        }
        if (!pending) {
            Altar last = altars.isEmpty() ? null : altars.getLast();
            World w = last != null && last.world() != null ? last.world() : Bukkit.getWorlds().getFirst();
            pending = true;
            pendingWorld = w.getName();
            pendingX = last != null ? last.x() : w.getSpawnLocation().getBlockX();
            pendingZ = last != null ? last.z() : w.getSpawnLocation().getBlockZ();
            save();
        }
        startSearch();
        return null;
    }

    /** Admin : l'autel s'use d'un cran, comme après une cérémonie (intact, il se brise et une météorite tombe). Rend une erreur ou null. */
    public String wearNow(Altar a, String by) {
        String why = busy();
        if (why != null) {
            return why;
        }
        if (!altars.contains(a)) {
            return "Cet autel n'existe plus.";
        }
        wear(a, "usé par " + by, true, 1);
        return null;
    }

    /**
     * Admin : un autel brisé redevient l'autel intact. L'autel intact actuel (celui tombé du ciel) est supprimé et son
     * terrain d'origine rendu. {@code done} reçoit le message final. Rend une erreur ou null.
     */
    public String restore(Altar ruin, String by, Consumer<String> done) {
        if (!ruin.broken()) {
            return "Cet autel est déjà intact.";
        }
        World w = ruin.world();
        if (w == null) {
            return "Le monde de cet autel n'est pas chargé.";
        }
        String why = busy();
        if (why != null) {
            return why;
        }
        cancelPending();
        Altar old = intact();
        if (old != null) {
            removeAltar(old, "remplacé par l'autel #" + ruin.id() + " restauré par " + by, null);
        }
        ruin.wear = 0;
        ruin.brokenAt = 0;
        ruin.brokenBy = null;
        ruin.wornAt = 0;
        ruin.wornBy = null;
        save();
        w.getChunkAtAsync(ruin.x() >> 4, ruin.z() >> 4).whenComplete((chunk, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
            Consumer<Block> record = recorder(ruin);
            construct(w, ruin.x(), ruin.y(), ruin.z(), record);
            saveSnapshot(ruin);
            Location c = ruin.location();
            w.playSound(c, Sound.BLOCK_BEACON_ACTIVATE, 2f, 0.8f);
            w.spawnParticle(Particle.END_ROD, c, 80, 2.5, 1.5, 2.5, 0.05);
            w.spawnParticle(Particle.WAX_ON, c, 60, 3, 0.5, 3, 0.3);
            refreshCompasses();
            plugin.getLogger().info("L'autel #" + ruin.id() + " (" + ruin.label() + ") est restauré par " + by + ".");
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!p.hasPermission(Perms.ADMIN)) {
                    Text.send(p, "<prefix><#ffd27f>✦ L'autel intact a changé de place.</#ffd27f> <gray>Les boussoles pointent vers lui.");
                }
            }
            if (done != null) {
                done.accept("L'autel #" + ruin.id() + " est de nouveau intact" + (old != null ? " ; l'autel #" + old.id() + " est supprimé" : "") + ".");
            }
        }));
        return null;
    }

    /**
     * Admin : supprime un autel. Si son terrain d'origine est connu, il est rendu (blocs et biomes) ; sinon les blocs
     * restent, simplement plus protégés. Rend une erreur ou null.
     */
    public String delete(Altar a, String by, Consumer<String> done) {
        if (current != null && current.altar == a) {
            return "Un rituel est en cours sur cet autel.";
        }
        if (passage != null && passage.busy()) {
            return "Un Passage du Compas est en cours : attends qu'il se termine.";
        }
        if (collapsing.contains(a)) {
            return "Cet autel s'effondre : attends quelques secondes.";
        }
        removeAltar(a, "supprimé par " + by, done);
        refreshCompasses();
        return null;
    }

    private void removeAltar(Altar a, String why, Consumer<String> done) {
        altars.remove(a);
        AltarSnapshot snap = a.terrain ? snapshot(a) : null;
        snapshots.remove(a.id());
        save();
        plugin.getLogger().info("Autel #" + a.id() + " (" + a.label() + ") retiré : " + why + ".");
        World w = a.world();
        if (snap == null || snap.isEmpty() || w == null) {
            if (done != null) {
                done.accept("Autel #" + a.id() + " retiré" + (a.terrain ? "." : " : ses blocs restent (bâti avant la 1.7.5), plus protégés."));
            }
            return;
        }
        List<CompletableFuture<Chunk>> futures = new ArrayList<>();
        for (long c : snap.chunks()) {
            futures.add(w.getChunkAtAsync(AltarSnapshot.chunkX(c), AltarSnapshot.chunkZ(c)));
        }
        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).whenComplete((v, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
            snap.restore(w);
            File f = terrainFile(a.id());
            if (f.isFile() && !f.delete()) {
                plugin.getLogger().warning("Rituel : " + f.getName() + " n'a pas pu être effacé.");
            }
            if (done != null) {
                done.accept("Autel #" + a.id() + " supprimé : le terrain d'origine est revenu.");
            }
        }));
    }

    void setBulbs(Altar a, boolean lit) {
        World w = a == null ? null : a.world();
        if (w == null || !a.chunkLoaded()) {
            return;
        }
        for (int i = 0; i < AltarStructure.PILLARS.length; i++) {
            setBulb(w, a, i, lit);
        }
    }

    private static void setBulb(World w, Altar a, int pillar, boolean lit) {
        int[] p = AltarStructure.PILLARS[pillar];
        Block b = w.getBlockAt(a.x() + p[0], a.y() + AltarStructure.BULB_HEIGHT, a.z() + p[1]);
        if (b.getBlockData() instanceof CopperBulb bulb && bulb.isLit() != lit) {
            bulb.setLit(lit);
            b.setBlockData(bulb, false);
        }
    }

    /** Les autels « respirent » la nuit quand quelqu'un est près d'eux ; les ruines, plus faiblement, et de moins en moins. */
    private void ambient() {
        for (Altar a : altars) {
            World w = a.world();
            if (w == null || (current != null && current.altar == a) || collapsing.contains(a) || !a.chunkLoaded() || (nightOnly() && !isNight(w))) {
                continue;
            }
            Location c = new Location(w, a.x() + 0.5, a.y() + 2.1, a.z() + 0.5);
            boolean someone = false;
            for (Player p : w.getPlayers()) {
                if (p.getLocation().distanceSquared(c) < 32 * 32) {
                    someone = true;
                    break;
                }
            }
            if (!someone) {
                continue;
            }
            if (a.wear >= Altar.SPENT) {
                w.spawnParticle(Particle.ENCHANT, c, 1, 0.4, 0.3, 0.4, 0.2);
                w.spawnParticle(Particle.WHITE_ASH, c, 10, 3.0, 1.0, 3.0, 0);
            } else if (a.wear > 0) {
                w.spawnParticle(Particle.ENCHANT, c, a.wear == 1 ? 4 : 2, 0.5, 0.4, 0.5, 0.4);
                w.spawnParticle(Particle.WHITE_ASH, c, 6, 2.5, 1.0, 2.5, 0);
            } else {
                w.spawnParticle(Particle.ENCHANT, c, 10, 0.5, 0.4, 0.5, 0.6);
                w.spawnParticle(Particle.END_ROD, c.clone().add(0, 0.2, 0), 1, 0.25, 0.1, 0.25, 0.01);
            }
        }
    }

    // ───────────────────────────── Boussoles, livre, compas ─────────────────────────────

    /** Les boussoles du joueur pointent vers l'autel intact (le spawn du monde ne change pas). */
    public void applyCompass(Player p) {
        Location l = altarLocation();
        if (l != null && compasses()) {
            p.setCompassTarget(l);
        }
    }

    public void resetCompass(Player p) {
        p.setCompassTarget(Bukkit.getWorlds().getFirst().getSpawnLocation());
    }

    /** Les boussoles de tout le monde (après un changement d'autel ou de réglage). Pendant la chute d'un nouvel autel, elles ne bougent pas. */
    public void refreshCompasses() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (placed() && compasses()) {
                applyCompass(p);
            } else if (!compasses() || !pending) {
                resetCompass(p);
            }
        }
    }

    public ItemStack book() {
        ClaimManager claims = plugin.claims();
        return RitualBook.create(new RitualBook.Settings(ClaimManager.itemName(item()), creditsPerItem(), Math.max(1, claims.chunkCost()),
                minMembers(), nightOnly(), tiers().stream().map(RitualTiers.Offering::label).toList(), creditsPerTier(), battle(),
                passageCooldownHours()));
    }

    /** Donne le livre une seule fois (nouveau joueur accepté, ou ancien joueur à sa connexion). */
    public void offerBook(Player p) {
        if (!hasAltars() || !bookEnabled() || !plugin.claims().enabled() || bookGiven.contains(p.getUniqueId())
                || plugin.applications().isWaiting(p)) {
            return;
        }
        bookGiven.add(p.getUniqueId());
        save();
        giveBook(p);
    }

    public void giveBook(Player p) {
        plugin.give(p, book());
        Text.send(p, "<prefix><#ffd27f>📖 Tu as reçu le <white>Traité de l'Arpenteur</white> : il raconte le rituel de l'Étoile, qui donne "
                + "un territoire. <dark_gray>(/claim livre pour en ravoir un)");
        p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 1f);
    }

    private static boolean isTreatise(ItemStack it) {
        return it != null && it.getType() == Material.WRITTEN_BOOK && it.getItemMeta() instanceof BookMeta m
                && RitualBook.TITLE.equals(m.getTitle()) && RitualBook.AUTHOR.equals(m.getAuthor());
    }

    /** Remet à jour les Traités de l'Arpenteur du joueur (texte des réglages actuels, sans coordonnées). */
    public void refreshBooks(Player p) {
        PlayerInventory inv = p.getInventory();
        BookMeta fresh = null;
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack it = inv.getItem(i);
            if (!isTreatise(it)) {
                continue;
            }
            if (fresh == null) {
                fresh = (BookMeta) book().getItemMeta();
            }
            if (!((BookMeta) it.getItemMeta()).pages().equals(fresh.pages())) {
                it.setItemMeta(fresh);
                inv.setItem(i, it);
            }
        }
    }

    /** Un ancien Traité s'ouvre : il est d'abord remis à jour. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onReadBook(PlayerInteractEvent event) {
        if (event.getHand() == null || (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK)) {
            return;
        }
        ItemStack it = event.getItem();
        if (!isTreatise(it)) {
            return;
        }
        BookMeta fresh = (BookMeta) book().getItemMeta();
        if (((BookMeta) it.getItemMeta()).pages().equals(fresh.pages())) {
            return;
        }
        event.setCancelled(true);
        Player p = event.getPlayer();
        ItemStack updated = it.clone();
        updated.setItemMeta(fresh);
        p.getInventory().setItem(event.getHand(), updated);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) {
                p.openBook(updated);
            }
        });
    }

    /** Juste après la sortie de la salle d'attente (candidature acceptée). */
    public void afterRelease(Player p) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) {
                offerBook(p);
                applyCompass(p);
            }
        }, 80L);
    }

    /** Donne un compas (admin) : le joueur peut borner le territoire de sa faction, ou le sien. */
    public void grantCompass(Player p) {
        plugin.claims().addSurveyor(p.getUniqueId());
        plugin.give(p, compass.create(p));
        Text.send(p, "<prefix><#ffd27f>✦ Un admin t'a confié le Compas du Géomètre</#ffd27f> <gray>: clic droit pour ajouter le chunk où tu es, "
                + "accroupi + clic droit pour envoyer ta demande.");
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) {
                return;
            }
            applyCompass(p);
            refreshBooks(p);
            if (plugin.applications().isWaiting(p)) {
                return;
            }
            if (owedCompass.remove(p.getUniqueId())) {
                save();
                if (!compass.has(p)) {
                    plugin.give(p, compass.create(p));
                    Text.send(p, "<prefix><#ffd27f>✦ Le rituel s'est achevé pendant ton absence</#ffd27f> <gray>: voici ton Compas du Géomètre.");
                }
            }
            offerBook(p);
        }, 40L);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) {
                applyCompass(p);
            }
        }, 2L);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player p = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) {
                applyCompass(p);
            }
        }, 2L);
    }

    /** Clic droit sur la magnétite d'un autel : un nouveau compas pour qui a fait le rituel, sinon un indice. */
    @EventHandler(priority = EventPriority.LOW)
    public void onLodestone(PlayerInteractEvent event) {
        Block b = event.getClickedBlock();
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK || b == null) {
            return;
        }
        Altar altar = lodestoneAltar(b);
        if (altar == null) {
            return;
        }
        ItemStack hand = event.getItem();
        if (hand != null && hand.getType() == Material.COMPASS) {
            return; // boussole de magnétite : laissée au jeu
        }
        event.setCancelled(true);
        Player p = event.getPlayer();
        if (!cooldown(p, 1000)) {
            return;
        }
        ClaimManager claims = plugin.claims();
        if (claims.isSurveyor(p.getUniqueId(), claims.ownerOf(p))) {
            if (p.getUniqueId().equals(compass.owner(hand)) && passage != null) {
                passage.open(p); // Passage du Compas : choisir l'héritier
            } else if (compass.has(p)) {
                Text.send(p, "<prefix><gray>La magnétite vibre doucement : ton compas est déjà avec toi. <dark_gray>(tiens-le en main et clique "
                        + "la magnétite pour le transmettre à un autre membre : le Passage du Compas)");
            } else {
                plugin.give(p, compass.create(p));
                Text.send(p, "<prefix><#ffd27f>✦ L'autel te confie un nouveau Compas du Géomètre.");
                p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
            }
            return;
        }
        RitualTiers.Offering o = offering(claims.ownerOf(p));
        String usure = " <dark_gray>(usure " + altar.wear + "/" + Altar.DEAD + ")";
        if (!altar.acceptsTiers()) {
            Text.send(p, "<prefix><gray>La magnétite est presque éteinte : cet autel épuisé n'entend plus que le Passage du Compas." + usure
                    + " <gray>Pour " + (o.star() ? "l'étoile, suis ta boussole jusqu'à <white>l'autel intact</white>." : "les paliers, trouve un autre autel."));
            return;
        }
        if (altar.broken() && o.star()) {
            Text.send(p, "<prefix><gray>La magnétite est fendue : cet autel brisé n'accepte plus d'étoile. Suis ta boussole jusqu'à "
                    + "<white>l'autel intact</white>." + usure);
            return;
        }
        String what = o.star() ? RitualBook.article(ClaimManager.itemName(o.item())) : o.label();
        String state = switch (altar.wear) {
            case 0 -> "La magnétite est froide. ";
            case 1 -> "La magnétite est fendue, mais elle entend encore les paliers. ";
            default -> "La magnétite se fissure : elle entend encore les paliers, plus pour longtemps. ";
        };
        Text.send(p, "<prefix><gray>" + state + "Jette " + Text.escape(what) + " sur l'autel" + (nightOnly() ? ", de nuit," : "") + " pour sceller un pacte"
                + (o.star() ? "" : " (" + stageLabel(o) + ")") + "." + usure + " <dark_gray>(Traité de l'Arpenteur : /claim livre)");
    }

    private boolean cooldown(Player p, long millis) {
        long now = System.currentTimeMillis();
        Long last = lastMessage.get(p.getUniqueId());
        if (last != null && now - last < millis) {
            return false;
        }
        lastMessage.put(p.getUniqueId(), now);
        return true;
    }

    // ───────────────────────────── Le rituel ─────────────────────────────

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        Item item = event.getItemDrop();
        if (!plugin.claims().enabled() || !offeringMaterial(item.getItemStack().getType())
                || altarNear(event.getPlayer().getLocation(), TRACK_RADIUS) == null) {
            return;
        }
        tracked.put(item.getUniqueId(), event.getPlayer().getUniqueId());
        trackedSince.put(item.getUniqueId(), System.currentTimeMillis());
        if (watchTask == null) {
            watchTask = Bukkit.getScheduler().runTaskTimer(plugin, this::watch, 2L, 2L);
        }
    }

    /** Deux tas se rejoignent avant d'arriver sur l'autel : c'est l'autre qui compte. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMerge(ItemMergeEvent event) {
        UUID thrower = tracked.remove(event.getEntity().getUniqueId());
        Long since = trackedSince.remove(event.getEntity().getUniqueId());
        if (thrower != null && since != null) {
            tracked.put(event.getTarget().getUniqueId(), thrower);
            trackedSince.put(event.getTarget().getUniqueId(), since);
        }
    }

    /** Une offrande posée sur un autel, en attendant le reste : le nettoyage du sol n'y touche pas. */
    public boolean onAltar(Item item) {
        return !altars.isEmpty() && offeringMaterial(item.getItemStack().getType()) && daisAltar(item.getLocation()) != null;
    }

    /** L'Étoile ou l'objet d'un palier (les autres objets jetés près de l'autel sont ignorés). */
    private boolean offeringMaterial(Material m) {
        if (m == item()) {
            return true;
        }
        for (RitualTiers.Offering o : tiers()) {
            if (o.item() == m) {
                return true;
            }
        }
        return false;
    }

    private void watch() {
        Iterator<Map.Entry<UUID, UUID>> it = tracked.entrySet().iterator();
        long now = System.currentTimeMillis();
        while (it.hasNext()) {
            Map.Entry<UUID, UUID> e = it.next();
            Entity ent = Bukkit.getEntity(e.getKey());
            Long since = trackedSince.get(e.getKey());
            if (!(ent instanceof Item item) || !item.isValid() || since == null || now - since > 15_000) {
                it.remove();
                trackedSince.remove(e.getKey());
                continue;
            }
            Altar altar = daisAltar(item.getLocation());
            if (altar == null) {
                continue;
            }
            it.remove();
            trackedSince.remove(e.getKey());
            arrive(item, e.getValue(), altar);
        }
        if (tracked.isEmpty() && watchTask != null) {
            watchTask.cancel();
            watchTask = null;
        }
    }

    /**
     * Un objet arrive sur un autel. Il doit être celui que le territoire doit offrir maintenant (l'Étoile, seulement à
     * l'autel intact, puis les paliers, sur n'importe quel autel) ; les objets jetés par les membres s'additionnent.
     */
    private void arrive(Item item, UUID thrower, Altar altar) {
        Player p = Bukkit.getPlayer(thrower);
        if (p == null || !item.isValid()) {
            return;
        }
        String error = conditions(p, altar);
        if (error != null) {
            reject(item, p, altar, error);
            return;
        }
        String owner = plugin.claims().ownerOf(p);
        RitualTiers.Offering o = offering(owner);
        if (item.getItemStack().getType() != o.item()) {
            reject(item, p, altar, "il attend " + o.label() + " (" + stageLabel(o) + ").");
            return;
        }
        List<Item> pool = pool(owner, o.item(), altar);
        int sum = 0;
        for (Item i : pool) {
            sum += i.getItemStack().getAmount();
        }
        if (sum < o.amount()) {
            for (Item i : pool) {
                i.setTicksLived(1); // les gros paliers se posent en plusieurs piles : 5 minutes de plus à chaque ajout
            }
            Location l = item.getLocation();
            l.getWorld().spawnParticle(Particle.ENCHANT, l, 12, 0.3, 0.3, 0.3, 0.5);
            l.getWorld().playSound(l, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 0.6f + 0.8f * sum / o.amount());
            String msg = "<#ffd27f>✦ L'autel attend <white>" + sum + " / " + o.amount() + "</white> × " + Text.escape(ClaimManager.itemName(o.item()))
                    + " <dark_gray>(" + stageLabel(o) + ")";
            for (Player m : nearMembers(owner, altar)) {
                m.sendActionBar(Text.mm(msg));
            }
            return;
        }
        consume(pool, o.amount(), altar);
        begin(p, owner, o, altar);
    }

    /** « l'Étoile » ou « palier 3 » */
    public static String stageLabel(RitualTiers.Offering o) {
        return o.star() ? "pacte de l'Étoile" : "palier " + o.stage();
    }

    /** Les objets de ce type posés sur l'autel par les membres du territoire. */
    private List<Item> pool(String owner, Material m, Altar altar) {
        List<Item> list = new ArrayList<>();
        World w = altar.world();
        if (w == null) {
            return list;
        }
        for (Entity e : w.getNearbyEntities(new Location(w, altar.x() + 0.5, altar.y() + 2, altar.z() + 0.5), 2.5, 2.5, 2.5)) {
            if (e instanceof Item i && i.isValid() && i.getItemStack().getType() == m && altar.onDais(i.getLocation())) {
                UUID by = i.getThrower();
                if (by != null && plugin.claims().isMember(by, owner)) {
                    list.add(i);
                }
            }
        }
        return list;
    }

    /** Prend {@code amount} objets dans le tas ; le surplus est repoussé vers son lanceur. */
    private void consume(List<Item> pool, int amount, Altar altar) {
        int need = amount;
        for (Item i : pool) {
            ItemStack s = i.getItemStack();
            int take = Math.min(need, s.getAmount());
            need -= take;
            if (take >= s.getAmount()) {
                i.remove();
                continue;
            }
            s.setAmount(s.getAmount() - take);
            i.setItemStack(s);
            push(i, i.getThrower() == null ? null : Bukkit.getPlayer(i.getThrower()), altar);
        }
    }

    private static void push(Item item, Player toward, Altar altar) {
        Location l = item.getLocation();
        Vector back = toward != null && toward.getWorld() == l.getWorld()
                ? toward.getLocation().toVector().subtract(l.toVector())
                : new Vector(l.getX() - (altar.x() + 0.5), 0, l.getZ() - (altar.z() + 0.5));
        back.setY(0);
        if (back.lengthSquared() < 0.01) {
            back = new Vector(1, 0, 0);
        }
        item.setVelocity(back.normalize().multiply(0.45).setY(0.35));
    }

    /**
     * Pourquoi l'autel où ce joueur doit aller refuse son rituel maintenant (null = il l'accepte) : l'autel intact pour
     * l'Étoile ; pour un palier, l'autel le plus proche (à défaut l'autel intact).
     */
    public String conditions(Player p) {
        RitualTiers.Offering o = offering(plugin.claims().ownerOf(p));
        Altar a = o.star() ? null : altarNear(p.getLocation(), 64);
        if (a == null) {
            a = intact();
        }
        return a == null ? "il n'y a pas d'autel intact pour l'instant." : conditions(p, a);
    }

    /** Pourquoi cet autel refuse le rituel de ce joueur maintenant (null = il l'accepte). */
    public String conditions(Player p, Altar altar) {
        ClaimManager claims = plugin.claims();
        if (!claims.enabled()) {
            return "les territoires sont désactivés sur ce serveur.";
        }
        if (current != null) {
            return "un rituel est déjà en cours, attends qu'il s'achève.";
        }
        if (passage != null && passage.busy()) {
            return "un Passage du Compas est en cours, attends qu'il s'achève.";
        }
        if (collapsing.contains(altar)) {
            return "il s'effondre.";
        }
        if (plugin.applications().isWaiting(p)) {
            return "ta candidature n'est pas encore acceptée.";
        }
        RitualTiers.Offering o = offering(claims.ownerOf(p));
        if (o.star() && altar.broken()) {
            return "cet autel est brisé, il n'accepte plus d'étoile. Suis ta boussole jusqu'à l'autel intact.";
        }
        if (!altar.acceptsTiers()) {
            return "cet autel est épuisé, il n'entend plus les paliers (seulement le Passage du Compas). Trouve un autre autel.";
        }
        World w = altar.world();
        if (w == null) {
            return "l'autel est introuvable.";
        }
        if (nightOnly() && !isNight(w)) {
            return "il dort. Reviens à la nuit tombée.";
        }
        if (battle() && w.getDifficulty() == Difficulty.PEACEFUL) {
            return "le monde est en Paisible : les gardiens de l'autel ne peuvent pas s'éveiller.";
        }
        String owner = claims.ownerOf(p);
        int need = needed(owner);
        int here = nearMembers(owner, altar).size();
        if (here < need) {
            return "il faut " + need + " membres de " + Text.plain(Text.mm(claims.ownerTag(owner))) + " près de lui (" + here + " ici).";
        }
        return null;
    }

    private int needed(String owner) {
        if (ClaimManager.isPersonal(owner)) {
            return 1;
        }
        return Math.max(1, Math.min(minMembers(), plugin.claims().members(owner).size()));
    }

    /** Les membres du territoire près de cet autel (vivants, pas spectateurs). */
    List<Player> nearMembers(String owner, Altar altar) {
        List<Player> list = new ArrayList<>();
        Location c = altar.location();
        if (c == null) {
            return list;
        }
        for (Player p : c.getWorld().getPlayers()) {
            if (p.getGameMode() != GameMode.SPECTATOR && !p.isDead() && p.getLocation().distanceSquared(c) <= PRESENCE_RADIUS * PRESENCE_RADIUS
                    && plugin.claims().isMember(p.getUniqueId(), owner)) {
                list.add(p);
            }
        }
        return list;
    }

    private void reject(Item item, Player p, Altar altar, String why) {
        Location l = item.getLocation();
        push(item, p, altar);
        l.getWorld().spawnParticle(Particle.SMOKE, l, 12, 0.2, 0.2, 0.2, 0.02);
        l.getWorld().playSound(l, Sound.BLOCK_BEACON_DEACTIVATE, 0.8f, 1.4f);
        if (cooldown(p, 1500)) {
            Text.send(p, "<prefix><gray>✦ L'autel repousse ton offrande : <white>" + Text.escape(why));
        }
    }

    private enum Phase { ASCENSION, BATTLE, FINALE }

    /** Un rituel en cours : l'offrande s'élève, les gardiens la défendent, puis le pacte est scellé. */
    private final class Performance {
        final UUID thrower;
        final String name;
        final String owner;
        final RitualTiers.Offering offering;
        final ItemDisplay star;
        final Altar altar;
        BukkitTask task;
        Phase phase = Phase.ASCENSION;
        int phaseTick;
        RitualBattle.Fight fight;

        Performance(UUID thrower, String name, String owner, RitualTiers.Offering offering, ItemDisplay star, Altar altar) {
            this.thrower = thrower;
            this.name = name;
            this.owner = owner;
            this.offering = offering;
            this.star = star;
            this.altar = altar;
        }
    }

    /** Un rituel est-il en cours ? */
    public boolean performing() {
        return current != null;
    }

    private void begin(Player p, String owner, RitualTiers.Offering o, Altar altar) {
        World w = altar.world();
        Location c = new Location(w, altar.x() + 0.5, altar.y() + 2.3, altar.z() + 0.5);
        ItemDisplay star = w.spawn(c, ItemDisplay.class, d -> {
            d.setItemStack(new ItemStack(o.item()));
            d.setPersistent(false);
            d.setBillboard(Display.Billboard.FIXED);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setGlowing(true);
            d.setGlowColorOverride(ClaimManager.GOLD);
            d.setTeleportDuration(2);
            d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(0.9f, 0.9f, 0.9f), new AxisAngle4f()));
        });
        current = new Performance(p.getUniqueId(), p.getName(), owner, o, star, altar);
        setBulbs(altar, false);
        w.playSound(c, Sound.BLOCK_BEACON_ACTIVATE, 1.5f, 0.8f);
        w.playSound(c, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1.2f, 0.7f);
        p.sendActionBar(Text.mm("<#ffd27f>✦ L'autel accepte ton offrande..."));
        if (battle()) {
            for (Player m : nearMembers(owner, altar)) {
                Text.send(m, "<prefix><#ffd27f>✦ L'autel accepte l'offrande de " + Text.escape(p.getName()) + "</#ffd27f> <gray>(" + Text.escape(o.label())
                        + ") : ses gardiens vont s'éveiller. <white>Restez près de lui et défendez-la</white> — trois vagues, la dernière est terrible. "
                        + "Si vous tombez tous, l'offrande est perdue.");
            }
        }
        String warning = wearWarning(altar, "réussi ou non, ce rituel");
        for (Player m : nearMembers(owner, altar)) {
            Text.send(m, "<prefix><dark_gray>" + warning);
        }
        Performance r = current;
        r.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> step(r), 1L, 1L);
    }

    private void step(Performance r) {
        if (current != r) {
            r.task.cancel();
            return;
        }
        World w = r.altar.world();
        if (w == null) {
            abort(r, "l'autel est introuvable");
            return;
        }
        r.phaseTick++;
        switch (r.phase) {
            case ASCENSION -> ascend(r, w);
            case BATTLE -> defend(r, w);
            case FINALE -> finale(r, w);
        }
    }

    /** L'offrande s'élève et les piliers s'éveillent un à un. */
    private void ascend(Performance r, World w) {
        Altar a = r.altar;
        int t = r.phaseTick;
        double rise = Math.min(1.0, t / 100.0);
        double ease = rise * rise * (3 - 2 * rise);
        Location s = new Location(w, a.x() + 0.5, a.y() + 2.3 + ease * 2.2, a.z() + 0.5);
        spin(r, s, t, 9);
        orbit(w, a, s, t);
        for (int i = 0; i < AltarStructure.PILLARS.length; i++) {
            int at = 15 + i * 20;
            if (t == at) {
                awaken(a, i);
            } else if (t > at && t % 3 == 0) {
                beam(w, pillarTop(a, i), s);
            }
        }
        if (t == 90) {
            if (battle()) {
                w.playSound(s, Sound.ENTITY_WARDEN_HEARTBEAT, 2f, 0.6f);
                w.playSound(s, Sound.BLOCK_BELL_RESONATE, 1.5f, 0.6f);
            } else {
                w.playSound(s, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 1.5f, 0.7f);
                w.playSound(s, Sound.BLOCK_CONDUIT_ACTIVATE, 1.5f, 1.0f);
            }
            w.spawnParticle(Particle.REVERSE_PORTAL, s, 80, 0.6, 0.6, 0.6, 0.05);
        }
        if (t < ASCEND) {
            return;
        }
        r.phaseTick = 0;
        if (battle()) {
            r.phase = Phase.BATTLE;
            if (r.star.isValid()) {
                r.star.setGlowColorOverride(Color.fromRGB(0xc792ff));
            }
            r.fight = battle.start(r.owner, new Location(w, a.x() + 0.5, a.y() + 1, a.z() + 0.5));
        } else {
            r.phase = Phase.FINALE;
        }
    }

    /** Les gardiens attaquent : l'offrande flotte au-dessus de l'autel tant qu'ils ne sont pas vaincus. */
    private void defend(Performance r, World w) {
        Altar a = r.altar;
        int t = r.phaseTick;
        Location s = top(a).add(0, Math.sin(t / 15.0) * 0.15, 0);
        spin(r, s, t, 4);
        if (t % 8 == 0) {
            for (int i = 0; i < AltarStructure.PILLARS.length; i++) {
                beam(w, pillarTop(a, i), s);
            }
        }
        if (t % 10 == 0) {
            w.spawnParticle(Particle.ENCHANT, a.x() + 0.5, a.y() + 2.2, a.z() + 0.5, 8, 0.7, 0.3, 0.7, 1.0);
        }
        RitualBattle.State state = r.fight.tick();
        if (state == RitualBattle.State.WON) {
            List<Player> victors = r.fight.victors();
            r.fight.end();
            plugin.relics().spoils(victors, s);
            victors.forEach(plugin::bossBeaten);
            r.fight = null;
            r.phase = Phase.FINALE;
            r.phaseTick = 0;
            if (r.star.isValid()) {
                r.star.setGlowColorOverride(ClaimManager.GOLD);
            }
            Title title = Title.title(Text.mm("<#ffd27f>✦ Les gardiens sont vaincus ✦"), Text.mm("<gray>L'autel reconnaît votre offrande"),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(2), Duration.ofMillis(500)));
            for (Player m : w.getPlayers()) {
                if (m.getLocation().distanceSquared(s) < 48 * 48) {
                    m.showTitle(title);
                }
            }
        } else if (state == RitualBattle.State.LOST) {
            fail(r, r.fight.failure());
        }
    }

    /** Le pacte est scellé : foudre, totems. */
    private void finale(Performance r, World w) {
        Altar a = r.altar;
        int t = r.phaseTick;
        Location s = top(a);
        spin(r, s, t, 15);
        orbit(w, a, s, t);
        if (t % 3 == 0) {
            for (int i = 0; i < AltarStructure.PILLARS.length; i++) {
                beam(w, pillarTop(a, i), s);
            }
        }
        if (t == 20) {
            w.playSound(s, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 1.5f, 0.7f);
            w.playSound(s, Sound.BLOCK_CONDUIT_ACTIVATE, 1.5f, 1.0f);
            w.spawnParticle(Particle.REVERSE_PORTAL, s, 80, 0.6, 0.6, 0.6, 0.05);
        }
        if (t >= FINALE) {
            if (lightning()) {
                w.strikeLightningEffect(new Location(w, a.x() + 0.5, a.y() + 2, a.z() + 0.5));
            }
            w.spawnParticle(Particle.TOTEM_OF_UNDYING, s, 140, 0.4, 0.6, 0.4, 0.5);
            w.spawnParticle(Particle.END_ROD, s, 40, 0.3, 0.3, 0.3, 0.15);
            w.playSound(s, Sound.ENTITY_PLAYER_LEVELUP, 1.2f, 0.6f);
            complete(r, true);
        }
    }

    private static Location top(Altar a) {
        return new Location(a.world(), a.x() + 0.5, a.y() + 4.5, a.z() + 0.5);
    }

    private static void spin(Performance r, Location s, int t, int speed) {
        if (t % 2 == 0 && r.star.isValid()) {
            s.setYaw((t * speed) % 360);
            r.star.teleport(s);
        }
    }

    private static void orbit(World w, Altar a, Location s, int t) {
        if (t % 2 == 0) {
            for (int i = 0; i < 2; i++) {
                double angle = t * 0.22 + i * Math.PI;
                w.spawnParticle(Particle.END_ROD, s.getX() + Math.cos(angle) * 0.9, s.getY() - 0.2, s.getZ() + Math.sin(angle) * 0.9, 1, 0, 0, 0, 0);
            }
        }
        if (t % 4 == 0) {
            w.spawnParticle(Particle.ENCHANT, a.x() + 0.5, a.y() + 2.2, a.z() + 0.5, 14, 0.7, 0.3, 0.7, 1.0);
        }
    }

    /** Le haut du pilier (là où est l'ampoule ; sur une ruine, la lumière flotte où elle était). */
    Location pillarTop(Altar a, int i) {
        int[] p = AltarStructure.PILLARS[i];
        return new Location(a.world(), a.x() + p[0] + 0.5, a.y() + AltarStructure.BULB_HEIGHT + 0.5, a.z() + p[1] + 0.5);
    }

    void awaken(Altar a, int i) {
        World w = a.world();
        if (w == null) {
            return;
        }
        Location top = pillarTop(a, i);
        setBulb(w, a, i, true);
        w.spawnParticle(Particle.SOUL_FIRE_FLAME, top.clone().add(0, -2, 0), 24, 0.15, 1.3, 0.15, 0.01);
        w.spawnParticle(Particle.WAX_OFF, top, 12, 0.3, 0.3, 0.3, 0.5);
        w.playSound(top, Sound.BLOCK_END_PORTAL_FRAME_FILL, 1.4f, 0.7f + i * 0.15f);
        w.playSound(top, Sound.BLOCK_COPPER_BULB_TURN_ON, 1f, 1f);
    }

    static void beam(World w, Location from, Location to) {
        Particle.DustOptions dust = new Particle.DustOptions(COPPER, 0.8f);
        Vector step = to.toVector().subtract(from.toVector()).multiply(1.0 / 12);
        Location at = from.clone();
        for (int i = 0; i <= 12; i++) {
            w.spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, dust);
            at.add(step);
        }
    }

    /** Les gardiens ont gagné : l'offrande vole en éclats, elle est perdue (et l'autel se brise après une étoile). */
    private void fail(Performance r, String why) {
        if (r.task != null) {
            r.task.cancel();
        }
        if (r.fight != null) {
            r.fight.end();
        }
        current = null;
        World w = r.altar.world();
        Location s = r.star.isValid() ? r.star.getLocation() : r.altar.location();
        if (r.star.isValid()) {
            r.star.remove();
        }
        if (w != null && s != null) {
            w.spawnParticle(Particle.ITEM, s, 40, 0.2, 0.2, 0.2, 0.15, new ItemStack(r.offering.item()));
            w.spawnParticle(Particle.LARGE_SMOKE, s, 30, 0.4, 0.4, 0.4, 0.03);
            w.playSound(s, Sound.BLOCK_GLASS_BREAK, 1.5f, 0.5f);
            w.playSound(s, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 1.5f, 0.6f);
            w.playSound(s, Sound.BLOCK_BEACON_DEACTIVATE, 1.5f, 0.6f);
        }
        setBulbs(r.altar, false);
        ClaimManager claims = plugin.claims();
        String reason = why == null ? "les gardiens l'ont emporté." : why;
        plugin.getLogger().info("Rituel échoué (" + r.name + " pour " + claims.ownerName(r.owner) + ", " + stageLabel(r.offering) + ") : " + reason
                + " Offrande perdue : " + r.offering.amount() + " × " + r.offering.item().name() + ".");
        String text = "<prefix><#ff5e5e>✖ Le rituel a échoué</#ff5e5e> <gray>: " + Text.escape(reason) + " L'offrande (<white>"
                + Text.escape(r.offering.label()) + "</white>) est perdue.";
        Title title = Title.title(Text.mm("<#ff5e5e>✖ Le rituel a échoué"), Text.mm("<gray>L'offrande est perdue"),
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofSeconds(1)));
        for (UUID u : claims.members(r.owner)) {
            Player m = Bukkit.getPlayer(u);
            if (m != null) {
                Text.send(m, text);
                if (s != null && m.getWorld() == s.getWorld() && m.getLocation().distanceSquared(s) < 64 * 64) {
                    m.showTitle(title);
                }
            }
        }
        wear(r.altar, "échec de " + r.name, true, 40);
    }

    /** Interrompu sans faute des joueurs (arrêt du serveur, monde introuvable) : l'offrande est rendue, l'autel reste intact. */
    private void abort(Performance r, String why) {
        if (r.task != null) {
            r.task.cancel();
        }
        if (r.fight != null) {
            r.fight.end();
        }
        if (r.star.isValid()) {
            r.star.remove();
        }
        current = null;
        setBulbs(r.altar, false);
        plugin.claims().returnItems(r.thrower, r.offering.item(), r.offering.amount());
        plugin.getLogger().info("Rituel interrompu (" + why + ") : " + r.offering.amount() + " × " + r.offering.item().name() + " rendu(s) à " + r.name + ".");
        Player p = Bukkit.getPlayer(r.thrower);
        if (p != null) {
            Text.send(p, "<prefix><gray>✦ Le rituel a été interrompu (" + Text.escape(why) + ") : ton offrande t'est rendue.");
        }
    }

    /** Fin du rituel : crédits, pacte, palier suivant, compas, annonces. {@code effects} = faux à l'arrêt du serveur. */
    private void complete(Performance r, boolean effects) {
        if (r.task != null) {
            r.task.cancel();
        }
        if (r.fight != null) {
            r.fight.end();
        }
        if (r.star.isValid()) {
            r.star.remove();
        }
        current = null;
        ClaimManager claims = plugin.claims();
        RitualTiers.Offering o = r.offering;
        int credits = o.credits();
        claims.addPact(r.owner, new ClaimManager.Pact(r.thrower, r.name, o.item().name(), o.amount(), credits, System.currentTimeMillis()));
        claims.advanceStage(r.owner);
        if (plugin.factions() != null) {
            plugin.factions().gain(plugin.factions().crew(r.owner), 120);
        }
        RitualTiers.Offering next = offering(r.owner);
        plugin.getLogger().info("Rituel accompli (" + stageLabel(o) + ") par " + r.name + " pour " + claims.ownerName(r.owner) + " : " + o.amount()
                + " × " + o.item().name() + " = " + credits + " crédit(s).");
        String tag = claims.ownerTag(r.owner);
        boolean personal = ClaimManager.isPersonal(r.owner);
        String head = o.star() ? "✦ Le pacte est scellé ✦" : "✦ Palier " + o.stage() + " franchi ✦";
        String gain = "<white>" + credits + "</white> crédit" + (credits > 1 ? "s" : "") + " de territoire";
        Player p = Bukkit.getPlayer(r.thrower);
        if (p == null) {
            owedCompass.add(r.thrower);
            save();
        } else {
            if (!compass.has(p)) {
                plugin.give(p, compass.create(p));
            }
            p.showTitle(Title.title(Text.mm("<#ffd27f>" + head), Text.mm("<gray>+" + gain + (personal ? "" : " pour " + tag)),
                    Title.Times.times(Duration.ofMillis(400), Duration.ofSeconds(4), Duration.ofSeconds(1))));
            Text.send(p, "<prefix><#ffd27f>" + (o.star() ? "✦ Le pacte est scellé." : "✦ Palier " + o.stage() + " franchi.")
                    + "</#ffd27f> <gray>Les quatre piliers t'ont reconnu, <white>" + Text.escape(r.name) + "</white>. "
                    + (personal ? "Tu reçois" : tag + " <gray>reçoit") + " " + gain + ".");
            Text.send(p, "<prefix><gray>Le <#ffd27f>Compas du Géomètre</#ffd27f> est lié à toi : <white>clic droit</white> pour ajouter le chunk où tu es, "
                    + "<white>accroupi + clic droit</white> pour envoyer ta demande aux admins. Suivi : <white>/claim");
            Text.send(p, "<prefix><dark_gray>Prochaine offrande, sur n'importe quel autel qui entend encore les paliers : <gray>" + Text.escape(next.label()) + " <dark_gray>("
                    + stageLabel(next) + ", +" + next.credits() + " crédit" + (next.credits() > 1 ? "s" : "") + ")");
        }
        if (effects) {
            Location c = r.altar.location();
            String what = o.star() ? "une étoile" : Text.escape(o.label());
            for (UUID u : claims.members(r.owner)) {
                Player m = Bukkit.getPlayer(u);
                if (m != null && m != p && c != null && m.getWorld() == c.getWorld() && m.getLocation().distanceSquared(c) < 48 * 48) {
                    m.showTitle(Title.title(Text.mm("<#ffd27f>" + head), Text.mm("<gray>" + Text.escape(r.name) + " a offert " + what + " à l'autel"),
                            Title.Times.times(Duration.ofMillis(400), Duration.ofSeconds(3), Duration.ofSeconds(1))));
                }
            }
            if (announce()) {
                String done = o.star() ? "a accompli le rituel de l'Étoile" : "a franchi le palier " + o.stage() + " du rituel";
                for (Player other : Text.audience()) {
                    Text.send(other, "<prefix><#ffd27f>✦</#ffd27f> <white>" + Text.escape(r.name) + "</white> <gray>" + done
                            + (personal ? "" : " pour " + tag) + "<gray> !");
                }
            }
            for (Player admin : Bukkit.getOnlinePlayers()) {
                if (admin.hasPermission(Perms.ADMIN) && !announce()) {
                    Text.send(admin, "<prefix><dark_gray>Rituel accompli par " + Text.escape(r.name) + " (" + stageLabel(o) + ", " + credits + " crédit(s)).");
                }
            }
            Altar a = r.altar;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (current == null || current.altar != a) {
                    setBulbs(a, false);
                }
            }, 100L);
        } else {
            setBulbs(r.altar, false);
        }
        wear(r.altar, (o.star() ? "pacte de " : "palier " + o.stage() + " de ") + r.name, effects, effects ? 70 : 0);
    }

    // ───────────────────────────── Protection des autels ─────────────────────────────

    private void protectedMessage(Player p) {
        if (cooldown(p, 1500)) {
            p.sendActionBar(Text.mm("<#ffd27f>✦ L'autel du rituel est protégé." + (p.hasPermission(Perms.ADMIN) ? " <dark_gray>(/xsmp rituel)" : "")));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (inZone(event.getBlock())) {
            event.setCancelled(true);
            protectedMessage(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (inZone(event.getBlock())) {
            event.setCancelled(true);
            protectedMessage(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent event) {
        if (inZone(event.getBlock())) {
            event.setCancelled(true);
            protectedMessage(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        if (inZone(event.getBlock())) {
            event.setCancelled(true);
            protectedMessage(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(this::inZone);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(this::inZone);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (inZone(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent event) {
        if (inZone(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        if (inZone(event.getToBlock()) && !inZone(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        for (Block b : event.getBlocks()) {
            if (inZone(b) || inZone(b.getRelative(event.getDirection()))) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        for (Block b : event.getBlocks()) {
            if (inZone(b)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onEntityChange(EntityChangeBlockEvent event) {
        if (inZone(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onGrow(StructureGrowEvent event) {
        event.getBlocks().removeIf((BlockState s) -> inZone(s.getBlock()));
    }
}
