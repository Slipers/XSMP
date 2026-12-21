package fr.slipers.xsmp.duel;

import org.bukkit.Material;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Les défis du jour : trois, les mêmes pour tout le monde, renouvelés chaque nuit à minuit (heure de Paris). Chaque
 * défi réussi compte pour débloquer des effets de victoire.
 */
public final class Daily {

    private Daily() {
    }

    public enum Type { WIN_KIT, PLAY, BOT, COMBO, CRITS, ARROWS }

    /** Un défi : gagner N duels dans un kit, jouer N duels, battre un bot, faire un combo, des critiques, des flèches. */
    public record Goal(Type type, Kit kit, BotLevel level, int target) {

        public String label() {
            return switch (type) {
                case WIN_KIT -> "Gagne " + target + " duels en " + kit.label;
                case PLAY -> "Joue " + target + " duels contre des joueurs";
                case BOT -> "Bats le bot " + level.label.toLowerCase(Locale.ROOT) + " en " + kit.label;
                case COMBO -> "Fais un combo de " + target + " coups";
                case CRITS -> "Place " + target + " coups critiques";
                case ARROWS -> "Touche " + target + " flèches à l'arc";
            };
        }

        /** Ce qui compte, en une ligne (survol). */
        public String hint() {
            return switch (type) {
                case WIN_KIT, PLAY -> "Classé, non classé ou défi : contre des joueurs.";
                case BOT -> "En Training, ce bot ou un plus fort.";
                case COMBO -> "Des coups enchaînés sans être touché (Training compris).";
                case CRITS, ARROWS -> "Sur tous tes duels de la journée (Training compris).";
            };
        }

        public Material icon() {
            return switch (type) {
                case WIN_KIT, BOT -> kit.icon;
                case PLAY -> Material.IRON_SWORD;
                case COMBO -> Material.BLAZE_POWDER;
                case CRITS -> Material.NETHERITE_SWORD;
                case ARROWS -> Material.ARROW;
            };
        }
    }

    private static final ZoneId ZONE = ZoneId.of("Europe/Paris");

    public static long today() {
        return LocalDate.now(ZONE).toEpochDay();
    }

    /** Temps avant les défis du lendemain : « 5 h 12 ». */
    public static String renewIn() {
        ZonedDateTime now = ZonedDateTime.now(ZONE);
        Duration d = Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay(ZONE));
        long h = d.toHours();
        long m = d.toMinutesPart();
        return h > 0 ? h + " h " + String.format(Locale.FRANCE, "%02d", m) : m + " min";
    }

    public static List<Goal> of(long day) {
        Random r = new Random(day * 0x9E3779B97F4A7C15L + 0x2545F4914F6CDD1DL);
        List<Type> types = new ArrayList<>(List.of(Type.values()));
        Collections.shuffle(types, r);
        List<Kit> kits = Kit.ranked();
        kits.remove(Kit.RANDOM);
        List<Goal> goals = new ArrayList<>();
        for (Type t : types.subList(0, 3)) {
            goals.add(switch (t) {
                case WIN_KIT -> new Goal(t, kits.get(r.nextInt(kits.size())), null, 2);
                case PLAY -> new Goal(t, null, null, 3);
                case BOT -> new Goal(t, kits.get(r.nextInt(kits.size())), r.nextInt(3) == 0 ? BotLevel.EXPERT : BotLevel.HARD, 1);
                case COMBO -> new Goal(t, null, null, 5 + r.nextInt(4));
                case CRITS -> new Goal(t, null, null, 10 + 5 * r.nextInt(3));
                case ARROWS -> new Goal(t, null, null, 8 + 2 * r.nextInt(4));
            });
        }
        return goals;
    }

}
