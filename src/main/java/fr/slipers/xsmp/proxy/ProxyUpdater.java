package fr.slipers.xsmp.proxy;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.scheduler.ScheduledTask;
import fr.slipers.xsmp.update.Version;
import net.kyori.adventure.text.Component;
import org.slf4j.Logger;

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
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Mises à jour automatiques de XSMP sur le proxy : la dernière release GitHub est téléchargée et remplace le jar dans
 * {@code plugins/}. Velocity ne sait pas recharger un plugin : elle s'installe au prochain redémarrage du proxy (ou tout
 * de suite quand personne n'est connecté, si {@code restart-when-empty=true}).
 * <p>
 * Remplacer le jar pendant qu'il tourne est sans risque sous Linux : le fichier est remplacé d'un coup (renommage) et le
 * proxy garde l'ancien ouvert jusqu'à son arrêt. Sous Windows le jar est verrouillé : la nouvelle version est alors
 * laissée dans {@code plugins/xsmp/} pour être mise à la main.
 */
final class ProxyUpdater {

    private static final String JAR = "XSMP.jar";
    private static final String DEFAULT_REPO = "Slipers/XSMP";

    private final Object plugin;
    private final ProxyServer proxy;
    private final Logger logger;
    private final Path dataDir;
    private final Runnable changed;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    private final String current;
    private final Path jar;
    private boolean enabled = true;
    private long checkMinutes = 10;
    private boolean restartWhenEmpty;
    private String repository = DEFAULT_REPO;

    /** Version téléchargée, installée au prochain redémarrage du proxy. */
    private volatile String pending;
    private volatile boolean checking;
    private int emptyChecks;
    private ScheduledTask checkTask;
    private ScheduledTask restartTask;

    ProxyUpdater(Object plugin, ProxyServer proxy, Logger logger, Path dataDir, Runnable changed) {
        this.plugin = plugin;
        this.proxy = proxy;
        this.logger = logger;
        this.dataDir = dataDir;
        this.changed = changed;
        PluginContainer self = proxy.getPluginManager().fromInstance(plugin).orElse(null);
        this.current = self == null ? "0" : self.getDescription().getVersion().orElse("0");
        this.jar = self == null ? null : self.getDescription().getSource().orElse(null);
    }

    String current() {
        return current;
    }

    String pending() {
        return pending;
    }

    void start() {
        loadSettings();
        if (!enabled) {
            logger.info("XSMP : mises à jour automatiques du proxy coupées (plugins/xsmp/mise-a-jour.properties).");
            return;
        }
        checkTask = proxy.getScheduler().buildTask(plugin, this::check)
                .delay(1, TimeUnit.MINUTES).repeat(Math.max(1, checkMinutes), TimeUnit.MINUTES).schedule();
        if (restartWhenEmpty) {
            restartTask = proxy.getScheduler().buildTask(plugin, this::restartIfEmpty)
                    .delay(1, TimeUnit.MINUTES).repeat(1, TimeUnit.MINUTES).schedule();
        }
    }

    void shutdown() {
        if (checkTask != null) {
            checkTask.cancel();
        }
        if (restartTask != null) {
            restartTask.cancel();
        }
    }

    // ───────────────────────────── Réglages ─────────────────────────────

