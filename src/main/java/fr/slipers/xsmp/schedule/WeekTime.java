package fr.slipers.xsmp.schedule;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.format.TextStyle;
import java.util.Locale;

/**
 * Un moment dans la semaine : jour + minute de la journée (0..1439).
 */
public record WeekTime(DayOfWeek day, int minuteOfDay) {

    public static final int MINUTES_PER_DAY = 1440;
    public static final int MINUTES_PER_WEEK = 7 * MINUTES_PER_DAY;

    public WeekTime {
        minuteOfDay = Math.floorMod(minuteOfDay, MINUTES_PER_DAY);
    }

    public static WeekTime of(DayOfWeek day, int hour, int minute) {
        return new WeekTime(day, hour * 60 + minute);
    }

    public int minuteOfWeek() {
        return (day.getValue() - 1) * MINUTES_PER_DAY + minuteOfDay;
    }

    public int hour() {
        return minuteOfDay / 60;
    }

    public int minute() {
        return minuteOfDay % 60;
    }

    /** Décale l'heure en restant sur le même jour (23:00 + 2h = 01:00 du même jour). */
    public WeekTime plusMinutesSameDay(int delta) {
        return new WeekTime(day, minuteOfDay + delta);
    }

    public WeekTime withDay(DayOfWeek newDay) {
        return new WeekTime(newDay, minuteOfDay);
    }

    public WeekTime withTime(int hour, int minute) {
        return new WeekTime(day, hour * 60 + minute);
    }

    public String time() {
        return String.format("%02d:%02d", hour(), minute());
    }

    /** "Vendredi 12:00". */
    public String display() {
        return dayName(day) + " " + time();
    }

    /** Format de stockage : "FRIDAY 12:00". */
    public String serialize() {
        return day.name() + " " + time();
    }

    public static WeekTime parse(String input) {
        String[] parts = input.trim().split("\\s+");
        if (parts.length != 2) {
            throw new IllegalArgumentException("Format attendu : JOUR HH:MM, reçu : " + input);
        }
        DayOfWeek day = DayOfWeek.valueOf(parts[0].toUpperCase(Locale.ROOT));
        LocalTime time = LocalTime.parse(parts[1]);
        return of(day, time.getHour(), time.getMinute());
    }

    /** "Lundi", "Mardi"... */
    public static String dayName(DayOfWeek day) {
        String name = day.getDisplayName(TextStyle.FULL, Locale.FRENCH);
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }
}
