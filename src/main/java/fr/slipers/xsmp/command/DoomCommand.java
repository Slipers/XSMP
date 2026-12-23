package fr.slipers.xsmp.command;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.dungeon.Halls;
import fr.slipers.xsmp.util.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Locale;

/** {@code /doom} : la page de l'armure de Doom. Et : le journal, la salle du trône, l'épreuve. */
public final class DoomCommand implements TabExecutor {

    private final XSMPPlugin plugin;

    public DoomCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Commande réservée aux joueurs.");
            return true;
        }
        if (plugin.doom() == null) {
            Text.send(p, "<prefix><gray>L'armure de Doom se cherche sur le SMP.");
            return true;
        }
        String no = switch (args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT)) {
            case "journal" -> {
                plugin.doom().read(p);
                yield null;
            }
            case "trone", "trône", "forge" -> plugin.doom().story(p.getUniqueId()).chapter() < 3 ? "Sa porte est encore fermée : il te manque des reliques." : plugin.dungeons().halls().visit(p, Halls.Hall.THRONE);
            case "epreuve", "épreuve", "citadelle" -> plugin.doom().trial(p);
            case "admin" -> p.hasPermission(Perms.ADMIN) ? admin(p, args) : null;
            default -> plugin.dungeons().busy(p) ? plugin.dungeons().of(p) != null ? "Pas pendant un donjon." : read(p) : plugin.worldMenus().openDoom(p);
        };
        if (no != null) {
            Text.send(p, "<prefix><red>" + no);
        }
        return true;
    }

    private String read(Player p) {
        plugin.doom().read(p);
        return null;
    }

    private String admin(Player p, String[] args) {
        int n = 1;
        try {
            n = args.length > 2 ? Integer.parseInt(args[2]) : 1;
        } catch (NumberFormatException ignored) {
            // un seul
        }
        String no = plugin.doom().admin(p, args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "", n);
        if (no == null) {
            Text.send(p, "<prefix><green>Fait.");
        }
        return no;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        boolean admin = sender.hasPermission(Perms.ADMIN);
        if (args.length == 1) {
            return XsmpCommand.filter(admin ? List.of("journal", "trone", "epreuve", "admin") : List.of("journal", "trone", "epreuve"), args[0]);
        }
        return args.length == 2 && admin && args[0].equalsIgnoreCase("admin") ? XsmpCommand.filter(List.of("fragments", "reliques", "pieces", "eveil", "effacer"), args[1]) : List.of();
    }
}
