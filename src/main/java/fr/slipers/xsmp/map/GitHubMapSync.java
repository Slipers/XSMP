package fr.slipers.xsmp.map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.slipers.xsmp.XSMPPlugin;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.scheduler.BukkitTask;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.regex.Pattern;

/**
 * Publie la carte de chaque joueur sur un dépôt GitHub public, affichée par une page statique (GitHub Pages) : le
 * serveur n'héberge plus rien. Chaque fichier est chiffré (AES-GCM) avec une clé tirée du lien privé du joueur, qui
 * ne quitte jamais son navigateur (elle est après le « # » de l'adresse). Le dépôt ne garde qu'un seul commit,
 * remplacé à chaque envoi, pour ne pas grossir avec le temps.
 */
final class GitHubMapSync {

    static final String DEFAULT_REPOSITORY = "Slipers/XSMP-cartes";
    static final String DEFAULT_VIEWER = "https://slipers.github.io/XSMP-web/carte/";
    private static final String API = "https://api.github.com";
    private static final Pattern REPO = Pattern.compile("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$");
    private static final Pattern BRANCH = Pattern.compile("^[A-Za-z0-9_.-]+(/[A-Za-z0-9_.-]+)*$");
    /** Un fichier remplacé reste encore ce temps : une page ouverte avec un ancien index peut encore le demander. */
    private static final long GRACE = 15 * 60_000L;
    /** Requêtes « qui créent du contenu » par heure : GitHub en tolère 500, on garde de la marge. */
    private static final int HOURLY_BUDGET = 420;

    /** Ce qu'on a déjà envoyé pour un joueur. */
    private static final class State {
        /** Identifiant du lien envoyé (change avec /carte nouveau). */
        String id;
        /** Empreinte du dernier index envoyé. */
        String index;
        /** « monde/rx/rz » → chemin du fichier de la région dans le dépôt. */
        Map<String, String> tiles = new HashMap<>();
        String name = "";
        /** Dernière position connue (gardée quand le joueur se déconnecte). */
        String world;
        double x;
        double z;
        float yaw;
        long seen;
    }

    private static final class SyncException extends Exception {
        final boolean pause;

        SyncException(String message, boolean pause) {
            super(message);
            this.pause = pause;
        }
    }

    private record Reply(int code, String body) {
    }

    private final XSMPPlugin plugin;
    private final ExploredMap map;
    private final File stateFile;
    private final SecureRandom random = new SecureRandom();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    private final Map<UUID, State> states = new ConcurrentHashMap<>();
    /** Fichiers remplacés → date du remplacement (supprimés après {@link #GRACE}). */
    private final Map<String, Long> retired = new ConcurrentHashMap<>();
    private final AtomicBoolean busy = new AtomicBoolean();
    private BukkitTask task;
    private volatile boolean soon;
    private volatile long lastAttempt;
    private volatile long pauseUntil;
    private volatile long lastSync;
    private volatile int lastUploads;
    private volatile int backlog;
    private volatile String error;

    GitHubMapSync(XSMPPlugin plugin, ExploredMap map, File root) {
        this.plugin = plugin;
        this.map = map;
        this.stateFile = new File(root, "github.yml");
    }

    // ───────────────────────────── Réglages ─────────────────────────────

    private FileConfiguration cfg() {
        return plugin.getConfig();
    }

    String repository() {
        return cfg().getString("map.github.repository", DEFAULT_REPOSITORY).strip();
    }

    String branch() {
        String b = cfg().getString("map.github.branch", "main").strip();
        return b.isEmpty() ? "main" : b;
    }

    private String token() {
        return cfg().getString("map.github.token", "").strip();
    }

    int intervalMinutes() {
        return Math.max(1, Math.min(60, cfg().getInt("map.github.interval", 5)));
    }

    String viewer() {
        String v = cfg().getString("map.github.viewer", DEFAULT_VIEWER).strip();
        return v.isEmpty() ? DEFAULT_VIEWER : v;
    }

