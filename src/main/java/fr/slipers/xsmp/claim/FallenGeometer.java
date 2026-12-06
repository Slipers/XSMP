package fr.slipers.xsmp.claim;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.data.BlockData;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Le Géomètre Déchu, gardien de la 3e vague du rituel : un colosse de quartz et de cuivre (des BlockDisplay qui suivent
 * un golem de fer invisible). Un peu plus fort que le Warden : plus de vie, coups lourds, et quatre pouvoirs —
 * Rayon du Méridien, Onde de Bornage, Chaînes de cuivre, Éclipse — avec une rage à mi-vie et des serviteurs.
 */
final class FallenGeometer {

    static final String NAME = "Le Géomètre Déchu";
    /** Vie pour un défenseur (le Warden en a 500), puis + par défenseur en plus. */
    static final double BASE_HEALTH = 750;
    static final double HEALTH_PER_PLAYER = 250;

    enum Anim { NONE, LEG_L, LEG_R, ARM_L, ARM_R, HEAD, CORE, NEEDLE, RING_A, RING_B }

    private enum Power { NONE, BEAM, SLAM, CHAINS }

    /**
     * Une pièce du modèle : un bloc de taille (sx, sy, sz), dont le coin bas est à {@code offset} de son pivot (px, py, pz),
     * dans le repère du modèle (pieds au sol en 0, +Z devant, +Y en haut). Les animations tournent autour du pivot.
     */
    record Part(String block, float sx, float sy, float sz, float px, float py, float pz, float ox, float oy, float oz,
                float rz, Anim anim, boolean glow) {
    }

    /** Le modèle (le même que l'aperçu 3D proposé). */
    static List<Part> model() {
        List<Part> m = new ArrayList<>();
        for (int side = -1; side <= 1; side += 2) {
            float x = 0.45f * side;
            Anim leg = side < 0 ? Anim.LEG_L : Anim.LEG_R;
            m.add(new Part("minecraft:oxidized_copper", 0.62f, 0.26f, 0.8f, x, 1.7f, 0, -0.31f, -1.7f, -0.32f, 0, leg, false));
            m.add(new Part("minecraft:quartz_pillar", 0.46f, 1.5f, 0.46f, x, 1.7f, 0, -0.23f, -1.5f, -0.23f, 0, leg, false));
        }
        m.add(new Part("minecraft:oxidized_cut_copper", 1.3f, 0.36f, 0.76f, 0, 1.86f, 0, -0.65f, -0.18f, -0.38f, 0, Anim.NONE, false));
        m.add(new Part("minecraft:chiseled_quartz_block", 1.24f, 1.3f, 0.84f, 0, 2.69f, 0, -0.62f, -0.65f, -0.42f, 0, Anim.NONE, false));
        m.add(new Part("minecraft:amethyst_block", 0.42f, 0.42f, 0.42f, 0, 2.72f, 0.5f, -0.21f, -0.21f, -0.21f, 45, Anim.CORE, true));
        for (int side = -1; side <= 1; side += 2) {
            float x = 0.88f * side;
            Anim arm = side < 0 ? Anim.ARM_L : Anim.ARM_R;
            m.add(new Part("minecraft:copper_bulb[lit=true]", 0.56f, 0.56f, 0.56f, x, 3.28f, 0, -0.28f, -0.28f, -0.28f, 0, Anim.NONE, true));
            m.add(new Part("minecraft:lightning_rod", 1.1f, 2.3f, 1.1f, x, 3.1f, 0, -0.55f, -2.3f, -0.55f, 0, arm, false));
            m.add(new Part("minecraft:pointed_dripstone[thickness=tip,vertical_direction=down]", 0.9f, 0.7f, 0.9f, x, 3.1f, 0,
                    -0.45f, -3.0f, -0.45f, 0, arm, false));
        }
        m.add(new Part("minecraft:lodestone", 0.8f, 0.8f, 0.8f, 0, 3.36f, 0, -0.4f, 0, -0.4f, 0, Anim.HEAD, false));
        m.add(new Part("minecraft:ochre_froglight", 0.5f, 0.14f, 0.06f, 0, 3.36f, 0, -0.25f, 0.38f, 0.4f, 0, Anim.HEAD, true));
        m.add(new Part("minecraft:gold_block", 0.16f, 0.1f, 0.16f, 0, 4.55f, 0, -0.08f, -0.05f, -0.08f, 0, Anim.NEEDLE, true));
        m.add(new Part("minecraft:red_concrete", 0.1f, 0.06f, 0.62f, 0, 4.55f, 0, -0.05f, -0.03f, 0, 0, Anim.NEEDLE, true));
        m.add(new Part("minecraft:white_concrete", 0.1f, 0.06f, 0.62f, 0, 4.55f, 0, -0.05f, -0.03f, -0.62f, 0, Anim.NEEDLE, true));
        ring(m, "minecraft:exposed_cut_copper", Anim.RING_A);
        ring(m, "minecraft:weathered_cut_copper", Anim.RING_B);
        return m;
    }

