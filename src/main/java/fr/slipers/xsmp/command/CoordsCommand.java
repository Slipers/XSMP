package fr.slipers.xsmp.command;

import fr.slipers.xsmp.util.Locations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * /coords : partage sa position à tout le monde, ou /coords <joueur> en privé.
 */
public final class CoordsCommand implements TabExecutor {

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            Text.send(sender, "<prefix><red>Commande réservée aux joueurs.");
            return true;
        }
        Location loc = player.getLocation();
        String coords = Locations.coords(loc);
        String dimColor = Locations.dimensionColor(loc.getWorld());
        String other = Locations.netherEquivalent(loc);
        String hover = "<gray>Dimension : <" + dimColor + ">" + Locations.dimension(loc.getWorld()) + "</" + dimColor + ">"
                + (other != null ? "<newline><gray>Équivalent " + other : "")
                + "<newline><yellow>Clique pour copier";
        String position = "<click:copy_to_clipboard:'" + coords + "'><hover:show_text:'" + hover + "'><gold>" + coords
                + "</gold> <" + dimColor + ">(" + Locations.dimension(loc.getWorld()) + ")</" + dimColor + "></hover></click>";

        if (args.length == 0) {
            String message = "<prefix><yellow>" + player.getName() + "</yellow> <gray>partage sa position :</gray> " + position;
            Bukkit.getOnlinePlayers().forEach(p -> Text.send(p, message));
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            Text.send(sender, "<prefix><red>Joueur introuvable : <white>" + Text.escape(args[0]));
            return true;
        }
        Text.send(target, "<prefix><yellow>" + player.getName() + "</yellow> <gray>t'envoie sa position :</gray> " + position);
        Text.send(player, "<prefix><gray>Position envoyée à <white>" + target.getName() + "</white> : " + position);
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            return XsmpCommand.filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[0]);
        }
        return List.of();
    }
}