    /** Jeton présent, dépôt et branche valides. */
    boolean configured() {
        return !token().isEmpty() && REPO.matcher(repository()).matches() && BRANCH.matcher(branch()).matches();
    }

    /** Ce qui manque pour envoyer (null si tout est prêt). */
    String setupProblem() {
        if (token().isEmpty()) {
            return "jeton GitHub manquant (map.github.token dans config.yml)";
        }
        if (!REPO.matcher(repository()).matches()) {
            return "dépôt invalide (map.github.repository, ex. : Slipers/XSMP-cartes)";
        }
        if (!BRANCH.matcher(branch()).matches()) {
            return "branche invalide (map.github.branch)";
        }
        return null;
    }

    /** Le lien de la carte d'un joueur : la page, puis (après « # », jamais envoyé à GitHub) le dépôt et le jeton. */
    String link(String token) {
        String b = branch();
        return viewer() + "#" + repository() + ("main".equals(b) ? "" : "@" + b) + "/" + token;
    }

    // ───────────────────────────── État (menus) ─────────────────────────────

    String error() {
        String setup = setupProblem();
        return setup != null ? setup : error;
    }

    long lastSync() {
        return lastSync;
    }

    int lastUploads() {
        return lastUploads;
    }

    int backlog() {
        return backlog;
    }

    boolean syncing() {
        return busy.get();
    }

    /** Envoyer dès que possible (nouveau lien, bouton du menu) plutôt qu'au prochain tour. */
    void requestSoon() {
        soon = true;
    }

    // ───────────────────────────── Démarrage / arrêt ─────────────────────────────

