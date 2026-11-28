package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.CheatCheck;
import fr.slipers.xsmp.util.Durations;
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
 * /sus &lt;joueur&gt; [secondes] : test de suspicion de triche (voir {@link CheatCheck}).
 * /sus stop &lt;joueur&gt; pour l'arrêter, /sus seul pour la liste des tests en cours.
 */
public final class SusCommand implements TabExecutor {

    private final XSMPPlugin plugin;

    public SusCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        CheatCheck check = plugin.cheatCheck();
        if (args.length == 0) {
            Text.send(sender, "<prefix><gray>Usage : <white>/" + label + " " + Text.escape("<joueur>") + " [secondes]</white> <dark_gray>(" + check.defaultSeconds()
                    + " s par défaut)</dark_gray> · <white>/" + label + " stop " + Text.escape("<joueur>"));
            for (CheatCheck.Session s : check.running()) {
                Text.send(sender, "  <dark_gray>• <gray>Test en cours : <white>" + Text.escape(s.name()) + "</white> <dark_gray>(encore "
                        + Durations.clock(s.remainingSeconds()) + ")");
            }
            return true;
        }
        if (args[0].equalsIgnoreCase("stop")) {
            Player target = args.length >= 2 ? Bukkit.getPlayer(args[1]) : null;
            if (target == null || !check.stop(target.getUniqueId())) {
                Text.send(sender, "<prefix><red>Aucun test en cours" + (args.length >= 2 ? " pour " + Text.escape(args[1]) : "") + ".");
            }
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            target = Bukkit.getPlayer(args[0]);
        }
        if (target == null) {
            Text.send(sender, "<prefix><red>" + Text.escape(args[0]) + " n'est pas connecté.");
            return true;
        }
        int seconds = check.defaultSeconds();
        if (args.length >= 2) {
            long parsed = Durations.parse(args[1]);
            if (parsed <= 0) {
                try {
                    parsed = Long.parseLong(args[1]);
                } catch (NumberFormatException e) {
                    parsed = -1;
                }
            }
            if (parsed < 10 || parsed > 600) {
                Text.send(sender, "<prefix><red>Durée entre 10 secondes et 10 minutes (ex : 30, 2m).");
                return true;
            }
            seconds = (int) parsed;
        }
        check.start(target, sender, seconds);
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>();
            options.add("stop");
            Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
            return XsmpCommand.filter(options, args[0]);
        }
        if (args.length == 2) {
            if (args[0].equalsIgnoreCase("stop")) {
                List<String> names = new ArrayList<>();
                plugin.cheatCheck().running().forEach(s -> names.add(s.name()));
                return XsmpCommand.filter(names, args[1]);
            }
            return XsmpCommand.filter(List.of("30", "60", "2m", "5m"), args[1]);
        }
        return List.of();
    }
}
