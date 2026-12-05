package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.gui.ClaimMenu;
import fr.slipers.xsmp.util.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Locale;

/** /claim : menu du territoire de sa faction ; /claim demander, /claim bords. */
public final class ClaimCommand implements TabExecutor {

    private final XSMPPlugin plugin;

    public ClaimCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player p)) {
            Text.send(sender, "<prefix><red>Commande réservée aux joueurs (admins : /xsmp claims).");
            return true;
        }
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "demander", "demande", "ici" -> {
                String error = plugin.claims().submit(p);
                Text.send(p, error == null ? "<prefix><#7bed9f>Demande de claim envoyée aux admins." : "<prefix><red>" + Text.escape(error));
            }
            case "bords", "bordures", "voir" -> plugin.claims().showBorders(p);
            default -> new ClaimMenu(plugin, p).open();
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        String a = args[0].toLowerCase(Locale.ROOT);
        return List.of("demander", "bords").stream().filter(s -> s.startsWith(a)).toList();
    }
}
