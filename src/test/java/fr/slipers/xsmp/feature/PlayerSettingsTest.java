package fr.slipers.xsmp.feature;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlayerSettingsTest {

    @Test
    void yawGivesCompassDirection() {
        assertEquals("Sud", PlayerSettings.direction(0));
        assertEquals("Ouest", PlayerSettings.direction(90));
        assertEquals("Nord", PlayerSettings.direction(180));
        assertEquals("Est", PlayerSettings.direction(-90));
        assertEquals("Est", PlayerSettings.direction(270));
        assertEquals("Sud-Ouest", PlayerSettings.direction(40));
        assertEquals("Sud", PlayerSettings.direction(359));
        assertEquals("Nord-Est", PlayerSettings.direction(-135));
    }
}
