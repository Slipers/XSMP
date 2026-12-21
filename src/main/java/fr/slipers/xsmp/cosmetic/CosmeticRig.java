package fr.slipers.xsmp.cosmetic;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Les cosmétiques qui suivent un corps (joueur, ou personnage de l'aperçu) : auréole, lanterne. Chacun est
 * un objet 3D du pack, replacé à chaque tick et animé par sa transformation (le jeu fait le mouvement image par image).
 * <p>
 * Repère : l'objet est posé aux pieds du corps, sans rotation ; tout le reste (côté, hauteur, orientation du corps,
 * animation) est dans sa transformation. Le jeu retourne un objet de 180° autour de la verticale avant de le dessiner :
 * c'est compté dans {@link #rotation}. Dans les modèles, +X est la droite du porteur et +Z son dos.
 */
public final class CosmeticRig {

    /** Étiquette des objets des cosmétiques (jamais sauvegardés : ils disparaissent avec le serveur). */
    public static final String TAG = "xsmp_cosmetic";
    private static final Quaternionf FLIP = new Quaternionf().rotationY((float) Math.PI);
    private static final Quaternionf UNFLIP = new Quaternionf(FLIP).invert();

    private enum Part {
        HALO, LANTERN, HAT, CROWN
    }

    private final Plugin plugin;
    /** Ticks pour aller d'une position à la suivante (le jeu fait le mouvement image par image). */
    private final int smooth;
    private final Map<Part, ItemDisplay> parts = new EnumMap<>(Part.class);
    private final Set<UUID> viewers = new HashSet<>();
    private World world;
    private Vector anchor;
    // Animation
    private long tick;
    private double haloSpin;
    private Vector lantern;
    /** Où sont les objets pour le serveur (montés sur le joueur, son jeu les place lui-même : voir {@link Riders}). */
    private Vector sent;
    /** Objets créés ou retirés, ou nouveaux spectateurs : il faut redire à leurs jeux sur qui ils sont montés. */
    private boolean changed;

    public CosmeticRig(Plugin plugin) {
        this(plugin, 3);
    }

    public CosmeticRig(Plugin plugin, int smooth) {
        this.plugin = plugin;
        this.smooth = smooth;
    }

    /**
     * Ce que fait le corps à ce tick. {@code lift} : où le jeu accroche ce qui monte sur lui (par rapport à ses pieds),
     * quand les objets lui sont accrochés ; null sinon (objets posés aux pieds). {@code head} : la tête du mob dont il a
     * l'apparence (null : un joueur) ; {@code pitch} : vers où elle penche.
     */
    public record Pose(Location feet, float bodyYaw, double eyeHeight, boolean sneaking, boolean airborne, double speed, double scale, Vector lift,
                       MobHead head, float pitch) {

        public Pose(Location feet, float bodyYaw, double eyeHeight, boolean sneaking, boolean airborne, double speed, double scale, Vector lift) {
            this(feet, bodyYaw, eyeHeight, sneaking, airborne, speed, scale, lift, null, 0);
        }
    }

