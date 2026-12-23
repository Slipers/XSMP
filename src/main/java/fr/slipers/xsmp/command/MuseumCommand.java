package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.dungeon.Halls;
import fr.slipers.xsmp.util.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/** {@code /musee} : visiter le musée des premières découvertes. */
public final class MuseumCommand implements TabExecutor {

    private final XSMPPlugin plugin;

    public MuseumCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Commande réservée aux joueurs.");
        } else if (plugin.museum() == null) {
            Text.send(p, "<prefix><gray>Le musée est sur le SMP.");
        } else {
            String no = plugin.dungeons().halls().visit(p, Halls.Hall.MUSEUM);
            if (no != null) {
                Text.send(p, "<prefix><red>" + no);
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        return List.of();
    }
}
