package fr.slipers.xsmp.boss;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.rig.Anims;
import fr.slipers.xsmp.rig.Frame;
import fr.slipers.xsmp.rig.Rig;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.function.Consumer;

/**
 * Une créature au modèle 3D : un mob invisible et muet, sans sa propre intelligence (c'est {@link #think} qui décide),
 * porte un {@link Rig}. Cette classe s'occupe du corps, de la marche, des gestes et de la mort ; chaque créature apporte
 * ses attaques.
 */
public abstract class Creature {

    /** Corps invisible : quel mob, quelle taille, quelle force. */
    public record Body(Class<? extends Mob> type, double bodyScale, double health, double speed, double armor, double knockback, float modelScale) {
    }

    protected final XSMPPlugin plugin;
    protected final Field field;
    protected final Mob body;
    protected final Rig rig;
    /** Au-delà de 1000 points de vie (limite du jeu), les coups reçus sont réduits d'autant. */
    private static final double CAP = 1000;
    private final double toughness;
    private final Frame.Animator animator;

    protected int tick;
    protected Player target;
    protected boolean rage;
    private String act = "";
    private int actTick;
    private int actLength;
    private double walk;
    private double pace;
    private Location last;
    private int flash;
    private int dying = -1;
    private int deathLength = 20;
    private boolean finished;
    private boolean killed;
    private boolean striking;
    private boolean asleep;
    private Location goal;
    private int repath;

    protected Creature(XSMPPlugin plugin, Field field, String model, Location at, Body spec, Consumer<Mob> setup) {
        this.plugin = plugin;
        this.field = field;
        this.toughness = Math.max(1, spec.health() / CAP);
        this.animator = Anims.of(model);
        this.body = spawnBody(at, spec, setup);
        this.rig = new Rig(model, at, at.getYaw(), spec.modelScale(), 3, p -> animator.pose(p, new Frame(0, 0, 0, "spawn", 0, 0, 0, false, -1)), d -> {
            d.setViewRange(1.6f);
            d.setBrightness(brightness());
            field.tag(d);
        });
        rig.mount(body);
        Creatures.add(this);
    }

    /** Lumière du modèle : lisible de nuit sans avoir l'air allumé (les yeux et les runes brillent d'eux-mêmes). */
    protected Display.Brightness brightness() {
        return new Display.Brightness(11, 13);
    }

    @SuppressWarnings("deprecation") // setRemoveWhenFarAway
    private Mob spawnBody(Location at, Body spec, Consumer<Mob> setup) {
        Mob mob = at.getWorld().spawn(at, spec.type(), false, m -> {
            m.setInvisible(true);
            m.setSilent(true);
            m.setPersistent(false);
            m.setRemoveWhenFarAway(false);
            m.setCanPickupItems(false);
            m.setCustomNameVisible(false);
            if (m instanceof Ageable a) {
                a.setAdult();
            }
            if (m instanceof Zombie z) {
                z.setShouldBurnInDay(false);
            }
            if (m instanceof IronGolem g) {
                g.setPlayerCreated(false);
            }
            m.getEquipment().clear();
            double health = Math.min(CAP, spec.health());
            set(m, Attribute.MAX_HEALTH, health);
            set(m, Attribute.MOVEMENT_SPEED, spec.speed());
            set(m, Attribute.ARMOR, spec.armor());
            set(m, Attribute.KNOCKBACK_RESISTANCE, spec.knockback());
            set(m, Attribute.EXPLOSION_KNOCKBACK_RESISTANCE, spec.knockback());
            set(m, Attribute.FOLLOW_RANGE, 48);
            set(m, Attribute.SCALE, spec.bodyScale());
            set(m, Attribute.STEP_HEIGHT, 1.1);
            set(m, Attribute.SPAWN_REINFORCEMENTS, 0);
            m.setHealth(health);
            field.tag(m);
            if (setup != null) {
                setup.accept(m);
            }
        });
        Bukkit.getMobGoals().removeAllGoals(mob);
        return mob;
    }

    protected static void set(LivingEntity e, Attribute attribute, double value) {
        AttributeInstance a = e.getAttribute(attribute);
        if (a != null) {
            a.setBaseValue(value);
        }
    }

    // ───────────────────────────── État ─────────────────────────────

    public Mob body() {
        return body;
    }

    public boolean is(Entity e) {
        return e != null && e.getUniqueId().equals(body.getUniqueId());
    }

    /** Tout est fini : la mort jouée jusqu'au bout, ou retirée. */
    public boolean finished() {
        return finished;
    }

    /** Vaincue par quelqu'un (faux : retirée, ou partie avec son tronçon). */
    public boolean killed() {
        return killed;
    }

    /** Un coup de son modèle est en train de partir. */
    boolean striking() {
        return striking;
    }

