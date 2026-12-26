package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Application;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.apply.Question;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Le formulaire de candidature en menu vanilla (façon Donut SMP) : accueil, une question par écran, récapitulatif,
 * puis le suivi de la candidature envoyée. Sert aussi d'aperçu aux admins (rien n'est alors enregistré).
 */
public abstract class ApplyScreen extends Screen {

    private static final String PINK = "<" + ApplicationManager.PINK + ">";
    private static final String GREEN = "<" + ApplicationManager.GREEN + ">";
    private static final String BLUE = "<" + ApplicationManager.BLUE + ">";

    /** Candidat pour de vrai, ou aperçu d'un admin (réponses gardées dans l'écran, {@code exit} = écran de retour). */
    record Mode(boolean preview, Map<String, String> answers, Screen exit) {
        static final Mode REAL = new Mode(false, null, null);
    }

    protected final Mode mode;

    ApplyScreen(XSMPPlugin plugin, Player viewer, Mode mode) {
        super(plugin, viewer);
        this.mode = mode;
    }

    // ───────────────────────────── Entrées ─────────────────────────────

    /** Ouvre le formulaire du candidat : l'accueil ({@code greet}) ou la prochaine question. {@code notice} : message en haut. */
    public static void open(XSMPPlugin plugin, Player p, boolean greet, String notice) {
        ApplyScreen s = greet ? new Welcome(plugin, p, Mode.REAL) : next(plugin, p, Mode.REAL);
        if (notice != null) {
            s.flash(notice);
        }
        s.open();
    }

    /** L'état de la candidature envoyée. */
    public static void status(XSMPPlugin plugin, Player p, String notice) {
        Status s = new Status(plugin, p);
        if (notice != null) {
            s.flash(notice);
        }
        s.open();
    }

    /** La discussion avec l'équipe (lire et répondre). */
    public static void conversation(XSMPPlugin plugin, Player p, String notice) {
        Conversation s = new Conversation(plugin, p, "");
        if (notice != null) {
            s.flash(notice);
        }
        s.open();
    }

    /** Une question précise ({@code /candidature modifier <id>}). */
    public static void question(XSMPPlugin plugin, Player p, String questionId, boolean fromRecap) {
        if (plugin.applications().question(questionId) == null) {
            next(plugin, p, Mode.REAL).open();
            return;
        }
        new Ask(plugin, p, Mode.REAL, questionId, fromRecap, null).open();
    }

    /** Les réponses envoyées. */
    public static void answers(XSMPPlugin plugin, Player p) {
        new Answers(plugin, p).open();
    }

    /** Aperçu du formulaire pour un admin, tel que le voient les candidats ; {@code back} : écran à rouvrir après. */
    public static void preview(XSMPPlugin plugin, Player admin, Screen back) {
        new Welcome(plugin, admin, new Mode(true, new LinkedHashMap<>(), back)).open();
    }

    /** Aperçu d'une seule question pour un admin ; {@code back} : écran à rouvrir après. */
    public static void previewQuestion(XSMPPlugin plugin, Player admin, String questionId, Screen back) {
        new Ask(plugin, admin, new Mode(true, new LinkedHashMap<>(), back), questionId, false, null).open();
    }

    /** La première question sans réponse, sinon le récapitulatif. */
    static ApplyScreen next(XSMPPlugin plugin, Player p, Mode mode) {
        Map<String, String> d = answersOf(plugin, p, mode);
        if (d != null) {
            for (Question q : plugin.applications().questions()) {
                if (!d.containsKey(q.id())) {
                    return new Ask(plugin, p, mode, q.id(), false, null);
                }
            }
        }
        return new Recap(plugin, p, mode);
    }

    private static Map<String, String> answersOf(XSMPPlugin plugin, Player p, Mode mode) {
        if (mode.preview()) {
            return mode.answers();
        }
        Application app = plugin.applications().draftOf(p);
        return app == null ? null : app.draft();
    }

    // ───────────────────────────── Commun ─────────────────────────────

    protected final ApplicationManager apps() {
        return plugin.applications();
    }

    /** Les réponses en cours (null : plus de formulaire en cours, ex. candidature acceptée entre-temps). */
    protected final Map<String, String> draft() {
        return answersOf(plugin, viewer, mode);
    }

    protected final void saved() {
        if (!mode.preview()) {
            apps().saveData();
        }
    }

    @Override
    protected boolean escapable() {
        return mode.preview();
    }

