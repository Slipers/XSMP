package fr.slipers.xsmp.command;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.PlayerSettings.Setting;
import fr.slipers.xsmp.feature.SurvivalStats;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * /stats [joueur] : la survie d'un joueur en ligne (jour sur le SMP, morts, kills, blocs minés, distance).
 * Les autres ne voient ni les diamants minés, ni le temps de jeu de ceux qui l'ont masqué ; un joueur en vanish
 * ou dans la salle d'attente est « pas en ligne ». Ses amis, eux, voient ses stats même s'il est hors ligne.
 */
public final class StatsCommand implements TabExecutor {

    private final XSMPPlugin plugin;

    public StatsCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        Player target = args.length > 0 ? Bukkit.getPlayerExact(args[0]) : sender instanceof Player p ? p : null;
        if (args.length == 0 && target == null) {
            Text.send(sender, "<prefix><red>Usage : /" + label + " " + Text.escape("<joueur>"));
            return true;
        }
        if (target == null || !visible(sender, target)) {
            if (!(sender instanceof Player viewer) || !offlineFriend(viewer, args[0])) {
                Text.send(sender, "<prefix><red><white>" + Text.escape(args[0]) + "</white> n'est pas en ligne.");
            }
            return true;
        }
        boolean self = sender == target;
        boolean everything = self || sender.hasPermission(Perms.ADMIN);
        boolean playtimeShared = plugin.settings().get(target, Setting.PLAYTIME);
        SurvivalStats.lines(Text.escape(target.getName()), SurvivalStats.of(plugin, target), everything || playtimeShared, everything)
                .forEach(line -> Text.send(sender, line));
        if (self) {
            Text.send(sender, "<dark_gray>  Les autres ne voient pas tes diamants" + (playtimeShared ? "" : " ni ton temps de jeu") + ".");
            List<String> others = new ArrayList<>();
            for (UUID u : plugin.friends().friends(target)) {
                others.add(plugin.friends().nameOf(u));
            }
            for (String name : names(sender)) {
                if (!name.equals(target.getName()) && !others.contains(name)) {
                    others.add(name);
                }
            }
            if (!others.isEmpty()) {
                Text.send(sender, "<gray>  Voir aussi : " + String.join("<dark_gray> · </dark_gray>", others.stream().map(StatsCommand::link).toList()));
            }
        }
        return true;
    }

    /** Stats d'un ami hors ligne (lues dans son fichier). Faux si ce n'est pas un ami. */
    private boolean offlineFriend(Player viewer, String name) {
        OfflinePlayer target = Bukkit.getOfflinePlayerIfCached(name);
        if (target == null || !plugin.friends().areFriends(viewer.getUniqueId(), target.getUniqueId())) {
            return false;
        }
        SurvivalStats.Survival s = SurvivalStats.ofOffline(plugin, target);
        if (s == null) {
            Text.send(viewer, "<prefix><red>Pas de statistiques pour <white>" + Text.escape(name) + "</white>.");
            return true;
        }
        boolean admin = viewer.hasPermission(Perms.ADMIN);
        boolean playtime = admin || plugin.settings().get(target.getUniqueId(), Setting.PLAYTIME);
        String n = Text.escape(plugin.friends().nameOf(target.getUniqueId()));
        SurvivalStats.lines(n, s, playtime, admin).forEach(line -> Text.send(viewer, line));
        Text.send(viewer, "<dark_gray>  " + n + " est hors ligne : chiffres de sa dernière sauvegarde.");
        return true;
    }

    private static String link(String name) {
        return "<click:run_command:'/stats " + name + "'><hover:show_text:'<gray>Voir ses stats'><#7fe7ff>" + Text.escape(name) + "</#7fe7ff></hover></click>";
    }

    private boolean visible(CommandSender sender, Player target) {
        if (sender == target || !(sender instanceof Player viewer)) {
            return true;
        }
        return plugin.vanish().canSee(viewer, target) && (!plugin.applications().isWaiting(target) || sender.hasPermission(Perms.ADMIN));
    }

    /** Joueurs en ligne que {@code sender} a le droit de connaître. */
    private List<String> names(CommandSender sender) {
        List<String> names = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (visible(sender, p)) {
                names.add(p.getName());
            }
        }
        names.sort(Comparator.comparing(String::toLowerCase));
        return names;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        List<String> names = names(sender);
        if (sender instanceof Player p) {
            for (UUID u : plugin.friends().friends(p)) {
                String n = plugin.friends().nameOf(u);
                if (!names.contains(n)) {
                    names.add(n);
                }
            }
        }
        return XsmpCommand.filter(names, args[0]);
    }
}
