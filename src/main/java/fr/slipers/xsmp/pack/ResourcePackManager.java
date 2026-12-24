package fr.slipers.xsmp.pack;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pack de ressources du plugin (badges, emojis), obligatoire et envoyé à chaque connexion.
 * Le zip est construit à la compilation (identique partout) et hébergé :
 * <ul>
 *     <li>GITHUB : sur le repo public Slipers/XSMP-pack (rien à ouvrir sur le panel) ;</li>
 *     <li>SERVEUR : par un mini serveur web intégré, sur un port en plus ;</li>
 *     <li>URL : à l'adresse de ton choix.</li>
 * </ul>
 */
public final class ResourcePackManager implements Listener {

    public enum Hosting {
        GITHUB, SERVEUR, URL;

        static Hosting parse(String value) {
            String v = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
            return switch (v) {
                case "SERVEUR", "SERVER", "INTEGRE", "LOCAL" -> SERVEUR;
                case "URL", "EXTERNE", "EXTERNAL" -> URL;
                default -> GITHUB;
            };
        }
    }

    /** Fichier ajouté au jar par la tâche Gradle packZip. */
    private static final String ZIP_RESOURCE = "xsmp-pack.zip";

    private final XSMPPlugin plugin;
    private final Map<UUID, String> hostnames = new ConcurrentHashMap<>();
    private volatile byte[] zip;
    private volatile String sha1;
    /** Toujours le même : une nouvelle version du pack prend la place de l'ancienne chez le joueur. */
    private final UUID packId = UUID.nameUUIDFromBytes("xsmp-pack".getBytes());
    private volatile Hosting hosting = Hosting.GITHUB;
    private volatile String url;
    private HttpServer server;
    private ExecutorService executor;
    private volatile boolean enabled;
    private volatile String problem;
    private volatile String status = "";

    public ResourcePackManager(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public String sha1() {
        return sha1;
    }

    public int size() {
        return zip == null ? 0 : zip.length;
    }

    public Hosting hosting() {
        return hosting;
    }

    /** Résultat de la dernière vérification (texte pour /xsmp pack). */
    public String status() {
        return status;
    }

    /** Problème de configuration à signaler aux admins (ou null). */
    public String problem() {
        return problem;
    }

    public void start() {
        enabled = plugin.getConfig().getBoolean("resource-pack.enabled", true);
        problem = null;
        status = "";
        if (!enabled) {
            return;
        }
        try (InputStream in = plugin.getResource(ZIP_RESOURCE)) {
            if (in == null) {
                throw new IOException(ZIP_RESOURCE + " absent du jar");
            }
            zip = in.readAllBytes();
            sha1 = sha1(zip);
        } catch (IOException e) {
            plugin.getLogger().severe("Impossible de lire le pack de ressources : " + e.getMessage());
            enabled = false;
            return;
        }
        try {
            Files.write(new File(plugin.getDataFolder(), "xsmp-pack.zip").toPath(), zip);
        } catch (IOException e) {
            plugin.getLogger().warning("Impossible d'écrire xsmp-pack.zip : " + e.getMessage());
        }

        hosting = Hosting.parse(plugin.getConfig().getString("resource-pack.hosting", "GITHUB"));
        switch (hosting) {
            case GITHUB -> {
                String repo = plugin.getConfig().getString("resource-pack.github-repository", "Slipers/XSMP-pack").trim();
                url = "https://raw.githubusercontent.com/" + repo + "/main/packs/" + sha1 + ".zip";
                verifyRemote(url, true);
            }
            case URL -> {
                url = plugin.getConfig().getString("resource-pack.url", "").trim();
                if (url.isEmpty()) {
                    problem = "resource-pack.hosting est sur URL mais resource-pack.url est vide";
                    plugin.getLogger().warning("Pack de ressources : " + problem);
                } else {
                    verifyRemote(url, false);
                }
            }
            case SERVEUR -> {
                url = null;
                startServer();
                status = server != null ? "serveur intégré actif sur le port " + port() : "serveur intégré arrêté";
            }
        }
        plugin.getLogger().info("Pack de ressources prêt (" + zip.length / 1024 + " Ko, sha1 " + sha1.substring(0, 10) + ", hébergement "
                + hosting + (hosting == Hosting.SERVEUR && server != null ? " sur le port " + port() : "") + ")");
    }

    /**
     * Télécharge le pack hébergé pour vérifier qu'il est bien en ligne. En GITHUB, il doit être identique
     * au pack du plugin ; en URL, on prend le hash du fichier téléchargé (pack personnalisé possible).
     */
    private void verifyRemote(String target, boolean mustMatch) {
        String expected = sha1;
        CompletableFuture.runAsync(() -> {
            try (HttpClient client = HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(10))
                    .build()) {
                HttpResponse<byte[]> response = client.send(HttpRequest.newBuilder(URI.create(target))
                        .timeout(Duration.ofSeconds(30))
                        .header("User-Agent", "XSMP-Plugin")
                        .GET().build(), HttpResponse.BodyHandlers.ofByteArray());
                if (response.statusCode() != 200) {
                    report("le pack n'est pas en ligne (HTTP " + response.statusCode() + ") : " + target
                            + (mustMatch ? " — publie-le avec scripts/release.ps1" : ""));
                    return;
                }
                String remote = sha1(response.body());
                if (remote.equals(expected)) {
                    status = "en ligne et vérifié";
                } else if (mustMatch) {
                    report("le pack en ligne ne correspond pas à celui du plugin (sha1 " + remote.substring(0, 10) + ")");
                } else {
                    // Pack personnalisé : on envoie le hash du fichier réellement hébergé
                    sha1 = remote;
                    status = "en ligne (pack personnalisé, sha1 " + remote.substring(0, 10) + ")";
                }
            } catch (IOException | InterruptedException | IllegalArgumentException e) {
                report("impossible de vérifier le pack en ligne (" + e.getClass().getSimpleName() + " : " + e.getMessage() + ")");
            }
        });
    }

