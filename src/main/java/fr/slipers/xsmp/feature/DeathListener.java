package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Locations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;

/**
 * Envoie en privé au joueur les coordonnées de sa mort.
 */
public final class DeathListener implements Listener {

    private final XSMPPlugin plugin;

    public DeathListener(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        if (!plugin.getConfig().getBoolean("death-coords.enabled", true)) {
            return;
        }
        Player player = event.getPlayer();
        Location loc = player.getLocation();
        String coords = Locations.coords(loc);
        String dimColor = Locations.dimensionColor(loc.getWorld());
        Text.send(player, "<prefix><red>☠</red> <white>Tu es mort en <gold>" + coords + "</gold> <" + dimColor + ">("
                + Locations.dimension(loc.getWorld()) + ")</" + dimColor + "></white> " + Locations.copyButton(coords)
                + " <dark_gray>• /mort pour les revoir");
    }
}
