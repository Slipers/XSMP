package fr.slipers.xsmp.boss;

import fr.slipers.xsmp.rig.Rig;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Un projectile au modèle 3D (tablette, éclat, braise) : il avance, peut suivre un peu sa cible, s'arrête sur un mur, un
 * joueur ou un bouclier levé.
 */
public final class Bolt {

    /**
     * @param model objet du pack ; {@code size} : son agrandissement
     * @param homing de combien il corrige sa route à chaque tick (0 : tout droit)
     * @param gravity chute par tick (0 : aucune)
     * @param blast rayon des dégâts à l'arrivée (0 : seulement le joueur touché)
     */
    public record Spec(String model, double size, double damage, double homing, double gravity, double blast, int life, Particle trail, Sound impact, PotionEffect effect) {
    }

    private final Field field;
    private final Creature owner;
    private final Spec spec;
    private final Player target;
    private final ItemDisplay display;
    private final Vector at;
    private final Vector velocity;
    private int age;

    public Bolt(Field field, Creature owner, Spec spec, Location from, Vector velocity, Player target) {
        this.field = field;
        this.owner = owner;
        this.spec = spec;
        this.target = target;
        this.at = from.toVector();
        this.velocity = velocity.clone();
        this.display = from.getWorld().spawn(new Location(from.getWorld(), from.getX(), from.getY(), from.getZ(), 0, 0), ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.addScoreboardTag(Rig.TAG);
            d.setItemStack(Rig.item(spec.model(), null));
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            d.setBillboard(Display.Billboard.FIXED);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setTeleportDuration(2);
            d.setInterpolationDuration(2);
            d.setTransformation(turn(0));
            field.tag(d);
        });
    }

    /** Pointe vers où il va, en tournant sur lui-même. */
    private Transformation turn(int t) {
        float s = (float) spec.size();
        Vector3f dir = velocity.toVector3f();
        if (dir.lengthSquared() < 1.0E-6f) {
            dir.set(0, 0, 1);
        }
        Quaternionf q = new Quaternionf().rotationTo(new Vector3f(0, 0, 1), dir.normalize()).rotateZ(t * 0.35f);
        return new Transformation(new Vector3f(), q, new Vector3f(s, s, s), new Quaternionf());
    }

    /** Un tick de vol ; faux quand il a fini. */
    public boolean tick() {
        if (!display.isValid()) {
            return false;
        }
        age++;
        World w = display.getWorld();
        if (age > spec.life()) {
            pop(w);
            return false;
        }
        if (spec.homing() > 0 && target != null && target.isOnline() && !target.isDead() && target.getWorld() == w) {
            double speed = velocity.length();
            Vector want = target.getLocation().add(0, 1.1, 0).toVector().subtract(at);
            if (want.lengthSquared() > 0.01) {
                velocity.add(want.normalize().multiply(speed * spec.homing())).normalize().multiply(speed);
            }
        }
        velocity.setY(velocity.getY() - spec.gravity());
        // Avance par petits pas : ni mur ni joueur sautés
        int steps = (int) Math.max(1, Math.ceil(velocity.length() / 0.35));
        Vector step = velocity.clone().multiply(1.0 / steps);
        for (int i = 0; i < steps; i++) {
            at.add(step);
            if (!w.getBlockAt(at.getBlockX(), at.getBlockY(), at.getBlockZ()).isPassable()) {
                at.subtract(step);
                hit(w, null);
                return false;
            }
            for (Player p : field.fighters()) {
                if (p.getWorld() == w && Fx.vulnerable(p) && p.getBoundingBox().expand(0.25).contains(at)) {
                    hit(w, p);
                    return false;
                }
            }
        }
        display.teleport(new Location(w, at.getX(), at.getY(), at.getZ(), 0, 0));
        if (age % 2 == 0) {
            display.setInterpolationDelay(0);
            display.setTransformation(turn(age));
        }
        if (spec.trail() != null) {
            w.spawnParticle(spec.trail(), at.getX(), at.getY(), at.getZ(), 1, 0.05, 0.05, 0.05, 0);
        }
        return true;
    }

    private void hit(World w, Player direct) {
        if (spec.blast() > 0) {
            w.spawnParticle(Particle.EXPLOSION, at.getX(), at.getY(), at.getZ(), 1);
            for (Player p : field.fighters()) {
                if (p.getWorld() == w && Fx.vulnerable(p) && p.getLocation().add(0, 0.9, 0).toVector().distance(at) <= spec.blast()) {
                    damage(p);
                }
            }
        } else if (direct != null) {
            damage(direct);
        }
        pop(w);
    }

    private void damage(Player p) {
        double before = p.getHealth() + p.getAbsorptionAmount();
        p.damage(spec.damage(), DamageSource.builder(DamageType.MOB_PROJECTILE).withCausingEntity(owner.body()).withDirectEntity(display)
                .withDamageLocation(display.getLocation()).build());
        if (spec.effect() != null && p.getHealth() + p.getAbsorptionAmount() < before && !p.isDead()) {
            p.addPotionEffect(spec.effect());
        }
    }

    private void pop(World w) {
        if (spec.trail() != null) {
            w.spawnParticle(spec.trail(), at.getX(), at.getY(), at.getZ(), 12, 0.2, 0.2, 0.2, 0.05);
        }
        if (spec.impact() != null) {
            w.playSound(new Location(w, at.getX(), at.getY(), at.getZ()), spec.impact(), 1f, 1f);
        }
        display.remove();
    }

    public void remove() {
        display.remove();
    }
}
