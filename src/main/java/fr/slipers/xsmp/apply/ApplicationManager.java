package fr.slipers.xsmp.apply;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.gui.ApplyScreen;
import fr.slipers.xsmp.gui.Screen;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Candidatures (whitelist sélective) : un joueur qui n'est pas encore accepté attend dans le vide de l'End (figé,
 * invisible, intouchable) et remplit un formulaire dans le chat. Les admins acceptent (avec une faction) ou refusent
 * (avec un motif). Le stuff et la position des anciens joueurs sont gardés et rendus à l'acceptation.
 */
public final class ApplicationManager implements Listener {

    public static final String PINK = "#ff7aa8";
    public static final String GREEN = "#7bed9f";
    public static final String BLUE = "#7fe7ff";
    private static final String LINE = "<dark_gray><st>                                                            </st></dark_gray>";
    private static final String COMMAND = "/candidature";

    private final XSMPPlugin plugin;
    private final File formFile;
    private final File dataFile;
    private final NamespacedKey fireworkKey;
    private final Random random = new Random();

    private List<Question> questions = new ArrayList<>();
    private volatile Map<String, Faction> factions = new LinkedHashMap<>();
    private final Map<UUID, Application> apps = new ConcurrentHashMap<>();
    private final Map<UUID, Snapshot> snapshots = new ConcurrentHashMap<>();
    private final Set<UUID> waiting = ConcurrentHashMap.newKeySet();
    /**
     * Au lobby d'un réseau : les candidatures s'y remplissent, mais c'est le SMP qui les garde et les traite. Le lobby
     * reçoit le formulaire du SMP ({@code apply-form}), envoie les candidatures ({@code apply-submit}) et affiche
     * l'état que le SMP lui donne ({@code apply-state}).
     */
    private final boolean remote;
    private volatile boolean remoteEnabled;
    private volatile int remoteRulesDelay = -1;
    /** Lobby : ce que le SMP dit de chacun ({@code SEEN} : déjà venu au SMP, sans dossier). Gardé sur le disque. */
    private final Map<UUID, com.google.gson.JsonObject> remoteStates = new ConcurrentHashMap<>();
    /** Lobby : le SMP a donné sa liste, donc un joueur absent de {@link #remoteStates} est un nouveau. */
    private volatile boolean remoteKnown;
    private volatile String remoteYaml = "";
    /** Lobby : le dernier état annoncé à chaque joueur (et la note de l'équipe), pour ne le dire qu'une fois. */
    private final Map<UUID, String> told = new ConcurrentHashMap<>();
    /** Lobby : ce qu'il faut dire à un joueur que le SMP renvoie ici, dès qu'il est arrivé. */
    private final Map<UUID, String> whys = new ConcurrentHashMap<>();
    /** SMP : le lobby n'est pas à jour, et personne n'est là pour porter le message : au prochain joueur. */
    private volatile boolean lobbyLate = true;

    public ApplicationManager(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.remote = plugin.isLobby();
        this.formFile = new File(plugin.getDataFolder(), "candidatures.yml");
        this.dataFile = new File(plugin.getDataFolder(), "candidatures-data.yml");
        this.fireworkKey = new NamespacedKey(plugin, "welcome_firework");
        // Les candidats en salle d'attente ne reçoivent aucune annonce du serveur
        Text.isolate(this::isWaiting);
    }

    // ───────────────────────────── Réglages (config.yml, section applications) ─────────────────────────────

    private FileConfiguration cfg() {
        return plugin.getConfig();
    }

    /** Actives seulement si l'interrupteur est allumé ET que le formulaire contient au moins une question. */
    public boolean enabled() {
        if (remote) {
            return remoteEnabled && ready();
        }
        return cfg().getBoolean("applications.enabled", false) && ready();
    }

    /** Le formulaire est prêt (au moins une question) : condition pour pouvoir activer les candidatures. */
    public boolean ready() {
        return !questions.isEmpty();
    }

    /** L'interrupteur est allumé dans la config (même si le formulaire est vide). */
    public boolean switchedOn() {
        return cfg().getBoolean("applications.enabled", false);
    }

    public boolean joinTitle() {
        return cfg().getBoolean("applications.waiting-room.title", true);
    }

    public boolean notifyTitle() {
        return cfg().getBoolean("applications.notify.title", true);
    }

    public boolean notifySound() {
        return cfg().getBoolean("applications.notify.sound", true);
    }

    public boolean announceAccepted() {
        return cfg().getBoolean("applications.accepted.announce", true);
    }

    public boolean fireworks() {
        return cfg().getBoolean("applications.accepted.fireworks", true);
    }

    public boolean acceptedTitle() {
        return cfg().getBoolean("applications.accepted.title", true);
    }

    /** Secondes de lecture avant de pouvoir accepter le règlement (0 = tout de suite). */
    public int rulesDelay() {
        if (remote && remoteRulesDelay >= 0) {
            return remoteRulesDelay;
        }
        return Math.max(0, Math.min(300, cfg().getInt("applications.rules-delay", 10)));
    }

    /** Refus automatique sur les réponses éliminatoires (désactivé : elles sont seulement signalées aux admins). */
    public boolean autoRefuse() {
        return cfg().getBoolean("applications.auto-refuse", false);
    }

    public int autoRefuseHours() {
        return Math.max(0, cfg().getInt("applications.auto-refuse-hours", 24));
    }

    public int defaultRefuseHours() {
        return Math.max(1, cfg().getInt("applications.default-refuse-hours", 24));
    }

    public String factionChatPrefix() {
        String p = cfg().getString("applications.faction-chat-prefix", "!");
        return p == null || p.isBlank() ? "!" : p.trim();
    }

    public String welcomeText() {
        return cfg().getString("applications.messages.welcome",
                "Ce serveur est en <gold>whitelist sélective</gold> : pour jouer, réponds à quelques questions. Un admin lira ta candidature et te donnera une réponse.");
    }

    public String submittedKick() {
        return cfg().getString("applications.messages.submitted-kick",
                "<white>Merci pour ta candidature <#ff7aa8><bold>#<number></bold></#ff7aa8> !\n\n<gray>Tu pourras suivre son avancement en te reconnectant.\n<gray>À bientôt !").replace("\\n", "\n");
    }

    public String rulesKick() {
        return cfg().getString("applications.messages.rules-kick",
                "<white>Tu dois accepter le règlement pour jouer sur le serveur.\n\n<gray>Reconnecte-toi pour recommencer ta candidature.").replace("\\n", "\n");
    }

    /** Monde de la salle d'attente (l'ancien « xsmp_candidatures », un monde normal, est remplacé par un monde de l'End). */
    public String worldName() {
        String name = cfg().getString("applications.waiting-room.world", ROOM_WORLD);
        return name == null || name.isBlank() || name.equalsIgnoreCase("xsmp_candidatures") ? ROOM_WORLD : name;
    }

    private void set(String key, Object value) {
        cfg().set(key, value);
        plugin.saveConfig();
    }

