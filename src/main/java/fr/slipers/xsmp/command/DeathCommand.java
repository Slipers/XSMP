package fr.slipers.xsmp.command;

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
 * /mort : coordonnées de la dernière mort, distance et direction.
 */
public final class DeathCommand implements TabExecutor {

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            Text.send(sender, "<prefix><red>Commande réservée aux joueurs.");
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
            Text.send(player, "<dark_gray>  » <gray>À <white>" + distance + "</white> blocs <gold><bold>" + Locations.arrow(player, death));
        } else {
            Text.send(player, "<dark_gray>  » <gray>Dans une autre dimension que toi.");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        return List.of();
    }
}
