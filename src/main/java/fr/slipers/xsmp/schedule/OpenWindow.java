package fr.slipers.xsmp.schedule;

/**
 * Créneau d'ouverture : le serveur est ouvert à tous de {@code start} (inclus) à {@code end} (exclu).
 * Un créneau peut traverser la fin de semaine (ex : vendredi 12:00 → lundi 00:00).
 */
public record OpenWindow(WeekTime start, WeekTime end) {

    public boolean isValid() {
        return start.minuteOfWeek() != end.minuteOfWeek();
    }

    public int durationMinutes() {
        return Math.floorMod(end.minuteOfWeek() - start.minuteOfWeek(), WeekTime.MINUTES_PER_WEEK);
    }

    public boolean contains(int minuteOfWeek) {
        int s = start.minuteOfWeek();
        int e = end.minuteOfWeek();
        if (s == e) {
            return false;
        }
        return s < e ? minuteOfWeek >= s && minuteOfWeek < e : minuteOfWeek >= s || minuteOfWeek < e;
    }

    public OpenWindow withStart(WeekTime newStart) {
        return new OpenWindow(newStart, end);
    }

    public OpenWindow withEnd(WeekTime newEnd) {
        return new OpenWindow(start, newEnd);
    }
}
