package fr.slipers.xsmp.social;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.PlayerSettings.Setting;
import fr.slipers.xsmp.util.BossBars;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.bossbar.BossBar;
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
    private static final String[] ARROWS = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};

    /** Réglages sociaux de chaque joueur. */
    public enum Option {
        JOINS("connexions", true, "Connexions d'amis", "Un petit message (à toi seul) quand un de tes amis se connecte."),
        COMPASS("boussole", false, "Boussole sur moi", "Tes amis peuvent te suivre avec la boussole d'ami (direction et distance)."),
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
    }

    private final XSMPPlugin plugin;
    private final File file;
    private final Map<UUID, Data> players = new HashMap<>();
    /** Demandes en attente : destinataire → (auteur → date). */
    private final Map<UUID, Map<UUID, Long>> requests = new HashMap<>();
    /** Paires d'amis en paix (« a|b », a < b). */
    private final Set<String> peace = new HashSet<>();
    /** Boussole : qui suit qui. */
    private final Map<UUID, UUID> following = new HashMap<>();
    private final Map<UUID, BossBar> compassBars = new HashMap<>();
    /** Demandes de boussole faites à un ami qui ne l'autorise pas encore : ami → ceux qui veulent le suivre. */
    private final Map<UUID, Set<UUID>> compassAsks = new HashMap<>();
    private final TabHearts hearts;
    private BukkitTask task;
    private boolean dirty;
    private int ticks;

    public Friends(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "amis.yml");
        this.hearts = new TabHearts(plugin, this);
    }

    // ───────────────────────────── Cycle de vie ─────────────────────────────

    public void load() {
        players.clear();
        requests.clear();
        peace.clear();
        if (!file.isFile()) {
            return;
        }
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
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
                s.getStringList("amis").stream().map(Friends::uuid).filter(u -> u != null).forEach(d.friends::add);
                s.getStringList("ignores").stream().map(Friends::uuid).filter(u -> u != null).forEach(d.ignored::add);
                for (Option o : Option.values()) {
                    if (s.isBoolean(o.key)) {
                        d.options.put(o, s.getBoolean(o.key));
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
        for (UUID id : List.copyOf(following.keySet())) {
            Player p = Bukkit.getPlayer(id);
            BossBar bar = compassBars.remove(id);
            if (p != null && bar != null) {
                BossBars.hide(p, bar);
            }
        }
        following.clear();
        save();
    }

    private void tick() {
        ticks++;
        tickCompass();
        if (ticks % 8 == 0) {
            hearts.refreshAll();
        }
        if (dirty && ticks % 4 == 0) {
            save();
        }
    }

    private void changed() {
        dirty = true;
    }

    public void save() {
        dirty = false;
        YamlConfiguration yml = new YamlConfiguration();
        for (Map.Entry<UUID, Data> e : players.entrySet()) {
            Data d = e.getValue();
            if (d.friends.isEmpty() && d.ignored.isEmpty() && d.options.isEmpty()) {
                continue;
            }
            String base = "joueurs." + e.getKey();
            yml.set(base + ".nom", d.name);
            yml.set(base + ".amis", d.friends.stream().map(UUID::toString).toList());
            yml.set(base + ".ignores", d.ignored.stream().map(UUID::toString).toList());
            d.options.forEach((o, v) -> yml.set(base + "." + o.key, v));
        }
        requests.forEach((to, from) -> from.forEach((f, at) -> yml.set("demandes." + to + "." + f, at)));
        yml.set("paix", List.copyOf(peace));
        try {
            yml.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Impossible d'enregistrer amis.yml", e);
        }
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
        long last = Bukkit.getOfflinePlayer(id).getLastSeen();
        if (last <= 0) {
            return "<gray>Hors ligne";
        }
        return "<gray>Vu il y a " + Durations.formatLong(Math.max(60, (System.currentTimeMillis() - last) / 1000));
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

    /** Envoie une demande d'ami (ou accepte celle que l'autre avait envoyée). Renvoie une erreur, ou null. */
    public String request(Player from, OfflinePlayer to) {
        UUID f = from.getUniqueId();
        UUID t = to.getUniqueId();
        String name = to.getName() == null ? "?" : to.getName();
        if (f.equals(t)) {
            return "Tu ne peux pas être ton propre ami.";
        }
        if (!to.isOnline() && !to.hasPlayedBefore()) {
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
        }
        return null;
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
        if (other.equals(following.get(me))) {
            stopFollowing(p, false);
        }
        Player o = Bukkit.getPlayer(other);
        if (o != null && me.equals(following.get(other))) {
            stopFollowing(o, false);
        }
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

    public void setOption(Player p, Option o, boolean value) {
        Data d = data(p.getUniqueId());
        d.name = p.getName();
        d.options.put(o, value);
        changed();
        if (o == Option.COMPASS) {
            if (value) {
                Set<UUID> asks = compassAsks.remove(p.getUniqueId());
                if (asks != null) {
                    for (UUID u : asks) {
                        Player asker = Bukkit.getPlayer(u);
                        if (asker != null && areFriends(u, p.getUniqueId())) {
                            follow(asker, p.getUniqueId());
                        }
                    }
                }
            } else {
                for (Map.Entry<UUID, UUID> e : List.copyOf(following.entrySet())) {
                    Player tracker = Bukkit.getPlayer(e.getKey());
                    if (e.getValue().equals(p.getUniqueId()) && tracker != null) {
                        stopFollowing(tracker, false);
                        Text.send(tracker, "<prefix><gray><white>" + Text.escape(p.getName()) + "</white> a coupé la boussole d'ami.");
                    }
                }
            }
        }
    }

    // ───────────────────────────── Boussole ─────────────────────────────

    public UUID following(Player p) {
        return following.get(p.getUniqueId());
    }

    /** Suit un ami avec la boussole (s'il l'autorise, sinon on le lui demande). Renvoie une erreur, ou null. */
    public String follow(Player p, UUID friend) {
        if (!areFriends(p.getUniqueId(), friend)) {
            return nameOf(friend) + " n'est pas ton ami.";
        }
        if (!option(friend, Option.COMPASS)) {
            compassAsks.computeIfAbsent(friend, k -> new LinkedHashSet<>()).add(p.getUniqueId());
            Player o = online(p, friend);
            if (o != null) {
                Text.send(o, "<prefix><" + COLOR + ">♥ <white>" + Text.escape(p.getName()) + "</white> <gray>aimerait te suivre avec la boussole d'ami. "
                        + "<click:run_command:'/ami boussole autoriser'><hover:show_text:'<gray>Tes amis pourront voir ta direction et ta distance'>"
                        + "<green>[Autoriser]</green></hover></click>");
            }
            return nameOf(friend) + " n'autorise pas encore la boussole : " + (o != null ? "je le lui ai demandé." : "demande-le-lui quand il sera là.");
        }
        following.put(p.getUniqueId(), friend);
        BossBar bar = compassBars.computeIfAbsent(p.getUniqueId(),
                k -> BossBar.bossBar(Text.mm("<" + COLOR + ">♥"), 1f, BossBar.Color.PINK, BossBar.Overlay.PROGRESS));
        BossBars.show(p, bar);
        updateCompass(p, friend, bar);
        Text.send(p, "<prefix><" + COLOR + ">♥ <gray>Boussole sur <white>" + Text.escape(nameOf(friend))
                + "</white>. <click:run_command:'/ami boussole stop'><hover:show_text:'<gray>Arrêter'><dark_gray>[Arrêter]</dark_gray></hover></click>");
        return null;
    }

    public void stopFollowing(Player p, boolean message) {
        UUID was = following.remove(p.getUniqueId());
        BossBar bar = compassBars.remove(p.getUniqueId());
        if (bar != null) {
            BossBars.hide(p, bar);
        }
        if (message && was != null) {
            Text.send(p, "<prefix><gray>Boussole arrêtée.");
        }
    }

    private void tickCompass() {
        for (Map.Entry<UUID, UUID> e : List.copyOf(following.entrySet())) {
            Player p = Bukkit.getPlayer(e.getKey());
            BossBar bar = compassBars.get(e.getKey());
            if (p == null || bar == null) {
                continue;
            }
            if (!areFriends(e.getKey(), e.getValue()) || !option(e.getValue(), Option.COMPASS)) {
                stopFollowing(p, true);
                continue;
            }
            updateCompass(p, e.getValue(), bar);
        }
    }

    private void updateCompass(Player p, UUID friend, BossBar bar) {
        String name = "<white>" + Text.escape(nameOf(friend));
        Player o = online(p, friend);
        String where;
        if (o == null) {
            where = "<gray>hors ligne";
        } else if (!o.getWorld().equals(p.getWorld())) {
            where = "<gray>" + worldName(o.getWorld());
        } else {
            Location a = p.getLocation();
            Location b = o.getLocation();
            double dx = b.getX() - a.getX();
            double dz = b.getZ() - a.getZ();
            double dist = Math.sqrt(dx * dx + dz * dz);
            if (dist < 4) {
                where = "<green>à côté de toi";
            } else {
                double target = Math.toDegrees(Math.atan2(-dx, dz));
                double rel = ((target - a.getYaw()) % 360 + 540) % 360 - 180;
                String arrow = ARROWS[Math.floorMod((int) Math.round(rel / 45.0), 8)];
                int dy = (int) Math.round(b.getY() - a.getY());
                String height = Math.abs(dy) < 6 ? "" : " <dark_gray>(" + (dy > 0 ? "+" : "") + dy + " en hauteur)";
                where = "<yellow><bold>" + arrow + "</bold> <gray>" + Math.round(dist) + " blocs" + height;
            }
        }
        bar.name(Text.mm("<" + COLOR + ">♥ " + name + " <dark_gray>· " + where));
    }

    private static String worldName(World w) {
        return switch (w.getEnvironment()) {
            case NETHER -> "dans le Nether";
            case THE_END -> "dans l'End";
            default -> "dans un autre monde";
        };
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
        stopFollowing(event.getPlayer(), false);
        hearts.forget(event.getPlayer());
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