    private void report(String message) {
        problem = message;
        status = message;
        plugin.getLogger().warning("Pack de ressources : " + message);
    }

    private static String sha1(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public void shutdown() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    public void reload() {
        shutdown();
        start();
    }

    private int port() {
        return plugin.getConfig().getInt("resource-pack.port", 25566);
    }

    private void startServer() {
        try {
            executor = Executors.newFixedThreadPool(2, r -> {
                Thread t = new Thread(r, "XSMP-Pack");
                t.setDaemon(true);
                return t;
            });
            server = HttpServer.create(new InetSocketAddress(port()), 0);
            server.createContext("/", this::handle);
            server.setExecutor(executor);
            server.start();
        } catch (IOException e) {
            server = null;
            problem = "le port " + port() + " est indisponible (" + e.getMessage() + "). Change resource-pack.port dans config.yml";
            plugin.getLogger().severe("Pack de ressources : " + problem);
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            if (!path.startsWith("/xsmp-pack") || !(method.equals("GET") || method.equals("HEAD"))) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "application/zip");
            exchange.getResponseHeaders().set("Cache-Control", "no-cache");
            if (method.equals("HEAD")) {
                exchange.sendResponseHeaders(200, -1);
                return;
            }
            exchange.sendResponseHeaders(200, zip.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(zip);
            }
        } finally {
            exchange.close();
        }
    }

    /** URL du pack pour ce joueur, ou null. */
    public String urlFor(Player player) {
        if (hosting != Hosting.SERVEUR) {
            return url == null || url.isEmpty() ? null : url;
        }
        if (server == null) {
            return null;
        }
        String host = plugin.getConfig().getString("resource-pack.host", "").trim();
        if (host.isEmpty()) {
            host = hostnames.get(player.getUniqueId());
        }
        if (host == null || host.isEmpty()) {
            host = Bukkit.getIp();
        }
        if (host == null || host.isEmpty()) {
            return null;
        }
        if (host.contains(":") && !host.startsWith("[")) {
            host = "[" + host + "]";
        }
        return "http://" + host + ":" + port() + "/xsmp-pack-" + sha1.substring(0, 10) + ".zip";
    }

    /** Après une installation à chaud : renvoie le pack aux joueurs connectés seulement s'il a changé. */
    public void resendIfChanged(String previousSha) {
        if (!enabled || sha1 == null || sha1.equals(previousSha) || Bukkit.getOnlinePlayers().isEmpty()) {
            return;
        }
        plugin.getLogger().info("Le pack de ressources a changé : envoi de la nouvelle version aux joueurs connectés.");
        Bukkit.getScheduler().runTaskLater(plugin, () -> Bukkit.getOnlinePlayers().forEach(p -> send(p, true)), 40L);
    }

