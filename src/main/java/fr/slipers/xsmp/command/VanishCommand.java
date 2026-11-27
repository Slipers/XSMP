package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * /vanish : devenir invisible (ou visible). /vanish &lt;joueur&gt; pour un autre joueur, /vanish list pour la liste.
 */
public final class VanishCommand implements TabExecutor {

    private final XSMPPlugin plugin;

    public VanishCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length >= 1 && (args[0].equalsIgnoreCase("list") || args[0].equalsIgnoreCase("liste"))) {
            List<Player> vanished = plugin.vanish().vanishedOnline();
            Text.send(sender, vanished.isEmpty() ? "<prefix><gray>Personne n'est en vanish."
                    : "<prefix><gray>En vanish : <aqua>" + String.join(", ", vanished.stream().map(Player::getName).toList()));
            return true;
        }
        Player target;
        if (args.length >= 1) {
            target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                Text.send(sender, "<prefix><red>Joueur introuvable : <white>" + Text.escape(args[0]) + "</white>.");
                return true;
            }
        } else if (sender instanceof Player player) {
            target = player;
        } else {
            Text.send(sender, "<prefix><red>Usage : /" + label + " <joueur> | list");
            return true;
        }
        plugin.vanish().toggle(target, sender);
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        List<String> options = new ArrayList<>();
        options.add("list");
        Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
        return XsmpCommand.filter(options, args[0]);
    }
}
