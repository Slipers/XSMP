package fr.slipers.xsmp.command;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Application;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.apply.Faction;
import fr.slipers.xsmp.gui.ApplicationMenu;
import fr.slipers.xsmp.gui.ApplicationsMenu;
import fr.slipers.xsmp.util.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * /candidature : utilisée par les boutons du chat pendant le formulaire (répondre, choisir, règlement, envoyer...)
 * et pour revoir l'état de sa candidature. Les admins gèrent les candidatures avec /xsmp candidatures.
 */
public final class ApplicationCommand implements TabExecutor {

    private final XSMPPlugin plugin;

    public ApplicationCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        ApplicationManager apps = plugin.applications();
        if (!(sender instanceof Player p)) {
            admin(sender, args);
            return true;
        }
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        String arg = args.length > 1 ? args[1] : "";
        if (!apps.isWaiting(p)) {
            if (p.hasPermission(Perms.ADMIN)) {
                admin(sender, args);
                return true;
            }
            Application app = apps.application(p.getUniqueId());
            Faction f = apps.factionOf(p.getUniqueId());
            if (app != null && app.status() == Application.Status.ACCEPTED) {
                Text.send(p, "<prefix><gray>Ta candidature <white>#" + app.number() + "</white> est <green>acceptée</green>."
                        + (f == null ? "" : " <gray>Faction : " + f.tag()));
            } else {
                Text.send(p, "<prefix><gray>Tu n'as pas de candidature en cours.");
            }
            return true;
        }
        switch (sub) {
            case "repondre" -> apps.openInput(p, arg, false);
            case "suite" -> apps.openInput(p, arg, true);
            case "choix" -> {
                try {
                    apps.choose(p, arg, Integer.parseInt(args.length > 2 ? args[2] : "-1"));
                } catch (NumberFormatException ignored) {
                    // bouton abîmé
                }
            }
            case "modifier" -> apps.edit(p, arg);
            case "recommencer" -> apps.restartForm(p);
            case "envoyer" -> apps.submit(p);
            case "reglement" -> {
                if (args.length > 2) {
                    apps.rulesAnswer(p, arg, args[2].equalsIgnoreCase("accepter"));
                } else {
                    apps.openRules(p, arg);
                }
            }
            case "reponses" -> {
                Application app = apps.application(p.getUniqueId());
                if (app != null && !app.answers().isEmpty()) {
                    apps.showAnswers(p, app);
                }
            }
            case "quitter" -> p.kick(Text.mm("<server>\n\n<gray>À bientôt ! Reconnecte-toi pour suivre ta candidature."));
            default -> apps.screen(p, false);
        }
        return true;
    }

    /** /xsmp candidatures [liste | voir &lt;#numéro|joueur&gt; | accepter &lt;joueur&gt; [faction] | refuser &lt;joueur&gt; [motif]]. */
    public void admin(CommandSender sender, String[] args) {
        if (!sender.hasPermission(Perms.ADMIN)) {
            Text.send(sender, "<prefix><red>Réservé aux admins.");
            return;
        }
        ApplicationManager apps = plugin.applications();
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        Application target = args.length > 1 ? apps.find(args[1]) : null;
        switch (sub) {
            case "", "menu" -> {
                if (sender instanceof Player p) {
                    new ApplicationsMenu(plugin, p, ApplicationsMenu.Filter.PENDING, 0).open();
                } else {
                    list(sender);
                }
            }
            case "liste", "list" -> list(sender);
            case "voir", "view" -> {
                if (target == null) {
                    Text.send(sender, "<prefix><red>Candidature introuvable.");
                } else if (sender instanceof Player p) {
                    new ApplicationMenu(plugin, p, target).open();
                } else {
                    Text.send(sender, "<prefix><white>#" + target.number() + " " + target.name() + " <gray>(" + target.status() + ")");
                    target.answers().forEach(a -> Text.send(sender, "<gray> - " + Text.escape(a.question()) + " » <white>" + Text.escape(a.answer())));
                }
            }
            case "accepter", "accept" -> {
                if (target == null) {
                    Text.send(sender, "<prefix><red>Candidature introuvable.");
                    return;
                }
                Faction f = args.length > 2 ? findFaction(args[2]) : null;
                apps.accept(target, f, sender.getName());
                Text.send(sender, "<prefix><green>Candidature de " + Text.escape(target.name()) + " acceptée" + (f == null ? "." : " (faction " + Text.escape(f.name()) + ")."));
            }
            case "refuser", "refuse" -> {
                if (target == null) {
                    Text.send(sender, "<prefix><red>Candidature introuvable.");
                    return;
                }
                String reason = args.length > 2 ? String.join(" ", Arrays.copyOfRange(args, 2, args.length)) : null;
                apps.refuse(target, reason, apps.defaultRefuseHours() * 3_600_000L, sender.getName());
                Text.send(sender, "<prefix><gray>Candidature de " + Text.escape(target.name()) + " refusée (recandidature dans " + apps.defaultRefuseHours() + " h).");
            }
            default -> Text.send(sender, "<prefix><gray>/xsmp candidatures [liste | voir <#numéro|joueur> | accepter <joueur> [faction] | refuser <joueur> [motif]]");
        }
    }

    private Faction findFaction(String query) {
        for (Faction f : plugin.applications().factions()) {
            if (f.id().equalsIgnoreCase(query) || f.name().equalsIgnoreCase(query)) {
                return f;
            }
        }
        return null;
    }

    private void list(CommandSender sender) {
        List<Application> pending = plugin.applications().pending();
        Text.send(sender, "<prefix><gray>" + pending.size() + " candidature(s) en attente.");
        for (Application a : pending) {
            Text.send(sender, "<dark_gray>  » <white>#" + a.number() + " " + Text.escape(a.name()) + " <gray>(" + a.stage().shortLabel() + ")");
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (!sender.hasPermission(Perms.ADMIN)) {
            return List.of();
        }
        if (args.length == 1) {
            return filter(List.of("liste", "voir", "accepter", "refuser"), args[0]);
        }
        if (args.length == 2) {
            List<String> names = new ArrayList<>();
            plugin.applications().applications().forEach(a -> names.add(a.name()));
            return filter(names, args[1]);
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("accepter")) {
            List<String> names = new ArrayList<>();
            plugin.applications().factions().forEach(f -> names.add(f.id()));
            return filter(names, args[2]);
        }
        return List.of();
    }

    private static List<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(p)).toList();
    }
}
