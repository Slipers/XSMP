package fr.slipers.xsmp;

import fr.slipers.xsmp.chat.Emojis;
import fr.slipers.xsmp.rank.Rank;
import fr.slipers.xsmp.util.Glyphs;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Vérifie que la police du pack (icons.json) correspond aux caractères utilisés dans le code
 * et que toutes les textures existent.
 */
class PackFontTest {

    private static String esc(char ch) {
        return String.format("\\u%04x", (int) ch);
    }

    private String read(String path) throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, path + " introuvable");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void assertResource(String path) {
        assertNotNull(getClass().getClassLoader().getResource(path), path + " introuvable");
    }

    @Test
    void fontMatchesRanksAndEmojis() throws IOException {
        assertResource("pack/pack.mcmeta");
        assertResource("pack/pack.png");
        String font = read("pack/assets/xsmp/font/icons.json");
        assertTrue(font.contains("\"" + esc(Glyphs.SPACE) + "\""), "espace manquant dans icons.json");
        for (Rank rank : Rank.values()) {
            String file = "xsmp:font/badge/" + rank.id() + ".png";
            assertTrue(font.contains("\"file\": \"" + file + "\", \"height\": 9, \"ascent\": 8, \"chars\": [\"" + esc(rank.glyph()) + "\"]"),
                    "badge " + rank.id() + " absent ou mauvais caractère dans icons.json");
            assertResource("pack/assets/xsmp/textures/font/badge/" + rank.id() + ".png");
        }
        for (String name : Emojis.NAMES) {
            String file = "xsmp:font/emoji/" + name + ".png";
            assertTrue(font.contains("\"file\": \"" + file + "\", \"height\": 9, \"ascent\": 8, \"chars\": [\"" + esc(Emojis.glyphOf(name)) + "\"]"),
                    "emoji " + name + " absent ou mauvais caractère dans icons.json");
            assertResource("pack/assets/xsmp/textures/font/emoji/" + name + ".png");
        }
    }
}
