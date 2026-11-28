package fr.slipers.xsmp.feature;

import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CheatCheckTest {

    @Test
    void reachIsMeasuredToTheHitbox() {
        // Zombie de 0,6 × 1,95 centré en (5, 64, 0.3)
        BoundingBox zombie = new BoundingBox(4.7, 64, 0, 5.3, 65.95, 0.6);
        assertEquals(4.7, CheatCheck.distanceToBox(new Vector(0, 65, 0.3), zombie), 1e-9);
        assertEquals(0, CheatCheck.distanceToBox(new Vector(5, 65, 0.3), zombie), 1e-9);
        assertEquals(Math.sqrt(2), CheatCheck.distanceToBox(new Vector(3.7, 63, 0.3), zombie), 1e-9);
    }

    @Test
    void angles() {
        assertEquals(0, CheatCheck.angle(new Vector(1, 0, 0), new Vector(5, 0, 0)), 1e-9);
        assertEquals(90, CheatCheck.angle(new Vector(1, 0, 0), new Vector(0, 0, 3)), 1e-3);
        assertEquals(180, CheatCheck.angle(new Vector(1, 0, 0), new Vector(-2, 0, 0)), 1e-3);
        assertEquals(0, CheatCheck.angle(new Vector(0, 0, 0), new Vector(1, 0, 0)), 1e-9);
    }

    @Test
    void pointsAndVerdict() {
        assertEquals(0, CheatCheck.points(0, 0, 0, 0, 0, 0, 0, 1)); // 1 filon caché : normal
        assertEquals(2, CheatCheck.points(1, 0, 0, 0, 0, 0, 0, 0));
        assertEquals(6, CheatCheck.points(20, 0, 0, 0, 0, 0, 0, 0)); // plafonné
        assertEquals(6 + 6 + 8, CheatCheck.points(10, 10, 0, 0, 0, 0, 0, 10));
        assertTrue(CheatCheck.verdict(0).contains("Rien de suspect"));
        assertTrue(CheatCheck.verdict(2).contains("Quelques anomalies"));
        assertTrue(CheatCheck.verdict(5).contains("Suspect"));
        assertTrue(CheatCheck.verdict(12).contains("Très suspect"));
    }
}
