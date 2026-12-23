package fr.slipers.xsmp.dungeon;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.boss.Bolt;
import fr.slipers.xsmp.boss.Creature;
import fr.slipers.xsmp.boss.Creatures;
import fr.slipers.xsmp.boss.Field;
import fr.slipers.xsmp.boss.Fx;
import fr.slipers.xsmp.rig.MobAnims;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Une créature de donjon. Chacune a sa façon de se battre : l'Éclat bondit, la Géode s'ouvre pour tirer (et craint alors
 * les coups), le Tailleur fracasse le sol et lance des rochers, le Limier contourne, le Scribe écrit des runes et protège
 * les siens, le Fossoyeur relève un Limier, le Scarabée explose, la Vigie vise au laser, l'Automate charge et pare.
 */
final class DungeonMob extends Creature {

    /** Là où elle se bat : le terrain, plus ses projectiles et ses renforts. */
    interface Arena extends Field {
        void shoot(Bolt bolt);

        /** Un renfort sort de terre ici ; faux s'il y en a déjà trop. */
        boolean raise(Beast beast, Location at);
    }

    final Beast beast;
    final Affix affix;
    private final Arena arena;
    private final double damage;
    private final float size;
    private final Bolt.Spec bolt;
    private final Set<UUID> hit = new HashSet<>();
    private final double side = ThreadLocalRandom.current().nextDouble(-1, 1);
    private int wait;
    private int second;
    private int blink;
    private int boost;
    private int stun;
    private int raised;
    private double shield;
    private int guardHits;
    private Vector aim;
    private boolean exploded;
    private TextDisplay label;

