package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * /playtime [joueur|top] : temps de jeu (statistique vanilla).
 */
public final class PlaytimeCommand implements TabExecutor {

    private static final String[] MEDALS = {"<gold>", "<#c0c0c0>", "<#cd7f32>"};

    private final XSMPPlugin plugin;

    public PlaytimeCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length > 0 && (args[0].equalsIgnoreCase("top") || args[0].equalsIgnoreCase("classement"))) {
            top(sender);
            return true;
        }
        OfflinePlayer target;
        if (args.length > 0) {
            target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                target = Bukkit.getOfflinePlayerIfCached(args[0]);
            }
            if (target == null || (!target.isOnline() && !target.hasPlayedBefore())) {
                Text.send(sender, "<prefix><red>Joueur inconnu : <white>" + Text.escape(args[0]));
                return true;
            }
        } else if (sender instanceof Player player) {
            target = player;
        } else {
            Text.send(sender, "<prefix><red>Usage : /" + label + " " + Text.escape("<joueur>") + " ou /" + label + " top");
            return true;
        }
        boolean self = sender instanceof Player p && p.getUniqueId().equals(target.getUniqueId());
        if (!self && !visible(sender, target)) {
            Text.send(sender, "<prefix><gray><white>" + Text.escape(String.valueOf(target.getName())) + "</white> a choisi de masquer son temps de jeu.");
            return true;
        }
        long seconds = playSeconds(target);
        Text.send(sender, "<prefix><gray>" + (self ? "Ton temps de jeu" : "Temps de jeu de <white>" + Text.escape(String.valueOf(target.getName())) + "</white>")
                + " : <gold><bold>" + Durations.playtime(seconds));
        return true;
    }

    private void top(CommandSender sender) {
        record Row(String name, long seconds) {
        }
        List<Row> rows = new ArrayList<>();
        for (OfflinePlayer op : Bukkit.getOfflinePlayers()) {
            if (op.getName() == null || (!op.isOnline() && !op.hasPlayedBefore()) || !visible(sender, op)) {
                continue;
            }
            long seconds = playSeconds(op);
            if (seconds > 0) {
                rows.add(new Row(op.getName(), seconds));
            }
        }
        rows.sort(Comparator.comparingLong(Row::seconds).reversed());
        Text.send(sender, "<newline><prefix><gold><bold>Classement du temps de jeu");
        if (rows.isEmpty()) {
            Text.send(sender, "<gray>  Aucune donnée pour l'instant.");
        }
        for (int i = 0; i < rows.size() && i < 10; i++) {
            Row row = rows.get(i);
            String color = i < MEDALS.length ? MEDALS[i] : "<gray>";
            Text.send(sender, "  " + color + "<bold>" + (i + 1) + ".</bold> " + Text.escape(row.name()) + " <dark_gray>—</dark_gray> <white>" + Durations.playtime(row.seconds()));
        }
    }

    /** Temps de jeu visible : le joueur ne l'a pas masqué dans /parametres (les admins voient tout). */
    private boolean visible(CommandSender sender, OfflinePlayer target) {
        return sender.hasPermission(fr.slipers.xsmp.Perms.ADMIN)
                || plugin.settings().get(target.getUniqueId(), fr.slipers.xsmp.feature.PlayerSettings.Setting.PLAYTIME)
                || (sender instanceof Player p && p.getUniqueId().equals(target.getUniqueId()));
    }

    private long playSeconds(OfflinePlayer player) {
        try {
            return player.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20L;
        } catch (RuntimeException e) {
            plugin.getLogger().fine("Statistique illisible pour " + player.getName() + " : " + e.getMessage());
            return 0;
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>();
            options.add("top");
            Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
            return XsmpCommand.filter(options, args[0]);
        }
        return List.of();
    }
}
