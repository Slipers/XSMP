package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.gui.ProfilesMenu;
import fr.slipers.xsmp.profile.ProfileManager;
import fr.slipers.xsmp.util.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * /profile : menu des profils d'inventaire ; /profile &lt;nom&gt; pour en changer ; /profile sauver.
 */
public final class ProfileCommand implements TabExecutor {

    private final XSMPPlugin plugin;

    public ProfileCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            Text.send(sender, "<prefix><red>Commande réservée aux joueurs.");
            return true;
        }
        ProfileManager pm = plugin.profiles();
        if (!pm.allowed(player)) {
            Text.send(player, "<prefix><red>Tu n'as pas la permission d'utiliser les profils.");
            return true;
        }
        if (args.length == 0) {
            new ProfilesMenu(plugin, player).open();
            return true;
        }
        String arg = String.join(" ", args).strip();
        String lower = arg.toLowerCase(Locale.ROOT);
        if (lower.equals("sauver") || lower.equals("save") || lower.equals("sauvegarder")) {
            String error = pm.save(player);
            Text.send(player, error != null ? "<prefix><red>" + Text.escape(error)
                    : "<prefix><green>Profil <white>" + Text.escape(pm.activeName(player)) + "</white> sauvegardé.");
            return true;
        }
        if (lower.equals("liste") || lower.equals("list")) {
            List<String> names = new ArrayList<>();
            for (ProfileManager.Profile pr : pm.profiles(player)) {
                names.add((pm.isActive(player, pr) ? "<#7bed9f>" : "<white>") + Text.escape(pr.name()) + "</*>");
            }
            Text.send(player, "<prefix><gray>Tes profils : " + String.join("<dark_gray>, ", names));
            return true;
        }
        ProfileManager.Profile target = pm.find(player, arg);
        if (target == null) {
            Text.send(player, "<prefix><red>Aucun profil « <white>" + Text.escape(arg) + "</white> ». <gray>Tape <white>/" + label
                    + "</white> pour les voir ou en créer un.");
            return true;
        }
        String error = pm.switchTo(player, target);
        if (error != null) {
            Text.send(player, "<prefix><red>" + Text.escape(error));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (!(sender instanceof Player player) || !plugin.profiles().allowed(player) || args.length != 1) {
            return List.of();
        }
        List<String> options = new ArrayList<>();
        for (ProfileManager.Profile pr : plugin.profiles().profiles(player)) {
            options.add(pr.id());
        }
        options.add("sauver");
        options.add("liste");
        String start = args[0].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.startsWith(start)).toList();
    }
}
