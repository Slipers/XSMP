package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.Disguises;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** /disguise &lt;monstre|joueur&gt; : se déguiser ; /disguise off : redevenir soi-même. */
public final class DisguiseCommand implements TabExecutor {

    private static final Set<String> OFF = Set.of("off", "stop", "retirer", "enlever", "moi", "fin");

    private final XSMPPlugin plugin;

    public DisguiseCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player p)) {
            Text.send(sender, "<prefix><red>Réservé aux joueurs.");
            return true;
        }
        Disguises disguises = plugin.disguises();
        if (args.length < 1) {
            String now = disguises.current(p);
            Text.send(p, "<prefix><gray>Usage : <white>/" + label + " <monstre|joueur></white> ou <white>/" + label + " off</white>."
                    + (now != null ? " Déguisé en <white>" + Text.escape(now) + "</white>." : ""));
            return true;
        }
        String arg = args[0];
        if (OFF.contains(arg.toLowerCase(Locale.ROOT))) {
            if (!disguises.undisguise(p, true)) {
                Text.send(p, "<prefix><gray>Tu n'es pas déguisé.");
            }
            return true;
        }
        EntityType mob = Disguises.hostile(arg);
        if (mob != null) {
            Text.send(p, "<prefix>" + disguises.disguiseAsMob(p, mob));
            return true;
        }
        if (!arg.matches("[A-Za-z0-9_]{1,16}")) {
            Text.send(p, "<prefix><red>Ni un monstre hostile ni un pseudo : <white>" + Text.escape(arg) + "</white>.");
            return true;
        }
        disguises.disguiseAsPlayer(p, arg);
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        List<String> options = new ArrayList<>();
        options.add("off");
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p != sender) {
                options.add(p.getName());
            }
        }
        for (EntityType t : Disguises.hostiles()) {
            options.add(t.getKey().getKey());
        }
        return XsmpCommand.filter(options, args[0]);
    }
}
