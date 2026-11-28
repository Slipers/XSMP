package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * /invsee &lt;joueur&gt; [ender] : regarder l'inventaire (armure et main secondaire comprises) ou le coffre de l'Ender
 * d'un joueur connecté. Sans la permission xsmp.invsee.edit, on regarde sans pouvoir rien toucher.
 */
public final class InvseeCommand implements TabExecutor, Listener {

    public static final String EDIT = "xsmp.invsee.edit";

    /** Joueurs qui regardent un inventaire en lecture seule. */
    private final Set<UUID> readOnly = new HashSet<>();

    public InvseeCommand(XSMPPlugin plugin) {
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player viewer)) {
            Text.send(sender, "<prefix><red>Réservé aux joueurs.");
            return true;
        }
        if (args.length < 1) {
            Text.send(sender, "<prefix><red>Usage : /" + label + " " + Text.escape("<joueur>") + " [ender]");
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            target = Bukkit.getPlayer(args[0]);
        }
        if (target == null) {
            Text.send(sender, "<prefix><red>" + Text.escape(args[0]) + " n'est pas connecté.");
            return true;
        }
        boolean ender = args.length >= 2 && List.of("ender", "ec", "enderchest").contains(args[1].toLowerCase(Locale.ROOT));
        boolean edit = viewer.hasPermission(EDIT);
        viewer.openInventory(ender ? target.getEnderChest() : target.getInventory());
        // Après openInventory : la fermeture de l'ancien inventaire a déjà retiré l'ancien état
        if (edit) {
            readOnly.remove(viewer.getUniqueId());
        } else {
            readOnly.add(viewer.getUniqueId());
        }
        Text.send(viewer, "<prefix><gray>" + (ender ? "Coffre de l'Ender" : "Inventaire") + " de <white>" + Text.escape(target.getName()) + "</white>"
                + (edit ? "" : " <dark_gray>(lecture seule)") + "."
                + (ender ? "" : " <click:run_command:'/" + label + " " + target.getName() + " ender'><hover:show_text:'<gray>Voir son coffre de l\\'Ender'>"
                + "<light_purple>[Ender chest]</light_purple></hover></click>"));
        return true;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        if (readOnly.contains(event.getWhoClicked().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent event) {
        if (readOnly.contains(event.getWhoClicked().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        readOnly.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        readOnly.remove(event.getPlayer().getUniqueId());
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            List<String> names = new ArrayList<>();
            Bukkit.getOnlinePlayers().forEach(p -> names.add(p.getName()));
            return XsmpCommand.filter(names, args[0]);
        }
        if (args.length == 2) {
            return XsmpCommand.filter(List.of("ender"), args[1]);
        }
        return List.of();
    }
}