    /** Une seule colonne de boutons, plus étroite que les champs : rien ne déborde ni ne chevauche le compteur de caractères. */
    @Override
    protected int columns() {
        return 1;
    }

    @Override
    protected int buttonWidth() {
        return 200;
    }

    /** Coupe un texte trop long pour tenir sur une ligne. */
    static String cut(String s, int max) {
        String t = s == null ? "" : s.replaceAll("\s+", " ").strip();
        return t.length() <= max ? t : t.substring(0, Math.max(1, max - 1)).stripTrailing() + "…";
    }

    @Override
    protected final void build() {
        if (mode.preview()) {
            text("<gold>Aperçu admin : rien n'est enregistré ni envoyé.", "");
        }
        content();
        footer();
    }

    /** Le contenu de l'écran. */
    protected abstract void content();

    /** Le bouton du bas : « Fermer » (le candidat rouvre avec /candidature), ou la fin de l'aperçu. */
    protected void footer() {
        if (mode.preview()) {
            exit("<gray>✖ Fermer l'aperçu", () -> {
                if (mode.exit() != null) {
                    mode.exit().open();
                } else {
                    close();
                }
            });
        } else {
            exit("<gray>Fermer", this::hide);
        }
    }

    private void hide() {
        close();
        Text.send(viewer, "<prefix><gray>Formulaire fermé. <click:run_command:'/candidature'><hover:show_text:'<gray>Rouvrir le formulaire'>"
                + GREEN + "<bold>[Rouvrir]</bold></click> <dark_gray>(ou /candidature)");
    }

    protected final void sound(Sound sound, float pitch) {
        viewer.playSound(viewer.getLocation(), sound, 0.7f, pitch);
    }

    protected final List<Question> questions() {
        return apps().questions();
    }

    // ───────────────────────────── Accueil ─────────────────────────────

    static final class Welcome extends ApplyScreen {
        Welcome(XSMPPlugin plugin, Player viewer, Mode mode) {
            super(plugin, viewer, mode);
        }

        @Override
        protected String title() {
            return "<gradient:#ffb347:#ff5e62><bold>✦ Bienvenue " + Text.escape(viewer.getName()) + " !</bold></gradient>";
        }

        @Override
        protected void content() {
            Map<String, String> d = draft();
            int n = questions().size();
            int answered = 0;
            if (d != null) {
                for (Question q : questions()) {
                    if (d.containsKey(q.id())) {
                        answered++;
                    }
                }
            }
            text("<gray>" + apps().welcomeText(), "",
                    "<gray>" + (n == 0 ? "Aucune question : tu peux envoyer ta candidature directement."
                            : n + " question" + (n > 1 ? "s" : "") + ", une par écran. Tes réponses ne sont vues que par les admins."),
                    "<dark_gray>Tu pourras tout relire et modifier avant d'envoyer.");
            if (answered > 0 && answered < n) {
                text("<gray>Déjà répondu : <white>" + answered + "/" + n);
            }
            wideButton(Icon.gui("icon/checkmark"), GREEN + "<bold>" + (answered == 0 ? "Commencer ▶" : "Continuer ▶"), List.of(),
                    () -> next(plugin, viewer, mode).open());
        }
    }

    // ───────────────────────────── Une question ─────────────────────────────

    static final class Ask extends ApplyScreen {
        private final String questionId;
        private final boolean fromRecap;
        private final String typed;

        Ask(XSMPPlugin plugin, Player viewer, Mode mode, String questionId, boolean fromRecap, String typed) {
            super(plugin, viewer, mode);
            this.questionId = questionId;
            this.fromRecap = fromRecap;
            this.typed = typed;
        }

        private Question question() {
            return apps().question(questionId);
        }

        @Override
        protected String title() {
            Question q = question();
            if (q == null) {
                return PINK + "<bold>Question";
            }
            int index = questions().indexOf(q) + 1;
            return PINK + "<bold>Question " + index + "/" + questions().size() + "</bold> <dark_gray>• <gray>" + q.type().label();
        }

        /** Après une réponse : le récapitulatif si on modifiait, sinon la question suivante. */
        private ApplyScreen after() {
            return fromRecap ? new Recap(plugin, viewer, mode) : next(plugin, viewer, mode);
        }

