package fr.slipers.xsmp.apply;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApplyTest {

    @Test
    void questionsSurviveSaveAndLoad() throws Exception {
        List<Question> defaults = Question.defaults();
        YamlConfiguration yml = new YamlConfiguration();
        yml.set("questions", defaults.stream().map(Question::serialize).toList());
        YamlConfiguration reloaded = new YamlConfiguration();
        reloaded.loadFromString(yml.saveToString());
        List<Question> loaded = Question.load(reloaded, "questions");
        assertEquals(defaults.size(), loaded.size());
        for (int i = 0; i < defaults.size(); i++) {
            Question a = defaults.get(i);
            Question b = loaded.get(i);
            assertEquals(a.id(), b.id());
            assertEquals(a.type(), b.type());
            assertEquals(a.text(), b.text());
            assertEquals(a.choices(), b.choices());
            assertEquals(a.accepted(), b.accepted());
            assertEquals(a.minLength(), b.minLength());
            assertEquals(a.maxLength(), b.maxLength());
            assertEquals(a.pages(), b.pages());
        }
    }

    @Test
    void eliminatoryAnswers() {
        Question yesNo = new Question("q", Question.Type.YES_NO, "Tu vas grief ?");
        assertFalse(yesNo.refuses("Oui"), "aucune contrainte = tout est accepté");
        yesNo.accepted().add(1);
        assertTrue(yesNo.refuses("Oui"));
        assertFalse(yesNo.refuses("Non"));
        assertFalse(yesNo.refuses("non"));

        Question choice = new Question("c", Question.Type.CHOICE, "Âge ?");
        choice.choices().addAll(List.of("-13", "13-17", "18+"));
        choice.accepted().addAll(List.of(1, 2));
        assertTrue(choice.refuses("-13"));
        assertFalse(choice.refuses("18+"));
        assertFalse(choice.refuses("réponse inconnue"));

        Question text = new Question("t", Question.Type.TEXT, "Présente-toi");
        assertFalse(text.refuses("n'importe quoi"));
        // Changer de type efface les réponses attendues
        yesNo.type(Question.Type.TEXT);
        assertTrue(yesNo.accepted().isEmpty());
    }

    @Test
    void applicationSurvivesSaveAndLoad() throws Exception {
        UUID id = UUID.randomUUID();
        Application app = new Application(id, "Steve");
        app.number(Application.newNumber(new Random(42)));
        app.status(Application.Status.REFUSED);
        app.stage(Application.Stage.REVIEWING);
        app.draft().put("age", "17");
        app.answers().add(new Application.Answer("Âge ?", "17", false));
        app.answers().add(new Application.Answer("Grief ?", "Oui", true));
        app.submittedAt(1000);
        app.seen("Admin", 2000);
        app.decided("Admin", 3000);
        app.reason("Trop jeune");
        app.reapplyAt(Application.NEVER);
        app.faction("rouge");
        app.adminNote("note");
        app.publicNote("patience");
        app.attempts(2);
        app.welcomed(false);

        YamlConfiguration yml = new YamlConfiguration();
        app.save(yml.createSection("a"));
        YamlConfiguration reloaded = new YamlConfiguration();
        reloaded.loadFromString(yml.saveToString());
        Application b = Application.load(id, reloaded.getConfigurationSection("a"));

        assertEquals("Steve", b.name());
        assertEquals(app.number(), b.number());
        assertEquals(6, b.number().length());
        assertEquals(Application.Status.REFUSED, b.status());
        assertEquals(Application.Stage.REVIEWING, b.stage());
        assertEquals("17", b.draft().get("age"));
        assertEquals(app.answers(), b.answers());
        assertEquals(2000, b.seenAt());
        assertEquals("Admin", b.decidedBy());
        assertEquals("Trop jeune", b.reason());
        assertEquals(Application.NEVER, b.reapplyAt());
        assertFalse(b.canReapply(Long.MAX_VALUE), "refus définitif");
        assertEquals("rouge", b.faction());
        assertEquals("patience", b.publicNote());
        assertEquals(2, b.attempts());
        assertFalse(b.welcomed());
    }

    @Test
    void reapplyDelay() {
        Application app = new Application(UUID.randomUUID(), "Alex");
        app.status(Application.Status.REFUSED);
        app.reapplyAt(0);
        assertTrue(app.canReapply(1));
        app.reapplyAt(5000);
        assertFalse(app.canReapply(4999));
        assertTrue(app.canReapply(5000));
        app.restart();
        assertEquals(Application.Status.DRAFT, app.status());
    }

    @Test
    void wrapKeepsWordsAndWidth() {
        List<String> lines = ApplicationManager.wrap("Pourquoi veux-tu rejoindre ce serveur entre potes plutôt qu'un autre ?", 20);
        assertNotNull(lines);
        assertTrue(lines.size() > 2);
        assertEquals("Pourquoi veux-tu rejoindre ce serveur entre potes plutôt qu'un autre ?", String.join(" ", lines));
        for (String l : lines) {
            assertTrue(l.length() <= 20 || !l.contains(" "), l);
        }
    }

    @Test
    void discussionSurvivesSaveAndLoadWithUnreadCounts() throws Exception {
        UUID id = UUID.randomUUID();
        Application app = new Application(id, "Candidat");
        app.status(Application.Status.PENDING);
        app.stage(Application.Stage.ATTENTION);
        app.messages().add(new Application.Message(true, "Admin", "Tu joues depuis quand ?", 1000));
        app.staffReadAt(1000);
        app.messages().add(new Application.Message(false, "Candidat", "Depuis 2015 !", 2000));
        app.messages().add(new Application.Message(false, "Candidat", "Surtout en survie.", 3000));

        YamlConfiguration yml = new YamlConfiguration();
        app.save(yml.createSection("a"));
        YamlConfiguration reloaded = new YamlConfiguration();
        reloaded.loadFromString(yml.saveToString());
        Application back = Application.load(id, reloaded.getConfigurationSection("a"));

        assertEquals(Application.Stage.ATTENTION, back.stage());
        assertEquals(3, back.messages().size());
        assertTrue(back.messages().getFirst().staff());
        assertEquals("Admin", back.messages().getFirst().author());
        assertEquals("Surtout en survie.", back.messages().get(2).text());
        assertEquals(3000, back.messages().get(2).at());
        // Le candidat n'a pas encore ouvert la discussion : le message de l'équipe est non lu
        assertEquals(1, back.unreadByPlayer());
        // L'équipe n'a pas lu les deux réponses
        assertEquals(2, back.unreadByStaff());
        assertEquals(2, ApplicationManager.playerStreak(back));

        back.playerReadAt(3000);
        back.staffReadAt(3000);
        assertEquals(0, back.unreadByPlayer());
        assertEquals(0, back.unreadByStaff());

        // Nouvelle candidature : le fil repart à zéro
        back.restart();
        assertTrue(back.messages().isEmpty());
        assertEquals(0, ApplicationManager.playerStreak(back));
    }
}
