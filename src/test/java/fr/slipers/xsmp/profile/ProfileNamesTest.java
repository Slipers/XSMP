package fr.slipers.xsmp.profile;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProfileNamesTest {

    @Test
    void slugRemovesAccentsAndSpaces() {
        assertEquals("build-creatif", ProfileManager.slug("Build Créatif"));
        assertEquals("survie", ProfileManager.slug("  Survie!! "));
        assertEquals("pvp_2", ProfileManager.slug("PvP_2"));
        assertEquals("a-b", ProfileManager.slug("a -- b"));
    }

    @Test
    void slugIsCappedAt32Characters() {
        assertEquals(32, ProfileManager.slug("x".repeat(50)).length());
    }

    @Test
    void cleanNameStripsFormattingAndExtraSpaces() {
        assertEquals("Build Créatif", ProfileManager.cleanName("  Build   Créatif "));
        assertEquals("redBuild", ProfileManager.cleanName("<red>Build"));
        assertEquals("abc", ProfileManager.cleanName("a§b&c"));
        assertEquals("", ProfileManager.cleanName(null));
    }
}
