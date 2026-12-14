package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.restart.RestartManager;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;

/**
 * /restartwhen (ou /xsmp restartwhen) : à quelle heure le serveur redémarre (la nuit, ou un redémarrage déjà lancé).
 */
public final class RestartWhenCommand implements TabExecutor {

    private final XSMPPlugin plugin;

    public RestartWhenCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        RestartManager restart = plugin.restart();
        ZonedDateTime now = plugin.access().now();
        if (restart.isScheduled()) {
            long seconds = restart.remainingSeconds();
            ZonedDateTime at = now.plusSeconds(seconds);
            Text.send(sender, "<prefix><gold>⟳ Un redémarrage est en cours :</gold> <white>dans " + Durations.formatLong(seconds)
                    + "</white> <gray>(" + Durations.formatDate(at, now) + ").");
            return true;
        }
        ZonedDateTime next = restart.nextDaily();
        if (next == null) {
            Text.send(sender, restart.dailyTime() == null ? "<prefix><gray>Pas de redémarrage automatique la nuit sur ce serveur."
                    : "<prefix><gray>Pas de redémarrage prévu : le serveur est fermé à l'heure du redémarrage (" + restart.dailyTime() + ").");
            return true;
        }
        long seconds = Math.max(0, Duration.between(now, next).toSeconds());
        Text.send(sender, "<prefix><gray>⟳ Prochain redémarrage du serveur : <gold>" + Durations.formatDate(next, now)
                + "</gold> <dark_gray>(dans " + Durations.formatLong(seconds) + ")</dark_gray>.");
        long warning = plugin.getConfig().getLong("restart.daily.warning-minutes", 10);
        if (warning > 0) {
            boolean backup = plugin.getConfig().getBoolean("backup.before-restart", true);
            Text.send(sender, "<dark_gray>  » <gray>Tout le monde est prévenu " + warning + " min avant"
                    + (backup ? ", et les mondes sont sauvegardés juste avant." : "."));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        return List.of();
    }
}
