package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * /seen <joueur> : dernière connexion.
 */
public final class SeenCommand implements TabExecutor {

    private final XSMPPlugin plugin;

    public SeenCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) {
            Text.send(sender, "<prefix><red>Usage : /" + label + " " + Text.escape("<joueur>"));
            return true;
        }
        Player online = Bukkit.getPlayerExact(args[0]);
        if (online != null) {
            boolean afk = plugin.afk().isAfk(online.getUniqueId());
            Text.send(sender, "<prefix><white>" + online.getName() + "</white> <gray>est</gray> <green>en ligne</green> <gray>en ce moment"
                    + (afk ? " <dark_gray>(AFK)" : "") + ".");
            return true;
        }
        OfflinePlayer target = Bukkit.getOfflinePlayerIfCached(args[0]);
        if (target == null || !target.hasPlayedBefore()) {
            Text.send(sender, "<prefix><red><white>" + Text.escape(args[0]) + "</white> ne s'est jamais connecté sur le serveur.");
            return true;
        }
        if (!plugin.settings().get(target.getUniqueId(), fr.slipers.xsmp.feature.PlayerSettings.Setting.SEEN) && !sender.hasPermission(fr.slipers.xsmp.Perms.ADMIN)
                && !(sender instanceof Player self && self.getUniqueId().equals(target.getUniqueId()))) {
            Text.send(sender, "<prefix><gray><white>" + Text.escape(Objects.requireNonNullElse(target.getName(), args[0])) + "</white> a choisi de masquer sa dernière connexion.");
            return true;
        }
        long last = target.getLastSeen() > 0 ? target.getLastSeen() : target.getLastLogin();
        ZonedDateTime now = plugin.access().now();
        ZonedDateTime lastSeen = Instant.ofEpochMilli(last).atZone(plugin.access().zone());
        ZonedDateTime first = Instant.ofEpochMilli(target.getFirstPlayed()).atZone(plugin.access().zone());
        long ago = Math.max(0, (System.currentTimeMillis() - last) / 1000);
        Text.send(sender, "<prefix><white>" + Text.escape(Objects.requireNonNullElse(target.getName(), args[0]))
                + "</white> <gray>a été vu pour la dernière fois <gold>" + Durations.formatDate(lastSeen, now)
                + "</gold> <dark_gray>(il y a " + Durations.until(ago) + ")");
        Text.send(sender, "<dark_gray>  Première connexion : " + Durations.formatAbsolute(first));
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            List<String> names = Arrays.stream(Bukkit.getOfflinePlayers()).map(OfflinePlayer::getName).filter(Objects::nonNull).toList();
            return XsmpCommand.filter(names, args[0]);
        }
        return List.of();
    }
}