    /** Un anneau armillaire carré autour du torse (4 barres). */
    private static void ring(List<Part> m, String block, Anim anim) {
        float r = 1.3f;
        float t = 0.09f;
        float len = 2 * r + t;
        float y = 2.69f;
        m.add(new Part(block, len, t, t, 0, y, 0, -(r + t / 2), -t / 2, r - t / 2, 0, anim, false));
        m.add(new Part(block, len, t, t, 0, y, 0, -(r + t / 2), -t / 2, -r - t / 2, 0, anim, false));
        m.add(new Part(block, t, t, len, 0, y, 0, r - t / 2, -t / 2, -(r + t / 2), 0, anim, false));
        m.add(new Part(block, t, t, len, 0, y, 0, -r - t / 2, -t / 2, -(r + t / 2), 0, anim, false));
    }

    private final XSMPPlugin plugin;
    private final RitualBattle.Fight fight;
    private final IronGolem body;
    private final List<Part> parts = model();
    private final List<BlockDisplay> displays = new ArrayList<>();
    private final double maxHealth;

    private int tick;
    private int cooldown = 80;
    private int darkness = 300;
    private Power power = Power.NONE;
    private int powerTick;
    private Player target;
    private Vector locked;
    private double waveRadius;
    private final Set<UUID> hit = new HashSet<>();
    private boolean rage;
    private boolean summoned50;
    private boolean summoned25;
    private int flash;
    private double walk;
    private double stride;
    private Location last;
    private float needleYaw;
    private float armPose;
    private float ringSpin;
    private int dying = -1;
    private final List<Vector> scatter = new ArrayList<>();
    private boolean finished;

    private FallenGeometer(XSMPPlugin plugin, RitualBattle.Fight fight, IronGolem body, double maxHealth) {
        this.plugin = plugin;
        this.fight = fight;
        this.body = body;
        this.maxHealth = maxHealth;
    }

    @SuppressWarnings("deprecation") // setRemoveWhenFarAway
    static FallenGeometer spawn(XSMPPlugin plugin, RitualBattle.Fight fight, Location at, int players) {
        double health = BASE_HEALTH + HEALTH_PER_PLAYER * Math.max(0, players - 1);
        World w = at.getWorld();
        IronGolem golem = w.spawn(at, IronGolem.class, false, g -> {
            g.setPlayerCreated(false);
            g.setInvisible(true);
            g.setPersistent(false);
            g.setRemoveWhenFarAway(false);
            g.customName(Text.mm("<#c792ff>" + NAME));
            g.setCustomNameVisible(false);
            fight.tag(g);
            set(g, Attribute.MAX_HEALTH, health);
            set(g, Attribute.ATTACK_DAMAGE, 18);
            set(g, Attribute.MOVEMENT_SPEED, 0.3);
            set(g, Attribute.KNOCKBACK_RESISTANCE, 1);
            set(g, Attribute.EXPLOSION_KNOCKBACK_RESISTANCE, 1);
            set(g, Attribute.ARMOR, 10);
            set(g, Attribute.FOLLOW_RANGE, 48);
            set(g, Attribute.SCALE, 1.5);
            set(g, Attribute.STEP_HEIGHT, 1.5);
            g.setHealth(health);
        });
        FallenGeometer boss = new FallenGeometer(plugin, fight, golem, health);
        boss.build();
        w.playSound(at, Sound.BLOCK_TRIAL_SPAWNER_OMINOUS_ACTIVATE, 2f, 0.6f);
        w.playSound(at, Sound.ENTITY_WARDEN_EMERGE, 1.5f, 0.8f);
        w.spawnParticle(Particle.REVERSE_PORTAL, at.clone().add(0, 2, 0), 200, 1, 2, 1, 0.1);
        w.spawnParticle(Particle.SCULK_SOUL, at.clone().add(0, 1, 0), 40, 1.2, 1, 1.2, 0.05);
        return boss;
    }

