package fr.slipers.xsmp.update;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.discord.DiscordEvent;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import fr.slipers.xsmp.Perms;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Mises à jour depuis les releases GitHub. La nouvelle version est téléchargée dans le dossier
 * plugins/update/, puis installée à chaud (sans redémarrer, voir {@link HotSwap}) ou au prochain démarrage.
 */
public final class Updater {

    public enum Status { UP_TO_DATE, UPDATE_AVAILABLE, DOWNLOADED, ALREADY_DOWNLOADED, DISABLED, ERROR }

    public record Result(Status status, String latest, String message) {
    }

    /** Boutons cliquables pour redémarrer, réutilisés dans plusieurs messages. */
    public static final String RESTART_BUTTONS =
            "<click:run_command:'/xsmp restart 30s'><hover:show_text:'<gray>Redémarrer dans 30 secondes'><gold>[Redémarrer dans 30 s]</gold></hover></click>"
                    + " <click:run_command:'/xsmp restart 5m'><hover:show_text:'<gray>Redémarrer dans 5 minutes'><yellow>[Dans 5 min]</yellow></hover></click>";

    private static final String JAR_NAME = "XSMP.jar";
    private static final String TEMP_NAME = ".XSMP.download";

    private final XSMPPlugin plugin;
    private final HttpClient http;
    private final ExecutorService executor;
    private volatile String pendingVersion;
    private volatile String availableVersion;
    private CompletableFuture<Result> running;
    private BukkitTask periodic;
    private BukkitTask scheduledSwap;
    private boolean swapping;
    private String lastDeferReason;

