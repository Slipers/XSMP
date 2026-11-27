package fr.slipers.xsmp.update;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.discord.DiscordEvent;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.IOException;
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
 * plugins/update/ : Paper l'installe automatiquement au prochain démarrage du serveur.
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
    }

    public String currentVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    /** Version téléchargée et en attente d'un redémarrage (ou null). */
    public String pendingVersion() {
        return pendingVersion;
    }

    public void shutdown() {
        executor.shutdownNow();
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
                case DOWNLOADED, ALREADY_DOWNLOADED -> plugin.getLogger().warning("XSMP v" + result.latest()
                        + " téléchargée : elle sera installée au prochain redémarrage (/xsmp restart 1m).");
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
                    + "<gray>Elle sera installée au prochain redémarrage.</gray><newline>" + RESTART_BUTTONS);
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
            JsonObject release = latestRelease(repo, token);
            String latest = Version.clean(release.get("tag_name").getAsString());
            if (Version.compare(latest, currentVersion()) <= 0) {
                availableVersion = null;
                return new Result(Status.UP_TO_DATE, latest, null);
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
            plugin.discord().send(DiscordEvent.UPDATE, "⬆️ Mise à jour XSMP v" + latest,
                    "Téléchargée : elle sera installée au prochain redémarrage du serveur.");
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
            case 401 -> throw new UpdateException("token GitHub invalide ou expiré (updater.token dans config.yml)");
            case 403, 429 -> throw new UpdateException("accès refusé par GitHub (token sans droits ou limite d'API atteinte)");
            case 404 -> throw new UpdateException(token.isEmpty()
                    ? "repo introuvable : il est privé, ajoute un token GitHub dans config.yml (updater.token)"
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
        UpdateException(String message) {
            super(message);
        }
    }
}
