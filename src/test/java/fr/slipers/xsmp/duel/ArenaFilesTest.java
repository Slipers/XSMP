package fr.slipers.xsmp.duel;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Les cartes embarquées ({@code arenes/*.txt}) sont complètes : autant de blocs qu'annoncé, tous dans la palette. */
class ArenaFilesTest {

    @Test
    void cartes() throws Exception {
        for (String name : List.of("oasis", "dojo", "dojo-cour", "colisee", "canyon")) {
            try (InputStream in = getClass().getClassLoader().getResourceAsStream("arenes/" + name + ".txt")) {
                assertNotNull(in, name);
                List<String> lines = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList();
                int i = 0;
                while (!lines.get(i).startsWith("size ")) {
                    i++;
                }
                String[] size = lines.get(i).split(" ");
                int cells = Integer.parseInt(size[1]) * Integer.parseInt(size[2]) * Integer.parseInt(size[3]);
                while (!lines.get(i).startsWith("palette ")) {
                    i++;
                }
                int palette = Integer.parseInt(lines.get(i).split(" ")[1]);
                assertEquals("data", lines.get(i + palette + 1), name);
                int count = 0;
                for (String line : lines.subList(i + palette + 2, lines.size())) {
                    for (String run : line.trim().split(" ")) {
                        int star = run.indexOf('*');
                        assertTrue(Integer.parseInt(star < 0 ? run : run.substring(0, star)) < palette, name);
                        count += star < 0 ? 1 : Integer.parseInt(run.substring(star + 1));
                    }
                }
                assertEquals(cells, count, name);
            }
        }
    }
}
