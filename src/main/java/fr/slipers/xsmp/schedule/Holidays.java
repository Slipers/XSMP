package fr.slipers.xsmp.schedule;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mode « Vacances » : le serveur reste ouvert sans interruption jusqu'à une date, puis le planning reprend.
 * Calculs de dates, sans Bukkit (testables).
 */
public final class Holidays {

    private static final Pattern DATE = Pattern.compile(
            "(\\d{1,2})[/.-](\\d{1,2})(?:[/.-](\\d{2,4}))?(?:\\s*(?:à|a)?\\s*(\\d{1,2})(?:\\s*[h:]\\s*(\\d{2})?)?)?");
    private static final Pattern ISO = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})(?:[ T](\\d{2}):(\\d{2}))?");
    private static final DateTimeFormatter SHOW = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy 'à' HH:mm", Locale.FRANCE);

    private Holidays() {
    }

    /** Par défaut : la nuit du dimanche au lundi de la rentrée de janvier, soit le prochain 4 janvier à 0 h. */
    public static LocalDateTime defaultEnd(LocalDate today) {
        LocalDate end = LocalDate.of(today.getYear(), 1, 4);
        if (!end.isAfter(today)) {
            end = end.plusYears(1);
        }
        return end.atStartOfDay();
    }

    /**
     * « 4/1 », « 04/01/2027 », « 4/1 18h », « 4/1 à 18:30 », « 2027-01-04 00:00 ». Sans année : la prochaine date
     * à venir. Sans heure : 0 h (début de la journée). null si illisible.
     */
    public static LocalDateTime parse(String input, LocalDate today) {
        String s = input.trim().toLowerCase(Locale.ROOT);
        Matcher iso = ISO.matcher(s);
        try {
            if (iso.matches()) {
                LocalDate d = LocalDate.of(Integer.parseInt(iso.group(1)), Integer.parseInt(iso.group(2)), Integer.parseInt(iso.group(3)));
                LocalTime t = iso.group(4) == null ? LocalTime.MIDNIGHT : LocalTime.of(Integer.parseInt(iso.group(4)), Integer.parseInt(iso.group(5)));
                return d.atTime(t);
            }
            Matcher m = DATE.matcher(s);
            if (!m.matches()) {
                return null;
            }
            int day = Integer.parseInt(m.group(1));
            int month = Integer.parseInt(m.group(2));
            LocalTime time = m.group(4) == null ? LocalTime.MIDNIGHT
                    : LocalTime.of(Integer.parseInt(m.group(4)), m.group(5) == null ? 0 : Integer.parseInt(m.group(5)));
            LocalDate date;
            if (m.group(3) != null) {
                int year = Integer.parseInt(m.group(3));
                date = LocalDate.of(year < 100 ? 2000 + year : year, month, day);
            } else {
                date = LocalDate.of(today.getYear(), month, day);
                if (date.isBefore(today)) {
                    date = date.plusYears(1);
                }
            }
            return date.atTime(time);
        } catch (java.time.DateTimeException | NumberFormatException e) {
            return null;
        }
    }

    /** Plus de 3 mois : sûrement une erreur (« 12/12 » tapé le 18 décembre veut dire l'an prochain). */
    public static boolean tooFar(LocalDateTime end, LocalDateTime now) {
        return end.isAfter(now.plusDays(92));
    }

    /** « lundi 4 janvier 2027 à 00:00 ». */
    public static String show(LocalDateTime t) {
        return t.format(SHOW);
    }
}
