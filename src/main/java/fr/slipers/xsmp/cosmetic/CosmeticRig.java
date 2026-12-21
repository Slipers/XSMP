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
 * Les cosmétiques qui suivent un corps (joueur, ou personnage de l'aperçu) : auréole, ailes, épées, lanterne. Chacun est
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
        HALO, WING_RIGHT, WING_LEFT, SWORDS, LANTERN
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
    private double flapPhase;
    private double flapAmp = Math.toRadians(7);
    private double flapSpeed = 2 * Math.PI / 50;
    private double sweep = Math.toRadians(25);
    private double walkPhase;
    private double haloSpin;
    private Vector lantern;
    /** Où sont les objets pour le serveur (montés sur le joueur, son jeu les place lui-même : voir {@link Riders}). */
    private Vector sent;
    /** Objets créés ou retirés, ou nouveaux spectateurs : il faut redire à leurs jeux sur qui ils sont montés. */
    private boolean changed;
    /** Repliés (taille nulle) : ils restent accrochés, prêts à revenir. */
    private boolean tucked;

    public CosmeticRig(Plugin plugin) {
        this(plugin, 3);
    }

    public CosmeticRig(Plugin plugin, int smooth) {
        this.plugin = plugin;
        this.smooth = smooth;
    }

    /**
     * Ce que fait le corps à ce tick. {@code lift} : hauteur où le jeu accroche ce qui monte sur lui (sa taille), quand
     * les objets lui sont accrochés ; 0 sinon (objets posés aux pieds).
     */
    public record Pose(Location feet, float bodyYaw, double eyeHeight, boolean sneaking, boolean airborne, double speed, double scale, double lift) {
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
                case WINGS -> {
                    wanted.add(Part.WING_RIGHT);
                    wanted.add(Part.WING_LEFT);
                }
                case SWORDS -> wanted.add(Part.SWORDS);
                case LANTERN -> wanted.add(Part.LANTERN);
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
        boolean riding = pose.lift() > 0;
        // Accrochés : le jeu de chacun les place lui-même. Le serveur les garde seulement près du porteur (pour que les
        // jeux continuent de les connaître), au point où ils sont accrochés : un recalage ne les fait pas sauter.
        Vector place = riding ? at.clone().add(new Vector(0, pose.lift(), 0)) : at;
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
                tr = new Transformation(new Vector3f(tr.getTranslation()).sub(0, (float) pose.lift(), 0), tr.getLeftRotation(), tr.getScale(), tr.getRightRotation());
            }
            if (tucked) {
                tr = new Transformation(tr.getTranslation(), tr.getLeftRotation(), new Vector3f(), tr.getRightRotation());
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

    /** Replie les objets (ou les ressort) : le jeu les rétrécit et les fait revenir en douceur. */
    public void tuck(boolean tucked) {
        this.tucked = tucked;
    }

    /** Montre les objets à ces joueurs-là, et seulement à eux. */
    public void viewers(Collection<Player> wanted) {
        Set<UUID> ids = new HashSet<>();
        for (Player p : wanted) {
            ids.add(p.getUniqueId());
            if (viewers.add(p.getUniqueId())) {
                parts.values().forEach(d -> p.showEntity(plugin, d));
                changed = true;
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
            case WING_RIGHT, WING_LEFT -> Cosmetic.WINGS;
            case SWORDS -> Cosmetic.SWORDS;
            case LANTERN -> Cosmetic.LANTERN;
        };
        ItemDisplay d = world.spawn(loc, ItemDisplay.class, e -> {
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            e.addScoreboardTag(TAG);
            e.setItemStack(c.item(part == Part.WING_LEFT ? 1 : 0));
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            e.setBillboard(Display.Billboard.FIXED);
            e.setShadowRadius(0);
            // Même accrochés : un recalage du serveur glisse au lieu de sauter (le jeu les replace aussitôt après)
            e.setTeleportDuration(smooth);
            e.setInterpolationDuration(smooth);
            if (part == Part.HALO || part == Part.LANTERN) {
                e.setBrightness(new Display.Brightness(15, 15));
            }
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
        double speed = pose.speed();
        double amp;
        double freq;
        if (pose.airborne()) {
            amp = 32;
            freq = 10;
        } else if (speed > 0.2) {
            amp = 18;
            freq = 16;
        } else if (speed > 0.04) {
            amp = 12;
            freq = 24;
        } else {
            amp = 7;
            freq = 50;
        }
        flapAmp += (Math.toRadians(amp) - flapAmp) * 0.08;
        flapSpeed += (2 * Math.PI / freq - flapSpeed) * 0.08;
        flapPhase += flapSpeed;
        sweep += (Math.toRadians(speed > 0.2 ? 38 : 25) - sweep) * 0.1;
        walkPhase += 0.03 + Math.min(speed, 0.4) * 1.6;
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
        switch (part) {
            case WING_RIGHT, WING_LEFT -> {
                int side = part == Part.WING_RIGHT ? 1 : -1;
                double flap = Math.toRadians(10) + flapAmp * Math.sin(flapPhase);
                Quaternionf q = new Quaternionf().rotationY((float) (-side * sweep)).rotateZ((float) (side * flap));
                Vector3f t = offset(pose, side * 0.06, crouch ? 1.02 : 1.28, crouch ? 0.42 : 0.3);
                float k = (float) (0.62 * s);
                return new Transformation(t, rotation(pose, q), new Vector3f(k, k, k), new Quaternionf());
            }
            case SWORDS -> {
                double sway = Math.toRadians(1.5 + Math.min(pose.speed(), 0.3) * 18) * Math.sin(walkPhase);
                Quaternionf q = new Quaternionf().rotationZ((float) sway).rotateX((float) Math.toRadians(crouch ? -25 : -6));
                Vector3f t = offset(pose, 0, crouch ? 0.82 : 1.0, crouch ? 0.44 : 0.33);
                float k = (float) (0.6 * s);
                return new Transformation(t, rotation(pose, q), new Vector3f(k, k, k), new Quaternionf());
            }
            case HALO -> {
                double bob = 0.025 * Math.sin(tick * 0.1);
                Quaternionf q = new Quaternionf().rotationY((float) haloSpin).rotateX((float) (0.07 * Math.sin(tick * 0.05)));
                float k = (float) (0.5 * s);
                // Le centre de l'anneau est 2,6 pixels sous le point de pose du modèle
                Vector3f t = new Vector3f(0, (float) ((pose.eyeHeight() / s + 0.42 + bob) * s + 2.6 / 16 * k), 0);
                return new Transformation(t, rotation(pose, q), new Vector3f(k, k, k), new Quaternionf());
            }
            case LANTERN -> {
                Vector3f rel = offset(pose, 0.62, crouch ? 1.35 : 1.6, 0.32);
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
        }
        throw new IllegalStateException();
    }
}