    public Updater(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "XSMP-Updater");
            t.setDaemon(true);
            return t;
        });
        // Retour à cette version après un échec d'installation à chaud : la mise à jour attend le redémarrage
        String failed = System.getProperty(HotSwap.PROP_FAILED);
        if (failed != null && Files.exists(updateFolder().resolve(JAR_NAME))) {
            pendingVersion = failed;
        }
    }

    public boolean hotReloadEnabled() {
        return plugin.getConfig().getBoolean("updater.hot-reload", true);
    }

    /** Vérification régulière (updater.check-interval-minutes) : une nouvelle release est installée peu après sa sortie. */
    public void start() {
        long minutes = plugin.getConfig().getLong("updater.check-interval-minutes", 10);
        if (minutes <= 0) {
            return;
        }
        long ticks = Math.max(1, minutes) * 60L * 20L;
        periodic = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!plugin.getConfig().getBoolean("updater.enabled", true) || plugin.restart().isScheduled()) {
                return;
            }
            check(true).thenAccept(result -> {
                if (result.status() == Status.DOWNLOADED || result.status() == Status.ALREADY_DOWNLOADED) {
                    Bukkit.getScheduler().runTask(plugin, () -> autoInstall(null));
                }
            });
        }, ticks, ticks);
    }

    /**
     * Après un téléchargement : installe la mise à jour à chaud dans quelques secondes si c'est possible.
     *
     * @return true si l'installation est programmée
     */
    public boolean autoInstall(CommandSender requester) {
        if (!hotReloadEnabled() || pendingVersion == null) {
            return false;
        }
        String reason = deferReason();
        if (reason != null) {
            if (!reason.equals(lastDeferReason)) {
                lastDeferReason = reason;
                plugin.getLogger().info("Installation à chaud de v" + pendingVersion + " reportée : " + reason + ".");
            }
            if (requester != null) {
                Text.send(requester, "<prefix><yellow>Installation à chaud impossible pour l'instant : " + Text.escape(reason)
                        + ".</yellow> <gray>Elle sera retentée automatiquement (ou faite au prochain redémarrage).");
            }
            return false;
        }
        if (scheduledSwap != null) {
            return true;
        }
        String version = pendingVersion;
        notifyAdmins("<prefix><aqua>⬆ Installation de XSMP <white>v" + version + "</white> dans 5 secondes</aqua> <gray>(sans redémarrage du serveur)...");
        scheduledSwap = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            scheduledSwap = null;
            String late = deferReason();
            if (late != null) {
                plugin.getLogger().info("Installation à chaud reportée : " + late + ".");
                return;
            }
            hotSwap(version);
        }, 100L);
        return true;
    }

    /** Raison d'attendre avant une installation à chaud (ou null si c'est le bon moment). */
    private String deferReason() {
        if (swapping) {
            return "installation déjà en cours";
        }
        if (pendingVersion != null && pendingVersion.equals(System.getProperty(HotSwap.PROP_FAILED))) {
            return "l'installation à chaud de cette version a déjà échoué";
        }
        if (!Files.exists(updateFolder().resolve(JAR_NAME))) {
            return "fichier de mise à jour introuvable";
        }
        if (plugin.restart().isScheduled()) {
            return "un redémarrage est prévu (il installera la mise à jour)";
        }
        if (plugin.backups().isRunning()) {
            return "une sauvegarde est en cours";
        }
        if (plugin.access().isUnplannedClosing()) {
            return "une fermeture est en cours";
        }
        var closing = plugin.access().nextClosing();
        if (closing.isPresent() && Duration.between(plugin.access().now(), closing.get()).toMinutes() < 5) {
            return "le serveur ferme dans moins de 5 minutes";
        }
        return null;
    }

    /**
     * Décharge cette version et charge la nouvelle (thread principal). Le code d'échange est pris dans le NOUVEAU jar.
     * Après l'appel, cette instance du plugin est désactivée : ne plus utiliser de classe de XSMP ici.
     */
    private void hotSwap(String version) {
        Path update = updateFolder().resolve(JAR_NAME);
        File work = new File(plugin.getDataFolder(), ".hotswap");
        Path loaderJar = work.toPath().resolve("loader-" + System.currentTimeMillis() + ".jar");
        URLClassLoader loader;
        Method swap;
        try {
            Files.createDirectories(work.toPath());
            Files.copy(update, loaderJar, StandardCopyOption.REPLACE_EXISTING);
            loader = new URLClassLoader("XSMP-HotSwap", new URL[]{loaderJar.toUri().toURL()}, Bukkit.class.getClassLoader());
            try {
                Class<?> type = Class.forName("fr.slipers.xsmp.update.HotSwap", true, loader);
                swap = type.getMethod("swap", Plugin.class, File.class, File.class);
            } catch (ReflectiveOperationException | LinkageError e) {
                loader.close();
                Files.deleteIfExists(loaderJar);
                plugin.getLogger().warning("XSMP v" + version + " ne sait pas s'installer à chaud : elle sera installée au prochain redémarrage.");
                notifyAdmins("<prefix><yellow>XSMP v" + version + " sera installée au prochain redémarrage.</yellow> " + RESTART_BUTTONS);
                System.setProperty(HotSwap.PROP_FAILED, version);
                return;
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Installation à chaud impossible : " + e.getMessage());
            return;
        }

        // État transmis à la nouvelle version
        System.setProperty(HotSwap.PROP_FROM, currentVersion());
        System.setProperty(HotSwap.PROP_TARGET, version);
        if (plugin.pack().sha1() != null) {
            System.setProperty(HotSwap.PROP_PACK, plugin.pack().sha1());
        }
        if (plugin.access().isFrozenByPlugin()) {
            System.setProperty(HotSwap.PROP_FROZEN, "true");
        }
        swapping = true;
        plugin.setHotSwapping(true);
        java.util.logging.Logger log = plugin.getLogger();
        String current = currentVersion();
        log.info("Installation à chaud de XSMP v" + version + " (v" + current + " va être déchargée)...");
        // En cas d'échec, c'est cette version qui garde la mise à jour pour le prochain redémarrage
        System.setProperty(HotSwap.PROP_KEEP, "true");
        try {
            swap.invoke(null, plugin, plugin.jarFile(), work);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            String message = cause.getMessage() == null || cause.getMessage().isBlank() ? cause.toString() : cause.getMessage();
            if (cause.getClass() == Exception.class) {
                // erreur déjà détaillée (avec sa trace) par HotSwap
                log.warning("Installation à chaud échouée (" + message + ")");
            } else {
                log.log(java.util.logging.Level.WARNING, "Installation à chaud échouée (" + message + ")", cause);
            }
        } catch (Throwable t) {
            log.log(java.util.logging.Level.WARNING, "Installation à chaud échouée : " + t, t);
        } finally {
            System.clearProperty(HotSwap.PROP_KEEP);
            // Le chargeur de cette version est fermé : seulement du code du JDK à partir d'ici
            try {
                loader.close();
            } catch (IOException ignored) {
                // rien
            }
        }
        if (!plugin.isEnabled()) {
            Plugin now = Bukkit.getPluginManager().getPlugin(plugin.getName());
            if (now == null || !now.isEnabled()) {
                log.severe("XSMP n'est plus actif après l'installation à chaud : redémarre le serveur (la mise à jour s'installera).");
            }
            return;
        }
        // Échec avant même le déchargement : cette version continue de tourner
        boolean rejected = System.getProperty(HotSwap.PROP_REJECTED) != null;
        System.clearProperty(HotSwap.PROP_REJECTED);
        swapping = false;
        plugin.setHotSwapping(false);
        System.clearProperty(HotSwap.PROP_FROM);
        System.clearProperty(HotSwap.PROP_TARGET);
        System.clearProperty(HotSwap.PROP_PACK);
        System.clearProperty(HotSwap.PROP_FROZEN);
        // Pas de nouvel essai à chaud pour cette version (jusqu'au redémarrage)
        System.setProperty(HotSwap.PROP_FAILED, version);
        if (rejected) {
            // Jar invalide : surtout pas installé par Paper au prochain redémarrage
            try {
                Files.deleteIfExists(update);
            } catch (IOException ignored) {
                // tant pis
            }
            pendingVersion = null;
            log.warning("XSMP v" + version + " a été refusée : v" + current + " reste en place.");
            return;
        }
        // Le jar est bon mais l'échange à chaud n'a pas marché ici : Paper l'installera au prochain redémarrage
        log.warning("XSMP v" + current + " reste en place ; v" + version + " sera installée au prochain redémarrage.");
        notifyAdmins("<prefix><yellow>L'installation à chaud de XSMP v" + version + " n'a pas marché (détails dans la console) :"
                + " elle sera installée au prochain redémarrage.</yellow> " + RESTART_BUTTONS);
    }

    private static void notifyAdmins(String message) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission(Perms.ADMIN)) {
                Text.send(p, message);
            }
        }
    }

    public String currentVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    /** Version téléchargée et en attente d'un redémarrage (ou null). */
    public String pendingVersion() {
        return pendingVersion;
    }

    public void shutdown() {
        if (periodic != null) {
            periodic.cancel();
            periodic = null;
        }
        if (scheduledSwap != null) {
            scheduledSwap.cancel();
            scheduledSwap = null;
        }
        executor.shutdownNow();
    }

    /** Supprime les fichiers temporaires d'une ancienne installation à chaud. */
    public void cleanup() {
        File[] files = new File(plugin.getDataFolder(), ".hotswap").listFiles((dir, name) -> name.startsWith("loader-") && name.endsWith(".jar"));
        if (files != null) {
            for (File f : files) {
                f.delete();
            }
        }
    }

    /** Vérifie (et télécharge si {@code download}) en arrière-plan. */
    public synchronized CompletableFuture<Result> check(boolean download) {
        if (running != null && !running.isDone()) {
            return running;
        }
        running = CompletableFuture.supplyAsync(() -> doCheck(download), executor);
        return running;
    }

    public CompletableFuture<Result> checkAndDownload() {
        return check(true);
    }

    public void startupCheck() {
        boolean download = plugin.getConfig().getBoolean("updater.download-on-startup", true);
        check(download).thenAccept(result -> {
            switch (result.status()) {
                case UP_TO_DATE -> plugin.getLogger().info("XSMP est à jour (v" + currentVersion() + ").");
                case UPDATE_AVAILABLE -> plugin.getLogger().warning("Nouvelle version disponible : v" + result.latest()
                        + " (tu as v" + currentVersion() + "). Tape /xsmp reload pour la télécharger.");
                case DOWNLOADED, ALREADY_DOWNLOADED -> Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!autoInstall(null)) {
                        plugin.getLogger().warning("XSMP v" + result.latest()
                                + " téléchargée : elle sera installée au prochain redémarrage (/xsmp restart 1m).");
                    }
                });
                case DISABLED -> plugin.getLogger().info("Vérification des mises à jour désactivée.");
                case ERROR -> plugin.getLogger().warning("Vérification des mises à jour impossible : " + result.message());
            }
        });
    }

    /** Prévient un admin à la connexion si une mise à jour attend. */
    public void notifyAdmin(Player player) {
        String pending = pendingVersion;
        if (pending != null) {
            Text.send(player, "<prefix><green>La mise à jour <white>v" + pending + "</white> est prête !</green> "
                    + (hotReloadEnabled() && !pending.equals(System.getProperty(HotSwap.PROP_FAILED))
                    ? "<gray>Elle s'installera toute seule dès que possible (ou au prochain redémarrage).</gray>"
                    : "<gray>Elle sera installée au prochain redémarrage.</gray><newline>" + RESTART_BUTTONS));
        } else if (availableVersion != null) {
            Text.send(player, "<prefix><yellow>Nouvelle version <white>v" + availableVersion + "</white> disponible.</yellow> "
                    + "<click:run_command:'/xsmp reload'><hover:show_text:'<gray>Télécharger la mise à jour'><gold>[Télécharger]</gold></hover></click>");
        }
    }

    // ───────────────────────── Logique (thread de l'updater) ─────────────────────────

    private Result doCheck(boolean download) {
        if (!plugin.getConfig().getBoolean("updater.enabled", true)) {
            return new Result(Status.DISABLED, null, "désactivé dans config.yml (updater.enabled)");
        }
        String repo = plugin.getConfig().getString("updater.repository", "Slipers/XSMP").trim();
        String token = plugin.getConfig().getString("updater.token", "").trim();
        try {
            JsonObject release;
            try {
                release = latestRelease(repo, token);
            } catch (UpdateException e) {
                if (token.isEmpty() || !e.invalidToken) {
                    throw e;
                }
                // Le dépôt est public : un vieux token expiré ne doit pas bloquer les mises à jour
                plugin.getLogger().warning("Mises à jour : le token GitHub (updater.token) est invalide ou expiré, essai sans token. "
                        + "Tu peux le retirer de config.yml : il n'est plus nécessaire.");
                token = "";
                release = latestRelease(repo, token);
            }
            String latest = Version.clean(release.get("tag_name").getAsString());
            if (Version.compare(latest, currentVersion()) <= 0) {
                availableVersion = null;
                return new Result(Status.UP_TO_DATE, latest, null);
            }
            if (latest.equals(System.getProperty(HotSwap.PROP_FAILED)) && !Files.exists(updateFolder().resolve(JAR_NAME))) {
                return new Result(Status.ERROR, latest, "la v" + latest + " n'a pas pu s'installer (voir la console) : en attente d'une version corrigée");
            }
            if (latest.equals(pendingVersion) && Files.exists(updateFolder().resolve(JAR_NAME))) {
                return new Result(Status.ALREADY_DOWNLOADED, latest, null);
            }
            availableVersion = latest;
            if (!download) {
                return new Result(Status.UPDATE_AVAILABLE, latest, null);
            }
            JsonObject asset = findJarAsset(release);
            if (asset == null) {
                return new Result(Status.ERROR, latest, "la release v" + latest + " ne contient pas de fichier .jar");
            }
            downloadAsset(asset, token, latest);
            pendingVersion = latest;
            availableVersion = null;
            plugin.getLogger().info("XSMP v" + latest + " téléchargée dans " + updateFolder().resolve(JAR_NAME));
            if (!hotReloadEnabled()) {
                plugin.discord().send(DiscordEvent.UPDATE, "⬆️ Mise à jour XSMP v" + latest,
                        "Téléchargée : elle sera installée au prochain redémarrage du serveur.");
            }
            return new Result(Status.DOWNLOADED, latest, null);
        } catch (UpdateException e) {
            return new Result(Status.ERROR, null, e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(Status.ERROR, null, "interrompu");
        } catch (Exception e) {
            plugin.getLogger().log(Level.FINE, "Erreur de mise à jour", e);
            return new Result(Status.ERROR, null, e.getClass().getSimpleName() + (e.getMessage() == null ? "" : " : " + e.getMessage()));
        }
    }

    private HttpRequest.Builder request(URI uri, String token) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", "XSMP-Updater/" + currentVersion())
                .header("X-GitHub-Api-Version", "2022-11-28");
        if (token != null && !token.isEmpty()) {
            builder.header("Authorization", "Bearer " + token);
        }
        return builder;
    }

    /** API GitHub (option cachée updater.api-url, utile pour GitHub Enterprise ou les tests). */
    private URI apiBase() {
        String base = plugin.getConfig().getString("updater.api-url", "https://api.github.com").trim();
        return URI.create(base.endsWith("/") ? base : base + "/");
    }

    private JsonObject latestRelease(String repo, String token) throws IOException, InterruptedException, UpdateException {
        URI uri = apiBase().resolve("repos/" + repo + "/releases/latest");
        HttpResponse<String> response = http.send(
                request(uri, token).header("Accept", "application/vnd.github+json").GET().build(),
                HttpResponse.BodyHandlers.ofString());
        switch (response.statusCode()) {
            case 200 -> {
                return JsonParser.parseString(response.body()).getAsJsonObject();
            }
            case 401 -> throw new UpdateException("token GitHub invalide ou expiré (updater.token dans config.yml)", true);
            case 403, 429 -> throw new UpdateException("accès refusé par GitHub (token sans droits ou limite d'API atteinte)");
            case 404 -> throw new UpdateException(token.isEmpty()
                    ? "repo " + repo + " introuvable (vérifie updater.repository ; s'il est privé, ajoute un token dans updater.token)"
                    : "aucune release trouvée sur " + repo + " (ou le token n'a pas accès à ce repo)");
            default -> throw new UpdateException("réponse inattendue de GitHub (code " + response.statusCode() + ")");
        }
    }

    private static JsonObject findJarAsset(JsonObject release) {
        JsonElement assets = release.get("assets");
        if (assets == null || !assets.isJsonArray()) {
            return null;
        }
        JsonArray array = assets.getAsJsonArray();
        JsonObject fallback = null;
        for (JsonElement element : array) {
            JsonObject asset = element.getAsJsonObject();
            String name = asset.get("name").getAsString();
            if (!name.endsWith(".jar") || name.contains("-sources") || name.contains("-javadoc")) {
                continue;
            }
            if (name.equalsIgnoreCase(JAR_NAME)) {
                return asset;
            }
            if (fallback == null) {
                fallback = asset;
            }
        }
        return fallback;
    }

    private void downloadAsset(JsonObject asset, String token, String expectedVersion)
            throws IOException, InterruptedException, UpdateException {
        Path folder = updateFolder();
        Files.createDirectories(folder);
        Path temp = folder.resolve(TEMP_NAME);
        Path target = folder.resolve(JAR_NAME);

        HttpResponse.BodyHandler<Path> handler = info -> info.statusCode() == 200
                ? HttpResponse.BodySubscribers.ofFile(temp, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)
                : HttpResponse.BodySubscribers.replacing(null);

        // URL de l'API (marche aussi pour un repo privé avec le token), puis redirection vers le stockage GitHub
        URI uri = URI.create(asset.get("url").getAsString());
        // Le token ne part que vers l'hôte de l'API, jamais vers une autre adresse
        boolean sameHost = uri.getHost() != null && uri.getHost().equalsIgnoreCase(apiBase().getHost());
        HttpResponse<Path> response = http.send(request(uri, sameHost ? token : null).header("Accept", "application/octet-stream").GET().build(), handler);
        int redirects = 0;
        while (response.statusCode() / 100 == 3 && redirects++ < 5) {
            String location = response.headers().firstValue("location")
                    .orElseThrow(() -> new UpdateException("redirection GitHub sans destination"));
            uri = uri.resolve(location);
            // Le lien de redirection est déjà signé : on n'envoie surtout pas le token ailleurs que sur GitHub
            response = http.send(HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofMinutes(2))
                    .header("User-Agent", "XSMP-Updater/" + currentVersion())
                    .header("Accept", "application/octet-stream")
                    .GET().build(), handler);
        }
        if (response.statusCode() != 200) {
            Files.deleteIfExists(temp);
            throw new UpdateException("téléchargement impossible (code " + response.statusCode() + ")");
        }

        try {
            validateJar(temp, expectedVersion);
        } catch (UpdateException | IOException e) {
            Files.deleteIfExists(temp);
            throw e;
        }
        try {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void validateJar(Path jar, String expectedVersion) throws IOException, UpdateException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry("plugin.yml");
            if (entry == null) {
                throw new UpdateException("le fichier téléchargé n'est pas un plugin valide");
            }
            YamlConfiguration yaml;
            try (Reader reader = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
                yaml = YamlConfiguration.loadConfiguration(reader);
            }
            if (!plugin.getName().equals(yaml.getString("name"))) {
                throw new UpdateException("le fichier téléchargé n'est pas XSMP (" + yaml.getString("name") + ")");
            }
            String version = yaml.getString("version", "?");
            if (!Version.clean(version).equals(expectedVersion)) {
                plugin.getLogger().warning("Version du jar téléchargé (" + version + ") différente du tag de la release (" + expectedVersion + ").");
            }
        } catch (java.util.zip.ZipException e) {
            throw new UpdateException("fichier téléchargé corrompu");
        }
    }

    private static Path updateFolder() {
        return Bukkit.getUpdateFolderFile().toPath();
    }

    private static final class UpdateException extends Exception {
        /** GitHub a refusé le token (401) : on peut réessayer sans. */
        final boolean invalidToken;

        UpdateException(String message) {
            this(message, false);
        }

        UpdateException(String message, boolean invalidToken) {
            super(message);
            this.invalidToken = invalidToken;
        }
    }
}
