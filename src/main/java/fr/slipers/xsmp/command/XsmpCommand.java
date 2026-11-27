package fr.slipers.xsmp.command;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.access.AccessManager;
import fr.slipers.xsmp.data.Whitelist;
import fr.slipers.xsmp.feature.DeathTracker;
import fr.slipers.xsmp.gui.CommandsMenu;
import fr.slipers.xsmp.gui.DeathsMenu;
import fr.slipers.xsmp.gui.MainMenu;
import fr.slipers.xsmp.gui.WhitelistMenu;
import fr.slipers.xsmp.pack.ResourcePackManager;
import fr.slipers.xsmp.rank.Rank;
import fr.slipers.xsmp.rank.RankManager;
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
import java.util.UUID;

/**
 * /xsmp (alias /xmp) : GUI, état, whitelist, restart, reload / mise à jour.
 */
public final class XsmpCommand implements TabExecutor {

    private static final long MAX_RESTART_SECONDS = 24 * 3600;

    private final XSMPPlugin plugin;

    public XsmpCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private static final List<String> ADMIN_SUBCOMMANDS = List.of("status", "auto", "open", "close", "whitelist", "restart", "reload",
            "version", "rang", "rangs", "morts", "commandes", "pack");

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        boolean admin = sender.hasPermission(Perms.ADMIN);
        if (args.length == 0) {
            if (!admin) {
                playerHelp(sender, label);
            } else if (sender instanceof Player player) {
                new MainMenu(plugin, player).open();
            } else {
                help(sender, label);
            }
            return true;
        }
        // Commandes joueurs : /xsmp coords, /xsmp afk, /xsmp annonce...
        PlayerCommands.Entry entry = plugin.commands().find(args[0]);
        if (entry != null) {
            return plugin.commands().execute(entry, sender, command, entry.id(), Arrays.copyOfRange(args, 1, args.length));
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (!admin) {
            if (!sub.equals("help") && !sub.equals("aide")) {
                Text.send(sender, "<prefix><red>Commande inconnue : <white>" + Text.escape(args[0]) + "</white>.");
            }
            playerHelp(sender, label);
            return true;
        }
        switch (sub) {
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
            case "rang", "rank" -> rank(sender, label, args);
            case "rangs", "ranks" -> ranks(sender, label, args);
            case "pack" -> pack(sender);
            case "morts", "deaths", "minorant" -> deaths(sender, label, args);
            case "commandes", "commands", "cmds" -> {
                if (sender instanceof Player player) {
                    new CommandsMenu(plugin, player).open();
                } else {
                    for (PlayerCommands.Entry e : plugin.commands().entries()) {
                        Text.send(sender, (plugin.commands().isEnabled(e) ? "<green>✔ " : "<red>✖ ") + "/" + e.id() + " <dark_gray>— <gray>" + e.description());
                    }
                }
            }
            default -> help(sender, label);
        }
        return true;
    }

    private static boolean luckPerms(CommandSender sender) {
        if (Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) {
            return true;
        }
        Text.send(sender, "<prefix><red>LuckPerms n'est pas installé : ajoute-le dans plugins/ pour gérer les rangs.");
        return false;
    }

