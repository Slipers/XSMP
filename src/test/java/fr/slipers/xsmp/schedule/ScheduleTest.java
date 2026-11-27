package fr.slipers.xsmp.schedule;

import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScheduleTest {

    /** L'exemple demandé : ouvert du vendredi 12:00 au lundi 00:00. */
    private static Schedule weekend() {
        Schedule s = new Schedule();
        s.setAll(List.of(new OpenWindow(WeekTime.of(DayOfWeek.FRIDAY, 12, 0), WeekTime.of(DayOfWeek.MONDAY, 0, 0))));
        return s;
    }

    private static int at(DayOfWeek day, int hour, int minute) {
        return WeekTime.of(day, hour, minute).minuteOfWeek();
    }

    @Test
    void weekendWindowWrapsAroundTheWeek() {
        Schedule s = weekend();
        assertFalse(s.isOpenAt(at(DayOfWeek.FRIDAY, 11, 59)));
        assertTrue(s.isOpenAt(at(DayOfWeek.FRIDAY, 12, 0)));
        assertTrue(s.isOpenAt(at(DayOfWeek.SATURDAY, 3, 0)));
        assertTrue(s.isOpenAt(at(DayOfWeek.SUNDAY, 23, 59)));
        assertFalse(s.isOpenAt(at(DayOfWeek.MONDAY, 0, 0)));
        assertFalse(s.isOpenAt(at(DayOfWeek.WEDNESDAY, 15, 0)));
    }

    @Test
    void findsNextTransitions() {
        Schedule s = weekend();
        // Dimanche 23:00 -> fermeture lundi 00:00 = dans 60 minutes
        assertEquals(60, s.minutesUntil(at(DayOfWeek.SUNDAY, 23, 0), false));
        // Lundi 00:00 -> réouverture vendredi 12:00
        assertEquals(4 * 1440 + 720, s.minutesUntil(at(DayOfWeek.MONDAY, 0, 0), true));
    }

    @Test
    void alwaysOpenOrClosedHasNoTransition() {
        Schedule empty = new Schedule();
        assertEquals(-1, empty.minutesUntil(0, true));
        Schedule full = new Schedule();
        full.setAll(List.of(
                new OpenWindow(WeekTime.of(DayOfWeek.MONDAY, 0, 0), WeekTime.of(DayOfWeek.THURSDAY, 0, 0)),
                new OpenWindow(WeekTime.of(DayOfWeek.THURSDAY, 0, 0), WeekTime.of(DayOfWeek.MONDAY, 0, 0))));
        assertEquals(-1, full.minutesUntil(0, false));
    }

    @Test
    void describesDays() {
        Schedule s = weekend();
        assertEquals(List.of("12:00 → 24:00"), s.daySegments(DayOfWeek.FRIDAY));
        assertEquals(List.of("00:00 → 24:00"), s.daySegments(DayOfWeek.SATURDAY));
        assertEquals(List.of(), s.daySegments(DayOfWeek.TUESDAY));
        assertEquals(720, s.openMinutes(DayOfWeek.FRIDAY));
    }

    @Test
    void weekTimeRoundTrip() {
        WeekTime t = WeekTime.parse("FRIDAY 12:00");
        assertEquals("FRIDAY 12:00", t.serialize());
        assertEquals("Vendredi 12:00", t.display());
        assertEquals("01:00", WeekTime.of(DayOfWeek.MONDAY, 23, 0).plusMinutesSameDay(120).time());
        assertEquals(DayOfWeek.MONDAY, WeekTime.of(DayOfWeek.MONDAY, 23, 0).plusMinutesSameDay(120).day());
    }

    @Test
    void invalidWindowIsIgnored() {
        OpenWindow w = new OpenWindow(WeekTime.of(DayOfWeek.MONDAY, 8, 0), WeekTime.of(DayOfWeek.MONDAY, 8, 0));
        assertFalse(w.isValid());
        Schedule s = new Schedule();
        s.setAll(List.of(w));
        assertFalse(s.isOpenAt(at(DayOfWeek.MONDAY, 8, 0)));
    }
}
