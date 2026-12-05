package fr.slipers.xsmp.apply;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Dossier d'un joueur : brouillon du formulaire, candidature envoyée, décision, faction.
 */
public final class Application {

    public enum Status {
        /** En train de remplir le formulaire. */
        DRAFT,
        /** Envoyée, en attente d'une décision. */
        PENDING,
        ACCEPTED,
        REFUSED
    }

    /** Avancement visible par le candidat (réglé par l'admin, ou automatique quand un admin la consulte). */
    public enum Stage {
        RECEIVED("Reçue, en attente d'un admin", "#ffd23f", "Reçue"),
        SEEN("Consultée par un admin", "#7fe7ff", "Consultée"),
        REVIEWING("En cours d'examen", "#b87dff", "En cours d'examen"),
        ATTENTION("Nécessite une plus grande attention", "#ff9f43", "Plus grande attention"),
        ALMOST("Bientôt une réponse", "#7bed9f", "Décision imminente");

        private final String label;
        private final String color;
        private final String shortLabel;

        Stage(String label, String color, String shortLabel) {
            this.label = label;
            this.color = color;
            this.shortLabel = shortLabel;
        }

        public String label() {
            return label;
        }

        public String color() {
            return color;
        }

        public String shortLabel() {
            return shortLabel;
        }
    }

    /** Une question et la réponse donnée, figées à l'envoi (le formulaire peut changer ensuite). */
    public record Answer(String question, String answer, boolean refused) {
    }

    /** Un message de la discussion entre l'équipe et le candidat. */
    public record Message(boolean staff, String author, String text, long at) {
    }

    /** Discussion équipe ↔ candidat, et dernières lectures de chaque côté. */
    private final List<Message> messages = new ArrayList<>();
    private long staffReadAt;
    private long playerReadAt;

    public List<Message> messages() {
        return messages;
    }

    public long staffReadAt() {
        return staffReadAt;
    }

    public void staffReadAt(long value) {
        this.staffReadAt = value;
    }

    public long playerReadAt() {
        return playerReadAt;
    }

    public void playerReadAt(long value) {
        this.playerReadAt = value;
    }

    /** Messages de l'équipe pas encore lus par le candidat. */
    public int unreadByPlayer() {
        return (int) messages.stream().filter(m -> m.staff() && m.at() > playerReadAt).count();
    }

    /** Réponses du candidat pas encore lues par l'équipe. */
    public int unreadByStaff() {
        return (int) messages.stream().filter(m -> !m.staff() && m.at() > staffReadAt).count();
    }

    /** Refus : délai avant de pouvoir recandidater (0 = tout de suite, -1 = jamais). */
    public static final long NEVER = -1;

    private final UUID uuid;
    private String name;
    private String number;
    private Status status = Status.DRAFT;
    private Stage stage = Stage.RECEIVED;
    /** Brouillon : id de question → réponse. */
    private final Map<String, String> draft = new LinkedHashMap<>();
    private final List<Answer> answers = new ArrayList<>();
    private long submittedAt;
    private long seenAt;
    private String seenBy;
    private long decidedAt;
    private String decidedBy;
    private String reason;
    private long reapplyAt;
    private String faction;
    private String adminNote;
    private String publicNote;
    private int attempts;
    private boolean welcomed = true;

    public Application(UUID uuid, String name) {
        this.uuid = uuid;
        this.name = name;
    }

    public UUID uuid() {
        return uuid;
    }

    public String name() {
        return name;
    }

    public void name(String name) {
        this.name = name;
    }

    public String number() {
        return number;
    }

    public void number(String number) {
        this.number = number;
    }

    public Status status() {
        return status;
    }

    public void status(Status status) {
        this.status = status;
    }

    public Stage stage() {
        return stage;
    }

    public void stage(Stage stage) {
        this.stage = stage;
    }

    public Map<String, String> draft() {
        return draft;
    }

    public List<Answer> answers() {
        return answers;
    }

    public long submittedAt() {
        return submittedAt;
    }

    public void submittedAt(long value) {
        this.submittedAt = value;
    }

    public long seenAt() {
        return seenAt;
    }

    public String seenBy() {
        return seenBy;
    }

    public void seen(String by, long at) {
        this.seenBy = by;
        this.seenAt = at;
    }

    public long decidedAt() {
        return decidedAt;
    }

    public String decidedBy() {
        return decidedBy;
    }

    public void decided(String by, long at) {
        this.decidedBy = by;
        this.decidedAt = at;
    }

    public String reason() {
        return reason;
    }

    public void reason(String reason) {
        this.reason = reason;
    }

    public long reapplyAt() {
        return reapplyAt;
    }

    public void reapplyAt(long value) {
        this.reapplyAt = value;
    }

    public String faction() {
        return faction;
    }

    public void faction(String faction) {
        this.faction = faction;
    }

    public String adminNote() {
        return adminNote;
    }

