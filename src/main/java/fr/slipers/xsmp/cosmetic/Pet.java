package fr.slipers.xsmp.cosmetic;

import fr.slipers.xsmp.rig.Anims;
import fr.slipers.xsmp.rig.Frame;
import fr.slipers.xsmp.rig.PetAnims;
import fr.slipers.xsmp.rig.Rig;
import io.papermc.paper.entity.TeleportFlag;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Un compagnon 3D : il suit son joueur à sa façon (le renard et le golem marchent, les autres volent près de son épaule),
 * s'assoit quand il ne bouge plus et fait la fête quand on le caresse. Ni collision, ni zone de clic : il ne gêne jamais.
 * Son modèle est monté sur un support invisible : un seul objet se déplace, tous ses os le suivent.
 */
final class Pet {

    /** Plus loin que ça, il réapparaît près de son joueur. */
    private static final double FAR = 14;
    /** Ticks sans bouger avant qu'il s'assoie. */
    private static final int SETTLE = 60;

    final Cosmetic kind;
    private final Plugin plugin;
    private final boolean flies;
    private final Frame.Animator animator;
    private final Set<UUID> viewers = new HashSet<>();
    private World world;
    private ItemDisplay seat;
    private Rig rig;
    private final Vector pos = new Vector();
    private final Vector vel = new Vector();
    private double fall;
    private float yaw;
    private float look;
    private float pitch;
    private double walk;
    private double pace;
    private boolean coming;
    private boolean crowded;
    private int tick;
    private int rest;
    private int stuck;
    private String act = "";
    private int actAt;

    Pet(Plugin plugin, Cosmetic kind) {
        this.plugin = plugin;
        this.kind = kind;
        this.flies = kind != Cosmetic.RENARD && kind != Cosmetic.GOLEM;
        this.animator = Anims.of(kind.rig());
    }

    // ───────────────────────────── Chaque tick ─────────────────────────────

    /**
     * Un tick de plus. {@code feet}, {@code eye} : son joueur ; {@code mounted} : il plane ou va à cheval, en bateau ;
     * {@code party} : il danse, son compagnon aussi.
     */
    void update(Location feet, double eye, boolean mounted, boolean party) {
        tick++;
        if (!flies && mounted && feet.getWorld() == world && gap(feet) > 6) {
            removeModel(); // il ne court pas après un cheval ou des élytres : il revient à l'arrivée
            return;
        }
        if (rig == null || !rig.valid() || !seat.isValid() || feet.getWorld() != world) {
            if (!flies && mounted) {
                return;
            }
            removeModel();
            appear(feet);
        } else if (gap(feet) > FAR || Math.abs(feet.getY() - pos.getY()) > 9 && !flies || stuck > 40) {
            removeModel();
            appear(feet);
        }
        Vector before = pos.clone();
        if (flies) {
            fly(feet, eye);
        } else {
            step(feet);
        }
        Vector moved = pos.clone().subtract(before);
        double speed = Math.hypot(moved.getX(), moved.getZ());
        pace += (Math.min(1, speed / 0.16) - pace) * 0.25;
        walk += speed;
        face(feet, eye, moved, speed);
        rest = speed < 0.02 ? rest + 1 : 0;
        behave(party);
        if (moved.lengthSquared() > 1.0E-6) {
            seat.teleport(new Location(world, pos.getX(), pos.getY(), pos.getZ(), 0, 0), TeleportFlag.EntityState.RETAIN_PASSENGERS);
        }
        if (tick % 2 == 0) {
            Frame f = new Frame(tick / 20.0, walk, pace, act, (tick - actAt) / 20.0, look, pitch, false, -1);
            rig.frame(yaw, p -> animator.pose(p, f));
        }
    }

    private double gap(Location feet) {
        return Math.hypot(feet.getX() - pos.getX(), feet.getZ() - pos.getZ()) + (flies ? Math.abs(feet.getY() + 1.4 - pos.getY()) : 0);
    }

