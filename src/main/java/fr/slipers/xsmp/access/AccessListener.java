package fr.slipers.xsmp.access;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;

public final class AccessListener implements Listener {

    private final XSMPPlugin plugin;

    public AccessListener(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        AccessManager access = plugin.access();
        if (access.isOpen() || access.isAllowed(event.getUniqueId(), event.getName())) {
            return;
        }
        event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_WHITELIST, access.kickMessage("join-denied", access.now()));
        plugin.getLogger().info(event.getName() + " a essayé de se connecter, refusé (serveur fermé).");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (plugin.data().whitelist().updateIdentity(player.getUniqueId(), player.getName())) {
            plugin.data().save();
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            plugin.access().sendJoinInfo(player);
            if (player.hasPermission(Perms.ADMIN)) {
                plugin.updater().notifyAdmin(player);
            }
        }, 40L);
    }

    @EventHandler
    public void onPing(PaperServerListPingEvent event) {
        if (plugin.getConfig().getBoolean("access.motd.enabled", true)) {
            event.motd(plugin.access().motd());
        }
        org.bukkit.util.CachedServerIcon icon = plugin.serverIcon().icon();
        if (icon != null) {
            event.setServerIcon(icon);
        }
    }
}
