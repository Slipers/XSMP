package fr.slipers.xsmp.proxy;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.velocitypowered.api.event.PostOrder;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.player.KickedFromServerEvent;
import com.velocitypowered.api.event.player.PlayerChooseInitialServerEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.proxy.ProxyPingEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerPing;
import com.velocitypowered.api.scheduler.ScheduledTask;
import com.velocitypowered.api.util.Favicon;
import fr.slipers.xsmp.net.Wire;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Le cerveau du réseau, sur le proxy. XSMP sur chaque serveur se présente ({@code hello} : lobby ou survie) ; le proxy
 * retient le rôle de chacun et :
 * <ul>
 *     <li>envoie tout nouveau joueur au lobby ;</li>
 *     <li>renvoie au lobby un joueur expulsé du SMP (fermeture, redémarrage, plantage) au lieu de le déconnecter, puis
 *     le ramène au SMP dès qu'il rouvre ;</li>
 *     <li>relaie les messages entre serveurs (messages privés, demandes d'ami, état du SMP pour le menu du lobby) ;</li>
 *     <li>garde la liste d'amis de tout le réseau et la recopie sur chaque serveur ;</li>
 *     <li>affiche dans la liste des serveurs de Minecraft la description et le logo du SMP.</li>
 * </ul>
 * Rien à régler ici à part les adresses des serveurs dans velocity.toml.
 */
public final class ProxyHub {

    static final String LOBBY = "lobby";
    static final String SURVIVAL = "survie";
    /** Un joueur renvoyé au lobby par une fermeture ou un redémarrage est ramené au SMP pendant ce temps au plus. */
    private static final long RETURN_FOR = TimeUnit.HOURS.toMillis(12);

    private record Pinged(boolean up, int online, int max, Component description, Favicon favicon, long at) {
    }

    private record Return(String server, long since) {
    }

    private final Object plugin;
    private final ProxyServer proxy;
    private final Logger logger;
    private final Path dataDir;
    private final MinecraftChannelIdentifier channel = MinecraftChannelIdentifier.from(Wire.CHANNEL);
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    private final Map<String, String> roles = new ConcurrentHashMap<>();
    private final Map<String, JsonObject> statuses = new ConcurrentHashMap<>();
    private final Map<String, Pinged> pings = new ConcurrentHashMap<>();
    private final Map<String, Wire.Assembler> assemblers = new ConcurrentHashMap<>();
    private final Map<UUID, Return> returns = new ConcurrentHashMap<>();
    /** Expulsés du SMP à l'instant : si le SMP ne répond plus juste après (arrêt, plantage), on les y ramènera. */
    private final Map<UUID, Return> maybeReturns = new ConcurrentHashMap<>();
    /** Messages pour un serveur où personne n'est connecté (le proxy ne peut parler à un serveur que par un joueur). */
    private final Map<String, List<JsonObject>> queues = new ConcurrentHashMap<>();
    /**
     * Copie de l'inventaire du SMP de chaque joueur (envoyée par le SMP toutes les 2 s et à son départ) : le lobby s'en
     * sert pour les duels « stuff du SMP », même quand personne n'est sur le SMP pour lui répondre.
     */
    private record Snap(long at, String items) {
    }

    private final Map<UUID, Snap> smpInventories = new ConcurrentHashMap<>();
    private volatile boolean smpStakes = true;
    private volatile boolean inventoriesDirty;
    private volatile long friendsRev;
    private volatile String friendsDoc = "";
    private volatile String lastServers = "";
    private ScheduledTask task;
    private boolean dirty;
    private ProxyUpdater updater;

    ProxyHub(Object plugin, ProxyServer proxy, Logger logger, Path dataDir) {
        this.plugin = plugin;
        this.proxy = proxy;
        this.logger = logger;
        this.dataDir = dataDir;
    }

    // ───────────────────────────── Cycle de vie ─────────────────────────────

    void start() {
        load();
        loadInventories();
        updater = new ProxyUpdater(plugin, proxy, logger, dataDir, () -> broadcastServers(true));
        updater.start();
        proxy.getChannelRegistrar().register(channel);
        checkVelocityConfig();
        task = proxy.getScheduler().buildTask(plugin, this::tick).delay(2, TimeUnit.SECONDS).repeat(5, TimeUnit.SECONDS).schedule();
        logNetwork();
    }

    /**
     * État du réseau au démarrage : les serveurs de velocity.toml, et ceux qui se sont déjà présentés. Un serveur ne se
     * présente (« je suis le lobby / le SMP ») qu'à la première connexion d'un joueur passé par le proxy.
     */
    private void logNetwork() {
        List<String> declared = proxy.getAllServers().stream().map(ProxyHub::name).sorted().toList();
        List<String> known = new ArrayList<>();
        for (String n : declared) {
            String r = roles.get(n);
            if (r != null) {
                known.add(n + " = " + (LOBBY.equals(r) ? "lobby" : "SMP"));
            }
        }
        logger.info("XSMP réseau prêt : {} serveur(s) dans velocity.toml ({}).", declared.size(), String.join(", ", declared));
        if (known.isEmpty()) {
            logger.info("XSMP : aucun serveur ne s'est encore présenté, c'est normal au début : chacun se présente quand un joueur"
                    + " s'y connecte par le proxy (avec XSMP installé et la ligne « xsmp proxy ... » tapée dans sa console).");
        } else {
            logger.info("XSMP : déjà reconnus : {}.{}", String.join(", ", known), networkComplete() ? "" : " Il en manque : un lobby et un SMP sont nécessaires.");
        }
    }

    /** Au moins un lobby et un SMP se sont présentés. */
    private boolean networkComplete() {
        return roles.containsValue(LOBBY) && roles.values().stream().anyMatch(r -> !LOBBY.equals(r));
    }

    void shutdown() {
        if (task != null) {
            task.cancel();
        }
        if (updater != null) {
            updater.shutdown();
        }
        save();
        if (inventoriesDirty) {
            saveInventories();
        }
    }

    private Path inventoriesFile() {
        return dataDir.resolve("inventaires-smp.json");
    }

    private void loadInventories() {
        Path file = inventoriesFile();
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            JsonObject o = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            smpStakes = !o.has("stakes") || o.get("stakes").getAsBoolean();
            if (o.has("inv")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("inv").entrySet()) {
                    JsonObject s = e.getValue().getAsJsonObject();
                    smpInventories.put(UUID.fromString(e.getKey()), new Snap(s.get("at").getAsLong(), s.get("d").getAsString()));
                }
            }
        } catch (IOException | RuntimeException e) {
            logger.warn("inventaires-smp.json illisible, on repart de zéro : {}", e.toString());
        }
    }

    private synchronized void saveInventories() {
        JsonObject o = new JsonObject();
        o.addProperty("stakes", smpStakes);
        JsonObject inv = new JsonObject();
        smpInventories.forEach((id, s) -> {
            JsonObject e = new JsonObject();
            e.addProperty("at", s.at());
            e.addProperty("d", s.items());
            inv.add(id.toString(), e);
        });
        o.add("inv", inv);
        try {
            Files.createDirectories(dataDir);
            Path tmp = dataDir.resolve("inventaires-smp.json.tmp");
            Files.writeString(tmp, gson.toJson(o), StandardCharsets.UTF_8);
            Files.move(tmp, inventoriesFile(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            inventoriesDirty = false;
        } catch (IOException e) {
            logger.warn("Impossible d'enregistrer inventaires-smp.json : {}", e.toString());
        }
    }

    /** Copies d'inventaire reçues (du SMP, ou du lobby après une mise) : on garde la plus récente de chacun. */
    private void storeInventories(JsonObject body) {
        if (body.has("stakes")) {
            smpStakes = body.get("stakes").getAsBoolean();
        }
        if (body.has("inv")) {
            for (Map.Entry<String, JsonElement> e : body.getAsJsonObject("inv").entrySet()) {
                JsonObject s = e.getValue().getAsJsonObject();
                UUID id = UUID.fromString(e.getKey());
                Snap snap = new Snap(s.get("at").getAsLong(), s.get("d").getAsString());
                smpInventories.merge(id, snap, (old, neu) -> neu.at() >= old.at() ? neu : old);
            }
        }
        inventoriesDirty = true;
    }

    /** Le lobby demande qui a du stuff au SMP, ou la copie des inventaires pour un duel. */
    private void answerInventories(ServerConnection from, JsonObject body) {
        boolean check = body.has("check") && body.get("check").getAsBoolean();
        boolean mise = body.has("mise") && body.get("mise").getAsBoolean();
        JsonObject r = new JsonObject();
        r.addProperty("stakes", smpStakes);
        if (body.has("req")) {
            r.addProperty("req", body.get("req").getAsString());
        }
        JsonObject has = new JsonObject();
        JsonObject loadouts = new JsonObject();
        String error = mise && !smpStakes ? "Les duels avec mise sont désactivés sur le SMP." : null;
        for (JsonElement e : body.getAsJsonArray("players")) {
            UUID id = UUID.fromString(e.getAsString());
            Snap s = smpInventories.get(id);
            boolean ok = s != null && !s.items().isEmpty();
            has.addProperty(id.toString(), ok);
            if (ok) {
                loadouts.addProperty(id.toString(), s.items());
            } else if (error == null) {
                String name = proxy.getPlayer(id).map(Player::getUsername).orElse("Un joueur");
                error = name + " n'a pas encore de stuff sur le SMP.";
            }
        }
        r.add("has", has);
        if (!check) {
            if (error != null) {
                r.addProperty("error", error);
            } else {
                r.add("loadouts", loadouts);
            }
        }
        send(from, check ? "duel-loadout-status" : "duel-loadouts", r);
    }

    private Path stateFile() {
        return dataDir.resolve("reseau.json");
    }

    private void load() {
        Path file = stateFile();
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            JsonObject o = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            if (o.has("roles")) {
                o.getAsJsonObject("roles").entrySet().forEach(e -> roles.put(e.getKey(), e.getValue().getAsString()));
            }
            if (o.has("statuses")) {
                // Dernier état connu du SMP (fermé jusqu'à...) : juste même après un redémarrage du proxy
                o.getAsJsonObject("statuses").entrySet().forEach(e -> statuses.put(e.getKey(), e.getValue().getAsJsonObject()));
            }
            friendsRev = o.has("friendsRev") ? o.get("friendsRev").getAsLong() : 0;
            friendsDoc = o.has("friendsDoc") ? o.get("friendsDoc").getAsString() : "";
            if (o.has("returns")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("returns").entrySet()) {
                    JsonObject r = e.getValue().getAsJsonObject();
                    returns.put(UUID.fromString(e.getKey()), new Return(r.get("server").getAsString(), r.get("since").getAsLong()));
                }
            }
            if (o.has("queues")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("queues").entrySet()) {
                    List<JsonObject> list = new ArrayList<>();
                    e.getValue().getAsJsonArray().forEach(m -> list.add(m.getAsJsonObject()));
                    queues.put(e.getKey(), list);
                }
            }
        } catch (IOException | RuntimeException e) {
            logger.warn("reseau.json illisible, on repart de zéro : {}", e.toString());
        }
    }

    private synchronized void save() {
        JsonObject o = new JsonObject();
        JsonObject r = new JsonObject();
        roles.forEach(r::addProperty);
        o.add("roles", r);
        JsonObject st = new JsonObject();
        statuses.forEach(st::add);
        o.add("statuses", st);
        o.addProperty("friendsRev", friendsRev);
        o.addProperty("friendsDoc", friendsDoc);
        JsonObject ret = new JsonObject();
        returns.forEach((id, back) -> {
            JsonObject b = new JsonObject();
            b.addProperty("server", back.server);
            b.addProperty("since", back.since);
            ret.add(id.toString(), b);
        });
        o.add("returns", ret);
        JsonObject q = new JsonObject();
        queues.forEach((server, list) -> {
            JsonArray a = new JsonArray();
            synchronized (list) {
                list.forEach(a::add);
            }
            q.add(server, a);
        });
        o.add("queues", q);
        try {
            Files.createDirectories(dataDir);
            Path tmp = dataDir.resolve("reseau.json.tmp");
            Files.writeString(tmp, gson.toJson(o), StandardCharsets.UTF_8);
            Files.move(tmp, stateFile(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            dirty = false;
        } catch (IOException e) {
            logger.warn("Impossible d'enregistrer reseau.json : {}", e.toString());
        }
    }

    /**
     * Le lobby et le SMP n'acceptent les joueurs du proxy qu'avec la clé secrète de Velocity (« modern forwarding ») :
     * on règle le mode s'il ne l'est pas, et on rappelle la commande à taper sur chaque serveur.
     */
    private void checkVelocityConfig() {
        Path toml = Path.of("velocity.toml");
        if (!Files.isRegularFile(toml)) {
            return;
        }
        try {
            String text = Files.readString(toml, StandardCharsets.UTF_8);
            Matcher mode = Pattern.compile("(?m)^\\s*player-info-forwarding-mode\\s*=\\s*\"(\\w+)\"").matcher(text);
            if (mode.find() && !mode.group(1).equalsIgnoreCase("modern")) {
                Files.writeString(toml, text.substring(0, mode.start(1)) + "modern" + text.substring(mode.end(1)), StandardCharsets.UTF_8);
                logger.warn("XSMP : velocity.toml passé en player-info-forwarding-mode = \"modern\". REDÉMARRE LE PROXY pour l'appliquer.");
            }
            Matcher file = Pattern.compile("(?m)^\\s*forwarding-secret-file\\s*=\\s*\"([^\"]+)\"").matcher(text);
            Path secretFile = Path.of(file.find() ? file.group(1) : "forwarding.secret");
            if (Files.isRegularFile(secretFile) && roles.size() < 2) {
                String secret = Files.readString(secretFile, StandardCharsets.UTF_8).trim();
                logger.info("XSMP : sur le lobby ET sur le SMP, tape une fois dans la console :  xsmp proxy {}", secret);
            }
        } catch (IOException e) {
            logger.warn("Lecture de velocity.toml impossible : {}", e.toString());
        }
    }

    // ───────────────────────────── Serveurs et rôles ─────────────────────────────

    private static String name(RegisteredServer s) {
        return s.getServerInfo().getName();
    }

    /** Rôle d'un serveur : celui annoncé par son XSMP, sinon deviné d'après son nom. */
    String role(String server) {
        String r = roles.get(server);
        if (r != null) {
            return r;
        }
        String n = server.toLowerCase(Locale.ROOT);
        return n.contains("lobby") || n.contains("hub") ? LOBBY : SURVIVAL;
    }

    private boolean up(RegisteredServer s) {
        Pinged p = pings.get(name(s));
        return p == null || p.up;
    }

    /** Le lobby où envoyer un joueur : un serveur qui s'est annoncé comme lobby et répond, le moins rempli. */
    Optional<RegisteredServer> lobby() {
        return proxy.getAllServers().stream()
                .filter(s -> LOBBY.equals(role(name(s))) && up(s))
                .min(Comparator.comparingInt(s -> s.getPlayersConnected().size()));
    }

    private Optional<RegisteredServer> resolve(String target) {
        if (target == null) {
            return Optional.empty();
        }
        if (target.startsWith("@")) {
            String role = target.substring(1);
            if (LOBBY.equals(role)) {
                return lobby();
            }
            return proxy.getAllServers().stream().filter(s -> role.equals(role(name(s))) && up(s)).findFirst();
        }
        return proxy.getServer(target);
    }

    private boolean onLobby(Player p) {
        return p.getCurrentServer().map(sc -> LOBBY.equals(role(sc.getServerInfo().getName()))).orElse(false);
    }

    /** Le SMP accepte-t-il le public d'après le dernier état qu'il a envoyé ? (Inconnu : oui.) */
    private boolean open(String server) {
        return Wire.serverOpen(statuses.get(server));
    }

    // ───────────────────────────── Envois ─────────────────────────────

    private boolean send(RegisteredServer server, String type, JsonObject body) {
        if (server.getPlayersConnected().isEmpty()) {
            return false;
        }
        boolean ok = true;
        for (byte[] part : Wire.encode(type, body)) {
            ok &= server.sendPluginMessage(channel, part);
        }
        return ok;
    }

    private void send(ServerConnection connection, String type, JsonObject body) {
        for (byte[] part : Wire.encode(type, body)) {
            connection.sendPluginMessage(channel, part);
        }
    }

    /** À un serveur ; s'il est vide et {@code queue}, gardé jusqu'au prochain joueur qui s'y connecte. */
    private void deliver(RegisteredServer server, String type, JsonObject body, boolean queue) {
        if (!send(server, type, body) && queue) {
            JsonObject m = new JsonObject();
            m.addProperty("type", type);
            m.add("body", body);
            List<JsonObject> list = queues.computeIfAbsent(name(server), k -> new ArrayList<>());
            synchronized (list) {
                list.add(m);
                while (list.size() > 500) {
                    list.remove(0);
                }
            }
            dirty = true;
        }
    }

    private void flushQueue(ServerConnection connection) {
        List<JsonObject> list = queues.remove(connection.getServerInfo().getName());
        if (list == null) {
            return;
        }
        synchronized (list) {
            for (JsonObject m : list) {
                send(connection, m.get("type").getAsString(), m.getAsJsonObject("body"));
            }
        }
        dirty = true;
    }

    private void toPlayer(Player p, Component message) {
        p.sendMessage(message);
    }

    // ───────────────────────────── Résumés envoyés aux serveurs ─────────────────────────────

    private JsonObject serversBody() {
        JsonArray list = new JsonArray();
        proxy.getAllServers().stream().sorted(Comparator.comparing(ProxyHub::name)).forEach(s -> {
            String n = name(s);
            Pinged p = pings.get(n);
            JsonObject o = new JsonObject();
            o.addProperty("name", n);
            o.addProperty("role", role(n));
            o.addProperty("up", p == null || p.up);
            o.addProperty("online", s.getPlayersConnected().size());
            o.addProperty("max", p == null ? 0 : p.max);
            JsonObject st = statuses.get(n);
            if (st != null) {
                o.add("status", st);
            }
            list.add(o);
        });
        JsonObject body = new JsonObject();
        body.add("servers", list);
        // Version de XSMP sur le proxy (et celle téléchargée, à installer au redémarrage) : affichée aux admins
        if (updater != null) {
            body.addProperty("proxyVersion", updater.current());
            if (updater.pending() != null) {
                body.addProperty("proxyPending", updater.pending());
            }
        }
        return body;
    }

    private JsonObject presenceBody() {
        JsonObject players = new JsonObject();
        for (Player p : proxy.getAllPlayers()) {
            p.getCurrentServer().ifPresent(sc -> {
                JsonArray a = new JsonArray();
                a.add(p.getUsername());
                a.add(sc.getServerInfo().getName());
                players.add(p.getUniqueId().toString(), a);
            });
        }
        JsonObject body = new JsonObject();
        body.add("players", players);
        return body;
    }

    private void broadcast(String type, JsonObject body) {
        for (RegisteredServer s : proxy.getAllServers()) {
            send(s, type, body);
        }
    }

    private void broadcastPresence() {
        broadcast("presence", presenceBody());
    }

    private void broadcastServers(boolean force) {
        JsonObject body = serversBody();
        String now = body.toString();
        if (force || !now.equals(lastServers)) {
            lastServers = now;
            broadcast("servers", body);
        }
    }

    // ───────────────────────────── Tâche toutes les 5 s ─────────────────────────────

    private void tick() {
        long now = System.currentTimeMillis();
        for (RegisteredServer s : proxy.getAllServers()) {
            String n = name(s);
            s.ping().orTimeout(3, TimeUnit.SECONDS).whenComplete((ping, error) -> {
                if (ping == null) {
                    Pinged old = pings.get(n);
                    pings.put(n, new Pinged(false, 0, 0, old == null ? null : old.description, old == null ? null : old.favicon, now));
                    // Expulsés juste avant que le serveur ne s'éteigne : on les y ramènera à son retour
                    maybeReturns.forEach((id, r) -> {
                        if (r.server.equals(n) && now - r.since < 20_000) {
                            returns.put(id, r);
                            dirty = true;
                        }
                    });
                } else {
                    ServerPing.Players players = ping.getPlayers().orElse(null);
                    pings.put(n, new Pinged(true, players == null ? 0 : players.getOnline(), players == null ? 0 : players.getMax(),
                            ping.getDescriptionComponent(), ping.getFavicon().orElse(null), now));
                }
            });
        }
        maybeReturns.values().removeIf(r -> now - r.since > 20_000);
        returns.values().removeIf(r -> now - r.since > RETURN_FOR);
        // Retour au SMP de ceux qu'une fermeture ou un redémarrage avait mis au lobby
        for (Map.Entry<UUID, Return> e : List.copyOf(returns.entrySet())) {
            Player p = proxy.getPlayer(e.getKey()).orElse(null);
            if (p == null) {
                continue;
            }
            Optional<RegisteredServer> target = proxy.getServer(e.getValue().server);
            Pinged ping = target.map(t -> pings.get(name(t))).orElse(null);
            if (target.isEmpty() || ping == null || !ping.up || now - ping.at > 15_000 || !open(e.getValue().server) || !onLobby(p)) {
                continue;
            }
            returns.remove(e.getKey());
            dirty = true;
            p.createConnectionRequest(target.get()).connectWithIndication();
        }
        broadcastServers(false);
        if (dirty) {
            save();
        }
        if (inventoriesDirty && ++inventoriesTicks >= 6) {
            inventoriesTicks = 0;
            saveInventories();
        }
    }

    private int inventoriesTicks;

    // ───────────────────────────── Événements du proxy ─────────────────────────────

    @Subscribe
    public void onChooseServer(PlayerChooseInitialServerEvent event) {
        lobby().ifPresent(event::setInitialServer);
    }

    @Subscribe
    public void onConnected(ServerPostConnectEvent event) {
        Player p = event.getPlayer();
        p.getCurrentServer().ifPresent(connection -> {
            JsonObject body = serversBody();
            body.addProperty("server", connection.getServerInfo().getName());
            body.addProperty("friendsRev", friendsRev);
            body.add("presence", presenceBody().getAsJsonObject("players"));
            send(connection, "welcome", body);
            flushQueue(connection);
            if (!LOBBY.equals(role(connection.getServerInfo().getName()))) {
                returns.remove(p.getUniqueId()); // revenu de lui-même
            }
        });
        broadcastPresence();
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent event) {
        proxy.getScheduler().buildTask(plugin, this::broadcastPresence).delay(200, TimeUnit.MILLISECONDS).schedule();
    }

    @Subscribe(order = PostOrder.LATE)
    public void onKick(KickedFromServerEvent event) {
        Player p = event.getPlayer();
        String from = name(event.getServer());
        Optional<RegisteredServer> lobby = lobby();
        if (lobby.isEmpty() || LOBBY.equals(role(from))) {
            return; // pas de lobby, ou expulsé du lobby lui-même : comportement normal de Velocity
        }
        Component reason = event.getServerKickReason().orElse(Component.text("Tu as été déconnecté de " + from + "."));
        if (event.kickedDuringServerConnect() && p.getCurrentServer().isPresent()) {
            // Refusé en essayant d'y aller (fermé, pas encore accepté...) : il reste où il est, avec la raison
            event.setResult(KickedFromServerEvent.Notify.create(reason));
            return;
        }
        maybeReturns.put(p.getUniqueId(), new Return(from, System.currentTimeMillis()));
        event.setResult(KickedFromServerEvent.RedirectPlayer.create(lobby.get(), reason));
    }

    @Subscribe
    public void onPing(ProxyPingEvent event) {
        // La liste des serveurs de Minecraft montre la description et le logo du SMP (ouvert, fermé...)
        Pinged smp = proxy.getAllServers().stream()
                .filter(s -> SURVIVAL.equals(role(name(s))))
                .map(s -> pings.get(name(s)))
                .filter(p -> p != null && p.description != null && System.currentTimeMillis() - p.at < 60_000)
                .findFirst().orElse(null);
        if (smp == null) {
            return;
        }
        // Joueurs de tout le réseau, places du SMP (pas les 500 par défaut de Velocity)
        ServerPing.Builder b = event.getPing().asBuilder().description(smp.description).onlinePlayers(proxy.getPlayerCount());
        if (smp.max > 0) {
            b.maximumPlayers(smp.max);
        }
        if (smp.favicon != null) {
            b.favicon(smp.favicon);
        }
        event.setPing(b.build());
    }

    @Subscribe
    public void onMessage(PluginMessageEvent event) {
        if (!event.getIdentifier().equals(channel)) {
            return;
        }
        event.setResult(PluginMessageEvent.ForwardResult.handled()); // jamais transmis aux joueurs
        if (!(event.getSource() instanceof ServerConnection connection)) {
            return; // un joueur qui écrit sur ce canal : ignoré
        }
        String server = connection.getServerInfo().getName();
        Wire.Message m = assemblers.computeIfAbsent(server, k -> new Wire.Assembler()).accept(event.getData());
        if (m == null) {
            return;
        }
        try {
            handle(connection, server, m.type(), m.body());
        } catch (RuntimeException e) {
            logger.warn("Message « {} » de {} mal formé : {}", m.type(), server, e.toString());
        }
    }

    // ───────────────────────────── Messages des serveurs ─────────────────────────────

    private void handle(ServerConnection from, String server, String type, JsonObject body) {
        switch (type) {
            case "hello" -> {
                String mode = body.get("mode").getAsString();
                boolean wasComplete = networkComplete();
                if (!mode.equals(roles.put(server, mode))) {
                    logger.info("XSMP : le serveur « {} » s'est présenté : c'est {}.", server, LOBBY.equals(mode) ? "le lobby" : "un serveur de survie (SMP)");
                    if (!wasComplete && networkComplete()) {
                        logger.info("XSMP : réseau complet, le lobby et le SMP sont reconnus.");
                    }
                    dirty = true;
                    broadcastServers(true);
                }
            }
            case "status" -> {
                statuses.put(server, body);
                dirty = true;
                broadcastServers(false);
            }
            case "connect" -> {
                Player p = proxy.getPlayer(UUID.fromString(body.get("player").getAsString())).orElse(null);
                Optional<RegisteredServer> target = resolve(body.get("target").getAsString());
                if (p != null && target.isPresent()) {
                    returns.remove(p.getUniqueId());
                    p.createConnectionRequest(target.get()).connectWithIndication();
                } else if (p != null) {
                    toPlayer(p, Component.text("Ce serveur n'est pas disponible pour le moment.", NamedTextColor.RED));
                }
            }
            case "to-lobby" -> {
                Optional<RegisteredServer> lobby = lobby();
                boolean back = body.has("back") && body.get("back").getAsBoolean();
                String reason = body.has("reason") ? body.get("reason").getAsString() : "";
                for (JsonElement e : body.getAsJsonArray("players")) {
                    Player p = proxy.getPlayer(UUID.fromString(e.getAsString())).orElse(null);
                    if (p == null || lobby.isEmpty()) {
                        continue;
                    }
                    if (back) {
                        returns.put(p.getUniqueId(), new Return(server, System.currentTimeMillis()));
                        dirty = true;
                    }
                    p.createConnectionRequest(lobby.get()).connect().thenAccept(result -> {
                        if (result.isSuccessful() && !reason.isEmpty()) {
                            toPlayer(p, Component.text(reason, NamedTextColor.GOLD));
                        }
                    });
                }
            }
            case "inv-snap" -> storeInventories(body);
            case "inv-ask" -> answerInventories(from, body);
            case "stay" -> {
                if (returns.remove(UUID.fromString(body.get("player").getAsString())) != null) {
                    dirty = true;
                }
            }
            case "friends-put" -> {
                friendsDoc = body.get("doc").getAsString();
                friendsRev++;
                dirty = true;
                JsonObject out = new JsonObject();
                out.addProperty("rev", friendsRev);
                out.addProperty("doc", friendsDoc);
                for (RegisteredServer s : proxy.getAllServers()) {
                    if (!name(s).equals(server)) {
                        send(s, "friends", out);
                    }
                }
                JsonObject ack = new JsonObject();
                ack.addProperty("rev", friendsRev);
                send(from, "friends-rev", ack);
            }
            case "friends-get" -> {
                JsonObject out = new JsonObject();
                out.addProperty("rev", friendsRev);
                out.addProperty("doc", friendsDoc);
                send(from, "friends", out);
            }
            case "to-player" -> {
                Player p = proxy.getPlayer(UUID.fromString(body.get("player").getAsString())).orElse(null);
                if (p != null) {
                    p.getCurrentServer().ifPresent(sc -> send(sc, body.get("type").getAsString(), body.getAsJsonObject("body")));
                }
            }
            case "to-server" -> {
                String target = body.get("target").getAsString();
                boolean queue = body.has("queue") && body.get("queue").getAsBoolean();
                String t = body.get("type").getAsString();
                JsonObject b = body.getAsJsonObject("body");
                for (RegisteredServer s : proxy.getAllServers()) {
                    String n = name(s);
                    boolean match = target.equals("@all") ? !n.equals(server)
                            : target.startsWith("@") ? target.substring(1).equals(role(n)) : target.equals(n);
                    if (match) {
                        deliver(s, t, b, queue);
                    }
                }
            }
            default -> {
                // type inconnu (XSMP plus récent sur un serveur) : ignoré
            }
        }
    }
}