    private void loadSettings() {
        Path file = dataDir.resolve("mise-a-jour.properties");
        try {
            if (!Files.isRegularFile(file)) {
                Files.createDirectories(dataDir);
                Files.writeString(file, """
                        # Mises à jour automatiques de XSMP sur le proxy Velocity.
                        # La nouvelle version est téléchargée toute seule et s'installe au prochain redémarrage du proxy.

                        # false pour couper les mises à jour automatiques
                        enabled=true

                        # Toutes les combien de minutes regarder s'il y a une nouvelle version
                        check-minutes=10

                        # true : redémarrer le proxy tout seul pour installer la nouvelle version, quand personne n'est connecté.
                        # Seulement si ton panel relance le proxy quand il s'arrête (redémarrage automatique) !
                        restart-when-empty=false

                        # Dépôt GitHub des releases
                        repository=Slipers/XSMP
                        """, StandardCharsets.UTF_8);
            }
            Properties p = new Properties();
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                p.load(r);
            }
            enabled = Boolean.parseBoolean(p.getProperty("enabled", "true").trim());
            restartWhenEmpty = Boolean.parseBoolean(p.getProperty("restart-when-empty", "false").trim());
            repository = p.getProperty("repository", DEFAULT_REPO).trim();
            if (!repository.matches("[\\w.-]+/[\\w.-]+")) {
                logger.warn("XSMP : repository « {} » invalide dans mise-a-jour.properties, on garde {}.", repository, DEFAULT_REPO);
                repository = DEFAULT_REPO;
            }
            try {
                checkMinutes = Long.parseLong(p.getProperty("check-minutes", "10").trim());
            } catch (NumberFormatException e) {
                checkMinutes = 10;
            }
        } catch (IOException e) {
            logger.warn("XSMP : mise-a-jour.properties illisible ({}), réglages par défaut.", e.toString());
        }
    }

    // ───────────────────────────── Vérification ─────────────────────────────

    private void check() {
        if (checking) {
            return;
        }
        checking = true;
        try {
            JsonObject release = latestRelease();
            if (release == null) {
                return;
            }
            String latest = Version.clean(release.get("tag_name").getAsString());
            if (Version.compare(latest, current) <= 0) {
                return;
            }
            if (pending != null && Version.compare(latest, pending) <= 0) {
                return; // déjà téléchargée
            }
            String url = null;
            for (JsonElement e : release.getAsJsonArray("assets")) {
                JsonObject a = e.getAsJsonObject();
                if (JAR.equals(a.get("name").getAsString())) {
                    url = a.get("url").getAsString();
                }
            }
            if (url == null) {
                logger.warn("XSMP : la release v{} n'a pas de {} ; mise à jour du proxy remise à plus tard.", latest, JAR);
                return;
            }
            install(latest, URI.create(url));
        } catch (IOException e) {
            logger.warn("XSMP : mise à jour du proxy impossible pour le moment ({}).", e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            logger.warn("XSMP : réponse de GitHub inattendue pour la mise à jour du proxy ({}).", e.toString());
        } finally {
            checking = false;
        }
    }

    private HttpRequest.Builder request(URI uri) {
        return HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMinutes(2))
                .header("User-Agent", "XSMP-Proxy-Updater/" + current);
    }

    private JsonObject latestRelease() throws IOException, InterruptedException {
        URI uri = URI.create("https://api.github.com/repos/" + repository + "/releases/latest");
        HttpResponse<String> r = http.send(request(uri).header("Accept", "application/vnd.github+json").GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return switch (r.statusCode()) {
            case 200 -> JsonParser.parseString(r.body()).getAsJsonObject();
            case 404 -> {
                logger.warn("XSMP : aucune release trouvée sur {} (mise à jour du proxy).", repository);
                yield null;
            }
            case 403, 429 -> null; // limite d'appels de GitHub : on réessaiera
            default -> throw new IOException("GitHub a répondu " + r.statusCode());
        };
    }

    /** Télécharge, vérifie, puis remplace le jar du proxy. */
    private void install(String version, URI asset) throws IOException, InterruptedException {
        Files.createDirectories(dataDir);
        Path temp = dataDir.resolve("XSMP-" + version + ".jar.tmp");
        HttpResponse.BodyHandler<Path> handler = info -> info.statusCode() == 200
                ? HttpResponse.BodySubscribers.ofFile(temp, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)
                : HttpResponse.BodySubscribers.replacing(null);
        URI uri = asset;
        HttpResponse<Path> response = http.send(request(uri).header("Accept", "application/octet-stream").GET().build(), handler);
        int redirects = 0;
        while (response.statusCode() / 100 == 3 && redirects++ < 5) {
            String location = response.headers().firstValue("location").orElseThrow(() -> new IOException("redirection sans destination"));
            uri = uri.resolve(location);
            response = http.send(request(uri).header("Accept", "application/octet-stream").GET().build(), handler);
        }
        if (response.statusCode() != 200) {
            Files.deleteIfExists(temp);
            throw new IOException("téléchargement refusé (code " + response.statusCode() + ")");
        }
        try {
            validate(temp, version);
        } catch (IOException e) {
            Files.deleteIfExists(temp);
            throw e;
        }
        if (jar == null || !Files.isRegularFile(jar)) {
            keepAside(temp, version, "jar du proxy introuvable");
            return;
        }
        try {
            try {
                Files.move(temp, jar, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, jar, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            keepAside(temp, version, e.getMessage());
            return;
        }
        pending = version;
        logger.info("XSMP v{} téléchargée : elle sera installée au prochain redémarrage du proxy{}.", version,
                restartWhenEmpty ? " (tout seul dès que personne n'est connecté)" : "");
        changed.run();
    }

    /** Jar verrouillé (Windows) : la nouvelle version attend dans plugins/xsmp/, à mettre à la main. */
    private void keepAside(Path temp, String version, String why) throws IOException {
        Path aside = dataDir.resolve("XSMP-" + version + ".jar");
        Files.move(temp, aside, StandardCopyOption.REPLACE_EXISTING);
        pending = version;
        logger.warn("XSMP v{} téléchargée dans {} mais pas installée ({}) : remplace plugins/{} par ce fichier, puis redémarre le proxy.",
                version, aside, why, jar == null ? JAR : jar.getFileName());
        changed.run();
    }

    /** Le fichier est-il bien un XSMP pour Velocity ? */
    private void validate(Path file, String version) throws IOException {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            ZipEntry entry = zip.getEntry("velocity-plugin.json");
            if (entry == null || zip.getEntry("plugin.yml") == null) {
                throw new IOException("le fichier téléchargé n'est pas XSMP");
            }
            JsonObject meta;
            try (Reader r = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
                meta = JsonParser.parseReader(r).getAsJsonObject();
            }
            if (!"xsmp".equals(meta.has("id") ? meta.get("id").getAsString() : null)) {
                throw new IOException("le fichier téléchargé n'est pas XSMP");
            }
            String v = meta.has("version") ? meta.get("version").getAsString() : "?";
            if (!Version.clean(v).equals(version)) {
                logger.warn("XSMP : version du jar téléchargé ({}) différente de la release ({}).", v, version);
            }
        } catch (java.util.zip.ZipException e) {
            throw new IOException("fichier téléchargé corrompu");
        } catch (RuntimeException e) {
            throw new IOException("fichier téléchargé illisible (" + e.getMessage() + ")");
        }
    }

    /** Option restart-when-empty : personne depuis 2 minutes → arrêt (le panel relance le proxy, avec la nouvelle version). */
    private void restartIfEmpty() {
        if (pending == null || !jarInstalled()) {
            emptyChecks = 0;
            return;
        }
        if (proxy.getPlayerCount() > 0) {
            emptyChecks = 0;
            return;
        }
        if (++emptyChecks >= 2) {
            logger.info("XSMP : personne n'est connecté, redémarrage du proxy pour installer XSMP v{}.", pending);
            proxy.shutdown(Component.text("Redémarrage du proxy pour une mise à jour."));
        }
    }

    /** La nouvelle version est-elle bien à la place du jar (et pas laissée de côté) ? */
    private boolean jarInstalled() {
        return jar != null && !Files.exists(dataDir.resolve("XSMP-" + pending + ".jar"));
    }
}
