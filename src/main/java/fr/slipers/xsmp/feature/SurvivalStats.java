package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Durations;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Map;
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

    private static long day(OfflinePlayer player) {
        long first = player.getFirstPlayed();
        return first <= 0 ? 1 : Math.max(0, (System.currentTimeMillis() - first) / 86_400_000L) + 1;
    }

    private static int deathRank(XSMPPlugin plugin, UUID uuid, int deaths) {
        if (deaths > 0) {
            List<DeathTracker.Row> board = plugin.deaths().leaderboard();
            for (int i = 0; i < board.size(); i++) {
                if (board.get(i).uuid().equals(uuid)) {
                    return i + 1;
                }
            }
        }
        return 0;
    }

    /**
     * Les chiffres d'un joueur hors ligne, lus d'un coup dans son fichier de statistiques (l'API relirait le fichier
     * à chaque statistique). Null si le fichier est introuvable.
     */
    public static Survival ofOffline(XSMPPlugin plugin, OfflinePlayer player) {
        UUID uuid = player.getUniqueId();
        File root = Bukkit.getWorlds().getFirst().getWorldFolder();
        File file = new File(root, "players/stats/" + uuid + ".json");
        if (!file.isFile()) {
            file = new File(root, "stats/" + uuid + ".json");
        }
        if (!file.isFile()) {
            return null;
        }
        JsonObject stats;
        try {
            stats = JsonParser.parseString(Files.readString(file.toPath(), StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("stats");
        } catch (IOException | RuntimeException e) {
            return null;
        }
        if (stats == null) {
            stats = new JsonObject();
        }
        JsonObject custom = stats.has("minecraft:custom") ? stats.getAsJsonObject("minecraft:custom") : new JsonObject();
        long centimeters = 0;
        for (Map.Entry<String, JsonElement> e : custom.entrySet()) {
            String k = e.getKey();
            if (k.endsWith("_one_cm") && !k.endsWith(":fly_one_cm") && !k.endsWith(":fall_one_cm")) {
                centimeters += e.getValue().getAsLong();
            }
        }
        long mined = 0;
        if (stats.has("minecraft:mined")) {
            for (Map.Entry<String, JsonElement> e : stats.getAsJsonObject("minecraft:mined").entrySet()) {
                mined += e.getValue().getAsLong();
            }
        }
        int deaths = plugin.deaths().deaths(uuid);
        String name = player.getName() == null ? "?" : player.getName();
        int diamonds = plugin.topLuck().of(uuid, name).count(TopLuck.Ore.DIAMOND);
        return new Survival(num(custom, "minecraft:play_time") / 20L, day(player), deaths, deathRank(plugin, uuid, deaths),
                (int) num(custom, "minecraft:player_kills"), (int) num(custom, "minecraft:mob_kills"), mined, diamonds, centimeters / 100_000.0);
    }

    private static long num(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null ? 0 : e.getAsLong();
    }

    public static Survival of(XSMPPlugin plugin, Player player) {
        UUID uuid = player.getUniqueId();
        long play = stat(player, Statistic.PLAY_ONE_MINUTE) / 20L;
        long day = day(player);
        int deaths = plugin.deaths().deaths(uuid);
        int rank = deathRank(plugin, uuid, deaths);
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
    public static String ordinal(long n) {
        return n == 1 ? "1er" : n + "e";
    }

    /** "12 340" (espace normale : les espaces fines ne s'affichent pas toujours en jeu). */
    public static String thousands(long n) {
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
