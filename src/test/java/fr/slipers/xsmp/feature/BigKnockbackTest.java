package fr.slipers.xsmp.feature;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BigKnockbackTest {

    @Test
    void speedNeverExceedsLoadedTerrain() {
        assertEquals(5, BigKnockback.speed(5, 400), 1e-9, "niveau 10 : vitesse du jeu");
        assertEquals(9, BigKnockback.speed(127.5, 100), 1e-9, "niveau 255 : 100 blocs chargés = 9 blocs par tick");
        assertEquals(1, BigKnockback.speed(127.5, 0), 1e-9, "rien de chargé : au moins Recul II");
        assertEquals(0.5, BigKnockback.speed(0.5, 0), 1e-9, "jamais plus que le jeu");
    }

    @Test
    void higherLevelsFlyHigher() {
        assertEquals(0.4, BigKnockback.lift(2), 1e-9);
        assertEquals(2.0, BigKnockback.lift(255), 1e-9);
        assertEquals(2.0, BigKnockback.lift(9999), 1e-9);
        for (int level = 3; level <= 255; level++) {
            assertTrue(BigKnockback.lift(level) > BigKnockback.lift(level - 1));
        }
    }
}
