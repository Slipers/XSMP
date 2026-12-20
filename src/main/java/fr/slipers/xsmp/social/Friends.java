package fr.slipers.xsmp.social;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.PlayerSettings.Setting;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.ThrownPotion;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Le système social : amis (demandes, liste), joueurs ignorés, réglages de chacun (connexions de ses amis, boussole,
 * carte), « paix » entre deux amis (leurs coups ne se touchent plus) et boussole d'ami (barre en haut de l'écran qui
 * indique la direction et la distance d'un ami qui l'autorise). Tout est gardé dans amis.yml.
 */
public final class Friends implements Listener {

    public static final int MAX_FRIENDS = 50;
    public static final String COLOR = "#ff6b81";
    private static final long REQUEST_DAYS = 30;

    /** Réglages sociaux de chaque joueur. */
    public enum Option {
        JOINS("connexions", true, "Connexions d'amis", "Un petit message (à toi seul) quand un de tes amis se connecte."),
        LOCATOR("localisation", true, "Moi sur leur barre", "Tes amis te voient sur leur barre de localisation (au-dessus de la barre d'XP), où que tu sois dans le même monde."),
        MAP("carte", false, "Moi sur leur carte", "Ta position apparaît sur la carte web de tes amis.");

        public final String key;
        public final boolean def;
        public final String label;
        public final String description;

        Option(String key, boolean def, String label, String description) {
            this.key = key;
            this.def = def;
            this.label = label;
            this.description = description;
        }
    }

    private static final class Data {
        String name;
        final Set<UUID> friends = new LinkedHashSet<>();
        final Set<UUID> ignored = new LinkedHashSet<>();
        final EnumMap<Option, Boolean> options = new EnumMap<>(Option.class);
        /** Qui peut le défier en duel : « tous », « amis » ou « personne » (null : tous). */
        String duels;
    }

    /** Qui peut défier ce joueur en duel (réglage valable sur tout le réseau). */
    public enum DuelSetting {
        ALL("tous", "Tout le monde"), FRIENDS("amis", "Mes amis"), NOBODY("personne", "Personne");

        public final String key;
        public final String label;

        DuelSetting(String key, String label) {
            this.key = key;
            this.label = label;
        }

        public static DuelSetting parse(String s) {
            for (DuelSetting d : values()) {
                if (d.key.equalsIgnoreCase(s)) {
                    return d;
                }
            }
            return ALL;
        }
    }

    private final XSMPPlugin plugin;
    private final File file;
    private final Map<UUID, Data> players = new HashMap<>();
    /** Demandes en attente : destinataire → (auteur → date). */
    private final Map<UUID, Map<UUID, Long>> requests = new HashMap<>();
    /** Paires d'amis en paix (« a|b », a < b). */
    private final Set<String> peace = new HashSet<>();
    private final TabHearts hearts;
    private final FriendLocator locator;
    private BukkitTask task;
    private boolean dirty;
    private int ticks;

