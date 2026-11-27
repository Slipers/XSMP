package fr.slipers.xsmp.feature;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class MobCapsTest {

    @Test
    void scalesVanillaLimits() {
        assertEquals(70, MobCaps.scaled(70, 100));
        assertEquals(105, MobCaps.scaled(70, 150));
        assertEquals(35, MobCaps.scaled(70, 50));
        assertEquals(20, MobCaps.scaled(10, 200));
        assertEquals(0, MobCaps.scaled(70, 0));
    }

    @Test
    void neverZeroUnlessZeroPercent() {
        // axolotls : 5 de base, 10 % → 0,5 → au moins 1
        assertEquals(1, MobCaps.scaled(5, 10));
        assertEquals(1, MobCaps.scaled(1, 10));
        assertEquals(0, MobCaps.scaled(0, 150));
    }

    @Test
    void clampsPercent() {
        assertEquals(0, MobCaps.clamp(-30));
        assertEquals(500, MobCaps.clamp(900));
        assertEquals(120, MobCaps.clamp(120));
    }

    @Test
    void parsesPercent() {
        assertEquals(150, MobCaps.parsePercent("150", 100));
        assertEquals(80, MobCaps.parsePercent("80%", 100));
        assertEquals(110, MobCaps.parsePercent("+10", 100));
        assertEquals(130, MobCaps.parsePercent("-20", 150));
        assertEquals(100, MobCaps.parsePercent("reset", 250));
        assertNull(MobCaps.parsePercent("beaucoup", 100));
    }

    @Test
    void parsesKind() {
        assertEquals(MobCaps.Kind.PASSIVE, MobCaps.Kind.parse("passifs"));
        assertEquals(MobCaps.Kind.HOSTILE, MobCaps.Kind.parse("Agressifs"));
        assertEquals(MobCaps.Kind.HOSTILE, MobCaps.Kind.parse("monstres"));
        assertNull(MobCaps.Kind.parse("zombie"));
    }
}
