package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.dungeon.Difficulty;
import fr.slipers.xsmp.dungeon.DungeonRun;
import fr.slipers.xsmp.dungeon.Dungeons;
import fr.slipers.xsmp.dungeon.Lair;
import fr.slipers.xsmp.dungeon.Loadout;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * {@code /donjon} : le menu des donjons. Et : inviter, rejoindre, quitter, ou directement
 * {@code /donjon <lieu> [5|10|15|0] [difficulté] [équipement]}.
 */
public final class DungeonCommand implements TabExecutor {

    private final XSMPPlugin plugin;

    public DungeonCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Commande réservée aux joueurs.");
            return true;
        }
        if (args.length == 0) {
            if (plugin.dungeons() != null && plugin.dungeons().of(p) != null) {
                Text.send(p, "<prefix><gray>Tu es dans un donjon. <click:run_command:'/donjon quitter'><red>[Quitter]</red></click>");
            } else {
                report(p, plugin.worldMenus().openDungeons(p));
            }
            return true;
        }
        Dungeons d = plugin.dungeons();
        if (d == null && args.length > 1 && (args[0].equalsIgnoreCase("rejoindre") || args[0].equalsIgnoreCase("join"))) {
            report(p, fromLobby(p, args[1]));
            return true;
        }
        if (d == null) {
            Text.send(p, "<prefix><gray>Les donjons s'ouvrent depuis le menu du lobby (<white>Jouer</white>) ou sur le SMP.");
            return true;
        }
        String arg = args.length > 1 ? args[1] : null;
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "quitter", "leave", "sortir" -> {
                if (d.of(p) == null) {
                    Text.send(p, "<prefix><gray>Tu n'es pas dans un donjon.");
                } else {
                    d.leave(p, false);
                }
            }
            case "inviter", "invite" -> {
                UUID id = arg == null ? null : find(arg);
                if (id == null) {
                    Text.send(p, arg == null ? "<prefix><gray>Usage : <white>/donjon inviter <joueur>" : "<prefix><red>" + Text.escape(arg) + " n'est pas connecté.");
                } else {
                    report(p, d.inviteFrom(p, id, arg));
                }
            }
            case "rejoindre", "join" -> {
                UUID id = arg == null ? null : find(arg);
                if (id == null) {
                    Text.send(p, arg == null ? "<prefix><gray>Usage : <white>/donjon rejoindre <joueur>" : "<prefix><red>Cette invitation n'est plus valable.");
                } else {
                    report(p, d.join(p, id));
                }
            }
            default -> {
                Lair lair = Lair.parse(args[0]);
                if (lair == Lair.CITADELLE) {
                    report(p, plugin.doom().trial(p));
                    return true;
                }
                if (lair == null) {
                    report(p, plugin.worldMenus().openDungeons(p));
                    return true;
                }
                int rounds = 5;
                if (arg != null) {
                    try {
                        rounds = Integer.parseInt(arg);
                    } catch (NumberFormatException ignored) {
                        // 5 manches
                    }
                }
                rounds = rounds <= 0 ? 0 : rounds <= 7 ? 5 : rounds <= 12 ? 10 : 15;
                report(p, d.create(p, new DungeonRun.Settings(lair, rounds, Difficulty.parse(args.length > 2 ? args[2] : null), Loadout.parse(args.length > 3 ? args[3] : null)), List.of()));
            }
        }
        return true;
    }

    /** Une invitation cliquée au lobby : on part pour le SMP, où le donjon attend. */
    private String fromLobby(Player p, String name) {
        var net = plugin.network();
        var smp = net == null || !net.active() ? null : net.servers().stream().filter(s -> !s.lobby()).findFirst().orElse(null);
        UUID leader = find(name);
        if (smp == null || !smp.up()) {
            return "Le SMP est injoignable pour l'instant.";
        }
        if (leader == null) {
            return "Cette invitation n'est plus valable.";
        }
        if (plugin.applications() != null && plugin.applications().gate(p) != null) {
            return "Il faut d'abord être accepté sur le SMP.";
        }
        com.google.gson.JsonObject b = new com.google.gson.JsonObject();
        b.addProperty("id", p.getUniqueId().toString());
        b.addProperty("leader", leader.toString());
        net.toServer(smp.name(), "donjon-rejoindre", b, true);
        net.connect(p, smp.name());
        return null;
    }

    private UUID find(String name) {
        Player p = Bukkit.getPlayerExact(name);
        return p != null ? p.getUniqueId() : plugin.network() == null ? null : plugin.network().idOf(name);
    }

    private static void report(Player p, String error) {
        if (error != null) {
            Text.send(p, "<prefix><red>" + error);
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            return XsmpCommand.filter(Stream.concat(Stream.of("inviter", "rejoindre", "quitter"), Lair.OPEN.stream().map(Lair::key)).toList(), args[0]);
        }
        if (args.length == 2 && Lair.parse(args[0]) == null) {
            return XsmpCommand.filter(Bukkit.getOnlinePlayers().stream().filter(o -> !(sender instanceof Player p) || p.canSee(o)).map(Player::getName).toList(), args[1]);
        }
        return switch (args.length) {
            case 2 -> XsmpCommand.filter(List.of("5", "10", "15", "0"), args[1]);
            case 3 -> XsmpCommand.filter(Stream.of(Difficulty.values()).map(Difficulty::key).toList(), args[2]);
            case 4 -> XsmpCommand.filter(Stream.of(Loadout.values()).filter(l -> !l.lent() || Loadout.offered(plugin.getConfig())).map(Loadout::key).toList(), args[3]);
            default -> List.of();
        };
    }
}
