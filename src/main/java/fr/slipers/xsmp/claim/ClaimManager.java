package fr.slipers.xsmp.claim;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Application;
import fr.slipers.xsmp.apply.Faction;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Allay;
import org.bukkit.entity.Animals;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.Villager;
import org.bukkit.block.data.Directional;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.projectiles.BlockProjectileSource;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Territoires (claims) par chunk (16×16, toute la hauteur). On les obtient par le rituel de l'Étoile ({@link Ritual}) :
 * l'étoile jetée sur l'autel donne des crédits (un « pacte »), puis celui qui a fait le rituel choisit ses chunks avec le
 * Compas du Géomètre et envoie la demande ; un admin l'accepte, ou la refuse (étoile rendue, pacte rompu). Un territoire
 * appartient à une faction, ou à un joueur sans faction (territoire perso « p:&lt;uuid&gt; », fusionné dans sa faction s'il
 * en rejoint une). Dans un territoire, seuls ses membres (et les admins) peuvent construire, ouvrir les coffres...
 */
public final class ClaimManager implements Listener {

    /** Préfixe des territoires perso (joueurs sans faction). */
    public static final String PERSONAL = "p:";

    /** Un rituel accompli : l'objet offert (rendu si la demande qui le suit est refusée) et les crédits qu'il a donnés. */
    public record Pact(UUID by, String byName, String item, int amount, int credits, long at) {
        String serialize() {
            return by + ";" + byName + ";" + item + ";" + amount + ";" + credits + ";" + at;
        }