    DungeonMob(XSMPPlugin plugin, Arena arena, Beast beast, Affix affix, Location at, double health, double damage) {
        super(plugin, arena, beast.model, at, new Body(beast.body, beast.bodyScale * size(affix), beast.health * health * (affix != null ? 2.6 : 1),
                beast.speed * (affix == Affix.RAPIDE ? 1.35 : 1), beast.armor + (affix == Affix.BLINDE ? 6 : 0), affix != null ? Math.max(0.5, beast.knockback) : beast.knockback,
                beast.modelScale * size(affix)), null);
        this.arena = arena;
        this.beast = beast;
        this.affix = affix;
        this.size = size(affix);
        this.damage = beast.damage * damage * (affix != null ? 1.25 : 1);
        this.bolt = switch (beast) {
            case GEODE -> new Bolt.Spec("objet/trait_cristal/root", 0.9, this.damage, 0, 0.012, 0, 45, null, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, null);
            case SCRIBE -> new Bolt.Spec("objet/trait_rune/root", 1.0, this.damage, 0.05, 0, 0, 90, Particle.ENCHANT, Sound.BLOCK_DEEPSLATE_BREAK,
                    new PotionEffect(PotionEffectType.SLOWNESS, 40, 0, false, true, true));
            case TAILLEUR -> new Bolt.Spec("objet/trait_roc/root", 1.3, this.damage * 0.8, 0, GRAVITY, 2.4, 80, Particle.ASH, Sound.BLOCK_STONE_BREAK, null);
            default -> null;
        };
        wait = 10 + ThreadLocalRandom.current().nextInt(20);
        second = 80 + ThreadLocalRandom.current().nextInt(100);
        play("spawn", MobAnims.SPAWN);
        asleep(true);
        World w = at.getWorld();
        w.playSound(at, Sound.BLOCK_TRIAL_SPAWNER_SPAWN_MOB, 1f, 0.8f + side() * 0.2f);
        w.spawnParticle(Particle.BLOCK, at.clone().add(0, 0.15, 0), 18, 0.45, 0.1, 0.45, 0, at.clone().subtract(0, 0.5, 0).getBlock().getBlockData());
        rig.tint(tint());
        if (affix != null) {
            label = w.spawn(above(), TextDisplay.class, t -> {
                t.setPersistent(false);
                t.setBillboard(Display.Billboard.CENTER);
                t.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                t.setShadowed(true);
                t.setTeleportDuration(3);
                t.setBrightness(new Display.Brightness(15, 15));
                t.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(0.9f, 0.9f, 0.9f), new Quaternionf()));
                t.text(Text.mm("<" + affix.color + ">◆ " + beast.label + " " + affix.label + " ◆"));
                field.tag(t);
            });
        }
    }

    private static final double GRAVITY = 0.045;

    private static float size(Affix affix) {
        return affix == null ? 1f : 1.3f;
    }

    private float side() {
        return (float) side;
    }

    private Location above() {
        return body.getLocation().add(0, body.getHeight() + 0.75, 0);
    }

    @Override
    protected double stride() {
        return Math.max(0.07, beast.speed * 0.42);
    }

    @Override
    protected Color tint() {
        return affix == null ? null : affix.tint;
    }

    // ───────────────────────────── Tour de jeu ─────────────────────────────

    @Override
    public void update() {
        if (asleep() && !dead() && act().isEmpty()) {
            asleep(false);
        }
        if (label != null && label.isValid() && tick % 2 == 0 && !dead()) {
            label.teleport(above());
        }
        tick();
    }

    @Override
    protected void think() {
        if (wait > 0) {
            wait--;
        }
        if (second > 0) {
            second--;
        }
        if (blink > 0) {
            blink--;
        }
        if (boost > 0 && --boost == 0) {
            pace(1);
        }
        if (stun > 0) {
            stun--;
            halt();
            if (stun % 6 == 0) {
                world().spawnParticle(Particle.CRIT, body.getEyeLocation(), 4, 0.3, 0.2, 0.3, 0.05);
            }
            return;
        }
        if (act().isEmpty()) {
            if (target == null) {
                halt();
                return;
            }
            face(target.getEyeLocation());
        }
        switch (beast) {
            case ECLAT -> eclat();
            case GEODE -> geode();
            case TAILLEUR -> tailleur();
            case LIMIER -> limier();
            case SCRIBE -> scribe();
            case FOSSOYEUR -> fossoyeur();
            case SCARABEE -> scarabee();
            case VIGIE -> vigie();
            case AUTOMATE -> automate();
        }
    }

    private void pace(double factor) {
        set(body, Attribute.MOVEMENT_SPEED, beast.speed * (affix == Affix.RAPIDE ? 1.35 : 1) * factor);
    }

    private int pause(int min, int more) {
        int n = min + ThreadLocalRandom.current().nextInt(more);
        return affix == Affix.RAPIDE ? n * 2 / 3 : n;
    }

    /** Commence un geste, arrêtée et tournée vers sa cible. */
    private void start(String act, double seconds, int pause) {
        halt();
        hit.clear();
        aim = null;
        if (target != null) {
            turnTo(target.getLocation());
        }
        play(act, seconds);
        wait = pause;
    }

    /** Suit sa cible des yeux pendant les {@code ticks} premiers ticks du geste. */
    private void track(int ticks) {
        if (actTick() < ticks && target != null) {
            turnTo(target.getLocation());
        }
    }

    private void hunt(double range) {
        if (distance(target) < range) {
            halt();
        } else {
            walkTo(target.getLocation());
        }
    }

    /** Reste à bonne distance : recule si on l'approche, avance si elle est trop loin ou ne voit plus rien. */
    private void keep(double min, double max) {
        double d = distance(target);
        if (d < min) {
            Vector away = Fx.flat(target.getLocation(), body.getLocation());
            if (away.lengthSquared() < 0.1) {
                away = new Vector(1, 0, 0);
            }
            walkTo(body.getLocation().add(away.multiply(5)));
        } else if (d > max || !body.hasLineOfSight(target)) {
            walkTo(target.getLocation());
        } else if (tick % 50 < 22) {
            // Un pas de côté de temps en temps, pour ne pas rester une cible facile
            Vector to = Fx.flat(body.getLocation(), target.getLocation());
            walkTo(body.getLocation().add(new Vector(-to.getZ(), 0, to.getX()).multiply(side > 0 ? 3 : -3)));
        } else {
            halt();
        }
    }

    private void sound(Sound s, float volume, double pitch) {
        world().playSound(body.getLocation(), s, volume, (float) (pitch / Math.sqrt(size)));
    }

    /** Touche une seule fois par geste ceux qui sont contre elle. */
    private void touch(double range, double dmg, double push, double lift) {
        Location l = body.getLocation();
        for (Player p : fighters()) {
            if (Fx.vulnerable(p) && !hit.contains(p.getUniqueId()) && p.getWorld() == l.getWorld() && Math.abs(p.getY() - l.getY()) < 2.2
                    && Math.hypot(p.getX() - l.getX(), p.getZ() - l.getZ()) < range) {
                hit.add(p.getUniqueId());
                strike(p, dmg, DamageType.MOB_ATTACK, Fx.flat(l, p.getLocation()).multiply(push).setY(lift));
            }
        }
    }

    @Override
    protected void strike(Player p, double damage, DamageType type, Vector push) {
        double before = p.getHealth() + p.getAbsorptionAmount();
        super.strike(p, damage, type, push);
        double taken = before - p.getHealth() - p.getAbsorptionAmount();
        if (affix == Affix.VAMPIRE && taken > 0 && !dead()) {
            body.setHealth(Math.min(body.getAttribute(Attribute.MAX_HEALTH).getValue(), body.getHealth() + taken * 2.5));
            world().spawnParticle(Particle.HEART, above(), 3, 0.3, 0.2, 0.3, 0);
        }
    }

    // ───────────────────────────── La Carrière ─────────────────────────────

    private void eclat() {
        if (act().equals("leap")) {
            track(8);
            if (at(0.45) && target != null) {
                Location l = body.getLocation();
                double d = distance(target);
                body.setVelocity(Fx.flat(l, target.getLocation()).multiply(Math.min(1.0, 0.24 + d * 0.13)).setY(0.36 + Math.max(0, Math.min(0.3, (target.getY() - l.getY()) * 0.12))));
                sound(Sound.BLOCK_AMETHYST_BLOCK_HIT, 1f, 1.5);
            }
            if (actTick() > 9) {
                touch(1.25 * size, damage, 0.35, 0.22);
            }
            return;
        }
        hunt(1.3);
        if (wait <= 0 && distance(target) < 5.6 && body.hasLineOfSight(target)) {
            start("leap", 1.1, pause(30, 22));
            sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.9f, 1.7);
        }
    }

    private void geode() {
        if (act().equals("open")) {
            track(15);
            if (at(0.35)) {
                sound(Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1.4f, 1.2);
            }
            if (at(0.85) && target != null) {
                Location from = body.getLocation().add(0, 1.0 * size, 0).add(forward().multiply(0.7));
                Vector to = target.getLocation().add(0, 1.0, 0).toVector().subtract(from.toVector());
                double len = Math.max(1, to.length());
                to.multiply(0.78 / len).setY(to.getY() + 0.006 * len / 0.78);
                int n = affix != null ? 7 : 5;
                for (int i = 0; i < n; i++) {
                    Vector v = to.clone().rotateAroundY(Math.toRadians((i - (n - 1) / 2.0) * 9));
                    arena.shoot(new Bolt(field, this, bolt, from, v, null));
                }
                sound(Sound.ENTITY_BREEZE_SHOOT, 1f, 1.5);
            }
            return;
        }
        keep(5.5, 12);
        if (wait <= 0 && distance(target) < 16 && body.hasLineOfSight(target)) {
            start("open", 1.75, pause(75, 40));
            sound(Sound.BLOCK_GRINDSTONE_USE, 0.7f, 1.4);
        }
    }

    private void tailleur() {
        if (act().equals("smash")) {
            track(11);
            if (at(0.88)) {
                sweep(3.7 * size, 60, damage, 0.8, 0.4);
                Location c = body.getLocation().add(forward().multiply(2.2 * size));
                sound(Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 1.1f, 0.9);
                sound(Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 1.3f, 0.7);
                Fx.wave(c, 1.4, Material.AMETHYST_BLOCK.createBlockData());
                Fx.wave(c, 2.6, Material.DEEPSLATE.createBlockData());
            }
            return;
        }
        if (act().equals("throw")) {
            track(12);
            if (at(0.68) && target != null) {
                Location from = body.getLocation().add(0, 2.4 * size, 0).add(forward().multiply(0.6));
                arena.shoot(new Bolt(field, this, bolt, from, lob(from, target.getLocation().add(0, 0.3, 0)), null));
                sound(Sound.ENTITY_SNOW_GOLEM_SHOOT, 1.2f, 0.5);
            }
            return;
        }
        hunt(2.7 * size);
        double d = distance(target);
        if (wait <= 0 && d < 3.5 * size) {
            start("smash", 1.6, pause(46, 20));
            sound(Sound.ENTITY_RAVAGER_ROAR, 0.6f, 1.5);
        } else if (second <= 0 && d > 6 && d < 20 && body.hasLineOfSight(target)) {
            start("throw", 1.4, pause(35, 20));
            second = pause(110, 70);
            sound(Sound.BLOCK_DEEPSLATE_BREAK, 1.2f, 0.6);
        }
    }

    /** La vitesse de départ d'un rocher qui doit retomber là. */
    private static Vector lob(Location from, Location to) {
        double d = Math.hypot(to.getX() - from.getX(), to.getZ() - from.getZ());
        double t = Math.max(12, Math.min(34, d / 0.62));
        return new Vector((to.getX() - from.getX()) / t, (to.getY() - from.getY()) / t + GRAVITY * t / 2, (to.getZ() - from.getZ()) / t);
    }

    // ───────────────────────────── La Crypte ─────────────────────────────

    private void limier() {
        if (act().equals("bite")) {
            track(7);
            if (at(0.2) && target != null && distance(target) > 1.3) {
                body.setVelocity(forward().multiply(0.38).setY(0.12));
            }
            if (at(0.4)) {
                sound(Sound.ENTITY_EVOKER_FANGS_ATTACK, 0.8f, 1.4);
                sweep(2.4 * size, 55, damage, 0.28, 0.14);
            }
            return;
        }
        if (act().equals("howl")) {
            if (at(0.5)) {
                sound(Sound.ENTITY_VEX_CHARGE, 1.8f, 0.45);
                for (Creature c : Creatures.all()) {
                    if (c instanceof DungeonMob m && m.beast == Beast.LIMIER && m.arena == arena && !m.dead() && m.location().distanceSquared(location()) < 256) {
                        m.boost = 110;
                        m.pace(1.4);
                        world().spawnParticle(Particle.SOUL_FIRE_FLAME, m.location().add(0, 0.8, 0), 12, 0.3, 0.3, 0.3, 0.03);
                    }
                }
            }
            return;
        }
        // Il contourne : chacun arrive par son côté
        double d = distance(target);
        if (d > 3.2) {
            Vector to = Fx.flat(target.getLocation(), body.getLocation()).rotateAroundY(side * 1.5).multiply(Math.min(3, d * 0.45));
            walkTo(target.getLocation().add(to));
        } else {
            hunt(1.7);
        }
        if (wait <= 0 && d < 2.6 * size) {
            start("bite", 0.75, pause(18, 14));
        } else if (second <= 0 && d > 5) {
            start("howl", 1.6, pause(10, 10));
            second = 320 + ThreadLocalRandom.current().nextInt(160);
        }
    }

    private void scribe() {
        if (act().equals("write")) {
            track(20);
            if (actTick() % 4 == 0) {
                world().spawnParticle(Particle.ENCHANT, body.getEyeLocation(), 6, 0.4, 0.3, 0.4, 0.4);
            }
            if (at(1.0) && target != null) {
                Location from = body.getEyeLocation().add(forward().multiply(0.7));
                Vector v = target.getLocation().add(0, 1.1, 0).toVector().subtract(from.toVector()).normalize().multiply(0.42);
                arena.shoot(new Bolt(field, this, bolt, from, v, target));
                if (affix != null) {
                    arena.shoot(new Bolt(field, this, bolt, from, v.clone().rotateAroundY(0.6), target));
                    arena.shoot(new Bolt(field, this, bolt, from, v.clone().rotateAroundY(-0.6), target));
                }
                sound(Sound.ENTITY_ILLUSIONER_CAST_SPELL, 1f, 1.4);
            }
            return;
        }
        if (act().equals("ward")) {
            if (at(0.9)) {
                int n = 0;
                for (Creature c : Creatures.all()) {
                    if (n < 3 && c instanceof DungeonMob m && m != this && m.arena == arena && !m.dead() && m.shield <= 0 && m.location().distanceSquared(location()) < 200) {
                        m.shield = 10 + damage * 1.6;
                        n++;
                        Fx.line(world(), body.getEyeLocation().toVector(), m.location().add(0, 1, 0).toVector(), Fx.dust(0x43e0d4, 1), 0.4);
                        world().playSound(m.location(), Sound.BLOCK_BEACON_POWER_SELECT, 0.7f, 1.8f);
                    }
                }
            }
            return;
        }
        double d = distance(target);
        if (d < 4 && blink <= 0) {
            Location to = field.spot(4, field.radius() * 0.8);
            if (to.distanceSquared(target.getLocation()) > 40) {
                blink = 150;
                world().spawnParticle(Particle.REVERSE_PORTAL, body.getLocation().add(0, 1, 0), 40, 0.3, 0.6, 0.3, 0.05);
                sound(Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 1f, 1.2);
                blink(to);
                world().spawnParticle(Particle.REVERSE_PORTAL, to.clone().add(0, 1, 0), 40, 0.3, 0.6, 0.3, 0.05);
                return;
            }
        }
        keep(7, 14);
        if (wait <= 0 && d < 20 && body.hasLineOfSight(target)) {
            if (second <= 0) {
                start("ward", 2.0, pause(30, 20));
                second = pause(200, 80);
                sound(Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1.2f, 0.8);
            } else {
                start("write", 1.5, pause(62, 40));
                sound(Sound.ITEM_BOOK_PAGE_TURN, 1.4f, 0.8);
            }
        }
    }

    private void fossoyeur() {
        if (act().equals("swing")) {
            track(9);
            if (at(0.62)) {
                sound(Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.7);
                if (sweep(3.2 * size, 65, damage, 0.75, 0.3) > 0) {
                    sound(Sound.ITEM_SHOVEL_FLATTEN, 1.2f, 0.7);
                }
            }
            return;
        }
        if (act().equals("call")) {
            if (at(1.0)) {
                Location at = body.getLocation().add(forward().multiply(1.8));
                world().spawnParticle(Particle.SOUL, at, 24, 0.5, 0.2, 0.5, 0.04);
                sound(Sound.BLOCK_SOUL_SAND_BREAK, 1.4f, 0.6);
                if (arena.raise(Beast.LIMIER, at)) {
                    raised++;
                }
            }
            return;
        }
        hunt(2.3 * size);
        double d = distance(target);
        if (wait <= 0 && d < 3 * size) {
            start("swing", 1.2, pause(32, 18));
        } else if (second <= 0 && d > 4.5 && raised < (affix != null ? 4 : 2)) {
            start("call", 1.9, pause(20, 20));
            second = pause(260, 120);
            sound(Sound.PARTICLE_SOUL_ESCAPE, 2f, 0.5);
        }
    }

    // ───────────────────────────── La Fonderie ─────────────────────────────

    private void scarabee() {
        if (act().equals("fuse")) {
            if (actTick() % Math.max(2, 7 - actTick() / 5) == 0) {
                sound(Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 0.9 + actTick() * 0.035);
                world().spawnParticle(Particle.SMALL_FLAME, body.getLocation().add(0, 0.7, 0), 5, 0.25, 0.15, 0.25, 0.02);
            }
            if (at(MobAnims.FUSE - 0.05)) {
                explode(3.4 * size, damage);
                body.setHealth(0);
            }
            return;
        }
        hunt(1.5);
        if (distance(target) < 2.3 * size) {
            start("fuse", MobAnims.FUSE, 0);
            sound(Sound.ENTITY_CREEPER_PRIMED, 1f, 1.2);
        }
    }

    /** Une explosion sans dégât aux blocs : les joueurs autour, et les créatures aussi. */
    private void explode(double range, double dmg) {
        if (exploded) {
            return;
        }
        exploded = true;
        Location l = location().add(0, 0.6, 0);
        World w = l.getWorld();
        w.spawnParticle(Particle.EXPLOSION, l, 4, 0.6, 0.3, 0.6, 0);
        w.spawnParticle(Particle.FLAME, l, 45, 0.3, 0.3, 0.3, 0.16);
        w.playSound(l, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.3f);
        for (Player p : fighters()) {
            double d = p.getWorld() == w ? p.getLocation().add(0, 0.8, 0).distance(l) : 99;
            if (d < range && Fx.vulnerable(p)) {
                strike(p, dmg * (1.1 - 0.7 * d / range), DamageType.EXPLOSION, Fx.flat(l, p.getLocation()).multiply(0.75).setY(0.38));
            }
        }
        for (Creature c : Creatures.all()) {
            if (c != this && !c.dead() && c.location().getWorld() == w && c.location().distance(l) < range) {
                c.body().damage(dmg * 1.5);
            }
        }
    }

    private void vigie() {
        if (act().equals("aim")) {
            boolean locked = actTick() > 25;
            if (!locked && target != null) {
                turnTo(target.getLocation());
                face(target.getEyeLocation());
            }
            Location from = body.getEyeLocation().add(forward().multiply(0.4));
            if (!locked && target != null) {
                aim = target.getLocation().add(0, 1.0, 0).toVector().subtract(from.toVector());
            }
            if (aim == null || aim.lengthSquared() < 0.01) {
                return;
            }
            Vector dir = aim.clone().normalize();
            double reach = reach(from, dir, 28);
            if (actTick() < 29) {
                if (actTick() % 2 == 0) {
                    Fx.line(world(), from.toVector(), from.toVector().add(dir.clone().multiply(reach)), Fx.dust(locked ? 0xff2a2a : 0xffa24a, locked ? 0.9 : 0.55), 0.55);
                }
                if (actTick() == 26) {
                    sound(Sound.BLOCK_NOTE_BLOCK_BELL, 1.4f, 1.9);
                }
                return;
            }
            if (actTick() == 29) {
                Vector start = from.toVector();
                Fx.line(world(), start, start.clone().add(dir.clone().multiply(reach)), Fx.dust(0xffd27a, 1.8), 0.22);
                sound(Sound.ENTITY_BLAZE_SHOOT, 1.2f, 1.6);
                sound(Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1.2f, 0.7);
                for (Player p : fighters()) {
                    if (!Fx.vulnerable(p)) {
                        continue;
                    }
                    Vector to = p.getLocation().add(0, 0.95, 0).toVector().subtract(start);
                    double along = to.dot(dir);
                    if (along > 0 && along < reach + 0.4 && to.subtract(dir.clone().multiply(along)).length() < 0.85) {
                        strike(p, damage, DamageType.MOB_PROJECTILE, dir.clone().multiply(0.4).setY(0.2));
                        p.setFireTicks(Math.max(p.getFireTicks(), 40));
                    }
                }
            }
            return;
        }
        keep(8, 18);
        if (wait <= 0 && distance(target) < 26 && body.hasLineOfSight(target)) {
            start("aim", 2.1, pause(70, 40));
            sound(Sound.BLOCK_CONDUIT_ACTIVATE, 1f, 1.8);
        }
    }

    private double reach(Location from, Vector dir, double max) {
        RayTraceResult r = world().rayTraceBlocks(from, dir, max, FluidCollisionMode.NEVER, true);
        return r == null ? max : r.getHitPosition().distance(from.toVector());
    }

    private void automate() {
        switch (act()) {
            case "punch" -> {
                track(10);
                if (at(0.66)) {
                    sound(Sound.BLOCK_PISTON_EXTEND, 1.3f, 0.8);
                    if (sweep(3.4 * size, 50, damage, 1.15, 0.38) > 0) {
                        sound(Sound.ENTITY_IRON_GOLEM_ATTACK, 1f, 0.8);
                    }
                }
                return;
            }
            case "guard" -> {
                track(40);
                return;
            }
            case "charge" -> {
                if (actTick() < 10) {
                    track(10);
                    if (target != null) {
                        aim = Fx.flat(body.getLocation(), target.getLocation());
                    }
                    if (aim != null && actTick() % 3 == 0) {
                        Vector s = body.getLocation().add(0, 0.2, 0).toVector();
                        Fx.line(world(), s, s.clone().add(aim.clone().multiply(9)), Fx.dust(0xff5a2a, 1.1), 0.8);
                    }
                    return;
                }
                if (aim == null || actTick() > 30) {
                    return;
                }
                body.setVelocity(aim.clone().multiply(0.62).setY(body.isOnGround() ? 0 : -0.2));
                world().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, body.getLocation().add(0, 0.2, 0), 1, 0.2, 0.05, 0.2, 0.01);
                if (actTick() % 4 == 0) {
                    sound(Sound.BLOCK_ANVIL_STEP, 1f, 0.7);
                }
                touch(1.7 * size, damage * 1.2, 1.3, 0.45);
                // Un mur ou un pilier l'arrête net : il reste sonné, et sa carapace s'ouvre
                Location front = body.getLocation().add(0, 0.9, 0);
                if (reach(front, aim, 1.3 * size) < 1.1 * size) {
                    stun = 50;
                    play("", 0.05);
                    sound(Sound.BLOCK_ANVIL_LAND, 1f, 0.6);
                    world().spawnParticle(Particle.EXPLOSION, front.add(aim.clone().multiply(0.8)), 1);
                }
                return;
            }
            default -> {
            }
        }
        hunt(2.5 * size);
        double d = distance(target);
        if (guardHits >= 4) {
            guardHits = 0;
            start("guard", 2.0, 6);
            sound(Sound.ITEM_SHIELD_BLOCK, 1.2f, 0.6);
        } else if (wait <= 0 && d < 3.2 * size) {
            start("punch", 1.35, pause(36, 16));
        } else if (second <= 0 && d > 5 && d < 15 && body.hasLineOfSight(target)) {
            start("charge", 1.9, pause(24, 16));
            second = pause(150, 80);
            sound(Sound.BLOCK_BLASTFURNACE_FIRE_CRACKLE, 2f, 0.6);
        }
    }

    // ───────────────────────────── Coups reçus, mort ─────────────────────────────

    @Override
    protected void hurt(EntityDamageEvent e) {
        double k = affix == Affix.BLINDE ? 0.75 : 1;
        if (beast == Beast.GEODE) {
            // Fermée, la pierre encaisse ; ouverte, son cœur est à nu
            boolean open = act().equals("open");
            k *= open ? 1.5 : 0.6;
            sound(open ? Sound.BLOCK_AMETHYST_CLUSTER_BREAK : Sound.BLOCK_BASALT_BREAK, 1f, open ? 1.4 : 1.1);
        } else if (beast == Beast.AUTOMATE) {
            if (act().equals("guard") && front(e)) {
                k *= 0.15;
                sound(Sound.ITEM_SHIELD_BLOCK, 1f, 0.9);
            } else if (stun > 0) {
                k *= 1.5;
            } else if (act().isEmpty()) {
                guardHits++;
            }
        }
        if (shield > 0) {
            double take = Math.min(shield, e.getDamage() * k);
            shield -= take;
            world().playSound(body.getLocation(), shield > 0 ? Sound.BLOCK_BEACON_DEACTIVATE : Sound.BLOCK_GLASS_BREAK, 0.7f, 1.8f);
            Fx.ring(body.getLocation().add(0, 0.8, 0), 0.8, Fx.dust(0x43e0d4, 1), 0.4);
            e.setDamage(Math.max(0, e.getDamage() * k - take));
        } else if (k != 1) {
            e.setDamage(e.getDamage() * k);
        }
        switch (beast.lair()) {
            case CARRIERE -> sound(Sound.BLOCK_AMETHYST_BLOCK_BREAK, 0.8f, 0.9);
            case CRYPTE -> sound(beast == Beast.LIMIER ? Sound.ENTITY_SKELETON_HORSE_HURT : Sound.ENTITY_PARCHED_HURT, 0.8f, 1.1);
            case FONDERIE -> sound(Sound.ENTITY_IRON_GOLEM_HURT, 0.7f, 1.3);
        }
    }

    /** Le coup vient de devant. */
    private boolean front(EntityDamageEvent e) {
        if (!(e instanceof EntityDamageByEntityEvent by)) {
            return false;
        }
        Entity from = by.getDamager() instanceof Projectile p && p.getShooter() instanceof Entity s ? s : by.getDamager();
        return Fx.flat(body.getLocation(), from.getLocation()).dot(forward()) > 0.2;
    }

    @Override
    protected int onDeath() {
        if (label != null) {
            label.remove();
        }
        Location l = location();
        World w = l.getWorld();
        switch (beast.lair()) {
            case CARRIERE -> {
                w.playSound(l, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 1.3f, 0.7f);
                w.spawnParticle(Particle.BLOCK, l.clone().add(0, 0.8, 0), 40, 0.4, 0.5, 0.4, 0, Material.AMETHYST_BLOCK.createBlockData());
            }
            case CRYPTE -> {
                w.playSound(l, beast == Beast.LIMIER ? Sound.ENTITY_SKELETON_HORSE_DEATH : Sound.ENTITY_PARCHED_DEATH, 1f, 0.9f);
                w.spawnParticle(Particle.SOUL, l.clone().add(0, 0.8, 0), 14, 0.3, 0.5, 0.3, 0.04);
            }
            case FONDERIE -> {
                w.playSound(l, Sound.ENTITY_COPPER_GOLEM_DEATH, 1.3f, 0.8f);
                w.spawnParticle(Particle.LAVA, l.clone().add(0, 0.8, 0), 8, 0.3, 0.3, 0.3, 0);
            }
        }
        return exploded ? 2 : (int) (MobAnims.DEATH * 20);
    }

    @Override
    protected void deathTick(int t) {
        if (affix == Affix.EXPLOSIF) {
            if (t < 16 && t % 4 == 0) {
                location().getWorld().playSound(location(), Sound.BLOCK_NOTE_BLOCK_HAT, 1.2f, 1f + t * 0.05f);
            } else if (t == 16) {
                explode(3.6, damage);
            }
        }
        if (t == (int) (MobAnims.DEATH * 20) - 4) {
            Location l = location();
            l.getWorld().spawnParticle(Particle.POOF, l.add(0, 0.4, 0), 8, 0.3, 0.2, 0.3, 0.02);
        }
    }

    @Override
    public void remove() {
        super.remove();
        if (label != null) {
            label.remove();
        }
    }

    static List<Affix> affixes() {
        return List.of(Affix.values());
    }
}
