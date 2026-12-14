package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Durations;
import org.bukkit.Material;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Les chiffres de la survie d'un joueur, affichés par /stats (statistiques vanilla, morts XSMP).
 */
public final class SurvivalStats {

    private SurvivalStats() {
    }

    /** Les chiffres de la survie d'un joueur. */
    public record Survival(long playSeconds, long day, int deaths, int deathRank, int playerKills, int mobKills,
                           long mined, int diamonds, double kilometers) {
    }

    public static Survival of(XSMPPlugin plugin, Player player) {
        UUID uuid = player.getUniqueId();
        long play = stat(player, Statistic.PLAY_ONE_MINUTE) / 20L;
        long first = player.getFirstPlayed();
        long day = first <= 0 ? 1 : Math.max(0, (System.currentTimeMillis() - first) / 86_400_000L) + 1;
        int deaths = plugin.deaths().deaths(uuid);
        int rank = 0;
        if (deaths > 0) {
            List<DeathTracker.Row> board = plugin.deaths().leaderboard();
            for (int i = 0; i < board.size(); i++) {
                if (board.get(i).uuid().equals(uuid)) {
                    rank = i + 1;
                    break;
                }
            }
        }
        long mined = 0;
        for (Material m : Material.values()) {
            if (m.isBlock() && !m.isAir() && !m.name().startsWith("LEGACY_")) {
                mined += stat(player, Statistic.MINE_BLOCK, m);
            }
        }
        long centimeters = 0;
        for (Statistic s : Statistic.values()) {
            if (s.name().endsWith("_ONE_CM") && s != Statistic.FLY_ONE_CM && s != Statistic.FALL_ONE_CM) {
                centimeters += stat(player, s);
            }
        }
        int diamonds = plugin.topLuck().of(player).count(TopLuck.Ore.DIAMOND);
        return new Survival(play, day, deaths, rank, (int) stat(player, Statistic.PLAYER_KILLS), (int) stat(player, Statistic.MOB_KILLS),
                mined, diamonds, centimeters / 100_000.0);
    }

    private static long stat(Player player, Statistic statistic) {
        try {
            return player.getStatistic(statistic);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static long stat(Player player, Statistic statistic, Material material) {
        try {
            return player.getStatistic(statistic, material);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /**
     * Les 3 lignes de /stats (MiniMessage).
     *
     * @param playtime montrer le temps de jeu (masquable dans /parametres)
     * @param diamonds montrer les diamants minés (richesse du joueur : pas pour les autres)
     */
    public static List<String> lines(String name, Survival s, boolean playtime, boolean diamonds) {
        String sep = " <dark_gray>·</dark_gray> ";
        String bar = "<#ffb347>▍</#ffb347> ";
        String line1 = bar + "<white><bold>" + name + "</bold></white>" + sep + "<gray>" + ordinal(s.day()) + " jour sur le SMP</gray>"
                + (playtime ? sep + "<gold>⌚ " + Durations.playtime(s.playSeconds()) + "</gold> <gray>de jeu" : "");
        String line2 = bar + "<#b87dff>☠ " + DeathTracker.label(s.deaths()) + "</#b87dff>"
                + (s.deathRank() > 0 ? " <dark_gray>(" + ordinal(s.deathRank()) + " du classement)</dark_gray>" : "")
                + sep + "<#ff5e62>⚔ " + thousands(s.playerKills()) + " joueur" + (s.playerKills() > 1 ? "s" : "")
                + "</#ff5e62> <gray>et</gray> <#ff5e62>" + thousands(s.mobKills()) + " monstre" + (s.mobKills() > 1 ? "s" : "") + "</#ff5e62> <gray>tués";
        List<String> parts = new ArrayList<>();
        parts.add("<gray>⛏ <white>" + thousands(s.mined()) + "</white> bloc" + (s.mined() > 1 ? "s minés" : " miné") + "</gray>");
        if (diamonds) {
            parts.add("<#5ce9f5>♦ " + thousands(s.diamonds()) + " diamant" + (s.diamonds() > 1 ? "s" : "") + "</#5ce9f5>");
        }
        parts.add("<#5fe07a>✈ " + String.format(Locale.FRANCE, s.kilometers() >= 100 ? "%.0f" : "%.1f", s.kilometers()) + " km</#5fe07a>");
        return List.of(line1, line2, bar + String.join(sep, parts));
    }

    /** "1er", "2e", "14e". */
    static String ordinal(long n) {
        return n == 1 ? "1er" : n + "e";
    }

    /** "12 340" (espace normale : les espaces fines ne s'affichent pas toujours en jeu). */
    static String thousands(long n) {
        String digits = Long.toString(Math.abs(n));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < digits.length(); i++) {
            if (i > 0 && (digits.length() - i) % 3 == 0) {
                sb.append(' ');
            }
            sb.append(digits.charAt(i));
        }
        return (n < 0 ? "-" : "") + sb;
    }
}
