package fr.slipers.xsmp.feature;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProtectionTest {

    @Test
    void frenchNumbers() {
        assertEquals("1er", Protection.ordinal(1));
        assertEquals("2e", Protection.ordinal(2));
        assertEquals("14e", Protection.ordinal(14));
        assertEquals("0", Protection.thousands(0));
        assertEquals("999", Protection.thousands(999));
        assertEquals("1 000", Protection.thousands(1000));
        assertEquals("12 340", Protection.thousands(12340));
        assertEquals("1 234 567", Protection.thousands(1234567));
        assertEquals("-1 000", Protection.thousands(-1000));
    }

    @Test
    void summaryLines() {
        Protection.Survival s = new Protection.Survival(2 * 86400 + 5 * 3600, 14, 7, 3, 1, 312, 12340, 23, 84.25);
        List<String> lines = Protection.lines("Percival78", s);
        assertEquals(3, lines.size());
        assertTrue(lines.get(0).contains("Percival78") && lines.get(0).contains("14e jour") && lines.get(0).contains("2 j 5 h 0 min"), lines.get(0));
        assertTrue(lines.get(1).contains("7 morts") && lines.get(1).contains("3e du classement") && lines.get(1).contains("1 joueur<"), lines.get(1));
        assertTrue(lines.get(1).contains("312 monstres"), lines.get(1));
        assertTrue(lines.get(2).contains("12 340</white> blocs minés") && lines.get(2).contains("23 diamants") && lines.get(2).contains("84,3 km"), lines.get(2));
    }

    @Test
    void summaryWithoutDeaths() {
        Protection.Survival s = new Protection.Survival(600, 1, 0, 0, 0, 0, 1, 1, 0.2);
        List<String> lines = Protection.lines("Nouveau", s);
        assertTrue(lines.get(0).contains("1er jour"), lines.get(0));
        assertTrue(lines.get(1).contains("0 mort") && !lines.get(1).contains("classement"), lines.get(1));
        assertTrue(lines.get(2).contains("1</white> bloc miné") && lines.get(2).contains("1 diamant<"), lines.get(2));
    }
}
