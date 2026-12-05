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

/** /claim : menu de son territoire ; /claim selection, /claim livre, /claim bords. */
public final class ClaimCommand implements TabExecutor {

    private final XSMPPlugin plugin;

    public ClaimCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player p)) {
            Text.send(sender, "<prefix><red>Commande réservée aux joueurs (admins : /xsmp claims, /xsmp rituel).");
            return true;
        }
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "selection", "sélection", "compas" -> new ClaimMenu.SelectionScreen(plugin, p).open();
            case "livre", "book", "traite", "traité" -> plugin.ritual().giveBook(p);
            case "bords", "bordures", "voir" -> plugin.claims().showBorders(p);
            case "suivi", "suivre", "statut" -> new ClaimMenu.PendingScreen(plugin, p).open();
            case "discussion", "messages", "admins" -> new ClaimMenu.Discussion(plugin, p, "").open();
            case "demander", "demande", "ici" -> Text.send(p, "<prefix><gray>Les territoires s'obtiennent par le <#ffd27f>rituel de l'Étoile</#ffd27f>, "
                    + "puis se choisissent au Compas du Géomètre. <dark_gray>(/" + label + " livre pour le Traité de l'Arpenteur)");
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
        return List.of("selection", "suivi", "discussion", "livre", "bords").stream().filter(s -> s.startsWith(a)).toList();
    }
}
