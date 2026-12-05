package fr.slipers.xsmp.command;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.gui.HomesMenu;
import fr.slipers.xsmp.home.HomeManager;
import fr.slipers.xsmp.home.HomeManager.Home;
import fr.slipers.xsmp.util.Text;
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
 * /home [nom], /homes, /sethome [nom], /delhome &lt;nom&gt; : une seule classe, un mode par commande.
 */
public final class HomeCommand implements TabExecutor {

    public enum Mode { HOME, LIST, SET, DELETE }

    private final XSMPPlugin plugin;
    private final Mode mode;

    public HomeCommand(XSMPPlugin plugin, Mode mode) {
        this.plugin = plugin;
        this.mode = mode;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            Text.send(sender, "<prefix><red>Commande réservée aux joueurs. <gray>(Console : /xsmp homes)");
            return true;
        }
        HomeManager hm = plugin.homes();
        if (!hm.allowed(player)) {
            Text.send(player, "<prefix><red>Tu n'as pas la permission d'utiliser les homes.");
            return true;
        }
        String arg = String.join(" ", args).strip();
        switch (mode) {
            case LIST -> {
                if (arg.isEmpty() || !player.hasPermission(Perms.ADMIN)) {
                    new HomesMenu(plugin, player, player.getUniqueId()).open();
                    return true;
                }
                // Admin : /homes <joueur> ouvre les homes de ce joueur
                for (UUID id : hm.owners()) {
                    if (hm.ownerName(id).equalsIgnoreCase(arg)) {
                        new HomesMenu(plugin, player, id).open();
                        return true;
                    }
                }
                Text.send(player, "<prefix><red><white>" + Text.escape(arg) + "</white> n'a aucun home.");
            }
            case HOME -> home(player, hm, arg);
            case SET -> {
                String name = arg.isEmpty() ? HomeManager.DEFAULT_NAME : arg;
                boolean existed = hm.find(player.getUniqueId(), name) != null;
                String error = hm.set(player, name);
                if (error != null) {
                    Text.send(player, "<prefix><red>" + Text.escape(error));
                    return true;
                }
                Home h = hm.find(player.getUniqueId(), name);
                String shown = Text.escape(h == null ? name : h.name());
                if (existed) {
                    Text.send(player, "<prefix><gray>Home <#ffd27f>" + shown + "</#ffd27f> déplacé ici.");
                } else {
                    Text.send(player, "<prefix><green>Home <#ffd27f>" + shown + "</#ffd27f> posé ici. <dark_gray>("
                            + hm.count(player.getUniqueId()) + "/" + limitLabel(hm, player) + ") <gray>Pour y revenir : <white>/home"
                            + (hm.count(player.getUniqueId()) > 1 ? " " + Text.escape(h == null ? name : h.id()) : ""));
                }
                player.playSound(player.getLocation(), org.bukkit.Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.2f);
            }
            case DELETE -> {
                if (arg.isEmpty()) {
                    Text.send(player, "<prefix><red>Usage : <white>/" + label + " <nom></white>" + list(hm, player));
                    return true;
                }
                Home h = hm.find(player.getUniqueId(), arg);
                if (h == null) {
                    Text.send(player, "<prefix><red>Aucun home « <white>" + Text.escape(arg) + "</white> »." + list(hm, player));
                    return true;
                }
                String error = hm.delete(player.getUniqueId(), h);
                Text.send(player, error != null ? "<prefix><red>" + Text.escape(error)
                        : "<prefix><gray>Home <white>" + Text.escape(h.name()) + "</white> supprimé.");
            }
        }
        return true;
    }

    private void home(Player player, HomeManager hm, String arg) {
        List<Home> homes = hm.homes(player.getUniqueId());
        if (arg.isEmpty()) {
            if (homes.isEmpty()) {
                Text.send(player, "<prefix><gray>Tu n'as pas encore de home. Pose-en un avec <white>/sethome [nom]</white>.");
                return;
            }
            if (homes.size() > 1) {
                new HomesMenu(plugin, player, player.getUniqueId()).open();
                return;
            }
            teleport(player, hm, homes.getFirst());
            return;
        }
        Home h = hm.find(player.getUniqueId(), arg);
        if (h == null) {
            Text.send(player, "<prefix><red>Aucun home « <white>" + Text.escape(arg) + "</white> »." + list(hm, player));
            return;
        }
        teleport(player, hm, h);
    }

    private static void teleport(Player player, HomeManager hm, Home h) {
        String error = hm.teleport(player, h);
        if (error != null) {
            Text.send(player, "<prefix><red>" + Text.escape(error));
        }
    }

    private static String list(HomeManager hm, Player player) {
        List<Home> homes = hm.homes(player.getUniqueId());
        if (homes.isEmpty()) {
            return " <gray>Tu n'as aucun home.";
        }
        List<String> names = new ArrayList<>();
        for (Home h : homes) {
            names.add("<white>" + Text.escape(h.id()));
        }
        return " <gray>Tes homes : " + String.join("<dark_gray>, ", names);
    }

    static String limitLabel(HomeManager hm, Player player) {
        int limit = hm.limit(player);
        return limit >= HomeManager.HARD_MAX ? "∞" : String.valueOf(limit);
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (!(sender instanceof Player player) || args.length != 1 || !plugin.homes().allowed(player)) {
            return List.of();
        }
        String start = args[0].toLowerCase(Locale.ROOT);
        List<String> options = new ArrayList<>();
        if (mode == Mode.LIST) {
            if (player.hasPermission(Perms.ADMIN)) {
                for (UUID id : plugin.homes().owners()) {
                    String name = plugin.homes().ownerName(id);
                    if (name.toLowerCase(Locale.ROOT).startsWith(start)) {
                        options.add(name);
                    }
                }
            }
            return options;
        }
        for (Home h : plugin.homes().homes(player.getUniqueId())) {
            if (h.id().startsWith(start)) {
                options.add(h.id());
            }
        }
        return options;
    }
}
