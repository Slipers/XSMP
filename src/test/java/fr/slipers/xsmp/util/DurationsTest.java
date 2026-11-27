package fr.slipers.xsmp.util;

import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DurationsTest {

    @Test
    void parsesSimpleDurations() {
        assertEquals(10, Durations.parse("10s"));
        assertEquals(10, Durations.parse("(10s)"));
        assertEquals(10, Durations.parse("10"));
        assertEquals(300, Durations.parse("5m"));
        assertEquals(300, Durations.parse("5min"));
        assertEquals(3600, Durations.parse("1h"));
        assertEquals(86400, Durations.parse("1j"));
    }

    @Test
    void parsesCombinedDurations() {
        assertEquals(5400, Durations.parse("1h30"));
        assertEquals(5400, Durations.parse("1h30m"));
        assertEquals(5400, Durations.parse("1h 30min"));
        assertEquals(150, Durations.parse("2m30"));
        assertEquals(90061, Durations.parse("1j1h1m1s"));
    }

    @Test
    void rejectsInvalidDurations() {
        assertEquals(-1, Durations.parse(""));
        assertEquals(-1, Durations.parse("abc"));
        assertEquals(-1, Durations.parse("10x"));
        assertEquals(-1, Durations.parse("m10"));
        assertEquals(-1, Durations.parse(null));
    }

    @Test
    void formatsInFrench() {
        assertEquals("1 heure", Durations.formatLong(3600));
        assertEquals("30 minutes", Durations.formatLong(1800));
        assertEquals("1 minute", Durations.formatLong(60));
        assertEquals("30 secondes", Durations.formatLong(30));
        assertEquals("1 heure et 30 minutes", Durations.formatLong(5400));
        assertEquals("2 jours et 12 heures", Durations.formatLong(2 * 86400 + 12 * 3600 + 59));
        assertEquals("15 minutes", Durations.friendly(899));
        assertEquals("moins d'une minute", Durations.until(42));
        assertEquals("04:59", Durations.clock(299));
        assertEquals("1:00:00", Durations.clock(3600));
    }

    @Test
    void formatsRelativeDates() {
        ZoneId paris = ZoneId.of("Europe/Paris");
        ZonedDateTime now = ZonedDateTime.of(2026, 11, 27, 17, 0, 0, 0, paris); // vendredi
        assertEquals("aujourd'hui à 23:00", Durations.formatDate(now.withHour(23), now));
        assertEquals("demain à 12:00", Durations.formatDate(now.plusDays(1).withHour(12), now));
        assertEquals("lundi à 00:00", Durations.formatDate(ZonedDateTime.of(2026, 11, 30, 0, 0, 0, 0, paris), now));
        assertEquals("vendredi 4 décembre à 12:00", Durations.formatDate(ZonedDateTime.of(2026, 12, 4, 12, 0, 0, 0, paris), now));
    }
}
