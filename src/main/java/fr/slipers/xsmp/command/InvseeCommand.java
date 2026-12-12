package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.gui.InventoriesMenu;
import fr.slipers.xsmp.inventory.InventoryBackups.Kind;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * /inv &lt;joueur&gt; [ender] : l'inventaire complet d'un joueur connecté, avec des actions (voir
 * {@link fr.slipers.xsmp.inventory.InventoryManager}). /inv &lt;joueur&gt; copier|vider|rendre [ender] fait
 * l'action directement, /inv rendre remet son propre inventaire d'avant la copie.
 */
public final class InvseeCommand implements TabExecutor {

    private static final Set<String> ENDER = Set.of("ender", "ec", "enderchest");
    private static final Set<String> RESTORE = Set.of("rendre", "reprendre", "annuler", "restore");

    private final XSMPPlugin plugin;

    public InvseeCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player viewer)) {
            Text.send(sender, "<prefix><red>Réservé aux joueurs.");
            return true;
        }
        if (args.length < 1) {
            new InventoriesMenu(plugin, viewer, null).open();
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null && RESTORE.contains(args[0].toLowerCase(Locale.ROOT))) {
            Text.send(viewer, "<prefix>" + plugin.inventories().restore(viewer, viewer, kind(args, 1)));
            return true;
        }
        if (target == null) {
            target = Bukkit.getPlayer(args[0]);
        }
        if (target == null) {
            Text.send(sender, "<prefix><red>" + Text.escape(args[0]) + " n'est pas connecté.");
            return true;
        }
        String action = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
        if (action.isEmpty() || ENDER.contains(action)) {
            plugin.inventories().open(viewer, target, kind(args, 1));
            return true;
        }
        Kind kind = kind(args, 2);
        String message = RESTORE.contains(action) ? plugin.inventories().restore(viewer, target, kind) : switch (action) {
            case "copier", "copy", "dupliquer" -> plugin.inventories().copyReplace(viewer, target, kind);
            case "vider", "clear" -> plugin.inventories().clear(viewer, target, kind);
            default -> "<red>Action inconnue : ender, copier, vider ou rendre.";
        };
        Text.send(viewer, "<prefix>" + message);
        return true;
    }

    private static Kind kind(String[] args, int index) {
        return args.length > index && ENDER.contains(args[index].toLowerCase(Locale.ROOT)) ? Kind.ENDER : Kind.INVENTORY;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            List<String> names = new ArrayList<>();
            Bukkit.getOnlinePlayers().forEach(p -> names.add(p.getName()));
            names.add("rendre");
            return XsmpCommand.filter(names, args[0]);
        }
        if (args.length == 2) {
            return XsmpCommand.filter(RESTORE.contains(args[0].toLowerCase(Locale.ROOT)) ? List.of("ender")
                    : List.of("ender", "copier", "vider", "rendre"), args[1]);
        }
        if (args.length == 3 && !ENDER.contains(args[1].toLowerCase(Locale.ROOT))) {
            return XsmpCommand.filter(List.of("ender"), args[2]);
        }
        return List.of();
    }
}
