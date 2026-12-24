package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Locations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * /mort : coordonnées de la dernière mort, distance et direction. /mort top : classement des morts (Minorant).
 */
public final class DeathCommand implements TabExecutor {

    private final XSMPPlugin plugin;

    public DeathCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length >= 1 && (args[0].equalsIgnoreCase("top") || args[0].equalsIgnoreCase("classement"))) {
            plugin.deaths().sendLeaderboard(sender);
            return true;
        }
        if (!(sender instanceof Player player)) {
            plugin.deaths().sendLeaderboard(sender);
            return true;
        }
        if (!plugin.getConfig().getBoolean("death-coords.enabled", true)) {
            Text.send(player, "<prefix><gray>Les coordonnées de mort sont désactivées sur ce serveur.");
            Text.send(player, "<dark_gray>  » <gray>Tu es mort <white>" + plugin.deaths().deaths(player.getUniqueId())
                    + " fois</white>. <click:run_command:'/mort top'><hover:show_text:'<gray>Voir le classement'>"
                    + "<#b87dff>[Classement]</#b87dff></hover></click>");
            plugin.deathChests().linesFor(player).forEach(line -> Text.send(player, line));
            return true;
        }
        Location death = player.getLastDeathLocation();
        if (death == null || death.getWorld() == null) {
            Text.send(player, "<prefix><gray>Aucune mort enregistrée... pour l'instant !");
            return true;
        }
        String coords = Locations.coords(death);
        String dimColor = Locations.dimensionColor(death.getWorld());
        Text.send(player, "<prefix><red>☠</red> <white>Ta dernière mort : <gold>" + coords + "</gold> <" + dimColor + ">("
                + Locations.dimension(death.getWorld()) + ")</" + dimColor + "></white> " + Locations.copyButton(coords));
        if (death.getWorld().equals(player.getWorld())) {
            long distance = Math.round(player.getLocation().distance(death));
            Text.send(player, "<dark_gray>  » <gray>À <white>" + distance + "</white> bloc" + Text.s(distance) + " <gold><bold>" + Locations.arrow(player, death));
        } else {
            Text.send(player, "<dark_gray>  » <gray>Dans une autre dimension que toi.");
        }
        plugin.deathChests().linesFor(player).forEach(line -> Text.send(player, line));
        Text.send(player, "<dark_gray>  » <gray>Tu es mort <white>" + plugin.deaths().deaths(player.getUniqueId())
                + " fois</white>. <click:run_command:'/mort top'><hover:show_text:'<gray>Voir le classement'>"
                + "<#b87dff>[Classement]</#b87dff></hover></click>");
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            return XsmpCommand.filter(List.of("top"), args[0]);
        }
        return List.of();
    }
}
