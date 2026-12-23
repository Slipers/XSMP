package fr.slipers.xsmp.boss;

import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Toutes les créatures au modèle 3D en jeu, et les événements de leurs corps invisibles. */
public final class Creatures implements Listener {

    private static final Map<UUID, Creature> LIVE = new HashMap<>();

    static void add(Creature c) {
        LIVE.put(c.body().getUniqueId(), c);
    }

    static void forget(Creature c) {
        LIVE.remove(c.body().getUniqueId());
    }

    /** La créature dont c'est le corps (null : un mob ordinaire). */
    public static Creature of(Entity e) {
        return e == null ? null : LIVE.get(e.getUniqueId());
    }

    public static Collection<Creature> all() {
        return List.copyOf(LIVE.values());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        Creature c = of(event.getEntity());
        if (c != null) {
            c.onDamage(event);
        }
        // Le corps n'a plus d'intelligence, mais par prudence : aucun coup qui ne vienne pas d'un geste du modèle
        if (event instanceof EntityDamageByEntityEvent by && event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK && !event.isCancelled()) {
            Creature from = of(by.getDamager());
            if (from != null && !from.striking()) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDeath(EntityDeathEvent event) {
        if (of(event.getEntity()) != null) {
            event.getDrops().clear();
            event.setDroppedExp(0);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetEvent event) {
        if (of(event.getEntity()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCombust(EntityCombustEvent event) {
        if (of(event.getEntity()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTransform(EntityTransformEvent event) {
        if (of(event.getEntity()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onLeash(PlayerLeashEntityEvent event) {
        if (of(event.getEntity()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteract(PlayerInteractEntityEvent event) {
        if (of(event.getRightClicked()) != null) {
            event.setCancelled(true);
        }
    }
}