    /**
     * Active ou coupe les candidatures (les joueurs déjà en attente sont libérés si on coupe).
     * @return false si on veut activer alors que le formulaire est vide (rien n'est changé)
     */
    public boolean setEnabled(boolean value) {
        if (value && !ready()) {
            return false;
        }
        set("applications.enabled", value);
        pushForm();
        if (!value) {
            for (UUID id : new ArrayList<>(waiting)) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    release(p, false);
                    Text.send(p, "<prefix><green>Les candidatures sont désactivées : tu peux jouer !");
                }
            }
        } else {
            // Les joueurs connectés sans candidature acceptée sont déconnectés : en revenant, ils arrivent
            // en salle d'attente et remplissent le formulaire (leur stuff et leur position sont mis de côté).
            int kicked = 0;
            for (Player p : new ArrayList<>(Bukkit.getOnlinePlayers())) {
                if (mustApply(p) && !isWaiting(p)) {
                    p.kick(Text.mm("<server>\n\n<gold>Les candidatures sont ouvertes !\n\n<gray>Reconnecte-toi pour remplir le formulaire.\n"
                            + "<dark_gray>Ton stuff et ta position sont gardés."));
                    kicked++;
                }
            }
            if (kicked > 0) {
                plugin.getLogger().info("Candidatures activées : " + kicked + " joueur(s) déconnecté(s) pour remplir le formulaire.");
            }
        }
        return true;
    }

    /** Joueurs connectés qui seraient déconnectés si on active les candidatures maintenant. */
    public int wouldKick() {
        int n = 0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!exempt(p)) {
                Application a = apps.get(p.getUniqueId());
                if (a == null || a.status() != Application.Status.ACCEPTED) {
                    n++;
                }
            }
        }
        return n;
    }

    // ───────────────────────────── Fichiers ─────────────────────────────

    public void load() {
        if (!formFile.exists()) {
            // Formulaire vide au départ : l'admin crée ses questions (ou charge l'exemple) avant d'activer
            questions = new ArrayList<>();
            factions = new LinkedHashMap<>();
            saveForm();
        } else {
            YamlConfiguration yml = YamlConfiguration.loadConfiguration(formFile);
            questions = new ArrayList<>(Question.load(yml, "questions"));
            Map<String, Faction> map = new LinkedHashMap<>();
            ConfigurationSection fs = yml.getConfigurationSection("factions");
            if (fs != null) {
                for (String id : fs.getKeys(false)) {
                    ConfigurationSection s = fs.getConfigurationSection(id);
                    if (s != null) {
                        map.put(id, Faction.deserialize(id, s.getValues(false)));
                    }
                }
            }
            factions = map;
        }
        if (!factions.containsKey(Faction.WILDERNESS)) {
            // Faction des joueurs solo, toujours disponible
            Faction solo = new Faction(Faction.WILDERNESS, "Wilderness", "#a4b0be");
            solo.chat(false);
            Map<String, Faction> copy = new LinkedHashMap<>(factions);
            copy.put(solo.id(), solo);
            factions = copy;
            saveForm();
        }
        if (switchedOn() && !ready()) {
            // Activées à la main dans config.yml avec un formulaire vide : on coupe, sinon elles s'allumeraient
            // toutes seules à la première question ajoutée
            cfg().set("applications.enabled", false);
            plugin.saveConfig();
            plugin.getLogger().warning("Candidatures désactivées : le formulaire est vide (ajoute des questions dans /xsmp -> Candidatures & factions).");
        }
        apps.clear();
        snapshots.clear();
        YamlConfiguration data = YamlConfiguration.loadConfiguration(dataFile);
        ConfigurationSection as = data.getConfigurationSection("applications");
        if (as != null) {
            for (String key : as.getKeys(false)) {
                UUID id = uuid(key);
                ConfigurationSection s = as.getConfigurationSection(key);
                if (id != null && s != null) {
                    apps.put(id, Application.load(id, s));
                }
            }
        }
        ConfigurationSection ss = data.getConfigurationSection("snapshots");
        if (ss != null) {
            for (String key : ss.getKeys(false)) {
                UUID id = uuid(key);
                ConfigurationSection s = ss.getConfigurationSection(key);
                if (id != null && s != null) {
                    snapshots.put(id, Snapshot.load(s));
                }
            }
        }
        if (remote) {
            loadRemote();
        }
    }

    private java.nio.file.Path remoteFile() {
        return plugin.getDataFolder().toPath().resolve("candidatures-smp.json");
    }

    /** Lobby : le formulaire et les états reçus du SMP avant le redémarrage (il est peut-être vide, donc muet). */
    private void loadRemote() {
        java.nio.file.Path file = remoteFile();
        if (!java.nio.file.Files.isRegularFile(file)) {
            return;
        }
        try {
            com.google.gson.JsonObject o = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(file)).getAsJsonObject();
            YamlConfiguration y = new YamlConfiguration();
            y.loadFromString(o.get("yaml").getAsString());
            questions = new ArrayList<>(Question.load(y, "questions"));
            remoteYaml = o.get("yaml").getAsString();
            remoteEnabled = o.get("enabled").getAsBoolean();
            remoteRulesDelay = o.get("rulesDelay").getAsInt();
            remoteKnown = o.get("known").getAsBoolean();
            remoteStates.clear();
            o.getAsJsonObject("states").entrySet().forEach(e -> remoteStates.put(UUID.fromString(e.getKey()), e.getValue().getAsJsonObject()));
            told.clear();
            o.getAsJsonObject("told").entrySet().forEach(e -> told.put(UUID.fromString(e.getKey()), e.getValue().getAsString()));
        } catch (Exception e) {
            plugin.getLogger().warning("candidatures-smp.json illisible, le SMP le renverra : " + e.getMessage());
        }
    }

    private void saveRemote() {
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        o.addProperty("enabled", remoteEnabled);
        o.addProperty("rulesDelay", remoteRulesDelay);
        o.addProperty("known", remoteKnown);
        o.addProperty("yaml", remoteYaml);
        com.google.gson.JsonObject states = new com.google.gson.JsonObject();
        remoteStates.forEach((id, st) -> states.add(id.toString(), st));
        o.add("states", states);
        com.google.gson.JsonObject said = new com.google.gson.JsonObject();
        told.forEach((id, s) -> said.addProperty(id.toString(), s));
        o.add("told", said);
        try {
            java.nio.file.Path tmp = remoteFile().resolveSibling("candidatures-smp.json.tmp");
            java.nio.file.Files.createDirectories(tmp.getParent());
            java.nio.file.Files.writeString(tmp, o.toString());
            java.nio.file.Files.move(tmp, remoteFile(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            plugin.getLogger().warning("Impossible d'enregistrer candidatures-smp.json : " + e.getMessage());
        }
    }

    public void saveForm() {
        YamlConfiguration yml = new YamlConfiguration();
        yml.options().setHeader(List.of(
                "Formulaire de candidature et factions de XSMP.",
                "Tout se règle dans /xsmp -> Candidatures & factions (inutile de modifier ce fichier à la main).",
                "Types : text (réponse libre), yes_no, choice (choix multiples), rules (livre du règlement).",
                "accepted : index des réponses acceptées (vide = toutes) ; une autre réponse refuse la candidature."));
        List<Map<String, Object>> list = new ArrayList<>();
        questions.forEach(q -> list.add(q.serialize()));
        yml.set("questions", list);
        for (Faction f : factions.values()) {
            yml.createSection("factions." + f.id(), f.serialize());
        }
        try {
            yml.save(formFile);
        } catch (IOException e) {
            plugin.getLogger().warning("Impossible d'enregistrer candidatures.yml : " + e.getMessage());
        }
        if (plugin.rules() != null) {
            // Règlement modifié (menus, livre importé, éditeur web) : tout le monde devra l'accepter à nouveau
            plugin.rules().formSaved();
        }
        pushForm();
    }

    public void saveData() {
        YamlConfiguration yml = new YamlConfiguration();
        yml.options().setHeader(List.of("Candidatures des joueurs et stuff mis de côté pendant l'attente. Ne pas modifier à la main."));
        for (Application a : apps.values()) {
            a.save(yml.createSection("applications." + a.uuid()));
        }
        snapshots.forEach((id, s) -> s.save(yml.createSection("snapshots." + id)));
        try {
            yml.save(dataFile);
        } catch (IOException e) {
            plugin.getLogger().warning("Impossible d'enregistrer candidatures-data.yml : " + e.getMessage());
        }
    }

    private static UUID uuid(String s) {
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // ───────────────────────────── Accès (menus) ─────────────────────────────

    public List<Question> questions() {
        return questions;
    }

    public Question question(String id) {
        for (Question q : questions) {
            if (q.id().equals(id)) {
                return q;
            }
        }
        return null;
    }

    public List<Faction> factions() {
        return List.copyOf(factions.values());
    }

    public Faction faction(String id) {
        return id == null ? null : factions.get(id);
    }

    public Faction createFaction(String name) {
        String base = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (base.isEmpty()) {
            base = "faction";
        }
        String id = base;
        for (int i = 2; factions.containsKey(id); i++) {
            id = base + "-" + i;
        }
        Faction f = new Faction(id, name.trim(), Faction.COLORS.get(factions.size() % Faction.COLORS.size()));
        Map<String, Faction> copy = new LinkedHashMap<>(factions);
        copy.put(id, f);
        factions = copy;
        saveForm();
        return f;
    }

    public void deleteFaction(Faction f) {
        if (f.isWilderness()) {
            return;
        }
        List<UUID> members = members(f).stream().map(Application::uuid).toList();
        plugin.claims().factionDeleted(f.id());
        Map<String, Faction> copy = new LinkedHashMap<>(factions);
        copy.remove(f.id());
        factions = copy;
        for (Application a : apps.values()) {
            if (f.id().equals(a.faction())) {
                a.faction(null);
            }
        }
        if (plugin.factions() != null) {
            plugin.factions().dissolve(f.id(), members);
        }
        saveForm();
        saveData();
        plugin.ranks().refreshAll();
    }

    /** Après une modification d'une faction (nom, couleur, tag...). */
    public void factionChanged() {
        saveForm();
        plugin.ranks().refreshAll();
    }

    public List<Application> applications() {
        return new ArrayList<>(apps.values());
    }

    public Application application(UUID uuid) {
        return apps.get(uuid);
    }

    /** "#E89730", "E89730" ou un pseudo. */
    public Application find(String query) {
        String q = query.startsWith("#") ? query.substring(1) : query;
        for (Application a : apps.values()) {
            if (q.equalsIgnoreCase(a.number()) || q.equalsIgnoreCase(a.name())) {
                return a;
            }
        }
        return null;
    }

    public List<Application> pending() {
        List<Application> list = new ArrayList<>();
        for (Application a : apps.values()) {
            if (a.status() == Application.Status.PENDING) {
                list.add(a);
            }
        }
        list.sort(Comparator.comparingLong(Application::submittedAt));
        return list;
    }

    public List<Application> members(Faction f) {
        List<Application> list = new ArrayList<>();
        for (Application a : apps.values()) {
            if (a.status() == Application.Status.ACCEPTED && f.id().equals(a.faction())) {
                list.add(a);
            }
        }
        list.sort(Comparator.comparing(Application::name, String.CASE_INSENSITIVE_ORDER));
        return list;
    }

    public boolean hasSnapshot(UUID uuid) {
        return snapshots.containsKey(uuid);
    }

    public boolean isWaiting(UUID uuid) {
        return waiting.contains(uuid);
    }

    public boolean isWaiting(Player p) {
        return waiting.contains(p.getUniqueId());
    }

    public static boolean exempt(Player p) {
        return p.isOp() || p.hasPermission(Perms.ADMIN);
    }

    private boolean mustApply(Player p) {
        if (!enabled() || exempt(p)) {
            return false;
        }
        Application a = apps.get(p.getUniqueId());
        return a == null || a.status() != Application.Status.ACCEPTED;
    }

    /** Tag de faction affiché après le pseudo (null si pas de faction ou tag masqué). Utilisable hors du thread principal. */
    public Component factionTag(UUID uuid) {
        Application a = apps.get(uuid);
        if (a == null || a.status() != Application.Status.ACCEPTED) {
            return null;
        }
        Faction f = factions.get(a.faction() == null ? "" : a.faction());
        return f == null || !f.tagVisible() ? null : Text.mm(f.tag());
    }

    public Faction factionOf(UUID uuid) {
        Application a = apps.get(uuid);
        return a == null ? null : faction(a.faction());
    }

    private String uniqueNumber() {
        while (true) {
            String n = Application.newNumber(random);
            if (find(n) == null) {
                return n;
            }
        }
    }

    // ───────────────────────────── Salle d'attente ─────────────────────────────

    /** Nom par défaut du monde de la salle d'attente (dimension de l'End, vide). */
    public static final String ROOM_WORLD = "xsmp_file_attente";
    /** Loin du centre de l'End : aucun combat contre le dragon ne se déclenche. */
    private static final double ROOM_X = 4096.5;
    private static final double ROOM_Y = 100;
    private static final double ROOM_Z = 4096.5;

    /** Monde vide : rien n'est généré (ni îles, ni piliers, ni portail). */
    private static final class RoomGenerator extends fr.slipers.xsmp.util.VoidGenerator {
        @Override
        public Location getFixedSpawnLocation(World world, Random random) {
            return new Location(world, ROOM_X, ROOM_Y, ROOM_Z);
        }
    }

    /**
     * La salle d'attente, façon file d'attente de 2b2t : le vide de l'End, sans aucun bloc. Le monde n'est
     * chargé que quand quelqu'un attend (voir {@link #unloadRoomLater()}).
     */
    private World waitingWorld() {
        World w = Bukkit.getWorld(worldName());
        if (w == null) {
            w = new WorldCreator(worldName()).generator(new RoomGenerator()).environment(World.Environment.THE_END)
                    .generateStructures(false).createWorld();
            if (w != null) {
                w.setDifficulty(org.bukkit.Difficulty.PEACEFUL);
                w.setSpawnLocation(new Location(w, ROOM_X, ROOM_Y, ROOM_Z));
                w.setAutoSave(false);
            }
        }
        return w;
    }

    private Location waitingSpot() {
        World w = waitingWorld();
        return w == null ? Bukkit.getWorlds().getFirst().getSpawnLocation() : new Location(w, ROOM_X, ROOM_Y, ROOM_Z, 0, -10);
    }

    /** Fige le candidat dans le vide : il vole sur place sans pouvoir bouger, il peut seulement regarder autour. */
    private static void freeze(Player p) {
        p.setAllowFlight(true);
        p.setFlying(true);
        p.setFlySpeed(0f);
        p.setVelocity(new org.bukkit.util.Vector());
        p.setFallDistance(0);
    }

    private static void unfreeze(Player p) {
        p.setFlySpeed(0.1f);
        p.setWalkSpeed(0.2f);
        p.setFlying(false);
        p.setAllowFlight(false);
    }

    /** Décharge la salle d'attente (RAM) quand plus personne n'y est, 30 s après le départ du dernier candidat. */
    private void unloadRoomLater() {
        if (!plugin.isEnabled()) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!plugin.performance().unloadWaitingRoom()) {
                return;
            }
            World w = Bukkit.getWorld(worldName());
            if (w == null || !w.getPlayers().isEmpty()) {
                return;
            }
            for (UUID id : waiting) {
                if (Bukkit.getPlayer(id) != null) {
                    return;
                }
            }
            if (Bukkit.unloadWorld(w, false)) {
                plugin.getLogger().info("Salle d'attente vide : monde " + worldName() + " déchargé.");
            }
        }, 600L);
    }
    public void start() {
        fr.slipers.xsmp.net.Network net = plugin.network();
        if (net != null) {
            if (remote) {
                net.on("apply-form", (carrier, b) -> remoteForm(b));
                net.on("apply-state", (carrier, b) -> remoteState(b));
            } else {
                net.on("apply-submit", (carrier, b) -> Bukkit.getScheduler().runTask(plugin, () -> remoteSubmitted(b)));
                net.on("apply-ask", (carrier, b) -> Bukkit.getScheduler().runTask(plugin, () -> {
                    UUID id = UUID.fromString(b.get("player").getAsString());
                    if (b.has("form") && b.get("form").getAsBoolean()) {
                        pushForm();
                    }
                    Application app = apps.get(id);
                    if (app != null) {
                        pushState(app);
                    } else {
                        tellLobby(id, noFile(Bukkit.getOfflinePlayer(id)), null);
                    }
                }));
                Bukkit.getScheduler().runTaskLater(plugin, this::pushForm, 100L);
                // Le premier joueur qui arrive (le réseau ne répond qu'à travers lui) met le lobby à jour
                net.onChange(() -> {
                    if (lobbyLate) {
                        pushForm();
                    }
                });
            }
        }
        if (remote) {
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (mustApply(p)) {
                enterWaiting(p);
            }
        }
    }

    // ───────────────────────────── Réseau : candidature au lobby, dossiers au SMP ─────────────────────────────

    /** Le SMP a un lobby : les candidats y remplissent le formulaire, au lieu de la salle d'attente d'ici. */
    private boolean lobbyGate() {
        fr.slipers.xsmp.net.Network net = plugin.network();
        return !remote && net != null && net.active() && net.hasLobby();
    }

    /** Une fois sa candidature envoyée (ou le règlement refusé), le candidat quitte le serveur : sans lobby où attendre. */
    public boolean disconnects() {
        return !remote && !lobbyGate();
    }

    /** SMP : un message peut partir pour le lobby maintenant (sinon tout lui sera redit au prochain joueur). */
    private boolean lobbyReachable() {
        if (remote) {
            return false;
        }
        if (!lobbyGate() || Bukkit.getOnlinePlayers().isEmpty()) {
            lobbyLate = true;
            return false;
        }
        return true;
    }

    /**
     * SMP : envoie au lobby le formulaire, l'interrupteur et l'état de chacun. Avec ça, le lobby sait seul qui doit
     * candidater, même quand le SMP est vide (sans joueur, un serveur ne peut ni recevoir de question ni y répondre).
     */
    public void pushForm() {
        if (!lobbyReachable()) {
            return;
        }
        lobbyLate = false;
        YamlConfiguration yml = new YamlConfiguration();
        List<Map<String, Object>> list = new ArrayList<>();
        questions.forEach(q -> list.add(q.serialize()));
        yml.set("questions", list);
        com.google.gson.JsonObject b = new com.google.gson.JsonObject();
        b.addProperty("enabled", enabled());
        b.addProperty("rulesDelay", rulesDelay());
        b.addProperty("yaml", yml.saveToString());
        com.google.gson.JsonObject states = new com.google.gson.JsonObject();
        for (OfflinePlayer o : Bukkit.getOfflinePlayers()) {
            states.add(o.getUniqueId().toString(), noFile(o));
        }
        for (OfflinePlayer o : Bukkit.getOperators()) {
            states.add(o.getUniqueId().toString(), noFile(o));
        }
        for (Application app : apps.values()) {
            states.add(app.uuid().toString(), stateOf(app));
        }
        b.add("states", states);
        plugin.network().toServer("@lobby", "apply-form", b, true);
    }

    /**
     * Sans dossier : admin (exempté), déjà vraiment joué au SMP (peut-être un admin par ses permissions : il essaie), ou
     * nouveau. Un nouveau renvoyé au lobby n'a passé que quelques secondes ici.
     */
    private static com.google.gson.JsonObject noFile(OfflinePlayer o) {
        com.google.gson.JsonObject st = new com.google.gson.JsonObject();
        st.addProperty("status", o.isOp() ? "EXEMPT" : o.hasPlayedBefore() && o.getStatistic(org.bukkit.Statistic.PLAY_ONE_MINUTE) > 60 * 20 ? "SEEN" : "NONE");
        return st;
    }

    /**
     * SMP : donne au lobby l'état d'un joueur ; gardé par le proxy si le lobby est vide. Un message au joueur lui-même se
     * perdrait : il est encore ici quand on l'envoie, et une fois parti il n'y a peut-être plus personne pour le porter.
     * {@code why} : ce que le lobby lui dit à son arrivée.
     */
    private void tellLobby(UUID id, com.google.gson.JsonObject state, String why) {
        if (!lobbyReachable()) {
            return;
        }
        state.addProperty("player", id.toString());
        if (why != null) {
            state.addProperty("why", why);
        } else if (Bukkit.getPlayer(id) != null) {
            state.addProperty("here", true); // il est au SMP, qui le lui dit lui-même
        }
        plugin.network().toServer("@lobby", "apply-state", state, true);
    }

    /** SMP : l'état de sa candidature, pour le lobby (qui l'affiche dans Jouer). */
    private void pushState(Application app) {
        tellLobby(app.uuid(), stateOf(app), null);
    }

    private static com.google.gson.JsonObject stateOf(Application app) {
        com.google.gson.JsonObject b = new com.google.gson.JsonObject();
        b.addProperty("status", Bukkit.getOfflinePlayer(app.uuid()).isOp() ? "EXEMPT" : app.status().name());
        if (app.number() != null) {
            b.addProperty("number", app.number());
        }
        if (app.reason() != null) {
            b.addProperty("reason", app.reason());
        }
        b.addProperty("canReapply", app.canReapply(System.currentTimeMillis()));
        b.addProperty("reapplyAt", app.reapplyAt());
        if (app.stage() != null) {
            b.addProperty("stage", app.stage().label());
        }
        if (app.publicNote() != null) {
            b.addProperty("note", app.publicNote());
        }
        return b;
    }

    /** SMP : pas encore accepté, alors qu'il y a un lobby : il y retourne pour candidater (rien de son stuff ne bouge). */
    private void redirect(Player p) {
        UUID id = p.getUniqueId();
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o != p) {
                o.hidePlayer(plugin, p);
            }
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) {
                return;
            }
            if (!mustApply(p)) { // accepté entre-temps
                for (Player o : Bukkit.getOnlinePlayers()) {
                    if (!isWaiting(o)) {
                        o.showPlayer(plugin, p);
                    }
                }
                return;
            }
            Application app = apps.computeIfAbsent(id, k -> new Application(id, p.getName()));
            if (app.status() == Application.Status.PENDING) {
                // Remplie au lobby pendant que le SMP était vide : elle vient d'arriver avec lui, il en voit le suivi
                enterWaiting(p);
                return;
            }
            saveData();
            // Avant son départ, et par lui : une fois parti, le SMP peut être vide, et ne plus rien pouvoir dire
            pushForm();
            tellLobby(id, stateOf(app), "<prefix><gray>Pour rejoindre le SMP, remplis ta candidature : onglet <white>Jouer</white>, bouton <white>Candidater</white>.");
            plugin.network().connect(p, "@lobby");
        }, 10L);
        // Le lobby ne l'a pas pris : il candidate ici, en salle d'attente, au lieu de jouer sans être accepté
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && mustApply(p) && !isWaiting(p)) {
                enterWaiting(p);
            }
        }, 200L);
    }

    /** SMP : une candidature remplie au lobby. Même traitement qu'une candidature envoyée d'ici. */
    private void remoteSubmitted(com.google.gson.JsonObject b) {
        UUID id = UUID.fromString(b.get("player").getAsString());
        String name = b.get("name").getAsString();
        Application app = apps.computeIfAbsent(id, k -> new Application(id, name));
        app.name(name);
        long now = System.currentTimeMillis();
        if (app.status() == Application.Status.ACCEPTED || app.status() == Application.Status.PENDING
                || app.status() == Application.Status.REFUSED && !app.canReapply(now)) {
            pushState(app);
            return;
        }
        app.answers().clear();
        String refusal = null;
        for (com.google.gson.JsonElement e : b.getAsJsonArray("answers")) {
            com.google.gson.JsonObject o = e.getAsJsonObject();
            String q = o.get("q").getAsString();
            String a = o.has("a") && !o.get("a").isJsonNull() ? o.get("a").getAsString() : "";
            boolean bad = o.has("bad") && o.get("bad").getAsBoolean();
            app.answers().add(new Application.Answer(q, a, bad));
            if (bad && refusal == null) {
                refusal = "Réponse « " + a + " » à « " + q + " »";
            }
        }
        app.number(uniqueNumber());
        app.submittedAt(now);
        app.seen(null, 0);
        app.publicNote(null);
        app.adminNote(null);
        app.stage(Application.Stage.RECEIVED);
        app.attempts(app.attempts() + 1);
        app.draft().clear();
        if (refusal != null && autoRefuse()) {
            app.status(Application.Status.REFUSED);
            app.reason("Ta candidature ne remplit pas les conditions du serveur.");
            app.adminNote("Refus automatique : " + refusal);
            app.decided("Formulaire", now);
            int hours = autoRefuseHours();
            app.reapplyAt(hours == 0 ? 0 : now + hours * 3_600_000L);
            saveData();
            plugin.getLogger().info("Candidature #" + app.number() + " de " + name + " (lobby) refusée automatiquement (" + refusal + ").");
            pushState(app);
            return;
        }
        app.status(Application.Status.PENDING);
        if (refusal != null) {
            app.adminNote("⚠ Réponse éliminatoire : " + refusal);
        }
        saveData();
        plugin.rules().accept(id);
        plugin.getLogger().info("Nouvelle candidature #" + app.number() + " de " + name + " (remplie au lobby).");
        notifyAdmins(app);
        pushState(app);
    }

    /** Lobby : le formulaire du SMP. */
    private void remoteForm(com.google.gson.JsonObject b) {
        try {
            YamlConfiguration y = new YamlConfiguration();
            y.loadFromString(b.get("yaml").getAsString());
            List<Question> list = new ArrayList<>(Question.load(y, "questions"));
            Bukkit.getScheduler().runTask(plugin, () -> {
                questions = list;
                remoteYaml = b.get("yaml").getAsString();
                remoteEnabled = b.get("enabled").getAsBoolean();
                remoteRulesDelay = b.has("rulesDelay") ? b.get("rulesDelay").getAsInt() : -1;
                if (b.has("states")) {
                    readStates(b.getAsJsonObject("states"));
                }
                saveRemote();
                if (plugin.worldMenus() != null) {
                    Bukkit.getOnlinePlayers().forEach(plugin.worldMenus()::refreshDuels);
                }
            });
        } catch (Exception e) {
            plugin.getLogger().warning("Formulaire de candidature du SMP illisible : " + e.getMessage());
        }
    }

    /** Lobby : l'état de tout le monde au SMP. Une candidature tout juste envoyée d'ici, qu'il n'a pas encore reçue, reste. */
    private void readStates(com.google.gson.JsonObject states) {
        Map<UUID, com.google.gson.JsonObject> next = new java.util.HashMap<>();
        states.entrySet().forEach(e -> next.put(UUID.fromString(e.getKey()), e.getValue().getAsJsonObject()));
        remoteStates.forEach((id, st) -> {
            com.google.gson.JsonObject now = next.get(id);
            String status = now == null ? "NONE" : now.get("status").getAsString();
            if (st.has("sent") && !status.equals("PENDING") && !status.equals("ACCEPTED")) {
                next.put(id, st);
            }
        });
        remoteStates.keySet().retainAll(next.keySet());
        remoteStates.putAll(next);
        remoteKnown = true;
    }

    /** Lobby : l'état de la candidature d'un joueur, donné par le SMP. */
    private void remoteState(com.google.gson.JsonObject b) {
        UUID id = UUID.fromString(b.get("player").getAsString());
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (b.has("why")) {
                whys.put(id, b.remove("why").getAsString());
            }
            if (b.remove("here") != null) {
                told.put(id, b.get("status").getAsString() + "\n" + (b.has("note") ? b.get("note").getAsString() : ""));
            }
            remoteStates.put(id, b);
            saveRemote();
            Player p = Bukkit.getPlayer(id);
            if (p == null) {
                return; // pas encore arrivé, ou absent : dit à son arrivée
            }
            tell(p);
            if (plugin.worldMenus() != null) {
                plugin.worldMenus().refreshDuels(p);
            }
        });
    }

    /** Lobby : lui dit ce qui a changé pour sa candidature depuis la dernière fois, et pourquoi le SMP l'a renvoyé ici. */
    private void tell(Player p) {
        UUID id = p.getUniqueId();
        String why = whys.remove(id);
        com.google.gson.JsonObject b = remoteStates.get(id);
        if (b != null) {
            String status = b.get("status").getAsString();
            String note = b.has("note") ? b.get("note").getAsString() : "";
            String before = told.put(id, status + "\n" + note);
            String was = before == null ? null : before.substring(0, before.indexOf('\n'));
            String wasNote = before == null ? "" : before.substring(before.indexOf('\n') + 1);
            if (before == null || !status.equals(was) || !note.equals(wasNote)) {
                saveRemote();
            }
            if (why == null && !status.equals(was)) {
                switch (status) {
                    case "ACCEPTED" -> {
                        if (was == null) {
                            return; // un ancien, accepté depuis longtemps : rien de neuf
                        }
                        Text.send(p, "<prefix><" + GREEN + "><bold>Candidature acceptée !</bold></" + GREEN + "> <gray>Bienvenue : tu peux rejoindre le SMP (onglet <white>Jouer</white>).");
                        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.2f);
                    }
                    case "REFUSED" -> {
                        String r = b.has("reason") ? " : <white>" + Text.escape(b.get("reason").getAsString()) + "</white>" : ".";
                        Text.send(p, "<prefix><gold>Ta candidature a été refusée" + r);
                        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.8f, 0.8f);
                    }
                    case "PENDING" -> {
                        if (b.has("number")) {
                            Text.send(p, "<prefix><" + BLUE + ">✦</" + BLUE + "> Candidature <white>#" + b.get("number").getAsString()
                                    + "</white> reçue par le SMP. <gray>Tu seras prévenu ici dès qu'un admin aura décidé.");
                        }
                    }
                    default -> {
                    }
                }
            }
            if (!note.isEmpty() && !note.equals(wasNote)) {
                Text.send(p, "<prefix><" + BLUE + ">✦</" + BLUE + "> <white>" + Text.escape(note));
            }
        }
        if (why != null) {
            Text.send(p, why);
        }
    }

    /** Ce que le bouton du SMP affiche au lobby pour ce joueur : null = rien de spécial (« Rejoindre »). */
    public record Gate(String label, String tip, Runnable action) {
    }

    public Gate gate(Player p) {
        if (!remote || !enabled() || exempt(p)) {
            return null;
        }
        com.google.gson.JsonObject st = remoteStates.get(p.getUniqueId());
        if (st == null) {
            if (!remoteKnown) {
                return null; // le SMP n'a encore rien dit : il essaie, et le SMP le renvoie ici s'il doit candidater
            }
            st = new com.google.gson.JsonObject(); // inconnu du SMP : un nouveau
            st.addProperty("status", "NONE");
        }
        String status = st.get("status").getAsString();
        String number = st.has("number") ? " <white>#" + st.get("number").getAsString() + "</white>" : "";
        switch (status) {
            case "ACCEPTED", "EXEMPT", "SEEN" -> {
                return null;
            }
            case "PENDING" -> {
                String stage = st.has("stage") ? "\n<gray>" + Text.escape(st.get("stage").getAsString()) : "";
                return new Gate("Suivre ma candidature", "<gray>Candidature" + number + " en attente." + stage
                        + "\n<gray>Ouvre son suivi et la discussion avec l'équipe.\n<dark_gray>Tu es aussi prévenu ici dès qu'un admin a décidé.",
                        () -> plugin.network().connect(p, "@survie"));
            }
            case "REFUSED" -> {
                long at = st.has("reapplyAt") ? st.get("reapplyAt").getAsLong() : Application.NEVER;
                if (at == Application.NEVER || at > System.currentTimeMillis()) { // le délai court aussi sans nouvelles du SMP
                    String when = at == Application.NEVER ? "\n<gray>Pas de nouvelle candidature possible."
                            : "\n<gray>Nouvelle candidature possible plus tard.";
                    String reason = st.has("reason") ? "\n<white>" + Text.escape(st.get("reason").getAsString()) : "";
                    return new Gate("Candidature refusée", "<gold>Candidature refusée." + reason + when, null);
                }
            }
            default -> {
            }
        }
        return new Gate("Candidater", "<gray>Le SMP est sur candidature : remplis le formulaire\n<gray>pour le rejoindre.", () -> beginRemote(p));
    }

    /** Lobby : ouvre le formulaire de candidature. */
    public void beginRemote(Player p) {
        if (!remote || !enabled()) {
            return;
        }
        UUID id = p.getUniqueId();
        Application app = apps.computeIfAbsent(id, k -> new Application(id, p.getName()));
        app.name(p.getName());
        if (app.status() != Application.Status.DRAFT) {
            app.restart();
        }
        ApplyScreen.open(plugin, p, true, null);
    }

    /** Lobby : candidature remplie, envoyée au SMP. */
    private void remoteSubmit(Player p, Application app) {
        com.google.gson.JsonArray answers = new com.google.gson.JsonArray();
        for (Question q : questions) {
            String a = app.draft().get(q.id());
            com.google.gson.JsonObject o = new com.google.gson.JsonObject();
            o.addProperty("q", q.text());
            o.addProperty("a", a == null ? "" : a);
            o.addProperty("bad", q.refuses(a));
            answers.add(o);
        }
        com.google.gson.JsonObject b = new com.google.gson.JsonObject();
        b.addProperty("player", p.getUniqueId().toString());
        b.addProperty("name", p.getName());
        b.add("answers", answers);
        plugin.network().toServer("@survie", "apply-submit", b, true);
        app.draft().clear();
        app.status(Application.Status.PENDING);
        saveData();
        com.google.gson.JsonObject st = new com.google.gson.JsonObject();
        st.addProperty("player", p.getUniqueId().toString());
        st.addProperty("status", "PENDING");
        st.addProperty("sent", true);
        remoteStates.put(p.getUniqueId(), st);
        told.put(p.getUniqueId(), "PENDING\n");
        saveRemote();
        Screen.closeFor(p);
        Text.send(p, "<prefix><" + GREEN + ">Candidature envoyée !</" + GREEN + "> <gray>Un admin va la lire : tu seras prévenu ici dès qu'il aura décidé.");
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.4f);
        if (plugin.worldMenus() != null) {
            plugin.worldMenus().refreshDuels(p);
        }
    }

    /** Lobby : demande au SMP l'état de sa candidature (et le formulaire s'il ne l'a pas encore). */
    private void askRemote(Player p) {
        fr.slipers.xsmp.net.Network net = plugin.network();
        if (net == null || !net.active()) {
            return;
        }
        com.google.gson.JsonObject b = new com.google.gson.JsonObject();
        b.addProperty("player", p.getUniqueId().toString());
        b.addProperty("form", questions.isEmpty() || !remoteKnown);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) {
                net.toServer("@survie", "apply-ask", b, false);
            }
        }, 20L);
    }

    public void shutdown() {
        // Les joueurs en attente y restent (la prochaine version du plugin les reprend) ; on rend juste la vue
        for (UUID id : waiting) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) {
                continue;
            }
            for (Player o : Bukkit.getOnlinePlayers()) {
                o.showPlayer(plugin, p);
                p.showPlayer(plugin, o);
            }
        }
        saveData();
    }

    private void enterWaiting(Player p) {
        UUID id = p.getUniqueId();
        Application app = apps.computeIfAbsent(id, k -> new Application(id, p.getName()));
        app.name(p.getName());
        if (app.status() == Application.Status.ACCEPTED) {
            app.restart();
        }
        if (app.status() == Application.Status.REFUSED && app.canReapply(System.currentTimeMillis())) {
            app.restart();
        }
        World room = waitingWorld();
        if (!snapshots.containsKey(id)) {
            boolean inRoom = room != null && p.getWorld().equals(room);
            snapshots.put(id, Snapshot.of(p, !p.hasPlayedBefore() || inRoom));
        }
        saveData();
        waiting.add(id);
        p.closeInventory();
        p.getInventory().clear();
        p.setLevel(0);
        p.setExp(0);
        p.setFoodLevel(20);
        p.setFireTicks(0);
        for (PotionEffect e : p.getActivePotionEffects()) {
            p.removePotionEffect(e.getType());
        }
        // Spectateur figé : on ne voit pas son propre corps, rien autour, seulement le vide
        p.setGameMode(GameMode.SPECTATOR);
        p.teleport(waitingSpot());
        freeze(p);
        clearChat(p);
        // Le téléport peut remettre les capacités à zéro : on refige au tick suivant
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline() && isWaiting(p)) {
                freeze(p);
            }
        });
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o != p) {
                o.hidePlayer(plugin, p);
                p.hidePlayer(plugin, o);
            }
        }
        if (joinTitle()) {
            p.showTitle(Title.title(Text.mm("<gradient:#ffb347:#ff5e62><bold>CANDIDATURE</bold></gradient>"),
                    Text.mm("<gray>pour rejoindre <server>"),
                    Title.Times.times(Duration.ofMillis(400), Duration.ofMillis(1600), Duration.ofMillis(500))));
        }
        p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && isWaiting(p)) {
                screen(p, true);
            }
        }, 50L);
    }

    /** Vide le chat du candidat : il arrive dans le vide, sans les messages d'avant. */
    private static void clearChat(Player p) {
        for (int i = 0; i < 100; i++) {
            p.sendMessage(Component.empty());
        }
    }

    /** Sort de la salle d'attente : rend le stuff et la position, montre le joueur à tout le monde. */
    public void release(Player p, boolean welcome) {
        UUID id = p.getUniqueId();
        waiting.remove(id);
        Screen.closeFor(p);
        Snapshot snap = snapshots.remove(id);
        p.removePotionEffect(PotionEffectType.BLINDNESS);
        unfreeze(p);
        p.getInventory().clear();
        World room = Bukkit.getWorld(worldName());
        Faction faction = factionOf(id);
        Location target = snap == null ? null : snap.location();
        if (target == null || (room != null && target.getWorld().equals(room)) || snap.newPlayer()) {
            Location fs = faction == null ? null : faction.spawn();
            target = fs != null ? fs : Bukkit.getWorlds().getFirst().getSpawnLocation().add(0.5, 0, 0.5);
        }
        if (snap != null) {
            snap.restoreState(p);
        }
        GameMode mode = snap == null || snap.gameMode() == GameMode.SPECTATOR ? GameMode.SURVIVAL : snap.gameMode();
        p.setGameMode(mode == GameMode.ADVENTURE && snap != null && snap.newPlayer() ? GameMode.SURVIVAL : mode);
        p.teleport(target);
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o == p || isWaiting(o)) {
                continue;
            }
            if (plugin.vanish().canSee(o, p)) {
                o.showPlayer(plugin, p);
            }
            if (plugin.vanish().canSee(p, o)) {
                p.showPlayer(plugin, o);
            }
        }
        Application app = apps.get(id);
        if (app != null) {
            app.welcomed(true);
        }
        saveData();
        plugin.ranks().refresh(p);
        plugin.tablist().updateAll();
        if (welcome) {
            welcome(p, faction);
        }
        plugin.ritual().afterRelease(p);
        unloadRoomLater();
    }

    private void welcome(Player p, Faction faction) {
        String factionLine = faction == null ? "" : " <dark_gray>·</dark_gray> " + faction.tag();
        if (acceptedTitle()) {
            p.showTitle(Title.title(Text.mm("<gradient:#ffb347:#ff5e62><bold>BIENVENUE</bold></gradient>"),
                    Text.mm("<gray>Ta candidature est acceptée !" + factionLine),
                    Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(4), Duration.ofSeconds(1))));
        }
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1f);
        Text.send(p, LINE);
        Text.send(p, "  <gradient:#ffb347:#ff5e62><bold>✦ Bienvenue sur </bold></gradient><server>");
        Text.send(p, "  <white>Ta candidature a été <" + GREEN + "><bold>acceptée</bold></" + GREEN + "> !"
                + (faction == null ? "" : " <gray>Tu fais partie de la faction " + faction.tag() + "<gray>."));
        if (faction != null && faction.chat()) {
            Text.send(p, "  <gray>Chat de faction : commence ton message par <white>" + Text.escape(factionChatPrefix()) + "</white>.");
        }
        Text.send(p, "  <gray>Bon jeu !");
        Text.send(p, LINE);
        if (fireworks()) {
            launchFireworks(p.getLocation(), faction);
        }
        if (announceAccepted()) {
            Component msg = Text.mm("<prefix><gradient:#ffb347:#ff5e62>✦</gradient> <white><bold>" + Text.escape(p.getName())
                    + "</bold></white> <gray>rejoint l'aventure" + (faction == null ? "" : " dans la faction " + faction.tag() + "<gray>") + ". Bienvenue !");
            for (Player o : Bukkit.getOnlinePlayers()) {
                if (o != p && !isWaiting(o)) {
                    o.sendMessage(msg);
                    o.playSound(o.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.6f, 1.6f);
                }
            }
        }
    }

    private void launchFireworks(Location at, Faction faction) {
        Color main = faction == null ? Color.fromRGB(0xFFB347) : Color.fromRGB(Integer.parseInt(faction.color().substring(1), 16));
        for (int i = 0; i < 3; i++) {
            int delay = i * 8;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                Location l = at.clone().add(random.nextDouble() * 4 - 2, 1, random.nextDouble() * 4 - 2);
                if (l.getWorld() == null) {
                    return;
                }
                Firework fw = l.getWorld().spawn(l, Firework.class, f -> {
                    FireworkMeta meta = f.getFireworkMeta();
                    meta.addEffect(FireworkEffect.builder().with(FireworkEffect.Type.BALL_LARGE).withColor(main, Color.fromRGB(0xFF5E62))
                            .withFade(Color.WHITE).trail(true).flicker(true).build());
                    meta.setPower(1);
                    f.setFireworkMeta(meta);
                    f.getPersistentDataContainer().set(fireworkKey, PersistentDataType.BYTE, (byte) 1);
                });
                fw.setTicksToDetonate(20);
            }, delay);
        }
    }

    // ───────────────────────────── Écrans du candidat (menu vanilla) ─────────────────────────────

    private static String button(String label, String command, String hover) {
        return "<click:run_command:'" + command + "'><hover:show_text:'" + hover.replace("'", "’") + "'>" + label + "</hover></click>";
    }

    /** Ce que voit le candidat : le formulaire (menu vanilla), ou l'état de sa candidature. */
    public void screen(Player p, boolean greet) {
        Application app = apps.get(p.getUniqueId());
        if (app == null) {
            return;
        }
        if (app.status() == Application.Status.PENDING) {
            statusPanel(p, app);
            return;
        }
        String notice = null;
        if (app.status() == Application.Status.REFUSED) {
            // Refus avec recandidature possible : on repart d'un formulaire vide
            notice = "<gold>Ta candidature <white>#" + app.number() + "</white> a été refusée"
                    + (app.reason() == null ? "." : " : <white>" + Text.escape(app.reason()) + "</white>.") + " <gray>Tu peux en refaire une.";
            app.restart();
            saveData();
        }
        if (greet) {
            Text.send(p, "<prefix><gray>Remplis le formulaire affiché à l'écran. <dark_gray>Fermé par erreur ?</dark_gray> "
                    + button("<" + GREEN + "><bold>[Rouvrir]</bold></" + GREEN + ">", COMMAND, "<gray>Rouvrir le formulaire"));
        }
        ApplyScreen.open(plugin, p, greet, notice);
    }

    private void next(Player p) {
        ApplyScreen.open(plugin, p, false, null);
    }

    /** Nombre d'admins connectés et visibles (montré au candidat qui attend). */
    public int adminsOnline() {
        int n = 0;
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o.hasPermission(Perms.ADMIN) && !plugin.vanish().isVanished(o)) {
                n++;
            }
        }
        return n;
    }

    /** L'état de la candidature envoyée (menu vanilla), ou directement la discussion s'il a un message non lu. */
    public void statusPanel(Player p, Application app) {
        if (app.unreadByPlayer() > 0) {
            ApplyScreen.conversation(plugin, p, "<" + BLUE + ">✉ <white>Nouveau message de l'équipe : réponds-lui ci-dessous.");
        } else {
            ApplyScreen.status(plugin, p, null);
        }
    }

    // ───────────────────────────── Discussion équipe ↔ candidat ─────────────────────────────

    /** Messages du candidat d'affilée, sans réponse de l'équipe, au-delà desquels il doit attendre. */
    public static final int MAX_PLAYER_STREAK = 3;
    public static final int MESSAGE_LENGTH = 250;

    /** Messages du candidat envoyés depuis le dernier message de l'équipe. */
    public static int playerStreak(Application app) {
        int n = 0;
        List<Application.Message> list = app.messages();
        for (int i = list.size() - 1; i >= 0 && !list.get(i).staff(); i--) {
            n++;
        }
        return n;
    }

    /**
     * Un admin écrit au candidat. Connecté en salle d'attente : la discussion s'ouvre tout de suite ;
     * sinon il la verra à sa prochaine connexion. {@code attention} : passe la candidature en « plus grande attention ».
     */
    public void staffMessage(Application app, String author, String text, boolean attention) {
        String t = text.strip();
        long now = System.currentTimeMillis();
        app.messages().add(new Application.Message(true, author, t, now));
        app.staffReadAt(now);
        if (attention && app.status() == Application.Status.PENDING) {
            app.stage(Application.Stage.ATTENTION);
        }
        saveData();
        plugin.getLogger().info("Message à " + app.name() + " (#" + app.number() + ") de " + author + " : " + t);
        Player p = Bukkit.getPlayer(app.uuid());
        if (p != null && isWaiting(p) && app.status() == Application.Status.PENDING) {
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.8f, 1.6f);
            Bukkit.getScheduler().runTaskLater(plugin, () -> p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.8f, 2f), 4L);
            ApplyScreen.conversation(plugin, p, "<" + BLUE + ">✉ <white>Nouveau message de l'équipe : réponds-lui ci-dessous.");
        }
    }

    /** Le candidat répond. @return un message d'erreur, ou null si c'est envoyé */
    public String playerMessage(Player p, String text) {
        Application app = apps.get(p.getUniqueId());
        if (app == null || app.status() != Application.Status.PENDING || !isWaiting(p)) {
            return "Tu n'as pas de candidature en attente.";
        }
        String t = text == null ? "" : text.strip();
        if (t.isEmpty()) {
            return "Écris ton message avant de l'envoyer.";
        }
        if (app.messages().stream().noneMatch(Application.Message::staff)) {
            return "L'équipe ne t'a pas encore écrit.";
        }
        if (playerStreak(app) >= MAX_PLAYER_STREAK) {
            return "Attends la réponse de l'équipe avant d'envoyer un autre message.";
        }
        if (t.length() > MESSAGE_LENGTH) {
            t = t.substring(0, MESSAGE_LENGTH);
        }
        long now = System.currentTimeMillis();
        app.messages().add(new Application.Message(false, p.getName(), t, now));
        app.playerReadAt(now);
        saveData();
        plugin.getLogger().info("Réponse de " + p.getName() + " (#" + app.number() + ") : " + t);
        notifyReply(app, t);
        return null;
    }

    public void markStaffRead(Application app) {
        if (app.unreadByStaff() > 0) {
            app.staffReadAt(System.currentTimeMillis());
            saveData();
        }
    }

    public void markPlayerRead(Application app) {
        if (app.unreadByPlayer() > 0) {
            app.playerReadAt(System.currentTimeMillis());
            saveData();
        }
    }

    /** Candidatures en attente dont le joueur a répondu sans que l'équipe ait lu. */
    public List<Application> unreadReplies() {
        List<Application> list = new ArrayList<>();
        for (Application a : apps.values()) {
            if (a.status() == Application.Status.PENDING && a.unreadByStaff() > 0) {
                list.add(a);
            }
        }
        return list;
    }

    private void notifyReply(Application app, String text) {
        String preview = text.length() > 60 ? text.substring(0, 59).stripTrailing() + "…" : text;
        for (Player admin : Bukkit.getOnlinePlayers()) {
            if (!admin.hasPermission(Perms.ADMIN)) {
                continue;
            }
            Text.send(admin, "<prefix><" + PINK + ">✉ Réponse de " + Text.escape(app.name()) + "</" + PINK + "> <dark_gray>#" + app.number()
                    + "</dark_gray> <gray>« <white>" + Text.escape(preview) + "</white> » "
                    + button("<" + GREEN + "><bold>[Lire]</bold></" + GREEN + ">", "/xsmp candidatures discussion " + app.number(), "<gray>Ouvrir la discussion"));
            if (notifyTitle()) {
                admin.showTitle(Title.title(Text.mm("<" + PINK + "><bold>✉ Réponse</bold></" + PINK + ">"),
                        Text.mm("<white>" + Text.escape(app.name()) + " <gray>t'a répondu"),
                        Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofSeconds(1))));
            }
            if (notifySound()) {
                admin.playSound(admin.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.5f);
            }
        }
    }

    // ───────────────────────────── Réponses du candidat ─────────────────────────────

    /** La candidature en cours de remplissage du joueur (null s'il n'est pas en train de candidater). */
    public Application draftOf(Player p) {
        Application app = apps.get(p.getUniqueId());
        return app != null && app.status() == Application.Status.DRAFT && (isWaiting(p) || remote) ? app : null;
    }

    /** Efface les réponses et recommence le formulaire. */
    public void restartForm(Player p) {
        Application app = draftOf(p);
        if (app == null) {
            return;
        }
        app.draft().clear();
        saveData();
        ApplyScreen.open(plugin, p, false, "<gray>Réponses effacées, on recommence.");
    }

    public static List<String> wrap(String text, int width) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (line.length() > 0 && line.length() + word.length() + 1 > width) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (line.length() > 0) {
                line.append(' ');
            }
            line.append(word);
        }
        if (line.length() > 0) {
            lines.add(line.toString());
        }
        return lines;
    }

    /** Pendant la candidature, l'inventaire est figé. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player p && isWaiting(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player p && isWaiting(p)) {
            event.setCancelled(true);
        }
    }

    /** Aperçu du formulaire pour un admin : les écrans tels que les candidats les voient (rien n'est enregistré). */
    public void preview(Player admin) {
        ApplyScreen.preview(plugin, admin, null);
    }

    /** Règlement accepté (on passe à la suite) ou refusé (déconnecté, réponses effacées). */
    public void rulesAnswer(Player p, String questionId, boolean accept) {
        Application app = draftOf(p);
        Question q = question(questionId);
        if (app == null || q == null || q.type() != Question.Type.RULES) {
            return;
        }
        if (accept) {
            app.draft().put(q.id(), "Accepté");
            saveData();
            p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.4f);
            next(p);
            return;
        }
        app.restart();
        saveData();
        if (remote) {
            // Au lobby : pas d'expulsion, la candidature est simplement annulée
            Screen.closeFor(p);
            Text.send(p, "<prefix><gold>Règlement refusé : candidature annulée.</gold> <gray>Tu peux la recommencer quand tu veux (onglet Jouer).");
            return;
        }
        dismiss(p, Text.mm("<server>\n\n" + rulesKick()));
    }

    /** Envoie la candidature (ou la refuse tout de suite si une réponse l'exige). */
    public void submit(Player p) {
        Application app = draftOf(p);
        if (app == null) {
            return;
        }
        for (Question q : questions) {
            if (!app.draft().containsKey(q.id())) {
                next(p);
                return;
            }
        }
        if (remote) {
            remoteSubmit(p, app);
            return;
        }
        long now = System.currentTimeMillis();
        app.answers().clear();
        String refusal = null;
        for (Question q : questions) {
            String a = app.draft().get(q.id());
            boolean bad = q.refuses(a);
            app.answers().add(new Application.Answer(q.text(), a, bad));
            if (bad && refusal == null) {
                refusal = "Réponse « " + a + " » à « " + q.text() + " »";
            }
        }
        app.number(uniqueNumber());
        app.submittedAt(now);
        app.seen(null, 0);
        app.publicNote(null);
        app.adminNote(null);
        app.stage(Application.Stage.RECEIVED);
        app.attempts(app.attempts() + 1);
        app.draft().clear();
        if (refusal != null && autoRefuse()) {
            // Le candidat ne voit pas quelle réponse a posé problème (sinon il suffirait de la changer)
            app.status(Application.Status.REFUSED);
            app.reason("Ta candidature ne remplit pas les conditions du serveur.");
            app.adminNote("Refus automatique : " + refusal);
            app.decided("Formulaire", now);
            int hours = autoRefuseHours();
            app.reapplyAt(hours == 0 ? 0 : now + hours * 3_600_000L);
            saveData();
            plugin.getLogger().info("Candidature #" + app.number() + " de " + p.getName() + " refusée automatiquement (" + refusal + ").");
            for (Player admin : Bukkit.getOnlinePlayers()) {
                if (admin.hasPermission(Perms.ADMIN)) {
                    Text.send(admin, "<prefix><gray>Candidature <white>#" + app.number() + "</white> de <white>" + Text.escape(p.getName())
                            + "</white> refusée automatiquement <dark_gray>(" + Text.escape(refusal) + ")");
                }
            }
            dismiss(p, refusedMessage(app));
            return;
        }
        app.status(Application.Status.PENDING);
        if (refusal != null) {
            app.adminNote("⚠ Réponse éliminatoire : " + refusal);
        }
        saveData();
        // Il vient de lire et d'accepter le règlement dans le formulaire
        plugin.rules().accept(p.getUniqueId());
        plugin.getLogger().info("Nouvelle candidature #" + app.number() + " de " + p.getName() + ".");
        notifyAdmins(app);
        pushState(app);
        dismiss(p, Text.mm("<server>\n\n" + submittedKick().replace("<number>", app.number())));
    }

    // ───────────────────────────── Côté admins ─────────────────────────────

    private void notifyAdmins(Application app) {
        int n = pending().size();
        for (Player admin : Bukkit.getOnlinePlayers()) {
            if (!admin.hasPermission(Perms.ADMIN)) {
                continue;
            }
            Text.send(admin, "<prefix><" + PINK + ">✉ Nouvelle candidature</" + PINK + "> <white>" + Text.escape(app.name()) + "</white> <dark_gray>#" + app.number()
                    + "</dark_gray> " + button("<" + GREEN + "><bold>[Voir]</bold></" + GREEN + ">", "/xsmp candidatures voir " + app.number(), "<gray>Ouvrir la candidature")
                    + " <dark_gray>(" + n + " en attente)");
            if (notifyTitle()) {
                admin.showTitle(Title.title(Text.mm("<" + PINK + "><bold>✉ Candidature</bold></" + PINK + ">"),
                        Text.mm("<white>" + Text.escape(app.name()) + " <dark_gray>#" + app.number()),
                        Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofSeconds(1))));
            }
            if (notifySound()) {
                admin.playSound(admin.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.5f);
                Bukkit.getScheduler().runTaskLater(plugin, () -> admin.playSound(admin.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 2f), 4L);
            }
        }
    }

    private void remindAdmin(Player admin) {
        int n = pending().size();
        if (n == 0 || !admin.isOnline()) {
            return;
        }
        String label = n + " candidature" + (n > 1 ? "s" : "") + " en attente";
        List<Application> replies = unreadReplies();
        if (notifyTitle()) {
            admin.showTitle(Title.title(Text.mm("<" + PINK + "><bold>✉ Candidature" + (n > 1 ? "s" : "") + "</bold></" + PINK + ">"),
                    Text.mm(replies.isEmpty() ? "<white>" + n + "</white> <gray>en attente de ta décision"
                            : "<white>" + replies.size() + "</white> <gray>réponse(s) de candidat à lire"),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofSeconds(1))));
        }
        Text.send(admin, "<prefix><" + PINK + ">✉ " + label + "</" + PINK + "> " + button("<" + GREEN + "><bold>[Voir]</bold></" + GREEN + ">",
                "/xsmp candidatures", "<gray>Ouvrir les candidatures"));
        for (Application a : replies) {
            Text.send(admin, "<prefix><gray>  ✉ <white>" + Text.escape(a.name()) + "</white> <gray>t'a répondu pendant ton absence "
                    + button("<" + GREEN + "><bold>[Lire]</bold></" + GREEN + ">", "/xsmp candidatures discussion " + a.number(), "<gray>Ouvrir la discussion"));
        }
        if (notifySound()) {
            admin.playSound(admin.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.5f);
        }
    }

    /** Un admin ouvre la candidature : elle passe en « consultée » (le candidat le voit). */
    public void markSeen(Application app, Player admin) {
        if (app.status() != Application.Status.PENDING || app.seenAt() > 0) {
            return;
        }
        app.seen(admin.getName(), System.currentTimeMillis());
        if (app.stage() == Application.Stage.RECEIVED) {
            app.stage(Application.Stage.SEEN);
        }
        saveData();
        notifyCandidate(app, "Un admin vient de consulter ta candidature.");
    }

    public void setStage(Application app, Application.Stage stage) {
        app.stage(stage);
        saveData();
        notifyCandidate(app, "Ta candidature passe à l'état « " + stage.label() + " ».");
    }

    public void setPublicNote(Application app, String note) {
        app.publicNote(note == null || note.isBlank() ? null : note.trim());
        saveData();
        if (app.publicNote() != null) {
            notifyCandidate(app, "Nouveau message de l'équipe : « " + app.publicNote() + " »");
        }
    }

    private void notifyCandidate(Application app, String message) {
        pushState(app);
        Player p = Bukkit.getPlayer(app.uuid());
        if (p != null && isWaiting(p)) {
            Text.send(p, "<prefix><" + BLUE + ">✦</" + BLUE + "> <white>" + Text.escape(message));
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.8f, 1.6f);
            ApplyScreen.status(plugin, p, "<" + BLUE + ">✦ <white>" + Text.escape(message));
        }
    }

    public void accept(Application app, Faction faction, String by) {
        app.status(Application.Status.ACCEPTED);
        app.faction(faction == null ? null : faction.id());
        app.decided(by, System.currentTimeMillis());
        app.reason(null);
        app.welcomed(false);
        saveData();
        plugin.claims().mergePersonal(app.uuid(), faction);
        pushState(app);
        plugin.getLogger().info("Candidature #" + app.number() + " de " + app.name() + " acceptée par " + by
                + (faction == null ? "" : " (faction " + faction.name() + ")") + ".");
        Player p = Bukkit.getPlayer(app.uuid());
        if (p != null && isWaiting(p)) {
            release(p, true);
        } else if (p != null) {
            // Déjà en jeu (admin, candidatures coupées) : on ne touche ni à son stuff ni à sa position
            app.welcomed(true);
            saveData();
            plugin.ranks().refresh(p);
        }
    }

    /**
     * Met directement un joueur dans une faction, sans formulaire (ex. : joueurs déjà là avant les candidatures).
     * Il est compté comme accepté, sans écran de bienvenue ni retour en salle d'attente.
     */
    public Application assign(UUID uuid, String name, Faction faction, String by) {
        Application app = apps.computeIfAbsent(uuid, k -> new Application(uuid, name));
        if (app.status() != Application.Status.ACCEPTED) {
            app.status(Application.Status.ACCEPTED);
            app.decided(by, System.currentTimeMillis());
            app.reason(null);
            app.welcomed(true);
            if (app.number() == null) {
                app.number(uniqueNumber());
            }
        }
        setFaction(app, faction);
        pushState(app);
        Player p = Bukkit.getPlayer(uuid);
        if (p != null && isWaiting(p)) {
            release(p, false);
        }
        return app;
    }

    /** Change la faction d'un joueur accepté. */
    public void setFaction(Application app, Faction faction) {
        app.faction(faction == null ? null : faction.id());
        saveData();
        if (app.status() == Application.Status.ACCEPTED) {
            plugin.claims().mergePersonal(app.uuid(), faction);
        }
        Player p = Bukkit.getPlayer(app.uuid());
        if (p != null) {
            plugin.ranks().refresh(p);
            Text.send(p, "<prefix><gray>Ta faction : " + (faction == null ? "<white>aucune" : faction.tag()));
        }
    }

    /**
     * @param reapplyMillis 0 = peut recandidater tout de suite, &gt; 0 = après ce délai, {@link Application#NEVER} = jamais
     */
    public void refuse(Application app, String reason, long reapplyMillis, String by) {
        long now = System.currentTimeMillis();
        app.status(Application.Status.REFUSED);
        app.reason(reason == null || reason.isBlank() ? null : reason.trim());
        app.reapplyAt(reapplyMillis == Application.NEVER ? Application.NEVER : reapplyMillis <= 0 ? 0 : now + reapplyMillis);
        app.decided(by, now);
        saveData();
        plugin.getLogger().info("Candidature #" + app.number() + " de " + app.name() + " refusée par " + by + (app.reason() == null ? "" : " : " + app.reason()));
        pushState(app);
        Player p = Bukkit.getPlayer(app.uuid());
        // Les admins sont exemptés : on ne les expulse pas
        if (p != null && !exempt(p)) {
            dismiss(p, refusedMessage(app));
        }
    }

    /** Retire l'accès d'un joueur accepté : il devra refaire une candidature (son stuff est mis de côté). */
    public void revoke(Application app) {
        app.restart();
        app.faction(null);
        saveData();
        pushState(app);
        Player p = Bukkit.getPlayer(app.uuid());
        if (p != null && enabled() && !exempt(p)) {
            enterWaiting(p);
        }
    }

    public void delete(Application app) {
        apps.remove(app.uuid());
        saveData();
        tellLobby(app.uuid(), noFile(Bukkit.getOfflinePlayer(app.uuid())), null);
    }

    /**
     * Fait sortir un candidat : vers le lobby s'il y en a un (avec le message dans le chat), sinon déconnecté avec ce
     * message à l'écran.
     */
    public void dismiss(Player p, Component screen) {
        if (lobbyGate()) {
            // Il reste en salle d'attente (stuff mis de côté) jusqu'à son départ ; lobby injoignable : déconnecté
            String plain = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(screen).strip();
            Screen.closeFor(p);
            Application app = apps.get(p.getUniqueId());
            tellLobby(p.getUniqueId(), app == null ? noFile(p) : stateOf(app), "<prefix><gray>" + Text.escape(plain.replaceAll("\\s*\\n+\\s*", " ")));
            plugin.network().connect(p, "@lobby");
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) {
                    p.kick(screen);
                }
            }, 60L);
            return;
        }
        p.kick(screen);
    }

    public Component refusedMessage(Application app) {
        StringBuilder sb = new StringBuilder("<server>\n\n<white>Ta candidature <" + PINK + "><bold>#" + app.number() + "</bold></" + PINK + "> a été <red><bold>refusée</bold></red>.");
        if (app.reason() != null) {
            sb.append("\n\n<gray>Motif : <white>").append(Text.escape(app.reason()));
        }
        long at = app.reapplyAt();
        if (at == Application.NEVER) {
            sb.append("\n\n<dark_gray>Tu ne peux plus candidater sur ce serveur.");
        } else if (at > System.currentTimeMillis()) {
            sb.append("\n\n<gray>Tu pourras refaire une candidature dans <white>")
                    .append(Durations.formatLong(Math.max(60, (at - System.currentTimeMillis()) / 1000))).append("</white>.");
        } else {
            sb.append("\n\n<gray>Tu peux refaire une candidature en te reconnectant.");
        }
        return Text.mm(sb.toString());
    }

    // ───────────────────────────── Événements ─────────────────────────────

    @EventHandler(priority = EventPriority.HIGH)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (remote || event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED || !enabled()) {
            return;
        }
        Application app = apps.get(event.getUniqueId());
        if (app == null || app.status() != Application.Status.REFUSED || app.canReapply(System.currentTimeMillis())) {
            return;
        }
        OfflinePlayer off = Bukkit.getOfflinePlayer(event.getUniqueId());
        if (off.isOp()) {
            return;
        }
        event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, refusedMessage(app));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        UUID id = p.getUniqueId();
        if (remote) {
            askRemote(p);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) {
                    tell(p);
                }
            }, 40L);
            return;
        }
        Application app = apps.get(id);
        if (app != null) {
            app.name(p.getName());
        }
        for (UUID w : waiting) {
            Player other = Bukkit.getPlayer(w);
            if (other != null && other != p) {
                p.hidePlayer(plugin, other);
                other.hidePlayer(plugin, p);
            }
        }
        if (mustApply(p)) {
            boolean pending = app != null && app.status() == Application.Status.PENDING;
            if (lobbyGate() && !snapshots.containsKey(id) && !pending) {
                redirect(p);
            } else {
                enterWaiting(p);
            }
            return;
        }
        if (snapshots.containsKey(id)) {
            // Accepté (ou candidatures coupées, ou admin) pendant qu'il était hors ligne
            release(p, app != null && app.status() == Application.Status.ACCEPTED && !app.welcomed());
        } else if (app != null && app.status() == Application.Status.ACCEPTED && !app.welcomed()) {
            app.welcomed(true);
            saveData();
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) {
                    welcome(p, factionOf(id));
                }
            }, 20L);
        }
        if (p.hasPermission(Perms.ADMIN)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> remindAdmin(p), 60L);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoinMessage(PlayerJoinEvent event) {
        if (isWaiting(event.getPlayer())) {
            event.joinMessage(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onQuitMessage(PlayerQuitEvent event) {
        if (isWaiting(event.getPlayer())) {
            event.quitMessage(null);
        }
    }

    // ───────────────────────────── Isolement des candidats ─────────────────────────────

    /** Message de progrès envoyé à tous sauf aux candidats, et à la console (connexions et morts : voir PlayerSettings). */
    private void relay(Component message) {
        for (Player o : Text.audience()) {
            o.sendMessage(message);
        }
        Bukkit.getConsoleSender().sendMessage(message);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRelayAdvancement(PlayerAdvancementDoneEvent event) {
        Component msg = event.message();
        if (msg != null && !waiting.isEmpty()) {
            event.message(null);
            relay(msg);
        }
    }

    /** En spectateur, le menu « se téléporter à un joueur » ne doit pas sortir le candidat de la salle d'attente. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onSpectate(PlayerTeleportEvent event) {
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.SPECTATE && isWaiting(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    /** Les joueurs ne peuvent pas écrire en privé à un candidat (les admins si, pour la modération). */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPrivateMessage(PlayerCommandPreprocessEvent event) {
        Player sender = event.getPlayer();
        if (waiting.isEmpty() || isWaiting(sender) || sender.hasPermission(Perms.ADMIN)) {
            return;
        }
        String[] parts = event.getMessage().substring(1).split(" ");
        if (parts.length < 2) {
            return;
        }
        String label = parts[0].toLowerCase(Locale.ROOT);
        label = label.substring(label.indexOf(':') + 1);
        if (!Set.of("msg", "tell", "w", "whisper", "m", "t", "pm", "dm").contains(label)) {
            return;
        }
        Player target = Bukkit.getPlayerExact(parts[1]);
        if (target != null && isWaiting(target)) {
            event.setCancelled(true);
            Text.send(sender, "<prefix><red>Aucun joueur trouvé.");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        if (waiting.remove(id)) {
            unloadRoomLater();
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent event) {
        Player p = event.getPlayer();
        if (isWaiting(p)) {
            event.setCancelled(true);
            Text.send(p, "<prefix><gray>Tu ne peux pas écrire dans le chat tant que ta candidature n'est pas acceptée.");
            return;
        }
        event.viewers().removeIf(a -> a instanceof Player v && isWaiting(v));
    }

    /** Chat de faction : un message qui commence par le préfixe (« ! ») n'est vu que par la faction. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFactionChat(AsyncChatEvent event) {
        String prefix = factionChatPrefix();
        String text = Text.plain(event.message());
        if (!text.startsWith(prefix) || text.length() <= prefix.length()) {
            return;
        }
        Player p = event.getPlayer();
        Faction f = factionOf(p.getUniqueId());
        Application app = apps.get(p.getUniqueId());
        if (f == null || !f.chat() || app == null || app.status() != Application.Status.ACCEPTED) {
            return;
        }
        event.setCancelled(true);
        String body = text.substring(prefix.length()).trim();
        Component line = Text.mm("<" + f.color() + ">[⚑ " + Text.escape(f.name()) + "]</" + f.color() + "> <white>" + Text.escape(p.getName())
                + "</white> <dark_gray>»</dark_gray> <" + f.color() + ">" + Text.escape(body));
        for (Application member : members(f)) {
            Player m = Bukkit.getPlayer(member.uuid());
            if (m != null) {
                m.sendMessage(line);
            }
        }
        Bukkit.getConsoleSender().sendMessage(line);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (!isWaiting(event.getPlayer())) {
            return;
        }
        String label = event.getMessage().substring(1).split(" ")[0].toLowerCase(Locale.ROOT);
        if (label.startsWith("xsmp:")) {
            label = label.substring(5);
        }
        if (!label.equals("candidature") && !label.equals("cand") && !label.equals("apply")) {
            event.setCancelled(true);
            Text.send(event.getPlayer(), "<prefix><gray>Pendant ta candidature, seule <white>/candidature</white> est disponible.");
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMove(PlayerMoveEvent event) {
        if (!isWaiting(event.getPlayer())) {
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ()) {
            Location back = from.clone();
            back.setYaw(to.getYaw());
            back.setPitch(to.getPitch());
            event.setTo(back);
        }
    }

    /** Le candidat reste en vol sur place : il ne peut pas couper le vol (il tomberait dans le vide). */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onToggleFlight(org.bukkit.event.player.PlayerToggleFlightEvent event) {
        if (isWaiting(event.getPlayer()) && !event.isFlying()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player p && isWaiting(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFireworkDamage(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        if (damager instanceof Firework fw && fw.getPersistentDataContainer().has(fireworkKey)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFood(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player p && isWaiting(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent event) {
        if (isWaiting(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player p && isWaiting(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        if (isWaiting(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBreak(BlockBreakEvent event) {
        if (isWaiting(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlace(BlockPlaceEvent event) {
        if (isWaiting(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    /** Sans lit ni ancre, on réapparaît au point de sa faction. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent event) {
        if (event.isBedSpawn() || event.isAnchorSpawn()) {
            return;
        }
        Faction f = factionOf(event.getPlayer().getUniqueId());
        Location spawn = f == null ? null : f.spawn();
        if (spawn != null) {
            event.setRespawnLocation(spawn);
        }
    }
}
