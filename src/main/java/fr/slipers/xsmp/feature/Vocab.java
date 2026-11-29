package fr.slipers.xsmp.feature;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Random;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Logique du jeu de vocabulaire (sans Bukkit) : lecture des lignes "anglais = français", regroupement des
 * traductions d'un même mot français, comparaison tolérante des réponses (majuscules, accents, the/a/an/to,
 * texte entre parenthèses ignorés).
 */
public final class Vocab {

    private Vocab() {
    }

    /** Une ligne de la liste. */
    public record Entry(String english, String french) {
    }

    /** Une question : un mot français et toutes ses bonnes réponses anglaises. */
    public record Prompt(String french, List<String> english, Set<String> answers) {

        /** "the Sun / the sun" → "the Sun" (au plus deux réponses affichées). */
        public String shownAnswers() {
            return String.join(" / ", english.subList(0, Math.min(2, english.size())));
        }

        /** Première lettre de la première réponse, pour l'indice. */
        public String hint() {
            String first = answers.iterator().next();
            return first.isEmpty() ? "" : first.substring(0, 1) + "…";
        }
    }

    /** "the Sun = le Soleil" ou "the Sun - le Soleil" (null si la ligne n'est pas valable). */
    public static Entry parse(String line) {
        if (line == null) {
            return null;
        }
        String s = line.trim();
        int at = s.indexOf(" = ");
        int len = 3;
        if (at < 0) {
            at = s.indexOf(" - ");
        }
        if (at < 0) {
            at = s.indexOf('=');
            len = 1;
        }
        if (at <= 0) {
            return null;
        }
        String en = s.substring(0, at).trim();
        String fr = s.substring(at + len).trim();
        if (en.isEmpty() || fr.isEmpty() || normalize(en).isEmpty()) {
            return null;
        }
        return new Entry(en, fr);
    }

    private static String base(String s) {
        String t = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        t = t.replaceAll("\\([^)]*\\)", " ");
        t = t.replace("’", "'").replace("'", "");
        t = t.replaceAll("[^a-z0-9]+", " ");
        return t.trim().replaceAll(" +", " ");
    }

    /** Réponse anglaise comparable : "The Moon's (US)" → "moons", "to Rotate" → "rotate", "a celestial body" → "celestial body". */
    public static String normalize(String english) {
        String t = base(english);
        for (String article : new String[]{"the ", "an ", "a ", "to "}) {
            if (t.startsWith(article) && t.length() > article.length()) {
                return t.substring(article.length());
            }
        }
        return t;
    }

    /**
     * Mot français comparable, sans article : "l'Univers" → "univers", "une tempête (en mer)" → "tempête".
     * Les accents comptent : "étoilé" (starry) n'est pas "étoile" (star).
     */
    static String frenchKey(String french) {
        String t = Normalizer.normalize(french.toLowerCase(Locale.ROOT), Normalizer.Form.NFC);
        t = t.replaceAll("\\([^)]*\\)", " ").replace("’", "'").replaceAll("[^\\p{L}\\p{N}']+", " ").trim();
        for (String article : new String[]{"l'", "le ", "la ", "les ", "un ", "une ", "des ", "du "}) {
            if (t.startsWith(article)) {
                t = t.substring(article.length());
                break;
            }
        }
        return t.replace("'", " ").trim().replaceAll(" +", " ");
    }

    /** Nombre de mots de la réponse (sans article). */
    public static int words(String english) {
        String n = normalize(english);
        return n.isEmpty() ? 0 : n.split(" ").length;
    }

    /**
     * Une question par mot français (le premier avant un éventuel "/"), avec toutes ses traductions : "étoilé"
     * accepte starlit et starry. Un mot après "/" ajoute seulement une bonne réponse à la question de ce mot si elle
     * existe ("a storm = un orage / une tempête" : storm est accepté pour "un orage" et pour "une tempête").
     * Les réponses de plus de maxWords mots sont ignorées (0 = pas de limite).
     */
    public static List<Prompt> prompts(List<Entry> entries, int maxWords) {
        List<Entry> kept = new ArrayList<>();
        for (Entry e : entries) {
            if (maxWords <= 0 || words(e.english()) <= maxWords) {
                kept.add(e);
            }
        }
        Map<String, List<Entry>> groups = new LinkedHashMap<>();
        Map<String, String> shownFrench = new HashMap<>();
        for (Entry e : kept) {
            String key = frenchKey(e.french().split("/")[0]);
            if (!key.isEmpty()) {
                groups.computeIfAbsent(key, k -> new ArrayList<>()).add(e);
                shownFrench.putIfAbsent(key, e.french());
            }
        }
        for (Entry e : kept) {
            String[] alternatives = e.french().split("/");
            for (int i = 1; i < alternatives.length; i++) {
                List<Entry> group = groups.get(frenchKey(alternatives[i]));
                if (group != null && !group.contains(e)) {
                    group.add(e);
                }
            }
        }
        List<Prompt> prompts = new ArrayList<>();
        for (Map.Entry<String, List<Entry>> group : groups.entrySet()) {
            Set<String> answers = new LinkedHashSet<>();
            List<String> shown = new ArrayList<>();
            for (Entry e : group.getValue()) {
                if (answers.add(normalize(e.english()))) {
                    shown.add(e.english());
                }
            }
            prompts.add(new Prompt(shownFrench.get(group.getKey()), shown, answers));
        }
        return prompts;
    }