    void start() {
        stop();
        load();
        error = null;
        // Vérifie toutes les 20 s si un envoi est dû (hors du thread principal)
        task = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::tick, 600L, 400L);
    }

    void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    private void tick() {
        long now = System.currentTimeMillis();
        if (now < pauseUntil || busy.get()) {
            return;
        }
        boolean due = now - lastAttempt >= intervalMinutes() * 60_000L || (soon && now - lastAttempt >= 60_000L);
        if (!due) {
            return;
        }
        soon = false;
        lastAttempt = now;
        if (!busy.compareAndSet(false, true)) {
            return;
        }
        try {
            sync();
        } catch (SyncException e) {
            error = e.getMessage();
            if (e.pause) {
                pauseUntil = System.currentTimeMillis() + 15 * 60_000L;
            }
            plugin.getLogger().warning("Carte GitHub : " + e.getMessage());
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            error = "envoi impossible (" + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : " : " + e.getMessage()) + ")";
            plugin.getLogger().log(Level.WARNING, "Carte GitHub : " + error, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            busy.set(false);
        }
    }

    // ───────────────────────────── Envoi ─────────────────────────────

    private void sync() throws SyncException, IOException, InterruptedException, GeneralSecurityException {
        String problem = setupProblem();
        if (problem != null) {
            error = problem;
            return;
        }
        long now = System.currentTimeMillis();
        String repo = repository();
        int budget = Math.max(6, HOURLY_BUDGET * intervalMinutes() / 60 - 3);
        Map<UUID, String> links = map.linksSnapshot();

        Map<String, byte[]> uploads = new LinkedHashMap<>();
        Set<String> deletions = new HashSet<>();
        Set<String> retire = new HashSet<>();
        Map<UUID, State> next = new HashMap<>();
        int waiting = 0;

        // Liens supprimés : leurs fichiers partent tout de suite
        for (Map.Entry<UUID, State> e : states.entrySet()) {
            if (!links.containsKey(e.getKey())) {
                deletions.addAll(paths(e.getValue()));
            }
        }
        // Les joueurs connectés d'abord (leur position bouge), puis les autres
        List<UUID> order = new ArrayList<>(links.keySet());
        order.sort((a, b) -> Boolean.compare(map.position(b) != null, map.position(a) != null));
        for (UUID uuid : order) {
            String token = links.get(uuid);
            String id = id(token);
            byte[] key = key(token);
            State old = states.get(uuid);
            ExploredMap.Explored ex = map.peekExplored(uuid);
            if (ex == null) {
                // Fichier illisible pour l'instant : on ne touche à rien, on réessaiera
                if (old != null) {
                    next.put(uuid, old);
                }
                continue;
            }
            boolean renewed = old != null && old.id != null && !old.id.equals(id);
            if (renewed) {
                // Nouveau lien : l'ancien ne doit plus rien ouvrir
                deletions.addAll(paths(old));
            }
            Map<String, String> current = old == null || renewed ? Map.of() : old.tiles;
            State st = new State();
            st.id = id;
            st.index = old == null || renewed ? null : old.index;

            JsonArray worldsJson = new JsonArray();
            for (ExploredMap.MapWorld w : map.worldList()) {
                JsonArray regions = new JsonArray();
                for (long region : ex.regions(w.id())) {
                    int rx = ExploredMap.regionX(region);
                    int rz = ExploredMap.regionZ(region);
                    long modified = map.tileFile(w.id(), rx, rz).lastModified();
                    long[] bits = ex.bits(w.id(), region);
                    if (modified == 0 || bits == null) {
                        continue;
                    }
                    String rid = w.id() + "/" + rx + "/" + rz;
                    String version = modified + ":" + Integer.toHexString(Arrays.hashCode(bits));
                    String path = "t/" + hex(sha256("xsmp-carte:tuile:" + token + ":" + rid + ":" + version)).substring(0, 32) + ".bin";
                    String before = current.get(rid);
                    String use = before;
                    if (!path.equals(before)) {
                        if (budget > 1) {
                            byte[] png = map.maskedTile(bits, w.id(), rx, rz);
                            if (png != null) {
                                uploads.put(path, encrypt(png, key));
                                budget--;
                                use = path;
                                if (before != null) {
                                    retire.add(before);
                                }
                            }
                        } else {
                            waiting++;
                        }
                    }
                    if (use != null) {
                        st.tiles.put(rid, use);
                        JsonArray r = new JsonArray();
                        r.add(rx);
                        r.add(rz);
                        r.add(use);
                        regions.add(r);
                    }
                }
                JsonObject wj = new JsonObject();
                wj.addProperty("id", w.id());
                wj.addProperty("name", w.name());
                wj.addProperty("env", w.env());
                wj.add("regions", regions);
                worldsJson.add(wj);
            }
            // Régions qui ne sont plus sur la carte (monde retiré) : leurs fichiers partent après le délai
            for (Map.Entry<String, String> e : current.entrySet()) {
                if (!st.tiles.containsKey(e.getKey())) {
                    retire.add(e.getValue());
                }
            }

            String name = map.nameOf(uuid);
            st.name = name.isEmpty() && old != null ? old.name : name;
            ExploredMap.Pos pos = map.position(uuid);
            if (pos != null) {
                st.world = pos.world();
                st.x = Math.round(pos.x() * 10) / 10.0;
                st.z = Math.round(pos.z() * 10) / 10.0;
                st.yaw = Math.round(pos.yaw());
                st.seen = now;
            } else if (old != null) {
                st.world = old.world;
                st.x = old.x;
                st.z = old.z;
                st.yaw = old.yaw;
                st.seen = old.seen;
            }
            JsonObject index = new JsonObject();
            index.addProperty("v", 1);
            index.addProperty("name", st.name);
            index.add("worlds", worldsJson);
            if (st.world == null) {
                index.add("me", JsonNull.INSTANCE);
            } else {
                JsonObject me = new JsonObject();
                me.addProperty("world", st.world);
                me.addProperty("x", st.x);
                me.addProperty("z", st.z);
                me.addProperty("yaw", st.yaw);
                me.addProperty("online", pos != null);
                me.addProperty("at", st.seen);
                index.add("me", me);
            }
            com.google.gson.JsonArray friendsJson = new com.google.gson.JsonArray();
            for (ExploredMap.Marker m : map.friendMarkers(uuid)) {
                JsonObject f = new JsonObject();
                f.addProperty("name", m.name());
                f.addProperty("world", m.world());
                f.addProperty("x", Math.round(m.x()));
                f.addProperty("z", Math.round(m.z()));
                friendsJson.add(f);
            }
            index.add("friends", friendsJson);
            index.addProperty("chunks", ex.chunks());
            index.addProperty("every", intervalMinutes());
            String digest = hex(sha256(index.toString()));
            if (!digest.equals(st.index)) {
                if (budget > 0) {
                    index.addProperty("at", now);
                    uploads.put("i/" + id + ".bin", encrypt(index.toString().getBytes(StandardCharsets.UTF_8), key));
                    budget--;
                    st.index = digest;
                } else {
                    waiting++;
                }
            }
            next.put(uuid, st);
        }
        // Fichiers remplacés depuis assez longtemps
        Set<String> expired = new HashSet<>();
        for (Map.Entry<String, Long> e : retired.entrySet()) {
            if (now - e.getValue() > GRACE) {
                expired.add(e.getKey());
            }
        }
        deletions.addAll(expired);
        deletions.removeAll(uploads.keySet());

        if (!uploads.isEmpty() || !deletions.isEmpty()) {
            push(repo, uploads, deletions);
        }
        // Envoyé : on retient ce qui est en ligne
        states.clear();
        states.putAll(next);
        expired.forEach(retired::remove);
        for (String path : retire) {
            if (!deletions.contains(path)) {
                retired.putIfAbsent(path, now);
            }
        }
        backlog = waiting;
        lastUploads = uploads.size();
        lastSync = now;
        error = null;
        if (waiting > 0) {
            soon = true;
        }
        save();
    }

    /** Un commit sans parent (le dépôt ne garde que l'état actuel), qui remplace la branche. */
    private void push(String repo, Map<String, byte[]> uploads, Set<String> deletions)
            throws SyncException, IOException, InterruptedException {
        String token = token();
        String branch = branch();
        String baseTree = null;
        boolean branchExists = true;
        Reply ref = call(token, "GET", "/repos/" + repo + "/git/ref/heads/" + branch, null);
        if (ref.code() == 409 || ref.code() == 404) {
            if (call(token, "GET", "/repos/" + repo, null).code() == 404) {
                throw new SyncException("dépôt " + repo + " introuvable (ou le jeton n'y a pas accès)", false);
            }
            if (ref.code() == 409) {
                // Dépôt vide : l'API Git a besoin d'un premier commit
                JsonObject readme = new JsonObject();
                readme.addProperty("message", "Dépôt des cartes XSMP");
                readme.addProperty("content", Base64.getEncoder().encodeToString(
                        "# Cartes XSMP\n\nCartes chiffrées des joueurs, lisibles seulement avec leur lien `/carte`.\n".getBytes(StandardCharsets.UTF_8)));
                readme.addProperty("branch", branch);
                expect(call(token, "PUT", "/repos/" + repo + "/contents/README.md", readme), repo, 201, 200);
                ref = call(token, "GET", "/repos/" + repo + "/git/ref/heads/" + branch, null);
            }
        }
        if (ref.code() == 404) {
            branchExists = false;
        } else {
            JsonObject r = expect(ref, repo, 200);
            String commit = r.getAsJsonObject("object").get("sha").getAsString();
            JsonObject c = expect(call(token, "GET", "/repos/" + repo + "/git/commits/" + commit, null), repo, 200);
            baseTree = c.getAsJsonObject("tree").get("sha").getAsString();
        }
        if (!deletions.isEmpty()) {
            // On ne supprime que ce qui existe vraiment (sinon GitHub refuse tout le commit)
            Set<String> existing = new HashSet<>();
            if (baseTree != null) {
                JsonObject tree = expect(call(token, "GET", "/repos/" + repo + "/git/trees/" + baseTree + "?recursive=1", null), repo, 200);
                for (JsonElement e : tree.getAsJsonArray("tree")) {
                    existing.add(e.getAsJsonObject().get("path").getAsString());
                }
            }
            deletions.retainAll(existing);
        }
        if (uploads.isEmpty() && deletions.isEmpty()) {
            return;
        }
        JsonArray entries = new JsonArray();
        for (Map.Entry<String, byte[]> e : uploads.entrySet()) {
            JsonObject blob = new JsonObject();
            blob.addProperty("content", Base64.getEncoder().encodeToString(e.getValue()));
            blob.addProperty("encoding", "base64");
            String sha = expect(call(token, "POST", "/repos/" + repo + "/git/blobs", blob), repo, 201).get("sha").getAsString();
            entries.add(entry(e.getKey(), sha));
        }
        for (String path : deletions) {
            entries.add(entry(path, null));
        }
        JsonObject tree = new JsonObject();
        if (baseTree != null) {
            tree.addProperty("base_tree", baseTree);
        }
        tree.add("tree", entries);
        String treeSha = expect(call(token, "POST", "/repos/" + repo + "/git/trees", tree), repo, 201).get("sha").getAsString();
        JsonObject commit = new JsonObject();
        commit.addProperty("message", "Cartes : " + uploads.size() + " fichier(s) envoyé(s), " + deletions.size() + " retiré(s)");
        commit.addProperty("tree", treeSha);
        commit.add("parents", new JsonArray());
        String commitSha = expect(call(token, "POST", "/repos/" + repo + "/git/commits", commit), repo, 201).get("sha").getAsString();
        JsonObject update = new JsonObject();
        update.addProperty("sha", commitSha);
        if (branchExists) {
            update.addProperty("force", true);
            expect(call(token, "PATCH", "/repos/" + repo + "/git/refs/heads/" + branch, update), repo, 200);
        } else {
            update.addProperty("ref", "refs/heads/" + branch);
            expect(call(token, "POST", "/repos/" + repo + "/git/refs", update), repo, 201);
        }
    }

    private static JsonObject entry(String path, String sha) {
        JsonObject o = new JsonObject();
        o.addProperty("path", path);
        o.addProperty("mode", "100644");
        o.addProperty("type", "blob");
        if (sha == null) {
            o.add("sha", JsonNull.INSTANCE);
        } else {
            o.addProperty("sha", sha);
        }
        return o;
    }

    private Reply call(String token, String method, String path, JsonObject body) throws IOException, InterruptedException {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(API + path))
                .timeout(Duration.ofSeconds(60))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "XSMP-carte");
        if (body == null) {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            b.header("Content-Type", "application/json");
            b.method(method, HttpRequest.BodyPublishers.ofString(body.toString()));
        }
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        return new Reply(r.statusCode(), r.body() == null ? "" : r.body());
    }

    private static JsonObject expect(Reply r, String repo, int... ok) throws SyncException {
        for (int code : ok) {
            if (r.code() == code) {
                try {
                    JsonElement e = JsonParser.parseString(r.body());
                    return e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
                } catch (RuntimeException e) {
                    return new JsonObject();
                }
            }
        }
        String body = r.body().toLowerCase(Locale.ROOT);
        throw switch (r.code()) {
            case 401 -> new SyncException("jeton GitHub invalide ou expiré (map.github.token)", false);
            case 403, 429 -> body.contains("rate limit") || r.code() == 429
                    ? new SyncException("limite de GitHub atteinte : nouvel essai dans 15 min", true)
                    : new SyncException("le jeton ne peut pas écrire sur " + repo + " : donne-lui « Contents : Read and write » sur ce dépôt", false);
            case 404 -> new SyncException("dépôt " + repo + " introuvable, ou le jeton n'y a pas accès", false);
            default -> new SyncException("GitHub a répondu " + r.code() + " (" + shorten(r.body()) + ")", false);
        };
    }

    private static String shorten(String s) {
        String t = s == null ? "" : s.replaceAll("\\s+", " ").strip();
        return t.length() > 140 ? t.substring(0, 139) + "…" : t;
    }

    private static Set<String> paths(State s) {
        Set<String> set = new HashSet<>(s.tiles.values());
        if (s.id != null) {
            set.add("i/" + s.id + ".bin");
        }
        return set;
    }

    // ───────────────────────────── Chiffrement ─────────────────────────────

    /** Nom public de la carte d'un lien (le jeton lui-même n'apparaît jamais dans le dépôt). */
    static String id(String token) {
        return hex(sha256("xsmp-carte:id:" + token)).substring(0, 32);
    }

    /** Clé AES-256 d'un lien. La page la recalcule à partir du jeton, dans le navigateur. */
    static byte[] key(String token) {
        return sha256("xsmp-carte:cle:" + token);
    }

    /** IV (12 octets) puis texte chiffré et tag AES-GCM, comme l'attend WebCrypto. */
    byte[] encrypt(byte[] plain, byte[] key) throws GeneralSecurityException {
        byte[] iv = new byte[12];
        random.nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        byte[] body = c.doFinal(plain);
        byte[] out = new byte[iv.length + body.length];
        System.arraycopy(iv, 0, out, 0, iv.length);
        System.arraycopy(body, 0, out, iv.length, body.length);
        return out;
    }

    static byte[] decrypt(byte[] data, byte[] key) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, data, 0, 12));
        return c.doFinal(data, 12, data.length - 12);
    }

    static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) {
            sb.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        }
        return sb.toString();
    }

    // ───────────────────────────── Fichier d'état ─────────────────────────────

    private void load() {
        states.clear();
        retired.clear();
        if (!stateFile.isFile()) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(stateFile);
        ConfigurationSection players = y.getConfigurationSection("joueurs");
        if (players != null) {
            for (String key : players.getKeys(false)) {
                ConfigurationSection s = players.getConfigurationSection(key);
                if (s == null) {
                    continue;
                }
                try {
                    State st = new State();
                    st.id = s.getString("id");
                    st.index = s.getString("index");
                    st.name = s.getString("nom", "");
                    for (String line : s.getStringList("tuiles")) {
                        int eq = line.indexOf('=');
                        if (eq > 0) {
                            st.tiles.put(line.substring(0, eq), line.substring(eq + 1));
                        }
                    }
                    String[] p = s.getString("position", "").split(";");
                    if (p.length == 5) {
                        st.world = p[0];
                        st.x = Double.parseDouble(p[1]);
                        st.z = Double.parseDouble(p[2]);
                        st.yaw = Float.parseFloat(p[3]);
                        st.seen = Long.parseLong(p[4]);
                    }
                    states.put(UUID.fromString(key), st);
                } catch (IllegalArgumentException ignored) {
                    // ligne invalide
                }
            }
        }
        for (String line : y.getStringList("anciens")) {
            int sep = line.lastIndexOf(';');
            if (sep > 0) {
                try {
                    retired.put(line.substring(0, sep), Long.parseLong(line.substring(sep + 1)));
                } catch (NumberFormatException ignored) {
                    // ligne invalide
                }
            }
        }
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Ce que la carte a déjà envoyé sur GitHub (ne pas modifier)."));
        for (Map.Entry<UUID, State> e : states.entrySet()) {
            State st = e.getValue();
            String p = "joueurs." + e.getKey() + ".";
            y.set(p + "id", st.id);
            y.set(p + "index", st.index);
            y.set(p + "nom", st.name);
            List<String> tiles = new ArrayList<>();
            st.tiles.forEach((k, v) -> tiles.add(k + "=" + v));
            y.set(p + "tuiles", tiles);
            if (st.world != null) {
                y.set(p + "position", st.world + ";" + st.x + ";" + st.z + ";" + st.yaw + ";" + st.seen);
            }
        }
        List<String> old = new ArrayList<>();
        retired.forEach((k, v) -> old.add(k + ";" + v));
        y.set("anciens", old);
        try {
            stateFile.getParentFile().mkdirs();
            y.save(stateFile);
        } catch (IOException e) {
            plugin.getLogger().warning("Carte GitHub : impossible d'enregistrer github.yml");
        }
    }
}