    private static void set(IronGolem g, Attribute attribute, double value) {
        AttributeInstance a = g.getAttribute(attribute);
        if (a != null) {
            a.setBaseValue(value);
        }
    }

    private void build() {
        Location base = body.getLocation();
        base.setPitch(0);
        for (Part p : parts) {
            BlockData data;
            try {
                data = Bukkit.createBlockData(p.block());
            } catch (IllegalArgumentException e) {
                data = Material.QUARTZ_BLOCK.createBlockData();
            }
            BlockData block = data;
            BlockDisplay d = base.getWorld().spawn(base, BlockDisplay.class, e -> {
                e.setBlock(block);
                e.setPersistent(false);
                e.setTeleportDuration(2);
                e.setInterpolationDuration(2);
                e.setViewRange(1.5f);
                e.setShadowRadius(0);
                if (p.glow()) {
                    e.setBrightness(new Display.Brightness(15, 15));
                }
                fight.tag(e);
                e.setTransformation(transform(p));
            });
            displays.add(d);
        }
    }

    // ───────────────────────────── État ─────────────────────────────

    boolean is(Entity e) {
        return e != null && e.getUniqueId().equals(body.getUniqueId());
    }

    boolean finished() {
        return finished;
    }

    boolean rage() {
        return rage;
    }

    float progress() {
        if (dying >= 0) {
            return 0f;
        }
        return (float) Math.max(0, Math.min(1, body.getHealth() / maxHealth));
    }

    Location location() {
        return body.getLocation();
    }

    /** Retire tout (fin du rituel, arrêt du serveur). */
    void remove() {
        for (BlockDisplay d : displays) {
            if (d.isValid()) {
                d.remove();
            }
        }
        if (body.isValid()) {
            body.remove();
        }
        finished = true;
    }

    // ───────────────────────────── Tour de jeu ─────────────────────────────

    void tick() {
        if (finished) {
            return;
        }
        tick++;
        if (dying >= 0) {
            dyingTick();
            return;
        }
        if (body.isDead() || !body.isValid()) {
            startDeath();
            return;
        }
        List<Player> here = fight.participants();
        leash();
        if (tick % 10 == 0) {
            retarget(here);
        }
        thresholds(here);
        powers(here);
        if (--darkness <= 0) {
            darkness = rage ? 360 : 500;
            eclipse(here);
        }
        ringSpin += (float) Math.toRadians(rage ? 7 : 3);
        if (power != Power.BEAM) {
            needleYaw += rage ? 18 : 9;
        }
        if (flash > 0 && --flash == 0) {
            for (BlockDisplay d : displays) {
                d.setGlowing(false);
            }
        }
        pose();
    }

    private void leash() {
        Location c = fight.center();
        Location l = body.getLocation();
        if (l.getWorld() != c.getWorld() || l.distanceSquared(c) > 22 * 22) {
            Location back = fight.ringPoint(3, 6);
            l.getWorld().spawnParticle(Particle.REVERSE_PORTAL, l.clone().add(0, 2, 0), 60, 1, 2, 1, 0.05);
            body.teleport(back);
            back.getWorld().playSound(back, Sound.ENTITY_ENDERMAN_TELEPORT, 1.5f, 0.5f);
            back.getWorld().spawnParticle(Particle.REVERSE_PORTAL, back.clone().add(0, 2, 0), 60, 1, 2, 1, 0.05);
            last = null;
        }
    }