        @Override
        protected void content() {
            Question q = question();
            Map<String, String> d = draft();
            if (q == null || d == null) {
                text("<red>Cette question n'est plus disponible.");
                if (d != null) {
                    button(Icon.NONE, GREEN + "Continuer ▶", () -> next(plugin, viewer, mode).open());
                }
                return;
            }
            String current = d.get(q.id());
            if (q.type() != Question.Type.RULES) {
                text("<white><bold>" + Text.escape(q.text()));
            }
            switch (q.type()) {
                case TEXT -> {
                    int min = Math.max(1, q.minLength());
                    text("<dark_gray>" + (min > 1 ? min + " à " : "jusqu'à ") + q.maxLength() + " caractères");
                    String initial = typed != null ? typed : current == null ? "" : current;
                    textInput("answer", "<gray>Ta réponse", initial, q.maxLength(), q.maxLength() > 60 ? 4 : 1);
                    submit(Icon.gui("icon/checkmark"), GREEN + "<bold>✔ Valider", view -> {
                        String raw = view == null ? null : view.getText("answer");
                        String value = raw == null ? "" : raw.replaceAll("\\s*\\R\\s*", " ").strip();
                        if (value.length() > q.maxLength()) {
                            value = value.substring(0, q.maxLength());
                        }
                        if (value.length() < min) {
                            new Ask(plugin, viewer, mode, questionId, fromRecap, value)
                                    .fail("Réponse trop courte : au moins " + min + " caractère" + (min > 1 ? "s" : "") + ".");
                            return;
                        }
                        d.put(q.id(), value);
                        saved();
                        sound(Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.4f);
                        after().open();
                    });
                }
                case YES_NO, CHOICE -> {
                    List<String> options = q.options();
                    for (int i = 0; i < options.size(); i++) {
                        String option = options.get(i);
                        boolean chosen = option.equalsIgnoreCase(current);
                        String label;
                        Icon icon;
                        if (q.type() == Question.Type.YES_NO) {
                            label = (i == 0 ? "<green><bold>✔ " : "<red><bold>✖ ") + Text.escape(option);
                            icon = Icon.of(i == 0 ? Material.LIME_DYE : Material.RED_DYE);
                        } else {
                            label = BLUE + Question.letter(i) + " · <white>" + Text.escape(option);
                            icon = Icon.NONE;
                        }
                        int index = i;
                        button(icon, label + (chosen ? " <dark_gray>◀ ta réponse" : ""), List.of("<gray>Répondre : <white>" + Text.escape(option)),
                                () -> choose(q, index));
                    }
                }
                case RULES -> {
                    text("<gold><bold>☰ " + Text.escape(q.text()), "");
                    List<String> pages = q.pages();
                    for (int i = 0; i < pages.size(); i++) {
                        if (i > 0) {
                            text("<dark_gray>───────────");
                        }
                        text(List.of(pages.get(i).replace("\\n", "\n").split("\n", -1)));
                    }
                    text("", "<gray>As-tu bien tout lu ?");
                    long left = readingLeft(q);
                    if (left > 0) {
                        // Le bouton « J'accepte » ne s'active qu'après le temps de lecture (réglable par les admins)
                        int secs = (int) Math.ceil(left / 1000.0);
                        button(Icon.NONE, "<dark_gray>⏳ J'accepte <gray>(dans " + secs + " s)", List.of("<gray>Prends le temps de lire le règlement :",
                                "<gray>le bouton s'active tout seul."), () -> {
                            Ask again = new Ask(plugin, viewer, mode, questionId, fromRecap, null);
                            long now = readingLeft(q);
                            if (now > 0) {
                                again.flash("<gold>⏳ Encore " + (int) Math.ceil(now / 1000.0) + " s de lecture avant de pouvoir accepter.");
                            }
                            again.open();
                        });
                        Bukkit.getScheduler().runTaskLater(plugin, () -> {
                            if (showing()) {
                                refresh();
                            }
                        }, Math.max(1, (left + 49) / 50));
                    } else {
                        button(Icon.gui("icon/checkmark"), "<green><bold>✔ J'accepte le règlement", () -> {
                            if (readingLeft(q) > 0) {
                                refresh();
                                return;
                            }
                            READING.remove(readingKey(q));
                            d.put(q.id(), "Accepté");
                            saved();
                            sound(Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.4f);
                            after().open();
                        });
                    }
                    button(Icon.item("barrier"), "<red>✖ Je refuse", () -> confirm("Refuser le règlement ?", List.of(
                            "<gray>Sans accepter le règlement, tu ne peux pas", "<gray>rejoindre le serveur : " + (apps().disconnects() ? "tu seras déconnecté" : "la candidature s'arrête"),
                            "<gray>et tes réponses seront effacées."), "<red>Je refuse", () -> {
                        if (mode.preview()) {
                            Ask again = new Ask(plugin, viewer, mode, questionId, fromRecap, null);
                            again.flash("<gold>Aperçu : ici, le candidat serait déconnecté.");
                            again.open();
                        } else {
                            apps().rulesAnswer(viewer, q.id(), false);
                        }
                    }));
                }
            }
            if (current != null && q.type() == Question.Type.TEXT) {
                text("<dark_gray>Réponse enregistrée : <gray>" + Text.escape(current));
            }
            int index = questions().indexOf(q);
            if (fromRecap) {
                button(Icon.NONE, "<gray>◀ Récapitulatif", () -> new Recap(plugin, viewer, mode).open());
            } else if (index > 0) {
                Question previous = questions().get(index - 1);
                button(Icon.NONE, "<gray>◀ Question précédente", () -> new Ask(plugin, viewer, mode, previous.id(), false, null).open());
            }
        }