    /** Il apparaît derrière son joueur, un peu sur le côté. */
    private void appear(Location feet) {
        world = feet.getWorld();
        double a = Math.toRadians(feet.getYaw());
        double x = feet.getX() + Math.sin(a) * 1.2 - Math.cos(a) * 0.8;
        double z = feet.getZ() - Math.cos(a) * 1.2 - Math.sin(a) * 0.8;
        double y = flies ? feet.getY() + 1.3 : ground(x, feet.getY(), z, 1.2, 3);
        if (!Double.isFinite(y)) {
            x = feet.getX();
            z = feet.getZ();
            y = feet.getY();
        }
        pos.setX(x).setY(y).setZ(z);
        vel.zero();
        fall = 0;
        stuck = 0;
        yaw = feet.getYaw();
        Location at = new Location(world, x, y, z, 0, 0);
        seat = world.spawn(at, ItemDisplay.class, d -> {
            own(d);
            d.setTeleportDuration(2);
        });
        rig = new Rig(kind.rig(), at, yaw, kind.size(), 3, null, this::own);
        rig.mount(seat);
        for (UUID id : viewers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                parts().forEach(e -> p.showEntity(plugin, e));
            }
        }
    }

    private void own(ItemDisplay d) {
        d.setPersistent(false);
        d.setVisibleByDefault(false);
        d.addScoreboardTag(CosmeticRig.TAG);
        d.setViewRange(0.6f);
    }

    // ───────────────────────────── Voler ─────────────────────────────

    /** Près de l'épaule droite ; quand son joueur ne bouge plus, il va et vient lentement autour de lui. */
    private void fly(Location feet, double eye) {
        double a = Math.toRadians(feet.getYaw() + (rest > 100 ? 38 * Math.sin((rest - 100) * 0.012) : 0));
        double side = 0.95;
        double back = 0.35;
        Vector want = new Vector(feet.getX() - Math.cos(a) * side + Math.sin(a) * back, feet.getY() + eye - kind.size() * 0.55, feet.getZ() - Math.sin(a) * side - Math.cos(a) * back);
        if (tick % 5 == 0) {
            crowded = !world.isChunkLoaded(want.getBlockX() >> 4, want.getBlockZ() >> 4)
                    || !world.getBlockAt(want.getBlockX(), want.getBlockY(), want.getBlockZ()).isPassable();
        }
        if (crowded) {
            // Un mur à cet endroit : il passe au-dessus de sa tête
            want.setX(feet.getX()).setY(feet.getY() + eye + 0.35).setZ(feet.getZ());
        }
        Vector gap = want.subtract(pos);
        double k = Math.min(0.5, 0.14 + gap.length() * 0.05);
        vel.multiply(0.6).add(gap.multiply(k * 0.4));
        pos.add(vel);
    }

    // ───────────────────────────── Marcher ─────────────────────────────

    /** Il trotte vers son joueur dès qu'il s'éloigne, et s'arrête à côté de lui. */
    private void step(Location feet) {
        double dx = feet.getX() - pos.getX();
        double dz = feet.getZ() - pos.getZ();
        double far = Math.hypot(dx, dz);
        coming = coming ? far > 1.7 : far > 2.8;
        double speed = coming ? Math.min(0.62, 0.07 + (far - 1.4) * 0.09) : 0;
        double ax = far < 0.01 ? 0 : dx / far * speed;
        double az = far < 0.01 ? 0 : dz / far * speed;
        vel.setX(vel.getX() + (ax - vel.getX()) * 0.3).setZ(vel.getZ() + (az - vel.getZ()) * 0.3);
        double g = move(vel.getX(), vel.getZ());
        if (g == Double.POSITIVE_INFINITY) {
            // Un mur : il le longe
            g = move(vel.getX(), 0);
            if (g == Double.POSITIVE_INFINITY) {
                g = move(0, vel.getZ());
            }
            stuck = coming ? stuck + 1 : 0;
            if (g == Double.POSITIVE_INFINITY) {
                g = pos.getY();
            }
        } else {
            stuck = 0;
        }
        double y = pos.getY();
        if (Double.isNaN(g)) {
            // Le vide sous lui : il reste à la hauteur de son joueur
            pos.setY(y + (feet.getY() - y) * 0.15);
            fall = 0;
        } else if (g > y) {
            pos.setY(Math.min(g, y + 0.1 + (g - y) * 0.4));
            fall = 0;
        } else {
            fall = Math.min(0.9, fall + 0.07);
            pos.setY(Math.max(g, y - fall));
            if (pos.getY() <= g) {
                fall = 0;
            }
        }
    }

    /** Avance s'il peut ; renvoie le sol à cet endroit (l'infini : un mur, il n'a pas bougé). */
    private double move(double dx, double dz) {
        double g = ground(pos.getX() + dx, pos.getY(), pos.getZ() + dz, 1.2, 4);
        if (g != Double.POSITIVE_INFINITY) {
            pos.setX(pos.getX() + dx).setZ(pos.getZ() + dz);
        }
        return g;
    }

    /** Le dessus du sol (ou de l'eau) en ce point, de {@code up} au-dessus à {@code down} au-dessous ; NaN : rien, l'infini : un mur. */
    private double ground(double x, double y, double z, double up, double down) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        if (!world.isChunkLoaded(bx >> 4, bz >> 4)) {
            return Double.NaN;
        }
        for (int by = (int) Math.floor(y + up); by >= Math.floor(y - down) && by >= world.getMinHeight(); by--) {
            Block b = world.getBlockAt(bx, by, bz);
            if (b.isLiquid()) {
                return by + 0.75;
            }
            if (b.isPassable()) {
                continue;
            }
            double top = Double.NaN;
            for (BoundingBox box : b.getCollisionShape().getBoundingBoxes()) {
                if (x - bx >= box.getMinX() && x - bx <= box.getMaxX() && z - bz >= box.getMinZ() && z - bz <= box.getMaxZ()) {
                    top = Double.isNaN(top) ? by + box.getMaxY() : Math.max(top, by + box.getMaxY());
                }
            }
            if (!Double.isNaN(top)) {
                return top > y + up ? Double.POSITIVE_INFINITY : top;
            }
        }
        return Double.NaN;
    }

    // ───────────────────────────── Attitude ─────────────────────────────

    /** Il regarde où il va, puis son joueur ; en vol à l'arrêt, il regarde comme lui. */
    private void face(Location feet, double eye, Vector moved, double speed) {
        double dx = feet.getX() - pos.getX();
        double dz = feet.getZ() - pos.getZ();
        float owner = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float want = speed > 0.05 ? (float) Math.toDegrees(Math.atan2(-moved.getX(), moved.getZ())) : flies ? feet.getYaw() : owner;
        yaw += wrap(want - yaw) * (speed > 0.05 ? 0.25f : 0.1f);
        boolean curious = speed < 0.05 && (!flies || tick / 60 % 3 == 0);
        float turn = curious ? Math.clamp(wrap(owner - yaw), -65f, 65f) : 0;
        look += (turn - look) * 0.15f;
        double dy = feet.getY() + eye - (pos.getY() + kind.size() * 0.7);
        float tilt = curious ? (float) Math.clamp(-Math.toDegrees(Math.atan2(dy, Math.max(0.6, Math.hypot(dx, dz)))), -50, 40) : 0;
        pitch += (tilt - pitch) * 0.15f;
    }

    private static float wrap(float d) {
        d %= 360;
        return d >= 180 ? d - 360 : d < -180 ? d + 360 : d;
    }

    private void behave(boolean party) {
        boolean joy = act.equals("joy") && tick - actAt < PetAnims.JOY * 20;
        if (joy) {
            return;
        }
        if (party) {
            act("joy");
        } else if (!flies && rest > SETTLE) {
            if (!act.equals("sit")) {
                act("sit");
            }
        } else {
            act = "";
        }
        if (kind == Cosmetic.ARPENTEUR && tick % 14 == 0) {
            sparkle(Particle.REVERSE_PORTAL, 1, 0.2, 0.01);
        }
    }

    private void act(String name) {
        act = name;
        actAt = tick;
    }

    /** Son joueur le regarde d'assez près pour le caresser. */
    boolean watched(Location eye) {
        if (rig == null || eye.getWorld() != world) {
            return false;
        }
        Vector to = pos.clone().add(new Vector(0, kind.size() * 0.45, 0)).subtract(eye.toVector());
        double d = to.length();
        return d < 3.6 && to.multiply(1 / d).dot(eye.getDirection()) > Math.cos(Math.atan(0.55 / d));
    }

    /** Une caresse : il fait la fête. */
    void cheer() {
        if (rig == null || act.equals("joy") && tick - actAt < PetAnims.JOY * 20) {
            return;
        }
        rest = 0;
        act("joy");
        sparkle(Particle.HEART, 3, 0.3, 0);
        Sound s = switch (kind) {
            case RENARD -> Sound.ENTITY_FOX_AMBIENT;
            case CHOUETTE -> Sound.ENTITY_PARROT_AMBIENT;
            case DRAGONNET -> Sound.ENTITY_ENDER_DRAGON_GROWL;
            case GOLEM -> Sound.ENTITY_IRON_GOLEM_REPAIR;
            default -> Sound.ENTITY_VEX_AMBIENT;
        };
        float high = switch (kind) {
            case DRAGONNET -> 2f;
            case CHOUETTE, ARPENTEUR -> 0.7f;
            default -> 1.5f;
        };
        for (UUID id : viewers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.getWorld() == world) {
                p.playSound(new Location(world, pos.getX(), pos.getY(), pos.getZ()), s, kind == Cosmetic.DRAGONNET ? 0.2f : 0.5f, high);
            }
        }
    }

    private void sparkle(Particle particle, int count, double spread, double speed) {
        for (UUID id : viewers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.getWorld() == world) {
                p.spawnParticle(particle, pos.getX(), pos.getY() + kind.size() * 0.75 + ThreadLocalRandom.current().nextDouble(0.1), pos.getZ(), count, spread, spread * 0.6, spread, speed);
            }
        }
    }

    // ───────────────────────────── Qui le voit ─────────────────────────────

    private List<Entity> parts() {
        List<Entity> all = new ArrayList<>();
        if (rig != null) {
            all.add(seat);
            all.addAll(rig.displays());
        }
        return all;
    }

    /** Montré à ces joueurs-là, et seulement à eux. */
    void viewers(Collection<Player> wanted) {
        Set<UUID> ids = new HashSet<>();
        for (Player p : wanted) {
            ids.add(p.getUniqueId());
            if (viewers.add(p.getUniqueId()) || seat != null && !p.canSee(seat)) {
                parts().forEach(e -> p.showEntity(plugin, e));
            }
        }
        viewers.removeIf(id -> {
            if (ids.contains(id)) {
                return false;
            }
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                parts().forEach(e -> p.hideEntity(plugin, e));
            }
            return true;
        });
    }

    Location location() {
        return world == null ? null : new Location(world, pos.getX(), pos.getY(), pos.getZ(), yaw, 0);
    }

    private void removeModel() {
        if (rig != null) {
            rig.remove();
            rig = null;
        }
        if (seat != null) {
            seat.remove();
            seat = null;
        }
        rest = 0;
        act = "";
    }

    void remove() {
        removeModel();
        viewers.clear();
    }
}
