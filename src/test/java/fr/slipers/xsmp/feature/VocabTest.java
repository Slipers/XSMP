package fr.slipers.xsmp.feature;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VocabTest {

    private static List<Vocab.Prompt> prompts(String... lines) {
        List<Vocab.Entry> entries = new ArrayList<>();
        for (String line : lines) {
            entries.add(Vocab.parse(line));
        }
        return Vocab.prompts(entries, 4);
    }

    private static Vocab.Prompt find(List<Vocab.Prompt> prompts, String french) {
        return prompts.stream().filter(p -> Vocab.key(p).equals(Vocab.frenchKey(french))).findFirst().orElseThrow();
    }

    @Test
    void parseLines() {
        assertEquals(new Vocab.Entry("the Sun", "le Soleil"), Vocab.parse("the Sun = le Soleil"));
        assertEquals(new Vocab.Entry("a black-iced road", "une route verglacée"), Vocab.parse("  a black-iced road - une route verglacée "));
        assertEquals(new Vocab.Entry("rain", "la pluie"), Vocab.parse("rain=la pluie"));
        assertNull(Vocab.parse("rien à voir"));
        assertNull(Vocab.parse(" = le vide"));
        assertNull(Vocab.parse(null));
    }

    @Test
    void normalizeIgnoresCaseAccentsArticlesAndParentheses() {
        assertEquals("sun", Vocab.normalize("The Sun"));
        assertEquals("rotate", Vocab.normalize("to Rotate"));
        assertEquals("celestial body", Vocab.normalize("a celestial body"));
        assertEquals("eclipse", Vocab.normalize("an eclipse"));
        assertEquals("big dipper", Vocab.normalize("the Big Dipper (US)"));
        assertEquals("moons first quarter", Vocab.normalize("the moon's first quarter"));
        assertEquals("black iced roads", Vocab.normalize("black-iced roads"));
        assertEquals("cafe", Vocab.normalize("Café"));
        // un seul article retiré
        assertEquals("a", Vocab.normalize("the a"));
        assertEquals("the", Vocab.normalize("the"));
        assertEquals(2, Vocab.words("a black hole"));
        assertEquals(6, Vocab.words("Every cloud has a silver lining"));
    }

    @Test
    void frenchKeyGroupsSameWord() {
        assertEquals("univers", Vocab.frenchKey("l'univers"));
        assertEquals("tempête", Vocab.frenchKey("une tempête (en mer)"));
        assertEquals("soleil", Vocab.frenchKey("le soleil (lumière)"));
        assertEquals("grande ourse", Vocab.frenchKey("la Grande Ourse"));
        assertEquals("eau de pluie", Vocab.frenchKey("l'eau de pluie"));
        assertEquals("étoilé", Vocab.frenchKey("Étoilé"));
        assertEquals("étoile", Vocab.frenchKey("une étoile"));
    }

    @Test
    void sameFrenchWordAcceptsEveryTranslation() {
        List<Vocab.Prompt> ps = prompts("starlit = étoilé", "starry = étoilé", "to rotate = tourner", "to revolve = tourner / graviter",
                "the Sun = le Soleil", "the sun = le soleil", "sunshine = le soleil (lumière)", "a comet = une comète");
        assertEquals(4, ps.size());
        Vocab.Prompt star = find(ps, "étoilé");
        assertEquals(Set.of("starlit", "starry"), star.answers());
        assertEquals("starlit / starry", star.shownAnswers());
        assertEquals(Set.of("rotate", "revolve"), find(ps, "tourner").answers());
        assertTrue(ps.stream().noneMatch(p -> p.french().contains("graviter")), "graviter n'a pas de question à lui");
        Vocab.Prompt sun = find(ps, "le Soleil");
        assertEquals(Set.of("sun", "sunshine"), sun.answers());
        assertEquals("the Sun / sunshine", sun.shownAnswers());
        assertEquals("s…", sun.hint());
    }

    @Test
    void longAnswersAreLeftOut() {
        List<Vocab.Entry> entries = List.of(Vocab.parse("Every cloud has a silver lining = À quelque chose malheur est bon"),
                Vocab.parse("the outlook for the day = prévisions pour la journée"), Vocab.parse("a cloud = un nuage"));
        assertEquals(1, Vocab.prompts(entries, 3).size());
        assertEquals(2, Vocab.prompts(entries, 4).size());
        assertEquals(2, Vocab.prompts(entries, 5).size());
        assertEquals(3, Vocab.prompts(entries, 0).size());
    }

    @Test
    void exactSpellingByDefault() {
        Vocab.Prompt comet = find(prompts("a comet = une comète"), "une comète");
        assertTrue(Vocab.matches("comet", comet, 0));
        assertTrue(Vocab.matches("A COMET", comet, 0));
        assertTrue(Vocab.matches("  the comet ", comet, 0));
        assertFalse(Vocab.matches("comett", comet, 0));
        assertFalse(Vocab.matches("", comet, 0));

        Vocab.Prompt thunder = find(prompts("a thunderstorm = un orage"), "un orage");
        assertFalse(Vocab.matches("thunderstrom", thunder, 0));
        assertTrue(Vocab.matches("thunderstrom", thunder, 1)); // lettres inversées
        assertTrue(Vocab.matches("thundrstorm", thunder, 1));
        assertFalse(Vocab.matches("thndrstorm", thunder, 1));
        assertTrue(Vocab.matches("thndrstorm", thunder, 2));
        // mots courts : jamais de faute acceptée
        Vocab.Prompt ice = find(prompts("ice = la glace"), "la glace");
        assertFalse(Vocab.matches("ise", ice, 2));
        assertEquals(1, Vocab.distance("thunderstorm", "thunderstrom"));
    }

    private static final List<Vocab.Prompt> ROUND = prompts("the Sun = le Soleil", "a comet = une comète", "a black hole = un trou noir");

    @Test
    void attemptWithSeparators() {
        Vocab.Attempt a = Vocab.attempt("sun, comet; black hole", ROUND, 0);
        assertNotNull(a);
        assertEquals(List.of(0, 1, 2), a.found());
        assertEquals(List.of(), a.wrong());
        assertEquals(3, a.guesses());

        Vocab.Attempt b = Vocab.attempt("sun, moon / black hole", ROUND, 0);
        assertNotNull(b);
        assertEquals(List.of(0, 2), b.found());
        assertEquals(List.of("moon"), b.wrong());
    }

    @Test
    void attemptWithSpacesOnly() {
        Vocab.Attempt a = Vocab.attempt("the sun a comet black hole", ROUND, 0);
        assertNotNull(a);
        assertEquals(List.of(0, 1, 2), a.found());
        assertEquals(List.of("the sun", "a comet", "black hole"), a.right());
        assertEquals(3, a.guesses());

        Vocab.Attempt b = Vocab.attempt("Sun Moon Comet", ROUND, 0);
        assertNotNull(b);
        assertEquals(List.of(0, 1), b.found());
        assertEquals(List.of("moon"), b.wrong());
    }

    @Test
    void sentenceWithAnAnswerIsHidden() {
        // Souffler la réponse dans une phrase : le message est quand même une "tentative" (donc caché)
        Vocab.Attempt a = Vocab.attempt("c'est black hole je crois", ROUND, 0);
        assertNotNull(a);
        assertEquals(List.of(2), a.found());
        assertTrue(a.guesses() > 3);
    }

    @Test
    void normalChatIsNotAnAttempt() {
        assertNull(Vocab.attempt("salut tout le monde", ROUND, 0));
        assertNull(Vocab.attempt("moon, star", ROUND, 0));
        assertNull(Vocab.attempt("", ROUND, 0));
        assertNull(Vocab.attempt("x".repeat(300) + " sun", ROUND, 0));
        // "sunny" n'est pas "sun" (orthographe exacte)
        assertNull(Vocab.attempt("sunny", ROUND, 0));
    }

    @Test
    void drawAvoidsRecentWordsAndSharedAnswers() {
        List<Vocab.Prompt> pool = prompts("a gust of wind = une rafale", "a gust of wind = une rafale de vent", "to abate = se calmer",
                "to abate = tomber", "rain = la pluie", "snow = la neige", "hail = la grêle");
        assertEquals(7, pool.size());
        for (int seed = 0; seed < 50; seed++) {
            List<Vocab.Prompt> drawn = Vocab.draw(pool, 5, List.of(), new Random(seed));
            Set<String> answers = new HashSet<>();
            for (Vocab.Prompt p : drawn) {
                for (String answer : p.answers()) {
                    assertTrue(answers.add(answer), "Deux questions avec la même réponse : " + answer);
                }
            }
            assertEquals(5, drawn.size());
        }
        List<String> recent = List.of("pluie", "neige");
        for (int seed = 0; seed < 50; seed++) {
            List<Vocab.Prompt> drawn = Vocab.draw(pool, 3, recent, new Random(seed));
            assertEquals(3, drawn.size());
            assertTrue(drawn.stream().noneMatch(p -> recent.contains(Vocab.key(p))));
        }
        // Liste trop courte : les mots récents reviennent
        assertEquals(5, Vocab.draw(pool, 5, List.of("pluie", "neige", "grêle"), new Random(1)).size());
        assertEquals(2, Vocab.draw(pool.subList(4, 6), 3, List.of(), new Random(1)).size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void defaultWordList() throws Exception {
        Map<String, Object> root;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(VocabQuiz.FILE)) {
            assertNotNull(in, VocabQuiz.FILE + " introuvable");
            root = new Yaml().load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        Map<String, Object> meteo = (Map<String, Object>) ((Map<String, Object>) root.get("lists")).get("meteo");
        assertEquals("Le monde et la météo", meteo.get("name"));
        List<String> lines = (List<String>) meteo.get("words");
        List<Vocab.Entry> entries = new ArrayList<>();
        for (String line : lines) {
            Vocab.Entry e = Vocab.parse(line);
            assertNotNull(e, "Ligne invalide : " + line);
            entries.add(e);
        }
        assertTrue(lines.contains("Every cloud has a silver lining = À quelque chose malheur est bon"));
        assertFalse(lines.stream().anyMatch(l -> l.contains("WORDS")), "Les titres de section ne sont pas des mots");
        List<Vocab.Prompt> ps = Vocab.prompts(entries, 4);
        assertTrue(ps.size() > 100, "seulement " + ps.size() + " questions");
        assertTrue(ps.stream().allMatch(p -> p.answers().stream().allMatch(a -> a.split(" ").length <= 4)));
        assertTrue(ps.stream().noneMatch(p -> p.answers().contains("every cloud has a silver lining")));
        assertTrue(ps.stream().noneMatch(p -> p.answers().contains("it never rains but it pours")));
        assertEquals(Set.of("starlit", "starry"), find(ps, "étoilé").answers());
        assertEquals(Set.of("great bear", "big dipper"), find(ps, "la Grande Ourse").answers());
        assertTrue(find(ps, "brumeux").answers().containsAll(Set.of("foggy", "misty", "hazy")));
        assertTrue(find(ps, "une pluie battante").answers().containsAll(Set.of("heavy rain", "pouring rain", "driving rain", "pelting rain")));
        // "a storm = un orage / une tempête" : storm est accepté pour les deux, et "un orage" a sa propre question
        assertEquals(Set.of("storm", "thunderstorm"), find(ps, "un orage").answers());
        assertEquals(Set.of("tempest", "storm"), find(ps, "une tempête").answers());
        assertEquals(Set.of("lightning"), find(ps, "les éclairs").answers());
        assertEquals(Set.of("flash of lightning"), find(ps, "un éclair").answers());
        assertEquals(Set.of("icy"), find(ps, "glacé").answers());
        assertEquals(Set.of("ice"), find(ps, "la glace").answers());
        assertEquals(Set.of("star"), find(ps, "une étoile").answers());
    }

    @Test
    void listIds() {
        assertEquals("le-monde-et-la-meteo", VocabQuiz.slug("Le monde et la météo"));
        assertEquals("liste", VocabQuiz.slug("✦✦"));
        assertTrue(VocabQuiz.slug("Une très très longue liste de vocabulaire").length() <= 24);
        assertEquals("8,4 s", VocabQuiz.seconds(8400).replace(' ', ' ').replace(' ', ' '));
    }
}
