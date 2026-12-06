package fr.slipers.xsmp.claim;

import com.destroystokyo.paper.ParticleBuilder;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * La météorite qui annonce le nouvel autel (~10 s). Le serveur n'envoie les particules et les entités qu'aux joueurs
 * proches : chaque joueur reçoit donc SA météorite, dans son propre ciel, qui file vers le nouvel autel et disparaît à
 * l'horizon. Près de l'autel (moins de 160 blocs), tout le monde voit la même : elle arrive de la direction de l'ancien
 * autel et s'écrase sur le site, où l'autel se bâtit. Le Nether n'a pas de ciel : message seulement.
 */
final class Meteor {

    /** Durée de la chute (ticks), puis de la lueur finale. */
    static final int FALL = 190;
    private static final int END = FALL + 20;
    /** En deçà, le joueur voit la météorite s'écraser sur l'autel. */
    private static final double NEAR = 160;
    private static final Color HOT = Color.fromRGB(0xff7a1a);
    private static final Color CORE = Color.fromRGB(0xffb347);
    private static final Color PALE = Color.fromRGB(0xffe3a0);

    private final XSMPPlugin plugin;
    /** Le point d'impact : le centre de l'autel, au ras du sol. */
    private final Location target;
    /** Direction horizontale (unitaire) d'où arrive la météorite près de l'autel : vers l'ancien autel. */
    private final Vector from;
    private final Runnable impact;
    private final List<Path> paths = new ArrayList<>();
    private BukkitTask task;
    private int t;
    private boolean landed;

    private static final class Path {
        final UUID player;
        final World world;
        final Location start;
        final Location end;
        final Vector dir;
        final boolean hits;
        BlockDisplay head;

        Path(Player p, Location start, Location end, Vector dir, boolean hits) {
            this.player = p.getUniqueId();
            this.world = p.getWorld();
            this.start = start;
            this.end = end;
            this.dir = dir;
            this.hits = hits;
        }
    }

    Meteor(XSMPPlugin plugin, Location target, Vector from, Runnable impact) {
        this.plugin = plugin;
        this.target = target;
        Vector f = from == null ? null : from.clone().setY(0);
        if (f == null || f.lengthSquared() < 1e-6) {
            double a = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
            f = new Vector(Math.cos(a), 0, Math.sin(a));
        }
        this.from = f.normalize();
        this.impact = impact;
    }

    void start() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            Path path = path(p);
            if (path != null) {
                paths.add(path);
                Location sky = p.getLocation().add(path.dir.clone().multiply(10)).add(0, 8, 0);
                p.playSound(sky, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST_FAR, SoundCategory.AMBIENT, 1f, 0.5f);
                p.playSound(sky, Sound.ITEM_ELYTRA_FLYING, SoundCategory.AMBIENT, 0.9f, 0.55f);
                p.sendActionBar(Text.mm("<#ffd27f>✦ Une météorite traverse le ciel… <white>lève les yeux !"));
            } else {
                p.playSound(p.getLocation(), Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST_FAR, SoundCategory.AMBIENT, 0.6f, 0.5f);
                p.sendActionBar(Text.mm("<#ffd27f>✦ Le ciel de l'Overworld s'embrase : une météorite tombe…"));
            }
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    boolean running() {
        return task != null;
    }

    /** Arrêt du serveur : l'autel se bâtit tout de suite, sans le spectacle. */
    void finishNow() {
        stop();
        if (!landed) {
            landed = true;
            impact.run();
        }
    }