    public boolean dead() {
        return dying >= 0 || finished;
    }

    public boolean rage() {
        return rage;
    }

    public float progress() {
        return dead() ? 0f : (float) Math.max(0, Math.min(1, body.getHealth() / body.getAttribute(Attribute.MAX_HEALTH).getValue()));
    }

    public Location location() {
        return last != null && dead() ? last.clone() : body.getLocation();
    }

    /** Elle ne bouge ni n'attaque (entrée en scène, attente). */
    public void asleep(boolean asleep) {
        this.asleep = asleep;
    }

    public boolean asleep() {
        return asleep;
    }

    public void remove() {
        rig.remove();
        if (body.isValid()) {
            body.remove();
        }
        finished = true;
        Creatures.forget(this);
    }

    // ───────────────────────────── Tour de jeu ─────────────────────────────

    /** À appeler à chaque tick. */
    public void update() {
        tick();
    }

    protected final void tick() {
        if (finished) {
            return;
        }
        tick++;
        if (dying >= 0) {
            dying++;
            deathTick(dying);
            if (dying % 2 == 0) {
                frame();
            }
            if (dying >= deathLength) {
                remove();
            }
            return;
        }
        if (body.getHealth() <= 0) {
            die();
            return;
        }
        if (!body.isValid()) {
            remove(); // parti avec son tronçon
            return;
        }
        if (!act.isEmpty() && ++actTick >= actLength) {
            act = "";
            actTick = 0;
        }
        measure();
        leash();
        if (!asleep) {
            if (tick % 10 == 0 || !targetable(target)) {
                target = chooseTarget();
            }
            think();
            walkTick();
        }
        if (flash > 0 && --flash == 0) {
            rig.tint(tint());
        }
        if (tick % 2 == 0) {
            frame();
        }
    }

    /** Ce que fait la créature à ce tick : se déplacer, choisir et mener ses attaques. */
    protected abstract void think();

    private void measure() {
        Location l = body.getLocation();
        double step = last == null || last.getWorld() != l.getWorld() ? 0 : Math.hypot(l.getX() - last.getX(), l.getZ() - last.getZ());
        step = Math.min(0.6, step);
        walk += step;
        pace += (Math.min(1, step / Math.max(0.05, stride())) - pace) * 0.25;
        last = l;
    }

    /** Distance par tick à laquelle elle est « en pleine marche ». */
    protected double stride() {
        return 0.12;
    }

    private void frame() {
        float yaw = bodyYaw();
        float look = wrap(body.getLocation().getYaw() - yaw);
        Frame f = new Frame(tick / 20.0, walk, pace, act, actTick / 20.0, dead() ? 0 : look, dead() ? 0 : body.getLocation().getPitch(), rage,
                dying < 0 ? -1 : dying / 20.0);
        rig.frame(yaw, p -> animator.pose(p, f));
    }

    private float bodyYaw() {
        return dead() ? last.getYaw() : body.getBodyYaw();
    }

    private static float wrap(float deg) {
        return ((deg % 360) + 540) % 360 - 180;
    }

    // ───────────────────────────── Déplacement ─────────────────────────────

    private void leash() {
        Location c = field.center();
        Location l = body.getLocation();
        if (l.getWorld() != c.getWorld() || l.distanceSquared(c) > field.radius() * field.radius() || l.getY() < c.getY() - 12) {
            blink(field.spot(3, Math.max(4, Math.min(10, field.radius() * 0.4))));
        }
    }

    /** Se téléporte (avec son modèle). */
    protected void blink(Location to) {
        rig.teleport(to);
        last = null;
        goal = null;
        body.getPathfinder().stopPathfinding();
    }

    /** Marche vers ce point (rappelé à chaque tick : le chemin n'est recalculé que de temps en temps). */
    protected void walkTo(Location to) {
        goal = to;
    }

    protected void halt() {
        goal = null;
        if (body.getPathfinder().hasPath()) {
            body.getPathfinder().stopPathfinding();
        }
    }

    private void walkTick() {
        if (goal == null || --repath > 0) {
            return;
        }
        repath = 8;
        body.getPathfinder().moveTo(goal, 1.0);
    }

    protected void face(Location at) {
        body.lookAt(at, 30, 30);
    }

    /** Tourne d'un coup tout le corps vers ce point. */
    protected void turnTo(Location at) {
        float yaw = Fx.yaw(body.getLocation(), at);
        body.setRotation(yaw, body.getLocation().getPitch());
        body.setBodyYaw(yaw);
    }

    protected Vector forward() {
        double yaw = Math.toRadians(body.getBodyYaw());
        return new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
    }

    // ───────────────────────────── Cibles ─────────────────────────────

