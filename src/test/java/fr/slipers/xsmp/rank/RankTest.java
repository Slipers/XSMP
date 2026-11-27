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
    void onlyMinorantIsAutomatic() {
        for (Rank rank : Rank.values()) {
            assertEquals(rank == Rank.MINORANT, rank.automatic(), rank.name());
        }
    }
}
