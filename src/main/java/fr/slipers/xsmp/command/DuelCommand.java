package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.duel.ArenaTheme;
import fr.slipers.xsmp.duel.BotLevel;
import fr.slipers.xsmp.duel.Duels;
import fr.slipers.xsmp.duel.Kit;
import fr.slipers.xsmp.duel.MapPick;
import fr.slipers.xsmp.social.Friends;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * {@code /duel <joueur> [kit] [1|3|5] [map]} : défier quelqu'un, où qu'il soit sur le réseau (sans kit : liste cliquable).
 * Et : accepter, refuser, annuler, revanche, rester, regarder, file, quitter, stats, kit (éditeur), reglage, bot,
 * vote (la map).
 */
public final class DuelCommand implements TabExecutor {

    private static final List<String> SUBS = List.of("accepter", "refuser", "annuler", "revanche", "rester", "retour", "regarder",
            "file", "quitter", "stats", "kit", "reglage", "enjeu", "recuperer", "bot", "training", "vote");

    private final XSMPPlugin plugin;

    public DuelCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private Duels duels() {
        return plugin.duels();
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Commande réservée aux joueurs.");
            return true;
        }
        Duels d = duels();
        if (d == null) {
            Text.send(p, "<prefix><red>Les duels ne sont pas disponibles ici.");
            return true;
        }
        if (args.length == 0) {
            if (d.isLobby()) {
                if (!plugin.worldMenus().isOpen(p) && !d.busy(p)) {
                    plugin.lobby().open(p);
                }
                plugin.worldMenus().showDuels(p);
            } else {
                help(p);
            }
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        String arg = args.length > 1 ? args[1] : null;
        switch (sub) {
            case "accepter", "accept", "oui" -> report(p, d.accept(p, arg));
            case "refuser", "deny", "non" -> report(p, d.deny(p, arg));
            case "annuler", "cancel" -> d.cancelOutgoing(p);
            case "revanche", "rematch" -> d.askRematch(p);
            case "rester" -> d.stay(p);
            case "bot", "training", "entrainement" -> bot(p, d, args);
            case "vote" -> report(p, d.vote(p, MapPick.parse(arg)));
            case "enjeu", "stake", "mise" -> {
                if (arg == null) {
                    Text.send(p, "<prefix><gray>Usage : <white>/duel enjeu <joueur> [1|3|5]</white> <dark_gray>·</dark_gray> chacun mise des objets,"
                            + " on se bat au lobby avec une copie de son stuff du SMP, le gagnant prend les deux mises.");
                } else {
                    int rounds = 1;
                    if (args.length > 2) {
                        try {
                            rounds = Integer.parseInt(args[2]);
                        } catch (NumberFormatException ignored) {
                            // 1 manche
                        }
                    }
                    report(p, d.challenge(p, arg, Kit.STAKE, rounds, true, MapPick.RANDOM));
                }
            }
            case "recuperer", "récupérer", "claim" -> {
                if (plugin.stakes() == null || plugin.isLobby()) {
                    Text.send(p, "<prefix><gray>Les gains des duels à enjeu se récupèrent sur le SMP.");
                } else {
                    plugin.stakes().claim(p, true);
                }
            }
            case "retour" -> d.returnNow(p);
            case "regarder", "spec", "spectate" -> {
                if (arg == null) {
                    Text.send(p, "<prefix><gray>Usage : <white>/duel regarder <joueur>");
                } else if (d.isLobby()) {
                    UUID target = Bukkit.getPlayerExact(arg) == null ? null : Bukkit.getPlayerExact(arg).getUniqueId();
                    report(p, target == null ? arg + " n'est pas au lobby." : d.spectate(p, target));
                } else {
                    report(p, d.spectateRemote(p, arg));
                }
            }
            case "file", "queue" -> {
                Kit kit = arg == null ? d.prefs(p.getUniqueId()).kit : Kit.parse(arg);
                int size = 1;
                boolean ranked = true;
                for (int i = 2; i < args.length; i++) {
                    String a = args[i].toLowerCase(Locale.ROOT);
                    if (a.contains("2")) {
                        size = 2;
                    } else if (a.startsWith("non") || a.startsWith("unranked") || a.equals("libre")) {
                        ranked = false;
                    }
                }
                if (kit == null) {
                    Text.send(p, "<prefix><red>Kit inconnu : " + Text.escape(arg));
                } else if (d.queued(p.getUniqueId()) != null && d.queued(p.getUniqueId()).kit() == kit
                        && d.queued(p.getUniqueId()).size() == size && d.queued(p.getUniqueId()).ranked() == ranked) {
                    // La même file une 2e fois : on la quitte (une autre file : on change de file)
                    d.leaveQueue(p);
                    Text.send(p, "<prefix><gray>Tu as quitté la file d'attente.");
                } else {
                    String err = d.joinQueue(p, kit, size, ranked, d.prefs(p.getUniqueId()).rounds, d.prefs(p.getUniqueId()).map);
                    report(p, err);
                    if (err == null) {
                        Text.send(p, "<prefix>En file d'attente : " + kit.colored() + " <gray>(" + size + " contre " + size + ", " + (ranked ? "classé" : "non classé") + ")");
                    }
                }
            }
            case "quitter", "leave" -> {
                if (d.queued(p.getUniqueId()) != null) {
                    d.leaveQueue(p);
                    Text.send(p, "<prefix><gray>Tu as quitté la file d'attente.");
                } else if (d.editing(p)) {
                    d.cancelEdit(p);
                } else if (d.spectating(p.getUniqueId()) != null) {
                    p.performCommand("lobby");
                } else {
                    Text.send(p, "<prefix><gray>Rien à quitter.");
                }
            }
            case "stats" -> {
                if (!d.isLobby()) {
                    Text.send(p, "<prefix><gray>Les stats et le classement sont au lobby (<white>/lobby</white>).");
                    return true;
                }
                UUID id = p.getUniqueId();
                if (arg != null) {
                    Player o = Bukkit.getPlayerExact(arg);
                    id = o != null ? o.getUniqueId() : d.top(Integer.MAX_VALUE).stream()
                            .filter(e -> e.getValue().name.equalsIgnoreCase(arg)).map(java.util.Map.Entry::getKey).findFirst().orElse(null);
                }
                if (id == null) {
                    Text.send(p, "<prefix><gray>Pas de stats pour " + Text.escape(arg) + ".");
                } else {
                    Text.send(p, "<prefix>" + d.statsLine(id));
                }
            }
            case "kit" -> {
                String what = arg == null ? "" : arg.toLowerCase(Locale.ROOT);
                switch (what) {
                    case "enregistrer", "save" -> d.saveEdit(p);
                    case "defaut", "reset" -> d.resetEdit(p);
                    case "annuler", "cancel" -> d.cancelEdit(p);
                    default -> {
                        Kit kit = Kit.parse(what);
                        report(p, kit == null ? "Usage : /duel kit <kit>" : d.edit(p, kit));
                    }
                }
            }
            case "reglage", "reglages", "defis" -> {
                Friends.DuelSetting s = arg == null ? null : switch (arg.toLowerCase(Locale.ROOT)) {
                    case "tous", "tout", "all" -> Friends.DuelSetting.ALL;
                    case "amis", "friends" -> Friends.DuelSetting.FRIENDS;
                    case "personne", "aucun", "none" -> Friends.DuelSetting.NOBODY;
                    default -> null;
                };
                if (s == null) {
                    Text.send(p, "<prefix>Qui peut te défier : <white>" + d.setting(p.getUniqueId()).label
                            + "</white>. <gray>Changer : <white>/duel reglage tous|amis|personne");
                } else {
                    d.setSetting(p, s);
                    Text.send(p, "<prefix>Qui peut te défier : <white>" + s.label + "</white>.");
                }
            }
            default -> challenge(p, args);
        }
        return true;
    }