    protected boolean targetable(Player p) {
        return p != null && p.isOnline() && Fx.vulnerable(p) && p.getWorld() == body.getWorld();
    }

    protected Player chooseTarget() {
        Player best = null;
        double bd = Double.MAX_VALUE;
        Location l = body.getLocation();
        for (Player p : field.fighters()) {
            if (!targetable(p)) {
                continue;
            }
            // Elle garde sa cible sauf si un autre est nettement plus près
            double d = p.getLocation().distanceSquared(l) * (p.equals(target) ? 0.6 : 1);
            if (d < bd) {
                bd = d;
                best = p;
            }
        }
        return best;
    }

    protected double distance(Player p) {
        return p.getLocation().distance(body.getLocation());
    }

    // ───────────────────────────── Gestes et coups ─────────────────────────────

    protected void play(String act, double seconds) {
        this.act = act;
        this.actTick = 0;
        this.actLength = Math.max(1, (int) Math.round(seconds * 20));
    }

    public String act() {
        return act;
    }

    /** Vrai pile au tick où le geste en cours atteint cet instant. */
    protected boolean at(double seconds) {
        return !act.isEmpty() && actTick == Math.max(1, (int) Math.round(seconds * 20));
    }

    protected int actTick() {
        return actTick;
    }

    /** Un coup : dégâts, puis poussée. */
    protected void strike(Player p, double damage, DamageType type, Vector push) {
        if (!Fx.vulnerable(p)) {
            return;
        }
        double before = p.getHealth() + p.getAbsorptionAmount();
        striking = true;
        try {
            p.damage(damage, DamageSource.builder(type).withCausingEntity(body).withDirectEntity(body).build());
        } finally {
            striking = false;
        }
        if (push != null && (p.getHealth() + p.getAbsorptionAmount() < before || p.isDead() || type != DamageType.MOB_ATTACK)) {
            p.setVelocity(push);
        }
    }

    /** Frappe tous ceux qui sont devant elle, à cette portée et dans cet angle (degrés, de part et d'autre). */
    protected int sweep(double range, double angle, double damage, double push, double lift) {
        Location l = body.getLocation();
        Vector f = forward();
        double cos = Math.cos(Math.toRadians(angle));
        int hits = 0;
        for (Player p : l.getWorld().getPlayers()) {
            if (!Fx.vulnerable(p) || !field.fighters().contains(p)) {
                continue;
            }
            Location pl = p.getLocation();
            double dy = pl.getY() - l.getY();
            double d = Math.hypot(pl.getX() - l.getX(), pl.getZ() - l.getZ());
            if (d > range || dy > body.getHeight() + 1.5 || dy < -2.5) {
                continue;
            }
            Vector to = Fx.flat(l, pl);
            if (d > 0.8 && to.dot(f) < cos) {
                continue;
            }
            strike(p, damage, DamageType.MOB_ATTACK, to.multiply(push).setY(lift));
            hits++;
        }
        return hits;
    }

    /** Couleur permanente du modèle (null : la sienne). */
    protected Color tint() {
        return null;
    }

    /** Un coup va la toucher : vrai s'il compte. */
    public void onDamage(EntityDamageEvent e) {
        switch (e.getCause()) {
            case FALL, DROWNING, SUFFOCATION, CRAMMING, CONTACT, HOT_FLOOR -> {
                e.setCancelled(true);
                return;
            }
            default -> {
            }
        }
        if (asleep) {
            e.setCancelled(true);
            return;
        }
        if (e instanceof EntityDamageByEntityEvent by) {
            Entity source = by.getDamager() instanceof org.bukkit.entity.Projectile pr && pr.getShooter() instanceof Entity s ? s : by.getDamager();
            if (field.ally(source)) {
                e.setCancelled(true);
                return;
            }
        }
        hurt(e);
        if (!e.isCancelled()) {
            if (toughness > 1) {
                e.setDamage(e.getDamage() / toughness);
            }
            flash = 4;
            rig.tint(Color.fromRGB(0xff8f8f));
        }
    }

    /** Résistances et bruit de coup reçu. */
    protected void hurt(EntityDamageEvent e) {
    }

    // ───────────────────────────── Mort ─────────────────────────────

    private void die() {
        if (last == null) {
            last = body.getLocation();
        }
        last.setYaw(body.getBodyYaw());
        dying = 0;
        killed = true;
        act = "";
        deathLength = Math.max(2, onDeath());
        rig.tint(tint());
        rig.detach();
        if (body.isValid()) {
            body.remove();
        }
    }

    /** Effets au début de la mort ; renvoie sa durée en ticks. */
    protected abstract int onDeath();

    protected void deathTick(int t) {
    }

    protected World world() {
        return body.getWorld();
    }

    protected List<Player> fighters() {
        return field.fighters();
    }
}