    public void adminNote(String note) {
        this.adminNote = note;
    }

    public String publicNote() {
        return publicNote;
    }

    public void publicNote(String note) {
        this.publicNote = note;
    }

    public int attempts() {
        return attempts;
    }

    public void attempts(int value) {
        this.attempts = value;
    }

    /** false tant que le joueur accepté n'a pas reçu son accueil (accepté hors ligne). */
    public boolean welcomed() {
        return welcomed;
    }

    public void welcomed(boolean value) {
        this.welcomed = value;
    }

    /** Le joueur peut-il refaire une candidature maintenant ? */
    public boolean canReapply(long now) {
        return status == Status.REFUSED && reapplyAt != NEVER && now >= reapplyAt;
    }

    /** Repart d'un brouillon vide (nouvelle candidature après un refus, ou règlement refusé). */
    public void restart() {
        status = Status.DRAFT;
        stage = Stage.RECEIVED;
        draft.clear();
        messages.clear();
        staffReadAt = 0;
        playerReadAt = 0;
    }

    /** Numéro de candidature : "#E89730". */
    public static String newNumber(java.util.Random random) {
        return String.format("%06X", random.nextInt(0x1000000));
    }

    // ───────────────────────────── Enregistrement ─────────────────────────────

    public void save(ConfigurationSection s) {
        s.set("name", name);
        s.set("number", number);
        s.set("status", status.name().toLowerCase(Locale.ROOT));
        s.set("stage", stage.name().toLowerCase(Locale.ROOT));
        s.set("draft", draft.isEmpty() ? null : new LinkedHashMap<>(draft));
        List<Map<String, Object>> list = new ArrayList<>();
        for (Answer a : answers) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("q", a.question());
            m.put("a", a.answer());
            if (a.refused()) {
                m.put("refused", true);
            }
            list.add(m);
        }
        s.set("answers", list.isEmpty() ? null : list);
        s.set("submitted", submittedAt == 0 ? null : submittedAt);
        s.set("seen-at", seenAt == 0 ? null : seenAt);
        s.set("seen-by", seenBy);
        s.set("decided-at", decidedAt == 0 ? null : decidedAt);
        s.set("decided-by", decidedBy);
        s.set("reason", reason);
        s.set("reapply-at", reapplyAt == 0 ? null : reapplyAt);
        s.set("faction", faction);
        s.set("admin-note", adminNote);
        s.set("public-note", publicNote);
        s.set("attempts", attempts == 0 ? null : attempts);
        s.set("welcomed", welcomed ? null : false);
        List<Map<String, Object>> thread = new ArrayList<>();
        for (Message m : messages) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("from", m.staff() ? "staff" : "player");
            map.put("by", m.author());
            map.put("text", m.text());
            map.put("at", m.at());
            thread.add(map);
        }
        s.set("messages", thread.isEmpty() ? null : thread);
        s.set("staff-read", staffReadAt == 0 ? null : staffReadAt);
        s.set("player-read", playerReadAt == 0 ? null : playerReadAt);
    }

    public static Application load(UUID uuid, ConfigurationSection s) {
        Application a = new Application(uuid, s.getString("name", "?"));
        a.number = s.getString("number");
        try {
            a.status = Status.valueOf(s.getString("status", "draft").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            a.status = Status.DRAFT;
        }
        try {
            a.stage = Stage.valueOf(s.getString("stage", "received").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            a.stage = Stage.RECEIVED;
        }
        ConfigurationSection draft = s.getConfigurationSection("draft");
        if (draft != null) {
            for (String key : draft.getKeys(false)) {
                a.draft.put(key, draft.getString(key));
            }
        }
        for (Map<?, ?> m : s.getMapList("answers")) {
            a.answers.add(new Answer(String.valueOf(m.get("q")), String.valueOf(m.get("a")), Boolean.TRUE.equals(m.get("refused"))));
        }
        a.submittedAt = s.getLong("submitted");
        a.seenAt = s.getLong("seen-at");
        a.seenBy = s.getString("seen-by");
        a.decidedAt = s.getLong("decided-at");
        a.decidedBy = s.getString("decided-by");
        a.reason = s.getString("reason");
        a.reapplyAt = s.getLong("reapply-at");
        a.faction = s.getString("faction");
        a.adminNote = s.getString("admin-note");
        a.publicNote = s.getString("public-note");
        a.attempts = s.getInt("attempts");
        a.welcomed = s.getBoolean("welcomed", true);
        for (Map<?, ?> m : s.getMapList("messages")) {
            Object at = m.get("at");
            a.messages.add(new Message("staff".equals(m.get("from")), String.valueOf(m.get("by")), String.valueOf(m.get("text")),
                    at instanceof Number n ? n.longValue() : 0L));
        }
        a.staffReadAt = s.getLong("staff-read");
        a.playerReadAt = s.getLong("player-read");
        return a;
    }
}
