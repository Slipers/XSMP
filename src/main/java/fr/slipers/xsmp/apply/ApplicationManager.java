package fr.slipers.xsmp.apply;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.inventory.Book;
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
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MenuType;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.view.AnvilView;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Candidatures (whitelist sélective) : un joueur qui n'est pas encore accepté attend dans le vide (aveugle, figé,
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
    private final NamespacedKey inputKey;
    private final Random random = new Random();

    private List<Question> questions = new ArrayList<>();
    private volatile Map<String, Faction> factions = new LinkedHashMap<>();
    private final Map<UUID, Application> apps = new ConcurrentHashMap<>();
    private final Map<UUID, Snapshot> snapshots = new ConcurrentHashMap<>();
    private final Set<UUID> waiting = ConcurrentHashMap.newKeySet();
    /** Fenêtre de saisie ouverte : joueur → question (et "suite" si on complète la réponse). */
    private final Map<UUID, Input> typing = new HashMap<>();
    /** Joueurs qui modifient une réponse depuis le récapitulatif. */
    private final Set<UUID> editing = new HashSet<>();

    private record Input(String questionId, boolean append) {
    }

    public ApplicationManager(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.formFile = new File(plugin.getDataFolder(), "candidatures.yml");
        this.dataFile = new File(plugin.getDataFolder(), "candidatures-data.yml");
        this.fireworkKey = new NamespacedKey(plugin, "welcome_firework");
        this.inputKey = new NamespacedKey(plugin, "answer_input");
    }

    // ───────────────────────────── Réglages (config.yml, section applications) ─────────────────────────────

    private FileConfiguration cfg() {
        return plugin.getConfig();
    }

    /** Actives seulement si l'interrupteur est allumé ET que le formulaire contient au moins une question. */
    public boolean enabled() {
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

    public boolean blindness() {
        return cfg().getBoolean("applications.waiting-room.blindness", true);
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

    public String worldName() {
        return cfg().getString("applications.waiting-room.world", "xsmp_candidatures");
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
        if (!value) {
            for (UUID id : new ArrayList<>(waiting)) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    release(p, false);
                    Text.send(p, "<prefix><green>Les candidatures sont désactivées : tu peux jouer !");
                }
            }
        } else {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (mustApply(p)) {
                    enterWaiting(p);
                }
            }
        }
        return true;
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
        Map<String, Faction> copy = new LinkedHashMap<>(factions);
        copy.remove(f.id());
        factions = copy;
        for (Application a : apps.values()) {
            if (f.id().equals(a.faction())) {
                a.faction(null);
            }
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

    /** Monde vide : rien n'est généré. */
    private static final class VoidGenerator extends ChunkGenerator {
        @Override
        public Location getFixedSpawnLocation(World world, Random random) {
            return new Location(world, 0.5, 65, 0.5);
        }
    }

    private World waitingWorld() {
        World w = Bukkit.getWorld(worldName());
        if (w == null) {
            w = new WorldCreator(worldName()).generator(new VoidGenerator()).environment(World.Environment.NORMAL)
                    .generateStructures(false).createWorld();
        }
        if (w != null) {
            Block floor = w.getBlockAt(0, 64, 0);
            if (floor.getType() != Material.BARRIER) {
                floor.setType(Material.BARRIER, false);
            }
        }
        return w;
    }

    private Location waitingSpot() {
        World w = waitingWorld();
        return w == null ? Bukkit.getWorlds().getFirst().getSpawnLocation() : new Location(w, 0.5, 65, 0.5, 0, 0);
    }

    public void start() {
        if (enabled()) {
            waitingWorld();
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (mustApply(p)) {
                enterWaiting(p);
            }
        }
    }

    public void shutdown() {
        for (UUID id : new ArrayList<>(typing.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.closeInventory();
            }
        }
        typing.clear();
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
        p.setGameMode(GameMode.ADVENTURE);
        p.setAllowFlight(false);
        p.teleport(waitingSpot());
        if (blindness()) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, PotionEffect.INFINITE_DURATION, 0, false, false, false));
        }
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o != p) {
                o.hidePlayer(plugin, p);
                p.hidePlayer(plugin, o);
            }
        }
        if (joinTitle()) {
            p.showTitle(Title.title(Text.mm("<gradient:#ffb347:#ff5e62><bold>REGARDE LE CHAT</bold></gradient>"),
                    Text.mm("<gray>Candidature pour rejoindre <server>"),
                    Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(5), Duration.ofSeconds(1))));
        }
        p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && isWaiting(p)) {
                screen(p, true);
            }
        }, 30L);
    }

    /** Sort de la salle d'attente : rend le stuff et la position, montre le joueur à tout le monde. */
    public void release(Player p, boolean welcome) {
        UUID id = p.getUniqueId();
        waiting.remove(id);
        editing.remove(id);
        if (typing.remove(id) != null) {
            p.closeInventory();
        }
        Snapshot snap = snapshots.remove(id);
        p.removePotionEffect(PotionEffectType.BLINDNESS);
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

    // ───────────────────────────── Écrans du candidat (chat) ─────────────────────────────

    private static String button(String label, String command, String hover) {
        return "<click:run_command:'" + command + "'><hover:show_text:'" + hover.replace("'", "’") + "'>" + label + "</hover></click>";
    }

    /** Ce que voit le candidat : le formulaire, ou l'état de sa candidature. */
    public void screen(Player p, boolean greet) {
        Application app = apps.get(p.getUniqueId());
        if (app == null) {
            return;
        }
        if (app.status() == Application.Status.PENDING) {
            statusPanel(p, app);
            return;
        }
        if (app.status() == Application.Status.REFUSED) {
            // Refus avec recandidature possible : on repart d'un formulaire vide
            Text.send(p, "<prefix><gray>Ta candidature <white>#" + app.number() + "</white> a été refusée"
                    + (app.reason() == null ? "." : " : <white>" + Text.escape(app.reason())) + "<gray>. Tu peux en refaire une.");
            app.restart();
            saveData();
        }
        if (greet) {
            Text.send(p, LINE);
            Text.send(p, "  <gradient:#ffb347:#ff5e62><bold>✦ Bienvenue " + Text.escape(p.getName()) + " !</bold></gradient> <dark_gray>·</dark_gray> <server>");
            Text.send(p, "  <gray>" + welcomeText());
            int n = questions.size();
            Text.send(p, "  <gray>" + (n == 0 ? "Aucune question pour l'instant." : n + " question" + (n > 1 ? "s" : "") + " · tes réponses ne sont vues que par les admins."));
            Text.send(p, LINE);
        }
        next(p, app);
    }

    private void next(Player p, Application app) {
        for (Question q : questions) {
            if (!app.draft().containsKey(q.id())) {
                showQuestion(p, q);
                return;
            }
        }
        recap(p, app);
    }

    private void showQuestion(Player p, Question q) {
        Application app = apps.get(p.getUniqueId());
        int index = questions.indexOf(q) + 1;
        String current = app == null ? null : app.draft().get(q.id());
        Text.send(p, "");
        Text.send(p, " <dark_gray>▍</dark_gray> <" + PINK + "><bold>Question " + index + "/" + questions.size() + "</bold></" + PINK + "> <dark_gray>· " + q.type().label());
        Text.send(p, "   <white>" + Text.escape(q.text()));
        StringBuilder buttons = new StringBuilder("   ");
        switch (q.type()) {
            case TEXT -> {
                buttons.append(button("<" + GREEN + "><bold>[✎ Réponse]</bold></" + GREEN + ">", COMMAND + " repondre " + q.id(),
                        "<gray>Ouvre une fenêtre pour écrire ta réponse"));
                buttons.append(" <dark_gray>(").append(q.minLength() > 1 ? q.minLength() + " à " : "jusqu'à ").append(q.maxLength()).append(" caractères)");
            }
            case YES_NO -> {
                buttons.append(button("<green><bold>[✔ Oui]</bold></green>", COMMAND + " choix " + q.id() + " 0", "<gray>Répondre <green>Oui"));
                buttons.append("   ");
                buttons.append(button("<red><bold>[✖ Non]</bold></red>", COMMAND + " choix " + q.id() + " 1", "<gray>Répondre <red>Non"));
            }
            case CHOICE -> {
                List<String> options = q.options();
                for (int i = 0; i < options.size(); i++) {
                    if (i > 0) {
                        buttons.append("  ");
                    }
                    buttons.append(button("<" + BLUE + ">[" + Question.letter(i) + " · " + Text.escape(options.get(i)) + "]</" + BLUE + ">",
                            COMMAND + " choix " + q.id() + " " + i, "<gray>Répondre : <white>" + Text.escape(options.get(i))));
                }
            }
            case RULES -> buttons.append(button("<gold><bold>[☰ Lire le règlement]</bold></gold>", COMMAND + " reglement " + q.id(),
                    "<gray>Ouvre le livre du règlement.<newline><gray>J'accepte / Je refuse à la dernière page."));
        }
        Text.send(p, buttons.toString());
        if (current != null) {
            Text.send(p, "   <dark_gray>Réponse actuelle : <gray>" + Text.escape(current));
        }
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.8f, 1.4f);
    }

    private void recap(Player p, Application app) {
        Text.send(p, "");
        Text.send(p, LINE);
        Text.send(p, "  <" + PINK + "><bold>☰ Récapitulatif de ta candidature</bold></" + PINK + ">");
        boolean refused = false;
        for (int i = 0; i < questions.size(); i++) {
            Question q = questions.get(i);
            String a = app.draft().get(q.id());
            boolean bad = q.refuses(a);
            refused |= bad;
            Text.send(p, "  <dark_gray>" + (i + 1) + ".</dark_gray> <gray>" + Text.escape(q.text()));
            Text.send(p, "     <dark_gray>»</dark_gray> " + (bad ? "<red>" : "<white>") + Text.escape(a == null ? "—" : a) + "  "
                    + button("<" + BLUE + ">[Modifier]</" + BLUE + ">", COMMAND + " modifier " + q.id(), "<gray>Changer cette réponse"));
        }
        if (refused) {
            Text.send(p, "  <red>⚠ Une de tes réponses (en rouge) entraîne un refus automatique.");
        }
        Text.send(p, "");
        Text.send(p, "  " + button("<" + GREEN + "><bold>[✔ Envoyer ma candidature]</bold></" + GREEN + ">", COMMAND + " envoyer",
                "<gray>Les admins seront prévenus.<newline><gray>Tu seras déconnecté en attendant leur réponse.")
                + "   " + button("<red>[↺ Tout recommencer]</red>", COMMAND + " recommencer", "<gray>Efface toutes tes réponses"));
        Text.send(p, LINE);
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f, 1.2f);
    }

    private int adminsOnline() {
        int n = 0;
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o.hasPermission(Perms.ADMIN) && !plugin.vanish().isVanished(o)) {
                n++;
            }
        }
        return n;
    }

    private static String ago(long at) {
        long s = Math.max(0, (System.currentTimeMillis() - at) / 1000);
        return s < 60 ? "à l'instant" : "il y a " + Durations.formatLong(s / 60 * 60);
    }

    public void statusPanel(Player p, Application app) {
        List<Application> queue = pending();
        int before = Math.max(0, queue.indexOf(app));
        int admins = adminsOnline();
        Application.Stage st = app.stage();
        Text.send(p, LINE);
        Text.send(p, "  <server> <dark_gray>·</dark_gray> <white>Candidature <" + PINK + "><bold>#" + app.number() + "</bold></" + PINK + ">");
        Text.send(p, "  <gray>État : <" + st.color() + ">● " + st.label());
        if (app.seenAt() > 0) {
            Text.send(p, "  <gray>Consultée par un admin <white>" + ago(app.seenAt()));
        } else {
            Text.send(p, "  <gray>Pas encore consultée par un admin.");
        }
        Text.send(p, "  <gray>Envoyée <white>" + ago(app.submittedAt()) + "</white>"
                + (before == 0 ? " <dark_gray>· <gray>la prochaine à être traitée" : " <dark_gray>· <white>" + before + "</white> <gray>avant la tienne"));
        Text.send(p, "  <gray>Admins connectés : " + (admins == 0 ? "<red>aucun pour l'instant" : "<green>" + admins));
        if (app.publicNote() != null) {
            Text.send(p, "  <gray>Message de l'équipe : <white>« " + Text.escape(app.publicNote()) + " »");
        }
        Text.send(p, "");
        Text.send(p, "  " + button("<" + BLUE + ">[⟳ Actualiser]</" + BLUE + ">", COMMAND, "<gray>Revoir l'état de ta candidature")
                + "  " + button("<gray>[☰ Mes réponses]</gray>", COMMAND + " reponses", "<gray>Revoir ce que tu as répondu")
                + "  " + button("<red>[✖ Quitter]</red>", COMMAND + " quitter", "<gray>Te déconnecter en attendant"));
        Text.send(p, LINE);
    }

    public void showAnswers(Player p, Application app) {
        Text.send(p, "<" + PINK + "><bold>☰ Tes réponses</bold></" + PINK + "> <dark_gray>#" + app.number());
        for (Application.Answer a : app.answers()) {
            Text.send(p, " <dark_gray>•</dark_gray> <gray>" + Text.escape(a.question()) + " <dark_gray>»</dark_gray> <white>" + Text.escape(a.answer()));
        }
    }

    // ───────────────────────────── Réponses du candidat (/candidature ...) ─────────────────────────────

    private Application draftOf(Player p) {
        Application app = apps.get(p.getUniqueId());
        return app != null && app.status() == Application.Status.DRAFT && isWaiting(p) ? app : null;
    }

    private void afterAnswer(Player p, Application app) {
        saveData();
        if (editing.remove(p.getUniqueId())) {
            recap(p, app);
        } else {
            next(p, app);
        }
    }

    public void choose(Player p, String questionId, int index) {
        Application app = draftOf(p);
        Question q = question(questionId);
        if (app == null || q == null || (q.type() != Question.Type.YES_NO && q.type() != Question.Type.CHOICE)) {
            return;
        }
        List<String> options = q.options();
        if (index < 0 || index >= options.size()) {
            return;
        }
        app.draft().put(q.id(), options.get(index));
        Text.send(p, "   <" + GREEN + ">✔</" + GREEN + "> <gray>Réponse : <white>" + Text.escape(options.get(index)));
        if (!q.acceptable(index)) {
            Text.send(p, "   <red>⚠ Avec cette réponse, ta candidature sera refusée automatiquement.</red> "
                    + button("<" + BLUE + ">[Changer]</" + BLUE + ">", COMMAND + " modifier " + q.id(), "<gray>Choisir une autre réponse"));
        }
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
        afterAnswer(p, app);
    }

    public void edit(Player p, String questionId) {
        Application app = draftOf(p);
        Question q = question(questionId);
        if (app == null || q == null) {
            return;
        }
        editing.add(p.getUniqueId());
        showQuestion(p, q);
    }

    public void restartForm(Player p) {
        Application app = draftOf(p);
        if (app == null) {
            return;
        }
        app.draft().clear();
        editing.remove(p.getUniqueId());
        saveData();
        Text.send(p, "<prefix><gray>Réponses effacées, on recommence.");
        next(p, app);
    }

    /** Ouvre la fenêtre de saisie (une enclume, sans le dire) pour une réponse libre. */
    public void openInput(Player p, String questionId, boolean append) {
        Application app = draftOf(p);
        Question q = question(questionId);
        if (app == null || q == null || q.type() != Question.Type.TEXT) {
            return;
        }
        String current = app.draft().get(q.id());
        AnvilView view = MenuType.ANVIL.builder()
                .title(Text.mm("Question " + (questions.indexOf(q) + 1) + "/" + questions.size() + (append ? " · suite" : "")))
                .location(p.getLocation())
                .checkReachable(false)
                .build(p);
        typing.put(p.getUniqueId(), new Input(q.id(), append));
        p.openInventory(view);
        ItemStack paper = ItemStack.of(Material.PAPER);
        String initial = !append && current != null && current.length() <= Question.INPUT_LIMIT ? current : " ";
        paper.editMeta(meta -> {
            meta.customName(Component.text(initial));
            List<Component> lore = new ArrayList<>();
            for (String line : wrap(q.text(), 36)) {
                lore.add(Text.noItalic(Text.mm("<white>" + Text.escape(line))));
            }
            lore.add(Component.empty());
            lore.add(Text.noItalic(Text.mm("<gray>Écris ta réponse en haut,")));
            lore.add(Text.noItalic(Text.mm("<gray>puis clique sur le papier à droite.")));
            meta.lore(lore);
            meta.getPersistentDataContainer().set(inputKey, PersistentDataType.BYTE, (byte) 1);
        });
        view.getTopInventory().setFirstItem(paper);
        view.setRepairCost(0);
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

    @EventHandler
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        if (!(event.getView().getPlayer() instanceof Player p) || !typing.containsKey(p.getUniqueId())) {
            return;
        }
        String text = event.getView().getRenameText();
        ItemStack result = ItemStack.of(Material.PAPER);
        result.editMeta(meta -> {
            meta.customName(Text.noItalic(Text.mm("<" + GREEN + "><bold>✔ Valider")));
            meta.lore(List.of(Text.noItalic(Text.mm("<gray>« <white>" + Text.escape(text == null ? "" : text.trim()) + "</white> »")),
                    Text.noItalic(Text.mm("<yellow>▸ Clic pour envoyer cette réponse"))));
        });
        event.setResult(result);
        event.getView().setRepairCost(0);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInputClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player p)) {
            return;
        }
        if (isWaiting(p)) {
            event.setCancelled(true);
        }
        Input input = typing.get(p.getUniqueId());
        if (input == null || !(event.getView() instanceof AnvilView view)) {
            return;
        }
        event.setCancelled(true);
        if (event.getRawSlot() != 2) {
            return;
        }
        String text = view.getRenameText() == null ? "" : view.getRenameText().trim();
        typing.remove(p.getUniqueId());
        view.getTopInventory().clear();
        Bukkit.getScheduler().runTask(plugin, () -> {
            p.closeInventory();
            submitText(p, input, text);
        });
    }

    @EventHandler
    public void onInputDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player p && (typing.containsKey(p.getUniqueId()) || isWaiting(p))) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInputClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player p)) {
            return;
        }
        if (event.getView() instanceof AnvilView view && view.getTopInventory().getFirstItem() != null) {
            ItemStack first = view.getTopInventory().getFirstItem();
            if (first != null && first.getPersistentDataContainer().has(inputKey)) {
                view.getTopInventory().clear();
            }
        }
        Input input = typing.remove(p.getUniqueId());
        if (input != null) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                cleanInputs(p);
                Question q = question(input.questionId());
                if (q != null && isWaiting(p)) {
                    Text.send(p, "   <dark_gray>Fenêtre fermée sans répondre.</dark_gray> "
                            + button("<" + GREEN + ">[✎ Réponse]</" + GREEN + ">", COMMAND + " repondre " + q.id(), "<gray>Rouvrir la fenêtre de saisie"));
                }
            });
        }
    }

    private void cleanInputs(Player p) {
        for (ItemStack item : p.getInventory().getContents()) {
            if (item != null && item.getPersistentDataContainer().has(inputKey)) {
                p.getInventory().remove(item);
            }
        }
    }

    private void submitText(Player p, Input input, String text) {
        cleanInputs(p);
        Application app = draftOf(p);
        Question q = question(input.questionId());
        if (app == null || q == null) {
            return;
        }
        String previous = app.draft().get(q.id());
        String value = input.append() && previous != null ? (previous + " " + text).trim() : text;
        if (value.length() > q.maxLength()) {
            value = value.substring(0, q.maxLength());
        }
        if (value.length() < Math.max(1, q.minLength())) {
            Text.send(p, "   <red>✖ Réponse trop courte</red> <gray>(au moins " + Math.max(1, q.minLength()) + " caractères).");
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.8f);
            showQuestion(p, q);
            return;
        }
        app.draft().put(q.id(), value);
        Text.send(p, "   <" + GREEN + ">✔</" + GREEN + "> <gray>Réponse : <white>« " + Text.escape(value) + " »");
        if (value.length() + 2 < q.maxLength() && q.maxLength() > Question.INPUT_LIMIT) {
            Text.send(p, "   " + button("<" + BLUE + ">[+ Continuer ma réponse]</" + BLUE + ">", COMMAND + " suite " + q.id(),
                    "<gray>Ajouter une suite (jusqu'à " + q.maxLength() + " caractères au total)"));
        }
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.4f);
        afterAnswer(p, app);
    }

    /** Ouvre le livre du règlement : J'accepte / Je refuse à la dernière page. */
    public void openRules(Player p, String questionId) {
        Application app = draftOf(p);
        Question q = question(questionId);
        if (app == null || q == null || q.type() != Question.Type.RULES) {
            return;
        }
        p.openBook(rulesBook(q));
    }

    /** Livre du règlement d'une question RULES (page finale J'accepte / Je refuse comprise). */
    public Book rulesBook(Question q) {
        List<Component> pages = new ArrayList<>();
        for (String page : q.pages()) {
            pages.add(Text.mm(page.replace("\\n", "\n")));
        }
        pages.add(Text.mm("<bold>Fin du règlement</bold>\n\n<dark_gray>As-tu bien tout lu ?</dark_gray>\n\n\n"
                + "<click:run_command:'" + COMMAND + " reglement " + q.id() + " accepter'><dark_green><bold>  [✔ J'accepte]</bold></dark_green></click>\n\n"
                + "<click:run_command:'" + COMMAND + " reglement " + q.id() + " refuser'><dark_red><bold>  [✖ Je refuse]</bold></dark_red></click>"));
        return Book.book(Text.mm("Règlement"), Text.mm("<server>"), pages);
    }

    /** Aperçu du formulaire pour un admin : les questions telles que les candidats les voient. */
    public void preview(Player admin) {
        Text.send(admin, LINE);
        Text.send(admin, "  <gradient:#ffb347:#ff5e62><bold>✦ Aperçu du formulaire</bold></gradient> <dark_gray>· ce que voient les candidats");
        Text.send(admin, "  <gray>" + welcomeText());
        Text.send(admin, LINE);
        for (Question q : questions) {
            showQuestion(admin, q);
        }
        if (questions.isEmpty()) {
            Text.send(admin, "  <red>Aucune question : les candidats pourront envoyer leur candidature directement.");
        }
    }

    public void rulesAnswer(Player p, String questionId, boolean accept) {
        Application app = draftOf(p);
        Question q = question(questionId);
        if (app == null || q == null || q.type() != Question.Type.RULES) {
            return;
        }
        if (accept) {
            app.draft().put(q.id(), "Accepté");
            Text.send(p, "   <" + GREEN + ">✔</" + GREEN + "> <gray>Règlement accepté.");
            p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.4f);
            afterAnswer(p, app);
            return;
        }
        app.restart();
        editing.remove(p.getUniqueId());
        saveData();
        p.kick(Text.mm("<server>\n\n" + rulesKick()));
    }

    /** Envoie la candidature (ou la refuse tout de suite si une réponse l'exige). */
    public void submit(Player p) {
        Application app = draftOf(p);
        if (app == null) {
            return;
        }
        for (Question q : questions) {
            if (!app.draft().containsKey(q.id())) {
                next(p, app);
                return;
            }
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
        editing.remove(p.getUniqueId());
        if (refusal != null) {
            app.status(Application.Status.REFUSED);
            app.reason("Refus automatique : " + refusal);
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
            p.kick(refusedMessage(app));
            return;
        }
        app.status(Application.Status.PENDING);
        saveData();
        plugin.getLogger().info("Nouvelle candidature #" + app.number() + " de " + p.getName() + ".");
        notifyAdmins(app);
        p.kick(Text.mm("<server>\n\n" + submittedKick().replace("<number>", app.number())));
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
        if (notifyTitle()) {
            admin.showTitle(Title.title(Text.mm("<" + PINK + "><bold>✉ Candidature" + (n > 1 ? "s" : "") + "</bold></" + PINK + ">"),
                    Text.mm("<white>" + n + "</white> <gray>en attente de ta décision"),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofSeconds(1))));
        }
        Text.send(admin, "<prefix><" + PINK + ">✉ " + label + "</" + PINK + "> " + button("<" + GREEN + "><bold>[Voir]</bold></" + GREEN + ">",
                "/xsmp candidatures", "<gray>Ouvrir les candidatures"));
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
        Player p = Bukkit.getPlayer(app.uuid());
        if (p != null && isWaiting(p)) {
            Text.send(p, "<prefix><" + BLUE + ">✦</" + BLUE + "> <white>" + Text.escape(message));
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.8f, 1.6f);
            statusPanel(p, app);
        }
    }

    public void accept(Application app, Faction faction, String by) {
        app.status(Application.Status.ACCEPTED);
        app.faction(faction == null ? null : faction.id());
        app.decided(by, System.currentTimeMillis());
        app.reason(null);
        app.welcomed(false);
        saveData();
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

    /** Change la faction d'un joueur accepté. */
    public void setFaction(Application app, Faction faction) {
        app.faction(faction == null ? null : faction.id());
        saveData();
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
        Player p = Bukkit.getPlayer(app.uuid());
        // Les admins sont exemptés : on ne les expulse pas
        if (p != null && !exempt(p)) {
            p.kick(refusedMessage(app));
        }
    }

    /** Retire l'accès d'un joueur accepté : il devra refaire une candidature (son stuff est mis de côté). */
    public void revoke(Application app) {
        app.restart();
        app.faction(null);
        saveData();
        Player p = Bukkit.getPlayer(app.uuid());
        if (p != null && enabled() && !exempt(p)) {
            enterWaiting(p);
        }
    }

    public void delete(Application app) {
        apps.remove(app.uuid());
        saveData();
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
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED || !enabled()) {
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
            enterWaiting(p);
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

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        waiting.remove(id);
        typing.remove(id);
        editing.remove(id);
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
