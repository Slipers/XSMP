package fr.slipers.xsmp.command;

import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * /setspawnpoint : le point d'apparition du serveur devient l'endroit où se tient l'admin, regard compris. C'est là
 * qu'arrivent les nouveaux joueurs et que réapparaissent ceux qui n'ont ni lit ni ancre.
 */
public final class SetSpawnCommand implements TabExecutor {

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player p)) {
            Text.send(sender, "<prefix><red>Réservé aux joueurs : la commande prend ta position.");
            return true;
        }
        World main = Bukkit.getWorlds().getFirst();
        if (p.getWorld() != main) {
            Text.send(p, "<prefix><red>Le spawn du serveur se pose dans le monde principal <gray>(" + Text.escape(main.getName()) + ")</gray>.");
            return true;
        }
        Location at = p.getLocation();
        // Centre du bloc : sinon le joueur apparaît à cheval sur deux blocs
        Location spawn = new Location(main, at.getBlockX() + 0.5, at.getY(), at.getBlockZ() + 0.5, at.getYaw(), 0);
        if (!main.setSpawnLocation(spawn)) {
            Text.send(p, "<prefix><red>Le serveur a refusé ce point d'apparition.");
            return true;
        }
        Text.send(p, "<prefix><green>✔ Spawn du serveur posé ici <gray>(" + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ() + ")</gray>.");
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        return List.of();
    }
}