    private void retarget(List<Player> here) {
        if (body.getTarget() instanceof Player p && here.contains(p)) {
            return;
        }
        Player best = nearest(here, 48);
        if (best != null) {
            body.setTarget(best);
        }
    }

    private Player nearest(List<Player> here, double max) {
        Player best = null;
        double bd = max * max;
        Location l = body.getLocation();
        for (Player p : here) {
            double d = p.getLocation().distanceSquared(l);
            if (d < bd) {
                bd = d;
                best = p;
            }
        }
        return best;
    }

    private void thresholds(List<Player> here) {
        float hp = progress();
        if (!rage && hp <= 0.5f) {
            rage = true;
            set(body, Attribute.MOVEMENT_SPEED, 0.36);
            set(body, Attribute.ATTACK_DAMAGE, 22);
            displays.get(indexOf(Anim.CORE)).setBlock(Material.CRYING_OBSIDIAN.createBlockData());
            for (int i = 0; i < parts.size(); i++) {
                if (parts.get(i).block().contains("froglight")) {
                    displays.get(i).setBlock(Material.REDSTONE_BLOCK.createBlockData());
                }
            }
            Location l = body.getLocation();
            l.getWorld().playSound(l, Sound.ENTITY_WITHER_AMBIENT, 2f, 0.5f);
            l.getWorld().playSound(l, Sound.ENTITY_RAVAGER_ROAR, 2f, 0.5f);
            l.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, l.clone().add(0, 3, 0), 80, 1, 1.5, 1, 0.08);
            for (Player p : fight.viewers()) {
                p.showTitle(Title.title(Text.mm("<#ff5e5e>✦ Rage ✦"), Text.mm("<gray>" + NAME + " ne retient plus ses coups"),
                        Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1800), Duration.ofMillis(500))));
            }
        }
        if (!summoned50 && hp <= 0.5f) {
            summoned50 = true;
            summon(here);
        }
        if (!summoned25 && hp <= 0.25f) {
            summoned25 = true;
            summon(here);
        }
    }

    private void summon(List<Player> here) {
        Location l = body.getLocation();
        l.getWorld().playSound(l, Sound.ENTITY_EVOKER_PREPARE_SUMMON, 2f, 0.6f);
        int count = fight.scaled(4, 2); // 2 joueurs : 8 serviteurs à mi-vie, 8 au quart
        fight.summonMinions(l, count);
        for (Player p : fight.viewers()) {
            p.sendActionBar(Text.mm("<#c792ff>✦ Le Géomètre appelle les arpenteurs perdus !"));
        }
    }

    private void eclipse(List<Player> here) {
        Location l = body.getLocation();
        l.getWorld().playSound(l, Sound.ENTITY_WARDEN_HEARTBEAT, 2f, 0.7f);
        for (Player p : here) {
            if (p.getLocation().distanceSquared(l) < 24 * 24) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 100, 0, false, false, true));
            }
        }
    }

    // ───────────────────────────── Pouvoirs ─────────────────────────────

    private void powers(List<Player> here) {
        if (power == Power.NONE) {
            armPose += (0 - armPose) * 0.3f;
            if (--cooldown > 0 || here.isEmpty()) {
                return;
            }
            choose(here);
            return;
        }
        powerTick++;
        switch (power) {
            case BEAM -> beam(here);
            case SLAM -> slam();
            case CHAINS -> chains(here);
            default -> power = Power.NONE;
        }
    }

    private void choose(List<Player> here) {
        Location l = body.getLocation();
        List<Player> far = new ArrayList<>();
        List<Player> close = new ArrayList<>();
        List<Player> seen = new ArrayList<>();
        for (Player p : here) {
            double d = p.getLocation().distance(l);
            if (d < 10) {
                close.add(p);
            }
            if (d > 5 && d < 20) {
                far.add(p);
            }
            if (d < 30 && body.hasLineOfSight(p)) {
                seen.add(p);
            }
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int wBeam = seen.isEmpty() ? 0 : 40;
        int wSlam = close.isEmpty() ? 0 : 35;
        int wChains = far.isEmpty() ? 0 : 25;
        int total = wBeam + wSlam + wChains;
        if (total == 0) {
            cooldown = 20;
            return;
        }
        int roll = r.nextInt(total);
        powerTick = 0;
        hit.clear();
        if (roll < wBeam) {
            power = Power.BEAM;
            target = seen.get(r.nextInt(seen.size()));
            l.getWorld().playSound(l, Sound.ENTITY_WARDEN_SONIC_CHARGE, 2f, 0.7f);
        } else if (roll < wBeam + wSlam) {
            power = Power.SLAM;
            l.getWorld().playSound(l, Sound.ENTITY_RAVAGER_ROAR, 2f, 0.6f);
        } else {
            power = Power.CHAINS;
            l.getWorld().playSound(l, Sound.BLOCK_CHAIN_PLACE, 2f, 0.5f);
        }
    }

    private void endPower() {
        power = Power.NONE;
        target = null;
        locked = null;
        cooldown = rage ? 50 : 90;
    }

    private Location eye() {
        float yaw = body.getBodyYaw();
        double rad = Math.toRadians(yaw);
        // L'œil est sur la face avant de la tête (≈ 3.75 blocs, 0.45 devant)
        return body.getLocation().add(-Math.sin(rad) * 0.45, 3.75, Math.cos(rad) * 0.45);
    }

    /** Rayon du Méridien : l'aiguille et la tête visent un joueur (1,5 s), puis un rayon traverse tout sur 32 blocs. */
    private void beam(List<Player> here) {
        if (target == null || !target.isOnline() || target.isDead() || target.getWorld() != body.getWorld()) {
            endPower();
            return;
        }
        Location e = eye();
        if (powerTick <= 22) {
            locked = target.getEyeLocation().subtract(0, 0.3, 0).toVector();
            body.lookAt(target);
        }
        aimNeedle(locked);
        if (powerTick < 32) {
            if (powerTick % 2 == 0) {
                line(e.toVector(), locked, new Particle.DustOptions(Color.fromRGB(powerTick > 22 ? 0xff3030 : 0xc792ff), 0.7f), 0.7);
            }
            armPose += (-80 - armPose) * 0.2f;
            return;
        }
        Vector from = e.toVector();
        Vector dir = locked.clone().subtract(from);
        if (dir.lengthSquared() < 0.01) {
            endPower();
            return;
        }
        dir.normalize();
        World w = body.getWorld();
        double len = 32;
        for (double t = 1; t < len; t += 1.6) {
            Vector p = from.clone().add(dir.clone().multiply(t));
            w.spawnParticle(Particle.SONIC_BOOM, p.getX(), p.getY(), p.getZ(), 1, 0, 0, 0, 0);
        }
        line(from, from.clone().add(dir.clone().multiply(len)), new Particle.DustOptions(Color.fromRGB(0xffe29a), 1.4f), 0.35);
        w.playSound(e, Sound.ENTITY_WARDEN_SONIC_BOOM, 3f, 0.8f);
        DamageSource source = DamageSource.builder(DamageType.SONIC_BOOM).withCausingEntity(body).withDirectEntity(body).build();
        for (Player p : w.getPlayers()) {
            if (!vulnerable(p)) {
                continue;
            }
            Vector pt = p.getLocation().add(0, 1, 0).toVector();
            double t = Math.max(0, Math.min(len, pt.clone().subtract(from).dot(dir)));
            if (from.clone().add(dir.clone().multiply(t)).distanceSquared(pt) < 1.5 * 1.5) {
                p.damage(rage ? 15 : 12, source);
                p.setVelocity(p.getVelocity().add(dir.clone().multiply(0.9).setY(0.3)));
            }
        }
        endPower();
    }

    private void aimNeedle(Vector at) {
        if (at == null) {
            return;
        }
        Location l = body.getLocation();
        double dx = at.getX() - l.getX();
        double dz = at.getZ() - l.getZ();
        double yaw = Math.toRadians(body.getBodyYaw());
        double mx = dx * Math.cos(yaw) + dz * Math.sin(yaw);
        double mz = -dx * Math.sin(yaw) + dz * Math.cos(yaw);
        float want = (float) Math.toDegrees(Math.atan2(mx, mz));
        float diff = ((want - needleYaw) % 360 + 540) % 360 - 180;
        needleYaw += diff * 0.35f;
    }

    /** Onde de Bornage : bras levés (1,2 s), puis le sol est frappé et une onde s'étend jusqu'à 14 blocs (sauter l'évite). */
    private void slam() {
        Location l = body.getLocation();
        World w = l.getWorld();
        if (powerTick < 24) {
            armPose += (-165 - armPose) * 0.25f;
            body.setVelocity(new Vector(0, body.getVelocity().getY(), 0));
            if (powerTick % 3 == 0) {
                w.spawnParticle(Particle.ELECTRIC_SPARK, l.clone().add(0, 4.2, 0), 12, 1, 0.4, 1, 0.1);
            }
            return;
        }
        if (powerTick == 24) {
            armPose = 15;
            waveRadius = 1.5;
            w.playSound(l, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 3f, 0.6f);
            w.playSound(l, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 0.7f);
            w.spawnParticle(Particle.EXPLOSION, l, 3, 0.6, 0.2, 0.6, 0);
        }
        waveRadius += 0.55;
        BlockData dust = Material.OXIDIZED_COPPER.createBlockData();
        int points = (int) Math.min(90, waveRadius * 6);
        for (int i = 0; i < points; i++) {
            double a = 2 * Math.PI * i / points;
            double x = l.getX() + Math.cos(a) * waveRadius;
            double z = l.getZ() + Math.sin(a) * waveRadius;
            w.spawnParticle(Particle.DUST_PILLAR, x, l.getY() + 0.1, z, 2, 0.1, 0, 0.1, 0, dust);
        }
        for (Player p : w.getPlayers()) {
            if (!vulnerable(p) || hit.contains(p.getUniqueId())) {
                continue;
            }
            Location pl = p.getLocation();
            double d = Math.hypot(pl.getX() - l.getX(), pl.getZ() - l.getZ());
            if (Math.abs(d - waveRadius) < 0.8 && Math.abs(pl.getY() - l.getY()) < 2.5 && grounded(p)) {
                hit.add(p.getUniqueId());
                p.damage(rage ? 13 : 10, DamageSource.builder(DamageType.MOB_ATTACK).withCausingEntity(body).withDirectEntity(body).build());
                Vector out = pl.toVector().subtract(l.toVector()).setY(0);
                if (out.lengthSquared() > 0.01) {
                    out.normalize();
                }
                p.setVelocity(out.multiply(1.2).setY(0.55));
            }
        }
        if (waveRadius >= 14) {
            endPower();
        }
    }

    @SuppressWarnings("deprecation")
    private static boolean grounded(Player p) {
        return p.isOnGround();
    }

    /** Chaînes de cuivre : des chaînes relient le colosse aux joueurs éloignés, puis les ramènent à lui (avec lenteur). */
    private void chains(List<Player> here) {
        Location l = body.getLocation().add(0, 2.7, 0);
        List<Player> caught = new ArrayList<>();
        for (Player p : here) {
            double d = p.getLocation().distance(body.getLocation());
            if (d > 4 && d < 20) {
                caught.add(p);
            }
        }
        if (powerTick < 10) {
            if (powerTick % 2 == 0) {
                for (Player p : caught) {
                    line(l.toVector(), p.getLocation().add(0, 1, 0).toVector(), new Particle.DustOptions(Color.fromRGB(0x6d8f7a), 1.1f), 0.45);
                }
            }
            armPose += (-90 - armPose) * 0.3f;
            return;
        }
        World w = l.getWorld();
        for (Player p : caught) {
            Vector pull = l.toVector().subtract(p.getLocation().toVector()).setY(0);
            if (pull.lengthSquared() > 0.01) {
                pull.normalize();
            }
            p.setVelocity(pull.multiply(1.6).setY(0.45));
            p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 1, false, true, true));
            w.playSound(p.getLocation(), Sound.ENTITY_FISHING_BOBBER_RETRIEVE, 1.5f, 0.5f);
        }
        w.playSound(l, Sound.BLOCK_CHAIN_BREAK, 2f, 0.6f);
        endPower();
    }

    private static boolean vulnerable(Player p) {
        return !p.isDead() && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE);
    }

    private void line(Vector from, Vector to, Particle.DustOptions dust, double step) {
        World w = body.getWorld();
        Vector d = to.clone().subtract(from);
        double len = d.length();
        if (len < 0.01) {
            return;
        }
        d.multiply(1 / len);
        for (double t = 0; t <= len; t += step) {
            Vector p = from.clone().add(d.clone().multiply(t));
            w.spawnParticle(Particle.DUST, p.getX(), p.getY(), p.getZ(), 1, 0, 0, 0, 0, dust);
        }
    }

    // ───────────────────────────── Dégâts ─────────────────────────────

    void onDamage(EntityDamageEvent e) {
        switch (e.getCause()) {
            case FIRE, FIRE_TICK, LAVA, HOT_FLOOR, CAMPFIRE, FALL, DROWNING, SUFFOCATION, CRAMMING, FREEZE, CONTACT, POISON, WITHER -> {
                e.setCancelled(true);
                return;
            }
            case PROJECTILE -> e.setDamage(e.getDamage() * 0.7);
            case BLOCK_EXPLOSION, ENTITY_EXPLOSION -> e.setDamage(e.getDamage() * 0.5);
            default -> {
            }
        }
        if (e instanceof EntityDamageByEntityEvent by && fight.isGuardian(RitualBattle.source(by.getDamager()))) {
            e.setCancelled(true);
            return;
        }
        flash = 4;
        for (BlockDisplay d : displays) {
            d.setGlowColorOverride(Color.fromRGB(rage ? 0xff3030 : 0xffffff));
            d.setGlowing(true);
        }
    }

    // ───────────────────────────── Modèle ─────────────────────────────

    private int indexOf(Anim anim) {
        for (int i = 0; i < parts.size(); i++) {
            if (parts.get(i).anim() == anim) {
                return i;
            }
        }
        return 0;
    }

    private void pose() {
        Location base = body.getLocation();
        float yaw = body.getBodyYaw();
        base.setYaw(yaw);
        base.setPitch(0);
        boolean moved = last == null || last.getWorld() != base.getWorld() || last.distanceSquared(base) > 0.0004
                || Math.abs(last.getYaw() - yaw) > 0.5f;
        double step = last == null || last.getWorld() != base.getWorld() ? 0 : Math.hypot(base.getX() - last.getX(), base.getZ() - last.getZ());
        stride += (Math.min(0.4, step) - stride) * 0.3;
        walk += Math.min(0.4, step) * 2.6;
        if (moved) {
            for (BlockDisplay d : displays) {
                if (d.isValid()) {
                    d.teleport(base);
                }
            }
        }
        last = base;
        if (tick % 2 == 0) {
            for (int i = 0; i < parts.size(); i++) {
                BlockDisplay d = displays.get(i);
                if (!d.isValid() || parts.get(i).anim() == Anim.NONE) {
                    continue;
                }
                d.setInterpolationDelay(0);
                d.setInterpolationDuration(2);
                d.setTransformation(transform(parts.get(i)));
            }
        }
    }

    private Transformation transform(Part p) {
        Quaternionf q = new Quaternionf();
        float scale = 1f;
        double swing = Math.sin(walk) * Math.min(1, stride / 0.12);
        switch (p.anim()) {
            case LEG_L -> q.rotateX(rad(25 * swing));
            case LEG_R -> q.rotateX(rad(-25 * swing));
            case ARM_L -> q.rotateX(rad(armPose - 18 * swing));
            case ARM_R -> q.rotateX(rad(armPose + 18 * swing));
            case HEAD -> q.rotateX(rad(4 * Math.sin(tick / 12.0)));
            case CORE -> {
                q.rotateY(rad(tick * (rage ? 9 : 4)));
                scale = 1f + 0.15f * (float) Math.sin(tick / (rage ? 2.5 : 5.0));
            }
            case NEEDLE -> q.rotateY(rad(needleYaw));
            case RING_A -> q.rotateY(ringSpin).rotateX(rad(18));
            case RING_B -> q.rotateY(-ringSpin * 1.3f).rotateX(rad(72));
            default -> {
            }
        }
        if (p.rz() != 0) {
            q.rotateZ(rad(p.rz()));
        }
        Vector3f size = new Vector3f(p.sx() * scale, p.sy() * scale, p.sz() * scale);
        Vector3f off = p.anim() == Anim.CORE ? new Vector3f(-size.x / 2, -size.y / 2, -size.z / 2) : new Vector3f(p.ox(), p.oy(), p.oz());
        Vector3f t = q.transform(off).add(p.px(), p.py(), p.pz());
        return new Transformation(t, q, size, new Quaternionf());
    }

    private static float rad(double degrees) {
        return (float) Math.toRadians(degrees);
    }

    // ───────────────────────────── Mort ─────────────────────────────

    private void startDeath() {
        dying = 0;
        power = Power.NONE;
        Location l = last != null ? last : body.getLocation();
        World w = l.getWorld();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 0; i < displays.size(); i++) {
            scatter.add(new Vector(r.nextDouble(-1, 1), r.nextDouble(0.2, 1.2), r.nextDouble(-1, 1)).normalize().multiply(r.nextDouble(0.08, 0.22)));
        }
        w.playSound(l, Sound.ENTITY_IRON_GOLEM_DEATH, 3f, 0.5f);
        w.playSound(l, Sound.ENTITY_WITHER_DEATH, 1.5f, 1.4f);
        w.spawnParticle(Particle.EXPLOSION_EMITTER, l.clone().add(0, 2, 0), 1);
        w.spawnParticle(Particle.END_ROD, l.clone().add(0, 2.5, 0), 120, 0.8, 1.5, 0.8, 0.2);
        w.spawnParticle(Particle.REVERSE_PORTAL, l.clone().add(0, 2.5, 0), 150, 1, 2, 1, 0.3);
        if (body.isValid()) {
            body.remove();
        }
    }

    private void dyingTick() {
        dying++;
        Location base = last;
        if (base == null) {
            remove();
            return;
        }
        World w = base.getWorld();
        float shrink = Math.max(0.05f, 1f - dying / 50f);
        for (int i = 0; i < displays.size(); i++) {
            BlockDisplay d = displays.get(i);
            if (!d.isValid()) {
                continue;
            }
            Vector v = scatter.get(i);
            d.teleport(base.clone().add(v.clone().multiply(dying).add(new Vector(0, -0.004 * dying * dying * 0.5, 0))));
            if (dying % 2 == 0) {
                Part p = parts.get(i);
                Transformation t = transform(p);
                Quaternionf spin = new Quaternionf().rotateXYZ(rad(dying * 9 * (i % 3)), rad(dying * 7), rad(dying * 5 * (i % 2)));
                Vector3f size = new Vector3f(p.sx() * shrink, p.sy() * shrink, p.sz() * shrink);
                d.setInterpolationDelay(0);
                d.setInterpolationDuration(2);
                d.setTransformation(new Transformation(t.getTranslation(), spin.mul(t.getLeftRotation()), size, new Quaternionf()));
            }
        }
        if (dying % 5 == 0) {
            w.spawnParticle(Particle.END_ROD, base.clone().add(0, 2.5, 0), 20, 1.5, 1.5, 1.5, 0.1);
        }
        if (dying == 40) {
            w.spawnParticle(Particle.TOTEM_OF_UNDYING, base.clone().add(0, 2.5, 0), 160, 1, 1.5, 1, 0.6);
            w.playSound(base, Sound.BLOCK_BEACON_DEACTIVATE, 2f, 0.6f);
        }
        if (dying >= 60) {
            remove();
        }
    }
}
