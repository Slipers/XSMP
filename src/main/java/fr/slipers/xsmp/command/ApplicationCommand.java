package fr.slipers.xsmp.command;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Application;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.apply.Faction;
import fr.slipers.xsmp.gui.ApplicationMenu;
import fr.slipers.xsmp.gui.ApplyScreen;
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
 * /candidature : rouvre le formulaire de candidature (menu vanilla) ou l'état de sa candidature ; les anciennes
 * sous-commandes des boutons du chat y mènent aussi. Les admins gèrent les candidatures avec /xsmp candidatures.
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
        if (plugin.lobby() != null && apps.gate(p) != null) {
            // Au lobby : le formulaire en cours, son suivi ou le refus, comme le bouton du menu
            ApplicationManager.Gate gate = apps.gate(p);
            if (gate.action() != null) {
                gate.action().run();
            } else {
                Text.send(p, "<prefix>" + gate.tip());
            }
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
        // Le formulaire se remplit dans le menu vanilla ; ces sous-commandes restent pour les anciens boutons du chat
        boolean drafting = apps.draftOf(p) != null;
        switch (sub) {
            case "repondre", "suite", "choix", "reglement" -> {
                if (sub.equals("reglement") && args.length > 2 && drafting) {
                    apps.rulesAnswer(p, arg, args[2].equalsIgnoreCase("accepter"));
                } else if (drafting) {
                    ApplyScreen.question(plugin, p, arg, false);
                } else {
                    apps.screen(p, false);
                }
            }
            case "modifier" -> {
                if (drafting) {
                    ApplyScreen.question(plugin, p, arg, true);
                } else {
                    apps.screen(p, false);
                }
            }
            case "recommencer" -> apps.restartForm(p);
            case "envoyer" -> apps.submit(p);
            case "reponses" -> ApplyScreen.answers(plugin, p);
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
            case "activer", "on", "enable" -> {
                if (apps.enabled()) {
                    Text.send(sender, "<prefix><gray>Les candidatures sont déjà activées.");
                    return;
                }
                int concerned = apps.wouldKick();
                if (!apps.setEnabled(true)) {
                    Text.send(sender, "<prefix><red>Le formulaire est vide : ajoute au moins une question avant d'activer.");
                    return;
                }
                plugin.getLogger().info(sender.getName() + " a activé les candidatures.");
                Text.send(sender, "<prefix><green>Candidatures activées" + (concerned > 0
                        ? " : " + concerned + " joueur(s) déconnecté(s) pour remplir le formulaire." : "."));
            }
            case "desactiver", "désactiver", "off", "disable" -> {
                if (!apps.switchedOn()) {
                    Text.send(sender, "<prefix><gray>Les candidatures sont déjà désactivées.");
                    return;
                }
                apps.setEnabled(false);
                plugin.getLogger().info(sender.getName() + " a désactivé les candidatures.");
                Text.send(sender, "<prefix><green>Candidatures désactivées : les joueurs en attente sont libérés.");
            }
            case "discussion", "messages" -> {
                if (target == null) {
                    Text.send(sender, "<prefix><red>Candidature introuvable.");
                } else if (sender instanceof Player p) {
                    new ApplicationMenu.Discussion(plugin, p, target, "").open();
                } else {
                    Text.send(sender, "<prefix><white>#" + target.number() + " " + Text.escape(target.name()) + " <gray>: "
                            + target.messages().size() + " message(s)");
                    for (Application.Message m : target.messages()) {
                        Text.send(sender, "<gray> - " + (m.staff() ? "<aqua>" + Text.escape(m.author()) + " (équipe)" : "<light_purple>" + Text.escape(target.name()))
                                + "<gray> » <white>" + Text.escape(m.text()));
                    }
                    apps.markStaffRead(target);
                }
            }
            case "message", "msg", "ecrire" -> {
                if (target == null) {
                    Text.send(sender, "<prefix><red>Candidature introuvable.");
                    return;
                }
                if (target.status() != Application.Status.PENDING) {
                    Text.send(sender, "<prefix><red>Cette candidature n'est plus en attente : discussion fermée.");
                    return;
                }
                String text = args.length > 2 ? String.join(" ", Arrays.copyOfRange(args, 2, args.length)).strip() : "";
                if (text.isEmpty()) {
                    Text.send(sender, "<prefix><gray>/xsmp candidatures message <joueur> <texte>");
                    return;
                }
                if (text.length() > ApplicationManager.MESSAGE_LENGTH) {
                    text = text.substring(0, ApplicationManager.MESSAGE_LENGTH);
                }
                apps.staffMessage(target, sender.getName(), text, true);
                Text.send(sender, "<prefix><green>Message envoyé à " + Text.escape(target.name())
                        + " <gray>(candidature en « " + Application.Stage.ATTENTION.shortLabel() + " »).");
            }
            default -> Text.send(sender, "<prefix><gray>/xsmp candidatures [liste | voir <#numéro|joueur> | accepter <joueur> [faction] | refuser <joueur> [motif]"
                    + " | discussion <joueur> | message <joueur> <texte> | activer | desactiver]");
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
            return filter(List.of("liste", "voir", "accepter", "refuser", "discussion", "message", "activer", "desactiver"), args[0]);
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
