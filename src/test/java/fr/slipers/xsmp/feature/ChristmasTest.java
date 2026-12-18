package fr.slipers.xsmp.feature;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.MonthDay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChristmasTest {

    private static final MonthDay FROM = MonthDay.of(12, 1);
    private static final MonthDay UNTIL = MonthDay.of(1, 6);

    @Test
    void seasonSpansNewYear() {
        assertTrue(Christmas.inSeason(LocalDate.of(2026, 12, 1), FROM, UNTIL));
        assertTrue(Christmas.inSeason(LocalDate.of(2026, 12, 18), FROM, UNTIL));
        assertTrue(Christmas.inSeason(LocalDate.of(2027, 1, 6), FROM, UNTIL));
        assertFalse(Christmas.inSeason(LocalDate.of(2027, 1, 7), FROM, UNTIL));
        assertFalse(Christmas.inSeason(LocalDate.of(2026, 11, 30), FROM, UNTIL));
        assertTrue(Christmas.inSeason(LocalDate.of(2026, 12, 10), MonthDay.of(12, 5), MonthDay.of(12, 26)));
        assertFalse(Christmas.inSeason(LocalDate.of(2026, 12, 27), MonthDay.of(12, 5), MonthDay.of(12, 26)));
    }

    @Test
    void countdownText() {
        assertTrue(Christmas.countdown(LocalDate.of(2026, 12, 18)).contains("7 jours"));
        assertTrue(Christmas.countdown(LocalDate.of(2026, 12, 23)).contains("2 jours"));
        assertTrue(Christmas.countdown(LocalDate.of(2026, 12, 24)).contains("réveillon"));
        assertTrue(Christmas.countdown(LocalDate.of(2026, 12, 25)).contains("Joyeux Noël"));
        assertTrue(Christmas.countdown(LocalDate.of(2026, 12, 30)).contains("2 jours"));
        assertTrue(Christmas.countdown(LocalDate.of(2027, 1, 2)).contains("Bonne année 2027"));
        assertEquals(7, Christmas.daysUntilChristmas(LocalDate.of(2026, 12, 18)));
        assertEquals(-8, Christmas.daysUntilChristmas(LocalDate.of(2027, 1, 2)));
    }
}
