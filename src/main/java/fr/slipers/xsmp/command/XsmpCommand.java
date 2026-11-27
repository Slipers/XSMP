package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.access.AccessManager;
import fr.slipers.xsmp.data.Whitelist;
import fr.slipers.xsmp.gui.MainMenu;
import fr.slipers.xsmp.gui.WhitelistMenu;
import fr.slipers.xsmp.schedule.AccessMode;
import fr.slipers.xsmp.schedule.OpenWindow;
import fr.slipers.xsmp.update.Updater;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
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
 * /xsmp (alias /xmp) : GUI, état, whitelist, restart, reload / mise à jour.
 */
public final class XsmpCommand implements TabExecutor {

    private static final long MAX_RESTART_SECONDS = 24 * 3600;

    private final XSMPPlugin plugin;

    public XsmpCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player player) {
                new MainMenu(plugin, player).open();
            } else {
                help(sender, label);
            }
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "gui", "menu" -> {
                if (sender instanceof Player player) {
                    new MainMenu(plugin, player).open();
                } else {
                    Text.send(sender, "<prefix><red>Le GUI n'est disponible qu'en jeu.");
                }
            }
            case "status", "statut", "etat" -> status(sender);
            case "open", "ouvrir" -> setMode(sender, AccessMode.OPEN);
            case "close", "fermer" -> setMode(sender, AccessMode.CLOSED);
            case "auto", "planning" -> setMode(sender, AccessMode.AUTO);
            case "whitelist", "wl" -> whitelist(sender, label, args);
            case "restart", "redemarrer", "reboot" -> restart(sender, label, args);
            case "reload", "update", "maj" -> reload(sender);
            case "version", "ver" -> version(sender);
            default -> help(sender, label);
        }
        return true;
    }

    private void help(CommandSender sender, String label) {
        String l = "/" + label;
        Text.send(sender, "<newline><gradient:#ffb347:#ff5e62><bold>XSMP</bold></gradient> <dark_gray>v" + plugin.updater().currentVersion() + " — commandes admin");
        line(sender, l, "", "Ouvre le panneau d'administration");
        line(sender, l, "status", "État du serveur (ouvert/fermé, prochain changement)");
        line(sender, l, "auto | open | close", "Mode : planning, toujours ouvert, fermé");
        line(sender, l, "whitelist add|remove|list [pseudo]", "Gère la whitelist");
        line(sender, l, "restart <temps> | cancel", "Redémarre proprement (ex : 30s, 5m, 1h)");
        line(sender, l, "reload", "Recharge la config et installe la dernière version");
        line(sender, l, "version", "Vérifie s'il existe une nouvelle version");
        Text.send(sender, "<dark_gray>Joueurs : /coords, /playtime, /seen, /afk, /mort");
    }

    private static void line(CommandSender sender, String label, String sub, String description) {
        String full = sub.isEmpty() ? label : label + " " + sub;
        String suggest = sub.isEmpty() ? label : label + " " + sub.split("[ |<\\[]")[0] + " ";
        Text.send(sender, "<click:suggest_command:'" + suggest + "'><hover:show_text:'<gray>Clique pour écrire la commande'>"
                + "<gold>" + Text.escape(full) + "</gold></hover></click> <dark_gray>—</dark_gray> <gray>" + description);
    }

    private void status(CommandSender sender) {
        AccessManager access = plugin.access();
        Text.send(sender, "<newline><prefix>" + (access.isOpen() ? "<green><bold>● SERVEUR OUVERT" : "<red><bold>● SERVEUR FERMÉ"));
        for (String line : access.statusLines()) {
            Text.send(sender, "<dark_gray>  " + line);
        }
        List<OpenWindow> windows = plugin.data().schedule().windows();
        Text.send(sender, "<dark_gray>  <gray>Créneaux d'ouverture :");
        if (windows.isEmpty()) {
            Text.send(sender, "<dark_gray>    <red>aucun");
        }
        for (OpenWindow w : windows) {
            Text.send(sender, "<dark_gray>    • <green>" + w.start().display() + "</green> <gray>→</gray> <red>" + w.end().display());
        }
        if (plugin.restart().isScheduled()) {
            Text.send(sender, "<dark_gray>  <gold>Redémarrage dans " + Durations.formatLong(plugin.restart().remainingSeconds()));
        }
        String pending = plugin.updater().pendingVersion();
        Text.send(sender, "<dark_gray>  <gray>Version : <white>v" + plugin.updater().currentVersion()
                + (pending != null ? "</white> <green>(v" + pending + " prête, installée au redémarrage)" : ""));
    }

    private void setMode(CommandSender sender, AccessMode mode) {
        plugin.access().setMode(mode);
        Text.send(sender, "<prefix><gray>Mode d'accès : <" + mode.color() + ">" + mode.label() + "</" + mode.color() + ">.");
        if (plugin.access().isUnplannedClosing()) {
            Text.send(sender, "<prefix><yellow>Les joueurs hors whitelist seront déconnectés dans "
                    + plugin.getConfig().getLong("access.unplanned-close-delay", 15) + " secondes.");
        }
    }

    private void whitelist(CommandSender sender, String label, String[] args) {
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "list";
        switch (action) {
            case "add", "ajouter" -> {
                if (args.length < 3) {
                    Text.send(sender, "<prefix><red>Usage : " + Text.escape("/" + label + " whitelist add <pseudo> [pseudo2...]"));
                    return;
                }
                WhitelistMenu.addNames(plugin, sender, String.join(" ", Arrays.copyOfRange(args, 2, args.length)));
            }
            case "remove", "retirer", "del" -> {
                if (args.length < 3) {
                    Text.send(sender, "<prefix><red>Usage : " + Text.escape("/" + label + " whitelist remove <pseudo>"));
                    return;
                }
                if (plugin.data().whitelist().remove(args[2])) {
                    plugin.data().save();
                    Text.send(sender, "<prefix><gray><white>" + Text.escape(args[2]) + "</white> a été retiré de la whitelist.");
                } else {
                    Text.send(sender, "<prefix><red><white>" + Text.escape(args[2]) + "</white> n'est pas dans la whitelist.");
                }
            }
            default -> {
                List<Whitelist.Entry> entries = plugin.data().whitelist().entries();
                if (entries.isEmpty()) {
                    Text.send(sender, "<prefix><gray>La whitelist est vide.");
                    return;
                }
                List<String> names = entries.stream().map(e -> Text.escape(e.name())).toList();
                Text.send(sender, "<prefix><gray>Whitelist (" + entries.size() + ") : <white>" + String.join("<gray>, </gray>", names));
            }
        }
    }

    private void restart(CommandSender sender, String label, String[] args) {
        if (args.length < 2) {
            Text.send(sender, "<prefix><red>Usage : " + Text.escape("/" + label + " restart <temps>")
                    + " <gray>(ex : 10s, 5m, 1h30)</gray> ou /" + label + " restart cancel");
            return;
        }
        String input = String.join("", Arrays.copyOfRange(args, 1, args.length));
        if (input.equalsIgnoreCase("cancel") || input.equalsIgnoreCase("annuler") || input.equalsIgnoreCase("stop")) {
            if (!plugin.restart().cancel()) {
                Text.send(sender, "<prefix><gray>Aucun redémarrage n'est prévu.");
            }
            return;
        }
        long seconds = Durations.parse(input);
        if (seconds <= 0 || seconds > MAX_RESTART_SECONDS) {
            Text.send(sender, "<prefix><red>Temps invalide : <white>" + Text.escape(input) + "</white>. <gray>Exemples : 10s, 5m, 1h30, 2h</gray>");
            return;
        }
        if (plugin.restart().isScheduled()) {
            Text.send(sender, "<prefix><gray>Le redémarrage précédent est remplacé.");
        }
        plugin.restart().schedule(seconds, sender);
        Text.send(sender, "<prefix><gray>Redémarrage dans <gold>" + Durations.formatLong(seconds) + "</gold>. "
                + "<click:run_command:'/" + label + " restart cancel'><hover:show_text:'<gray>Annuler le redémarrage'><red>[Annuler]</red></hover></click>");
    }

    private void reload(CommandSender sender) {
        plugin.reloadAll();
        Text.send(sender, "<prefix><green>Configuration rechargée.</green> <gray>Recherche d'une mise à jour sur GitHub...");
        plugin.updater().checkAndDownload().thenAccept(result -> Bukkit.getScheduler().runTask(plugin, () -> {
            switch (result.status()) {
                case UP_TO_DATE -> Text.send(sender, "<prefix><green>Tu as déjà la dernière version <white>(v" + plugin.updater().currentVersion() + ")</white>.");
                case DOWNLOADED, ALREADY_DOWNLOADED -> Text.send(sender, "<prefix><green>XSMP <white>v" + result.latest()
                        + "</white> est téléchargée !</green> <gray>Relance le serveur pour l'installer :</gray><newline>" + Updater.RESTART_BUTTONS);
                case DISABLED -> Text.send(sender, "<prefix><gray>Mises à jour désactivées (updater.enabled dans config.yml).");
                case ERROR -> Text.send(sender, "<prefix><red>Impossible de vérifier les mises à jour : " + Text.escape(result.message()));
                default -> {
                }
            }
        }));
    }

    private void version(CommandSender sender) {
        Text.send(sender, "<prefix><gray>Version installée : <white>v" + plugin.updater().currentVersion() + "</white>. Vérification...");
        plugin.updater().check(false).thenAccept(result -> Bukkit.getScheduler().runTask(plugin, () -> {
            switch (result.status()) {
                case UP_TO_DATE -> Text.send(sender, "<prefix><green>C'est la dernière version.");
                case UPDATE_AVAILABLE -> Text.send(sender, "<prefix><yellow>Nouvelle version <white>v" + result.latest() + "</white> disponible ! "
                        + "<click:run_command:'/xsmp reload'><hover:show_text:'<gray>Télécharger'><gold>[Télécharger]</gold></hover></click>");
                case DOWNLOADED, ALREADY_DOWNLOADED -> Text.send(sender, "<prefix><green>v" + result.latest()
                        + " est déjà téléchargée, elle sera installée au redémarrage.</green> " + Updater.RESTART_BUTTONS);
                case DISABLED -> Text.send(sender, "<prefix><gray>Mises à jour désactivées.");
                case ERROR -> Text.send(sender, "<prefix><red>Vérification impossible : " + Text.escape(result.message()));
            }
        }));
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            return filter(List.of("status", "auto", "open", "close", "whitelist", "restart", "reload", "version", "help"), args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if ((sub.equals("whitelist") || sub.equals("wl")) && args.length == 2) {
            return filter(List.of("add", "remove", "list"), args[1]);
        }
        if ((sub.equals("whitelist") || sub.equals("wl")) && args.length >= 3) {
            String action = args[1].toLowerCase(Locale.ROOT);
            List<String> names = new ArrayList<>();
            if (action.equals("remove") || action.equals("retirer")) {
                plugin.data().whitelist().entries().forEach(e -> names.add(e.name()));
            } else {
                Bukkit.getOnlinePlayers().forEach(p -> {
                    if (!plugin.data().whitelist().containsName(p.getName())) {
                        names.add(p.getName());
                    }
                });
            }
            return filter(names, args[args.length - 1]);
        }
        if (sub.equals("restart") && args.length == 2) {
            return filter(List.of("10s", "30s", "1m", "5m", "10m", "30m", "1h", "cancel"), args[1]);
        }
        return List.of();
    }

    static List<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(p)).toList();
    }
}