    /**
     * Replace et anime les cosmétiques {@code shown} sur ce corps (les autres disparaissent). Un grand saut (autre
     * monde, téléportation) recrée les objets sur place, plutôt que de les faire voler jusque-là.
     */
    public void update(Pose pose, Collection<Cosmetic> shown) {
        tick++;
        Location feet = pose.feet();
        Vector at = feet.toVector();
        if (world != feet.getWorld() || anchor == null || anchor.distanceSquared(at) > 36) {
            removeDisplays();
            world = feet.getWorld();
            anchor = at.clone();
            lantern = null;
        }
        Set<Part> wanted = java.util.EnumSet.noneOf(Part.class);
        for (Cosmetic c : shown) {
            switch (c) {
                case HALO -> wanted.add(Part.HALO);
                case LANTERN -> wanted.add(Part.LANTERN);
                case HAT, CROWN -> {
                    // Sur un joueur, il passe par le casque ; sur un mob, c'est un objet posé sur sa tête
                    if (pose.head() != null) {
                        wanted.add(c == Cosmetic.HAT ? Part.HAT : Part.CROWN);
                    }
                }
                default -> {
                }
            }
        }
        parts.entrySet().removeIf(e -> {
            if (!wanted.contains(e.getKey()) || !e.getValue().isValid()) {
                e.getValue().remove();
                changed = true;
                return true;
            }
            return false;
        });
        if (wanted.isEmpty()) {
            return;
        }
        boolean riding = pose.lift() != null;
        // Accrochés : le jeu de chacun les place lui-même. Le serveur les garde seulement près du porteur (pour que les
        // jeux continuent de les connaître), au point où ils sont accrochés : un recalage ne les fait pas sauter.
        Vector place = riding ? at.clone().add(pose.lift()) : at;
        boolean moved = riding ? sent == null || sent.distanceSquared(place) > 16 : anchor.distanceSquared(at) > 1.0E-6;
        if (moved) {
            sent = place.clone();
        }
        anchor = at.clone();
        animate(pose);
        Location loc = new Location(world, place.getX(), place.getY(), place.getZ(), 0, 0);
        for (Part part : wanted) {
            ItemDisplay d = parts.get(part);
            Transformation tr = transform(part, pose);
            if (riding) {
                tr = new Transformation(new Vector3f(tr.getTranslation()).sub(pose.lift().toVector3f()), tr.getLeftRotation(), tr.getScale(), tr.getRightRotation());
            }
            if (d == null) {
                d = spawn(part, loc, tr, riding);
                parts.put(part, d);
                changed = true;
                continue;
            }
            if (moved) {
                d.teleport(loc);
            }
            d.setInterpolationDelay(0);
            d.setTransformation(tr);
        }
        if (wanted.contains(Part.LANTERN) && lantern != null && tick % 25 == 0 && ThreadLocalRandom.current().nextInt(3) == 0) {
            sparkle(Particle.FIREFLY, lantern.clone().add(new Vector(0, -0.1 * pose.scale(), 0)), 1, 0.08 * pose.scale());
        }
    }

