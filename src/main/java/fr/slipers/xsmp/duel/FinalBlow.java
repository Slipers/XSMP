package fr.slipers.xsmp.duel;

import fr.slipers.xsmp.XSMPPlugin;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.ServerTickManager;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

/**
 * Le coup final au ralenti, en direct : au moment même du dernier coup, le temps du serveur ralentit (comme
 * {@code /tick rate}), le corps du perdant est projeté puis s'écroule, et la vitesse revient peu à peu. Le temps n'est
 * ralenti que si aucun autre duel ne se joue (sinon le corps tombe à vitesse normale).
 */
final class FinalBlow {

    /** Le corps du perdant (un mannequin à son image). */
    static final String TAG = "xsmp_corps";
    /** Posée tant que le serveur est ralenti : au redémarrage du plugin, on remet la vitesse normale. */
    static final String PROP_SLOWED = "xsmp.duels.ralenti";

    private static final float SLOW = 4f;
    /** Ticks du serveur : ralenti plein, puis on revient vers la vitesse normale, puis la fin du duel. */
    private static final int HOLD = 10;
    private static final int END = 24;

    /** Le perdant juste avant de passer spectateur : où il était, d'où venait le coup, son apparence. */
    record Fall(Location at, Vector push, ResolvableProfile profile, Component name, ItemStack[] outfit) {

        static Fall of(LivingEntity body, ResolvableProfile profile, Component name, Location from) {
            Location at = body.getLocation();
            Vector push = new Vector(0, 0.25, 0);
            if (from != null && from.getWorld() == at.getWorld()) {
                Vector away = at.toVector().subtract(from.toVector()).setY(0);
                if (away.lengthSquared() > 1.0E-4) {
                    push = away.normalize().multiply(0.6).setY(0.42);
                }
            }
            ItemStack[] outfit = new ItemStack[6];
            EntityEquipment eq = body.getEquipment();
            if (eq != null) {
                outfit = new ItemStack[]{copy(eq.getHelmet()), copy(eq.getChestplate()), copy(eq.getLeggings()), copy(eq.getBoots()),
                        copy(eq.getItemInMainHand()), copy(eq.getItemInOffHand())};
            }
            return new Fall(at, push, profile, name, outfit);
        }

        private static ItemStack copy(ItemStack item) {
            return item == null || item.isEmpty() ? null : item.clone();
        }
    }

    private final XSMPPlugin plugin;
    private final Match match;
    private Mannequin corpse;
    private BukkitTask task;
    private float before = -1;
    private int ticks;

    FinalBlow(XSMPPlugin plugin, Match match) {
        this.plugin = plugin;
        this.match = match;
    }

    /** À la fin d'un plugin arrêté en plein ralenti : vitesse normale. */
    static void recover() {
        if (System.getProperty(PROP_SLOWED) != null) {
            System.clearProperty(PROP_SLOWED);
            try {
                Bukkit.getServerTickManager().setTickRate(20f);
            } catch (Throwable ignored) {
                // tant pis
            }
        }
    }

    void start(Fall fall, boolean slowTime, Runnable then) {
        if (fall != null && fall.at().getWorld() != null) {
            try {
                corpse = spawn(fall);
            } catch (Throwable t) {
                corpse = null;
            }
        }
        if (slowTime) {
            ServerTickManager tm = Bukkit.getServerTickManager();
            if (!tm.isFrozen() && !tm.isSprinting() && tm.getTickRate() == 20f) {
                before = tm.getTickRate();
                System.setProperty(PROP_SLOWED, "true");
                tm.setTickRate(SLOW);
            }
        }
        for (Player p : match.members()) {
            p.playSound(p, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.6f);
            p.playSound(p, Sound.ITEM_TRIDENT_THUNDER, 0.5f, 1.4f);
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            try {
                step(then);
            } catch (Throwable t) {
                stop();
                then.run();
            }
        }, 1L, 1L);
    }

    private Mannequin spawn(Fall fall) {
        World w = fall.at().getWorld();
        Mannequin m = w.spawn(fall.at(), Mannequin.class, x -> {
            x.setPersistent(false);
            x.addScoreboardTag(TAG);
            x.setSilent(true);
            x.setCollidable(false);
            x.setCanPickupItems(false);
            x.setDescription(null);
            x.setProfile(fall.profile());
            x.customName(fall.name());
            x.setCustomNameVisible(true);
            EntityEquipment eq = x.getEquipment();
            ItemStack[] o = fall.outfit();
            eq.setHelmet(o[0]);
            eq.setChestplate(o[1]);
            eq.setLeggings(o[2]);
            eq.setBoots(o[3]);
            eq.setItemInMainHand(o[4]);
            eq.setItemInOffHand(o[5]);
        });
        m.setVelocity(fall.push());
        m.playHurtAnimation(0);
        w.spawnParticle(Particle.CRIT, fall.at().clone().add(0, 1, 0), 30, 0.3, 0.5, 0.3, 0.4);
        return m;
    }

    private void step(Runnable then) {
        ticks++;
        if (ticks == 2 && corpse != null && corpse.isValid()) {
            corpse.setHealth(0); // il s'écroule comme dans le jeu, au ralenti
        }
        if (before > 0) {
            ServerTickManager tm = Bukkit.getServerTickManager();
            if (ticks == HOLD) {
                tm.setTickRate(8f);
            } else if (ticks == HOLD + 3) {
                tm.setTickRate(13f);
            } else if (ticks == HOLD + 5) {
                restore();
            }
        }
        if (ticks >= END) {
            stop();
            then.run();
        }
    }

    private void restore() {
        if (before > 0) {
            Bukkit.getServerTickManager().setTickRate(before);
            before = -1;
            System.clearProperty(PROP_SLOWED);
        }
    }

    void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        restore();
        if (corpse != null) {
            if (corpse.isValid()) {
                corpse.remove();
            }
            corpse = null;
        }
    }
}
