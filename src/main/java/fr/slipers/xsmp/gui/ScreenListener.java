package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import net.kyori.adventure.key.Key;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

/** Reçoit les clics sur les boutons des menus vanilla ({@code xsmp:m/<écran>/<bouton>}). */
public final class ScreenListener implements Listener {

    private final XSMPPlugin plugin;

    public ScreenListener(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onClick(PlayerCustomClickEvent event) {
        Key id = event.getIdentifier();
        if (!Screen.NAMESPACE.equals(id.namespace()) || !id.value().startsWith("m/")) {
            return;
        }
        if (!(event.getCommonConnection() instanceof PlayerGameConnection connection)) {
            return;
        }
        String[] parts = id.value().split("/");
        if (parts.length != 3) {
            return;
        }
        int screen;
        int button;
        try {
            screen = Integer.parseInt(parts[1]);
            button = Integer.parseInt(parts[2]);
        } catch (NumberFormatException e) {
            return;
        }
        Player player = connection.getPlayer();
        DialogResponseView view = event.getDialogResponseView();
        if (Bukkit.isPrimaryThread()) {
            Screen.dispatch(player, screen, button, view);
        } else {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) {
                    Screen.dispatch(player, screen, button, view);
                }
            });
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Screen.forget(event.getPlayer().getUniqueId());
    }
}
