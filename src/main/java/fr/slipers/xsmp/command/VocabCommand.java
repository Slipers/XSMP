package fr.slipers.xsmp.command;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.VocabQuiz;
import fr.slipers.xsmp.gui.VocabMenu;
import fr.slipers.xsmp.util.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * /vocab : question de vocabulaire en cours (ou temps avant la prochaine) et tes victoires ; /vocab top : classement.
 * Admins : /vocab menu (réglages et listes de mots), /vocab start (question maintenant), /vocab stop (annuler).
 */
public final class VocabCommand implements TabExecutor {

    private final XSMPPlugin plugin;

    public VocabCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        VocabQuiz quiz = plugin.vocab();
        if (args.length == 0) {
            quiz.info(sender);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "top", "classement" -> {
                quiz.top(sender);
                return true;
            }
            case "menu", "gui", "start", "go", "question", "stop", "annuler" -> {
                if (!sender.hasPermission(Perms.ADMIN)) {
                    Text.send(sender, "<prefix><red>Réservé aux admins.");
                    return true;
                }
            }
            default -> {
                Text.send(sender, "<prefix><gray>Utilisation : <white>/" + label + "</white> (question en cours) ou <white>/" + label + " top</white> (classement)"
                        + (sender.hasPermission(Perms.ADMIN) ? "<gray>. Admins : <white>menu</white>, <white>start</white>, <white>stop</white>." : "."));
                return true;
            }
        }
        switch (sub) {
            case "menu", "gui" -> {
                if (sender instanceof Player player) {
                    new VocabMenu(plugin, player).open();
                } else {
                    Text.send(sender, "<prefix><red>Le menu n'est disponible qu'en jeu.");
                }
            }
            case "start", "go", "question" -> {
                String error = quiz.ask();
                if (error != null) {
                    Text.send(sender, "<prefix><red>" + Text.escape(error));
                } else if (!(sender instanceof Player)) {
                    Text.send(sender, "<prefix><gray>Question posée.");
                }
            }
            default -> {
                if (!quiz.cancel()) {
                    Text.send(sender, "<prefix><red>Aucune question en cours.");
                }
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        List<String> options = new ArrayList<>(List.of("top"));
        if (sender.hasPermission(Perms.ADMIN)) {
            options.addAll(List.of("menu", "start", "stop"));
        }
        String prefix = args[0].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.startsWith(prefix)).toList();
    }
}
