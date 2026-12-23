package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.minigame.MiniGames;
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

/** {@code /minijeux} : le menu des mini-jeux (au lobby), rejoindre une salle, y inviter, la quitter. */
public final class MiniCommand implements TabExecutor {

    private final XSMPPlugin plugin;

    public MiniCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Commande réservée aux joueurs.");
            return true;
        }
        MiniGames g = plugin.miniGames();
        String what = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        String arg = args.length > 1 ? args[1] : null;
        if (!plugin.isLobby()) {
            report(p, what.equals("quitter") ? "Tu n'es pas dans un mini-jeu." : g.travel(p, what.equals("rejoindre") ? arg : null));
            return true;
        }
        switch (what) {
            case "rejoindre", "join" -> {
                if (arg == null) {
                    Text.send(p, "<prefix><gray>Usage : <white>/minijeux rejoindre <joueur>");
                } else {
                    report(p, g.join(p, arg));
                }
            }
            case "inviter", "invite" -> {
                UUID id = arg == null ? null : find(arg);
                String no = arg == null ? "Usage : /minijeux inviter <joueur>" : id == null ? arg + " n'est pas connecté." : g.invite(p, id);
                report(p, no == null ? "Invitation envoyée à " + arg + "." : no);
            }
            case "quitter", "leave" -> g.leave(p);
            case "rester" -> g.stay(p);
            default -> plugin.worldMenus().openMiniGames(p);
        }
        return true;
    }

    private static void report(Player p, String message) {
        if (message != null) {
            Text.send(p, "<prefix><gray>" + Text.escape(message));
        }
    }

    private UUID find(String name) {
        Player p = Bukkit.getPlayerExact(name);
        return p != null ? p.getUniqueId() : plugin.network() == null ? null : plugin.network().idOf(name);
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        Stream<String> all = args.length == 1 ? Stream.of("rejoindre", "inviter", "quitter")
                : args.length == 2 ? Bukkit.getOnlinePlayers().stream().filter(o -> !(sender instanceof Player v) || v.canSee(o)).map(Player::getName) : Stream.empty();
        String start = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        return all.filter(s -> s.toLowerCase(Locale.ROOT).startsWith(start)).toList();
    }
}
