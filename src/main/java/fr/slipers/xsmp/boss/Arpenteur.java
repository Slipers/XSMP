package fr.slipers.xsmp.boss;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.rig.ArpenteurAnim;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.data.BlockData;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * L'Arpenteur Spectral, le boss du rituel et des donjons. Au contact, il fauche large ou abat sa faux ; de loin, il a
 * ses pouvoirs : Rayon du Méridien (l'orbe vise, puis tire), Onde de Bornage (à sauter), Chaînes d'arpenteur (elles
 * ramènent à lui), Tablettes (quatre projectiles qui suivent), Éclipse (obscurité). À mi-vie il entre en rage.
 */
public final class Arpenteur extends Creature {

    public static final String NAME = "L'Arpenteur Spectral";

    private enum Power { NONE, SLASH, REAP, BEAM, SLAM, CHAINS, TABLETS, ECLIPSE, SUMMON }

    /** Force du boss. {@code size} : 1 au rituel ; plus grand, il porte plus loin. */
    public record Strength(double health, double damage, float size) {
    }

    private static final Bolt.Spec TABLET = new Bolt.Spec("rig/arpenteur/tablet_1", 0.9, 9, 0.055, 0, 0, 90, Particle.END_ROD, Sound.BLOCK_DEEPSLATE_BREAK,
            new PotionEffect(PotionEffectType.SLOWNESS, 40, 0, false, true, true));

    private final Strength strength;
    private final double reach;
    private final List<Bolt> bolts = new ArrayList<>();
    private Power power = Power.NONE;
    private int cooldown = 60;
    private int meleeCooldown;
    private int darkness = 320;
    private Vector locked;
    private Player aimed;
    private double wave;
    private final Set<UUID> hit = new HashSet<>();
    /** À la Citadelle de Doom : le même, sous ses couleurs. */
    private final boolean crowned;
    private boolean summoned50;
    private boolean summoned25;

    public Arpenteur(XSMPPlugin plugin, Field field, Location at, Strength strength) {
        this(plugin, field, at, strength, false);
    }

    public Arpenteur(XSMPPlugin plugin, Field field, Location at, Strength strength, boolean crowned) {
        super(plugin, field, "arpenteur", at, new Body(IronGolem.class, 1.45 * strength.size(), strength.health(), 0.3, 10, 1, strength.size()),
                m -> m.customName(Text.mm(crowned ? "<#3dff8e>L'Arpenteur Couronné" : "<#7fe9ff>" + NAME)));
        this.crowned = crowned;
        this.strength = strength;
        rig.tint(tint());
        this.reach = strength.size();
        World w = at.getWorld();
        play("spawn", ArpenteurAnim.SPAWN);
        asleep(true);
        w.playSound(at, Sound.BLOCK_TRIAL_SPAWNER_OMINOUS_ACTIVATE, 2f, 0.6f);
        w.playSound(at, Sound.ENTITY_WARDEN_EMERGE, 1.2f, 1.1f);
        w.playSound(at, Sound.BLOCK_END_PORTAL_SPAWN, 0.7f, 0.7f);
    }

    /** Son nom à l'écran, dans la couleur du moment. */
    public String title() {
        return (rage ? "<#ff5e5e>" : crowned ? "<#3dff8e>" : "<#7fe9ff>") + "✦ " + (crowned ? "L'Arpenteur Couronné" : NAME) + " ✦";
    }

    private static final Color CROWNED = Color.fromRGB(0xa8ffcb);

    @Override
    protected double stride() {
        return 0.16;
    }

    // ───────────────────────────── Combat ─────────────────────────────

    @Override
    protected void think() {
        bolts();
        thresholds();
        if (--darkness <= 0 && power == Power.NONE) {
            darkness = rage ? 380 : 520;
            begin(Power.ECLIPSE, "eclipse", 2.4);
            world().playSound(body.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 2f, 0.7f);
            return;
        }
        if (power != Power.NONE) {
            power();
            return;
        }
        if (target == null) {
            halt();
            return;
        }
        face(target.getEyeLocation());
        double d = distance(target);
        if (d < 3.2 * reach) {
            halt();
        } else {
            walkTo(target.getLocation());
        }
        if (meleeCooldown > 0) {
            meleeCooldown--;
        }
        if (d < 4.4 * reach && meleeCooldown <= 0) {
            turnTo(target.getLocation());
            if (ThreadLocalRandom.current().nextInt(100) < (rage ? 45 : 30)) {
                begin(Power.REAP, "reap", ArpenteurAnim.REAP);
                world().playSound(body.getLocation(), Sound.ENTITY_VEX_CHARGE, 1.6f, 0.5f);
            } else {
                begin(Power.SLASH, "slash", ArpenteurAnim.SLASH);
                world().playSound(body.getLocation(), Sound.ENTITY_VEX_AMBIENT, 1.6f, 0.5f);
            }
            return;
        }
        if (--cooldown <= 0) {
            choose();
        }
    }

    @Override
    public void update() {
        if (!dead() && asleep()) {
            Location l = body.getLocation();
            if (tick < 50) {
                l.getWorld().spawnParticle(Particle.REVERSE_PORTAL, l.clone().add(0, 0.3, 0), 14, 1.3 * reach, 0.2, 1.3 * reach, 0.05);
                l.getWorld().spawnParticle(Particle.SCULK_SOUL, l.clone().add(0, 0.2, 0), 1, 1.2 * reach, 0.1, 1.2 * reach, 0.03);
            }
            if (tick == 44) {
                l.getWorld().playSound(l, Sound.BLOCK_BELL_RESONATE, 2f, 0.5f);
                l.getWorld().playSound(l, Sound.ENTITY_WITHER_SPAWN, 0.8f, 1.5f);
                l.getWorld().spawnParticle(Particle.END_ROD, l.clone().add(0, 3.5 * reach, 0), 80, 0.6, 0.8, 0.6, 0.15);
            }
            if (tick >= ArpenteurAnim.SPAWN * 20) {
                asleep(false);
            }
        }
        tick();
    }

    private void thresholds() {
        float hp = progress();
        if (!rage && hp <= 0.5f) {
            rage = true;
            set(body, Attribute.MOVEMENT_SPEED, 0.37);
            Location l = body.getLocation();
            l.getWorld().playSound(l, Sound.ENTITY_WITHER_AMBIENT, 2f, 0.5f);
            l.getWorld().playSound(l, Sound.ENTITY_ELDER_GUARDIAN_CURSE, 1.2f, 0.6f);
            l.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, l.clone().add(0, 3 * reach, 0), 90, 1, 1.5, 1, 0.08);
            for (Player p : field.viewers()) {
                p.showTitle(Title.title(Text.mm("<#ff5e5e>✦ Rage ✦"), Text.mm("<gray>" + NAME + " ne retient plus ses coups"),
                        Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1800), Duration.ofMillis(500))));
            }
        }
        if (power != Power.NONE) {
            return;
        }
        if (!summoned50 && hp <= 0.5f) {
            summoned50 = true;
            begin(Power.SUMMON, "summon", 2.0);
        } else if (!summoned25 && hp <= 0.25f) {
            summoned25 = true;
            begin(Power.SUMMON, "summon", 2.0);
        }
    }

    private void begin(Power power, String act, double seconds) {
        this.power = power;
        hit.clear();
        locked = null;
        halt();
        play(act, seconds);
    }

    private void end() {
        if (power == Power.SLASH || power == Power.REAP) {
            meleeCooldown = rage ? 4 : 10;
            cooldown = Math.max(cooldown, 12);
        } else {
            cooldown = rage ? 50 : 90;
        }
        power = Power.NONE;
        aimed = null;
        locked = null;
    }

    private void choose() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        List<Player> close = new ArrayList<>();
        List<Player> far = new ArrayList<>();
        List<Player> seen = new ArrayList<>();
        for (Player p : fighters()) {
            if (!targetable(p)) {
                continue;
            }
            double d = distance(p);
            if (d < 10 * reach) {
                close.add(p);
            }
            if (d > 5 && d < 22 * reach) {
                far.add(p);
            }
            if (d < 32 * reach && body.hasLineOfSight(p)) {
                seen.add(p);
            }
        }
        int beam = seen.isEmpty() ? 0 : 34;
        int slam = close.isEmpty() ? 0 : 28;
        int chains = far.isEmpty() ? 0 : 20;
        int tablets = seen.isEmpty() ? 0 : 24;
        int total = beam + slam + chains + tablets;
        if (total == 0) {
            cooldown = 20;
            return;
        }
        int roll = r.nextInt(total);
        Location l = body.getLocation();
        if ((roll -= beam) < 0) {
            begin(Power.BEAM, "beam", 2.1);
            aimed = seen.get(r.nextInt(seen.size()));
            l.getWorld().playSound(l, Sound.ENTITY_WARDEN_SONIC_CHARGE, 2f, 0.8f);
        } else if ((roll -= slam) < 0) {
            begin(Power.SLAM, "slam", 2.1);
            l.getWorld().playSound(l, Sound.ENTITY_EVOKER_PREPARE_ATTACK, 2f, 0.6f);
        } else if ((roll -= chains) < 0) {
            begin(Power.CHAINS, "chains", 1.6);
            l.getWorld().playSound(l, Sound.BLOCK_CHAIN_PLACE, 2f, 0.5f);
        } else {
            begin(Power.TABLETS, "summon", 2.0);
            l.getWorld().playSound(l, Sound.ENTITY_EVOKER_CAST_SPELL, 2f, 0.7f);
        }
    }

    private void power() {
        if (act().isEmpty() && power != Power.SLAM) {
            end();
            return;
        }
        switch (power) {
            case SLASH -> slash();
            case REAP -> reap();
            case BEAM -> beam();
            case SLAM -> slam();
            case CHAINS -> chains();
            case TABLETS -> tablets();
            case ECLIPSE -> eclipse();
            case SUMMON -> summon();
            default -> {
            }
        }
    }

    /** Grand coup large, devant lui. */
    private void slash() {
        if (actTick() < 9 && target != null) {
            turnTo(target.getLocation());
        }
        if (at(ArpenteurAnim.SLASH_HIT - 0.1)) {
            world().playSound(body.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 2f, 0.5f);
        }
        if (at(ArpenteurAnim.SLASH_HIT)) {
            Location l = body.getLocation();
            Vector f = forward();
            for (int i = -4; i <= 4; i++) {
                Vector v = f.clone().rotateAroundY(Math.toRadians(i * 16)).multiply(3.6 * reach);
                l.getWorld().spawnParticle(Particle.SWEEP_ATTACK, l.getX() + v.getX(), l.getY() + 1.4 * reach, l.getZ() + v.getZ(), 1);
            }
            sweep(5.2 * reach, 75, (rage ? 20 : 16) * strength.damage(), 0.9, 0.35);
        }
    }

    /** Coup vertical, plus lourd, plus étroit : il laisse une fissure devant lui. */
    private void reap() {
        if (actTick() < 13 && target != null) {
            turnTo(target.getLocation());
        }
        if (at(ArpenteurAnim.REAP_HIT)) {
            Location l = body.getLocation();
            World w = l.getWorld();
            Vector f = forward();
            BlockData dust = Material.SCULK.createBlockData();
            w.playSound(l, Sound.ITEM_MACE_SMASH_GROUND, 2f, 0.6f);
            w.playSound(l, Sound.ITEM_TRIDENT_RIPTIDE_1, 1.4f, 0.6f);
            double range = (rage ? 9 : 7) * reach;
            for (double d = 1.5; d < range; d += 0.6) {
                w.spawnParticle(Particle.DUST_PILLAR, l.getX() + f.getX() * d, l.getY() + 0.1, l.getZ() + f.getZ() * d, 5, 0.25, 0, 0.25, 0, dust);
            }
            for (Player p : fighters()) {
                Vector to = p.getLocation().toVector().subtract(l.toVector());
                double along = to.dot(f);
                double side = Math.abs(to.getX() * -f.getZ() + to.getZ() * f.getX());
                if (along > -0.5 && along < range && side < 1.6 * reach && Math.abs(to.getY()) < 3.5) {
                    strike(p, (rage ? 28 : 23) * strength.damage(), DamageType.MOB_ATTACK, f.clone().multiply(0.4).setY(0.65));
                }
            }
        }
    }

    /** Rayon du Méridien : l'orbe suit un joueur (1,1 s), se fige, puis tire droit sur 32 blocs. */
    private void beam() {
        if (!targetable(aimed)) {
            end();
            return;
        }
        Location from = rig.point("orb", 0, 0, 0, body.getBodyYaw());
        World w = body.getWorld();
        if (actTick() <= 22) {
            locked = aimed.getEyeLocation().subtract(0, 0.3, 0).toVector();
            turnTo(aimed.getLocation());
            face(aimed.getEyeLocation());
        }
        if (actTick() < 32) {
            if (actTick() % 2 == 0 && locked != null) {
                Fx.line(w, from.toVector(), locked, Fx.dust(actTick() > 22 ? 0xff3030 : 0x43e0d4, 0.7), 0.7);
            }
            return;
        }
        if (actTick() != 32 || locked == null) {
            return;
        }
        Vector start = from.toVector();
        Vector dir = locked.clone().subtract(start);
        if (dir.lengthSquared() < 0.01) {
            return;
        }
        dir.normalize();
        double len = 32 * reach;
        for (double t = 1; t < len; t += 1.6) {
            w.spawnParticle(Particle.SONIC_BOOM, start.getX() + dir.getX() * t, start.getY() + dir.getY() * t, start.getZ() + dir.getZ() * t, 1, 0, 0, 0, 0);
        }
        Fx.line(w, start, start.clone().add(dir.clone().multiply(len)), Fx.dust(0xffe29a, 1.4), 0.35);
        w.playSound(from, Sound.ENTITY_WARDEN_SONIC_BOOM, 3f, 0.9f);
        for (Player p : fighters()) {
            Vector pt = p.getLocation().add(0, 1, 0).toVector();
            double t = Math.max(0, Math.min(len, pt.clone().subtract(start).dot(dir)));
            if (start.clone().add(dir.clone().multiply(t)).distanceSquared(pt) < 2.25 * reach * reach) {
                strike(p, (rage ? 15 : 12) * strength.damage(), DamageType.SONIC_BOOM, p.getVelocity().add(dir.clone().multiply(0.9).setY(0.3)));
            }
        }
    }

    /** Onde de Bornage : il s'élève (1 s), retombe, et une onde court au sol jusqu'à 14 blocs (la sauter l'évite). */
    private void slam() {
        Location l = body.getLocation();
        World w = l.getWorld();
        if (actTick() < 22 && !act().isEmpty() && wave == 0) {
            if (actTick() % 3 == 0) {
                w.spawnParticle(Particle.ELECTRIC_SPARK, l.clone().add(0, 4.2 * reach, 0), 12, 1, 0.4, 1, 0.1);
            }
            return;
        }
        if (wave == 0) {
            wave = 1.5;
            w.playSound(l, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 3f, 0.6f);
            w.playSound(l, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 0.7f);
            w.spawnParticle(Particle.EXPLOSION, l, 3, 0.6, 0.2, 0.6, 0);
        }
        wave += 0.55;
        Fx.wave(l, wave, Material.OXIDIZED_COPPER.createBlockData());
        for (Player p : fighters()) {
            if (hit.contains(p.getUniqueId())) {
                continue;
            }
            Location pl = p.getLocation();
            double d = Math.hypot(pl.getX() - l.getX(), pl.getZ() - l.getZ());
            if (Math.abs(d - wave) < 0.8 && Math.abs(pl.getY() - l.getY()) < 2.5 && grounded(p)) {
                hit.add(p.getUniqueId());
                strike(p, (rage ? 13 : 10) * strength.damage(), DamageType.MOB_ATTACK, Fx.flat(l, pl).multiply(1.2).setY(0.55));
            }
        }
        if (wave >= 14 * reach) {
            wave = 0;
            end();
        }
    }

    @SuppressWarnings("deprecation")
    private static boolean grounded(Player p) {
        return p.isOnGround();
    }

    /** Chaînes d'arpenteur : elles accrochent les joueurs éloignés, puis les ramènent à lui. */
    private void chains() {
        Location from = rig.point("chain", 0, -4, 0, body.getBodyYaw());
        List<Player> caught = new ArrayList<>();
        for (Player p : fighters()) {
            double d = distance(p);
            if (targetable(p) && d > 4 && d < 22 * reach) {
                caught.add(p);
            }
        }
        if (actTick() < 12) {
            if (actTick() % 2 == 0) {
                for (Player p : caught) {
                    Fx.line(world(), from.toVector(), p.getLocation().add(0, 1, 0).toVector(), Fx.dust(actTick() % 4 == 0 ? 0xd9a441 : 0x43e0d4, 1.1), 0.45);
                }
            }
            return;
        }
        if (actTick() != 12) {
            return;
        }
        for (Player p : caught) {
            p.setVelocity(Fx.flat(p.getLocation(), body.getLocation()).multiply(1.6).setY(0.45));
            p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 1, false, true, true));
            p.getWorld().playSound(p.getLocation(), Sound.ENTITY_FISHING_BOBBER_RETRIEVE, 1.5f, 0.5f);
        }
        world().playSound(from, Sound.BLOCK_CHAIN_BREAK, 2f, 0.6f);
        meleeCooldown = 14;
    }

    /** Tablettes : une par une, elles quittent son orbite et suivent un joueur. */
    private void tablets() {
        int t = actTick();
        if (t < 14 || (t - 14) % 5 != 0 || (t - 14) / 5 >= (rage ? 5 : 4)) {
            return;
        }
        List<Player> list = fighters().stream().filter(this::targetable).toList();
        if (list.isEmpty()) {
            return;
        }
        Player p = list.get(ThreadLocalRandom.current().nextInt(list.size()));
        int n = (t - 14) / 5;
        double a = Math.PI * (0.15 + 0.23 * n);
        Vector f = forward();
        Location from = body.getLocation().add(-f.getZ() * Math.cos(a) * 2.4 * reach, (2.6 + Math.sin(a) * 2) * reach, f.getX() * Math.cos(a) * 2.4 * reach);
        Vector dir = p.getLocation().add(0, 1.1, 0).toVector().subtract(from.toVector());
        if (dir.lengthSquared() < 0.01) {
            return;
        }
        Bolt.Spec s = TABLET;
        bolts.add(new Bolt(field, this, new Bolt.Spec(s.model(), s.size() * reach, s.damage() * strength.damage(), s.homing(), 0, 0, s.life(), s.trail(), s.impact(), s.effect()),
                from, dir.normalize().multiply(0.62), p));
        world().playSound(from, Sound.ENTITY_BREEZE_SHOOT, 1.4f, 0.7f);
    }

    private void bolts() {
        for (Iterator<Bolt> it = bolts.iterator(); it.hasNext(); ) {
            if (!it.next().tick()) {
                it.remove();
            }
        }
    }

    private void eclipse() {
        if (!at(0.9)) {
            return;
        }
        Location l = body.getLocation();
        l.getWorld().playSound(l, Sound.BLOCK_CONDUIT_ATTACK_TARGET, 2f, 0.5f);
        l.getWorld().spawnParticle(Particle.SQUID_INK, l.clone().add(0, 4.5 * reach, 0), 60, 1, 1, 1, 0.2);
        for (Player p : fighters()) {
            if (distance(p) < 26 * reach) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 110, 0, false, false, true));
            }
        }
    }

    private void summon() {
        if (at(0.1)) {
            world().playSound(body.getLocation(), Sound.ENTITY_EVOKER_PREPARE_SUMMON, 2f, 0.6f);
        }
        if (at(0.8)) {
            field.minions(body.getLocation(), summoned25 ? 2 : 1);
            for (Player p : field.viewers()) {
                p.sendActionBar(Text.mm("<#7fe9ff>✦ L'Arpenteur appelle les géomètres perdus !"));
            }
        }
    }

    // ───────────────────────────── Dégâts et mort ─────────────────────────────

    @Override
    protected Color tint() {
        return rage ? Color.fromRGB(0xffd9d9) : crowned ? CROWNED : null;
    }

    @Override
    protected void hurt(EntityDamageEvent e) {
        switch (e.getCause()) {
            case FIRE, FIRE_TICK, LAVA, CAMPFIRE, FREEZE, POISON, WITHER -> {
                e.setCancelled(true);
                return;
            }
            case PROJECTILE -> e.setDamage(e.getDamage() * 0.7);
            case BLOCK_EXPLOSION, ENTITY_EXPLOSION -> e.setDamage(e.getDamage() * 0.5);
            default -> {
            }
        }
        if (tick % 3 == 0) {
            world().playSound(body.getLocation(), Sound.ENTITY_WITHER_SKELETON_HURT, 1.4f, 0.6f);
        }
    }

    @Override
    protected int onDeath() {
        bolts.forEach(Bolt::remove);
        bolts.clear();
        Location l = location();
        World w = l.getWorld();
        w.playSound(l, Sound.ENTITY_WITHER_DEATH, 1.6f, 1.3f);
        w.playSound(l, Sound.ENTITY_WARDEN_DEATH, 2f, 0.8f);
        w.spawnParticle(Particle.END_ROD, l.clone().add(0, 3 * reach, 0), 120, 0.8, 1.5, 0.8, 0.2);
        return (int) (ArpenteurAnim.DEATH * 20);
    }

    @Override
    protected void deathTick(int t) {
        Location l = location();
        World w = l.getWorld();
        Location halo = l.clone().add(0, 4.7 * reach, 0);
        if (t > 26 && t < 66 && t % 2 == 0) {
            w.spawnParticle(Particle.REVERSE_PORTAL, halo, 24, 1.6 * reach, 1.6 * reach, 1.6 * reach, 0.1);
        }
        if (t == 28) {
            w.playSound(l, Sound.BLOCK_END_PORTAL_SPAWN, 0.8f, 1.2f);
        }
        if (t == 70) {
            w.playSound(l, Sound.BLOCK_BEACON_DEACTIVATE, 2f, 0.6f);
            w.playSound(l, Sound.ENTITY_GENERIC_EXPLODE, 1.4f, 1.3f);
            w.spawnParticle(Particle.TOTEM_OF_UNDYING, halo, 180, 0.6, 0.6, 0.6, 0.7);
            w.spawnParticle(Particle.EXPLOSION_EMITTER, halo, 1);
        }
    }

    @Override
    public void remove() {
        bolts.forEach(Bolt::remove);
        bolts.clear();
        super.remove();
    }
}
