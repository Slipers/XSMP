package fr.slipers.xsmp.command;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.faction.Factions;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** {@code /f} : l'onglet Faction du menu ; {@code /f coffre} : le coffre partagé. Admins : {@code /f xp <faction> <nombre>}. */
public final class FactionCommand implements TabExecutor {

    private final XSMPPlugin plugin;

    public FactionCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        Factions f = plugin.factions();
        if (f == null) {
            Text.send(sender, "<prefix><gray>Les factions sont sur le SMP.");
            return true;
        }
        String what = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (what.equals("xp") && sender.hasPermission(Perms.ADMIN)) {
            String owner = args.length < 3 ? null : f.find(String.join(" ", List.of(args).subList(1, args.length - 1)));
            if (owner == null || !args[args.length - 1].matches("-?\\d{1,6}")) {
                Text.send(sender, "<prefix><gray>Usage : <white>/f xp <faction ou joueur> <nombre>");
                return true;
            }
            f.gain(f.crew(owner), Integer.parseInt(args[args.length - 1]));
            Text.send(sender, "<prefix>" + plugin.claims().ownerTag(owner) + " <gray>: niveau <white>" + f.crew(owner).level() + "</white>, " + f.crew(owner).xp() + " XP.");
            return true;
        }
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Commande réservée aux joueurs.");
            return true;
        }
        if (plugin.applications().isWaiting(p)) {
            Text.send(p, "<prefix><gray>Il faut d'abord être accepté sur le serveur.");
            return true;
        }
        String no = what.equals("coffre") || what.equals("chest") ? f.openChest(p) : plugin.worldMenus().openFaction(p, switch (what) {
            case "membres" -> "Membres";
            case "niveaux", "niveau" -> "Niveaux";
            case "classement", "top" -> "Classement";
            default -> "Quêtes";
        });
        if (no != null) {
            Text.send(p, "<prefix><red>" + no);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            Stream<String> all = Stream.of("quetes", "membres", "niveaux", "classement", "coffre");
            return XsmpCommand.filter((sender.hasPermission(Perms.ADMIN) ? Stream.concat(all, Stream.of("xp")) : all).toList(), args[0]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("xp") && sender.hasPermission(Perms.ADMIN) && plugin.applications() != null) {
            return XsmpCommand.filter(Stream.concat(plugin.applications().factions().stream().filter(f -> !f.isWilderness()).map(fr.slipers.xsmp.apply.Faction::name),
                    Bukkit.getOnlinePlayers().stream().map(Player::getName)).toList(), args[1]);
        }
        return List.of();
    }
}