    /** Montre les objets à ces joueurs-là, et seulement à eux. */
    public void viewers(Collection<Player> wanted) {
        Set<UUID> ids = new HashSet<>();
        for (Player p : wanted) {
            ids.add(p.getUniqueId());
            if (viewers.add(p.getUniqueId())) {
                parts.values().forEach(d -> p.showEntity(plugin, d));
                changed = true;
                continue;
            }
            // Un tronçon qui se recharge (à l'arrivée d'un joueur surtout) fait oublier au serveur qui voit ces objets
            for (ItemDisplay d : parts.values()) {
                if (!p.canSee(d)) {
                    p.showEntity(plugin, d);
                    changed = true;
                }
            }
        }
        viewers.removeIf(id -> {
            if (ids.contains(id)) {
                return false;
            }
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                parts.values().forEach(d -> p.hideEntity(plugin, d));
            }
            return true;
        });
    }

    /** Une petite étincelle, vue par ceux qui voient les objets. */
    public void sparkle(Particle particle, Vector at, int count, double spread) {
        for (UUID id : viewers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.getWorld() == world) {
                p.spawnParticle(particle, at.getX(), at.getY(), at.getZ(), count, spread, spread, spread, 0);
            }
        }
    }

    public boolean empty() {
        return parts.isEmpty();
    }

    public Collection<ItemDisplay> displays() {
        return parts.values();
    }

    public Collection<UUID> viewerIds() {
        return viewers;
    }

    /** Vrai une fois après chaque changement (objets, spectateurs). */
    public boolean takeChanged() {
        boolean c = changed;
        changed = false;
        return c;
    }

    public void remove() {
        removeDisplays();
        viewers.clear();
    }

    private void removeDisplays() {
        parts.values().forEach(org.bukkit.entity.Entity::remove);
        parts.clear();
    }

    private ItemDisplay spawn(Part part, Location loc, Transformation tr, boolean riding) {
        Cosmetic c = switch (part) {
            case HALO -> Cosmetic.HALO;
            case LANTERN -> Cosmetic.LANTERN;
            case HAT -> Cosmetic.HAT;
            case CROWN -> Cosmetic.CROWN;
        };
        ItemDisplay d = world.spawn(loc, ItemDisplay.class, e -> {
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            e.addScoreboardTag(TAG);
            e.setItemStack(c.item());
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            e.setBillboard(Display.Billboard.FIXED);
            e.setShadowRadius(0);
            // Même accrochés : un recalage du serveur glisse au lieu de sauter (le jeu les replace aussitôt après)
            e.setTeleportDuration(smooth);
            e.setInterpolationDuration(smooth);
            e.setBrightness(new Display.Brightness(15, 15));
            e.setTransformation(tr);
        });
        for (UUID id : viewers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.showEntity(plugin, d);
            }
        }
        return d;
    }

    // ───────────────────────────── Animation ─────────────────────────────

    private void animate(Pose pose) {
        haloSpin += 0.035;
    }

    /** Point du corps : {@code side} vers sa droite, {@code up} vers le haut, {@code back} vers son dos (en blocs, taille 1). */
    private static Vector3f offset(Pose pose, double side, double up, double back) {
        double yaw = Math.toRadians(pose.bodyYaw());
        double s = pose.scale();
        // Devant : (-sin, 0, cos) ; droite : (-cos, 0, -sin)
        double x = (-Math.cos(yaw) * side + Math.sin(yaw) * back) * s;
        double z = (-Math.sin(yaw) * side - Math.cos(yaw) * back) * s;
        return new Vector3f((float) x, (float) (up * s), (float) z);
    }

    /** Rotation finale : celle du corps, puis {@code model} (dans le repère du modèle), en compensant le retournement du jeu. */
    private static Quaternionf rotation(Pose pose, Quaternionf model) {
        Quaternionf yaw = new Quaternionf().rotationY((float) -Math.toRadians(pose.bodyYaw()));
        return yaw.mul(new Quaternionf(FLIP).mul(model).mul(UNFLIP));
    }

    private Transformation transform(Part part, Pose pose) {
        double s = pose.scale();
        boolean crouch = pose.sneaking();
        MobHead head = pose.head();
        switch (part) {
            case HALO -> {
                double bob = 0.025 * Math.sin(tick * 0.1);
                Quaternionf q = new Quaternionf().rotationY((float) haloSpin).rotateX((float) (0.07 * Math.sin(tick * 0.05)));
                if (head != null) {
                    float k = (float) (Math.max(0.2, head.width()) * s);
                    Vector3f t = offset(pose, 0, head.top() + 0.35 * head.width() + bob, -head.forward());
                    return new Transformation(t.add(0, 2.6f / 16 * k, 0), rotation(pose, q), new Vector3f(k, k, k), new Quaternionf());
                }
                float k = (float) (0.5 * s);
                // Le centre de l'anneau est 2,6 pixels sous le point de pose du modèle
                Vector3f t = new Vector3f(0, (float) ((pose.eyeHeight() / s + 0.42 + bob) * s + 2.6 / 16 * k), 0);
                return new Transformation(t, rotation(pose, q), new Vector3f(k, k, k), new Quaternionf());
            }
            case LANTERN -> {
                Vector3f rel = head != null ? offset(pose, Math.max(0.62, head.body() / 2 + 0.35), Math.max(0.6, head.height() * 0.85), 0.32)
                        : offset(pose, 0.62, crouch ? 1.35 : 1.6, 0.32);
                Vector target = anchor.clone().add(new Vector(rel.x, rel.y, rel.z));
                if (lantern == null || lantern.distanceSquared(target) > 16 * s * s) {
                    lantern = target;
                } else {
                    lantern.add(target.clone().subtract(lantern).multiply(0.18));
                }
                double bob = 0.06 * s * Math.sin(tick * 0.09);
                Vector3f t = new Vector3f((float) (lantern.getX() - anchor.getX()), (float) (lantern.getY() - anchor.getY() + bob),
                        (float) (lantern.getZ() - anchor.getZ()));
                Quaternionf q = new Quaternionf().rotationZ((float) (0.12 * Math.sin(tick * 0.07))).rotateX((float) (0.1 * Math.sin(tick * 0.05 + 1)));
                float k = (float) (0.38 * s);
                return new Transformation(t, rotation(pose, q), new Vector3f(k, k, k), new Quaternionf());
            }
            case HAT, CROWN -> {
                // Posé sur le crâne du mob, et il bascule avec lui autour du cou
                double tilt = head.nods() ? Math.toRadians(pose.pitch()) : 0;
                double k = head.hatScale();
                // Du milieu du modèle à son bord du bas ; la couronne descend un peu autour du crâne
                double up = head.top() + (part == Part.HAT ? 0.5 : 0.45) * k - head.pivotY();
                double front = head.forward() - head.pivotF();
                Vector3f t = offset(pose, 0, head.pivotY() + up * Math.cos(tilt) - front * Math.sin(tilt),
                        -(head.pivotF() + front * Math.cos(tilt) + up * Math.sin(tilt)));
                float size = (float) (k * s);
                return new Transformation(t, rotation(pose, new Quaternionf().rotationX((float) -tilt)), new Vector3f(size, size, size), new Quaternionf());
            }
        }
        throw new IllegalStateException();
    }
}
