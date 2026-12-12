package fr.slipers.xsmp.feature;

import com.destroystokyo.paper.event.entity.EntityKnockbackByEntityEvent;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import io.papermc.paper.event.player.PlayerFailMoveEvent;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Recul démesuré (/kb, jusqu'à Recul 255) : fait en sorte que la victime parte vraiment.
 *
 * <p>Tel quel, Recul 255 pousse à 127 blocs par tick : le serveur juge le joueur « trop rapide » et le ramène sur
 * place, ou doit charger d'un coup des centaines de chunks. On limite donc la vitesse à ce que le terrain déjà chargé
 * permet, on ajoute de la hauteur selon le niveau, et on laisse passer la victime le temps du vol.
 */
public final class BigKnockback implements Listener {

    public static final String PERM = "xsmp.knockback";
    public static final int MAX_LEVEL = 255;
    /** Niveau le plus haut qu'on obtient normalement en jeu. */
    static final int NORMAL_LEVEL = 2;

    /** Vitesse horizontale donnée par Recul II, en blocs par tick. */
    private static final double NORMAL_SPEED = 1.0;
    /** En l'air, la vitesse baisse de 9 % par tick : on parcourt en tout vitesse / 0,09. */
    private static final double DRAG = 0.09;
    private static final double MAX_DISTANCE = 400;
    private static final double LOADED_MARGIN = 32;
    private static final long FLIGHT_MS = 8000;

    /** Joueurs projetés : fin du vol au plus tard. */
    private final Map<UUID, Long> flying = new HashMap<>();

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onKnockback(EntityKnockbackByEntityEvent event) {
        if (event.getCause() != EntityKnockbackEvent.Cause.ENTITY_ATTACK || !(event.getHitBy() instanceof Player attacker)) {
            return;
        }
        int level = attacker.getInventory().getItemInMainHand().getEnchantmentLevel(Enchantment.KNOCKBACK);
        if (level <= NORMAL_LEVEL) {
            return;
        }
        LivingEntity victim = event.getEntity();
        // L'événement donne ce qui s'ajoute à la vitesse actuelle : on raisonne sur la vitesse finale
        Vector before = victim.getVelocity();
        Vector after = before.clone().add(event.getKnockback());
        double speed = Math.hypot(after.getX(), after.getZ());
        if (speed < 1.0E-4) {
            return;
        }
        Vector direction = new Vector(after.getX() / speed, 0, after.getZ() / speed);
        if (!attacker.hasPermission(PERM)) {
            // L'arme est passée dans d'autres mains : elle redevient une arme Recul II
            event.setKnockback(direction.multiply(Math.min(speed, NORMAL_SPEED)).setY(after.getY()).subtract(before));
            return;
        }
        double reached = speed(speed, loadedDistance(victim.getLocation(), direction));
        event.setKnockback(direction.multiply(reached).setY(lift(level)).subtract(before));
        if (victim instanceof Player player) {
            flying.put(player.getUniqueId(), System.currentTimeMillis() + FLIGHT_MS);
        }
        if (reached > NORMAL_SPEED) { // un coup donne deux poussées : celle du coup puis celle de Recul
            victim.getWorld().playSound(victim.getLocation(), Sound.ENTITY_WIND_CHARGE_WIND_BURST, 1.2f, 0.7f);
        }
    }

    /** Le serveur ne ramène pas en arrière un joueur projeté. */
    @EventHandler(ignoreCancelled = true)
    public void onFailMove(PlayerFailMoveEvent event) {
        if (event.getFailReason() == PlayerFailMoveEvent.FailReason.MOVED_TOO_QUICKLY && isFlying(event.getPlayer())) {
            event.setAllowed(true);
        }
    }

    /** L'atterrissage qui suit ne fait pas de dégâts de chute. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onLanding(EntityDamageEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.FALL && event.getEntity() instanceof Player p && isFlying(p)) {
            event.setCancelled(true);
            flying.remove(p.getUniqueId());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        flying.remove(event.getPlayer().getUniqueId());
    }

    private boolean isFlying(Player p) {
        Long until = flying.get(p.getUniqueId());
        if (until == null) {
            return false;
        }
        if (System.currentTimeMillis() > until) {
            flying.remove(p.getUniqueId());
            return false;
        }
        return true;
    }

    /** Distance de terrain déjà chargé devant la victime, marge comprise. */
    private static double loadedDistance(Location from, Vector direction) {
        World world = from.getWorld();
        double distance = 0;
        while (distance < MAX_DISTANCE) {
            double next = distance + 8;
            int x = (int) Math.floor(from.getX() + direction.getX() * next) >> 4;
            int z = (int) Math.floor(from.getZ() + direction.getZ() * next) >> 4;
            if (!world.isChunkLoaded(x, z)) {
                break;
            }
            distance = next;
        }
        return Math.max(0, distance - LOADED_MARGIN);
    }

    /** Vitesse horizontale : celle du jeu, sans dépasser le terrain chargé (mais au moins celle de Recul II). */
    static double speed(double vanilla, double loadedDistance) {
        return Math.min(vanilla, Math.max(NORMAL_SPEED, loadedDistance * DRAG));
    }

    /** Vitesse verticale : 0,4 (normal) à Recul II, 2 (une vingtaine de blocs de haut) à Recul 255. */
    static double lift(int level) {
        int capped = Math.max(NORMAL_LEVEL, Math.min(MAX_LEVEL, level));
        return 0.4 + 1.6 * (capped - NORMAL_LEVEL) / (MAX_LEVEL - NORMAL_LEVEL);
    }
}
