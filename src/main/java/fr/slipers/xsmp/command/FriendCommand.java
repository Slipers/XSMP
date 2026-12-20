package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.social.Friends;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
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
 * /ami : sans argument, l'onglet Amis du menu plein écran (ou la liste dans le chat) ; sinon
 * ajouter, accepter, refuser, retirer, liste, paix, localisation.
 */
public final class FriendCommand implements TabExecutor {

    private static final List<String> SUBS = List.of("ajouter", "accepter", "refuser", "retirer", "liste", "paix", "localisation");

    private final XSMPPlugin plugin;

    public FriendCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private Friends friends() {
        return plugin.friends();
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player p)) {
            Text.send(sender, "<prefix><red>Réservé aux joueurs.");
            return true;
        }
        if (args.length == 0) {
            if (!plugin.worldMenus().openFriends(p)) {
                list(p);
            }
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        String error = switch (sub) {
            case "ajouter", "add", "inviter" -> {
                if (args.length < 2) {
                    yield usage(label, "ajouter <joueur>");
                }
                // Même hors ligne, même jamais venu : il verra la demande à sa prochaine connexion
                friends().requestByName(p, args[1], err -> {
                    if (err != null) {
                        Text.send(p, "<prefix><red>" + Text.escape(err));
                    }
                });
                yield null;
            }
            case "accepter", "accept", "oui" -> args.length < 2 ? usage(label, "accepter <joueur>") : withId(args[1], id -> friends().accept(p, id));
            case "refuser", "deny", "non" -> args.length < 2 ? usage(label, "refuser <joueur>") : withId(args[1], id -> friends().deny(p, id));
            case "retirer", "remove", "supprimer" -> args.length < 2 ? usage(label, "retirer <joueur>") : withId(args[1], id -> friends().remove(p, id));
            case "liste", "list" -> {
                list(p);
                yield null;
            }
            case "paix", "peace", "pvp" -> args.length < 2 ? usage(label, "paix <ami>") : withId(args[1], id -> {
                if (!friends().areFriends(p.getUniqueId(), id)) {
                    return friends().nameOf(id) + " n'est pas ton ami.";
                }
                boolean now = friends().togglePeace(p, id);
                Text.send(p, "<prefix><" + Friends.COLOR + ">♥ <gray>Paix avec <white>" + Text.escape(friends().nameOf(id)) + "</white> : "
                        + (now ? "<green>vos coups ne se touchent plus." : "<yellow>vos coups comptent à nouveau."));
                return null;
            });
            case "localisation", "barre", "boussole", "compass" -> locator(p, label, args);
            default -> usage(label, String.join("|", SUBS));
        };
        if (error != null) {
            Text.send(p, "<prefix><red>" + Text.escape(error));
        }
        return true;
    }

    /** Se montrer ou non sur la barre de localisation de ses amis. */
    private String locator(Player p, String label, String[] args) {
        String arg = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
        switch (arg) {
            case "autoriser", "allow", "on", "oui" -> friends().setOption(p, Friends.Option.LOCATOR, true);
            case "interdire", "deny", "off", "non" -> friends().setOption(p, Friends.Option.LOCATOR, false);
            case "" -> {
            }
            default -> {
                return usage(label, "localisation [autoriser|interdire]");
            }
        }
        Text.send(p, friends().option(p.getUniqueId(), Friends.Option.LOCATOR)
                ? "<prefix><" + Friends.COLOR + ">♥ <gray>Tes amis te voient sur leur barre de localisation. <click:run_command:'/ami localisation interdire'><dark_gray>[Me cacher]</dark_gray></click>"
                : "<prefix><gray>Tu es caché de la barre de localisation de tes amis. <click:run_command:'/ami localisation autoriser'><green>[Me montrer]</green></click>");
        return null;
    }

    private static String usage(String label, String rest) {
        return "Usage : /" + label + " " + rest;
    }

    private OfflinePlayer find(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online;
        }
        // Connecté sur un autre serveur du réseau (lobby, SMP) : jamais venu ici, mais bien réel
        java.util.UUID elsewhere = plugin.network() == null ? null : plugin.network().idOf(name);
        if (elsewhere != null) {
            return Bukkit.getOfflinePlayer(elsewhere);
        }
        return Bukkit.getOfflinePlayerIfCached(name);
    }

    private String withId(String name, java.util.function.Function<UUID, String> action) {
        OfflinePlayer target = find(name);
        return target == null ? "Joueur inconnu : " + name : action.apply(target.getUniqueId());
    }

    /** La liste des amis et des demandes, dans le chat. */
    private void list(Player p) {
        List<UUID> list = friends().friends(p);
        Text.send(p, "<" + Friends.COLOR + "><bold>♥ Mes amis</bold> <dark_gray>(" + list.size() + "/" + Friends.MAX_FRIENDS + ")");
        if (list.isEmpty()) {
            Text.send(p, "<gray>  Personne pour l'instant : <white>/ami ajouter " + Text.escape("<joueur>"));
        }
        for (UUID u : list) {
            String n = Text.escape(friends().nameOf(u));
            Text.send(p, "<dark_gray>  • <white>" + n + " <dark_gray>— " + friends().status(p, u)
                    + (friends().peace(p.getUniqueId(), u) ? " <dark_gray>· <green>paix" : ""));
        }
        for (UUID u : friends().incoming(p.getUniqueId())) {
            String n = Text.escape(friends().nameOf(u));
            Text.send(p, "<gray>  Demande de <white>" + n + "</white> : <click:run_command:'/ami accepter " + n + "'><green>[Accepter]</green></click> "
                    + "<click:run_command:'/ami refuser " + n + "'><red>[Refuser]</red></click>");
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (!(sender instanceof Player p)) {
            return List.of();
        }
        if (args.length == 1) {
            return XsmpCommand.filter(SUBS, args[0]);
        }
        if (args.length != 2) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "ajouter", "add", "inviter" -> {
                for (Player o : Bukkit.getOnlinePlayers()) {
                    if (o != p && friends().online(p, o.getUniqueId()) != null && !friends().areFriends(p.getUniqueId(), o.getUniqueId())) {
                        names.add(o.getName());
                    }
                }
            }
            case "accepter", "accept", "oui", "refuser", "deny", "non" ->
                    friends().incoming(p.getUniqueId()).forEach(u -> names.add(friends().nameOf(u)));
            case "localisation", "barre", "boussole", "compass" -> names.addAll(List.of("autoriser", "interdire"));
            default -> friends().friends(p).forEach(u -> names.add(friends().nameOf(u)));
        }
        return XsmpCommand.filter(names, args[1]);
    }
}
