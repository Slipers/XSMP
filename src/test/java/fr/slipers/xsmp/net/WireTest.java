package fr.slipers.xsmp.net;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireTest {

    @Test
    void shortMessageIsOnePart() {
        JsonObject b = new JsonObject();
        b.addProperty("player", "b3c1e8a0-0000-0000-0000-000000000001");
        b.addProperty("text", "Salut é ♥");
        List<byte[]> parts = Wire.encode("pm", b);
        assertEquals(1, parts.size());
        Wire.Message m = new Wire.Assembler().accept(parts.getFirst());
        assertNotNull(m);
        assertEquals("pm", m.type());
        assertEquals("Salut é ♥", m.body().get("text").getAsString());
    }

    @Test
    void longMessageIsSplitUnder32KiBAndReassembled() {
        String doc = "joueurs:\n" + "  x: [amis, ignores, options]\n".repeat(8000);
        JsonObject b = new JsonObject();
        b.addProperty("doc", doc);
        List<byte[]> parts = Wire.encode("friends", b);
        assertTrue(parts.size() > 1);
        for (byte[] p : parts) {
            assertTrue(p.length < 32 * 1024, "morceau trop gros : " + p.length);
        }
        // Les morceaux peuvent arriver dans le désordre
        List<byte[]> shuffled = new ArrayList<>(parts);
        Collections.reverse(shuffled);
        Wire.Assembler a = new Wire.Assembler();
        Wire.Message m = null;
        for (int i = 0; i < shuffled.size(); i++) {
            m = a.accept(shuffled.get(i));
            if (i < shuffled.size() - 1) {
                assertNull(m);
            }
        }
        assertNotNull(m);
        assertEquals("friends", m.type());
        assertEquals(doc, m.body().get("doc").getAsString());
    }

    @Test
    void garbageIsIgnored() {
        assertNull(new Wire.Assembler().accept(new byte[]{1, 2, 3}));
    }
}