    public Friends(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "amis.yml");
        this.hearts = new TabHearts(plugin, this);
        this.locator = new FriendLocator(plugin, this);
    }

    // ───────────────────────────── Cycle de vie ─────────────────────────────

    public void load() {
        if (!file.isFile()) {
            players.clear();
            requests.clear();
            peace.clear();
            return;
        }
        read(YamlConfiguration.loadConfiguration(file));
    }

    private void read(YamlConfiguration yml) {
        players.clear();
        requests.clear();
        peace.clear();
        ConfigurationSection js = yml.getConfigurationSection("joueurs");
        if (js != null) {
            for (String key : js.getKeys(false)) {
                UUID id = uuid(key);
                ConfigurationSection s = js.getConfigurationSection(key);
                if (id == null || s == null) {
                    continue;
                }
                Data d = new Data();
                d.name = s.getString("nom");
                d.duels = s.getString("defis");
                s.getStringList("amis").stream().map(Friends::uuid).filter(u -> u != null).forEach(d.friends::add);
                s.getStringList("ignores").stream().map(Friends::uuid).filter(u -> u != null).forEach(d.ignored::add);
                for (Option o : Option.values()) {
                    if (s.isBoolean(o.key)) {
                        d.options.put(o, s.getBoolean(o.key));
                    } else if (o == Option.LOCATOR && s.isBoolean("boussole")) {
                        d.options.put(o, s.getBoolean("boussole")); // ancien réglage (boussole d'ami, avant la 1.8.9)
                    }
                }
                players.put(id, d);
            }
        }
        ConfigurationSection rs = yml.getConfigurationSection("demandes");
        long oldest = System.currentTimeMillis() - REQUEST_DAYS * 86_400_000L;
        if (rs != null) {
            for (String to : rs.getKeys(false)) {
                ConfigurationSection s = rs.getConfigurationSection(to);
                UUID toId = uuid(to);
                if (s == null || toId == null) {
                    continue;
                }
                for (String from : s.getKeys(false)) {
                    UUID fromId = uuid(from);
                    long at = s.getLong(from);
                    if (fromId != null && at > oldest) {
                        requests.computeIfAbsent(toId, k -> new LinkedHashMap<>()).put(fromId, at);
                    }
                }
            }
        }
        peace.addAll(yml.getStringList("paix"));
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 5L, 5L);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            locator.clear(p);
        }
        save();
    }

    private void tick() {
        ticks++;
        locator.tick();
        if (ticks % 8 == 0) {
            hearts.refreshAll();
        }
        if (dirty && ticks % 4 == 0) {
            save();
        }
    }

    /** Enregistré (et recopié sur les autres serveurs du réseau) dans la seconde. */
    private void changed() {
        dirty = true;
    }

    // ───────────────────────────── Réseau : une seule liste d'amis pour le lobby et le SMP ─────────────────────────────

    /** Liste reçue du proxy (ou envoyée) : on peut désormais lui envoyer nos changements. */
    private boolean synced;

    private File mergedFlag() {
        return new File(plugin.getDataFolder(), "amis-reseau.ok");
    }

    /**
     * Arrivée sur le réseau (message « welcome » du proxy). Le premier SMP relié y verse ses amis, fusionnés avec ce
     * que le lobby aurait déjà enregistré ; ensuite chacun reprend la liste du proxy dès qu'elle a changé.
     */
    public void onWelcome(long proxyRev) {
        fr.slipers.xsmp.net.Network net = plugin.network();
        boolean smp = !plugin.isLobby();
        if (smp && !mergedFlag().isFile()) {
            if (proxyRev == 0) {
                synced = true;
                upload();
                markMerged();
            } else {
                mergeNext = true;
                net.send("friends-get", new com.google.gson.JsonObject(), null);
            }
            return;
        }
        if (proxyRev != localRev) {
            net.send("friends-get", new com.google.gson.JsonObject(), null);
        } else {
            synced = true;
        }
    }

    private boolean mergeNext;
    private long localRev = -1;

    private void markMerged() {
        try {
            java.nio.file.Files.writeString(mergedFlag().toPath(), "La liste d'amis de ce SMP a été versée au réseau.");
        } catch (IOException e) {
            plugin.getLogger().warning("amis-reseau.ok : " + e);
        }
    }

    /** Liste de tout le réseau reçue du proxy. */
    public void onRemote(long rev, String doc) {
        localRev = rev;
        if (mergeNext) {
            // Premier passage du SMP : sa liste + celle du lobby, puis renvoyée au proxy
            mergeNext = false;
            YamlConfiguration remote = new YamlConfiguration();
            try {
                remote.loadFromString(doc == null ? "" : doc);
            } catch (org.bukkit.configuration.InvalidConfigurationException e) {
                remote = new YamlConfiguration();
            }
            Map<UUID, Data> mine = new HashMap<>(players);
            Map<UUID, Map<UUID, Long>> myRequests = new HashMap<>(requests);
            Set<String> myPeace = new HashSet<>(peace);
            read(remote);
            mine.forEach((id, d) -> {
                Data into = data(id);
                if (d.name != null) {
                    into.name = d.name;
                }
                into.friends.addAll(d.friends);
                into.ignored.addAll(d.ignored);
                into.options.putAll(d.options);
                if (d.duels != null) {
                    into.duels = d.duels;
                }
            });
            myRequests.forEach((to, from) -> requests.computeIfAbsent(to, k -> new LinkedHashMap<>()).putAll(from));
            peace.addAll(myPeace);
            synced = true;
            save();
            markMerged();
            return;
        }
        if (doc == null || doc.isBlank()) {
            synced = true;
            return;
        }
        YamlConfiguration yml = new YamlConfiguration();
        try {
            yml.loadFromString(doc);
        } catch (org.bukkit.configuration.InvalidConfigurationException e) {
            plugin.getLogger().warning("Liste d'amis du réseau illisible : " + e.getMessage());
            return;
        }
        read(yml);
        synced = true;
        dirty = false;
        write(yml);
        for (Player p : Bukkit.getOnlinePlayers()) {
            hearts.refreshFor(p);
        }
    }

    public void onRemoteRev(long rev) {
        localRev = rev;
    }

    private void upload() {
        fr.slipers.xsmp.net.Network net = plugin.network();
        if (!synced || net == null || !net.active()) {
            return;
        }
        com.google.gson.JsonObject b = new com.google.gson.JsonObject();
        b.addProperty("doc", toYaml().saveToString());
        net.send("friends-put", b, null);
    }

    private void write(YamlConfiguration yml) {
        try {
            yml.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Impossible d'enregistrer amis.yml", e);
        }
    }

    public void save() {
        dirty = false;
        YamlConfiguration yml = toYaml();
        write(yml);
        upload();
    }

    private YamlConfiguration toYaml() {
        YamlConfiguration yml = new YamlConfiguration();
        for (Map.Entry<UUID, Data> e : players.entrySet()) {
            Data d = e.getValue();
            if (d.friends.isEmpty() && d.ignored.isEmpty() && d.options.isEmpty() && d.duels == null) {
                continue;
            }
            String base = "joueurs." + e.getKey();
            yml.set(base + ".nom", d.name);
            yml.set(base + ".amis", d.friends.stream().map(UUID::toString).toList());
            yml.set(base + ".ignores", d.ignored.stream().map(UUID::toString).toList());
            d.options.forEach((o, v) -> yml.set(base + "." + o.key, v));
            if (d.duels != null) {
                yml.set(base + ".defis", d.duels);
            }
        }
        requests.forEach((to, from) -> from.forEach((f, at) -> yml.set("demandes." + to + "." + f, at)));
        yml.set("paix", List.copyOf(peace));
        return yml;
    }

    private static UUID uuid(String s) {
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private Data data(UUID id) {
        return players.computeIfAbsent(id, k -> new Data());
    }

    TabHearts hearts() {
        return hearts;
    }

    // ───────────────────────────── Lecture ─────────────────────────────

    public boolean areFriends(UUID a, UUID b) {
        Data d = players.get(a);
        return d != null && d.friends.contains(b);
    }

    /** Amis d'un joueur : ceux en ligne d'abord (pour {@code viewer}), puis par nom. */
    public List<UUID> friends(Player viewer) {
        Data d = players.get(viewer.getUniqueId());
        if (d == null) {
            return List.of();
        }
        List<UUID> list = new ArrayList<>(d.friends);
        list.sort(Comparator.comparing((UUID u) -> online(viewer, u) == null).thenComparing(u -> nameOf(u).toLowerCase(Locale.ROOT)));
        return list;
    }

    public int count(UUID id) {
        Data d = players.get(id);
        return d == null ? 0 : d.friends.size();
    }

    /** Demandes reçues, des plus anciennes aux plus récentes. */
    public List<UUID> incoming(UUID id) {
        Map<UUID, Long> m = requests.get(id);
        return m == null ? List.of() : List.copyOf(m.keySet());
    }

    public boolean requested(UUID from, UUID to) {
        Map<UUID, Long> m = requests.get(to);
        return m != null && m.containsKey(from);
    }

    public boolean ignores(UUID who, UUID other) {
        Data d = players.get(who);
        return d != null && d.ignored.contains(other);
    }

    public List<UUID> ignored(UUID who) {
        Data d = players.get(who);
        return d == null ? List.of() : List.copyOf(d.ignored);
    }

    public boolean option(UUID id, Option o) {
        Data d = players.get(id);
        Boolean v = d == null ? null : d.options.get(o);
        return v == null ? o.def : v;
    }

    public boolean peace(UUID a, UUID b) {
        return peace.contains(pair(a, b));
    }

    private static String pair(UUID a, UUID b) {
        return a.compareTo(b) < 0 ? a + "|" + b : b + "|" + a;
    }

    public String nameOf(UUID id) {
        Player online = Bukkit.getPlayer(id);
        if (online != null && plugin.disguises().current(online) == null) {
            return online.getName();
        }
        Data d = players.get(id);
        if (d != null && d.name != null) {
            return d.name;
        }
        String name = Bukkit.getOfflinePlayer(id).getName();
        return name == null ? "?" : name;
    }

    /**
     * Le joueur s'il est en ligne et que {@code viewer} peut le savoir (pas en vanish, pas dans la salle d'attente,
     * pas déguisé), sinon null.
     */
    public Player online(Player viewer, UUID id) {
        Player p = Bukkit.getPlayer(id);
        if (p == null || p == viewer) {
            return p;
        }
        boolean admin = viewer.hasPermission(Perms.ADMIN);
        if (!plugin.vanish().canSee(viewer, p) || (!admin && plugin.applications().isWaiting(p)) || plugin.disguises().current(p) != null) {
            return null;
        }
        return p;
    }

    /** « en ligne », « vu il y a 3 h »… */
    public String status(Player viewer, UUID id) {
        if (online(viewer, id) != null) {
            return "<green>En ligne";
        }
        String server = elsewhere(id);
        if (server != null) {
            return "<green>En ligne <gray>(" + Text.escape(plugin.network().display(server)) + ")";
        }
        long last = Bukkit.getOfflinePlayer(id).getLastSeen();
        if (last <= 0) {
            return "<gray>Hors ligne";
        }
        return "<gray>Vu il y a " + Durations.formatLong(Math.max(60, (System.currentTimeMillis() - last) / 1000));
    }

    /** Serveur où est ce joueur s'il est connecté ailleurs sur le réseau, sinon null. */
    public String elsewhere(UUID id) {
        fr.slipers.xsmp.net.Network net = plugin.network();
        if (net == null || !net.active() || Bukkit.getPlayer(id) != null) {
            return null;
        }
        String server = net.serverOf(id);
        return server == null || server.equals(net.self()) ? null : server;
    }

    public Set<UUID> friendIds(UUID id) {
        Data d = players.get(id);
        return d == null ? Set.of() : Set.copyOf(d.friends);
    }

    /** Ce joueur peut-il apparaître sur la carte de ses amis (réglage, pas en vanish, pas déguisé) ? */
    public boolean onFriendsMaps(Player p) {
        return option(p.getUniqueId(), Option.MAP) && !plugin.vanish().isVanished(p) && plugin.disguises().current(p) == null
                && !plugin.applications().isWaiting(p);
    }

    /** Amis en ligne qui acceptent d'être vus sur la carte de {@code owner}. */
    public List<Player> onMap(UUID owner) {
        Data d = players.get(owner);
        List<Player> list = new ArrayList<>();
        if (d == null) {
            return list;
        }
        for (UUID u : d.friends) {
            Player p = Bukkit.getPlayer(u);
            if (p != null && option(u, Option.MAP) && !plugin.vanish().isVanished(p) && plugin.disguises().current(p) == null
                    && !plugin.applications().isWaiting(p)) {
                list.add(p);
            }
        }
        return list;
    }

    // ───────────────────────────── Demandes ─────────────────────────────

    /** Le joueur de ce pseudo, s'il est connu ici ou sur le réseau (connecté ou non). */
    public UUID idOfName(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online.getUniqueId();
        }
        for (Map.Entry<UUID, Data> e : players.entrySet()) {
            if (e.getValue().name != null && e.getValue().name.equalsIgnoreCase(name)) {
                return e.getKey();
            }
        }
        UUID elsewhere = plugin.network() == null ? null : plugin.network().idOf(name);
        if (elsewhere != null) {
            return elsewhere;
        }
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
        return cached == null ? null : cached.getUniqueId();
    }

    /**
     * Demande d'ami par pseudo, même à quelqu'un qui n'est connecté nulle part : il la verra à sa prochaine connexion.
     * Un pseudo jamais vu sur le réseau est vérifié auprès de Mojang (hors du fil du serveur).
     */
    public void requestByName(Player from, String name, java.util.function.Consumer<String> done) {
        UUID known = idOfName(name);
        if (known != null) {
            done.accept(request(from, Bukkit.getOfflinePlayer(known), true));
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            UUID id = null;
            String real = null;
            try {
                com.destroystokyo.paper.profile.PlayerProfile pr = Bukkit.createProfile(name);
                if (pr.complete(false) && pr.getId() != null && pr.getName() != null) {
                    id = pr.getId();
                    real = pr.getName();
                }
            } catch (RuntimeException ignored) {
                // Mojang injoignable : traité comme inconnu
            }
            UUID found = id;
            String foundName = real;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!from.isOnline()) {
                    return;
                }
                if (found == null) {
                    done.accept("Aucun joueur Minecraft ne s'appelle " + name + ".");
                    return;
                }
                data(found).name = foundName;
                done.accept(request(from, Bukkit.getOfflinePlayer(found), true));
            });
        });
    }

    /** Envoie une demande d'ami (ou accepte celle que l'autre avait envoyée). Renvoie une erreur, ou null. */
    public String request(Player from, OfflinePlayer to) {
        return request(from, to, false);
    }

    /** {@code anyone} : aussi à un joueur jamais venu (il la verra à sa première connexion). */
    public String request(Player from, OfflinePlayer to, boolean anyone) {
        UUID f = from.getUniqueId();
        UUID t = to.getUniqueId();
        String name = to.getName() != null ? to.getName() : players.containsKey(t) ? nameOf(t)
                : plugin.network() != null && plugin.network().nameOf(t) != null ? plugin.network().nameOf(t) : "?";
        if (f.equals(t)) {
            return "Tu ne peux pas être ton propre ami.";
        }
        if (!anyone && !to.isOnline() && !to.hasPlayedBefore() && !players.containsKey(t) && elsewhere(t) == null) {
            return name + " n'est jamais venu sur le serveur.";
        }
        if (areFriends(f, t)) {
            return name + " est déjà ton ami.";
        }
        if (requested(t, f)) {
            return accept(from, t);
        }
        if (requested(f, t)) {
            return "Tu as déjà envoyé une demande à " + name + ".";
        }
        if (count(f) >= MAX_FRIENDS) {
            return "Tu as déjà " + MAX_FRIENDS + " amis (le maximum).";
        }
        if (ignores(t, f)) {
            return name + " ne reçoit pas tes demandes.";
        }
        requests.computeIfAbsent(t, k -> new LinkedHashMap<>()).put(f, System.currentTimeMillis());
        data(f).name = from.getName();
        changed();
        Text.send(from, "<prefix><gray>Demande d'ami envoyée à <white>" + Text.escape(name) + "</white>.");
        Player target = to.getPlayer();
        if (target != null) {
            sendRequest(target, f);
        } else if (elsewhere(t) != null) {
            save(); // la demande arrive sur son serveur avant le message
            plugin.network().notice(t, requestLine(f));
        }
        return null;
    }

    private String requestLine(UUID from) {
        String n = Text.escape(nameOf(from));
        return "<prefix><" + COLOR + ">♥ <white>" + n + "</white> <gray>veut devenir ton ami. "
                + "<click:run_command:'/ami accepter " + n + "'><hover:show_text:'<gray>Accepter'><green>[Accepter]</green></hover></click> "
                + "<click:run_command:'/ami refuser " + n + "'><hover:show_text:'<gray>Refuser'><red>[Refuser]</red></hover></click>";
    }

    private void sendRequest(Player target, UUID from) {
        String n = Text.escape(nameOf(from));
        Text.send(target, "<prefix><" + COLOR + ">♥ <white>" + n + "</white> <gray>veut devenir ton ami. "
                + "<click:run_command:'/ami accepter " + n + "'><hover:show_text:'<gray>Accepter'><green>[Accepter]</green></hover></click> "
                + "<click:run_command:'/ami refuser " + n + "'><hover:show_text:'<gray>Refuser'><red>[Refuser]</red></hover></click>");
        target.playSound(target.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.4f);
    }

    public String accept(Player p, UUID from) {
        Map<UUID, Long> m = requests.get(p.getUniqueId());
        if (m == null || m.remove(from) == null) {
            return nameOf(from) + " ne t'a pas demandé en ami.";
        }
        if (m.isEmpty()) {
            requests.remove(p.getUniqueId());
        }
        if (count(p.getUniqueId()) >= MAX_FRIENDS) {
            changed();
            return "Tu as déjà " + MAX_FRIENDS + " amis (le maximum).";
        }
        data(p.getUniqueId()).friends.add(from);
        data(p.getUniqueId()).name = p.getName();
        data(from).friends.add(p.getUniqueId());
        Map<UUID, Long> back = requests.get(from);
        if (back != null) {
            back.remove(p.getUniqueId());
        }
        changed();
        Text.send(p, "<prefix><" + COLOR + ">♥ <gray>Toi et <white>" + Text.escape(nameOf(from)) + "</white> êtes maintenant amis.");
        Player other = Bukkit.getPlayer(from);
        if (other != null) {
            Text.send(other, "<prefix><" + COLOR + ">♥ <white>" + Text.escape(p.getName()) + "</white> <gray>a accepté ta demande d'ami.");
            other.playSound(other.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.4f, 1.6f);
            hearts.refreshPair(p, other);
        } else if (elsewhere(from) != null) {
            save();
            plugin.network().notice(from, "<prefix><" + COLOR + ">♥ <white>" + Text.escape(p.getName()) + "</white> <gray>a accepté ta demande d'ami.");
        }
        return null;
    }

    public String deny(Player p, UUID from) {
        Map<UUID, Long> m = requests.get(p.getUniqueId());
        if (m == null || m.remove(from) == null) {
            return nameOf(from) + " ne t'a pas demandé en ami.";
        }
        if (m.isEmpty()) {
            requests.remove(p.getUniqueId());
        }
        changed();
        Text.send(p, "<prefix><gray>Demande de <white>" + Text.escape(nameOf(from)) + "</white> refusée.");
        return null;
    }

    /** Retire un ami (ou annule une demande envoyée). */
    public String remove(Player p, UUID other) {
        UUID me = p.getUniqueId();
        if (!areFriends(me, other)) {
            Map<UUID, Long> m = requests.get(other);
            if (m != null && m.remove(me) != null) {
                changed();
                Text.send(p, "<prefix><gray>Demande à <white>" + Text.escape(nameOf(other)) + "</white> annulée.");
                return null;
            }
            return nameOf(other) + " n'est pas ton ami.";
        }
        data(me).friends.remove(other);
        data(other).friends.remove(me);
        peace.remove(pair(me, other));
        Player o = Bukkit.getPlayer(other);
        changed();
        Text.send(p, "<prefix><gray><white>" + Text.escape(nameOf(other)) + "</white> n'est plus ton ami.");
        if (o != null) {
            hearts.refreshPair(p, o);
        }
        return null;
    }

    // ───────────────────────────── Ignorer, paix, réglages ─────────────────────────────

    /** Ignore (ou n'ignore plus) quelqu'un : plus de messages privés ni de demandes d'ami de sa part. */
    public boolean toggleIgnore(Player p, UUID other) {
        Data d = data(p.getUniqueId());
        d.name = p.getName();
        boolean now = !d.ignored.remove(other);
        if (now) {
            d.ignored.add(other);
            Map<UUID, Long> m = requests.get(p.getUniqueId());
            if (m != null) {
                m.remove(other);
            }
        }
        changed();
        return now;
    }

    /** Paix entre deux amis : leurs coups ne se touchent plus. Renvoie le nouvel état. */
    public boolean togglePeace(Player p, UUID friend) {
        String key = pair(p.getUniqueId(), friend);
        boolean now = !peace.remove(key);
        if (now) {
            peace.add(key);
        }
        changed();
        Player o = Bukkit.getPlayer(friend);
        if (o != null) {
            Text.send(o, "<prefix><" + COLOR + ">♥ <white>" + Text.escape(p.getName()) + "</white> <gray>a "
                    + (now ? "activé" : "coupé") + " la paix entre vous : vos coups " + (now ? "ne se touchent plus." : "comptent à nouveau."));
        }
        return now;
    }

    public DuelSetting duelSetting(UUID id) {
        Data d = players.get(id);
        return d == null ? DuelSetting.ALL : DuelSetting.parse(d.duels);
    }

    public void setDuelSetting(Player p, DuelSetting value) {
        Data d = data(p.getUniqueId());
        d.name = p.getName();
        d.duels = value == DuelSetting.ALL ? null : value.key;
        changed();
    }

    /** Ce joueur accepte-t-il un défi de {@code from} (réglage, ignorés) ? */
    public boolean acceptsDuel(UUID target, UUID from) {
        if (ignores(target, from)) {
            return false;
        }
        return switch (duelSetting(target)) {
            case ALL -> true;
            case FRIENDS -> areFriends(target, from);
            case NOBODY -> false;
        };
    }

    public void setOption(Player p, Option o, boolean value) {
        Data d = data(p.getUniqueId());
        d.name = p.getName();
        d.options.put(o, value);
        changed();
    }

    // ───────────────────────────── Évènements ─────────────────────────────

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        Data d = players.get(p.getUniqueId());
        if (d != null) {
            d.name = p.getName();
        }
        // Un peu plus tard : le vanish et la salle d'attente sont en place
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) {
                return;
            }
            hearts.refreshFor(p);
            List<String> here = new ArrayList<>();
            for (UUID u : friends(p)) {
                Player f = online(p, u);
                if (f == null) {
                    continue;
                }
                here.add(f.getName());
                if (online(f, p.getUniqueId()) != null && option(u, Option.JOINS)) {
                    Text.send(f, "<" + COLOR + ">♥ <white>" + Text.escape(p.getName()) + "</white> <gray>vient de se connecter.");
                    if (plugin.settings().get(f, Setting.MENTION_SOUND)) {
                        f.playSound(f.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.4f, 1.6f);
                    }
                }
            }
            if (!here.isEmpty()) {
                Text.send(p, "<" + COLOR + ">♥ <gray>Amis en ligne : <white>" + Text.escape(String.join(", ", here)));
            }
            int pending = incoming(p.getUniqueId()).size();
            if (pending > 0) {
                Text.send(p, "<prefix><" + COLOR + ">♥ <gray>Tu as <white>" + pending + "</white> demande" + (pending > 1 ? "s" : "")
                        + " d'ami. <click:run_command:'/ami'><hover:show_text:'<gray>Ouvrir tes amis'><" + COLOR + ">[Voir]</" + COLOR + "></hover></click>");
            }
        }, 30L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        locator.forget(event.getPlayer().getUniqueId());
        hearts.forget(event.getPlayer());
    }

    /** Les repères de l'ancien monde partent (ceux du nouveau arrivent au prochain passage). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(org.bukkit.event.player.PlayerChangedWorldEvent event) {
        locator.clear(event.getPlayer());
    }

    /** Paix entre amis : coups directs et projectiles annulés. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        Player attacker = attacker(event.getDamager());
        if (attacker != null && attacker != victim && peace(attacker.getUniqueId(), victim.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    private static Player attacker(org.bukkit.entity.Entity damager) {
        if (damager instanceof Player p) {
            return p;
        }
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Player p) {
            return p;
        }
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSplash(PotionSplashEvent event) {
        ThrownPotion potion = event.getPotion();
        if (!(potion.getShooter() instanceof Player thrower) || !harmful(potion.getEffects())) {
            return;
        }
        for (LivingEntity e : event.getAffectedEntities()) {
            if (e instanceof Player victim && victim != thrower && peace(thrower.getUniqueId(), victim.getUniqueId())) {
                event.setIntensity(victim, 0);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCloud(AreaEffectCloudApplyEvent event) {
        AreaEffectCloud cloud = event.getEntity();
        ProjectileSource source = cloud.getSource();
        if (!(source instanceof Player thrower)) {
            return;
        }
        List<PotionEffect> effects = new ArrayList<>(cloud.getCustomEffects());
        if (cloud.getBasePotionType() != null) {
            effects.addAll(cloud.getBasePotionType().getPotionEffects());
        }
        if (!harmful(effects)) {
            return;
        }
        event.getAffectedEntities().removeIf(e -> e instanceof Player victim && victim != thrower
                && peace(thrower.getUniqueId(), victim.getUniqueId()));
    }

    private static boolean harmful(java.util.Collection<PotionEffect> effects) {
        for (PotionEffect e : effects) {
            if (e.getType().getEffectCategory() == org.bukkit.potion.PotionEffectType.Category.HARMFUL) {
                return true;
            }
        }
        return false;
    }
}