        private void choose(Question q, int index) {
            Map<String, String> d = draft();
            List<String> options = q.options();
            if (d == null || index < 0 || index >= options.size()) {
                refresh();
                return;
            }
            d.put(q.id(), options.get(index));
            saved();
            sound(Sound.UI_BUTTON_CLICK, 1.2f);
            after().open();
        }

        private String readingKey(Question q) {
            return viewer.getUniqueId() + "/" + q.id();
        }

        /** Temps de lecture du règlement qu'il reste avant de pouvoir accepter (ms) ; le compte part du premier affichage. */
        private long readingLeft(Question q) {
            int delay = apps().rulesDelay();
            if (delay <= 0) {
                return 0;
            }
            long start = READING.computeIfAbsent(readingKey(q), k -> System.currentTimeMillis());
            return Math.max(0, start + delay * 1000L - System.currentTimeMillis());
        }
    }

    /** Début de lecture du règlement, par joueur et par question. */
    private static final Map<String, Long> READING = new ConcurrentHashMap<>();

    // ───────────────────────────── Récapitulatif ─────────────────────────────

    static final class Recap extends ApplyScreen {
        Recap(XSMPPlugin plugin, Player viewer, Mode mode) {
            super(plugin, viewer, mode);
        }

        @Override
        protected String title() {
            return PINK + "<bold>☰ Récapitulatif";
        }

        @Override
        protected void content() {
            Map<String, String> d = draft();
            if (d == null) {
                text("<red>Ce formulaire n'est plus disponible.");
                return;
            }
            List<Question> list = questions();
            boolean missing = false;
            // Une ligne par question : le détail est dans « Modifier une réponse »
            for (int i = 0; i < list.size(); i++) {
                Question q = list.get(i);
                String a = d.get(q.id());
                missing |= a == null;
                text("<dark_gray>" + (i + 1) + ". <gray>" + Text.escape(cut(q.text(), 30)) + " <dark_gray>» "
                        + (a == null ? "<gold>à remplir" : "<white>" + Text.escape(cut(a, 22))));
            }
            if (list.isEmpty()) {
                text("<gray>Aucune question : il ne reste qu'à envoyer.");
            }
            boolean incomplete = missing;
            button(Icon.gui("icon/checkmark"), GREEN + "<bold>✔ Envoyer", List.of(
                    "<gray>Les admins seront prévenus.", apps().disconnects() ? "<gray>Tu seras déconnecté en attendant leur réponse."
                            : "<gray>Tu attendras leur réponse au lobby."), () -> {
                if (incomplete) {
                    ApplyScreen first = next(plugin, viewer, mode);
                    first.flash("<gold>Réponds d'abord à toutes les questions.");
                    first.open();
                    return;
                }
                if (mode.preview()) {
                    done("Aperçu : ici, la candidature serait envoyée aux admins.");
                    return;
                }
                confirm("Envoyer ta candidature ?", apps().disconnects()
                        ? List.of("<gray>Les admins seront prévenus et tu seras déconnecté",
                        "<gray>en attendant leur réponse. Reconnecte-toi quand tu", "<gray>veux pour voir où elle en est.")
                        : List.of("<gray>Les admins seront prévenus. Tu attends leur réponse", "<gray>au lobby : tu y seras prévenu dès qu'ils ont décidé."),
                        GREEN + "<bold>✔ Envoyer", () -> apps().submit(viewer));
            });
            if (!list.isEmpty()) {
                button(Icon.NONE, BLUE + "✎ Modifier une réponse", List.of("<gray>Choisis la question à changer."),
                        () -> new EditPick(plugin, viewer, mode).open());
            }
            if (!d.isEmpty()) {
                button(Icon.NONE, "<red>↺ Tout recommencer", List.of("<gray>Efface toutes tes réponses."),
                        () -> confirm("Tout recommencer ?", List.of("<gray>Toutes tes réponses seront effacées."), "<red>Tout effacer", () -> {
                            Map<String, String> now = draft();
                            if (now != null) {
                                now.clear();
                                saved();
                            }
                            ApplyScreen first = next(plugin, viewer, mode);
                            first.flash("<gray>Réponses effacées, on recommence.");
                            first.open();
                        }));
            }
        }
    }