    private void rank(CommandSender sender, String label, String[] args) {
        if (args.length < 3) {
            Text.send(sender, "<prefix><red>Usage : " + Text.escape("/" + label + " rang <joueur> <majorant|maire|prepa>"));
            return;
        }
        Rank rank = Rank.byName(args[2]);
        if (rank == null) {
            Text.send(sender, "<prefix><red>Rang inconnu : <white>" + Text.escape(args[2]) + "</white> <gray>(majorant, maire, prepa)");
            return;
        }
        if (rank.automatic()) {
            Text.send(sender, "<prefix><gray>Le rang <#b87dff>Minorant</#b87dff> est automatique : il va au joueur qui a le plus de morts "
                    + Text.escape("(/" + label + " morts)") + ".");
            return;
        }
        if (!WhitelistMenu.NAME.matcher(args[1]).matches() || !luckPerms(sender)) {
            if (!WhitelistMenu.NAME.matcher(args[1]).matches()) {
                Text.send(sender, "<prefix><red>Pseudo invalide.");
            }
            return;
        }
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "lp user " + args[1] + " parent set " + rank.luckPermsGroup());
        Text.send(sender, "<prefix><green><white>" + Text.escape(args[1]) + "</white> est maintenant <" + rank.nameColor().asHexString() + ">"
                + rank.label() + "</" + rank.nameColor().asHexString() + ">.");
        Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.ranks().refreshAll(), 20L);
    }

    private void ranks(CommandSender sender, String label, String[] args) {
        if (args.length >= 2 && args[1].equalsIgnoreCase("setup")) {
            if (!luckPerms(sender)) {
                return;
            }
            for (String cmd : RankManager.luckPermsSetupCommands()) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
            }
            Text.send(sender, "<prefix><green>Groupes LuckPerms créés : <red>majorant</red> (toutes les permissions), "
                    + "<yellow>maire</yellow>, et <gray>default</gray> = Préparationnaire.");
            Text.send(sender, "<prefix><gray>Donne un rang avec " + Text.escape("/" + label + " rang <joueur> <rang>") + ".");
            Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.ranks().refreshAll(), 20L);
            return;
        }
        Text.send(sender, "<newline><prefix><gold><bold>Rangs</bold></gold> <gray>(attribués via les groupes LuckPerms)");
        for (Rank r : Rank.values()) {
            String hex = r.nameColor().asHexString();
            String how;
            if (r.automatic()) {
                UUID holder = plugin.deaths().minorant();
                how = "automatique : le joueur avec le plus de morts (" + (holder == null ? "personne" : Text.escape(DeathTracker.nameOf(holder))) + ")";
            } else {
                how = "groupe <white>" + r.luckPermsGroup() + "</white>" + (r == Rank.PREPARATIONNAIRE ? " (par défaut)" : ", permission " + r.permission());
            }
            Text.send(sender, "  <" + hex + "><bold>" + r.label() + "</bold></" + hex + "> <dark_gray>— " + how);
        }
        StringBuilder online = new StringBuilder();
        for (Player p : Bukkit.getOnlinePlayers()) {
            Rank r = plugin.ranks().displayRank(p);
            online.append("<").append(r.nameColor().asHexString()).append(">").append(p.getName()).append("</").append(r.nameColor().asHexString()).append("> ");
        }
        if (!online.isEmpty()) {
            Text.send(sender, "<gray>En ligne : " + online.toString().trim());
        }
        Text.send(sender, "<dark_gray>Première installation : <click:suggest_command:'/" + label + " rangs setup'><gold>/" + label
                + " rangs setup</gold></click> <dark_gray>(crée les groupes LuckPerms)");
    }

    private void pack(CommandSender sender) {
        ResourcePackManager pack = plugin.pack();
        if (!pack.isEnabled()) {
            Text.send(sender, "<prefix><gray>Pack de ressources désactivé (resource-pack.enabled dans config.yml).");
            return;
        }
        Text.send(sender, "<newline><prefix><gold><bold>Pack de ressources</bold></gold>");
        Text.send(sender, "<gray>  Taille : <white>" + pack.size() / 1024 + " Ko</white> · sha1 <white>" + pack.sha1().substring(0, 10) + "...");
        String where = switch (pack.hosting()) {
            case GITHUB -> "GitHub (repo public " + plugin.getConfig().getString("resource-pack.github-repository", "Slipers/XSMP-pack") + ")";
            case SERVEUR -> "serveur intégré (port " + plugin.getConfig().getInt("resource-pack.port", 25566) + ")";
            case URL -> "lien externe";
        };
        Text.send(sender, "<gray>  Hébergement : <white>" + Text.escape(where));
        if (!pack.status().isEmpty()) {
            Text.send(sender, "<gray>  État : " + (pack.problem() == null ? "<green>" : "<red>") + Text.escape(pack.status()));
        }
        if (sender instanceof Player player) {
            String url = pack.urlFor(player);
            Text.send(sender, "<gray>  Ton URL : <white>" + (url == null ? "<red>inconnue" : Text.escape(url)));
            pack.send(player);
            Text.send(sender, "<gray>  Pack renvoyé.");
        }
        if (pack.problem() != null && !pack.problem().equals(pack.status())) {
            Text.send(sender, "<red>  ⚠ " + Text.escape(pack.problem()));
        }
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
        line(sender, l, "rang <joueur> <rang>", "Donne un rang (majorant, maire, prepa)");
        line(sender, l, "rangs [setup]", "Liste les rangs / crée les groupes LuckPerms");
        line(sender, l, "pack", "État du pack de ressources (et te le renvoie)");
        line(sender, l, "morts [set|reset]", "Compteur de morts / tag Minorant (GUI)");
        line(sender, l, "commandes", "Active / désactive les commandes joueurs (GUI)");
        Text.send(sender, "<dark_gray>Commandes joueurs : " + Text.escape(l + " <commande>") + " ou en raccourci ("
                + String.join(", ", plugin.commands().entries().stream().map(e -> "/" + e.id()).toList()) + ")");
    }

    /** Aide pour les joueurs : leurs commandes disponibles. */
    private void playerHelp(CommandSender sender, String label) {
        Text.send(sender, "<newline><gradient:#ffb347:#ff5e62><bold>XSMP</bold></gradient> <dark_gray>— commandes disponibles");
        boolean any = false;
        for (PlayerCommands.Entry e : plugin.commands().entries()) {
            if (!plugin.commands().canUse(sender, e)) {
                continue;
            }
            any = true;
            String usage = e.usage().isEmpty() ? "" : " " + e.usage();
            Text.send(sender, "<click:suggest_command:'/" + e.id() + (usage.isEmpty() ? "" : " ") + "'><hover:show_text:'<gray>Aussi : "
                    + Text.escape("/" + label + " " + e.id()) + "'><gold>" + Text.escape("/" + e.id() + usage)
                    + "</gold></hover></click> <dark_gray>—</dark_gray> <gray>" + e.description());
        }
        if (!any) {
            Text.send(sender, "<gray>  Aucune commande disponible.");
        }
    }

    private void deaths(CommandSender sender, String label, String[] args) {
        DeathTracker deaths = plugin.deaths();
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "";
        switch (action) {
            case "set", "mettre" -> {
                if (args.length < 4) {
                    Text.send(sender, "<prefix><red>Usage : " + Text.escape("/" + label + " morts set <joueur> <nombre>"));
                    return;
                }
                UUID uuid = deaths.find(args[2]);
                if (uuid == null) {
                    Text.send(sender, "<prefix><red>Joueur inconnu : <white>" + Text.escape(args[2]) + "</white> (il doit s'être déjà connecté).");
                    return;
                }
                int value;
                try {
                    value = Integer.parseInt(args[3]);
                } catch (NumberFormatException e) {
                    value = -1;
                }
                if (value < 0 || value > DeathTracker.MAX_DEATHS) {
                    Text.send(sender, "<prefix><red>Nombre invalide : <white>" + Text.escape(args[3]));
                    return;
                }
                deaths.set(uuid, value, sender);
                Text.send(sender, "<prefix><gray><white>" + Text.escape(DeathTracker.nameOf(uuid)) + "</white> a maintenant <white>"
                        + DeathTracker.label(value) + "</white>.");
            }
            case "reset", "raz" -> {
                if (args.length >= 3) {
                    UUID uuid = deaths.find(args[2]);
                    if (uuid == null) {
                        Text.send(sender, "<prefix><red>Joueur inconnu : <white>" + Text.escape(args[2]));
                        return;
                    }
                    deaths.set(uuid, 0, sender);
                    Text.send(sender, "<prefix><gray>Morts de <white>" + Text.escape(DeathTracker.nameOf(uuid)) + "</white> remises à zéro.");
                } else {
                    deaths.resetAll(sender);
                    Text.send(sender, "<prefix><gray>Compteur de morts remis à zéro pour tout le monde.");
                }
            }
            default -> {
                if (sender instanceof Player player && action.isEmpty()) {
                    new DeathsMenu(plugin, player, 0).open();
                    return;
                }
                deaths.sendLeaderboard(sender);
                Text.send(sender, "<dark_gray>" + Text.escape("/" + label + " morts set <joueur> <nombre> | reset [joueur]"));
            }
        }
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
        boolean admin = sender.hasPermission(Perms.ADMIN);
        if (args.length == 1) {
            List<String> options = new ArrayList<>();
            for (PlayerCommands.Entry e : plugin.commands().entries()) {
                if (plugin.commands().canUse(sender, e)) {
                    options.add(e.id());
                }
            }
            if (admin) {
                options.addAll(ADMIN_SUBCOMMANDS);
            }
            options.add("help");
            return filter(options, args[0]);
        }
        PlayerCommands.Entry entry = plugin.commands().find(args[0]);
        if (entry != null) {
            return plugin.commands().complete(entry, sender, command, entry.id(), Arrays.copyOfRange(args, 1, args.length));
        }
        if (!admin) {
            return List.of();
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if ((sub.equals("morts") || sub.equals("deaths") || sub.equals("minorant")) && args.length == 2) {
            return filter(List.of("set", "reset"), args[1]);
        }
        if ((sub.equals("morts") || sub.equals("deaths") || sub.equals("minorant")) && args.length == 3) {
            return filter(plugin.deaths().everyone().stream().map(DeathTracker.Row::name).toList(), args[2]);
        }
        if ((sub.equals("rang") || sub.equals("rank")) && args.length == 2) {
            return filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[1]);
        }
        if ((sub.equals("rang") || sub.equals("rank")) && args.length == 3) {
            return filter(List.of("majorant", "maire", "prepa"), args[2]);
        }
        if ((sub.equals("rangs") || sub.equals("ranks")) && args.length == 2) {
            return filter(List.of("setup"), args[1]);
        }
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
