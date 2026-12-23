package fr.slipers.xsmp;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.slipers.xsmp.chat.Emojis;
import fr.slipers.xsmp.rank.Rank;
import fr.slipers.xsmp.util.Glyphs;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    // Les sources du pack ne sont plus copiées telles quelles dans le jar (seul le zip l'est) : on les lit sur le disque
    private static final Path SRC = Path.of("src/main/resources");

    private String read(String path) throws IOException {
        Path file = SRC.resolve(path);
        assertTrue(Files.isRegularFile(file), path + " introuvable");
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    private void assertResource(String path) {
        assertTrue(Files.isRegularFile(SRC.resolve(path)), path + " introuvable");
    }

    @Test
    void zipIsBundled() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("xsmp-pack.zip")) {
            assertNotNull(in, "xsmp-pack.zip absent du jar");
            try (ZipInputStream zip = new ZipInputStream(in)) {
                boolean font = false;
                for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                    assertEquals(ZipEntry.STORED, e.getMethod(), "entrée compressée : " + e.getName());
                    font |= e.getName().equals("assets/xsmp/font/icons.json");
                }
                assertTrue(font, "icons.json absent du zip");
            }
        }
    }

    /** Une seule règle oubliée et le jeu refuse toute la police : des carrés à la place des images. */
    @Test
    void clientAcceptsEveryFont() throws IOException {
        List<Path> fonts;
        try (Stream<Path> all = Files.list(SRC.resolve("pack/assets/xsmp/font"))) {
            fonts = all.filter(f -> f.toString().endsWith(".json")).toList();
        }
        assertTrue(fonts.size() >= 4, "polices : " + fonts);
        for (Path font : fonts) {
            for (JsonElement e : JsonParser.parseString(Files.readString(font, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("providers")) {
                JsonObject p = e.getAsJsonObject();
                if (!p.get("type").getAsString().equals("bitmap")) {
                    continue;
                }
                String file = p.get("file").getAsString();
                String what = font.getFileName() + ", " + file;
                assertTrue(p.get("ascent").getAsInt() <= p.get("height").getAsInt(), what + " : ascent plus grand que height");
                int rows = p.getAsJsonArray("chars").size();
                int columns = p.getAsJsonArray("chars").get(0).getAsString().codePointCount(0, p.getAsJsonArray("chars").get(0).getAsString().length());
                for (JsonElement row : p.getAsJsonArray("chars")) {
                    assertEquals(columns, row.getAsString().codePointCount(0, row.getAsString().length()), what + " : lignes de longueurs différentes");
                }
                Path image = SRC.resolve("pack/assets/xsmp/textures/" + file.substring("xsmp:".length()));
                assertTrue(Files.isRegularFile(image), image + " introuvable");
                java.awt.image.BufferedImage i = javax.imageio.ImageIO.read(image.toFile());
                assertTrue(i.getWidth() / columns <= 256 && i.getHeight() / rows <= 256, what + " : caractère de plus de 256 points");
            }
        }
    }

    @Test
    void fontMatchesRanksAndEmojis() throws IOException {
        assertResource("pack/pack.mcmeta");
        assertResource("pack/pack.png");
        String font = read("pack/assets/xsmp/font/icons.json");
        assertTrue(font.contains("\"" + esc(Glyphs.SPACE) + "\""), "espace manquant dans icons.json");
        for (Rank rank : Rank.values()) {
            String file = "xsmp:font/badge/" + rank.id() + ".png";
            assertTrue(font.contains("\"file\": \"" + file + "\", \"height\": 11, \"ascent\": 8, \"chars\": [\"" + esc(rank.glyph()) + "\"]"),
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
