package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.Christmas;
import fr.slipers.xsmp.util.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * /noel : compte à rebours de Noël et du Nouvel An, et état du cadeau du jour.
 */
public final class NoelCommand implements TabExecutor {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM", Locale.FRANCE);

    private final XSMPPlugin plugin;

    public NoelCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        Christmas christmas = plugin.christmas();
        if (!christmas.active()) {
            Text.send(sender, "<prefix><gray>Le thème de Noël revient le <white>" + christmas.nextSeasonStart().format(DAY) + "</white>. ❄");
            return true;
        }
        Text.send(sender, "<newline><prefix><red>★</red> <white>Noël sur <server>");
        Text.send(sender, "<dark_gray>  » " + christmas.countdown());
        if (sender instanceof Player player && plugin.getConfig().getBoolean("christmas.gifts", true)) {
            Text.send(sender, christmas.receivedToday(player)
                    ? "<dark_gray>  » <gray>Cadeau du jour : <green>reçu ✔</green> <dark_gray>(le prochain demain, à la connexion)"
                    : "<dark_gray>  » <gray>Cadeau du jour : <yellow>il arrive dans quelques secondes");
            long days = Christmas.daysUntilChristmas(plugin.access().now().toLocalDate());
            if (days > 0) {
                Text.send(sender, "<dark_gray>  » <gray>Le 25 décembre, le cadeau est <red>deux fois plus gros</red> (avec un disque de musique).");
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        return List.of();
    }
}