    /** {@code /duel bot [difficulté] [kit] [1|3|5] [map]}, dans n'importe quel ordre ; ce qui manque : les derniers choix du menu. */
    private void bot(Player p, Duels d, String[] args) {
        Duels.Prefs pr = d.prefs(p.getUniqueId());
        BotLevel level = pr.bot;
        Kit kit = pr.kit.stake() ? Kit.SWORD : pr.kit;
        MapPick map = pr.map;
        int rounds = pr.rounds;
        for (int i = 1; i < args.length; i++) {
            BotLevel l = BotLevel.parse(args[i]);
            Kit k = Kit.parse(args[i]);
            MapPick m = MapPick.parse(args[i]);
            if (l != null) {
                level = l;
            } else if (List.of("1", "3", "5").contains(args[i])) {
                rounds = Integer.parseInt(args[i]);
            } else if (k != null) {
                kit = k;
            } else if (m != null) {
                map = m;
            } else {
                Text.send(p, "<prefix><gray>Usage : <white>/duel bot [facile|moyen|difficile|expert] [kit] [1|3|5] [map]");
                return;
            }
        }
        report(p, d.startBot(p, kit, rounds, level, map));
    }

    /** {@code /duel <joueur> [kit] [manches] [map] [mise]} : ce qui manque se choisit en cliquant dans le chat. */
    private void challenge(Player p, String[] args) {
        Duels d = duels();
        String target = args[0];
        Kit kit = args.length > 1 ? Kit.parse(args[1]) : null;
        if (args.length > 1 && kit == null) {
            Text.send(p, "<prefix><red>Kit inconnu : " + Text.escape(args[1]));
            return;
        }
        String t = Text.escape(target);
        if (kit == null) {
            Text.send(p, "<prefix>Défier <white>" + t + "</white> : choisis le kit.");
            for (Kit.Group g : Kit.Group.values()) {
                StringBuilder line = new StringBuilder("<gray>  " + g.label + " : ");
                for (Kit k : Kit.playable()) {
                    if (k.group == g) {
                        line.append("<click:run_command:'/duel ").append(t).append(' ').append(k.key).append("'><hover:show_text:\"<gray>")
                                .append(Text.escape(k.description)).append("\">[").append(k.colored()).append("]</hover></click> ");
                    }
                }
                Text.send(p, line.toString());
            }
            if (plugin.isLobby()) {
                Text.send(p, "<gray>  Ton stuff : <click:run_command:'/duel " + t + " smp'><hover:show_text:\"<gray>Une copie de ton inventaire du SMP, avec ou sans mise\">["
                        + Kit.STAKE.colored() + "]</hover></click>");
            }
            return;
        }
        if (kit.stake() && plugin.isLobby() && args.length == 3) {
            // Kit SMP au lobby : avec ou sans mise ?
            String base = "/duel " + t + " smp " + args[2];
            Text.send(p, "<prefix>" + kit.colored() + " contre <white>" + t + "</white> :  <click:run_command:'" + base + " sansmise'><aqua>[Sans mise]</aqua></click>"
                    + " <gray>(une copie de vos stuffs, rien n'est perdu)  <click:run_command:'" + base + " mise'><gold>[Avec mise]</gold></click>"
                    + " <gray>(le gagnant prend les deux mises)");
            return;
        }
        if (args.length < 3) {
            StringBuilder line = new StringBuilder("<prefix>" + kit.colored() + " contre <white>" + t + "</white> : combien de manches ?  ");
            for (int r : new int[]{1, 3, 5}) {
                line.append("<click:run_command:'/duel ").append(t).append(' ').append(kit.key).append(' ').append(r).append("'><aqua>[")
                        .append(r == 1 ? "1 manche" : r + " manches").append("]</aqua></click> ");
            }
            Text.send(p, line.toString());
            return;
        }
        int rounds;
        try {
            rounds = Integer.parseInt(args[2]);
        } catch (NumberFormatException e) {
            rounds = 1;
        }
        // Ensuite : la map, et « mise » (kit SMP au lobby) pour un duel avec mise
        boolean mise = false;
        MapPick map = null;
        for (int i = 3; i < args.length; i++) {
            mise |= args[i].equalsIgnoreCase("mise") || args[i].equalsIgnoreCase("enjeu");
            MapPick m = MapPick.parse(args[i]);
            map = m == null ? map : m;
        }
        if (map == null && !kit.stake()) {
            StringBuilder line = new StringBuilder("<prefix>" + kit.colored() + " contre <white>" + t + "</white> : quelle map ?  ");
            List<MapPick> picks = new ArrayList<>(List.of(MapPick.VOTE, MapPick.RANDOM));
            for (ArenaTheme a : d.maps(kit)) {
                picks.add(MapPick.of(a));
            }
            for (MapPick m : picks) {
                line.append("<click:run_command:'/duel ").append(t).append(' ').append(kit.key).append(' ').append(rounds).append(' ').append(m.key())
                        .append("'>").append(m.theme() == null ? "<#ff8fb8>" : "<aqua>").append('[')
                        .append(m.vote() ? "Vote" : m.theme() == null ? "Aléatoire" : m.label()).append("]</click> ");
            }
            Text.send(p, line.toString());
            return;
        }
        report(p, d.challenge(p, target, kit, rounds, mise || !plugin.isLobby(), map));
    }

