package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.gui.PlayerSettingsMenu;
import fr.slipers.xsmp.util.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * /parametres : le menu des paramètres de jeu du joueur (chat, notifications, affichage, confidentialité).
 */
public final class SettingsCommand implements TabExecutor {

    private final XSMPPlugin plugin;

    public SettingsCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            Text.send(sender, "<prefix><red>Commande réservée aux joueurs.");
            return true;
        }
        new PlayerSettingsMenu(plugin, player, null).open();
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        return List.of();
    }
}