    /** Fautes acceptées pour une réponse de cette longueur. */
    static int allowedTypos(int length, int typos) {
        if (typos <= 0) {
            return 0;
        }
        int max = length >= 8 ? 2 : length >= 5 ? 1 : 0;
        return Math.min(typos, max);
    }

    /** La saisie correspond-elle à cette question ? */
    public static boolean matches(String input, Prompt prompt, int typos) {
        String n = normalize(input);
        if (n.isEmpty()) {
            return false;
        }
        if (prompt.answers().contains(n)) {
            return true;
        }
        for (String answer : prompt.answers()) {
            int allowed = allowedTypos(answer.length(), typos);
            if (allowed > 0 && Math.abs(answer.length() - n.length()) <= allowed && distance(n, answer) <= allowed) {
                return true;
            }
        }
        return false;
    }

    /** Index de la question à laquelle répond la saisie (réponse exacte d'abord), ou -1. */
    public static int match(String input, List<Prompt> prompts, int typos) {
        for (int i = 0; i < prompts.size(); i++) {
            if (matches(input, prompts.get(i), 0)) {
                return i;
            }
        }
        if (typos > 0) {
            for (int i = 0; i < prompts.size(); i++) {
                if (matches(input, prompts.get(i), typos)) {
                    return i;
                }
            }
        }
        return -1;
    }

    /** Distance de Damerau-Levenshtein (lettre en trop, en moins, changée ou deux lettres inversées). */
    static int distance(String a, String b) {
        int[][] d = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) {
            d[i][0] = i;
        }
        for (int j = 0; j <= b.length(); j++) {
            d[0][j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
                }
            }
        }
        return d[a.length()][b.length()];
    }

    /**
     * Ce qu'un message du chat donne comme réponses.
     *
     * @param found   index (dans la manche) de chaque bonne réponse trouvée dans le message
     * @param right   texte tapé pour chaque bonne réponse (même ordre que found)
     * @param wrong   morceaux du message qui ne sont pas des réponses de la manche
     * @param guesses nombre de propositions du message (réponses trouvées + mots en trop)
     */
    public record Attempt(List<Integer> found, List<String> right, List<String> wrong, int guesses) {
    }

    /**
     * Cherche les réponses de la manche dans un message : "sun, comet; mist", "the sun comet mist" ou même
     * "je crois que c'est sun" (la phrase contient une réponse : elle ne doit pas être montrée aux autres).
     *
     * @return null si le message ne contient aucune bonne réponse (message de chat normal)
     */
    public static Attempt attempt(String message, List<Prompt> prompts, int typos) {
        String trimmed = message == null ? "" : message.trim();
        if (trimmed.isEmpty() || trimmed.length() > 256) {
            return null;
        }
        List<Integer> found = new ArrayList<>();
        List<String> right = new ArrayList<>();
        List<String> wrong = new ArrayList<>();
        int guesses = 0;
        for (String part : trimmed.split("[,;/|]")) {
            if (part.isBlank()) {
                continue;
            }
            int whole = match(part, prompts, typos);
            if (whole >= 0) {
                found.add(whole);
                right.add(part.trim());
                guesses++;
                continue;
            }
            // Réponses au milieu du morceau : on prend à chaque fois la plus longue suite de mots qui marche
            String[] tokens = base(part).split(" ");
            List<String> miss = new ArrayList<>();
            int i = 0;
            while (i < tokens.length) {
                if (tokens[i].isEmpty()) {
                    i++;
                    continue;
                }
                int best = -1;
                int bestEnd = -1;
                for (int j = Math.min(tokens.length, i + 6); j > i; j--) {
                    int idx = match(String.join(" ", Arrays.copyOfRange(tokens, i, j)), prompts, typos);
                    if (idx >= 0) {
                        best = idx;
                        bestEnd = j;
                        break;
                    }
                }
                if (best >= 0) {
                    if (!miss.isEmpty()) {
                        wrong.add(String.join(" ", miss));
                        miss.clear();
                    }
                    found.add(best);
                    right.add(String.join(" ", Arrays.copyOfRange(tokens, i, bestEnd)));
                    guesses++;
                    i = bestEnd;
                } else {
                    miss.add(tokens[i]);
                    guesses++;
                    i++;
                }
            }
            if (!miss.isEmpty()) {
                wrong.add(String.join(" ", miss));
            }
        }
        if (found.isEmpty()) {
            return null;
        }
        return new Attempt(found, right, wrong, guesses);
    }

    /**
     * Tire n questions au hasard, en évitant les mots posés récemment (clés de {@link #key}) et deux questions
     * qui auraient une même réponse. Si la liste est trop courte, les mots récents reviennent.
     */
    public static List<Prompt> draw(List<Prompt> pool, int n, Collection<String> recent, Random random) {
        List<Prompt> shuffled = new ArrayList<>(pool);
        Collections.shuffle(shuffled, random);
        List<Prompt> chosen = new ArrayList<>();
        Set<String> answers = new HashSet<>();
        for (boolean allowRecent : new boolean[]{false, true}) {
            for (Prompt p : shuffled) {
                if (chosen.size() >= n) {
                    return chosen;
                }
                if (chosen.contains(p) || (!allowRecent && recent.contains(key(p)))
                        || p.answers().stream().anyMatch(answers::contains)) {
                    continue;
                }
                chosen.add(p);
                answers.addAll(p.answers());
            }
        }
        return chosen;
    }

    /** Identifiant stable d'une question (pour ne pas reposer les mêmes mots tout de suite). */
    public static String key(Prompt prompt) {
        return frenchKey(prompt.french().split("/")[0]);
    }
}