    private void help(Player p) {
        Text.send(p, "<prefix><white>Duels</white> <gray>(ils ont lieu au lobby, puis tu reviens ici)");
        Text.send(p, "<gray>  /duel <joueur> <dark_gray>— défier quelqu'un (kit, manches et map au choix)");
        if (plugin.isLobby()) {
            Text.send(p, "<gray>  /duel <joueur> smp <manches> [mise] <dark_gray>— avec une copie de vos stuffs du SMP");
        }
        if (plugin.isLobby()) {
            Text.send(p, "<gray>  /duel bot [difficulté] [kit] [manches] [map] <dark_gray>— s'entraîner contre un bot");
        }
        Text.send(p, "<gray>  /duel accepter | refuser <joueur> <dark_gray>— répondre à un défi");
        Text.send(p, "<gray>  /duel regarder <joueur> <dark_gray>— regarder son duel");
        Text.send(p, "<gray>  /duel reglage tous|amis|personne <dark_gray>— qui peut te défier");
        Text.send(p, "<gray>  File d'attente, classement, éditeur de kit : <white>/lobby");
    }

    private static void report(Player p, String error) {
        if (error != null) {
            Text.send(p, "<prefix><red>" + Text.escape(error));
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        List<String> out = new ArrayList<>();
        String last = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        Duels duels = duels();
        if (args.length > 1 && (args[0].equalsIgnoreCase("bot") || args[0].equalsIgnoreCase("training"))) {
            for (BotLevel l : BotLevel.values()) {
                out.add(l.key);
            }
            for (Kit k : Kit.playable()) {
                out.add(k.key);
            }
            out.addAll(List.of("1", "3", "5"));
            maps(duels, null, out);
            out.removeAll(List.of(args).subList(1, args.length - 1));
        } else if (args.length == 2 && args[0].equalsIgnoreCase("vote")) {
            Kit k = sender instanceof Player p && duels != null && duels.match(p.getUniqueId()) != null ? duels.match(p.getUniqueId()).kit() : null;
            maps(duels, k, out);
            out.remove(MapPick.VOTE.key());
        } else if (args.length == 1) {
            out.addAll(SUBS);
            names(sender, out);
        } else if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            switch (sub) {
                case "accepter", "refuser", "regarder", "stats", "enjeu" -> names(sender, out);
                case "file", "kit" -> {
                    for (Kit k : sub.equals("kit") ? Kit.playable().stream().filter(Kit::editable).toList() : Kit.ranked()) {
                        out.add(k.key);
                    }
                    if (sub.equals("kit")) {
                        out.addAll(List.of("enregistrer", "defaut", "annuler"));
                    }
                }
                case "reglage" -> out.addAll(List.of("tous", "amis", "personne"));
                default -> {
                    if (!SUBS.contains(sub)) {
                        for (Kit k : Kit.playable()) {
                            out.add(k.key);
                        }
                        if (plugin.isLobby()) {
                            out.add("smp");
                        }
                    }
                }
            }
        } else if (args.length >= 3) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("file")) {
                out.addAll(List.of("1v1", "2v2", "nonclasse"));
            } else if (args.length == 3 && (!SUBS.contains(sub) || sub.equals("enjeu"))) {
                out.addAll(List.of("1", "3", "5"));
            } else if (args.length >= 4 && !SUBS.contains(sub)) {
                if (plugin.isLobby() && Kit.parse(args[1]) == Kit.STAKE) {
                    out.addAll(List.of("mise", "sansmise"));
                }
                maps(duels, Kit.parse(args[1]), out);
            }
        }
        out.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }

    /** Les maps de ce kit (null : toutes), « aleatoire » et « vote ». */
    private static void maps(Duels d, Kit kit, List<String> out) {
        if (d != null) {
            (kit == null ? d.themes() : d.maps(kit)).forEach(t -> out.add(t.key()));
            out.add(MapPick.RANDOM.key());
            out.add(MapPick.VOTE.key());
        }
    }

    private void names(CommandSender sender, List<String> out) {
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o != sender) {
                out.add(o.getName());
            }
        }
        if (plugin.network() != null && plugin.network().active()) {
            out.addAll(plugin.network().namesElsewhere());
        }
    }
}
