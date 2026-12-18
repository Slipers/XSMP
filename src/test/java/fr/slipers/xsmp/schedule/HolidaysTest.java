package fr.slipers.xsmp.schedule;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class HolidaysTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

    @Test
    void defaultEndIsNextFourthOfJanuary() {
        assertEquals(LocalDateTime.of(2027, 1, 4, 0, 0), Holidays.defaultEnd(TODAY));
        assertEquals(LocalDateTime.of(2027, 1, 4, 0, 0), Holidays.defaultEnd(LocalDate.of(2027, 1, 3)));
        assertEquals(LocalDateTime.of(2028, 1, 4, 0, 0), Holidays.defaultEnd(LocalDate.of(2027, 1, 4)));
    }

    @Test
    void readsFrenchDates() {
        assertEquals(LocalDateTime.of(2027, 1, 4, 0, 0), Holidays.parse("4/1", TODAY));
        assertEquals(LocalDateTime.of(2027, 1, 4, 0, 0), Holidays.parse("04/01/2027", TODAY));
        assertEquals(LocalDateTime.of(2027, 1, 3, 22, 0), Holidays.parse("3/1 22h", TODAY));
        assertEquals(LocalDateTime.of(2027, 1, 3, 22, 30), Holidays.parse("3/1 à 22:30", TODAY));
        assertEquals(LocalDateTime.of(2027, 1, 4, 18, 15), Holidays.parse("04/01/2027 18h15", TODAY));
        assertEquals(LocalDateTime.of(2026, 12, 24, 0, 0), Holidays.parse("24/12", TODAY));
        assertEquals(LocalDateTime.of(2027, 1, 4, 0, 0), Holidays.parse("2027-01-04", TODAY));
        assertNull(Holidays.parse("bientôt", TODAY));
        assertNull(Holidays.parse("31/2", TODAY));
    }
}