    /** Choix de la réponse à modifier depuis le récapitulatif. */
    static final class EditPick extends ApplyScreen {
        EditPick(XSMPPlugin plugin, Player viewer, Mode mode) {
            super(plugin, viewer, mode);
        }

        @Override
        protected String title() {
            return PINK + "<bold>✎ Modifier une réponse";
        }

        @Override
        protected void content() {
            Map<String, String> d = draft();
            if (d == null) {
                text("<red>Ce formulaire n'est plus disponible.");
                return;
            }
            List<Question> list = questions();
            for (int i = 0; i < list.size(); i++) {
                Question q = list.get(i);
                String a = d.get(q.id());
                List<String> tip = new ArrayList<>();
                for (String line : ApplicationManager.wrap(q.text(), 40)) {
                    tip.add("<white>" + Text.escape(line));
                }
                tip.add("<dark_gray>» <gray>" + (a == null ? "pas encore répondu" : Text.escape(cut(a, 120))));
                button(Icon.NONE, "<dark_gray>" + (i + 1) + ". " + BLUE + Text.escape(cut(q.text(), 26)), tip,
                        () -> new Ask(plugin, viewer, mode, q.id(), true, null).open());
            }
        }

        @Override
        protected void footer() {
            exit("<gray>◀ Récapitulatif", () -> new Recap(plugin, viewer, mode).open());
        }
    }

    // ───────────────────────────── Candidature envoyée ─────────────────────────────

    static final class Status extends ApplyScreen {
        Status(XSMPPlugin plugin, Player viewer) {
            super(plugin, viewer, Mode.REAL);
        }

        @Override
        protected String title() {
            Application app = apps().application(viewer.getUniqueId());
            return PINK + "<bold>Candidature" + (app == null || app.number() == null ? "" : " #" + app.number());
        }

        @Override
        protected void content() {
            Application app = apps().application(viewer.getUniqueId());
            if (app == null || app.status() != Application.Status.PENDING) {
                text("<gray>Tu n'as pas de candidature en attente.");
                return;
            }
            List<Application> queue = apps().pending();
            int before = Math.max(0, queue.indexOf(app));
            int admins = apps().adminsOnline();
            Application.Stage st = app.stage();
            text("<gray>État : <" + st.color() + "><bold>● " + st.label(),
                    app.seenAt() > 0 ? "<gray>Consultée par un admin <white>" + ago(app.seenAt()) : "<gray>Pas encore consultée par un admin.",
                    "<gray>Envoyée <white>" + ago(app.submittedAt()) + "</white>"
                            + (before == 0 ? " <dark_gray>· <gray>la prochaine à être traitée" : " <dark_gray>· <white>" + before + "</white> <gray>avant la tienne"),
                    "<gray>Admins connectés : " + (admins == 0 ? "<red>aucun pour l'instant" : "<green>" + admins));
            if (app.publicNote() != null) {
                text("", "<gray>Message de l'équipe :", "<white>« " + Text.escape(app.publicNote()) + " »");
            }
            if (st == Application.Stage.ATTENTION) {
                text("", "<" + st.color() + ">L'équipe a besoin de précisions : réponds-lui dans la discussion.");
            }
            text("", "<dark_gray>Tu seras prévenu ici dès qu'un admin aura décidé.");
            if (!app.messages().isEmpty()) {
                int unread = app.unreadByPlayer();
                button(Icon.of(Material.WRITABLE_BOOK), (unread > 0 ? "<gold>" : BLUE) + "✉ Discussion avec l'équipe"
                                + (unread > 0 ? " <white>(" + unread + " nouveau" + (unread > 1 ? "x" : "") + ")" : ""),
                        List.of("<gray>Lis les messages de l'équipe", "<gray>et réponds-lui."), () -> new Conversation(plugin, viewer, "").open());
            }
            button(Icon.gui("icon/info"), BLUE + "⟳ Actualiser", this::refresh);
            button(Icon.of(Material.WRITABLE_BOOK), "<gray>☰ Mes réponses", () -> new Answers(plugin, viewer).open());
            fr.slipers.xsmp.net.Network net = plugin.network();
            boolean lobby = net != null && net.hasLobby();
            wideButton(Icon.item("barrier"), lobby ? "<red>✖ Retourner au lobby" : "<red>✖ Me déconnecter en attendant",
                    List.of(lobby ? "<gray>Tu seras prévenu au lobby" : "<gray>Reconnecte-toi quand tu veux", lobby ? "<gray>dès qu'un admin aura décidé." : "<gray>pour suivre ta candidature."),
                    () -> plugin.applications().dismiss(viewer, Text.mm("<server>\n\n<gray>À bientôt ! Tu seras prévenu dès qu'un admin aura décidé.")));
        }

