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

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.logging.Level;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Pack de ressources du plugin (badges, emojis) : construit depuis le jar, servi par un mini serveur web
 * intégré (ou une URL externe), envoyé à chaque connexion et obligatoire.
 */
public final class ResourcePackManager implements Listener {

    private static final String PREFIX = "pack/";
    /** Date fixe dans le zip : le hash ne change que si le contenu change. */
    private static final long FIXED_TIME = 315532800000L;

    private final XSMPPlugin plugin;
    private final Map<UUID, String> hostnames = new ConcurrentHashMap<>();
    private byte[] zip;
    private String sha1;
    private UUID packId;
    private HttpServer server;
    private ExecutorService executor;
    private volatile boolean enabled;
    private String problem;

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

    public boolean isServing() {
        return server != null;
    }

    /** Problème de configuration à signaler aux admins (ou null). */
    public String problem() {
        return problem;
    }

    public void start() {
        enabled = plugin.getConfig().getBoolean("resource-pack.enabled", true);
        problem = null;
        if (!enabled) {
            return;
        }
        try {
            buildZip();
        } catch (IOException | NoSuchAlgorithmException e) {
            plugin.getLogger().log(Level.SEVERE, "Impossible de construire le pack de ressources", e);
            enabled = false;
            return;
        }
        try {
            Files.write(new File(plugin.getDataFolder(), "xsmp-pack.zip").toPath(), zip);
        } catch (IOException e) {
            plugin.getLogger().warning("Impossible d'écrire xsmp-pack.zip : " + e.getMessage());
        }
        if (externalUrl().isEmpty()) {
            startServer();
        }
        plugin.getLogger().info("Pack de ressources prêt (" + zip.length / 1024 + " Ko, sha1 " + sha1.substring(0, 10) + ")"
                + (server != null ? ", servi sur le port " + port() : externalUrl().isEmpty() ? "" : ", URL externe"));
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

    private String externalUrl() {
        return plugin.getConfig().getString("resource-pack.url", "").trim();
    }

    private void buildZip() throws IOException, NoSuchAlgorithmException {
        Map<String, byte[]> files = new TreeMap<>();
        try (JarFile jar = new JarFile(plugin.jarFile())) {
            for (JarEntry entry : java.util.Collections.list(jar.entries())) {
                if (entry.isDirectory() || !entry.getName().startsWith(PREFIX)) {
                    continue;
                }
                try (InputStream in = jar.getInputStream(entry)) {
                    files.put(entry.getName().substring(PREFIX.length()), in.readAllBytes());
                }
            }
        }
        if (files.isEmpty()) {
            throw new IOException("aucun fichier pack/ dans le jar");
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> f : files.entrySet()) {
                ZipEntry entry = new ZipEntry(f.getKey());
                entry.setTime(FIXED_TIME);
                out.putNextEntry(entry);
                out.write(f.getValue());
                out.closeEntry();
            }
        }
        zip = bytes.toByteArray();
        sha1 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(zip));
        packId = UUID.nameUUIDFromBytes(("xsmp-pack-" + sha1).getBytes());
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

    /** URL du pack pour ce joueur (l'adresse qu'il a utilisée pour se connecter), ou null. */
    public String urlFor(Player player) {
        String external = externalUrl();
        if (!external.isEmpty()) {
            return external;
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

    public boolean send(Player player) {
        if (!enabled) {
            return false;
        }
        String url = urlFor(player);
        if (url == null) {
            problem = "adresse publique inconnue : renseigne resource-pack.host dans config.yml";
            plugin.getLogger().warning("Pack non envoyé à " + player.getName() + " : " + problem);
            return false;
        }
        ResourcePackRequest request = ResourcePackRequest.resourcePackRequest()
                .packs(ResourcePackInfo.resourcePackInfo(packId, URI.create(url), sha1))
                .required(plugin.getConfig().getBoolean("resource-pack.required", true))
                .replace(true)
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
        if (problem != null && player.hasPermission(Perms.ADMIN)) {
            Bukkit.getScheduler().runTaskLater(plugin, () ->
                    Text.send(player, "<prefix><red>⚠ Pack de ressources : " + Text.escape(problem) + "</red>"), 60L);
        }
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
                plugin.getLogger().warning("Le pack n'a pas pu être chargé par " + player.getName() + " (" + event.getStatus()
                        + "). URL : " + urlFor(player) + " — vérifie que le port " + port() + " est bien ouvert.");
                // Un échec de téléchargement vient du serveur (port fermé...) : par défaut on ne kick pas,
                // sinon plus personne ne pourrait jouer tant que le port n'est pas ouvert.
                boolean kick = required && plugin.getConfig().getBoolean("resource-pack.kick-on-failure", false);
                if (kick && !player.hasPermission(Perms.ADMIN)) {
                    player.kick(Text.msg("kick-pack-failed"));
                } else if (!player.hasPermission(Perms.ADMIN)) {
                    player.sendMessage(Text.msg("pack-failed"));
                } else {
                    Text.send(player, "<prefix><red>Le pack n'a pas pu être téléchargé (" + event.getStatus()
                            + "). Vérifie le port " + port() + " sur ton hébergeur : /xsmp pack");
                }
            }
            default -> {
            }
        }
    }
}
