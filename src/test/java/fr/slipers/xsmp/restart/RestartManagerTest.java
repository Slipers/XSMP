package fr.slipers.xsmp.restart;

import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class RestartManagerTest {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final LocalTime FIVE = LocalTime.of(5, 0);
    /** Ouvert le samedi et le dimanche à 5 h, fermé la semaine. */
    private static final Predicate<ZonedDateTime> WEEKEND = t -> t.getDayOfWeek() == DayOfWeek.SATURDAY || t.getDayOfWeek() == DayOfWeek.SUNDAY;

    private static ZonedDateTime at(int day, int hour, int minute) {
        return ZonedDateTime.of(2026, 12, day, hour, minute, 30, 0, PARIS); // le 14 décembre 2026 est un lundi
    }

    private static LocalDate day(ZonedDateTime t) {
        return t.toLocalDate();
    }

    @Test
    void closedDaysAreSkipped() {
        ZonedDateTime next = RestartManager.nextDaily(at(14, 12, 0), FIVE, null, WEEKEND);
        assertEquals(LocalDate.of(2026, 12, 19), day(next));
        assertEquals(FIVE, next.toLocalTime());
    }

    @Test
    void todayOrTomorrowWhenAlwaysOpen() {
        assertEquals(LocalDate.of(2026, 12, 14), day(RestartManager.nextDaily(at(14, 4, 0), FIVE, null, t -> true)));
        assertEquals(LocalDate.of(2026, 12, 15), day(RestartManager.nextDaily(at(14, 5, 0), FIVE, null, t -> true)));
    }

    @Test
    void dayAlreadyDoneIsNotRepeated() {
        assertEquals(LocalDate.of(2026, 12, 20), day(RestartManager.nextDaily(at(19, 4, 55), FIVE, LocalDate.of(2026, 12, 19), WEEKEND)));
        // dimanche déjà fait : samedi suivant
        assertEquals(LocalDate.of(2026, 12, 26), day(RestartManager.nextDaily(at(20, 4, 55), FIVE, LocalDate.of(2026, 12, 20), WEEKEND)));
    }

    @Test
    void neverOpenMeansNoRestart() {
        assertNull(RestartManager.nextDaily(at(14, 12, 0), FIVE, null, t -> false));
    }
}