    /**
     * Envoie le pack. Sans rien retirer de ce qu'il a déjà : en passant du lobby au SMP, le proxy sait alors qu'il a ce pack
     * et son jeu ne recharge pas toutes ses ressources.
     */
    public boolean send(Player player) {
        return send(player, false);
    }

    /** {@code fresh} : retire d'abord les packs déjà reçus (une version d'avant, sous un autre identifiant). */
    public boolean send(Player player, boolean fresh) {
        if (!enabled) {
            return false;
        }
        String target = urlFor(player);
        if (target == null) {
            if (hosting == Hosting.SERVEUR && server != null) {
                problem = "adresse publique inconnue : renseigne resource-pack.host dans config.yml";
            }
            plugin.getLogger().warning("Pack non envoyé à " + player.getName() + (problem != null ? " : " + problem : ""));
            return false;
        }
        ResourcePackRequest request = ResourcePackRequest.resourcePackRequest()
                .packs(ResourcePackInfo.resourcePackInfo(packId, URI.create(target), sha1))
                .required(plugin.getConfig().getBoolean("resource-pack.required", true))
                .replace(fresh)
                .prompt(Text.msg("pack-prompt"))
                .build();
        player.sendResourcePacks(request);
        return true;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        String hostname = event.getHostname();
        if (hostname == null || hostname.isEmpty()) {
            return;
        }
        // "play.exemple.fr:25565" -> "play.exemple.fr" ; "[::1]:25565" -> "::1"
        String host = hostname;
        if (host.startsWith("[")) {
            host = host.substring(1, Math.max(1, host.indexOf(']')));
        } else if (host.indexOf(':') == host.lastIndexOf(':') && host.contains(":")) {
            host = host.substring(0, host.indexOf(':'));
        }
        // Certains clients moddés ajoutent des marqueurs après un caractère nul
        int nul = host.indexOf('\0');
        if (nul >= 0) {
            host = host.substring(0, nul);
        }
        hostnames.put(event.getUniqueId(), host);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (enabled) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) {
                    send(player);
                }
            }, 5L);
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            String current = problem;
            if (current != null && player.isOnline() && player.hasPermission(Perms.ADMIN)) {
                Text.send(player, "<prefix><red>⚠ Pack de ressources : " + Text.escape(current) + "</red>");
            }
        }, 60L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        hostnames.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onStatus(PlayerResourcePackStatusEvent event) {
        if (!enabled || !event.getID().equals(packId)) {
            return;
        }
        Player player = event.getPlayer();
        boolean required = plugin.getConfig().getBoolean("resource-pack.required", true);
        switch (event.getStatus()) {
            case DECLINED -> {
                plugin.getLogger().info(player.getName() + " a refusé le pack de ressources.");
                if (required && !player.hasPermission(Perms.ADMIN)) {
                    player.kick(Text.msg("kick-pack-declined"));
                }
            }
            case FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD -> {
                String hint = hosting == Hosting.SERVEUR ? "vérifie que le port " + port() + " est bien ouvert" : "vérifie que le lien est accessible";
                plugin.getLogger().warning("Le pack n'a pas pu être chargé par " + player.getName() + " (" + event.getStatus()
                        + "). URL : " + urlFor(player) + " — " + hint + ".");
                // Un échec de téléchargement vient du serveur : par défaut on ne kick pas,
                // sinon plus personne ne pourrait jouer tant que le problème n'est pas réglé.
                boolean kick = required && plugin.getConfig().getBoolean("resource-pack.kick-on-failure", false);
                if (kick && !player.hasPermission(Perms.ADMIN)) {
                    player.kick(Text.msg("kick-pack-failed"));
                } else if (!player.hasPermission(Perms.ADMIN)) {
                    player.sendMessage(Text.msg("pack-failed"));
                } else {
                    Text.send(player, "<prefix><red>Le pack n'a pas pu être téléchargé (" + event.getStatus() + ") : " + hint + ". /xsmp pack");
                }
            }
            default -> {
            }
        }
    }
}
