package fr.slipers.xsmp.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.slipers.xsmp.apply.Question;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Vérification des modifs envoyées par le site (on ne fait jamais confiance au JSON reçu). */
class WebEditorTest {

    private static JsonArray array(String json) {
        return JsonParser.parseString(json).getAsJsonArray();
    }

    @Test
    void validFormIsKept() {
        List<String> errors = new ArrayList<>();
        List<Question> qs = WebEditor.parseQuestions(array("""
                [{"id":"age","type":"text","text":"  Quel âge ?  ","min-length":2,"max-length":80},
                 {"id":"q2","type":"choice","text":"Choix","choices":["A"," B ","C"],"accepted":[0,2]},
                 {"id":"q3","type":"yes_no","text":"Oui ?","accepted":[1]},
                 {"id":"q4","type":"rules","text":"Règlement","pages":["Page 1","   ","Page 3"]}]
                """), errors);
        assertTrue(errors.isEmpty(), errors.toString());
        assertEquals(4, qs.size());
        assertEquals("Quel âge ?", qs.get(0).text());
        assertEquals(2, qs.get(0).minLength());
        assertEquals(80, qs.get(0).maxLength());
        assertEquals(List.of("A", "B", "C"), qs.get(1).choices());
        assertEquals(List.of(0, 2), new ArrayList<>(qs.get(1).accepted()));
        assertEquals(List.of(1), new ArrayList<>(qs.get(2).accepted()));
        assertEquals(List.of("Page 1", "Page 3"), qs.get(3).pages());
    }

    @Test
    void lengthsAreClamped() {
        List<String> errors = new ArrayList<>();
        Question q = WebEditor.parseQuestions(array("[{\"id\":\"a\",\"type\":\"text\",\"text\":\"T\",\"min-length\":900,\"max-length\":9999}]"), errors).getFirst();
        assertEquals(Question.INPUT_LIMIT * 5, q.maxLength());
        assertTrue(q.minLength() <= q.maxLength());
    }

    @Test
    void acceptingEverythingMeansNoRestriction() {
        List<String> errors = new ArrayList<>();
        List<Question> qs = WebEditor.parseQuestions(array("""
                [{"id":"a","type":"yes_no","text":"T","accepted":[0,1,7]},
                 {"id":"b","type":"choice","text":"T","choices":["x","y"],"accepted":[0,1,-1,5]}]
                """), errors);
        assertTrue(qs.get(0).accepted().isEmpty());
        assertTrue(qs.get(1).accepted().isEmpty());
    }

    @Test
    void badQuestionsAreRefused() {
        List<String> errors = new ArrayList<>();
        WebEditor.parseQuestions(array("""
                [{"id":"a","type":"pizza","text":"T"},
                 {"id":"b","type":"text","text":"   "},
                 {"id":"c","type":"choice","text":"T","choices":["seul"]},
                 {"id":"d","type":"rules","text":"T","pages":[" "]},
                 "pas un objet"]
                """), errors);
        assertEquals(5, errors.size(), errors.toString());
    }

    @Test
    void tooManyQuestions() {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i <= WebEditor.MAX_QUESTIONS; i++) {
            json.append(i == 0 ? "" : ",").append("{\"type\":\"text\",\"text\":\"Q").append(i).append("\"}");
        }
        List<String> errors = new ArrayList<>();
        assertTrue(WebEditor.parseQuestions(array(json.append("]").toString()), errors).isEmpty());
        assertFalse(errors.isEmpty());
    }

    @Test
    void missingOrDuplicateIdsAreRegenerated() {
        List<String> errors = new ArrayList<>();
        List<Question> qs = WebEditor.parseQuestions(array("""
                [{"id":"same","type":"text","text":"1"},{"id":"same","type":"text","text":"2"},
                 {"type":"text","text":"3"},{"id":"BAD ID!","type":"text","text":"4"}]
                """), errors);
        assertEquals("same", qs.get(0).id());
        assertNotEquals("same", qs.get(1).id());
        assertEquals(4, qs.stream().map(Question::id).distinct().count());
        qs.forEach(q -> assertTrue(q.id().matches("[a-z0-9_-]{1,32}"), q.id()));
    }

    @Test
    void settingsAreCheckedAndClamped() {
        List<String> errors = new ArrayList<>();
        JsonObject o = JsonParser.parseString("""
                {"enabled":true,"auto-refuse-hours":5000,"default-refuse-hours":0,"faction-chat-prefix":" @ ",
                 "messages.welcome":"Salut","notify.sound":"oui","inconnu":3}
                """).getAsJsonObject();
        Map<String, Object> s = WebEditor.parseSettings(o, errors);
        assertTrue(errors.isEmpty(), errors.toString());
        assertEquals(true, s.get("enabled"));
        assertEquals(720, s.get("auto-refuse-hours"));
        assertEquals(1, s.get("default-refuse-hours"));
        assertEquals("@", s.get("faction-chat-prefix"));
        assertEquals("Salut", s.get("messages.welcome"));
        assertFalse(s.containsKey("notify.sound"), "un texte n'est pas un booléen");
        assertFalse(s.containsKey("inconnu"));
    }

    @Test
    void emptyOrTooLongTextsAreRefused() {
        List<String> errors = new ArrayList<>();
        JsonObject o = new JsonObject();
        o.addProperty("faction-chat-prefix", "!!!!");
        o.addProperty("messages.welcome", "   ");
        WebEditor.parseSettings(o, errors);
        assertEquals(2, errors.size(), errors.toString());
    }
}
