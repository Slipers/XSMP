package fr.slipers.xsmp.util;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lecture et affichage des durées / dates en français.
 */
public final class Durations {

    private static final Pattern PART = Pattern.compile("(\\d{1,7})([a-z]*)");
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE", Locale.FRENCH);
    private static final DateTimeFormatter FULL = DateTimeFormatter.ofPattern("EEEE d MMMM 'à' HH:mm", Locale.FRENCH);
    private static final DateTimeFormatter ABSOLUTE = DateTimeFormatter.ofPattern("dd/MM/yyyy 'à' HH:mm", Locale.FRENCH);

    private Durations() {
    }

    /**
     * Lit une durée : "10s", "5m", "1h30", "1h30m", "2j", "90" (secondes), "(10s)".
     *
     * @return le nombre de secondes, ou -1 si la saisie est invalide
     */
    public static long parse(String input) {
        if (input == null) {
            return -1;
        }
        String s = input.toLowerCase(Locale.ROOT).replaceAll("[\\s()]", "");
        if (s.isEmpty()) {
            return -1;
        }
        Matcher m = PART.matcher(s);
        long total = 0;
        int end = 0;
        long previous = 0;
        while (m.find()) {
            if (m.start() != end) {
                return -1;
            }
            end = m.end();
            long n = Long.parseLong(m.group(1));
            long mult = switch (m.group(2)) {
                // Sans unité : secondes, ou l'unité "suivante" (1h30 = 1h 30min, 2m30 = 2min 30s)
                case "" -> previous == 3600 ? 60 : previous == 60 ? 1 : previous == 86400 ? 3600 : 1;
                case "s", "sec", "secs", "seconde", "secondes" -> 1;
                case "m", "mn", "min", "mins", "minute", "minutes" -> 60;
                case "h", "hr", "heure", "heures", "hour", "hours" -> 3600;
                case "j", "d", "jour", "jours", "day", "days" -> 86400;
                default -> -1;
            };
            if (mult < 0) {
                return -1;
            }
            previous = mult;
            total += n * mult;
        }
        return end == s.length() ? total : -1;
    }

    /** "1 heure et 30 minutes", "15 minutes", "30 secondes" (2 unités max). */
    public static String formatLong(long seconds) {
        if (seconds <= 0) {
            return "0 seconde";
        }
        long d = seconds / 86400;
        long h = seconds % 86400 / 3600;
        long m = seconds % 3600 / 60;
        long s = seconds % 60;
        List<String> parts = new ArrayList<>();
        if (d > 0) parts.add(unit(d, "jour"));
        if (h > 0) parts.add(unit(h, "heure"));
        if (m > 0) parts.add(unit(m, "minute"));
        if (s > 0) parts.add(unit(s, "seconde"));
        return String.join(" et ", parts.subList(0, Math.min(2, parts.size())));
    }

    /** Comme {@link #formatLong} mais arrondi à la minute au-delà de 2 minutes. */
    public static String friendly(long seconds) {
        if (seconds >= 120) {
            return formatLong(Math.round(seconds / 60.0) * 60);
        }
        return formatLong(seconds);
    }

    /** Pour "dans ..." : "moins d'une minute", "3 heures et 12 minutes"... */
    public static String until(long seconds) {
        if (seconds < 60) {
            return "moins d'une minute";
        }
        return formatLong(Math.round(seconds / 60.0) * 60);
    }

    /** "4j 12h", "1h 30min", "15min", "30s". */
    public static String formatShort(long seconds) {
        if (seconds < 60) {
            return Math.max(0, seconds) + "s";
        }
        long d = seconds / 86400;
        long h = seconds % 86400 / 3600;
        long m = seconds % 3600 / 60;
        long s = seconds % 60;
        if (d > 0) return d + "j" + (h > 0 ? " " + h + "h" : "");
        if (h > 0) return h + "h" + (m > 0 ? " " + m + "min" : "");
        return m + "min" + (s > 0 ? " " + s + "s" : "");
    }

    /** "04:59" ou "1:04:59" pour les comptes à rebours. */
    public static String clock(long seconds) {
        seconds = Math.max(0, seconds);
        long h = seconds / 3600;
        long m = seconds % 3600 / 60;
        long s = seconds % 60;
        return h > 0 ? String.format("%d:%02d:%02d", h, m, s) : String.format("%02d:%02d", m, s);
    }

    /** "2 j 5 h 12 min" (temps de jeu). */
    public static String playtime(long seconds) {
        long d = seconds / 86400;
        long h = seconds % 86400 / 3600;
        long m = seconds % 3600 / 60;
        if (d > 0) return d + " j " + h + " h " + m + " min";
        if (h > 0) return h + " h " + m + " min";
        return m + " min";
    }

    /** "aujourd'hui à 12:00", "demain à 12:00", "vendredi à 12:00", "vendredi 11 décembre à 12:00". */
    public static String formatDate(ZonedDateTime target, ZonedDateTime now) {
        long days = ChronoUnit.DAYS.between(now.toLocalDate(), target.toLocalDate());
        if (days == 0) return "aujourd'hui à " + target.format(HM);
        if (days == 1) return "demain à " + target.format(HM);
        if (days > 1 && days < 7) return target.format(DAY) + " à " + target.format(HM);
        return target.format(FULL);
    }

    /** "27/11/2026 à 17:05". */
    public static String formatAbsolute(ZonedDateTime target) {
        return target.format(ABSOLUTE);
    }

    private static String unit(long n, String word) {
        return n + " " + word + (n > 1 ? "s" : "");
    }
}
