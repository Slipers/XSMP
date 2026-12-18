package fr.slipers.xsmp.feature;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PregeneratorTest {

    @Test
    void spiralCoversTheSquareOnceInRings() {
        int radius = 7;
        Pregenerator.Job job = new Pregenerator.Job("world", 0, 0, radius);
        Pregenerator.Spiral spiral = new Pregenerator.Spiral();
        Set<Long> seen = new HashSet<>();
        int lastRing = 0;
        for (long i = 0; i < job.total(); i++) {
            int ring = Math.max(Math.abs(spiral.dx), Math.abs(spiral.dz));
            assertTrue(ring <= radius, "hors du carré : " + spiral.dx + " " + spiral.dz);
            assertTrue(ring >= lastRing, "la spirale revient vers le centre");
            lastRing = ring;
            assertTrue(seen.add(((long) spiral.dx << 32) ^ (spiral.dz & 0xffffffffL)), "chunk en double");
            spiral.next();
        }
        assertEquals(job.total(), seen.size());
        assertEquals(15 * 15, job.total());
    }

    @Test
    void readsRadius() {
        assertEquals(3000, Pregenerator.parseRadius("3000"));
        assertEquals(3000, Pregenerator.parseRadius("3k"));
        assertEquals(2500, Pregenerator.parseRadius("2,5k"));
        assertEquals(-1, Pregenerator.parseRadius("pregen"));
    }
}
