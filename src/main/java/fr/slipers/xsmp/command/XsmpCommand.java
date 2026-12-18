package fr.slipers.xsmp.command;

import fr.slipers.xsmp.claim.Altar;
import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.access.AccessManager;
import fr.slipers.xsmp.data.Whitelist;
import fr.slipers.xsmp.feature.DeathChest;
import fr.slipers.xsmp.feature.DeathChests;
import fr.slipers.xsmp.feature.DeathTracker;
import fr.slipers.xsmp.feature.MobCaps;
import fr.slipers.xsmp.feature.TopLuck;
import fr.slipers.xsmp.gui.CommandsMenu;
import fr.slipers.xsmp.gui.DeathChestMenu;
import fr.slipers.xsmp.gui.DeathsMenu;
import fr.slipers.xsmp.gui.MainMenu;
import fr.slipers.xsmp.gui.MobsMenu;
import fr.slipers.xsmp.gui.TopLuckMenu;
import fr.slipers.xsmp.gui.WhitelistMenu;
import fr.slipers.xsmp.pack.ResourcePackManager;
import fr.slipers.xsmp.rank.Rank;
import fr.slipers.xsmp.rank.RankManager;
import fr.slipers.xsmp.schedule.AccessMode;
import fr.slipers.xsmp.schedule.OpenWindow;
import fr.slipers.xsmp.update.Updater;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Locations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.World;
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

    private static final List<String> ADMIN_SUBCOMMANDS = List.of("status", "auto", "open", "close", "vacances", "whitelist", "restart", "reload",
            "version", "rang", "rangs", "morts", "commandes", "pack", "topluck", "mobs", "chunks", "optimiser", "coffres", "candidatures", "pickup", "web", "claims", "rituel");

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
            case "vacances", "holidays" -> holidays(sender, label, args);
            case "whitelist", "wl" -> whitelist(sender, label, args);
            case "restart", "redemarrer", "reboot" -> restart(sender, label, args);
            case "reload", "update", "maj" -> reload(sender);
            case "version", "ver" -> version(sender);
            case "rang", "rank" -> rank(sender, label, args);
            case "rangs", "ranks" -> ranks(sender, label, args);
            case "pack" -> pack(sender);
            case "topluck", "luck", "xray" -> topLuck(sender, label, args);
            case "mobs", "mob", "spawn" -> mobs(sender, label, args);
            case "chunks", "chunk", "entites", "entités" -> chunks(sender, label, args);
            case "optimiser", "optimise", "optimize", "tuning" -> tuning(sender, label, args);
            case "coffres", "coffre", "deathchests", "tombes" -> deathChests(sender);
            case "morts", "deaths", "minorant" -> deaths(sender, label, args);
            case "candidatures", "candidature", "cands", "applications" ->
                    new ApplicationCommand(plugin).admin(sender, Arrays.copyOfRange(args, 1, args.length));
            case "pickup", "ramassage", "ramasser" -> pickup(sender, label, args);
            case "claims", "claim", "territoires" -> claims(sender, label, args);
            case "rituel", "ritual", "autel" -> ritual(sender, label, args);
            case "web", "editeur", "éditeur", "editor" -> plugin.webEditor().command(sender, label, args);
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
            Text.send(sender, "<prefix><red>Usage : " + Text.escape("/" + label + " rang <joueur> <admin|matheux|modo|prepa>"));
            return;
        }
        Rank rank = Rank.byName(args[2]);
        if (rank == null) {
            Text.send(sender, "<prefix><red>Rang inconnu : <white>" + Text.escape(args[2]) + "</white> <gray>(admin, matheux, modo, prepa)");
            return;
        }
        if (rank == Rank.MINORANT) {
            Text.send(sender, "<prefix><gray>Le rang <#b87dff>Minorant</#b87dff> est automatique : il va au joueur qui a le plus de morts "
                    + Text.escape("(/" + label + " morts)") + ".");
            return;
        }
        if (rank == Rank.VOID) {
            Text.send(sender, "<prefix><gray>Le rang <#8f8fb3>Void</#8f8fb3> est automatique : c'est celui des candidats en salle d'attente.");
            return;
        }
        if (!WhitelistMenu.NAME.matcher(args[1]).matches() || !luckPerms(sender)) {
            if (!WhitelistMenu.NAME.matcher(args[1]).matches()) {
                Text.send(sender, "<prefix><red>Pseudo invalide.");
            }
            return;
        }
        // Crée le groupe s'il manque (ex : rang MVP ajouté après le premier setup)
        for (String cmd : RankManager.groupSetupCommands(rank)) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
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
            Text.send(sender, "<prefix><green>Groupes LuckPerms créés : <red>admin</red> (toutes les permissions), "
                    + "<gold>matheux</gold>, <aqua>modo</aqua>, et <gray>default</gray> = Prépa.");
            Text.send(sender, "<prefix><gray>Donne un rang avec " + Text.escape("/" + label + " rang <joueur> <rang>") + ".");
            Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.ranks().refreshAll(), 20L);
            return;
        }
        if (args.length >= 2 && args[1].equalsIgnoreCase("migrer")) {
            if (!luckPerms(sender)) {
                return;
            }
            if (args.length < 3 || !args[2].equalsIgnoreCase("confirmer")) {
                Text.send(sender, "<prefix><gold>Passage aux nouveaux rangs</gold> <gray>(LuckPerms) :");
                Text.send(sender, "<gray> • le groupe <red>majorant</red> devient <gold>matheux</gold> et <white>perd le *</white> (juste le tag) ;");
                Text.send(sender, "<gray> • les groupes <yellow>maire</yellow> et <aqua>mvp</aqua> sont supprimés (leurs joueurs repassent Prépa) ;");
                Text.send(sender, "<gray> • les groupes <red>admin</red> (avec le *) et <aqua>modo</aqua> sont créés"
                        + (sender instanceof Player ? ", et <white>tu es mis dans admin</white> pour garder tes droits." : "."));
                Text.send(sender, "<prefix><click:run_command:'/" + label + " rangs migrer confirmer'><green><bold>[Confirmer la migration]</bold></green></click>");
                return;
            }
            for (String cmd : RankManager.migrationCommands(sender instanceof Player p ? p.getName() : null)) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
            }
            Text.send(sender, "<prefix><green>Rangs migrés : majorant → matheux (sans *), maire et mvp supprimés, admin et modo créés.");
            Text.send(sender, "<prefix><gray>Mets les admins et les modos dans leur groupe avec " + Text.escape("/" + label + " rang <joueur> <admin|modo>") + ".");
            Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.ranks().refreshAll(), 20L);
            return;
        }
        Text.send(sender, "<newline><prefix><gold><bold>Rangs</bold></gold> <gray>(attribués via les groupes LuckPerms)");
        for (Rank r : Rank.values()) {
            String hex = r.nameColor().asHexString();
            String how;
            if (r == Rank.VOID) {
                how = "automatique : les candidats en salle d'attente";
            } else if (r.automatic()) {
                UUID holder = plugin.deaths().minorant();
                how = "automatique : le joueur avec le plus de morts (" + (holder == null ? "personne" : Text.escape(DeathTracker.nameOf(holder))) + ")";
            } else {
                how = "groupe <white>" + r.luckPermsGroup() + "</white>" + (r.isDefault() ? " (par défaut)" : ", permission " + r.permission())
                        + (r == Rank.ADMIN ? " <dark_gray>(et les ops)" : "");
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
                + " rangs setup</gold></click> <dark_gray>(crée les groupes LuckPerms) • anciens rangs (majorant, maire, mvp) : "
                + "<click:suggest_command:'/" + label + " rangs migrer'><gold>/" + label + " rangs migrer</gold></click>");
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

    /** /xsmp topluck [joueur] [tp|inv|ec] */
    private void topLuck(CommandSender sender, String label, String[] args) {
        TopLuck luck = plugin.topLuck();
        if (args.length < 2) {
            if (sender instanceof Player player) {
                new TopLuckMenu(plugin, player).open();
                return;
            }
            List<TopLuck.Stats> all = new ArrayList<>(luck.all());
            all.sort(java.util.Comparator.comparingDouble((TopLuck.Stats s) -> luck.score(s)).reversed());
            Text.send(sender, "<newline><prefix><#ff7a59><bold>TopLuck</bold> <gray>(score de chance aux minerais rares)");
            for (int i = 0; i < all.size() && i < 10; i++) {
                TopLuck.Stats s = all.get(i);
                Text.send(sender, "  <gray>" + (i + 1) + ". <white>" + s.name() + "</white> <dark_gray>— " + luck.verdict(s)
                        + (luck.judged(s) ? " <dark_gray>(" + Math.round(luck.score(s)) + "/100)" : ""));
            }
            return;
        }
        String name = args[1];
        TopLuck.Stats stats = null;
        for (TopLuck.Stats s : luck.all()) {
            if (s.name().equalsIgnoreCase(name)) {
                stats = s;
                break;
            }
        }
        if (stats == null) {
            Text.send(sender, "<prefix><red>Aucune statistique de minage pour <white>" + Text.escape(name) + "</white>.");
            return;
        }
        Player target = Bukkit.getPlayer(stats.uuid());
        if (args.length >= 3) {
            if (!(sender instanceof Player viewer)) {
                Text.send(sender, "<prefix><red>Réservé aux joueurs.");
                return;
            }
            if (target == null) {
                Text.send(sender, "<prefix><red>" + stats.name() + " n'est pas connecté.");
                return;
            }
            switch (args[2].toLowerCase(Locale.ROOT)) {
                case "tp" -> viewer.teleport(target);
                case "inv", "inventaire" -> plugin.inventories().open(viewer, target, fr.slipers.xsmp.inventory.InventoryBackups.Kind.INVENTORY);
                case "ec", "enderchest" -> plugin.inventories().open(viewer, target, fr.slipers.xsmp.inventory.InventoryBackups.Kind.ENDER);
                default -> Text.send(sender, "<prefix><red>Action inconnue : tp, inv ou ec.");
            }
            return;
        }
        String n = stats.name();
        double score = luck.score(stats);
        Text.send(sender, "<newline><prefix><#ff7a59><bold>TopLuck · " + n + "</bold></#ff7a59> " + (stats.online() ? "<green>● en ligne" : "<gray>● hors ligne"));
        Text.send(sender, "  <gray>Score de chance : " + (luck.judged(stats)
                ? "<" + TopLuck.scoreColor(score) + "><bold>" + Math.round(score) + "/100</bold> " : "") + luck.verdict(stats));
        String reason = score >= 25 ? luck.reason(stats) : null;
        if (reason != null) {
            Text.send(sender, "  <dark_gray>» <gray>" + Text.escape(reason));
        }
        TopLuck.Tracking tracking = luck.tracking(stats.uuid());
        if (tracking == null) {
            Text.send(sender, "  <white>Suivi en direct : <dark_gray>rien miné depuis l'installation.");
        } else {
            Text.send(sender, "  <white>Suivi en direct</white> <dark_gray>(" + TopLuck.ago(tracking.since()).replace("il y a", "depuis")
                    + ") · <white>" + tracking.total().overworld() + "</white> blocs minés · Nether : <white>" + tracking.total().nether() + "</white>");
            for (TopLuck.Ore ore : TopLuck.Ore.values()) {
                if (ore.rare()) {
                    TopLuck.Counts c = tracking.total();
                    TopLuck.Counts r = tracking.recent();
                    boolean hot = luck.trackedScore(stats.uuid(), ore) >= 50;
                    Text.send(sender, "  <" + ore.color() + ">" + ore.label() + "</" + ore.color() + "> <dark_gray>: "
                            + (hot ? "<#ff7a59><bold>" : "<white>") + c.hidden(ore) + " cachés" + (hot ? "</bold> ⚠</#ff7a59>" : "</white>")
                            + " <gray>· " + c.visible(ore) + " visibles <dark_gray>(" + TopLuck.RECENT_DAYS + " derniers jours : "
                            + r.hidden(ore) + " cachés pour " + r.base(ore) + " blocs)");
                }
            }
        }
        Text.send(sender, "  <white>Statistiques Minecraft</white> <dark_gray>· monde normal : <white>" + stats.overworld()
                + "</white> blocs, <white>" + stats.overworldOres() + "</white> minerais · Nether : <white>" + stats.nether() + "</white> blocs");
        for (TopLuck.Ore ore : TopLuck.Ore.values()) {
            String c = ore.color();
            String detail = stats.base(ore) == 0 || stats.count(ore) == 0 ? "" : "(" + TopLuck.percent(stats.percent(ore)) + " des blocs"
                    + (ore.rare() && !ore.nether() ? ", " + TopLuck.percent(stats.share(ore)) + " des minerais" : "") + ")";
            Text.send(sender, "  <" + c + ">" + ore.label() + "</" + c + "> <dark_gray>: <white>" + stats.count(ore) + "</white> <gray>" + detail
                    + (ore.rare() && luck.historyScore(stats, ore) >= 25 ? " <#ffd23f>⚠ beaucoup plus que les autres minerais" : ""));
        }
        List<TopLuck.Find> finds = luck.finds(stats.uuid());
        if (!finds.isEmpty()) {
            Text.send(sender, "  <gray>Derniers filons :");
            for (TopLuck.Find f : finds.subList(0, Math.min(8, finds.size()))) {
                World world = Bukkit.getWorld(f.world());
                String coords = f.x() + " " + f.y() + " " + f.z();
                String tp = world == null ? "" : " <click:run_command:'/execute in " + world.getKey() + " run tp @s " + coords
                        + "'><hover:show_text:'<gray>Aller voir'><aqua>[TP]</aqua></hover></click>";
                Text.send(sender, "   <dark_gray>• <" + f.ore().color() + ">" + f.count() + "× " + f.ore().single() + "</" + f.ore().color()
                        + ">" + f.exposureTag() + " <gray>en <white>" + coords + "</white> <dark_gray>(" + Text.escape(f.world()) + ", " + TopLuck.ago(f.time()) + ")</dark_gray>" + tp);
            }
        }
        if (target != null) {
            String base = "/" + label + " topluck " + n;
            Text.send(sender, "  <click:run_command:'" + base + " tp'><hover:show_text:'<gray>Se téléporter à " + n + "'><aqua>[TP]</aqua></hover></click> "
                    + "<click:run_command:'" + base + " inv'><hover:show_text:'<gray>Voir son inventaire'><gold>[Inventaire]</gold></hover></click> "
                    + "<click:run_command:'" + base + " ec'><hover:show_text:'<gray>Voir son coffre de l\\'Ender'><light_purple>[Ender chest]</light_purple></hover></click> "
                    + "<click:run_command:'/sus " + n + "'><hover:show_text:'<gray>Lancer un test de suspicion (/sus)'><yellow>[Tester]</yellow></hover></click>");
        }
    }

    private void deathChests(CommandSender sender) {
        if (sender instanceof Player player) {
            new DeathChestMenu(plugin, player, 0).open();
            return;
        }
        DeathChests chests = plugin.deathChests();
        List<DeathChest> all = chests.all();
        Text.send(sender, "<prefix><gray>Coffres de mort " + (chests.enabled() ? "<green>activés</green>" : "<red>désactivés</red>")
                + " <dark_gray>(zone " + chests.radiusChunks() + " chunks, délai " + chests.graceMinutes() + " min, 1 objet perdu / "
                + chests.lossIntervalMinutes() + " min) <gray>: " + all.size() + " en attente.");
        for (DeathChest chest : all) {
            World world = Bukkit.getWorld(chest.pos().world());
            Text.send(sender, "<dark_gray>  » <white>" + Text.escape(chest.ownerName()) + " <gray>" + Locations.dimension(world) + " "
                    + chest.pos().x() + " " + chest.pos().y() + " " + chest.pos().z() + " <dark_gray>— " + chests.state(chest)
                    + " <dark_gray>(" + chest.itemCount() + " objet(s), " + chest.lost() + " perdu(s))");
        }
    }

    private void mobs(CommandSender sender, String label, String[] args) {
        MobCaps mobs = plugin.mobs();
        if (args.length == 1 && sender instanceof Player player) {
            new MobsMenu(plugin, player).open();
            return;
        }
        if (args.length >= 2 && (args[1].equalsIgnoreCase("reset") || args[1].equalsIgnoreCase("normal"))) {
            mobs.setPercent(MobCaps.Kind.PASSIVE, 100);
            mobs.setPercent(MobCaps.Kind.HOSTILE, 100);
            Text.send(sender, "<prefix><gray>Apparition des mobs remise à la normale <dark_gray>(100 %)</dark_gray>.");
            return;
        }
        if (args.length >= 2 && (args[1].equalsIgnoreCase("xp") || args[1].equalsIgnoreCase("elevage") || args[1].equalsIgnoreCase("élevage"))) {
            if (args.length < 3) {
                Text.send(sender, "<prefix><gray>XP de l'élevage : <white>" + mobs.breedingXpPercent() + " %</white> du normal. <dark_gray>"
                        + Text.escape("/" + label + " mobs xp <pourcentage>") + " pour changer.");
                return;
            }
            Integer wanted = MobCaps.parsePercent(args[2], mobs.breedingXpPercent());
            if (wanted == null) {
                Text.send(sender, "<prefix><red>Pourcentage invalide : <white>" + Text.escape(args[2]) + "</white> <gray>(ex : 300, +50, reset)");
                return;
            }
            int value = mobs.setBreedingXpPercent(wanted);
            Text.send(sender, "<prefix><gray>XP de l'élevage : <white>" + value + " %</white> du normal <dark_gray>(" + MobCaps.scaledXp(1, value)
                    + " à " + MobCaps.scaledXp(7, value) + " points par petit)</dark_gray>.");
            return;
        }
        if (args.length >= 2) {
            MobCaps.Kind kind = MobCaps.Kind.parse(args[1]);
            if (kind == null) {
                Text.send(sender, "<prefix><red>Usage : " + Text.escape("/" + label + " mobs <passifs|agressifs> <pourcentage>") + " <gray>(ex : 150, +10, reset)");
                return;
            }
            if (args.length >= 3) {
                Integer wanted = MobCaps.parsePercent(args[2], mobs.percent(kind));
                if (wanted == null) {
                    Text.send(sender, "<prefix><red>Pourcentage invalide : <white>" + Text.escape(args[2]) + "</white> <gray>(ex : 150, 50%, +10, -20, reset)");
                    return;
                }
                int value = mobs.setPercent(kind, wanted);
                Text.send(sender, "<prefix><gray>" + kind.label() + " : " + MobCaps.coloredPercent(value)
                        + (value != wanted ? " <dark_gray>(entre " + MobCaps.MIN + " et " + MobCaps.MAX + " %)" : "") + "<gray>.");
                return;
            }
        }
        Text.send(sender, "<prefix><gray>Apparition des mobs <dark_gray>(en % du normal)</dark_gray> :");
        for (MobCaps.Kind kind : MobCaps.Kind.values()) {
            Text.send(sender, "<dark_gray>  » <gray>" + kind.label() + " : " + MobCaps.coloredPercent(mobs.percent(kind))
                    + " <dark_gray>— limite " + mobs.limit(kind) + " (normal " + mobs.normalLimit(kind) + "), " + mobs.loaded(kind) + " chargés");
        }
        Text.send(sender, "<dark_gray>  » <gray>XP de l'élevage : <white>" + mobs.breedingXpPercent() + " %");
        Text.send(sender, "<dark_gray>  " + Text.escape("/" + label + " mobs <passifs|agressifs|xp> <%>") + " pour changer.");
    }

    /** /xsmp chunks [limite <n>] : limite de mobs par chunk et chunks les plus peuplés. */
    private void chunks(CommandSender sender, String label, String[] args) {
        var cl = plugin.chunkLimit();
        if (args.length == 1 && sender instanceof Player player) {
            new fr.slipers.xsmp.gui.ChunkLimitMenu(plugin, player).open();
            return;
        }
        if (args.length >= 2 && (args[1].equalsIgnoreCase("limite") || args[1].equalsIgnoreCase("limit") || args[1].equalsIgnoreCase("max"))) {
            if (args.length < 3) {
                Text.send(sender, "<prefix><red>Usage : " + Text.escape("/" + label + " chunks limite <nombre>") + " <gray>(0 = pas de limite)");
                return;
            }
            int wanted;
            try {
                wanted = Integer.parseInt(args[2].trim());
            } catch (NumberFormatException e) {
                Text.send(sender, "<prefix><red>Nombre invalide : <white>" + Text.escape(args[2]));
                return;
            }
            int value = cl.setLimit(wanted);
            Text.send(sender, "<prefix><gray>Mobs par chunk : " + (value == 0 ? "<red>pas de limite" : "<white>" + value + " au plus") + "<gray>.");
            return;
        }
        if (args.length >= 2 && (args[1].equalsIgnoreCase("nettoyer") || args[1].equalsIgnoreCase("retirer") || args[1].equalsIgnoreCase("clean"))) {
            if (!cl.enabled()) {
                Text.send(sender, "<prefix><red>Pas de limite réglée : " + Text.escape("/" + label + " chunks limite <n>") + " d'abord.");
                return;
            }
            int n = cl.trimAll();
            Text.send(sender, "<prefix><gray>" + (n == 0 ? "Aucun mob en trop à retirer." : "<white>" + n + "</white> mob(s) en trop retiré(s)."));
            return;
        }
        int limit = cl.limit();
        Text.send(sender, "<prefix><gray>Limite de mobs par chunk : " + (limit == 0 ? "<red>aucune" : "<white>" + limit)
                + " <dark_gray>(" + cl.blocked() + " apparitions refusées, " + cl.removed() + " mobs en trop retirés"
                + (cl.removeExcess() ? ", délai " + cl.graceSeconds() + " s" : ", retrait coupé") + ")");
        for (var c : fr.slipers.xsmp.feature.ChunkLimit.crowded(7)) {
            Text.send(sender, "<dark_gray>  » <white>" + c.mobs() + " mobs <dark_gray>— <gray>" + Text.escape(c.world()) + " " + (c.chunkX() << 4) + " / " + (c.chunkZ() << 4)
                    + " <dark_gray>(surtout " + c.mainCount() + " × " + c.main().getKey().getKey() + ")");
        }
        Text.send(sender, "<dark_gray>  " + Text.escape("/" + label + " chunks limite <n>") + " pour changer (0 = pas de limite).");
    }

    /** /xsmp optimiser [appliquer|annuler] : réglages optimisés du serveur (Paper, Spigot, server.properties). */
    private void tuning(CommandSender sender, String label, String[] args) {
        var tuning = plugin.tuning();
        String sub = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (sub.isEmpty() && sender instanceof Player player) {
            new fr.slipers.xsmp.gui.TuningMenu(plugin, player).open();
            return;
        }
        if (sub.equals("pregen") || sub.equals("pregeneration") || sub.equals("generation") || fr.slipers.xsmp.feature.Pregenerator.parseRadius(sub) > 0) {
            pregen(sender, label, args);
            return;
        }
        if (sub.equals("appliquer") || sub.equals("apply") || sub.equals("tout")) {
            List<String> errors = tuning.applyAll();
            errors.forEach(e -> Text.send(sender, "<prefix><red>" + Text.escape(e)));
            Text.send(sender, "<prefix><gray>Réglages optimisés en place : <white>" + tuning.appliedCount() + " / " + fr.slipers.xsmp.feature.ServerTuning.TWEAKS.size()
                    + "</white>." + (tuning.anyPending() ? " <gold>Ils prennent effet au prochain redémarrage." : ""));
            return;
        }
        if (sub.equals("annuler") || sub.equals("revert") || sub.equals("retirer")) {
            List<String> errors = tuning.revertAll();
            errors.forEach(e -> Text.send(sender, "<prefix><red>" + Text.escape(e)));
            Text.send(sender, "<prefix><gray>Valeurs d'origine remises." + (tuning.anyPending() ? " <gold>Effet au prochain redémarrage." : ""));
            return;
        }
        Text.send(sender, "<prefix><gray>Réglages optimisés <dark_gray>(" + tuning.appliedCount() + " / " + fr.slipers.xsmp.feature.ServerTuning.TWEAKS.size() + " en place)</dark_gray> :");
        for (var t : fr.slipers.xsmp.feature.ServerTuning.TWEAKS) {
            var state = tuning.state(t);
            String mark = switch (state) {
                case APPLIED -> "<green>✔ ";
                case ALREADY -> "<green>✔ <dark_gray>(déjà) ";
                case MISSING -> "<dark_gray>✖ (introuvable) ";
                case TODO -> "<red>✖ ";
            };
            StringBuilder values = new StringBuilder();
            var current = tuning.current(t);
            for (var e : t.values().entrySet()) {
                values.append(values.isEmpty() ? "" : ", ").append(e.getKey().substring(e.getKey().lastIndexOf('.') + 1)).append(' ')
                        .append(fr.slipers.xsmp.feature.ServerTuning.show(current.get(e.getKey()))).append(" → ")
                        .append(fr.slipers.xsmp.feature.ServerTuning.show(e.getValue()));
            }
            Text.send(sender, "<dark_gray>  » " + mark + "<white>" + Text.escape(t.label()) + (tuning.pendingRestart(t) ? " <gold>⏳" : "")
                    + " <dark_gray>— " + Text.escape(values.toString()));
        }
        Text.send(sender, "<dark_gray>  " + Text.escape("/" + label + " optimiser appliquer|annuler") + " · " + Text.escape("/" + label + " optimiser <rayon> [monde]") + " : pré-génération");
    }

    /** /xsmp optimiser &lt;rayon&gt; [monde] · /xsmp optimiser pregen [pause|reprendre|stop|barre] : pré-génération des chunks. */
    private void pregen(CommandSender sender, String label, String[] args) {
        var pregen = plugin.pregen();
        String first = args[1].toLowerCase(Locale.ROOT);
        int radius = fr.slipers.xsmp.feature.Pregenerator.parseRadius(first);
        if (radius > 0) {
            World world = args.length > 2 ? Bukkit.getWorld(args[2]) : sender instanceof Player p ? p.getWorld() : Bukkit.getWorlds().getFirst();
            if (world == null) {
                Text.send(sender, "<prefix><red>Monde inconnu : <white>" + Text.escape(args[2]));
                return;
            }
            String error = pregen.begin(world, radius);
            if (error != null) {
                Text.send(sender, "<prefix><red>" + Text.escape(error));
                return;
            }
            Text.send(sender, "<prefix><green>Pré-génération lancée</green> <gray>: " + Text.escape(pregen.describe()) + ".");
            Text.send(sender, "<dark_gray>  Suivi : la barre en haut de l'écran (admins), " + Text.escape("/" + label + " optimiser pregen") + " ou le menu Réglages optimisés.");
            return;
        }
        String action = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
        switch (action) {
            case "pause" -> Text.send(sender, pregen.pause() ? "<prefix><gold>Pré-génération en pause.</gold> <gray>La progression est gardée."
                    : "<prefix><gray>Rien à mettre en pause.");
            case "reprendre", "continue", "resume" -> Text.send(sender, pregen.resume() ? "<prefix><green>Pré-génération reprise."
                    : "<prefix><gray>Aucune pré-génération en pause.");
            case "stop", "arreter", "arrêter", "annuler" -> Text.send(sender, pregen.cancel() ? "<prefix><gray>Pré-génération arrêtée (les chunks déjà créés restent)."
                    : "<prefix><gray>Aucune pré-génération en cours.");
            case "barre", "bar" -> {
                if (sender instanceof Player player) {
                    Text.send(sender, pregen.toggleBar(player) ? "<prefix><gray>Barre de pré-génération affichée." : "<prefix><gray>Barre de pré-génération cachée.");
                }
            }
            default -> {
                Text.send(sender, "<prefix><gray>Pré-génération des chunks :");
                pregen.statusLines().forEach(line -> Text.send(sender, "<dark_gray>  » " + line));
                Text.send(sender, "<dark_gray>  " + Text.escape("/" + label + " optimiser <rayon> [monde]") + " · "
                        + Text.escape("/" + label + " optimiser pregen pause|reprendre|stop|barre"));
            }
        }
    }

    /** /xsmp pickup [on|off] : l'admin ramasse ou non les objets au sol (sans argument : inverse). */
    /** /xsmp claims [demandes | voir <demande> | discussion <demande> | montrer <demande> | credits <faction|joueur> <nombre|+n|-n>]. */
    private void claims(CommandSender sender, String label, String[] args) {
        String sub = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        switch (sub) {
            case "voir", "view" -> {
                if (!(sender instanceof Player p)) {
                    var r = args.length < 3 ? null : plugin.claims().request(args[2]);
                    Text.send(sender, r == null ? "<prefix><gray>Cette demande n'existe plus."
                            : "<prefix><gray>Demande " + Text.escape(r.id()) + " : <white>" + Text.escape(r.place()) + " <gray>par <white>"
                            + Text.escape(r.byName()) + " <gray>(à valider en jeu : /" + label + " claims)");
                } else if (args.length < 3 || plugin.claims().request(args[2]) == null) {
                    Text.send(sender, "<prefix><gray>Cette demande n'existe plus.");
                    new fr.slipers.xsmp.gui.ClaimsAdminMenu(plugin, p).open();
                } else {
                    new fr.slipers.xsmp.gui.ClaimsAdminMenu.RequestScreen(plugin, p, plugin.claims().request(args[2]).id()).open();
                }
            }
            case "demandes", "requests" -> {
                if (sender instanceof Player p) {
                    fr.slipers.xsmp.gui.ClaimsAdminMenu.requestsScreen(plugin, p).open();
                } else {
                    for (var r : plugin.claims().requests()) {
                        Text.send(sender, "<prefix><gray>" + r.id() + " : " + plugin.claims().ownerTag(r.owner()) + " <gray>" + r.size() + " chunk(s), "
                                + Text.escape(r.place()) + " <dark_gray>(" + r.review().stage().shortLabel() + ")");
                    }
                    if (plugin.claims().requests().isEmpty()) {
                        Text.send(sender, "<prefix><gray>Aucune demande de territoire en attente.");
                    }
                }
            }
            case "discussion", "messages", "montrer", "show" -> {
                var r = args.length < 3 ? null : plugin.claims().request(args[2]);
                if (!(sender instanceof Player p)) {
                    Text.send(sender, "<prefix><gray>À faire en jeu.");
                } else if (r == null) {
                    Text.send(sender, "<prefix><gray>Cette demande n'existe plus.");
                    fr.slipers.xsmp.gui.ClaimsAdminMenu.requestsScreen(plugin, p).open();
                } else if (sub.equals("montrer") || sub.equals("show")) {
                    if (!p.getWorld().getName().equals(r.world())) {
                        Text.send(sender, "<prefix><gray>La demande est dans le monde <white>" + Text.escape(r.world()) + "</white> : utilise « Y aller » dans /"
                                + label + " claims voir " + r.id() + ".");
                    } else {
                        plugin.claims().highlight(p, r, 60);
                    }
                } else {
                    new fr.slipers.xsmp.gui.ClaimsAdminMenu.Discussion(plugin, p, r.id(), "").open();
                }
            }
            case "credits", "crédits" -> {
                if (args.length < 4) {
                    Text.send(sender, "<prefix><gray>/" + label + " claims credits <faction|joueur> <nombre|+n|-n>");
                    return;
                }
                String owner = null;
                for (fr.slipers.xsmp.apply.Faction x : plugin.applications().factions()) {
                    if (!x.isWilderness() && (x.id().equalsIgnoreCase(args[2]) || x.name().equalsIgnoreCase(args[2]))) {
                        owner = x.id();
                    }
                }
                if (owner == null) {
                    // Un joueur : le territoire de sa faction, ou son territoire perso
                    var app = plugin.applications().find(args[2]);
                    java.util.UUID uuid = app != null ? app.uuid() : null;
                    if (uuid == null) {
                        var known = Bukkit.getOfflinePlayerIfCached(args[2]);
                        uuid = known == null ? null : known.getUniqueId();
                    }
                    owner = uuid == null ? null : plugin.claims().ownerOf(uuid);
                }
                if (owner == null) {
                    Text.send(sender, "<prefix><red>Faction ou joueur inconnu : <white>" + Text.escape(args[2]));
                    return;
                }
                String v = args[3];
                int current = plugin.claims().credits(owner);
                int value;
                try {
                    value = v.startsWith("+") || v.startsWith("-") ? current + Integer.parseInt(v) : Integer.parseInt(v);
                } catch (NumberFormatException e) {
                    Text.send(sender, "<prefix><red>Nombre invalide : " + Text.escape(v));
                    return;
                }
                plugin.claims().setCredits(owner, value);
                Text.send(sender, "<prefix><gray>Crédits de " + plugin.claims().ownerTag(owner) + "<gray> : <white>" + plugin.claims().credits(owner));
            }
            default -> {
                if (sender instanceof Player p) {
                    new fr.slipers.xsmp.gui.ClaimsAdminMenu(plugin, p).open();
                } else {
                    Text.send(sender, "<prefix><gray>" + plugin.claims().totalChunks() + " chunk(s) claim, " + plugin.claims().requests().size()
                            + " demande(s). /" + label + " claims credits <faction|joueur> <nombre|+n|-n>");
                }
            }
        }
    }

    /** /xsmp rituel [placer [confirmer] | retirer | tp | compas <joueur> | livre [joueur]] : l'autel du rituel des claims. */
    /** Un autel par son numéro (« 3 » ou « #3 »), ou null. */
    private static Altar altarArg(fr.slipers.xsmp.claim.Ritual ritual, String arg) {
        try {
            return ritual.altar(Integer.parseInt(arg.startsWith("#") ? arg.substring(1) : arg));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void ritual(CommandSender sender, String label, String[] args) {
        var ritual = plugin.ritual();
        String sub = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        Player p = sender instanceof Player pl ? pl : null;
        switch (sub) {
            case "placer", "batir", "bâtir", "place" -> {
                // En jeu : là où est l'admin. Console : placer <x> [y] <z> [monde] (sans y : sur le sol)
                List<Integer> numbers = new ArrayList<>();
                String worldName = null;
                boolean confirmed = false;
                for (int i = 2; i < args.length; i++) {
                    if (args[i].equalsIgnoreCase("confirmer")) {
                        confirmed = true;
                    } else {
                        try {
                            numbers.add(Integer.parseInt(args[i]));
                        } catch (NumberFormatException e) {
                            worldName = args[i];
                        }
                    }
                }
                if (p == null && numbers.size() < 2) {
                    Text.send(sender, "<prefix><gray>Console : /" + label + " rituel placer <x> [y] <z> [monde] confirmer <dark_gray>(sans y : sur le sol)");
                    return;
                }
                if (ritual.placed() && !confirmed) {
                    Text.send(sender, "<prefix><gray>L'autel intact est en <white>" + Text.escape(ritual.altarLabel()) + "</white> : il se brisera (il restera en ruine). "
                            + "<click:run_command:'/" + label + " " + String.join(" ", args) + " confirmer'><#ffd27f><bold>[Bâtir quand même]</bold></click>"
                            + (p == null ? " <dark_gray>(ajoute « confirmer »)" : ""));
                    return;
                }
                String error;
                if (numbers.size() >= 2) {
                    World w = worldName != null ? Bukkit.getWorld(worldName) : p != null ? p.getWorld() : Bukkit.getWorlds().getFirst();
                    if (w == null) {
                        Text.send(sender, "<prefix><red>Monde inconnu : " + Text.escape(worldName));
                        return;
                    }
                    int bx = numbers.getFirst();
                    int bz = numbers.get(numbers.size() >= 3 ? 2 : 1);
                    int by = numbers.size() >= 3 ? numbers.get(1) : w.getHighestBlockYAt(bx, bz);
                    error = ritual.place(w, bx, by, bz, sender.getName());
                } else {
                    error = ritual.place(p);
                }
                Text.send(sender, error == null ? "<prefix><#ffd27f>✦ L'autel du rituel est bâti.</#ffd27f> <gray>Les boussoles pointent vers lui."
                        : "<prefix><red>" + Text.escape(error));
            }
            case "retirer", "remove", "supprimer", "delete" -> {
                // supprimer [numéro] confirmer : sans numéro, l'autel intact
                Altar a = args.length > 2 && !args[2].equalsIgnoreCase("confirmer") ? altarArg(ritual, args[2]) : ritual.intact();
                if (a == null) {
                    Text.send(sender, "<prefix><gray>" + (args.length > 2 ? "Autel introuvable : " + Text.escape(args[2]) : "Il n'y a pas d'autel intact.")
                            + " <dark_gray>(/" + label + " rituel autels)");
                    return;
                }
                if (!args[args.length - 1].equalsIgnoreCase("confirmer")) {
                    Text.send(sender, "<prefix><gray>Supprimer l'autel <white>#" + a.id() + "</white> (" + Text.escape(a.label()) + ") ? "
                            + (a.removable() ? "Le terrain d'origine reviendra. " : "Ses blocs resteront, plus protégés. ")
                            + "<click:run_command:'/" + label + " rituel supprimer " + a.id() + " confirmer'><red><bold>[Supprimer]</bold></click>"
                            + (p == null ? " <dark_gray>(ajoute « confirmer »)" : ""));
                    return;
                }
                String error = ritual.delete(a, sender.getName(), msg -> Text.send(sender, "<prefix><gray>" + Text.escape(msg)));
                if (error != null) {
                    Text.send(sender, "<prefix><red>" + Text.escape(error));
                }
            }
            case "restaurer", "restore" -> {
                Altar a = args.length > 2 ? altarArg(ritual, args[2]) : null;
                if (a == null) {
                    Text.send(sender, "<prefix><gray>/" + label + " rituel restaurer <numéro> <dark_gray>(un autel brisé ; liste : /" + label + " rituel autels)");
                    return;
                }
                Altar intact = ritual.intact();
                if (intact != null && !args[args.length - 1].equalsIgnoreCase("confirmer")) {
                    Text.send(sender, "<prefix><gray>L'autel <white>#" + a.id() + "</white> redeviendra intact et l'autel intact <white>#" + intact.id()
                            + "</white> sera supprimé. <click:run_command:'/" + label + " rituel restaurer " + a.id() + " confirmer'><#ffd27f><bold>[Restaurer]</bold></click>"
                            + (p == null ? " <dark_gray>(ajoute « confirmer »)" : ""));
                    return;
                }
                String error = ritual.restore(a, sender.getName(), msg -> Text.send(sender, "<prefix><#ffd27f>✦ " + Text.escape(msg)));
                if (error != null) {
                    Text.send(sender, "<prefix><red>" + Text.escape(error));
                }
            }
            case "nouveau", "meteorite", "météorite", "deplacer", "déplacer" -> {
                if (ritual.placed() && !args[args.length - 1].equalsIgnoreCase("confirmer")) {
                    Text.send(sender, "<prefix><gray>L'autel intact se brisera et une météorite en fera tomber un autre à " + ritual.siteMin() + "–"
                            + ritual.siteMax() + " blocs. <click:run_command:'/" + label + " rituel nouveau confirmer'><#ffd27f><bold>[☄ Faire tomber]</bold></click>"
                            + (p == null ? " <dark_gray>(ajoute « confirmer »)" : ""));
                    return;
                }
                String error = ritual.relocate(sender.getName());
                Text.send(sender, error == null ? "<prefix><#ffd27f>☄ La météorite arrive…</#ffd27f> <gray>(quelques secondes pour trouver l'endroit)"
                        : "<prefix><red>" + Text.escape(error));
            }
            case "autels", "liste", "list" -> {
                List<Altar> all = ritual.altars();
                String state = ritual.pendingState();
                Text.send(sender, "<prefix><#ffd27f>✦ Autels du rituel</#ffd27f> <gray>(" + all.size() + ")" + (state != null ? " <dark_gray>• nouvel autel : "
                        + Text.escape(state) : ""));
                for (Altar a : all) {
                    Text.send(sender, "<dark_gray> • " + (a.broken() ? "<gray>#" + a.id() + " " + a.stateName() : "<#ffd27f>#" + a.id() + " intact")
                            + " <dark_gray>(usure " + a.wear() + "/" + Altar.DEAD + ") : <white>"
                            + Text.escape(a.label()) + " <click:run_command:'/" + label + " rituel tp " + a.id() + "'><#ffd27f>[Y aller]</click>"
                            + (a.broken() ? " <click:run_command:'/" + label + " rituel restaurer " + a.id() + "'><gray>[Restaurer]</click>" : "")
                            + " <click:suggest_command:'/" + label + " rituel user " + a.id() + " confirmer'><dark_gray>[User]</click>");
                }
            }
            case "user", "usure", "wear" -> {
                // user [numéro] confirmer : l'autel s'use d'un cran, comme après une cérémonie (sans numéro, l'autel intact)
                Altar a = args.length > 2 && !args[2].equalsIgnoreCase("confirmer") ? altarArg(ritual, args[2]) : ritual.intact();
                if (a == null) {
                    Text.send(sender, "<prefix><gray>" + (args.length > 2 ? "Autel introuvable : " + Text.escape(args[2]) : "Il n'y a pas d'autel intact.")
                            + " <dark_gray>(/" + label + " rituel autels)");
                    return;
                }
                if (!args[args.length - 1].equalsIgnoreCase("confirmer")) {
                    Text.send(sender, "<prefix><gray>L'autel <white>#" + a.id() + "</white> (" + a.stateName() + ", usure " + a.wear() + "/" + Altar.DEAD + ") s'usera d'un cran : "
                            + Text.escape(ritual.wearWarning(a, "cela")) + " <click:run_command:'/" + label + " rituel user " + a.id() + " confirmer'><#ffd27f><bold>[User]</bold></click>"
                            + (p == null ? " <dark_gray>(ajoute « confirmer »)" : ""));
                    return;
                }
                String error = ritual.wearNow(a, sender.getName());
                Text.send(sender, error == null ? "<prefix><#ffd27f>✦ L'autel #" + a.id() + " s'use…" : "<prefix><red>" + Text.escape(error));
            }
            case "tp", "aller" -> {
                Altar a = args.length > 2 ? altarArg(ritual, args[2]) : ritual.intact();
                if (p == null || a == null) {
                    Text.send(sender, "<prefix><gray>" + (p == null ? "Commande en jeu." : args.length > 2 ? "Autel introuvable." : "Il n'y a pas d'autel intact.")
                            + " <dark_gray>(/" + label + " rituel autels)");
                    return;
                }
                p.teleportAsync(a.viewpoint());
            }
            case "compas", "compass" -> {
                Player target = args.length > 2 ? Bukkit.getPlayerExact(args[2]) : null;
                if (target == null) {
                    Text.send(sender, "<prefix><gray>/" + label + " rituel compas <joueur connecté>");
                    return;
                }
                ritual.grantCompass(target);
                Text.send(sender, "<prefix><gray>Compas du Géomètre donné à <white>" + Text.escape(target.getName()) + "</white> (il peut borner "
                        + plugin.claims().ownerTag(plugin.claims().ownerOf(target)) + "<gray>).");
            }
            case "livre", "book" -> {
                Player target = args.length > 2 ? Bukkit.getPlayerExact(args[2]) : p;
                if (target == null) {
                    Text.send(sender, "<prefix><gray>/" + label + " rituel livre <joueur connecté>");
                    return;
                }
                ritual.giveBook(target);
                if (target != sender) {
                    Text.send(sender, "<prefix><gray>Livre donné à <white>" + Text.escape(target.getName()));
                }
            }
            default -> {
                if (p != null) {
                    new fr.slipers.xsmp.gui.ClaimsAdminMenu.AltarScreen(plugin, p).open();
                } else {
                    Text.send(sender, "<prefix><gray>Autel intact : " + (ritual.placed() ? "<white>" + Text.escape(ritual.altarLabel()) : "aucun")
                            + " <dark_gray>— /" + label + " rituel placer|autels|tp [n°]|nouveau|restaurer <n°>|user [n°]|supprimer [n°]|compas <joueur>|livre [joueur]");
                }
            }
        }
    }

    private void pickup(CommandSender sender, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            Text.send(sender, "<prefix><red>Commande réservée aux joueurs.");
            return;
        }
        boolean value;
        String arg = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        switch (arg) {
            case "" -> value = !plugin.pickup().enabled(player);
            case "on", "oui", "true", "activer" -> value = true;
            case "off", "non", "false", "couper", "desactiver", "désactiver" -> value = false;
            default -> {
                Text.send(sender, "<prefix><gray>Utilisation : <white>" + Text.escape("/" + label + " pickup [on|off]"));
                return;
            }
        }
        plugin.pickup().set(player, value);
        if (value) {
            Text.send(player, "<prefix><green>Ramassage des objets activé.");
        } else {
            Text.send(player, "<prefix><gold>Ramassage des objets coupé : <gray>tu ne ramasses plus rien au sol. <dark_gray>("
                    + Text.escape("/" + label + " pickup on") + " pour le réactiver)");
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
        line(sender, l, "rang <joueur> <rang>", "Donne un rang (admin, matheux, modo, prepa)");
        line(sender, l, "rangs [setup]", "Liste les rangs / crée les groupes LuckPerms");
        line(sender, l, "pack", "État du pack de ressources (et te le renvoie)");
        line(sender, l, "morts [set|reset]", "Compteur de morts / tag Minorant (GUI)");
        line(sender, l, "commandes", "Active / désactive les commandes joueurs (GUI)");
        line(sender, l, "topluck [joueur]", "Minerais rares trouvés par joueur, anti x-ray (GUI)");
        line(sender, l, "mobs [passifs|agressifs|xp] [%]", "Plus ou moins de mobs, XP de l'élevage, en % du normal (GUI)");
        line(sender, l, "chunks [limite <n>|nettoyer]", "Mobs par chunk : limite, surplus retiré, chunks les plus peuplés (GUI)");
        line(sender, l, "vacances [date|stop]", "Ouvert sans interruption jusqu'à une date (défaut : 4 janvier 0 h), puis planning");
        line(sender, l, "optimiser [appliquer|annuler]", "Réglages optimisés du serveur (GUI)");
        line(sender, l, "optimiser <rayon> [monde]", "Pré-génère les chunks autour du spawn, avec suivi (pregen pause|reprendre|stop)");
        line(sender, l, "coffres", "Coffres de mort : réglages et coffres en attente (GUI)");
        line(sender, l, "vocab [top|menu|start|stop]", "Jeu de vocabulaire : réglages et listes de mots (GUI)");
        line(sender, l, "candidatures [liste|voir|accepter|refuser|discussion|message]", "Whitelist sélective : candidatures, formulaire, factions (GUI)");
        line(sender, l, "pickup [on|off]", "Ramasser ou non les objets au sol (rien que pour toi)");
        line(sender, l, "web [code]", "Éditeur web : formulaire et réglages des candidatures");
        line(sender, l, "claims [demandes|voir|discussion|montrer|credits]", "Territoires : demandes (avancement, discussion, contours), crédits, réglages");
        line(sender, l, "rituel [placer|retirer|tp|compas|livre]", "Autel du rituel des claims (GUI)");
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

    /** /xsmp vacances [date|stop] : ouvert sans interruption jusqu'à une date (par défaut le 4 janvier à 0 h), puis planning. */
    private void holidays(CommandSender sender, String label, String[] args) {
        AccessManager access = plugin.access();
        String rest = String.join(" ", Arrays.copyOfRange(args, 1, args.length)).trim();
        if (rest.equalsIgnoreCase("stop") || rest.equalsIgnoreCase("off") || rest.equalsIgnoreCase("fin")) {
            setMode(sender, AccessMode.AUTO);
            return;
        }
        java.time.LocalDateTime end = null;
        if (!rest.isEmpty()) {
            end = fr.slipers.xsmp.schedule.Holidays.parse(rest, access.now().toLocalDate());
            if (end == null || !end.atZone(access.zone()).isAfter(access.now())) {
                Text.send(sender, "<prefix><red>Date invalide ou passée : " + Text.escape(rest) + "</red> <gray>(ex : " + Text.escape("/" + label + " vacances 4/1") + " ou 04/01/2027 0h)");
                return;
            }
            if (fr.slipers.xsmp.schedule.Holidays.tooFar(end, access.now().toLocalDateTime())) {
                Text.send(sender, "<prefix><red>Date à plus de 3 mois : " + Text.escape(fr.slipers.xsmp.schedule.Holidays.show(end)) + "</red> <gray>(vérifie le jour et le mois)");
                return;
            }
        }
        access.startHolidays(end);
        Text.send(sender, "<prefix><aqua>❄ Vacances</aqua> <gray>: le serveur reste ouvert sans interruption jusqu'à <white>"
                + Durations.formatDate(access.holidaysEnd(), access.now()) + "</white>, puis le planning reprend tout seul.");
        Text.send(sender, "<dark_gray>  " + Text.escape("/" + label + " vacances stop") + " pour revenir au planning tout de suite.");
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
                case DOWNLOADED, ALREADY_DOWNLOADED -> {
                    if (plugin.updater().autoInstall(sender)) {
                        if (!(sender instanceof org.bukkit.entity.Player)) {
                            Text.send(sender, "<prefix><green>XSMP v" + result.latest() + " téléchargée : installation à chaud dans 5 secondes.");
                        }
                    } else {
                        Text.send(sender, "<prefix><green>XSMP <white>v" + result.latest()
                                + "</white> est téléchargée !</green> <gray>Relance le serveur pour l'installer :</gray><newline>" + Updater.RESTART_BUTTONS);
                    }
                }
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
        if (sub.equals("candidatures") || sub.equals("candidature") || sub.equals("cands")) {
            return new ApplicationCommand(plugin).onTabComplete(sender, command, alias, Arrays.copyOfRange(args, 1, args.length));
        }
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
            return filter(List.of("admin", "matheux", "modo", "prepa"), args[2]);
        }
        if ((sub.equals("rangs") || sub.equals("ranks")) && args.length == 2) {
            return filter(List.of("setup", "migrer"), args[1]);
        }
        if ((sub.equals("topluck") || sub.equals("luck") || sub.equals("xray")) && args.length == 2) {
            return filter(plugin.topLuck().all().stream().map(TopLuck.Stats::name).toList(), args[1]);
        }
        if ((sub.equals("topluck") || sub.equals("luck") || sub.equals("xray")) && args.length == 3) {
            return filter(List.of("tp", "inv", "ec"), args[2]);
        }
        if ((sub.equals("mobs") || sub.equals("mob") || sub.equals("spawn")) && args.length == 2) {
            return filter(List.of("passifs", "agressifs", "xp", "reset"), args[1]);
        }
        if ((sub.equals("mobs") || sub.equals("mob") || sub.equals("spawn")) && args.length == 3 && MobCaps.Kind.parse(args[1]) != null) {
            return filter(List.of("50", "75", "100", "150", "200", "+10", "-10", "reset"), args[2]);
        }
        if ((sub.equals("chunks") || sub.equals("chunk")) && args.length == 2) {
            return filter(List.of("limite", "nettoyer"), args[1]);
        }
        if ((sub.equals("chunks") || sub.equals("chunk")) && args.length == 3 && args[1].equalsIgnoreCase("limite")) {
            return filter(List.of("0", "40", "60", "80", "100"), args[2]);
        }
        if ((sub.equals("vacances") || sub.equals("holidays")) && args.length == 2) {
            return filter(List.of("4/1", "3/1", "stop"), args[1]);
        }
        if ((sub.equals("optimiser") || sub.equals("optimise")) && args.length == 2) {
            return filter(List.of("appliquer", "annuler", "pregen", "1000", "2000", "3000", "5000"), args[1]);
        }
        if ((sub.equals("optimiser") || sub.equals("optimise")) && args.length == 3) {
            return args[1].equalsIgnoreCase("pregen") ? filter(List.of("pause", "reprendre", "stop", "barre"), args[2])
                    : fr.slipers.xsmp.feature.Pregenerator.parseRadius(args[1]) > 0
                    ? filter(Bukkit.getWorlds().stream().map(World::getName).toList(), args[2]) : List.of();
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
        if ((sub.equals("pickup") || sub.equals("ramassage") || sub.equals("ramasser")) && args.length == 2) {
            return filter(List.of("on", "off"), args[1]);
        }
        if (sub.equals("claims") && args.length == 2) {
            return filter(List.of("demandes", "voir", "discussion", "montrer", "credits"), args[1]);
        }
        if (sub.equals("claims") && args.length == 3 && args[1].equalsIgnoreCase("credits")) {
            List<String> ids = new ArrayList<>();
            plugin.applications().factions().forEach(f -> {
                if (!f.isWilderness()) {
                    ids.add(f.id());
                }
            });
            Bukkit.getOnlinePlayers().forEach(o -> ids.add(o.getName()));
            return filter(ids, args[2]);
        }
        if (sub.equals("claims") && args.length == 3 && List.of("voir", "discussion", "montrer").contains(args[1].toLowerCase(Locale.ROOT))) {
            List<String> ids = new ArrayList<>();
            plugin.claims().requests().forEach(r -> ids.add(r.id()));
            return filter(ids, args[2]);
        }
        if (sub.equals("rituel") && args.length == 2) {
            return filter(List.of("placer", "autels", "tp", "nouveau", "restaurer", "user", "supprimer", "compas", "livre"), args[1]);
        }
        if (sub.equals("rituel") && args.length == 3 && (args[1].equalsIgnoreCase("compas") || args[1].equalsIgnoreCase("livre"))) {
            return filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[2]);
        }
        if ((sub.equals("web") || sub.equals("editeur") || sub.equals("éditeur") || sub.equals("editor")) && args.length == 2) {
            return filter(List.of("annuler"), args[1]);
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
