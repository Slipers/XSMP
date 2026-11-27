package fr.slipers.xsmp.update;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VersionTest {

    @Test
    void comparesVersions() {
        assertEquals(0, Version.compare("v1.0.0", "1.0.0"));
        assertEquals(0, Version.compare("1.0", "1.0.0"));
        assertTrue(Version.compare("1.0.1", "1.0.0") > 0);
        assertTrue(Version.compare("1.10.0", "1.9.9") > 0);
        assertTrue(Version.compare("2.0.0", "10.0.0") < 0);
        assertTrue(Version.compare("1.2.0-beta", "1.2.0") < 0);
        assertTrue(Version.compare("1.2.0", "1.2.0-beta") > 0);
    }
}
