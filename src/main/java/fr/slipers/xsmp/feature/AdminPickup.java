package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.PlayerPickupArrowEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * /xsmp pickup on|off : un admin peut arrêter de ramasser les objets au sol (pratique pour inspecter
 * un coffre de mort ou une base sans prendre le stuff). Réglage personnel, gardé après déconnexion.
 */
public final class AdminPickup implements Listener {

    private static final long HINT_EVERY_MS = 10_000;

    private final NamespacedKey key;
    private final Map<UUID, Long> lastHint = new HashMap<>();

    public AdminPickup(XSMPPlugin plugin) {
        this.key = new NamespacedKey(plugin, "pickup_off");
    }

    /** true si le joueur ramasse les objets (le cas normal). */
    public boolean enabled(Player p) {
        return !p.getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    public void set(Player p, boolean enabled) {
        if (enabled) {
            p.getPersistentDataContainer().remove(key);
        } else {
            p.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        }
        lastHint.remove(p.getUniqueId());
    }

    /** Coupé seulement pour les admins : un joueur qui perd son rang ramasse à nouveau normalement. */
    private boolean blocked(Player p) {
        return !enabled(p) && p.hasPermission(Perms.ADMIN);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player p && blocked(p)) {
            event.setCancelled(true);
            hint(p);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onArrow(PlayerPickupArrowEvent event) {
        if (blocked(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastHint.remove(event.getPlayer().getUniqueId());
    }

    /** Petit rappel dans la barre d'action quand un objet n'est pas ramassé (au plus toutes les 10 s). */
    private void hint(Player p) {
        long now = System.currentTimeMillis();
        Long last = lastHint.get(p.getUniqueId());
        if (last != null && now - last < HINT_EVERY_MS) {
            return;
        }
        lastHint.put(p.getUniqueId(), now);
        p.sendActionBar(Text.mm("<gray>Ramassage coupé <dark_gray>· <yellow>/xsmp pickup on</yellow> <gray>pour le réactiver"));
    }
}