        private static String ago(long at) {
            long s = Math.max(0, (System.currentTimeMillis() - at) / 1000);
            return s < 60 ? "à l'instant" : "il y a " + Durations.formatLong(s / 60 * 60);
        }
    }

    /** Discussion avec l'équipe : les derniers messages, puis un champ pour répondre. */
    static final class Conversation extends ApplyScreen {
        private static final int SHOWN = 8;
        private final String draft;

        Conversation(XSMPPlugin plugin, Player viewer, String draft) {
            super(plugin, viewer, Mode.REAL);
            this.draft = draft == null ? "" : draft;
        }

        @Override
        protected String title() {
            return PINK + "<bold>✉ Discussion avec l'équipe";
        }

        @Override
        protected void content() {
            Application app = apps().application(viewer.getUniqueId());
            if (app == null || app.status() != Application.Status.PENDING) {
                text("<gray>Tu n'as pas de candidature en attente.");
                return;
            }
            long readBefore = app.playerReadAt();
            apps().markPlayerRead(app);
            List<Application.Message> list = app.messages();
            if (list.isEmpty()) {
                text("<gray>Pas encore de message de l'équipe.");
                return;
            }
            if (list.size() > SHOWN) {
                text("<dark_gray>(" + (list.size() - SHOWN) + " message(s) plus ancien(s))");
            }
            for (Application.Message m : list.subList(Math.max(0, list.size() - SHOWN), list.size())) {
                boolean fresh = m.staff() && m.at() > readBefore;
                text((m.staff() ? BLUE + "<bold>Équipe</bold>" : GREEN + "<bold>Toi</bold>") + " <dark_gray>· " + Status.ago(m.at())
                                + (fresh ? " <gold>● nouveau" : ""),
                        "<white>" + Text.escape(m.text()), "");
            }
            if (ApplicationManager.playerStreak(app) >= ApplicationManager.MAX_PLAYER_STREAK) {
                text("<gray>Attends la réponse de l'équipe pour écrire à nouveau.");
                return;
            }
            textInput("msg", "<gray>Ta réponse", draft, ApplicationManager.MESSAGE_LENGTH, 3);
            submit(Icon.gui("icon/checkmark"), GREEN + "<bold>✉ Envoyer", view -> {
                String input = view == null ? null : view.getText("msg");
                input = input == null ? "" : input;
                String error = apps().playerMessage(viewer, input);
                if (error != null) {
                    new Conversation(plugin, viewer, input).fail(error);
                } else {
                    new Conversation(plugin, viewer, "").done("Message envoyé à l'équipe.");
                }
            });
        }

        @Override
        protected void footer() {
            exit("<gray>◀ Retour", () -> new Status(plugin, viewer).open());
        }
    }

    static final class Answers extends ApplyScreen {
        Answers(XSMPPlugin plugin, Player viewer) {
            super(plugin, viewer, Mode.REAL);
        }

        @Override
        protected String title() {
            return PINK + "<bold>☰ Tes réponses";
        }

        @Override
        protected void content() {
            Application app = apps().application(viewer.getUniqueId());
            if (app == null || app.answers().isEmpty()) {
                text("<gray>Aucune réponse envoyée.");
                return;
            }
            for (Application.Answer a : app.answers()) {
                text("<gray>" + Text.escape(a.question()), "   <dark_gray>» <white>" + Text.escape(a.answer()));
            }
        }

        @Override
        protected void footer() {
            exit("<gray>◀ Retour", () -> new Status(plugin, viewer).open());
        }
    }
}
