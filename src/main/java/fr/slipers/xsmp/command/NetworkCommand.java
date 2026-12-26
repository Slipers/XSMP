package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.net.Network;
import fr.slipers.xsmp.util.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/** /lobby et /serveur : changer de serveur sur le réseau (proxy Velocity avec XSMP). */
final class NetworkCommand implements TabExecutor {

    private final XSMPPlugin plugin;
    private final boolean toLobby;

    NetworkCommand(XSMPPlugin plugin, boolean toLobby) {
        this.plugin = plugin;
        this.toLobby = toLobby;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player p)) {
            Text.send(sender, "<prefix><red>Réservé aux joueurs.");
            return true;
        }
        Network net = plugin.network();
        if (net == null || !net.active()) {
            Text.send(p, "<prefix><gray>Ce serveur n'est pas relié à un réseau (proxy Velocity avec XSMP).");
            return true;
        }
        Network.ServerEntry target;
        if (toLobby) {
            target = net.servers().stream().filter(Network.ServerEntry::lobby).findFirst().orElse(null);
        } else if (args.length > 0) {
            target = net.servers().stream().filter(s -> s.name().equalsIgnoreCase(args[0]) || s.display().equalsIgnoreCase(args[0]))
                    .findFirst().orElse(null);
        } else {
            target = net.servers().stream().filter(s -> !s.lobby()).findFirst().orElse(null);
        }
        if (target == null) {
            Text.send(p, "<prefix><red>" + (toLobby ? "Aucun lobby sur le réseau." : "Serveur introuvable."));
            return true;
        }
        if (target.name().equals(net.self())) {
            Text.send(p, "<prefix><gray>Tu y es déjà.");
            return true;
        }
        if (!target.up()) {
            Text.send(p, "<prefix><red>" + Text.escape(target.display()) + " ne répond pas pour le moment.");
            return true;
        }
        if (toLobby) {
            net.stay(p); // il a choisi d'y aller : pas de retour automatique
        } else {
            // Au lobby, pas encore accepté sur le SMP : comme le bouton du menu, le formulaire (ou le suivi)
            var gate = plugin.applications() == null ? null : plugin.applications().gate(p);
            if (gate != null) {
                if (gate.action() != null) {
                    gate.action().run();
                } else {
                    Text.send(p, "<prefix>" + gate.tip());
                }
                return true;
            }
        }
        Text.send(p, "<prefix><gray>Direction <white>" + Text.escape(target.display()) + "</white>...");
        net.connect(p, target.name());
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        Network net = plugin.network();
        if (toLobby || args.length != 1 || net == null) {
            return List.of();
        }
        return XsmpCommand.filter(net.servers().stream().filter(s -> !s.lobby()).map(Network.ServerEntry::name).toList(), args[0]);
    }
}