        static Pact parse(String s) {
            String[] p = s == null ? new String[0] : s.split(";");
            if (p.length != 6) {
                return null;
            }
            try {
                return new Pact(UUID.fromString(p[0]), p[1], p[2], Integer.parseInt(p[3]), Integer.parseInt(p[4]), Long.parseLong(p[5]));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    /** Une demande de territoire (plusieurs chunks d'un même monde) en attente d'un admin. */
    public record Request(String id, String owner, UUID by, String byName, String world, List<Long> chunks, long at,
                          int credits, List<Pact> pacts, Review review) {
        /** La demande suit un rituel : un refus rend l'étoile et rompt le pacte. */
        public boolean ritual() {
            return !pacts.isEmpty();
        }

        public int stars() {
            return pacts.stream().mapToInt(Pact::amount).sum();
        }

        public int pactCredits() {
            return pacts.stream().mapToInt(Pact::credits).sum();
        }

        public int size() {
            return chunks.size();
        }

        public int x() {
            return chunks.isEmpty() ? 0 : chunkX(chunks.getFirst());
        }

        public int z() {
            return chunks.isEmpty() ? 0 : chunkZ(chunks.getFirst());
        }

        public String place() {
            return world + " " + (x() * 16 + 8) + ", " + (z() * 16 + 8);
        }

        Request withOwner(String other) {
            return new Request(id, other, by, byName, world, chunks, at, credits, pacts, review);
        }

        /** Le chunk de la demande le plus proche de son centre (là où on téléporte l'admin). */
        public long center() {
            double sx = 0;
            double sz = 0;
            for (long c : chunks) {
                sx += chunkX(c);
                sz += chunkZ(c);
            }
            double mx = sx / Math.max(1, chunks.size());
            double mz = sz / Math.max(1, chunks.size());
            long best = chunks.isEmpty() ? key(0, 0) : chunks.getFirst();
            double bestD = Double.MAX_VALUE;
            for (long c : chunks) {
                double d = Math.pow(chunkX(c) - mx, 2) + Math.pow(chunkZ(c) - mz, 2);
                if (d < bestD) {
                    bestD = d;
                    best = c;
                }
            }
            return best;
        }
    }

    /**
     * Le suivi d'une demande, comme pour les candidatures : l'avancement que voient les joueurs du territoire et la
     * discussion avec les admins (une seule marque de lecture côté joueurs, partagée par le territoire).
     */
    public static final class Review {
        private Application.Stage stage = Application.Stage.RECEIVED;
        private final List<Application.Message> messages = new ArrayList<>();
        private long staffReadAt;
        private long playerReadAt;

        public Application.Stage stage() {
            return stage;
        }

        public List<Application.Message> messages() {
            return Collections.unmodifiableList(messages);
        }

        public long staffReadAt() {
            return staffReadAt;
        }

        public long playerReadAt() {
            return playerReadAt;
        }

        /** Messages des admins que le territoire n'a pas encore lus. */
        public int unreadByPlayer() {
            return (int) messages.stream().filter(m -> m.staff() && m.at() > playerReadAt).count();
        }

        /** Messages des joueurs que les admins n'ont pas encore lus. */
        public int unreadByStaff() {
            return (int) messages.stream().filter(m -> !m.staff() && m.at() > staffReadAt).count();
        }

        /** Messages des joueurs envoyés d'affilée depuis le dernier message d'un admin. */
        public int playerStreak() {
            int n = 0;
            for (int i = messages.size() - 1; i >= 0 && !messages.get(i).staff(); i--) {
                n++;
            }
            return n;
        }
    }

    /** Chunks choisis au compas, pas encore envoyés. */
    public static final class Selection {
        private final String owner;
        private final String world;
        private final LinkedHashSet<Long> chunks = new LinkedHashSet<>();

        Selection(String owner, String world) {
            this.owner = owner;
            this.world = world;
        }

        public String owner() {
            return owner;
        }

        public String world() {
            return world;
        }

        public Set<Long> chunks() {
            return Collections.unmodifiableSet(chunks);
        }

        public int size() {
            return chunks.size();
        }

        public boolean contains(String w, int cx, int cz) {
            return world.equals(w) && chunks.contains(key(cx, cz));
        }
    }

    /** La dernière décision d'un admin sur un territoire (affichée au joueur). */
    public record Decision(boolean accepted, String by, String reason, int chunks, long at) {
    }

    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    static final Color GOLD = Color.fromRGB(0xffd27f);
    static final Color GREEN = Color.fromRGB(0x7bed9f);

    private final XSMPPlugin plugin;
    private final File file;
    private final SecureRandom random = new SecureRandom();

    /** monde → chunk → territoire (id de faction ou « p:uuid »). */
    private final Map<String, Map<Long, String>> claims = new ConcurrentHashMap<>();
    private final Map<String, Integer> credits = new ConcurrentHashMap<>();
    private final Map<String, Request> requests = new LinkedHashMap<>();
    /** Pactes pas encore jugés : ils partent avec la prochaine demande du territoire. */
    private final Map<String, List<Pact>> openPacts = new HashMap<>();
    /** Joueurs dont un rituel a été accepté : ils peuvent borner le territoire. */
    private final Map<String, Set<UUID>> surveyors = new HashMap<>();
    /** Joueurs hors du territoire autorisés à y casser et poser des blocs (/claim autoriser). */
    private final Map<String, Set<UUID>> trusted = new HashMap<>();
    private final Map<String, Decision> decisions = new HashMap<>();
    private final Map<UUID, Selection> selections = new HashMap<>();
    /** Stade du rituel par territoire : 0 = la prochaine offrande est l'Étoile, n ≥ 1 = palier n. */
    private final Map<String, Integer> stages = new HashMap<>();
    /** Arpenteurs qui ont transmis leur compas (Passage du Compas) : ils ne bornent plus ce territoire. */
    private final Map<String, Set<UUID>> relinquished = new HashMap<>();
    /** Dernier Passage du Compas de chaque territoire. */
    private final Map<String, Long> lastPassage = new HashMap<>();
    /** Objets à rendre à des joueurs hors ligne (demande refusée pendant leur absence). */
    private final Map<UUID, Map<String, Integer>> refunds = new HashMap<>();
    private final Map<UUID, String> lastArea = new HashMap<>();
    private final Map<UUID, Long> lastWarn = new HashMap<>();
    private final Map<UUID, BukkitTask> borders = new HashMap<>();

    public ClaimManager(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "claims.yml");
    }

    // ───────────────────────────── Réglages ─────────────────────────────

    private FileConfiguration cfg() {
        return plugin.getConfig();
    }

    public boolean enabled() {
        return cfg().getBoolean("claims.enabled", true);
    }

    public int chunkCost() {
        return Math.max(0, cfg().getInt("claims.chunk-cost", 1));
    }

    /** Chunks max par territoire (0 = illimité). */
    public int maxChunks() {
        return Math.max(0, cfg().getInt("claims.max-chunks", 64));
    }

    public boolean adjacent() {
        return cfg().getBoolean("claims.adjacent", true);
    }

    public boolean protects(String what) {
        return cfg().getBoolean("claims.protect." + what, true);
    }

    public boolean worldAllowed(World w) {
        if (w == null || w.getName().equalsIgnoreCase(plugin.applications().worldName())) {
            return false;
        }
        List<String> list = cfg().getStringList("claims.worlds");
        return list.isEmpty() || list.stream().anyMatch(n -> n.equalsIgnoreCase(w.getName()));
    }

    /** Nom lisible d'un objet (« Étoile du Nether »...). */
    public static String itemName(Material m) {
        return switch (m) {
            case NETHER_STAR -> "Étoile du Nether";
            case HEART_OF_THE_SEA -> "Cœur de la mer";
            case NETHERITE_INGOT -> "Lingot de netherite";
            case TOTEM_OF_UNDYING -> "Totem d'immortalité";
            case DRAGON_EGG -> "Œuf de dragon";
            case ELYTRA -> "Élytres";
            case BEACON -> "Balise";
            case IRON_INGOT -> "Lingot de fer";
            case GOLD_INGOT -> "Lingot d'or";
            case COPPER_INGOT -> "Lingot de cuivre";
            case DIAMOND -> "Diamant";
            case EMERALD -> "Émeraude";
            case NETHERITE_SCRAP -> "Fragment de netherite";
            case ANCIENT_DEBRIS -> "Débris antiques";
            case IRON_BLOCK -> "Bloc de fer";
            case GOLD_BLOCK -> "Bloc d'or";
            case DIAMOND_BLOCK -> "Bloc de diamant";
            case EMERALD_BLOCK -> "Bloc d'émeraude";
            case NETHERITE_BLOCK -> "Bloc de netherite";
            case LAPIS_LAZULI -> "Lapis-lazuli";
            case AMETHYST_SHARD -> "Éclat d'améthyste";
            case ECHO_SHARD -> "Éclat d'écho";
            case BLAZE_ROD -> "Bâton de blaze";
            case ENDER_PEARL -> "Perle de l'Ender";
            case GHAST_TEAR -> "Larme de ghast";
            case SHULKER_SHELL -> "Carapace de shulker";
            default -> {
                String s = m.name().toLowerCase(Locale.ROOT).replace('_', ' ');
                yield Character.toUpperCase(s.charAt(0)) + s.substring(1);
            }
        };
    }

    static Material material(String name) {
        Material m = Material.matchMaterial(name == null ? "" : name);
        return m == null || !m.isItem() || m.isAir() ? Material.NETHER_STAR : m;
    }

    // ───────────────────────────── Fichier ─────────────────────────────

    public void load() {
        claims.clear();
        credits.clear();
        requests.clear();
        openPacts.clear();
        surveyors.clear();
        trusted.clear();
        decisions.clear();
        selections.clear();
        refunds.clear();
        stages.clear();
        relinquished.clear();
        lastPassage.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection fs = y.getConfigurationSection("factions");
        if (fs != null) {
            for (String id : fs.getKeys(false)) {
                ConfigurationSection s = fs.getConfigurationSection(id);
                if (s == null) {
                    continue;
                }
                credits.put(id, Math.max(0, s.getInt("credits")));
                for (String c : s.getStringList("chunks")) {
                    String[] p = c.split(";");
                    if (p.length == 3) {
                        try {
                            claims.computeIfAbsent(p[0], k -> new ConcurrentHashMap<>()).put(key(Integer.parseInt(p[1]), Integer.parseInt(p[2])), id);
                        } catch (NumberFormatException ignored) {
                            // ligne invalide
                        }
                    }
                }
                for (String u : s.getStringList("surveyors")) {
                    try {
                        surveyors.computeIfAbsent(id, k -> new LinkedHashSet<>()).add(UUID.fromString(u));
                    } catch (IllegalArgumentException ignored) {
                        // ligne invalide
                    }
                }
                for (String u : s.getStringList("trusted")) {
                    try {
                        trusted.computeIfAbsent(id, k -> new LinkedHashSet<>()).add(UUID.fromString(u));
                    } catch (IllegalArgumentException ignored) {
                        // ligne invalide
                    }
                }
                for (String u : s.getStringList("relinquished")) {
                    try {
                        relinquished.computeIfAbsent(id, k -> new LinkedHashSet<>()).add(UUID.fromString(u));
                    } catch (IllegalArgumentException ignored) {
                        // ligne invalide
                    }
                }
                if (s.isSet("stage")) {
                    stages.put(id, Math.max(0, s.getInt("stage")));
                }
                if (s.getLong("last-passage") > 0) {
                    lastPassage.put(id, s.getLong("last-passage"));
                }
                for (String line : s.getStringList("pacts")) {
                    Pact pact = Pact.parse(line);
                    if (pact != null) {
                        openPacts.computeIfAbsent(id, k -> new ArrayList<>()).add(pact);
                    }
                }
                ConfigurationSection d = s.getConfigurationSection("last");
                if (d != null) {
                    decisions.put(id, new Decision(d.getBoolean("accepted"), d.getString("by", "?"), d.getString("reason"),
                            d.getInt("chunks"), d.getLong("at")));
                }
            }
        }
        ConfigurationSection rs = y.getConfigurationSection("requests");
        if (rs != null) {
            for (String id : rs.getKeys(false)) {
                ConfigurationSection s = rs.getConfigurationSection(id);
                Request r = s == null ? null : readRequest(id, s);
                if (r != null) {
                    requests.put(id, r);
                }
            }
        }
        ConfigurationSection ss = y.getConfigurationSection("selections");
        if (ss != null) {
            for (String id : ss.getKeys(false)) {
                ConfigurationSection s = ss.getConfigurationSection(id);
                try {
                    Selection sel = new Selection(s.getString("owner", ""), s.getString("world", ""));
                    sel.chunks.addAll(readChunks(s.getStringList("chunks")));
                    if (!sel.chunks.isEmpty() && !sel.owner.isEmpty()) {
                        selections.put(UUID.fromString(id), sel);
                    }
                } catch (IllegalArgumentException | NullPointerException ignored) {
                    // sélection invalide
                }
            }
        }
        ConfigurationSection back = y.getConfigurationSection("refunds");
        if (back != null) {
            for (String id : back.getKeys(false)) {
                try {
                    Map<String, Integer> items = new HashMap<>();
                    ConfigurationSection s = back.getConfigurationSection(id);
                    if (s != null) {
                        for (String m : s.getKeys(false)) {
                            items.put(m, s.getInt(m));
                        }
                    }
                    refunds.put(UUID.fromString(id), items);
                } catch (IllegalArgumentException ignored) {
                    // ligne invalide
                }
            }
        }
        // Territoires d'avant les paliers (1.7.2 et avant) : un rituel fait = l'Étoile est déjà offerte
        Set<String> legacy = new LinkedHashSet<>(surveyors.keySet());
        legacy.addAll(openPacts.keySet());
        for (Request r : requests.values()) {
            if (r.ritual()) {
                legacy.add(r.owner());
            }
        }
        for (String id : legacy) {
            stages.putIfAbsent(id, 1);
        }
    }

    /** Lit une demande (format actuel, ou ancien format 1.7.0 : un seul chunk, fondation payée avec un objet). */
    private static Request readRequest(String id, ConfigurationSection s) {
        try {
            String owner = s.getString("owner", s.getString("faction"));
            UUID by = UUID.fromString(s.getString("by", ""));
            String byName = s.getString("by-name", "?");
            long at = s.getLong("at");
            List<Long> chunks = s.isList("chunks") ? readChunks(s.getStringList("chunks")) : List.of(key(s.getInt("x"), s.getInt("z")));
            List<Pact> pacts = new ArrayList<>();
            if (s.isList("pacts")) {
                for (String line : s.getStringList("pacts")) {
                    Pact pact = Pact.parse(line);
                    if (pact != null) {
                        pacts.add(pact);
                    }
                }
            } else if (s.getInt("item-amount") > 0) {
                pacts.add(new Pact(by, byName, s.getString("item", "NETHER_STAR"), s.getInt("item-amount"), 0, at));
            }
            if (owner == null || chunks.isEmpty()) {
                return null;
            }
            Review review = new Review();
            try {
                review.stage = Application.Stage.valueOf(s.getString("stage", "RECEIVED"));
            } catch (IllegalArgumentException ignored) {
                // état inconnu : reste « reçue »
            }
            for (Map<?, ?> m : s.getMapList("messages")) {
                Object time = m.get("at");
                review.messages.add(new Application.Message("staff".equals(m.get("from")), String.valueOf(m.get("by")), String.valueOf(m.get("text")),
                        time instanceof Number n ? n.longValue() : 0L));
            }
            review.staffReadAt = s.getLong("staff-read");
            review.playerReadAt = s.getLong("player-read");
            return new Request(id, owner, by, byName, s.getString("world"), chunks, at, s.getInt("credits"), List.copyOf(pacts), review);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static List<Long> readChunks(List<String> lines) {
        List<Long> list = new ArrayList<>();
        for (String c : lines) {
            String[] p = c.split(";");
            if (p.length == 2) {
                try {
                    list.add(key(Integer.parseInt(p[0]), Integer.parseInt(p[1])));
                } catch (NumberFormatException ignored) {
                    // ligne invalide
                }
            }
        }
        return list;
    }

    private static List<String> writeChunks(Iterable<Long> chunks) {
        List<String> list = new ArrayList<>();
        for (long c : chunks) {
            list.add(chunkX(c) + ";" + chunkZ(c));
        }
        return list;
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Territoires XSMP (géré en jeu : /xsmp claims). « p:<uuid> » = territoire perso d'un joueur sans faction."));
        Map<String, List<String>> chunks = new LinkedHashMap<>();
        for (Map.Entry<String, Map<Long, String>> w : claims.entrySet()) {
            for (Map.Entry<Long, String> c : w.getValue().entrySet()) {
                chunks.computeIfAbsent(c.getValue(), k -> new ArrayList<>()).add(w.getKey() + ";" + chunkX(c.getKey()) + ";" + chunkZ(c.getKey()));
            }
        }
        Set<String> ids = new LinkedHashSet<>(credits.keySet());
        ids.addAll(chunks.keySet());
        ids.addAll(surveyors.keySet());
        ids.addAll(trusted.keySet());
        ids.addAll(openPacts.keySet());
        ids.addAll(decisions.keySet());
        ids.addAll(stages.keySet());
        ids.addAll(relinquished.keySet());
        ids.addAll(lastPassage.keySet());
        for (String id : ids) {
            String p = "factions." + id + ".";
            y.set(p + "credits", credits.getOrDefault(id, 0));
            y.set(p + "chunks", chunks.getOrDefault(id, List.of()));
            y.set(p + "stage", stages.getOrDefault(id, 0));
            Set<UUID> s = surveyors.get(id);
            if (s != null && !s.isEmpty()) {
                y.set(p + "surveyors", s.stream().map(UUID::toString).toList());
            }
            Set<UUID> allowed = trusted.get(id);
            if (allowed != null && !allowed.isEmpty()) {
                y.set(p + "trusted", allowed.stream().map(UUID::toString).toList());
            }
            Set<UUID> gone = relinquished.get(id);
            if (gone != null && !gone.isEmpty()) {
                y.set(p + "relinquished", gone.stream().map(UUID::toString).toList());
            }
            Long passage = lastPassage.get(id);
            if (passage != null) {
                y.set(p + "last-passage", passage);
            }
            List<Pact> open = openPacts.get(id);
            if (open != null && !open.isEmpty()) {
                y.set(p + "pacts", open.stream().map(Pact::serialize).toList());
            }
            Decision d = decisions.get(id);
            if (d != null) {
                y.set(p + "last.accepted", d.accepted());
                y.set(p + "last.by", d.by());
                y.set(p + "last.reason", d.reason());
                y.set(p + "last.chunks", d.chunks());
                y.set(p + "last.at", d.at());
            }
        }
        for (Request r : requests.values()) {
            String p = "requests." + r.id() + ".";
            y.set(p + "owner", r.owner());
            y.set(p + "by", r.by().toString());
            y.set(p + "by-name", r.byName());
            y.set(p + "world", r.world());
            y.set(p + "chunks", writeChunks(r.chunks()));
            y.set(p + "at", r.at());
            y.set(p + "credits", r.credits());
            y.set(p + "pacts", r.pacts().stream().map(Pact::serialize).toList());
            Review v = r.review();
            y.set(p + "stage", v.stage == Application.Stage.RECEIVED ? null : v.stage.name());
            List<Map<String, Object>> thread = new ArrayList<>();
            for (Application.Message m : v.messages) {
                Map<String, Object> line = new LinkedHashMap<>();
                line.put("from", m.staff() ? "staff" : "player");
                line.put("by", m.author());
                line.put("text", m.text());
                line.put("at", m.at());
                thread.add(line);
            }
            y.set(p + "messages", thread.isEmpty() ? null : thread);
            y.set(p + "staff-read", v.staffReadAt == 0 ? null : v.staffReadAt);
            y.set(p + "player-read", v.playerReadAt == 0 ? null : v.playerReadAt);
        }
        for (Map.Entry<UUID, Selection> e : selections.entrySet()) {
            String p = "selections." + e.getKey() + ".";
            y.set(p + "owner", e.getValue().owner);
            y.set(p + "world", e.getValue().world);
            y.set(p + "chunks", writeChunks(e.getValue().chunks));
        }
        for (Map.Entry<UUID, Map<String, Integer>> e : refunds.entrySet()) {
            for (Map.Entry<String, Integer> i : e.getValue().entrySet()) {
                y.set("refunds." + e.getKey() + "." + i.getKey(), i.getValue());
            }
        }
        try {
            y.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Claims : impossible d'enregistrer claims.yml (" + e.getMessage() + ")");
        }
    }

    // ───────────────────────────── Chunks ─────────────────────────────

    public static long key(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xffffffffL);
    }

    public static int chunkX(long key) {
        return (int) (key >> 32);
    }

    public static int chunkZ(long key) {
        return (int) key;
    }

    static long[] neighbours(long c) {
        int x = chunkX(c);
        int z = chunkZ(c);
        return new long[]{key(x + 1, z), key(x - 1, z), key(x, z + 1), key(x, z - 1)};
    }

    static boolean touches(long c, Set<Long> set) {
        for (long n : neighbours(c)) {
            if (set.contains(n)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Les chunks choisis forment-ils un seul bloc (reliés par les côtés), collé au territoire s'il y en a un ?
     * Sans territoire, la sélection doit juste être d'un seul tenant.
     */
    public static boolean connected(Set<Long> selection, Set<Long> territory) {
        if (selection.isEmpty()) {
            return true;
        }
        Deque<Long> todo = new ArrayDeque<>();
        Set<Long> seen = new HashSet<>();
        if (territory.isEmpty()) {
            long first = selection.iterator().next();
            todo.add(first);
            seen.add(first);
        } else {
            for (long c : selection) {
                if (touches(c, territory)) {
                    todo.add(c);
                    seen.add(c);
                }
            }
        }
        while (!todo.isEmpty()) {
            long c = todo.poll();
            for (long n : neighbours(c)) {
                if (selection.contains(n) && seen.add(n)) {
                    todo.add(n);
                }
            }
        }
        return seen.size() == selection.size();
    }

    /** Territoire propriétaire du chunk (null = zone libre). */
    public String ownerId(String world, int cx, int cz) {
        Map<Long, String> w = claims.get(world);
        return w == null ? null : w.get(key(cx, cz));
    }

    public String ownerId(Location l) {
        return l == null || l.getWorld() == null ? null : ownerId(l.getWorld().getName(), l.getBlockX() >> 4, l.getBlockZ() >> 4);
    }

    private String ownerId(Block b) {
        return ownerId(b.getWorld().getName(), b.getX() >> 4, b.getZ() >> 4);
    }

    /** Chunks d'un territoire : [monde, x, z]. */
    public List<Object[]> chunksOf(String owner) {
        List<Object[]> list = new ArrayList<>();
        for (Map.Entry<String, Map<Long, String>> w : claims.entrySet()) {
            for (Map.Entry<Long, String> c : w.getValue().entrySet()) {
                if (c.getValue().equals(owner)) {
                    list.add(new Object[]{w.getKey(), chunkX(c.getKey()), chunkZ(c.getKey())});
                }
            }
        }
        list.sort(Comparator.comparing((Object[] o) -> (String) o[0]).thenComparingInt(o -> (int) o[1]).thenComparingInt(o -> (int) o[2]));
        return list;
    }

    /** Chunks d'un territoire dans un monde. */
    public Set<Long> claimedIn(String owner, String world) {
        Set<Long> set = new HashSet<>();
        Map<Long, String> w = claims.get(world);
        if (w != null) {
            for (Map.Entry<Long, String> c : w.entrySet()) {
                if (c.getValue().equals(owner)) {
                    set.add(c.getKey());
                }
            }
        }
        return set;
    }

    /** Chunks d'un territoire dans un monde, demandes en attente comprises. */
    private Set<Long> territory(String owner, String world) {
        Set<Long> set = claimedIn(owner, world);
        for (Request r : requests.values()) {
            if (r.owner().equals(owner) && r.world().equals(world)) {
                set.addAll(r.chunks());
            }
        }
        return set;
    }

    public int size(String owner) {
        int n = 0;
        for (Map<Long, String> w : claims.values()) {
            for (String id : w.values()) {
                if (id.equals(owner)) {
                    n++;
                }
            }
        }
        return n;
    }

    public int totalChunks() {
        int n = 0;
        for (Map<Long, String> w : claims.values()) {
            n += w.size();
        }
        return n;
    }

    /** Claim direct (admin). */
    public void claim(String world, int cx, int cz, String owner) {
        claims.computeIfAbsent(world, k -> new ConcurrentHashMap<>()).put(key(cx, cz), owner);
        save();
    }

    public boolean unclaim(String world, int cx, int cz) {
        Map<Long, String> w = claims.get(world);
        boolean removed = w != null && w.remove(key(cx, cz)) != null;
        if (removed) {
            save();
        }
        return removed;
    }

    public int unclaimAll(String owner) {
        int n = 0;
        for (Map<Long, String> w : claims.values()) {
            int before = w.size();
            w.values().removeIf(owner::equals);
            n += before - w.size();
        }
        save();
        return n;
    }

    /** Tous les territoires connus (chunks, crédits, demandes, pactes). */
    public Set<String> owners() {
        Set<String> set = new LinkedHashSet<>();
        for (Map<Long, String> w : claims.values()) {
            set.addAll(w.values());
        }
        set.addAll(credits.keySet());
        set.addAll(openPacts.keySet());
        set.addAll(surveyors.keySet());
        requests.values().forEach(r -> set.add(r.owner()));
        return set;
    }

    // ───────────────────────────── Territoires et joueurs ─────────────────────────────

    public static String personalId(UUID uuid) {
        return PERSONAL + uuid;
    }

    public static boolean isPersonal(String owner) {
        return owner != null && owner.startsWith(PERSONAL);
    }

    public static UUID personalUuid(String owner) {
        if (!isPersonal(owner)) {
            return null;
        }
        try {
            return UUID.fromString(owner.substring(PERSONAL.length()));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Faction (candidature acceptée, hors Wilderness) du joueur, ou null. */
    public Faction factionOf(UUID uuid) {
        Application app = plugin.applications().application(uuid);
        if (app == null || app.status() != Application.Status.ACCEPTED) {
            return null;
        }
        Faction f = plugin.applications().faction(app.faction());
        return f == null || f.isWilderness() ? null : f;
    }

    /** Territoire au nom duquel joue ce joueur : sa faction, sinon son territoire perso. */
    public String ownerOf(UUID uuid) {
        Faction f = factionOf(uuid);
        return f != null ? f.id() : personalId(uuid);
    }

    public String ownerOf(Player p) {
        return ownerOf(p.getUniqueId());
    }

    public boolean isMember(UUID uuid, String owner) {
        return owner != null && owner.equals(ownerOf(uuid));
    }

    /** Le territoire existe-t-il encore ? (une faction peut avoir été supprimée) */
    public boolean exists(String owner) {
        return isPersonal(owner) ? personalUuid(owner) != null : plugin.applications().faction(owner) != null;
    }

    public String playerName(UUID uuid) {
        if (uuid == null) {
            return "?";
        }
        Application a = plugin.applications().application(uuid);
        if (a != null && a.name() != null) {
            return a.name();
        }
        String n = Bukkit.getOfflinePlayer(uuid).getName();
        return n == null ? "?" : n;
    }

    public String ownerName(String owner) {
        if (isPersonal(owner)) {
            return playerName(personalUuid(owner));
        }
        Faction f = plugin.applications().faction(owner);
        return f == null ? String.valueOf(owner) : f.name();
    }

    /** Tag MiniMessage du territoire : celui de la faction, ou [Pseudo] en blanc. */
    public String ownerTag(String owner) {
        if (isPersonal(owner)) {
            return "<white>[" + Text.escape(ownerName(owner)) + "]</white>";
        }
        Faction f = plugin.applications().faction(owner);
        return f == null ? "<gray>[?]</gray>" : f.tag();
    }

    // ───────────────────────────── Joueurs autorisés ─────────────────────────────

    /** Joueurs autorisés à casser et poser des blocs dans ce territoire, sans en être membres. */
    public Set<UUID> trusted(String owner) {
        Set<UUID> s = trusted.get(owner);
        return s == null ? Set.of() : Set.copyOf(s);
    }

    public boolean isTrusted(UUID uuid, String owner) {
        Set<UUID> s = owner == null ? null : trusted.get(owner);
        return s != null && s.contains(uuid);
    }

    /** Autorise ce joueur ; faux s'il l'était déjà. */
    public boolean trust(String owner, UUID uuid) {
        boolean added = trusted.computeIfAbsent(owner, k -> new LinkedHashSet<>()).add(uuid);
        if (added) {
            save();
        }
        return added;
    }

    /** Retire l'autorisation ; faux s'il ne l'avait pas. */
    public boolean untrust(String owner, UUID uuid) {
        Set<UUID> s = trusted.get(owner);
        if (s == null || !s.remove(uuid)) {
            return false;
        }
        if (s.isEmpty()) {
            trusted.remove(owner);
        }
        save();
        return true;
    }

    public List<UUID> members(String owner) {
        if (isPersonal(owner)) {
            UUID u = personalUuid(owner);
            return u == null ? List.of() : List.of(u);
        }
        Faction f = plugin.applications().faction(owner);
        return f == null ? List.of() : plugin.applications().members(f).stream().map(Application::uuid).toList();
    }

    // ───────────────────────────── Crédits, pactes, arpenteurs ─────────────────────────────

    public int credits(String owner) {
        return credits.getOrDefault(owner, 0);
    }

    public void setCredits(String owner, int value) {
        credits.put(owner, Math.max(0, Math.min(1_000_000, value)));
        save();
    }

    /** Un rituel vient d'être accompli : ses crédits sont donnés tout de suite, le pacte attend la prochaine demande. */
    public void addPact(String owner, Pact pact) {
        openPacts.computeIfAbsent(owner, k -> new ArrayList<>()).add(pact);
        credits.merge(owner, pact.credits(), Integer::sum);
        Set<UUID> gone = relinquished.get(owner);
        if (gone != null) {
            gone.remove(pact.by());
        }
        save();
    }

    // ───────────────────────────── Stade du rituel (Étoile puis paliers) ─────────────────────────────

    /** 0 = la prochaine offrande de ce territoire est l'Étoile ; n ≥ 1 = il en est au palier n. */
    public int stage(String owner) {
        return stages.getOrDefault(owner, 0);
    }

    public void setStage(String owner, int stage) {
        stages.put(owner, Math.max(0, Math.min(1000, stage)));
        save();
    }

    /** Un rituel vient d'être réussi : le territoire passe au palier suivant. */
    public void advanceStage(String owner) {
        stages.merge(owner, 1, Integer::sum);
        save();
    }

    // ───────────────────────────── Passage du Compas ─────────────────────────────

    /** Dernier Passage du Compas de ce territoire (0 = jamais). */
    public long lastPassage(String owner) {
        return lastPassage.getOrDefault(owner, 0L);
    }

    /**
     * Le Passage du Compas : {@code from} cède son rôle d'arpenteur à {@code to} (même territoire). Sa sélection en
     * cours suit l'héritier s'il n'en a pas déjà une.
     */
    public void passSurveyor(String owner, UUID from, UUID to) {
        Set<UUID> sv = surveyors.computeIfAbsent(owner, k -> new LinkedHashSet<>());
        sv.remove(from);
        sv.add(to);
        Set<UUID> gone = relinquished.computeIfAbsent(owner, k -> new LinkedHashSet<>());
        gone.add(from);
        gone.remove(to);
        Selection sel = selections.remove(from);
        if (sel != null && sel.owner.equals(owner) && !selections.containsKey(to)) {
            selections.put(to, sel);
        }
        lastPassage.put(owner, System.currentTimeMillis());
        save();
    }

    /** Rend des objets à un joueur (gardés pour sa prochaine connexion s'il est absent). */
    public void returnItems(UUID player, Material m, int amount) {
        give(player, m, amount);
        save();
    }

    public List<Pact> openPacts(String owner) {
        return List.copyOf(openPacts.getOrDefault(owner, List.of()));
    }

    /** Ce joueur a-t-il fait le rituel pour ce territoire (pacte accepté, en attente ou pas encore envoyé) ? */
    public boolean isSurveyor(UUID uuid, String owner) {
        Set<UUID> gone = relinquished.get(owner);
        if (gone != null && gone.contains(uuid)) {
            return false; // a transmis son compas
        }
        Set<UUID> s = surveyors.get(owner);
        if (s != null && s.contains(uuid)) {
            return true;
        }
        if (openPacts.getOrDefault(owner, List.of()).stream().anyMatch(p -> p.by().equals(uuid))) {
            return true;
        }
        for (Request r : requests.values()) {
            if (r.owner().equals(owner) && r.pacts().stream().anyMatch(p -> p.by().equals(uuid))) {
                return true;
            }
        }
        return false;
    }

    /** Donné par un admin : le joueur peut borner le territoire de sa faction (ou le sien) sans refaire le rituel. */
    public void addSurveyor(UUID uuid) {
        String owner = ownerOf(uuid);
        surveyors.computeIfAbsent(owner, k -> new LinkedHashSet<>()).add(uuid);
        Set<UUID> gone = relinquished.get(owner);
        if (gone != null) {
            gone.remove(uuid);
        }
        save();
    }

    public int surveyorCount(String owner) {
        return surveyors.getOrDefault(owner, Set.of()).size();
    }

    public Decision lastDecision(String owner) {
        return decisions.get(owner);
    }

    // ───────────────────────────── Sélection au compas ─────────────────────────────

    public Selection selection(UUID uuid) {
        return selections.get(uuid);
    }

    public void clearSelection(UUID uuid) {
        if (selections.remove(uuid) != null) {
            save();
        }
    }

    public void removeLast(UUID uuid) {
        Selection sel = selections.get(uuid);
        if (sel == null || sel.chunks.isEmpty()) {
            return;
        }
        Long last = null;
        for (Long c : sel.chunks) {
            last = c;
        }
        sel.chunks.remove(last);
        if (sel.chunks.isEmpty()) {
            selections.remove(uuid);
        }
        save();
    }

    /** Ajoute ou retire de sa sélection le chunk où est le joueur ; rend le message de la barre d'action. */
    public String toggle(Player p) {
        UUID id = p.getUniqueId();
        String owner = ownerOf(p);
        if (!isSurveyor(id, owner)) {
            return "<red>✖ Le compas reste inerte : accomplis d'abord le rituel de l'Étoile.";
        }
        Location l = p.getLocation();
        String world = l.getWorld().getName();
        int cx = l.getBlockX() >> 4;
        int cz = l.getBlockZ() >> 4;
        Selection sel = selections.get(id);
        if (sel != null && !sel.owner.equals(owner)) {
            selections.remove(id);
            sel = null;
        }
        if (sel != null && sel.contains(world, cx, cz)) {
            sel.chunks.remove(key(cx, cz));
            if (sel.chunks.isEmpty()) {
                selections.remove(id);
            }
            save();
            return "<gold>− Chunk " + cx + ", " + cz + " retiré <dark_gray>• " + summary(owner, selections.get(id), p);
        }
        String error = checkAdd(owner, sel, world, cx, cz, p.hasPermission(Perms.ADMIN));
        if (error != null) {
            return "<red>✖ " + Text.escape(error);
        }
        if (sel == null) {
            sel = new Selection(owner, world);
            selections.put(id, sel);
        }
        sel.chunks.add(key(cx, cz));
        save();
        return "<#ffd27f>✚ Chunk " + cx + ", " + cz + " ajouté <dark_gray>• " + summary(owner, sel, p);
    }

    private String summary(String owner, Selection sel, Player p) {
        int n = sel == null ? 0 : sel.size();
        if (p.hasPermission(Perms.ADMIN)) {
            return "<white>" + n + "</white> <gray>chunk" + Text.s(n) + " • admin : sans limite";
        }
        return "<white>" + n + "</white> <gray>chunk" + Text.s(n) + " • <white>" + n * chunkCost() + "/" + credits(owner) + "</white> <gray>crédits";
    }

    /** Pourquoi ce chunk ne peut pas rejoindre la sélection (null = il peut). */
    public String checkAdd(String owner, Selection sel, String world, int cx, int cz) {
        return checkAdd(owner, sel, world, cx, cz, false);
    }

    /** {@code admin} : ni crédits ni limite de chunks, la sélection n'a pas de taille maximale. */
    public String checkAdd(String owner, Selection sel, String world, int cx, int cz, boolean admin) {
        String error = checkFree(owner, world, cx, cz);
        if (error != null) {
            return error;
        }
        if (sel != null && !sel.chunks.isEmpty() && !sel.world.equals(world)) {
            return "Ta sélection est dans un autre monde : envoie-la ou vide-la d'abord.";
        }
        int n = (sel == null ? 0 : sel.size()) + 1;
        int have = credits(owner);
        if (!admin && n * chunkCost() > have) {
            return have < chunkCost() ? "Plus assez de crédits : accomplis le rituel de l'Étoile." : "Pas assez de crédits pour un chunk de plus (" + have + ").";
        }
        int max = maxChunks();
        if (!admin && max > 0 && size(owner) + pendingChunks(owner) + n > max) {
            return "Limite de " + max + " chunks atteinte.";
        }
        if (adjacent()) {
            Set<Long> land = territory(owner, world);
            Set<Long> picked = sel == null ? Set.of() : sel.chunks;
            long k = key(cx, cz);
            if (!(land.isEmpty() && picked.isEmpty()) && !touches(k, land) && !touches(k, picked)) {
                return "Ce chunk doit toucher ton territoire ou ta sélection.";
            }
        }
        return null;
    }

    /** Le chunk est-il libre pour ce territoire (monde, autel, propriétaire, demande en cours) ? */
    private String checkFree(String owner, String world, int cx, int cz) {
        if (!enabled()) {
            return "Les claims sont désactivés sur ce serveur.";
        }
        if (!worldAllowed(Bukkit.getWorld(world))) {
            return "On ne peut pas borner de territoire dans ce monde.";
        }
        if (plugin.ritual() != null && plugin.ritual().altarChunk(world, cx, cz)) {
            return "La terre de l'autel n'appartient à personne.";
        }
        String here = ownerId(world, cx, cz);
        if (here != null) {
            return here.equals(owner) ? (isPersonal(owner) ? "Ce chunk est déjà à toi." : "Ce chunk est déjà à ta faction.")
                    : "Ce chunk appartient à " + Text.plain(Text.mm(ownerTag(here))) + ".";
        }
        if (requestAt(world, cx, cz) != null) {
            return "Une demande est déjà en cours pour ce chunk.";
        }
        return null;
    }

    private int pendingChunks(String owner) {
        return requests.values().stream().filter(r -> r.owner().equals(owner)).mapToInt(Request::size).sum();
    }

    /** Pourquoi le joueur ne peut pas envoyer sa sélection (null = il peut). Ne change rien. */
    public String checkSubmit(Player p) {
        return submitSelection(p, true);
    }

    /** Envoie la sélection du joueur aux admins ; rend l'erreur, ou null si la demande est partie. */
    public String submitSelection(Player p) {
        return submitSelection(p, false);
    }

    private String submitSelection(Player p, boolean dryRun) {
        UUID id = p.getUniqueId();
        String owner = ownerOf(p);
        Selection sel = selections.get(id);
        if (sel == null || sel.chunks.isEmpty()) {
            return "Ta sélection est vide : compas en main, clic droit dans les chunks voulus.";
        }
        if (!sel.owner.equals(owner)) {
            if (!dryRun) {
                selections.remove(id);
                save();
            }
            return "Tu as changé de faction : ta sélection a été vidée.";
        }
        if (!isSurveyor(id, owner)) {
            return "Seul un joueur qui a fait le rituel de l'Étoile peut envoyer la demande.";
        }
        if (!requestsOf(owner).isEmpty()) {
            return "Une demande attend déjà la décision des admins.";
        }
        List<Long> gone = new ArrayList<>();
        for (long c : sel.chunks) {
            if (checkFree(owner, sel.world, chunkX(c), chunkZ(c)) != null) {
                gone.add(c);
            }
        }
        if (!gone.isEmpty()) {
            if (!dryRun) {
                gone.forEach(sel.chunks::remove);
                if (sel.chunks.isEmpty()) {
                    selections.remove(id);
                }
                save();
            }
            return gone.size() + (gone.size() > 1 ? " chunks ne sont plus libres" : " chunk n'est plus libre") + (dryRun ? "." : " : retirés de ta sélection, vérifie-la puis renvoie-la.");
        }
        // Admins : sélection illimitée, sans crédits ni limite de chunks
        boolean admin = p.hasPermission(Perms.ADMIN);
        int cost = admin ? 0 : sel.size() * chunkCost();
        if (cost > credits(owner)) {
            return "Il faut " + cost + " crédits, " + (isPersonal(owner) ? "tu en as " : "ta faction en a ") + credits(owner) + ".";
        }
        int max = maxChunks();
        if (!admin && max > 0 && size(owner) + sel.size() > max) {
            return "Limite de " + max + " chunks : retire " + (size(owner) + sel.size() - max) + " chunk" + Text.s(size(owner) + sel.size() - max) + ".";
        }
        if (adjacent() && !connected(sel.chunks, claimedIn(owner, sel.world))) {
            return "Ta sélection doit former un seul bloc, collé à ton territoire (s'il y en a un dans ce monde).";
        }
        if (dryRun) {
            return null;
        }
        credits.put(owner, credits(owner) - cost);
        List<Pact> pacts = openPacts.remove(owner);
        Request r = new Request(newId(), owner, id, p.getName(), sel.world, List.copyOf(sel.chunks), System.currentTimeMillis(), cost,
                pacts == null ? List.of() : List.copyOf(pacts), new Review());
        requests.put(r.id(), r);
        selections.remove(id);
        save();
        plugin.getLogger().info("Demande de territoire " + r.id() + " de " + p.getName() + " (" + ownerName(owner) + ") : " + r.size()
                + " chunk(s) autour de " + r.place());
        notifyAdmins(r);
        tellOwner(owner, "<prefix><#ffd27f>✦</#ffd27f> <white>" + Text.escape(p.getName()) + "</white> <gray>a envoyé aux admins une demande de <white>"
                + r.size() + "</white> chunk" + Text.s(r.size()) + " pour " + ownerTag(owner) + "<gray>. Suivi : /claim", p.getUniqueId());
        return null;
    }

    private String newId() {
        String id;
        do {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
            }
            id = sb.toString();
        } while (requests.containsKey(id));
        return id;
    }

    // ───────────────────────────── Demandes ─────────────────────────────

    public List<Request> requests() {
        return List.copyOf(requests.values());
    }

    public Request request(String id) {
        return id == null ? null : requests.get(id.toUpperCase(Locale.ROOT));
    }

    public List<Request> requestsOf(String owner) {
        return requests.values().stream().filter(r -> r.owner().equals(owner)).toList();
    }

    private Request requestAt(String world, int cx, int cz) {
        long k = key(cx, cz);
        for (Request r : requests.values()) {
            if (r.world().equals(world) && r.chunks().contains(k)) {
                return r;
            }
        }
        return null;
    }

    // ───────────────────────────── Suivi et discussion ─────────────────────────────

    /** Messages des joueurs d'affilée, sans réponse d'un admin, au-delà desquels il faut attendre. */
    public static final int MAX_PLAYER_STREAK = 3;
    public static final int MESSAGE_LENGTH = 250;

    private static String button(String label, String command, String hover) {
        return "<click:run_command:'" + command + "'><hover:show_text:'" + hover.replace("'", "’") + "'>" + label + "</hover></click>";
    }

    /** La demande en cours du territoire de ce joueur (null s'il n'y en a pas). */
    public Request pendingOf(Player p) {
        List<Request> list = requestsOf(ownerOf(p));
        return list.isEmpty() ? null : list.getFirst();
    }

    private String subject(Request r) {
        return isPersonal(r.owner()) ? "Ta demande de territoire" : "La demande de territoire de ta faction";
    }

    /** Un admin ouvre la demande : elle passe de « reçue » à « consultée » (le territoire le voit). */
    public void markSeen(Request r) {
        if (r.review().stage == Application.Stage.RECEIVED && requests.containsKey(r.id())) {
            r.review().stage = Application.Stage.SEEN;
            save();
            notifyStage(r, "Un admin vient de consulter " + (isPersonal(r.owner()) ? "ta demande de territoire." : "la demande de territoire de ta faction."));
        }
    }

    public void setStage(Request r, Application.Stage stage, String by) {
        if (r.review().stage == stage || !requests.containsKey(r.id())) {
            return;
        }
        r.review().stage = stage;
        save();
        plugin.getLogger().info("Demande de territoire " + r.id() + " : « " + stage.label() + " » (" + by + ")");
        notifyStage(r, subject(r) + " passe à l'état « " + stage.label() + " ».");
    }

    private void notifyStage(Request r, String message) {
        for (UUID u : members(r.owner())) {
            Player m = Bukkit.getPlayer(u);
            if (m != null) {
                Text.send(m, "<prefix><" + r.review().stage.color() + ">✦</" + r.review().stage.color() + "> <white>" + Text.escape(message) + "</white> "
                        + button("<#ffd27f><bold>[Suivre]</bold></#ffd27f>", "/claim suivi", "<gray>Voir la demande"));
                m.playSound(m.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.8f, 1.6f);
            }
        }
    }

    /** Un admin écrit au territoire. {@code attention} : passe la demande en « plus grande attention ». */
    public void staffMessage(Request r, String author, String text, boolean attention) {
        if (!requests.containsKey(r.id())) {
            return;
        }
        String t = text.strip();
        if (t.length() > MESSAGE_LENGTH) {
            t = t.substring(0, MESSAGE_LENGTH);
        }
        long now = System.currentTimeMillis();
        Review v = r.review();
        v.messages.add(new Application.Message(true, author, t, now));
        v.staffReadAt = now;
        boolean flagged = attention && v.stage != Application.Stage.ATTENTION;
        if (flagged) {
            v.stage = Application.Stage.ATTENTION;
        }
        save();
        plugin.getLogger().info("Message sur la demande de territoire " + r.id() + " de " + author + " : " + t);
        String preview = t.length() > 70 ? t.substring(0, 69).stripTrailing() + "…" : t;
        for (UUID u : members(r.owner())) {
            Player m = Bukkit.getPlayer(u);
            if (m == null) {
                continue;
            }
            Text.send(m, "<prefix><#7fb2ff>✉ Message d'un admin</#7fb2ff> <gray>sur " + (isPersonal(r.owner()) ? "ta demande" : "la demande de ta faction")
                    + " : « <white>" + Text.escape(preview) + "</white> » " + button("<#7bed9f><bold>[Lire et répondre]</bold></#7bed9f>",
                    "/claim discussion", "<gray>Ouvrir la discussion"));
            if (flagged) {
                Text.send(m, "<prefix><" + v.stage.color() + ">✦ La demande passe à l'état « " + v.stage.label() + " ».");
            }
            m.playSound(m.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.8f, 1.6f);
            Bukkit.getScheduler().runTaskLater(plugin, () -> m.playSound(m.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.8f, 2f), 4L);
        }
    }

    /** Un joueur du territoire répond. @return un message d'erreur, ou null si c'est envoyé */
    public String playerMessage(Player p, Request r, String text) {
        if (r == null || !requests.containsKey(r.id()) || !isMember(p.getUniqueId(), r.owner())) {
            return "Ce territoire n'a pas de demande en cours.";
        }
        String t = text == null ? "" : text.strip();
        if (t.isEmpty()) {
            return "Écris ton message avant de l'envoyer.";
        }
        if (r.review().playerStreak() >= MAX_PLAYER_STREAK) {
            return "Attends la réponse d'un admin avant d'envoyer un autre message.";
        }
        if (t.length() > MESSAGE_LENGTH) {
            t = t.substring(0, MESSAGE_LENGTH);
        }
        long now = System.currentTimeMillis();
        r.review().messages.add(new Application.Message(false, p.getName(), t, now));
        r.review().playerReadAt = now;
        save();
        plugin.getLogger().info("Message de " + p.getName() + " sur la demande de territoire " + r.id() + " : " + t);
        String preview = t.length() > 60 ? t.substring(0, 59).stripTrailing() + "…" : t;
        for (Player admin : Bukkit.getOnlinePlayers()) {
            if (admin.hasPermission(Perms.ADMIN)) {
                Text.send(admin, "<prefix><#ff7eb6>✉ " + Text.escape(p.getName()) + "</#ff7eb6> <dark_gray>(demande " + r.id() + ", " + ownerTag(r.owner())
                        + "<dark_gray>)</dark_gray> <gray>« <white>" + Text.escape(preview) + "</white> » "
                        + button("<#7bed9f><bold>[Lire]</bold></#7bed9f>", "/xsmp claims discussion " + r.id(), "<gray>Ouvrir la discussion"));
                admin.playSound(admin.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.5f);
            }
        }
        for (UUID u : members(r.owner())) {
            Player m = Bukkit.getPlayer(u);
            if (m != null && !u.equals(p.getUniqueId())) {
                Text.send(m, "<prefix><gray>✉ <white>" + Text.escape(p.getName()) + "</white> a écrit aux admins à propos de la demande de territoire.");
            }
        }
        return null;
    }

    public void markStaffRead(Request r) {
        if (r.review().unreadByStaff() > 0) {
            r.review().staffReadAt = System.currentTimeMillis();
            save();
        }
    }

    public void markPlayerRead(Request r) {
        if (r.review().unreadByPlayer() > 0) {
            r.review().playerReadAt = System.currentTimeMillis();
            save();
        }
    }

    /** Demandes dont un joueur a écrit sans qu'un admin ait lu. */
    public List<Request> unreadReplies() {
        return requests.values().stream().filter(r -> r.review().unreadByStaff() > 0).toList();
    }

    private void remindAdmin(Player admin) {
        if (!admin.isOnline() || requests.isEmpty()) {
            return;
        }
        int n = requests.size();
        Text.send(admin, "<prefix><#7bed9f>⚑ " + n + " demande" + (n > 1 ? "s" : "") + " de territoire en attente</#7bed9f> "
                + button("<#7bed9f><bold>[Voir]</bold></#7bed9f>", "/xsmp claims demandes", "<gray>Ouvrir les demandes"));
        for (Request r : unreadReplies()) {
            Text.send(admin, "<prefix><gray>  ✉ " + ownerTag(r.owner()) + " <gray>a écrit sur la demande <white>" + r.id() + "</white> "
                    + button("<#7bed9f><bold>[Lire]</bold></#7bed9f>", "/xsmp claims discussion " + r.id(), "<gray>Ouvrir la discussion"));
        }
    }

    private void remindPlayer(Player p) {
        Request r = p.isOnline() ? pendingOf(p) : null;
        if (r == null) {
            return;
        }
        int unread = r.review().unreadByPlayer();
        Application.Stage s = r.review().stage;
        Text.send(p, "<prefix><#ffd27f>⚑</#ffd27f> <gray>" + subject(r) + " : <" + s.color() + ">" + s.label() + "</" + s.color() + ">"
                + (unread > 0 ? " <gray>· <#7fb2ff>✉ " + unread + " message" + (unread > 1 ? "s" : "") + " d'un admin" : "") + " "
                + (unread > 0 ? button("<#7bed9f><bold>[Lire]</bold></#7bed9f>", "/claim discussion", "<gray>Ouvrir la discussion")
                : button("<#ffd27f><bold>[Suivre]</bold></#ffd27f>", "/claim suivi", "<gray>Voir la demande")));
        if (unread > 0) {
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.8f, 1.6f);
        }
    }

    private void notifyAdmins(Request r) {
        for (Player admin : Bukkit.getOnlinePlayers()) {
            if (!admin.hasPermission(Perms.ADMIN)) {
                continue;
            }
            Text.send(admin, "<prefix><#7bed9f>⚑ Demande de territoire</#7bed9f> " + ownerTag(r.owner()) + " <gray>par <white>" + Text.escape(r.byName())
                    + "</white> <dark_gray>(" + r.size() + " chunk" + Text.s(r.size()) + ", " + Text.escape(r.place()) + ")</dark_gray> <click:run_command:'/xsmp claims voir "
                    + r.id() + "'><hover:show_text:'<gray>Ouvrir la demande'><#7bed9f><bold>[Voir]</bold></hover></click>");
            admin.playSound(admin.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.7f);
        }
    }

    /** Accepte une demande : ses chunks (encore libres) rejoignent le territoire. Rend une erreur ou null. */
    public String accept(Request r, String by) {
        if (requests.remove(r.id()) == null) {
            return "Cette demande n'existe plus.";
        }
        if (!exists(r.owner())) {
            refundRequest(r);
            save();
            return "La faction n'existe plus : demande annulée (étoile rendue).";
        }
        int taken = 0;
        Map<Long, String> w = claims.computeIfAbsent(r.world(), k -> new ConcurrentHashMap<>());
        for (long c : r.chunks()) {
            if (w.containsKey(c) || (plugin.ritual() != null && plugin.ritual().altarChunk(r.world(), chunkX(c), chunkZ(c)))) {
                taken++;
            } else {
                w.put(c, r.owner());
            }
        }
        if (taken > 0) {
            credits.merge(r.owner(), Math.min(r.credits(), taken * chunkCost()), Integer::sum);
        }
        Set<UUID> gone = relinquished.getOrDefault(r.owner(), Set.of());
        for (Pact pact : r.pacts()) {
            if (!gone.contains(pact.by())) {
                surveyors.computeIfAbsent(r.owner(), k -> new LinkedHashSet<>()).add(pact.by());
            }
        }
        int given = r.size() - taken;
        decisions.put(r.owner(), new Decision(true, by, null, given, System.currentTimeMillis()));
        save();
        plugin.getLogger().info("Territoire " + r.id() + " accepté par " + by + " : " + ownerName(r.owner()) + ", " + given + " chunk(s)");
        String tag = ownerTag(r.owner());
        tellOwner(r.owner(), "<prefix><#7bed9f>⚑ Demande acceptée !</#7bed9f> <white>" + given + "</white> <gray>" + (given > 1 ? "chunks rejoignent " : "chunk rejoint ") + tag
                + (taken > 0 ? " <dark_gray>(" + taken + " pris entre-temps, crédits rendus)" : "") + " <dark_gray>(validé par " + Text.escape(by) + ")", null);
        Player sender = Bukkit.getPlayer(r.by());
        if (sender != null) {
            sender.showTitle(Title.title(Text.mm("<#7bed9f>⚑ Territoire accepté"), Text.mm("<white>" + given + "</white> <gray>chunk" + Text.s(given) + " pour " + tag),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofSeconds(1))));
        }
        if (plugin.ritual() != null && plugin.ritual().announce() && given > 0) {
            for (Player o : Text.audience()) {
                Text.send(o, "<prefix><#ffd27f>✦</#ffd27f> " + tag + " <gray>a reçu un nouveau territoire de <white>" + given + "</white> chunk" + Text.s(given) + " !");
            }
        }
        return null;
    }

    /** Refuse une demande : les crédits mis de côté reviennent, mais le pacte est rompu (étoile rendue, ses crédits retirés). */
    public void refuse(Request r, String by, String reason) {
        if (requests.remove(r.id()) == null) {
            return;
        }
        refundRequest(r);
        if (r.ritual() && exists(r.owner())) {
            // Pacte rompu : le territoire redescend d'autant de paliers (l'offrande est rendue)
            stages.put(r.owner(), Math.max(0, stage(r.owner()) - r.pacts().size()));
        }
        String why = reason == null || reason.isBlank() ? null : reason.strip();
        decisions.put(r.owner(), new Decision(false, by, why, r.size(), System.currentTimeMillis()));
        save();
        plugin.getLogger().info("Territoire " + r.id() + " refusé par " + by + (why == null ? "" : " : " + why));
        String what = r.ritual()
                ? "<gray>" + (r.pacts().size() > 1 ? "Les offrandes sont rendues" : "L'offrande est rendue") + " à <white>" + Text.escape(r.pacts().getFirst().byName())
                + "</white>, le pacte est rompu : il faudra refaire le rituel."
                : r.credits() > 1 ? "<gray>Les " + r.credits() + " crédits sont rendus." : "<gray>Le crédit est rendu.";
        tellOwner(r.owner(), "<prefix><red>✖ Demande de territoire refusée</red>" + (why == null ? "<red>.</red>" : " <gray>: <white>" + Text.escape(why) + "</white>")
                + " " + what, null);
    }

    /** Annulée par le joueur : crédits rendus, et le pacte reste valable pour une prochaine demande. */
    public void cancel(Request r, Player by) {
        if (requests.remove(r.id()) == null) {
            return;
        }
        if (exists(r.owner())) {
            credits.merge(r.owner(), r.credits(), Integer::sum);
            if (!r.pacts().isEmpty()) {
                openPacts.computeIfAbsent(r.owner(), k -> new ArrayList<>()).addAll(r.pacts());
            }
        } else {
            refundRequest(r);
        }
        save();
        tellOwner(r.owner(), "<prefix><gray>" + Text.escape(by.getName()) + " a annulé la demande de territoire (" + r.size()
                + " chunk" + Text.s(r.size()) + ") : crédits rendus.", null);
    }

    private void refundRequest(Request r) {
        if (exists(r.owner())) {
            credits.put(r.owner(), Math.max(0, credits(r.owner()) + r.credits() - r.pactCredits()));
        }
        for (Pact pact : r.pacts()) {
            give(pact.by(), material(pact.item()), pact.amount());
        }
    }

    private void give(UUID id, Material m, int amount) {
        if (amount <= 0) {
            return;
        }
        Player p = Bukkit.getPlayer(id);
        if (p == null) {
            refunds.computeIfAbsent(id, k -> new HashMap<>()).merge(m.name(), amount, Integer::sum);
            return;
        }
        plugin.give(p, new ItemStack(m, amount));
    }

    /** Message aux membres en ligne d'un territoire (sauf {@code except}). */
    private void tellOwner(String owner, String mm, UUID except) {
        for (UUID u : members(owner)) {
            Player m = Bukkit.getPlayer(u);
            if (m != null && !u.equals(except)) {
                Text.send(m, mm);
                m.playSound(m.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.4f);
            }
        }
    }

    // ───────────────────────────── Factions ─────────────────────────────

    /** Un joueur rejoint une faction : son territoire perso (chunks, crédits, pactes, demandes) passe à la faction. */
    public void mergePersonal(UUID uuid, Faction faction) {
        if (faction == null || faction.isWilderness()) {
            return;
        }
        if (plugin.factions() != null) {
            plugin.factions().merge(uuid, faction.id());
        }
        String from = personalId(uuid);
        String to = faction.id();
        int moved = 0;
        for (Map<Long, String> w : claims.values()) {
            for (Map.Entry<Long, String> e : w.entrySet()) {
                if (from.equals(e.getValue())) {
                    e.setValue(to);
                    moved++;
                }
            }
        }
        Integer cr = credits.remove(from);
        if (cr != null && cr > 0) {
            credits.merge(to, cr, Integer::sum);
        }
        List<Pact> pacts = openPacts.remove(from);
        if (pacts != null) {
            openPacts.computeIfAbsent(to, k -> new ArrayList<>()).addAll(pacts);
        }
        Set<UUID> sv = surveyors.remove(from);
        if (sv != null) {
            surveyors.computeIfAbsent(to, k -> new LinkedHashSet<>()).addAll(sv);
        }
        Set<UUID> gone = relinquished.remove(from);
        if (gone != null) {
            relinquished.computeIfAbsent(to, k -> new LinkedHashSet<>()).addAll(gone);
        }
        Integer st = stages.remove(from);
        if (st != null && st > stage(to)) {
            stages.put(to, st); // la faction garde le palier le plus avancé
        }
        Long passed = lastPassage.remove(from);
        if (passed != null && passed > lastPassage(to)) {
            lastPassage.put(to, passed);
        }
        boolean requestMoved = false;
        for (Request r : List.copyOf(requests.values())) {
            if (from.equals(r.owner())) {
                requests.put(r.id(), r.withOwner(to));
                requestMoved = true;
            }
        }
        Selection sel = selections.get(uuid);
        if (sel != null && sel.owner.equals(from)) {
            Selection moved2 = new Selection(to, sel.world);
            moved2.chunks.addAll(sel.chunks);
            selections.put(uuid, moved2);
        }
        decisions.remove(from);
        if (moved == 0 && (cr == null || cr == 0) && pacts == null && sv == null && !requestMoved) {
            return;
        }
        save();
        plugin.getLogger().info("Territoire perso de " + playerName(uuid) + " fusionné dans la faction " + faction.name() + " (" + moved + " chunk(s)).");
        Player p = Bukkit.getPlayer(uuid);
        if (p != null) {
            Text.send(p, "<prefix><#ffd27f>✦</#ffd27f> <gray>Ton territoire perso (<white>" + moved + "</white> chunk" + Text.s(moved) + ", <white>" + (cr == null ? 0 : cr)
                    + "</white> crédit" + Text.s(cr == null ? 0 : cr) + ") rejoint " + faction.tag() + "<gray>.");
        }
    }

    /** Une faction supprimée : ses claims, crédits et demandes disparaissent (étoiles des pactes rendues). */
    public void factionDeleted(String faction) {
        for (Request r : List.copyOf(requests.values())) {
            if (r.owner().equals(faction)) {
                requests.remove(r.id());
                r.pacts().forEach(p -> give(p.by(), material(p.item()), p.amount()));
            }
        }
        List<Pact> open = openPacts.remove(faction);
        if (open != null) {
            open.forEach(p -> give(p.by(), material(p.item()), p.amount()));
        }
        for (Map<Long, String> w : claims.values()) {
            w.values().removeIf(faction::equals);
        }
        credits.remove(faction);
        surveyors.remove(faction);
        relinquished.remove(faction);
        stages.remove(faction);
        lastPassage.remove(faction);
        decisions.remove(faction);
        selections.values().removeIf(s -> s.owner.equals(faction));
        save();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        Map<String, Integer> owed = refunds.remove(p.getUniqueId());
        if (owed != null) {
            for (Map.Entry<String, Integer> e : owed.entrySet()) {
                give(p.getUniqueId(), material(e.getKey()), e.getValue());
                Text.send(p, "<prefix><gray>Demande de territoire refusée pendant ton absence : <white>" + e.getValue() + " × "
                        + itemName(material(e.getKey())) + "</white> rendu.");
            }
            save();
        }
        if (p.hasPermission(Perms.ADMIN)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> remindAdmin(p), 80L);
        } else {
            Request r = pendingOf(p);
            if (r != null && r.review().unreadByPlayer() > 0) {
                Bukkit.getScheduler().runTaskLater(plugin, () -> remindPlayer(p), 70L);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        lastArea.remove(id);
        lastWarn.remove(id);
        BukkitTask t = borders.remove(id);
        if (t != null) {
            t.cancel();
        }
        stopHighlight(event.getPlayer());
    }

    // ───────────────────────────── Contours d'une demande (admin) ─────────────────────────────

    /** Un bord de chunk : de (x, z) sur 16 blocs, le long de X ou de Z. */
    record Edge(int x, int z, boolean alongX) {
    }

    /** Les bords extérieurs d'un ensemble de chunks (ceux qui ne touchent pas un autre chunk de l'ensemble). */
    static List<Edge> boundary(Set<Long> chunks) {
        List<Edge> edges = new ArrayList<>();
        for (long c : chunks) {
            int cx = chunkX(c);
            int cz = chunkZ(c);
            if (!chunks.contains(key(cx, cz - 1))) {
                edges.add(new Edge(cx * 16, cz * 16, true));
            }
            if (!chunks.contains(key(cx, cz + 1))) {
                edges.add(new Edge(cx * 16, cz * 16 + 16, true));
            }
            if (!chunks.contains(key(cx - 1, cz))) {
                edges.add(new Edge(cx * 16, cz * 16, false));
            }
            if (!chunks.contains(key(cx + 1, cz))) {
                edges.add(new Edge(cx * 16 + 16, cz * 16, false));
            }
        }
        return edges;
    }

    /** Les coins du contour (en blocs) : là où le bord tourne. */
    static List<long[]> corners(Set<Long> chunks) {
        Set<Long> seen = new HashSet<>();
        List<long[]> list = new ArrayList<>();
        for (long c : chunks) {
            for (int dx = 0; dx <= 1; dx++) {
                for (int dz = 0; dz <= 1; dz++) {
                    int gx = chunkX(c) + dx;
                    int gz = chunkZ(c) + dz;
                    if (!seen.add(key(gx, gz))) {
                        continue;
                    }
                    // Les 4 chunks autour du point de grille (gx, gz)
                    boolean a = chunks.contains(key(gx - 1, gz - 1));
                    boolean b = chunks.contains(key(gx, gz - 1));
                    boolean d = chunks.contains(key(gx - 1, gz));
                    boolean e = chunks.contains(key(gx, gz));
                    int n = (a ? 1 : 0) + (b ? 1 : 0) + (d ? 1 : 0) + (e ? 1 : 0);
                    if (n == 1 || n == 3 || (n == 2 && a == e)) {
                        list.add(new long[]{gx * 16L, gz * 16L});
                    }
                }
            }
        }
        return list;
    }

    private final Map<UUID, BukkitTask> highlights = new HashMap<>();

    public boolean highlighting(Player p) {
        return highlights.containsKey(p.getUniqueId());
    }

    public void stopHighlight(Player p) {
        BukkitTask t = highlights.remove(p.getUniqueId());
        if (t != null) {
            t.cancel();
        }
    }

    /**
     * Montre à cet admin seul, visibles de très loin (particules forcées), les chunks d'une demande : murs dorés, colonnes
     * de lumière aux coins et une ligne blanche qui monte ; autour, le territoire du demandeur en vert et les autres en rouge.
     */
    public void highlight(Player viewer, Request r, int seconds) {
        stopHighlight(viewer);
        World w = Bukkit.getWorld(r.world());
        if (w == null) {
            return;
        }
        Set<Long> asked = new HashSet<>(r.chunks());
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (long c : asked) {
            minX = Math.min(minX, chunkX(c));
            maxX = Math.max(maxX, chunkX(c));
            minZ = Math.min(minZ, chunkZ(c));
            maxZ = Math.max(maxZ, chunkZ(c));
        }
        Set<Long> own = new HashSet<>();
        Set<Long> others = new HashSet<>();
        Map<Long, String> wc = claims.get(r.world());
        if (wc != null) {
            for (int cx = minX - 5; cx <= maxX + 5; cx++) {
                for (int cz = minZ - 5; cz <= maxZ + 5; cz++) {
                    String o = wc.get(key(cx, cz));
                    if (o != null) {
                        (o.equals(r.owner()) ? own : others).add(key(cx, cz));
                    }
                }
            }
        }
        List<Edge> walls = boundary(asked);
        List<Edge> ownEdges = boundary(own);
        List<Edge> otherEdges = boundary(others);
        List<long[]> pillars = corners(asked);
        // Assez de rangées pour un vrai mur, sans noyer le client sous les particules si la demande est grande
        int rows = Math.max(3, Math.min(7, 2200 / Math.max(1, walls.size() * 17)));
        Particle.DustOptions gold = new Particle.DustOptions(GOLD, 2.4f);
        Particle.DustOptions green = new Particle.DustOptions(GREEN, 1.8f);
        Particle.DustOptions red = new Particle.DustOptions(Color.fromRGB(0xff5e62), 1.8f);
        int total = Math.max(1, seconds) * 2;
        int[] run = {0};
        String tag = ownerTag(r.owner());
        viewer.showTitle(Title.title(Text.mm("<#ffd27f>⚑ Demande " + r.id()), Text.mm(tag + " <gray>· <white>" + r.size() + "</white> chunk" + Text.s(r.size()) + " en doré"),
                Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(2200), Duration.ofMillis(600))));
        viewer.playSound(viewer.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.7f, 1.4f);
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!viewer.isOnline() || !viewer.getWorld().equals(w) || run[0] >= total) {
                if (viewer.isOnline() && run[0] >= total) {
                    viewer.sendActionBar(Text.mm("<dark_gray>Contours de la demande " + r.id() + " masqués."));
                }
                stopHighlight(viewer);
                return;
            }
            int n = run[0]++;
            double y = Math.floor(viewer.getLocation().getY());
            for (Edge e : walls) {
                for (int i = 0; i <= 16; i++) {
                    double x = e.alongX() ? e.x() + i : e.x();
                    double z = e.alongX() ? e.z() : e.z() + i;
                    for (int row = 0; row < rows; row++) {
                        viewer.spawnParticle(Particle.DUST, x, y - 1 + row * 1.6, z, 1, 0, 0, 0, 0, gold, true);
                    }
                    // Ligne blanche qui balaie le mur de bas en haut
                    viewer.spawnParticle(Particle.END_ROD, x, y - 1 + (n % 8) * 1.6, z, 1, 0, 0, 0, 0, null, true);
                }
            }
            for (long[] c : pillars) {
                for (int dy = -4; dy <= 40; dy++) {
                    viewer.spawnParticle(Particle.END_ROD, c[0], y + dy, c[1], 1, 0, 0, 0, 0, null, true);
                }
            }
            for (Edge e : ownEdges) {
                for (int i = 0; i <= 16; i += 2) {
                    double x = e.alongX() ? e.x() + i : e.x();
                    double z = e.alongX() ? e.z() : e.z() + i;
                    viewer.spawnParticle(Particle.DUST, x, y + 0.3, z, 1, 0, 0, 0, 0, green, true);
                    viewer.spawnParticle(Particle.DUST, x, y + 2.3, z, 1, 0, 0, 0, 0, green, true);
                }
            }
            for (Edge e : otherEdges) {
                for (int i = 0; i <= 16; i += 2) {
                    double x = e.alongX() ? e.x() + i : e.x();
                    double z = e.alongX() ? e.z() : e.z() + i;
                    viewer.spawnParticle(Particle.DUST, x, y + 1.3, z, 1, 0, 0, 0, 0, red, true);
                }
            }
            if (n % 2 == 0) {
                int left = (total - n) / 2;
                viewer.sendActionBar(Text.mm("<#ffd27f>⚑ " + r.id() + "</#ffd27f> " + tag + " <gray>· <white>" + r.size() + "</white> chunk" + Text.s(r.size()) + " <#ffd27f>■</#ffd27f>"
                        + (own.isEmpty() ? "" : " <gray>· son territoire <#7bed9f>■</#7bed9f>") + (others.isEmpty() ? "" : " <gray>· autres <#ff5e62>■</#ff5e62>")
                        + " <dark_gray>· " + left + " s"));
            }
        }, 10L, 10L);
        highlights.put(viewer.getUniqueId(), task);
    }

    // ───────────────────────────── Bordures ─────────────────────────────

    /** Montre les bords du chunk où est le joueur pendant 10 s (vert : son territoire, rouge : un autre, blanc : libre). */
    public void showBorders(Player p) {
        BukkitTask old = borders.remove(p.getUniqueId());
        if (old != null) {
            old.cancel();
        }
        Chunk c = p.getLocation().getChunk();
        String owner = ownerId(p.getLocation());
        Color color = owner == null ? Color.WHITE : isMember(p.getUniqueId(), owner) ? GREEN : Color.fromRGB(0xff5e62);
        Particle.DustOptions dust = new Particle.DustOptions(color, 1.4f);
        int bx = c.getX() * 16;
        int bz = c.getZ() * 16;
        World w = c.getWorld();
        int[] runs = {0};
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!p.isOnline() || runs[0]++ >= 20) {
                BukkitTask t = borders.remove(p.getUniqueId());
                if (t != null) {
                    t.cancel();
                }
                return;
            }
            double y = p.getLocation().getY() + 0.3;
            for (int i = 0; i <= 16; i++) {
                for (double dy = 0; dy <= 2; dy += 1) {
                    p.spawnParticle(Particle.DUST, new Location(w, bx + i, y + dy, bz), 1, 0, 0, 0, 0, dust);
                    p.spawnParticle(Particle.DUST, new Location(w, bx + i, y + dy, bz + 16), 1, 0, 0, 0, 0, dust);
                    p.spawnParticle(Particle.DUST, new Location(w, bx, y + dy, bz + i), 1, 0, 0, 0, 0, dust);
                    p.spawnParticle(Particle.DUST, new Location(w, bx + 16, y + dy, bz + i), 1, 0, 0, 0, 0, dust);
                }
            }
        }, 0L, 10L);
        borders.put(p.getUniqueId(), task);
    }

    /** Contours (vus par ce joueur seul) de sa sélection en doré et de son territoire proche en vert. */
    public void drawSelection(Player p) {
        World w = p.getWorld();
        String world = w.getName();
        int pcx = p.getLocation().getBlockX() >> 4;
        int pcz = p.getLocation().getBlockZ() >> 4;
        double y = p.getLocation().getY() + 0.25;
        String owner = ownerOf(p);
        Set<Long> land = new HashSet<>();
        Map<Long, String> wc = claims.get(world);
        if (wc != null) {
            for (int dx = -5; dx <= 5; dx++) {
                for (int dz = -5; dz <= 5; dz++) {
                    long k = key(pcx + dx, pcz + dz);
                    if (owner.equals(wc.get(k))) {
                        land.add(k);
                    }
                }
            }
        }
        outline(p, w, land, GREEN, y, pcx, pcz);
        Selection sel = selections.get(p.getUniqueId());
        if (sel != null && sel.world.equals(world)) {
            outline(p, w, sel.chunks, GOLD, y + 0.6, pcx, pcz);
        }
    }

    private static void outline(Player p, World w, Set<Long> chunks, Color color, double y, int pcx, int pcz) {
        Particle.DustOptions dust = new Particle.DustOptions(color, 1.1f);
        for (long c : chunks) {
            int cx = chunkX(c);
            int cz = chunkZ(c);
            if (Math.abs(cx - pcx) > 4 || Math.abs(cz - pcz) > 4) {
                continue;
            }
            int bx = cx * 16;
            int bz = cz * 16;
            if (!chunks.contains(key(cx, cz - 1))) {
                edge(p, w, bx, bz, true, y, dust);
            }
            if (!chunks.contains(key(cx, cz + 1))) {
                edge(p, w, bx, bz + 16, true, y, dust);
            }
            if (!chunks.contains(key(cx - 1, cz))) {
                edge(p, w, bx, bz, false, y, dust);
            }
            if (!chunks.contains(key(cx + 1, cz))) {
                edge(p, w, bx + 16, bz, false, y, dust);
            }
        }
    }

    private static void edge(Player p, World w, int x, int z, boolean alongX, double y, Particle.DustOptions dust) {
        for (double i = 0; i <= 16; i += 0.5) {
            p.spawnParticle(Particle.DUST, new Location(w, alongX ? x + i : x, y, alongX ? z : z + i), 1, 0, 0, 0, 0, dust);
        }
    }

    // ───────────────────────────── Protection ─────────────────────────────

    /** Le joueur peut-il agir dans ce chunk ? (son territoire, une zone libre, ou admin) */
    public boolean canAct(Player p, Block b) {
        if (!enabled() || p.hasPermission(Perms.ADMIN)) {
            return true;
        }
        String owner = ownerId(b);
        return owner == null || isMember(p.getUniqueId(), owner);
    }

    /** Casser ou poser des blocs : comme canAct, plus les joueurs autorisés par le territoire. */
    public boolean canBuild(Player p, Block b) {
        return canAct(p, b) || isTrusted(p.getUniqueId(), ownerId(b));
    }

    private void deny(Player p, Block b) {
        long now = System.currentTimeMillis();
        Long last = lastWarn.get(p.getUniqueId());
        if (last != null && now - last < 1500) {
            return;
        }
        lastWarn.put(p.getUniqueId(), now);
        String owner = ownerId(b);
        p.sendActionBar(Text.mm("<red>✖ Territoire de " + (owner == null ? "quelqu'un" : ownerTag(owner)) + " <red>: tu ne peux pas faire ça ici."));
    }

    private boolean blocked(Player p, Block b, String what) {
        if (b == null || !protects(what) || ("build".equals(what) ? canBuild(p, b) : canAct(p, b))) {
            return false;
        }
        deny(p, b);
        return true;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (blocked(event.getPlayer(), event.getBlock(), "build")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (blocked(event.getPlayer(), event.getBlock(), "build")) {
            event.setCancelled(true);
            return;
        }
        // Lit, porte, grande fleur : l'autre moitié peut tomber dans le chunk voisin
        if (event instanceof BlockMultiPlaceEvent multi) {
            for (org.bukkit.block.BlockState part : multi.getReplacedBlockStates()) {
                if (blocked(event.getPlayer(), part.getBlock(), "build")) {
                    event.setCancelled(true);
                    return;
                }
            }
        }
    }

    /** Outils qui changent un bloc sans le casser (écorcer, labourer, chemin, cirer...), dans le territoire d'un autre. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onChangeBlock(EntityChangeBlockEvent event) {
        if (event.getEntity() instanceof Player p && blocked(p, event.getBlock(), "build")) {
            event.setCancelled(true);
        }
    }

    /** Poudre d'os : refusée chez les autres, et ce qui pousserait dans le territoire d'un autre est retiré. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFertilize(BlockFertilizeEvent event) {
        Player p = event.getPlayer();
        if (p == null || !enabled() || !protects("build")) {
            return;
        }
        if (blocked(p, event.getBlock(), "build")) {
            event.setCancelled(true);
            return;
        }
        event.getBlocks().removeIf(state -> !canBuild(p, state.getBlock()));
    }

    /** Supports d'armure, bateaux, wagonnets, cristaux de l'End posés chez un autre. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent event) {
        Player p = event.getPlayer();
        if (p != null && blocked(p, event.getEntity().getLocation().getBlock(), "build")) {
            event.setCancelled(true);
        }
    }

    /** Cadres et tableaux accrochés chez un autre. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHangingPlace(HangingPlaceEvent event) {
        Player p = event.getPlayer();
        if (p != null && blocked(p, event.getEntity().getLocation().getBlock(), "build")) {
            event.setCancelled(true);
        }
    }

    /** Wagonnets et bateaux cassés chez un autre (le contenu d'un wagonnet à coffre tomberait). */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onVehicleDamage(VehicleDamageEvent event) {
        Player p = player(event.getAttacker());
        if (p != null && blocked(p, event.getVehicle().getLocation().getBlock(), "build")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onVehicleDestroy(VehicleDestroyEvent event) {
        Player p = player(event.getAttacker());
        if (p != null && blocked(p, event.getVehicle().getLocation().getBlock(), "build")) {
            event.setCancelled(true);
        }
    }

    /** Un distributeur (ou un dropper) n'agit pas sur le territoire d'un autre : lave, eau, feu, seau... */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        if (!enabled() || !protects("build") || !(event.getBlock().getBlockData() instanceof Directional dir)) {
            return;
        }
        Block target = event.getBlock().getRelative(dir.getFacing());
        String owner = ownerId(target);
        if (owner != null && !owner.equals(ownerId(event.getBlock()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent event) {
        if (blocked(event.getPlayer(), event.getBlock(), "build")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        if (blocked(event.getPlayer(), event.getBlock(), "build")) {
            event.setCancelled(true);
        }
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        Block b = event.getClickedBlock();
        if (b == null) {
            return;
        }
        if (event.getAction() == Action.PHYSICAL) {
            // Plaques de pression, fil, terre labourée piétinée
            if (blocked(event.getPlayer(), b, "interact")) {
                event.setCancelled(true);
            }
            return;
        }
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Material m = b.getType();
        if (m == Material.ENDER_CHEST || m == Material.CRAFTING_TABLE) {
            return;
        }
        if (m.isInteractable()) {
            if (blocked(event.getPlayer(), b, "interact")) {
                event.setCancelled(true);
            }
        } else if (changesBlock(event.getItem()) && blocked(event.getPlayer(), b, "build")) {
            event.setCancelled(true);
        }
    }

    /** Objets qui modifient le bloc visé : hache, houe, pelle, rayon de miel, poudre d'os, pinceau, cisailles, fiole, œuf. */
    static boolean changesBlock(ItemStack item) {
        return item != null && changesBlock(item.getType());
    }

    static boolean changesBlock(Material t) {
        String n = t.name();
        return n.endsWith("_AXE") || n.endsWith("_HOE") || n.endsWith("_SHOVEL") || n.endsWith("_SPAWN_EGG")
                || t == Material.HONEYCOMB || t == Material.BONE_MEAL || t == Material.BRUSH || t == Material.SHEARS
                || t == Material.POTION || t == Material.INK_SAC || t == Material.GLOW_INK_SAC;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Entity e = event.getRightClicked();
        boolean storage = e instanceof Vehicle && e instanceof InventoryHolder; // wagonnet / bateau à coffre ou à entonnoir
        if ((e instanceof Hanging || e instanceof Animals || e instanceof Villager || e instanceof Allay || storage)
                && blocked(event.getPlayer(), e.getLocation().getBlock(), "interact")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) {
        if (blocked(event.getPlayer(), event.getRightClicked().getLocation().getBlock(), "interact")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakByEntityEvent event) {
        Player p = player(event.getRemover());
        if (p != null && blocked(p, event.getEntity().getLocation().getBlock(), "build")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamageEntity(EntityDamageByEntityEvent event) {
        Entity target = event.getEntity();
        if (target instanceof Player || target instanceof Monster) {
            return;
        }
        if (!(target instanceof Animals || target instanceof Villager || target instanceof ArmorStand || target instanceof Hanging)) {
            return;
        }
        Player p = player(event.getDamager());
        if (p != null && blocked(p, target.getLocation().getBlock(), "animals")) {
            event.setCancelled(true);
        }
    }

    private static Player player(Entity e) {
        if (e instanceof Player p) {
            return p;
        }
        if (e instanceof Projectile pr && pr.getShooter() instanceof Player p) {
            return p;
        }
        return null;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        if (enabled() && protects("explosions")) {
            event.blockList().removeIf(b -> ownerId(b) != null);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        if (enabled() && protects("explosions")) {
            event.blockList().removeIf(b -> ownerId(b) != null);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (enabled() && protects("fire") && ownerId(event.getBlock()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent event) {
        String owner = enabled() ? ownerId(event.getBlock()) : null;
        if (owner == null) {
            return;
        }
        Player p = event.getPlayer() != null ? event.getPlayer() : player(event.getIgnitingEntity());
        if (p != null) {
            if (blocked(p, event.getBlock(), "build")) {
                event.setCancelled(true);
            }
            return;
        }
        if (!protects("fire")) {
            return;
        }
        switch (event.getCause()) {
            case SPREAD, LAVA -> event.setCancelled(true);
            // Briquet d'un distributeur, boule de feu, flèche enflammée : seulement depuis le même territoire
            case FLINT_AND_STEEL, FIREBALL, ARROW -> {
                if (!owner.equals(fireSource(event))) {
                    event.setCancelled(true);
                }
            }
            default -> {
            }
        }
    }

    /** Territoire d'où vient le feu (distributeur, projectile tiré par un distributeur), ou null. */
    private String fireSource(BlockIgniteEvent event) {
        if (event.getIgnitingBlock() != null) {
            return ownerId(event.getIgnitingBlock());
        }
        if (event.getIgnitingEntity() instanceof Projectile pr && pr.getShooter() instanceof BlockProjectileSource source) {
            return ownerId(source.getBlock());
        }
        return null;
    }

    /** L'eau et la lave ne coulent pas d'une zone vers un autre territoire. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        if (!enabled() || !protects("build")) {
            return;
        }
        Block from = event.getBlock();
        Block to = event.getToBlock();
        if ((from.getX() >> 4) == (to.getX() >> 4) && (from.getZ() >> 4) == (to.getZ() >> 4)) {
            return;
        }
        String target = ownerId(to);
        if (target != null && !target.equals(ownerId(from))) {
            event.setCancelled(true);
        }
    }

    /** Un piston ne pousse ni ne tire de blocs dans un autre territoire. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        if (!enabled() || !protects("build")) {
            return;
        }
        String source = ownerId(event.getBlock());
        List<Block> moved = new ArrayList<>(event.getBlocks());
        moved.add(event.getBlock());
        for (Block b : moved) {
            String target = ownerId(b.getRelative(event.getDirection()));
            if (target != null && !target.equals(source)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        if (!enabled() || !protects("build")) {
            return;
        }
        String source = ownerId(event.getBlock());
        for (Block b : event.getBlocks()) {
            String owner = ownerId(b);
            if (owner != null && !owner.equals(source)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    // ───────────────────────────── Entrée / sortie de territoire ─────────────────────────────

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if ((from.getBlockX() >> 4) == (to.getBlockX() >> 4) && (from.getBlockZ() >> 4) == (to.getBlockZ() >> 4)
                && from.getWorld() == to.getWorld()) {
            return;
        }
        if (!enabled() || plugin.applications().isWaiting(event.getPlayer())) {
            return;
        }
        Player p = event.getPlayer();
        String owner = ownerId(to.getWorld().getName(), to.getBlockX() >> 4, to.getBlockZ() >> 4);
        String area = owner == null ? "" : owner;
        String before = lastArea.put(p.getUniqueId(), area);
        if (before == null || before.equals(area)) {
            return;
        }
        p.sendActionBar(Text.mm(owner == null ? "<gray>⚐ Zone libre" : "<white>⚑ Territoire de " + ownerTag(owner)));
    }
}
