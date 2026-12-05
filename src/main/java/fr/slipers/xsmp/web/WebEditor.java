package fr.slipers.xsmp.web;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.apply.Question;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.zip.GZIPOutputStream;

/**
 * Éditeur web du formulaire de candidature, façon LuckPerms :
 * <ol>
 *     <li>{@code /xsmp web} dépose le formulaire et les réglages des candidatures sur pastes.dev et donne un lien vers le site ;</li>
 *     <li>sur le site, l'admin modifie (avec un aperçu en direct) puis enregistre : le site dépose ses modifs et donne un code ;</li>
 *     <li>{@code /xsmp web <code>} affiche le récap des changements en jeu, avec [Appliquer] / [Annuler].</li>
 * </ol>
 * Le lien ne sert qu'une fois et expire (1 h par défaut). Aucune donnée de joueur ne part sur internet :
 * seulement les questions et les réglages (conditions de pastes.dev : pas de données personnelles).
 */
public final class WebEditor {

    /** Version du format échangé avec le site (le site refuse un format qu'il ne connaît pas). */
    public static final int FORMAT = 1;
    public static final int MAX_QUESTIONS = 21;
    public static final int MAX_CHOICES = 6;
    public static final int MAX_CHOICE_LENGTH = 30;
    public static final int MAX_QUESTION_LENGTH = 256;
    public static final int MAX_PAGES = 30;
    public static final int MAX_PAGE_LENGTH = 1024;
    private static final int MAX_DOWNLOAD = 1 << 20;
    private static final long CONFIRM_MS = 15 * 60_000L;

    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9]{3,40}");
    private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final String LINE = "<dark_gray><st>                                                            </st></dark_gray>";
    private static final String PINK = ApplicationManager.PINK;
    private static final String GREEN = ApplicationManager.GREEN;
    private static final String BLUE = ApplicationManager.BLUE;

    enum Kind { BOOL, INT, TEXT }

    /** Un réglage des candidatures modifiable sur le site (clé sous "applications." dans config.yml). */
    record Setting(String key, Kind kind, int min, int max, String label) {
        static Setting bool(String key, String label) {
            return new Setting(key, Kind.BOOL, 0, 1, label);
        }
    }

    static final List<Setting> SETTINGS = List.of(
            Setting.bool("enabled", "Candidatures activées"),
            Setting.bool("waiting-room.title", "Title « CANDIDATURE »"),
            Setting.bool("notify.title", "Title pour les admins"),
            Setting.bool("notify.sound", "Son pour les admins"),
            Setting.bool("accepted.title", "Title BIENVENUE"),
            Setting.bool("accepted.fireworks", "Feux d'artifice"),
            Setting.bool("accepted.announce", "Annonce au serveur"),
            new Setting("rules-delay", Kind.INT, 0, 300, "Temps de lecture du règlement (s)"),
            Setting.bool("rules-reaccept", "Réaccepter le règlement modifié"),
            Setting.bool("auto-refuse", "Refus automatique"),
            new Setting("auto-refuse-hours", Kind.INT, 0, 720, "Délai après un refus automatique (h)"),
            new Setting("default-refuse-hours", Kind.INT, 1, 720, "Délai de refus par défaut (h)"),
            new Setting("faction-chat-prefix", Kind.TEXT, 1, 3, "Préfixe du chat de faction"),
            new Setting("messages.welcome", Kind.TEXT, 1, 600, "Message d'accueil"),
            new Setting("messages.submitted-kick", Kind.TEXT, 1, 600, "Message après l'envoi"),
            new Setting("messages.rules-kick", Kind.TEXT, 1, 600, "Message si le règlement est refusé"));

    private record Session(String token, long expiresAt) {
    }

    /** Modifs téléchargées, en attente du clic sur [Appliquer]. */
    private record Pending(String code, String token, List<Question> questions, Map<String, Object> settings, long at) {
    }

    private final XSMPPlugin plugin;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final Gson gson = new GsonBuilder().disableHtmlEscaping().create();
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final Map<String, Pending> pending = new HashMap<>();

    public WebEditor(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    /** Info-bulle du bouton « Éditeur web » des menus du formulaire et des candidatures. */
    public static List<String> tooltip() {
        return List.of("<gray>Écris le formulaire et règle les", "<gray>candidatures depuis ton navigateur,", "<gray>avec un aperçu en direct.", "",
                "<dark_gray>Lien à usage unique, puis récap des", "<dark_gray>changements à valider dans le chat.", "",
                "<yellow>▸ Clic : recevoir le lien <dark_gray>(ou /xsmp web)");
    }

    // ───────────────────────────── Réglages (config.yml, section web-editor) ─────────────────────────────

    private FileConfiguration cfg() {
        return plugin.getConfig();
    }

    private String siteUrl() {
        return cfg().getString("web-editor.url", "https://slipers.github.io/XSMP-web/");
    }

    private String api() {
        String api = cfg().getString("web-editor.api", "https://api.pastes.dev/");
        return api.endsWith("/") ? api : api + "/";
    }

    private long expireMillis() {
        return Math.max(5, Math.min(24 * 60, cfg().getInt("web-editor.expire-minutes", 60))) * 60_000L;
    }

    private String userAgent() {
        return "XSMP/" + plugin.getPluginMeta().getVersion() + " (github.com/Slipers/XSMP-web)";
    }

    // ───────────────────────────── Commande /xsmp web ─────────────────────────────

    /** /xsmp web [code | confirmer <code> | annuler]. */
    public void command(CommandSender sender, String label, String[] args) {
        if (!sender.hasPermission(Perms.ADMIN)) {
            Text.send(sender, "<prefix><red>Réservé aux admins.");
            return;
        }
        String sub = args.length > 1 ? args[1] : "";
        switch (sub.toLowerCase(Locale.ROOT)) {
            case "" -> open(sender);
            case "confirmer", "confirm" -> confirm(sender, args.length > 2 ? args[2] : "");
            case "annuler", "cancel" -> cancel(sender);
            case "appliquer", "apply" -> fetch(sender, args.length > 2 ? args[2] : "");
            default -> fetch(sender, sub);
        }
    }

    /** Ouvre une session : dépose le formulaire et les réglages, puis donne le lien. */
    public void open(CommandSender sender) {
        purge();
        String token = token();
        long expires = System.currentTimeMillis() + expireMillis();
        String json = gson.toJson(export(token, expires));
        Text.send(sender, "<prefix><gray>Préparation de l'éditeur web...");
        upload(json).whenComplete((key, error) -> sync(() -> {
            if (error != null || key == null) {
                Text.send(sender, "<prefix><red>Impossible de joindre le service de partage (" + Text.escape(reason(error)) + "). Réessaie dans un instant.");
                plugin.getLogger().warning("Éditeur web : envoi impossible : " + reason(error));
                return;
            }
            sessions.put(token, new Session(token, expires));
            String url = siteUrl() + "#" + key;
            long minutes = expireMillis() / 60_000L;
            Text.send(sender, LINE);
            Text.send(sender, "  <gradient:#ffb347:#ff5e62><bold>✦ Éditeur web</bold></gradient> <dark_gray>· formulaire et réglages des candidatures");
            Text.send(sender, "");
            Text.send(sender, "  <click:open_url:'" + url + "'><hover:show_text:'<gray>Ouvre l’éditeur dans ton navigateur'>"
                    + "<" + GREEN + "><bold>[✎ Ouvrir l'éditeur]</bold></" + GREEN + "></hover></click>  <dark_gray>" + Text.escape(url));
            Text.send(sender, "");
            Text.send(sender, "  <gray>Quand tu enregistres, le site te donne une commande");
            Text.send(sender, "  <gray>à taper ici : <white>" + Text.escape("/xsmp web <code>") + "</white><gray>.");
            Text.send(sender, "  <dark_gray>Lien valable " + minutes + " min, une seule fois. Les menus en jeu restent dispo.");
            Text.send(sender, LINE);
            plugin.getLogger().info("Éditeur web ouvert par " + sender.getName() + " (" + key + ").");
        }));
    }

    /** Télécharge les modifs du site et affiche le récap à valider. */
    private void fetch(CommandSender sender, String code) {
        if (!KEY.matcher(code).matches()) {
            Text.send(sender, "<prefix><red>Code invalide. <gray>Copie la commande donnée par le site après « Enregistrer ».");
            return;
        }
        Text.send(sender, "<prefix><gray>Récupération des modifications...");
        download(code).whenComplete((body, error) -> sync(() -> {
            if (error != null || body == null) {
                Text.send(sender, "<prefix><red>Code introuvable ou service injoignable (" + Text.escape(reason(error)) + ").");
                return;
            }
            Pending edits;
            List<String> errors = new ArrayList<>();
            try {
                edits = parse(code, body, errors);
            } catch (RuntimeException e) {
                Text.send(sender, "<prefix><red>Ces données ne viennent pas de l'éditeur XSMP.");
                return;
            }
            if (edits == null) {
                Text.send(sender, "<prefix><red>Modifications refusées :");
                errors.stream().limit(8).forEach(e -> Text.send(sender, "<dark_gray>  • <red>" + Text.escape(e)));
                return;
            }
            Session session = sessions.get(edits.token());
            if (session == null) {
                Text.send(sender, "<prefix><red>Ce lien a déjà servi ou a expiré. <gray>Refais <white>/xsmp web</white> pour un nouveau lien "
                        + "<dark_gray>(tes modifs sont perdues, désolé)</dark_gray>.");
                return;
            }
            if (session.expiresAt() < System.currentTimeMillis()) {
                sessions.remove(edits.token());
                Text.send(sender, "<prefix><red>Ce lien a expiré. <gray>Refais <white>/xsmp web</white>.");
                return;
            }
            List<String> changes = describe(edits);
            if (changes.isEmpty()) {
                Text.send(sender, "<prefix><gray>Aucun changement par rapport au serveur.");
                return;
            }
            pending.put(owner(sender), edits);
            recap(sender, edits, changes);
        }));
    }

    private void recap(CommandSender sender, Pending edits, List<String> changes) {
        Text.send(sender, LINE);
        Text.send(sender, "  <" + PINK + "><bold>☰ Modifications de l'éditeur web</bold></" + PINK + "> <dark_gray>· " + changes.size() + " changement" + (changes.size() > 1 ? "s" : ""));
        int shown = Math.min(14, changes.size());
        for (int i = 0; i < shown; i++) {
            Text.send(sender, "  " + changes.get(i));
        }
        if (changes.size() > shown) {
            Text.send(sender, "  <dark_gray>... et " + (changes.size() - shown) + " autre(s)");
        }
        Object enable = edits.settings().get("enabled");
        if (Boolean.TRUE.equals(enable) && !plugin.applications().switchedOn()) {
            Text.send(sender, "  <gold>⚠ Les joueurs connectés sans candidature acceptée passeront en salle d'attente.");
        }
        Text.send(sender, "");
        Text.send(sender, "  <click:run_command:'/xsmp web confirmer " + edits.code() + "'><hover:show_text:'<gray>Enregistre ces changements sur le serveur'>"
                + "<" + GREEN + "><bold>[✔ Appliquer]</bold></" + GREEN + "></hover></click>   "
                + "<click:run_command:'/xsmp web annuler'><hover:show_text:'<gray>Ne rien changer'><red>[✖ Annuler]</red></hover></click>");
        Text.send(sender, LINE);
    }

    private void confirm(CommandSender sender, String code) {
        Pending edits = pending.get(owner(sender));
        if (edits == null || !edits.code().equals(code) || System.currentTimeMillis() - edits.at() > CONFIRM_MS) {
            pending.remove(owner(sender));
            Text.send(sender, "<prefix><red>Rien à appliquer. <gray>Retape la commande donnée par le site.");
            return;
        }
        Session session = sessions.remove(edits.token());
        if (session == null || session.expiresAt() < System.currentTimeMillis()) {
            pending.remove(owner(sender));
            Text.send(sender, "<prefix><red>Ce lien a déjà servi ou a expiré. <gray>Refais <white>/xsmp web</white>.");
            return;
        }
        pending.remove(owner(sender));
        int count = describe(edits).size();
        apply(edits);
        Text.send(sender, "<prefix><green>✔ Modifications appliquées <gray>(" + count + " changement" + (count > 1 ? "s" : "") + ").");
        if (sender instanceof Player p) {
            p.playSound(p.getLocation(), org.bukkit.Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.4f);
        }
        plugin.getLogger().info("Éditeur web : " + count + " changement(s) appliqué(s) par " + sender.getName() + ".");
    }

    private void cancel(CommandSender sender) {
        if (pending.remove(owner(sender)) != null) {
            Text.send(sender, "<prefix><gray>Modifications annulées : rien n'a changé. <dark_gray>(Le lien reste valable s'il n'a pas expiré.)");
        } else {
            Text.send(sender, "<prefix><gray>Rien à annuler.");
        }
    }

    // ───────────────────────────── Export / import ─────────────────────────────

    private JsonObject export(String token, long expires) {
        ApplicationManager apps = plugin.applications();
        JsonObject root = new JsonObject();
        root.addProperty("type", "xsmp-editor");
        root.addProperty("format", FORMAT);
        root.addProperty("version", plugin.getPluginMeta().getVersion());
        root.addProperty("session", token);
        root.addProperty("expires", expires);
        root.addProperty("server", cfg().getString("server-name", "<gold><bold>X SMP</bold></gold>"));
        root.addProperty("prefix", cfg().getString("messages.prefix", "<gold>XSMP</gold> <dark_gray>»</dark_gray> "));
        JsonObject limits = new JsonObject();
        limits.addProperty("questions", MAX_QUESTIONS);
        limits.addProperty("choices", MAX_CHOICES);
        limits.addProperty("choiceLength", MAX_CHOICE_LENGTH);
        limits.addProperty("questionLength", MAX_QUESTION_LENGTH);
        limits.addProperty("pages", MAX_PAGES);
        limits.addProperty("pageLength", MAX_PAGE_LENGTH);
        limits.addProperty("input", Question.INPUT_LIMIT);
        limits.addProperty("textMax", Question.INPUT_LIMIT * 5);
        root.add("limits", limits);
        root.add("form", questionsJson(apps.questions()));
        root.add("example", questionsJson(Question.defaults()));
        JsonObject settings = new JsonObject();
        current().forEach((k, v) -> settings.add(k, toJson(v)));
        root.add("settings", settings);
        return root;
    }

    private JsonArray questionsJson(List<Question> questions) {
        JsonArray array = new JsonArray();
        for (Question q : questions) {
            array.add(gson.toJsonTree(q.serialize()));
        }
        return array;
    }

    private static JsonElement toJson(Object v) {
        if (v instanceof Boolean b) {
            return new JsonPrimitive(b);
        }
        if (v instanceof Number n) {
            return new JsonPrimitive(n);
        }
        return new JsonPrimitive(String.valueOf(v));
    }

    /** Valeurs actuelles des réglages modifiables. */
    private Map<String, Object> current() {
        ApplicationManager apps = plugin.applications();
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("enabled", apps.enabled());
        map.put("waiting-room.title", apps.joinTitle());
        map.put("notify.title", apps.notifyTitle());
        map.put("notify.sound", apps.notifySound());
        map.put("accepted.title", apps.acceptedTitle());
        map.put("accepted.fireworks", apps.fireworks());
        map.put("accepted.announce", apps.announceAccepted());
        map.put("rules-delay", apps.rulesDelay());
        map.put("rules-reaccept", plugin.getConfig().getBoolean("applications.rules-reaccept", true));
        map.put("auto-refuse", apps.autoRefuse());
        map.put("auto-refuse-hours", apps.autoRefuseHours());
        map.put("default-refuse-hours", apps.defaultRefuseHours());
        map.put("faction-chat-prefix", apps.factionChatPrefix());
        map.put("messages.welcome", apps.welcomeText());
        map.put("messages.submitted-kick", apps.submittedKick());
        map.put("messages.rules-kick", apps.rulesKick());
        return map;
    }

    /** Lit et vérifie les modifs du site. Renvoie null (et remplit errors) si elles sont refusées. */
    Pending parse(String code, String body, List<String> errors) {
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        if (!"xsmp-edits".equals(str(root, "type"))) {
            throw new IllegalArgumentException("type");
        }
        if (!root.has("format") || root.get("format").getAsInt() != FORMAT) {
            errors.add("Version de l'éditeur différente de celle du plugin : recharge la page ou mets XSMP à jour.");
            return null;
        }
        String token = str(root, "session");
        List<Question> questions = parseQuestions(root.getAsJsonArray("form"), errors);
        Map<String, Object> settings = parseSettings(root.getAsJsonObject("settings"), errors);
        if (Boolean.TRUE.equals(settings.get("enabled")) && questions.isEmpty()) {
            errors.add("Impossible d'activer les candidatures avec un formulaire vide.");
        }
        if (!errors.isEmpty() || token == null) {
            if (token == null) {
                errors.add("Session manquante.");
            }
            return null;
        }
        return new Pending(code, token, questions, settings, System.currentTimeMillis());
    }

    static List<Question> parseQuestions(JsonArray array, List<String> errors) {
        List<Question> list = new ArrayList<>();
        if (array == null) {
            errors.add("Formulaire manquant.");
            return list;
        }
        if (array.size() > MAX_QUESTIONS) {
            errors.add("Trop de questions (" + array.size() + ", maximum " + MAX_QUESTIONS + ").");
            return list;
        }
        Set<String> ids = new HashSet<>();
        int n = 0;
        for (JsonElement el : array) {
            n++;
            if (!el.isJsonObject()) {
                errors.add("Question " + n + " : illisible.");
                continue;
            }
            JsonObject o = el.getAsJsonObject();
            String where = "Question " + n + " : ";
            Question.Type type;
            try {
                type = Question.Type.valueOf(Objects.requireNonNullElse(str(o, "type"), "").toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                errors.add(where + "type inconnu.");
                continue;
            }
            String text = Objects.requireNonNullElse(str(o, "text"), "").strip();
            if (text.isEmpty()) {
                errors.add(where + "le texte est vide.");
                continue;
            }
            if (text.length() > MAX_QUESTION_LENGTH) {
                errors.add(where + "texte trop long (" + MAX_QUESTION_LENGTH + " caractères max).");
                continue;
            }
            String id = str(o, "id");
            if (id == null || !ID.matcher(id).matches() || ids.contains(id)) {
                do {
                    id = Question.newId();
                } while (ids.contains(id));
            }
            ids.add(id);
            Question q = new Question(id, type, text);
            switch (type) {
                case TEXT -> {
                    int max = intOr(o, "max-length", Question.INPUT_LIMIT);
                    int min = intOr(o, "min-length", 1);
                    q.maxLength(max);
                    q.minLength(min);
                }
                case YES_NO -> {
                    for (int i : indexes(o)) {
                        if (i == 0 || i == 1) {
                            q.accepted().add(i);
                        }
                    }
                    if (q.accepted().size() == 2) {
                        q.accepted().clear();
                    }
                }
                case CHOICE -> {
                    JsonArray choices = o.has("choices") && o.get("choices").isJsonArray() ? o.getAsJsonArray("choices") : new JsonArray();
                    for (JsonElement c : choices) {
                        String choice = c.isJsonPrimitive() ? c.getAsString().strip() : "";
                        if (!choice.isEmpty()) {
                            q.choices().add(choice.length() > MAX_CHOICE_LENGTH ? choice.substring(0, MAX_CHOICE_LENGTH) : choice);
                        }
                    }
                    if (q.choices().size() < 2 || q.choices().size() > MAX_CHOICES) {
                        errors.add(where + "il faut entre 2 et " + MAX_CHOICES + " choix.");
                        continue;
                    }
                    for (int i : indexes(o)) {
                        if (i >= 0 && i < q.choices().size()) {
                            q.accepted().add(i);
                        }
                    }
                    if (q.accepted().size() == q.choices().size()) {
                        q.accepted().clear();
                    }
                }
                case RULES -> {
                    JsonArray pages = o.has("pages") && o.get("pages").isJsonArray() ? o.getAsJsonArray("pages") : new JsonArray();
                    for (JsonElement p : pages) {
                        String page = p.isJsonPrimitive() ? p.getAsString() : "";
                        if (!page.isBlank()) {
                            q.pages().add(page.length() > MAX_PAGE_LENGTH ? page.substring(0, MAX_PAGE_LENGTH) : page);
                        }
                    }
                    if (q.pages().isEmpty() || q.pages().size() > MAX_PAGES) {
                        errors.add(where + "le règlement doit avoir entre 1 et " + MAX_PAGES + " pages.");
                        continue;
                    }
                }
            }
            list.add(q);
        }
        return list;
    }

    static Map<String, Object> parseSettings(JsonObject o, List<String> errors) {
        Map<String, Object> map = new LinkedHashMap<>();
        if (o == null) {
            errors.add("Réglages manquants.");
            return map;
        }
        for (Setting s : SETTINGS) {
            JsonElement v = o.get(s.key());
            if (v == null || !v.isJsonPrimitive()) {
                continue;
            }
            JsonPrimitive p = v.getAsJsonPrimitive();
            switch (s.kind()) {
                case BOOL -> {
                    if (p.isBoolean()) {
                        map.put(s.key(), p.getAsBoolean());
                    }
                }
                case INT -> {
                    if (p.isNumber()) {
                        map.put(s.key(), Math.max(s.min(), Math.min(s.max(), (int) Math.round(p.getAsDouble()))));
                    }
                }
                case TEXT -> {
                    String text = p.getAsString();
                    if (s.key().equals("faction-chat-prefix")) {
                        text = text.strip();
                    }
                    if (text.isBlank() || text.length() > s.max()) {
                        errors.add(s.label() + " : " + (text.isBlank() ? "vide." : "trop long (" + s.max() + " caractères max)."));
                    } else {
                        map.put(s.key(), text);
                    }
                }
            }
        }
        return map;
    }

    // ───────────────────────────── Récap et application ─────────────────────────────

    /** Les changements par rapport au serveur, en lignes MiniMessage prêtes à afficher. */
    private List<String> describe(Pending edits) {
        List<String> lines = new ArrayList<>();
        List<Question> before = plugin.applications().questions();
        Map<String, Question> old = Question.byId(before);
        Map<String, Question> now = Question.byId(edits.questions());
        for (int i = 0; i < edits.questions().size(); i++) {
            Question q = edits.questions().get(i);
            Question o = old.get(q.id());
            String name = "<white>" + Text.escape(shorten(q.text(), 40));
            if (o == null) {
                lines.add("<" + GREEN + ">+</" + GREEN + "> <gray>Question " + (i + 1) + " ajoutée : " + name + " <dark_gray>(" + q.type().label() + ")");
            } else if (!o.serialize().equals(q.serialize())) {
                lines.add("<" + BLUE + ">✎</" + BLUE + "> <gray>Question " + (i + 1) + " modifiée : " + name + " <dark_gray>(" + whatChanged(o, q) + ")");
            }
        }
        for (Question o : before) {
            if (!now.containsKey(o.id())) {
                lines.add("<red>−</red> <gray>Question supprimée : <white>" + Text.escape(shorten(o.text(), 40)));
            }
        }
        List<String> oldOrder = before.stream().map(Question::id).filter(now::containsKey).toList();
        List<String> newOrder = edits.questions().stream().map(Question::id).filter(old::containsKey).toList();
        if (!oldOrder.equals(newOrder)) {
            lines.add("<gold>↕</gold> <gray>Ordre des questions changé");
        }
        Map<String, Object> current = current();
        for (Setting s : SETTINGS) {
            Object v = edits.settings().get(s.key());
            if (v == null || Objects.equals(v, current.get(s.key()))) {
                continue;
            }
            String change = switch (s.kind()) {
                case BOOL -> (Boolean) v ? "<green>activé" : "<red>désactivé";
                case INT -> "<white>" + current.get(s.key()) + " <dark_gray>→</dark_gray> " + v;
                case TEXT -> s.key().equals("faction-chat-prefix")
                        ? "<white>" + Text.escape(String.valueOf(current.get(s.key()))) + " <dark_gray>→</dark_gray> " + Text.escape(String.valueOf(v))
                        : "<white>modifié";
            };
            lines.add("<gold>⚙</gold> <gray>" + Text.escape(s.label()) + " : " + change);
        }
        return lines;
    }

    private static String whatChanged(Question o, Question q) {
        List<String> parts = new ArrayList<>();
        if (o.type() != q.type()) {
            parts.add("type");
        }
        if (!o.text().equals(q.text())) {
            parts.add("texte");
        }
        if (!o.choices().equals(q.choices())) {
            parts.add("choix");
        }
        if (!o.accepted().equals(q.accepted())) {
            parts.add("réponses acceptées");
        }
        if (o.minLength() != q.minLength() || o.maxLength() != q.maxLength()) {
            parts.add("longueur");
        }
        if (!o.pages().equals(q.pages())) {
            parts.add("pages");
        }
        return parts.isEmpty() ? "détails" : String.join(", ", parts);
    }

    private void apply(Pending edits) {
        ApplicationManager apps = plugin.applications();
        Map<String, Object> current = current();
        Object enable = edits.settings().get("enabled");
        boolean wasOn = apps.switchedOn();
        // On coupe d'abord si besoin, pour ne pas laisser des candidats en attente sur un formulaire vidé
        if (Boolean.FALSE.equals(enable) && wasOn) {
            apps.setEnabled(false);
        }
        apps.questions().clear();
        apps.questions().addAll(edits.questions());
        apps.saveForm();
        boolean changed = false;
        for (Setting s : SETTINGS) {
            Object v = edits.settings().get(s.key());
            if (s.key().equals("enabled") || v == null || Objects.equals(v, current.get(s.key()))) {
                continue;
            }
            cfg().set("applications." + s.key(), v);
            changed = true;
        }
        if (changed) {
            plugin.saveConfig();
        }
        if (Boolean.TRUE.equals(enable) && !wasOn) {
            apps.setEnabled(true);
        }
    }

    // ───────────────────────────── HTTP (pastes.dev / bytebin) ─────────────────────────────

    private CompletableFuture<String> upload(String json) {
        byte[] body;
        try {
            body = gzip(json.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            return CompletableFuture.failedFuture(e);
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(api() + "post"))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "text/json")
                .header("Content-Encoding", "gzip")
                .header("User-Agent", userAgent())
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(response -> {
            if (response.statusCode() / 100 != 2) {
                throw new IllegalStateException("HTTP " + response.statusCode());
            }
            String key = JsonParser.parseString(response.body()).getAsJsonObject().get("key").getAsString();
            if (!KEY.matcher(key).matches()) {
                throw new IllegalStateException("clé inattendue");
            }
            return key;
        });
    }

    private CompletableFuture<String> download(String key) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(api() + key))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", userAgent())
                .GET()
                .build();
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray()).thenApply(response -> {
            if (response.statusCode() == 404) {
                throw new IllegalStateException("code inconnu");
            }
            if (response.statusCode() / 100 != 2) {
                throw new IllegalStateException("HTTP " + response.statusCode());
            }
            if (response.body().length > MAX_DOWNLOAD) {
                throw new IllegalStateException("trop gros");
            }
            return new String(response.body(), StandardCharsets.UTF_8);
        });
    }

    private static byte[] gzip(byte[] data) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(data);
        }
        return out.toByteArray();
    }

    // ───────────────────────────── Outils ─────────────────────────────

    private void sync(Runnable task) {
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    private void purge() {
        long now = System.currentTimeMillis();
        sessions.values().removeIf(s -> s.expiresAt() < now);
        pending.values().removeIf(p -> now - p.at() > CONFIRM_MS);
    }

    private String token() {
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String owner(CommandSender sender) {
        return sender instanceof Player p ? p.getUniqueId().toString() : "console";
    }

    private static String reason(Throwable error) {
        if (error == null) {
            return "réponse vide";
        }
        Throwable cause = error.getCause() != null ? error.getCause() : error;
        return cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }

    private static int intOr(JsonObject o, String key, int fallback) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? (int) Math.round(e.getAsDouble()) : fallback;
    }

    private static List<Integer> indexes(JsonObject o) {
        List<Integer> list = new ArrayList<>();
        if (o.has("accepted") && o.get("accepted").isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray("accepted")) {
                if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) {
                    list.add((int) Math.round(e.getAsDouble()));
                }
            }
        }
        return list;
    }

    private static String shorten(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