    /** Interrompt tout (un admin a bâti un autre autel) : pas d'impact. */
    void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        for (Path p : paths) {
            removeHead(p);
        }
        paths.clear();
    }

    /** Le trajet de la météorite dans le ciel de ce joueur (null : pas de ciel, ou joueur trop haut ou trop bas). */
    private Path path(Player p) {
        World w = p.getWorld();
        if (w.getEnvironment() == World.Environment.NETHER) {
            return null;
        }
        Location eye = p.getEyeLocation();
        boolean same = w.equals(target.getWorld());
        double hx;
        double hz;
        if (same) {
            hx = target.getX() - eye.getX();
            hz = target.getZ() - eye.getZ();
        } else {
            double a = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
            hx = Math.cos(a);
            hz = Math.sin(a);
        }
        double dist = Math.hypot(hx, hz);
        if (same && dist <= NEAR) {
            // Près de l'autel : la même pour tous, depuis l'ancien autel jusqu'au site
            Location start = target.clone().add(from.clone().multiply(190)).add(0, 150, 0);
            Vector dir = dist < 1 ? from.clone().multiply(-1) : new Vector(hx / dist, 0, hz / dist);
            return new Path(p, start, target.clone(), dir, true);
        }
        Vector dir = new Vector(hx / dist, 0, hz / dist);
        Vector side = new Vector(-dir.getZ(), 0, dir.getX());
        double sky = Math.max(eye.getY(), w.getHighestBlockYAt(eye.getBlockX(), eye.getBlockZ()) + 2.0);
        Location start = eye.clone().add(dir.clone().multiply(-45)).add(side.multiply(55));
        start.setY(sky + 130);
        Location end = eye.clone().add(dir.clone().multiply(125));
        end.setY(sky + 4);
        return new Path(p, start, end, dir, false);
    }

    /** Position à l'avancée f (0 → 1) : elle file droit et plonge de plus en plus vite. */
    private static Location at(Path p, double f) {
        double dive = Math.pow(f, 1.6);
        return new Location(p.world, p.start.getX() + (p.end.getX() - p.start.getX()) * f, p.start.getY() + (p.end.getY() - p.start.getY()) * dive,
                p.start.getZ() + (p.end.getZ() - p.start.getZ()) * f);
    }

    private void tick() {
        t++;
        if (t <= FALL) {
            double f = t / (double) FALL;
            for (Iterator<Path> it = paths.iterator(); it.hasNext(); ) {
                Path path = it.next();
                Player p = Bukkit.getPlayer(path.player);
                if (p == null || p.getWorld() != path.world) {
                    removeHead(path);
                    it.remove();
                    continue;
                }
                Location head = at(path, f);
                draw(p, head);
                moveHead(path, p, head);
                if (t % 50 == 0) {
                    p.playSound(p.getLocation().add(path.dir.clone().multiply(8)).add(0, 6, 0), Sound.BLOCK_FIRE_AMBIENT, SoundCategory.AMBIENT, 1f, 0.6f);
                }
            }
        }
        if (t == FALL) {
            for (Path path : paths) {
                removeHead(path);
                Player p = Bukkit.getPlayer(path.player);
                if (p != null && !path.hits) {
                    horizon(p, path);
                }
            }
            crash();
            landed = true;
            impact.run();
        }
        if (t > FALL && t <= END && t % 4 == 0) {
            // La lueur de l'impact s'éteint doucement à l'horizon
            for (Path path : paths) {
                Player p = Bukkit.getPlayer(path.player);
                if (p != null && !path.hits && p.getWorld() == path.world) {
                    fx(p, Particle.FLASH, path.end, 1, 0.5, 0, PALE);
                    fx(p, Particle.CAMPFIRE_SIGNAL_SMOKE, path.end, 2, 1.5, 0.02, null);
                }
            }
        }
        if (t >= END) {
            stop();
        }
    }

    /** La tête incandescente et sa traînée, pour ce joueur seulement (force : visible de loin). */
    private void draw(Player p, Location head) {
        fx(p, Particle.FLAME, head, 6, 0.35, 0.04, null);
        fx(p, Particle.DUST, head, 5, 0.5, 0, new Particle.DustOptions(HOT, 4f));
        fx(p, Particle.DUST, head, 3, 0.25, 0, new Particle.DustOptions(PALE, 2.5f));
        if (t % 2 == 0) {
            fx(p, Particle.FLASH, head, 1, 0, 0, CORE);
            fx(p, Particle.CAMPFIRE_SIGNAL_SMOKE, head, 1, 0.2, 0.005, null);
        }
        if (t % 3 == 0) {
            fx(p, Particle.LAVA, head, 2, 0.3, 0, null);
        }
        if (t % 4 == 0) {
            fx(p, Particle.EXPLOSION, head, 1, 0.3, 0, null);
        }
        fx(p, Particle.FIREWORK, head, 3, 0.5, 0.06, null);
        fx(p, Particle.END_ROD, head, 1, 0.4, 0.02, null);
    }

    private static void fx(Player p, Particle particle, Location l, int count, double offset, double speed, Object data) {
        ParticleBuilder b = new ParticleBuilder(particle).location(l).receivers(p).force(true).count(count).offset(offset, offset, offset).speed(speed);
        if (data != null) {
            b.data(data);
        }
        b.spawn();
    }

    /** Un bloc de magma géant et lumineux, vu par ce joueur seul, là où son chunk est chargé. */
    private void moveHead(Path path, Player p, Location head) {
        World w = path.world;
        if (!w.isChunkLoaded(head.getBlockX() >> 4, head.getBlockZ() >> 4)) {
            removeHead(path);
            return;
        }
        if (path.head == null || !path.head.isValid()) {
            path.head = w.spawn(head, BlockDisplay.class, d -> {
                d.setBlock(Material.MAGMA_BLOCK.createBlockData());
                d.setPersistent(false);
                d.setVisibleByDefault(false);
                d.setBrightness(new Display.Brightness(15, 15));
                d.setGlowing(true);
                d.setGlowColorOverride(HOT);
                d.setViewRange(8f);
                d.setTeleportDuration(2);
                d.setTransformation(new Transformation(new Vector3f(-1.25f, -1.25f, -1.25f), new Quaternionf(), new Vector3f(2.5f, 2.5f, 2.5f),
                        new Quaternionf()));
            });
            p.showEntity(plugin, path.head);
            return;
        }
        if (t % 2 == 0) {
            Location l = head.clone();
            l.setYaw((t * 17) % 360);
            path.head.teleport(l);
        }
    }

    private static void removeHead(Path path) {
        if (path.head != null) {
            path.head.remove();
            path.head = null;
        }
    }

    /** Loin de l'autel : la météorite passe l'horizon, un éclair de lumière, un grondement lointain. */
    private static void horizon(Player p, Path path) {
        fx(p, Particle.FLASH, path.end, 3, 1.0, 0, PALE);
        fx(p, Particle.EXPLOSION_EMITTER, path.end, 1, 0, 0, null);
        Location toward = p.getLocation().add(path.dir.clone().multiply(12));
        p.playSound(toward, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.AMBIENT, 0.5f, 0.5f);
        p.playSound(toward, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, SoundCategory.AMBIENT, 0.35f, 0.6f);
    }

    /** Sur le site : le choc, visible et audible de loin. */
    private void crash() {
        World w = target.getWorld();
        Location l = target.clone().add(0, 0.5, 0);
        w.strikeLightningEffect(l);
        w.spawnParticle(Particle.EXPLOSION_EMITTER, l, 2, 1, 0.5, 1, 0, null, true);
        w.spawnParticle(Particle.FLASH, l, 3, 1, 1, 1, 0, PALE, true);
        w.spawnParticle(Particle.LAVA, l, 40, 2.5, 0.5, 2.5, 0, null, true);
        w.spawnParticle(Particle.FLAME, l, 140, 2.5, 0.8, 2.5, 0.18, null, true);
        w.spawnParticle(Particle.CAMPFIRE_SIGNAL_SMOKE, l, 30, 2.5, 0.5, 2.5, 0.03, null, true);
        w.spawnParticle(Particle.END_ROD, l, 60, 1.5, 2, 1.5, 0.2, null, true);
        w.playSound(l, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.AMBIENT, 4f, 0.6f);
        w.playSound(l, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, SoundCategory.AMBIENT, 2f, 0.8f);
        w.playSound(l, Sound.BLOCK_BEACON_POWER_SELECT, SoundCategory.AMBIENT, 2f, 0.8f);
    }
}
