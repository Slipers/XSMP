package fr.slipers.xsmp.rank;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RankTest {

    @Test
    void listOrderIsPositiveAndSorted() {
        // Paper refuse un ordre de tab list négatif (IllegalArgumentException)
        int previous = Integer.MAX_VALUE;
        for (Rank rank : Rank.values()) {
            assertTrue(rank.listOrder() >= 0, rank + " a un ordre négatif");
            assertTrue(rank.listOrder() < previous, "ordre de tab list mal trié à " + rank);
            previous = rank.listOrder();
        }
    }

    @Test
    void onlyMinorantAndVoidAreAutomatic() {
        for (Rank rank : Rank.values()) {
            assertEquals(rank == Rank.MINORANT || rank == Rank.VOID, rank.automatic(), rank.name());
        }
    }

    @Test
    void oldRankNamesStillResolve() {
        assertEquals(Rank.MATHEUX, Rank.byName("majorant"));
        assertEquals(Rank.PREPA, Rank.byName("preparationnaire"));
        assertEquals(Rank.PREPA, Rank.byName("default"));
        assertEquals(Rank.MODO, Rank.byName("mod"));
        assertEquals(Rank.ADMIN, Rank.byName("ADMIN"));
    }

    @Test
    void glyphsAreUnique() {
        java.util.Set<Character> seen = new java.util.HashSet<>();
        for (Rank rank : Rank.values()) {
            assertTrue(seen.add(rank.glyph()), "caractère en double : " + rank);
        }
    }
}
