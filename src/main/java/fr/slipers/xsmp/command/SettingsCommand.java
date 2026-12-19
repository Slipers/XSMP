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
 * /parametres : les paramètres de jeu du joueur (chat, notifications, affichage, confidentialité), en plein écran ;
 * /parametres classique pour l'ancien menu (il s'ouvre aussi tout seul quand le plein écran n'est pas possible).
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
        String sub = args.length > 0 ? args[0].toLowerCase(java.util.Locale.ROOT) : "";
        switch (sub) {
            case "classique", "classic", "ancien" -> new PlayerSettingsMenu(plugin, player, null).open();
            case "profil", "noel" -> plugin.worldMenus().openOrClassic(player, sub);
            case "nouveau", "new" -> plugin.worldMenus().openOrClassic(player, args.length > 1 ? args[1].toLowerCase(java.util.Locale.ROOT) : "");
            default -> plugin.worldMenus().openOrClassic(player, "parametres");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            return List.of("classique", "profil", "noel").stream().filter(s -> s.startsWith(args[0].toLowerCase(java.util.Locale.ROOT))).toList();
        }
        return List.of();
    }
}
