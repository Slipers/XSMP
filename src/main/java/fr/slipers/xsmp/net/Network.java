package fr.slipers.xsmp.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * XSMP derrière le proxy (côté lobby ou SMP) : se présente au proxy, apprend la liste des serveurs et qui est où, et
 * envoie ou reçoit les messages des autres serveurs. Sans proxy (serveur seul), rien ne change : {@link #active()}
 * reste faux et chaque fonction qui s'en sert garde son comportement d'avant.
 * <p>
 * Un serveur ne peut parler au proxy qu'à travers un joueur connecté : sans personne, les messages attendent le
 * prochain joueur (seul le dernier état du serveur est gardé).
 */
public final class Network implements Listener, PluginMessageListener {

    /** Rôle de ce serveur dans le réseau, choisi au premier lancement (config {@code network.mode}). */
    public enum Mode {
        SURVIVAL("survie"), LOBBY("lobby");

        public final String key;

        Mode(String key) {
            this.key = key;
        }

        public static Mode parse(String s) {
            if (s == null) {
                return null;
            }
            return switch (s.trim().toLowerCase(Locale.ROOT)) {
                case "lobby", "hub" -> LOBBY;
                case "survie", "survival", "smp" -> SURVIVAL;
                default -> null;
            };
        }
    }

    /** Un serveur du réseau, tel que le proxy le voit. */
    public record ServerEntry(String name, String role, boolean up, int online, int max, JsonObject status) {
        public boolean lobby() {
            return Mode.LOBBY.key.equals(role);
        }

        /** Ouvert au public (d'après son dernier état ; inconnu : oui). */
        public boolean open() {
            return Wire.serverOpen(status);
        }

        public long opensAt() {
            return status != null && status.has("opensAt") ? status.get("opensAt").getAsLong() : -1;
        }

        /** Nom à afficher : celui que donne le serveur, sinon son nom dans le proxy. */
        public String display() {
            if (status != null && status.has("display")) {
                return status.get("display").getAsString();
            }
            return name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1);
        }
    }

    private final XSMPPlugin plugin;
    private final Mode mode;
    private final Wire.Assembler assembler = new Wire.Assembler();
    private final Map<String, ServerEntry> servers = new ConcurrentHashMap<>();
    /** Joueurs du réseau : pseudo et serveur. */
    private final Map<UUID, String[]> presence = new ConcurrentHashMap<>();
    private final Map<String, BiConsumer<Player, JsonObject>> handlers = new ConcurrentHashMap<>();
    private final List<Runnable> listeners = new ArrayList<>();
    private final Deque<Object[]> outbox = new ArrayDeque<>();
    private volatile boolean active;
    private volatile String self;
    /** Version de XSMP sur le proxy, et celle qu'il a téléchargée (installée à son prochain redémarrage). */
    private volatile String proxyVersion;
    private volatile String proxyPending;
    private BukkitTask task;

    public Network(XSMPPlugin plugin, Mode mode) {
        this.plugin = plugin;
        this.mode = mode;
        on("welcome", (p, b) -> {
            boolean first = !active;
            active = true;
            self = b.get("server").getAsString();
            readServers(b);
            readPresence(b.getAsJsonObject("presence"));
            if (first) {
                plugin.getLogger().info("Réseau : connecté au proxy, ce serveur s'appelle « " + self + " » (" + mode.key + ").");
                if (plugin.friends() != null) {
                    plugin.friends().onWelcome(b.has("friendsRev") ? b.get("friendsRev").getAsLong() : 0);
                }
            }
            fire();
        });
        on("servers", (p, b) -> {
            readServers(b);
            fire();
        });
        on("presence", (p, b) -> {
            readPresence(b.getAsJsonObject("players"));
            fire();
        });
        on("friends", (p, b) -> {
            if (plugin.friends() != null) {
                plugin.friends().onRemote(b.get("rev").getAsLong(), b.get("doc").getAsString());
            }
        });
        on("friends-rev", (p, b) -> {
            if (plugin.friends() != null) {
                plugin.friends().onRemoteRev(b.get("rev").getAsLong());
            }
        });
        on("notice", (p, b) -> {
            Player to = b.has("player") ? Bukkit.getPlayer(UUID.fromString(b.get("player").getAsString())) : p;
            if (to != null) {
                Text.send(to, b.get("mm").getAsString());
            }
        });
    }

    public void start() {
        Bukkit.getMessenger().registerOutgoingPluginChannel(plugin, Wire.CHANNEL);
        Bukkit.getMessenger().registerIncomingPluginChannel(plugin, Wire.CHANNEL, this);
        Bukkit.getPluginManager().registerEvents(this, plugin);
        task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (mode == Mode.SURVIVAL) {
                sendStatus();
            }
            flush();
        }, 100L, 600L);
        for (Player p : Bukkit.getOnlinePlayers()) {
            hello(p);
        }
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
        }
        Bukkit.getMessenger().unregisterIncomingPluginChannel(plugin, Wire.CHANNEL, this);
        Bukkit.getMessenger().unregisterOutgoingPluginChannel(plugin, Wire.CHANNEL);
    }

    // ───────────────────────────── Ce que le reste de XSMP utilise ─────────────────────────────

    public Mode mode() {
        return mode;
    }

    /** Derrière un proxy avec XSMP (sinon : serveur seul, comme avant). */
    public boolean active() {
        return active;
    }

    public String self() {
        return self;
    }

    public List<ServerEntry> servers() {
        return List.copyOf(servers.values());
    }

    public ServerEntry server(String name) {
        return name == null ? null : servers.get(name);
    }

    /** Un lobby joignable existe : on peut y envoyer des joueurs plutôt que de les déconnecter. */
    public boolean hasLobby() {
        return active && servers.values().stream().anyMatch(s -> s.lobby() && s.up() && !s.name().equals(self));
    }

    /** Serveur où est ce joueur (null : hors ligne, ou pas de réseau). */
    public String serverOf(UUID id) {
        String[] p = presence.get(id);
        return p == null ? null : p[1];
    }

    public boolean onlineAnywhere(UUID id) {
        return Bukkit.getPlayer(id) != null || presence.containsKey(id);
    }

    /** Pseudo d'un joueur connecté quelque part sur le réseau (null s'il n'est connecté nulle part). */
    public String nameOf(UUID id) {
        String[] p = presence.get(id);
        return p == null ? null : p[0];
    }

    /** Joueur connecté quelque part sur le réseau, par son pseudo. */
    public UUID idOf(String name) {
        for (Map.Entry<UUID, String[]> e : presence.entrySet()) {
            if (e.getValue()[0].equalsIgnoreCase(name)) {
                return e.getKey();
            }
        }
        return null;
    }

    /** Tous les joueurs connectés sur le réseau. */
    public java.util.Set<UUID> everyone() {
        return java.util.Set.copyOf(presence.keySet());
    }

    /** Pseudos connectés ailleurs sur le réseau (pour l'autocomplétion). */
    public List<String> namesElsewhere() {
        List<String> names = new ArrayList<>();
        presence.forEach((id, p) -> {
            if (Bukkit.getPlayer(id) == null) {
                names.add(p[0]);
            }
        });
        return names;
    }

    /** Nom affiché d'un serveur (« SMP », « Lobby »...). */
    public String display(String server) {
        ServerEntry e = servers.get(server);
        return e == null ? server : e.display();
    }

    /** Appelé (sur le fil principal) quand la liste des serveurs ou des joueurs change. */
    public void onChange(Runnable r) {
        listeners.add(r);
    }

    /** Traite un type de message venu d'un autre serveur (sur le fil principal). */
    public void on(String type, BiConsumer<Player, JsonObject> handler) {
        handlers.put(type, handler);
    }

    /** Appelé juste avant qu'XSMP envoie un joueur d'ici vers un autre serveur (sa connexion marche encore). */
    private java.util.function.Consumer<Player> beforeLeave;

    public void beforeLeave(java.util.function.Consumer<Player> hook) {
        this.beforeLeave = hook;
    }

    private void leaving(Player p) {
        if (plugin.combat() != null) {
            plugin.combat().forget(p); // départ voulu par XSMP (ou autorisé) : pas une déconnexion en combat
        }
        if (beforeLeave != null) {
            try {
                beforeLeave.accept(p);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Réseau : " + e);
            }
        }
    }

    /** Envoie un joueur sur un serveur (nom, « @lobby » ou « @survie »). */
    public void connect(Player p, String target) {
        if (plugin.combat() != null && plugin.combat().refuse(p)) {
            return; // en plein combat : changer de serveur serait une fuite
        }
        leaving(p);
        JsonObject b = new JsonObject();
        b.addProperty("player", p.getUniqueId().toString());
        b.addProperty("target", target);
        send("connect", b, p);
    }

    /**
     * Envoie ces joueurs au lobby (fermeture, redémarrage...) au lieu de les déconnecter. {@code back} : les ramener
     * ici dès que ce serveur sera ouvert et joignable. Faux s'il n'y a pas de lobby : à l'appelant de les déconnecter.
     */
    public boolean toLobby(Collection<? extends Player> players, String reason, boolean back) {
        if (!hasLobby() || players.isEmpty()) {
            return false;
        }
        JsonArray ids = new JsonArray();
        players.forEach(p -> {
            leaving(p);
            ids.add(p.getUniqueId().toString());
        });
        JsonObject b = new JsonObject();
        b.add("players", ids);
        b.addProperty("reason", reason);
        b.addProperty("back", back);
        send("to-lobby", b, players.iterator().next());
        return true;
    }

    /** Ce joueur ne veut pas être ramené automatiquement. */
    public void stay(Player p) {
        JsonObject b = new JsonObject();
        b.addProperty("player", p.getUniqueId().toString());
        send("stay", b, p);
    }

    /** Message à un joueur, où qu'il soit sur le réseau (rien s'il n'est connecté nulle part). */
    public void toPlayer(UUID id, String type, JsonObject body) {
        Player local = Bukkit.getPlayer(id);
        if (local != null) {
            BiConsumer<Player, JsonObject> h = handlers.get(type);
            if (h != null) {
                h.accept(local, body);
            }
            return;
        }
        if (!active) {
            return;
        }
        JsonObject b = new JsonObject();
        b.addProperty("player", id.toString());
        b.addProperty("type", type);
        b.add("body", body);
        send("to-player", b, null);
    }

    /** Texte (MiniMessage) pour un joueur, où qu'il soit. */
    public void notice(UUID id, String mm) {
        JsonObject b = new JsonObject();
        b.addProperty("player", id.toString());
        b.addProperty("mm", mm);
        toPlayer(id, "notice", b);
    }

    /** Message à un ou des serveurs : nom, « @lobby », « @survie » ou « @all » (les autres). */
    public void toServer(String target, String type, JsonObject body, boolean queue) {
        JsonObject b = new JsonObject();
        b.addProperty("target", target);
        b.addProperty("type", type);
        b.add("body", body);
        b.addProperty("queue", queue);
        send("to-server", b, null);
    }

    /** Envoi au proxy par un autre joueur que celui qui part (sa connexion se ferme) ; personne : mis en attente. */
    public void sendWithout(String type, JsonObject body, Player leaving) {
        Player carrier = Bukkit.getOnlinePlayers().stream().filter(o -> !o.equals(leaving)).findFirst().orElse(null);
        if (carrier == null) {
            synchronized (outbox) {
                outbox.add(new Object[]{type, body});
                while (outbox.size() > 200) {
                    outbox.poll();
                }
            }
            return;
        }
        send(type, body, carrier);
    }

    /** Envoi au proxy, par ce joueur s'il est là, sinon par n'importe qui ; personne : mis en attente. */
    public void send(String type, JsonObject body, Player via) {
        if (!plugin.isEnabled()) {
            return; // le serveur s'arrête : Paper refuse tout envoi, et l'erreur couperait le reste de la fermeture
        }
        Player carrier = via != null && via.isOnline() ? via : Bukkit.getOnlinePlayers().stream().findFirst().orElse(null);
        if (carrier == null) {
            synchronized (outbox) {
                if (type.equals("status")) {
                    outbox.removeIf(o -> o[0].equals("status"));
                }
                outbox.add(new Object[]{type, body});
                while (outbox.size() > 200) {
                    outbox.poll();
                }
            }
            return;
        }
        for (byte[] part : Wire.encode(type, body)) {
            carrier.sendPluginMessage(plugin, Wire.CHANNEL, part);
        }
    }

    // ───────────────────────────── État du SMP ─────────────────────────────

    /** Le SMP dit au proxy s'il est ouvert (horaires) et quand il rouvre : le lobby l'affiche, le proxy s'en sert. */
    public void sendStatus() {
        if (mode != Mode.SURVIVAL || plugin.access() == null) {
            return;
        }
        JsonObject b = new JsonObject();
        boolean open = plugin.access().isOpen();
        b.addProperty("open", open);
        b.addProperty("opensAt", open ? -1 : plugin.access().nextOpening(plugin.access().now()).map(t -> t.toInstant().toEpochMilli()).orElse(-1L));
        b.addProperty("closesAt", open ? plugin.access().nextClosing().map(t -> t.toInstant().toEpochMilli()).orElse(-1L) : -1L);
        b.addProperty("display", plugin.getConfig().getString("network.display-name", "SMP"));
        b.addProperty("version", plugin.getPluginMeta().getVersion());
        send("status", b, null);
    }

    // ───────────────────────────── Réception ─────────────────────────────

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        allowChannel(p);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) {
                hello(p);
                flush();
            }
        }, 2L);
        if (p.hasPermission(fr.slipers.xsmp.Perms.ADMIN)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> proxyNotice(p), 100L);
        }
    }

    /** Aux admins : le proxy a une mise à jour à installer, ou n'est pas à la même version que ce serveur. */
    private void proxyNotice(Player p) {
        if (!p.isOnline() || !active || proxyVersion == null) {
            return;
        }
        String mine = plugin.getPluginMeta().getVersion();
        if (proxyPending != null) {
            Text.send(p, "<prefix><yellow>Le proxy a téléchargé XSMP v" + Text.escape(proxyPending)
                    + "</yellow> <gray>: elle s'installera à son prochain redémarrage.");
        } else if (fr.slipers.xsmp.update.Version.compare(proxyVersion, mine) < 0) {
            Text.send(p, "<prefix><yellow>Le proxy est encore en XSMP v" + Text.escape(proxyVersion) + "</yellow> <gray>(ce serveur : v"
                    + Text.escape(mine) + "). Mets à jour son jar ou redémarre-le.");
        }
    }

    public String proxyVersion() {
        return proxyVersion;
    }

    public String proxyPending() {
        return proxyPending;
    }

    private void hello(Player p) {
        JsonObject b = new JsonObject();
        b.addProperty("mode", mode.key);
        b.addProperty("version", plugin.getPluginMeta().getVersion());
        send("hello", b, p);
        if (mode == Mode.SURVIVAL) {
            sendStatus();
        }
    }

    /** Le serveur n'envoie un message sur un canal que si le jeu du joueur l'a déclaré : on le déclare pour lui. */
    private void allowChannel(Player p) {
        if (p.getListeningPluginChannels().contains(Wire.CHANNEL)) {
            return;
        }
        try {
            p.getClass().getMethod("addChannel", String.class).invoke(p, Wire.CHANNEL);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Velocity le déclare normalement lui-même
        }
    }

    private void flush() {
        Player carrier = Bukkit.getOnlinePlayers().stream().findFirst().orElse(null);
        if (carrier == null) {
            return;
        }
        List<Object[]> pending;
        synchronized (outbox) {
            pending = new ArrayList<>(outbox);
            outbox.clear();
        }
        for (Object[] o : pending) {
            send((String) o[0], (JsonObject) o[1], carrier);
        }
    }

    @Override
    public void onPluginMessageReceived(@NotNull String channel, @NotNull Player player, byte @NotNull [] data) {
        if (!Wire.CHANNEL.equals(channel)) {
            return;
        }
        Wire.Message m = assembler.accept(data);
        if (m == null) {
            return;
        }
        Runnable run = () -> {
            BiConsumer<Player, JsonObject> h = handlers.get(m.type());
            if (h == null) {
                return;
            }
            try {
                h.accept(player, m.body());
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Réseau : message « " + m.type() + " » mal traité : " + e);
            }
        };
        if (Bukkit.isPrimaryThread()) {
            run.run();
        } else {
            Bukkit.getScheduler().runTask(plugin, run);
        }
    }

    private void readServers(JsonObject b) {
        if (!b.has("servers")) {
            return;
        }
        proxyVersion = b.has("proxyVersion") ? b.get("proxyVersion").getAsString() : null;
        proxyPending = b.has("proxyPending") ? b.get("proxyPending").getAsString() : null;
        Map<String, ServerEntry> next = new LinkedHashMap<>();
        for (JsonElement e : b.getAsJsonArray("servers")) {
            JsonObject o = e.getAsJsonObject();
            String name = o.get("name").getAsString();
            next.put(name, new ServerEntry(name, o.get("role").getAsString(), o.get("up").getAsBoolean(), o.get("online").getAsInt(),
                    o.get("max").getAsInt(), o.has("status") ? o.getAsJsonObject("status") : null));
        }
        servers.clear();
        servers.putAll(next);
    }

    private void readPresence(JsonObject players) {
        if (players == null) {
            return;
        }
        Map<UUID, String[]> next = new ConcurrentHashMap<>();
        for (Map.Entry<String, JsonElement> e : players.entrySet()) {
            JsonArray a = e.getValue().getAsJsonArray();
            next.put(UUID.fromString(e.getKey()), new String[]{a.get(0).getAsString(), a.get(1).getAsString()});
        }
        presence.clear();
        presence.putAll(next);
    }

    private void fire() {
        for (Runnable r : listeners) {
            try {
                r.run();
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Réseau : " + e);
            }
        }
    }

    // ───────────────────────────── Réglage du serveur pour Velocity ─────────────────────────────

    /**
     * {@code xsmp proxy <clé>} : règle ce serveur pour n'accepter que les joueurs passés par le proxy (clé secrète de
     * Velocity dans config/paper-global.yml, online-mode=false dans server.properties). Un redémarrage l'applique.
     */
    public static String configureBackend(String secret) {
        File root = new File(".").getAbsoluteFile();
        File global = new File(root, "config/paper-global.yml");
        File props = new File(root, "server.properties");
        if (!global.isFile() || !props.isFile()) {
            return "Fichiers introuvables (config/paper-global.yml, server.properties).";
        }
        try {
            YamlConfiguration yml = YamlConfiguration.loadConfiguration(global);
            yml.set("proxies.velocity.enabled", true);
            yml.set("proxies.velocity.online-mode", true);
            yml.set("proxies.velocity.secret", secret.trim());
            yml.save(global);
            String text = Files.readString(props.toPath(), StandardCharsets.ISO_8859_1);
            String next = text.replaceAll("(?m)^online-mode=.*$", "online-mode=false");
            if (!next.contains("online-mode=")) {
                next += System.lineSeparator() + "online-mode=false";
            }
            Files.writeString(props.toPath(), next, StandardCharsets.ISO_8859_1);
            return null;
        } catch (IOException | RuntimeException e) {
            return e.toString();
        }
    }
}
