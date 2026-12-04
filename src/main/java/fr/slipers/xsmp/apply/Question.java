package fr.slipers.xsmp.apply;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * Une question du formulaire de candidature (réglée dans le menu admin, enregistrée dans candidatures.yml).
 */
public final class Question {

    public enum Type {
        TEXT("Réponse libre", "Le joueur écrit sa réponse dans une petite fenêtre de saisie."),
        YES_NO("Oui / Non", "Deux boutons dans le chat : Oui ou Non."),
        CHOICE("Choix multiple", "Un bouton par choix dans le chat (A, B, C...)."),
        RULES("Règlement (livre)", "Un livre à lire en entier : J'accepte / Je refuse à la dernière page.");

        private final String label;
        private final String description;

        Type(String label, String description) {
            this.label = label;
            this.description = description;
        }

        public String label() {
            return label;
        }

        public String description() {
            return description;
        }

        public Type next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    /** Taille maximale de la saisie (limite de Minecraft) et nombre de saisies qu'on peut mettre bout à bout. */
    public static final int INPUT_LIMIT = 50;

    private final String id;
    private Type type;
    private String text;
    private final List<String> choices = new ArrayList<>();
    /** Choix acceptés (index) : vide = toute réponse convient, sinon une autre réponse refuse la candidature. */
    private final TreeSet<Integer> accepted = new TreeSet<>();
    private int minLength;
    private int maxLength;
    private final List<String> pages = new ArrayList<>();

    public Question(String id, Type type, String text) {
        this.id = id;
        this.type = type;
        this.text = text;
        this.minLength = 1;
        this.maxLength = INPUT_LIMIT;
    }

    public String id() {
        return id;
    }

    public Type type() {
        return type;
    }

    public void type(Type type) {
        this.type = type;
        accepted.clear();
    }

    public String text() {
        return text;
    }

    public void text(String text) {
        this.text = text;
    }

    /** Choix proposés : Oui / Non pour YES_NO, la liste réglée pour CHOICE. */
    public List<String> options() {
        return type == Type.YES_NO ? List.of("Oui", "Non") : type == Type.CHOICE ? List.copyOf(choices) : List.of();
    }

    public List<String> choices() {
        return choices;
    }

    public TreeSet<Integer> accepted() {
        return accepted;
    }

    public int minLength() {
        return minLength;
    }

    public void minLength(int value) {
        this.minLength = Math.max(0, Math.min(value, maxLength));
    }

    public int maxLength() {
        return maxLength;
    }

    public void maxLength(int value) {
        this.maxLength = Math.max(Math.max(1, minLength), Math.min(INPUT_LIMIT * 5, value));
    }

    public List<String> pages() {
        return pages;
    }

    /** Une réponse à choix (index) est-elle acceptée ? */
    public boolean acceptable(int index) {
        return accepted.isEmpty() || accepted.contains(index);
    }

    /** Index du choix correspondant à une réponse enregistrée ("Oui"), ou -1. */
    public int indexOf(String answer) {
        List<String> options = options();
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).equalsIgnoreCase(answer)) {
                return i;
            }
        }
        return -1;
    }

    /** La réponse enregistrée entraîne-t-elle un refus automatique ? */
    public boolean refuses(String answer) {
        if (answer == null) {
            return false;
        }
        if (type == Type.YES_NO || type == Type.CHOICE) {
            int index = indexOf(answer);
            return index >= 0 && !acceptable(index);
        }
        return false;
    }

    public static String letter(int index) {
        return String.valueOf((char) ('A' + Math.min(25, index)));
    }

    // ───────────────────────────── Enregistrement ─────────────────────────────

    public Map<String, Object> serialize() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", id);
        map.put("type", type.name().toLowerCase(Locale.ROOT));
        map.put("text", text);
        if (type == Type.CHOICE) {
            map.put("choices", new ArrayList<>(choices));
        }
        if (type == Type.CHOICE || type == Type.YES_NO) {
            map.put("accepted", new ArrayList<>(accepted));
        }
        if (type == Type.TEXT) {
            map.put("min-length", minLength);
            map.put("max-length", maxLength);
        }
        if (type == Type.RULES) {
            map.put("pages", new ArrayList<>(pages));
        }
        return map;
    }

    @SuppressWarnings("unchecked")
    public static Question deserialize(Map<?, ?> map) {
        Object rawId = map.get("id");
        String id = rawId == null ? newId() : rawId.toString();
        Type type;
        try {
            type = Type.valueOf(String.valueOf(map.get("type")).toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            type = Type.TEXT;
        }
        Object rawText = map.get("text");
        Question q = new Question(id, type, rawText == null ? "?" : rawText.toString());
        if (map.get("choices") instanceof List<?> list) {
            list.forEach(o -> q.choices.add(String.valueOf(o)));
        }
        if (map.get("accepted") instanceof List<?> list) {
            for (Object o : list) {
                try {
                    q.accepted.add(Integer.parseInt(String.valueOf(o)));
                } catch (NumberFormatException ignored) {
                    // ligne abîmée : ignorée
                }
            }
        }
        if (map.get("max-length") instanceof Number n) {
            q.maxLength = Math.max(1, Math.min(INPUT_LIMIT * 5, n.intValue()));
        }
        if (map.get("min-length") instanceof Number n) {
            q.minLength = Math.max(0, Math.min(q.maxLength, n.intValue()));
        }
        if (map.get("pages") instanceof List<?> list) {
            list.forEach(o -> q.pages.add(String.valueOf(o)));
        }
        return q;
    }

    public static List<Question> load(ConfigurationSection root, String path) {
        List<Question> list = new ArrayList<>();
        for (Map<?, ?> map : root.getMapList(path)) {
            list.add(deserialize(map));
        }
        return list;
    }

    public static String newId() {
        return Long.toString(System.nanoTime() & 0xFFFFFFFFFL, 36) + Integer.toString((int) (Math.random() * 1296), 36);
    }

    /** Formulaire proposé par défaut (modifiable dans le menu). */
    public static List<Question> defaults() {
        List<Question> list = new ArrayList<>();
        list.add(new Question("age", Type.TEXT, "Quel âge as-tu ?"));
        Question how = new Question("decouverte", Type.CHOICE, "Comment as-tu connu le serveur ?");
        how.choices.addAll(List.of("Un ami", "Discord", "Une vidéo", "Autre"));
        list.add(how);
        Question exp = new Question("experience", Type.TEXT, "Parle-nous un peu de toi et de ta façon de jouer.");
        exp.maxLength = INPUT_LIMIT * 3;
        exp.minLength = 10;
        list.add(exp);
        Question rules = new Question("reglement", Type.RULES, "Lis et accepte le règlement du serveur.");
        rules.pages.addAll(List.of(
                "<bold>Règlement</bold>\n\n1. Respecte les autres joueurs.\n\n2. Pas de triche (x-ray, hacks...).\n\n3. Pas de vol ni de destruction des constructions des autres.",
                "4. Le chat reste poli, pas de spam.\n\n5. Les décisions des admins sont à respecter.\n\nBon jeu !"));
        list.add(rules);
        Question grief = new Question("grief", Type.YES_NO, "As-tu déjà été banni d'un serveur pour grief ou triche ?");
        grief.accepted.add(1);
        list.add(grief);
        return list;
    }

    public static Map<String, Question> byId(List<Question> questions) {
        Map<String, Question> map = new HashMap<>();
        questions.forEach(q -> map.put(q.id(), q));
        return map;
    }
}
