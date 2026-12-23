package fr.slipers.xsmp.rig;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Un modèle Blockbench dans le monde : un ItemDisplay par os. Monté sur une créature invisible ({@link #mount}), le jeu
 * de chacun le fait suivre tout seul, sans retard ; sinon on le pose avec {@link #place}. L'animation passe entièrement
 * par les transformations, que le jeu lisse image par image.
 */
public final class Rig {

    public static final String TAG = "xsmp_rig";
    private static final Quaternionf FLIP = new Quaternionf().rotationY((float) Math.PI);
    private static final Quaternionf UNFLIP = new Quaternionf(FLIP).invert();

    private final Skeleton skeleton;
    private final List<ItemDisplay> displays = new ArrayList<>();
    private final Pose pose;
    private float scale;
    private Entity vehicle;
    /** De combien les objets sont au-dessus des pieds du modèle (leur point d'accroche). */
    private double lift;
    private Color tint;
    private boolean removed;
    private final float yaw;

    public Rig(String name, Location at, float yaw, float scale, Consumer<ItemDisplay> setup) {
        this(name, at, yaw, scale, 3, null, setup);
    }

    /** @param start posture de départ (null : au repos) */
    public Rig(String name, Location at, float yaw, float scale, int smooth, Consumer<Pose> start, Consumer<ItemDisplay> setup) {
        this.skeleton = Skeleton.of(name);
        this.pose = new Pose(skeleton);
        this.scale = scale;
        this.yaw = yaw;
        if (start != null) {
            start.accept(pose);
        }
        Pose.Joint[] joints = pose.solve();
        World w = at.getWorld();
        Location spot = new Location(w, at.getX(), at.getY(), at.getZ(), 0, 0);
        for (Skeleton.Bone b : skeleton.bones()) {
            if (b.model() == null && !b.skull() && !b.slot()) {
                displays.add(null);
                continue;
            }
            displays.add(w.spawn(spot, ItemDisplay.class, e -> {
                e.setPersistent(false);
                e.addScoreboardTag(TAG);
                e.setItemStack(b.skull() ? new ItemStack(Material.PLAYER_HEAD) : b.slot() ? null : item(b.model(), null));
                e.setItemDisplayTransform(b.slot() ? ItemDisplay.ItemDisplayTransform.HEAD : ItemDisplay.ItemDisplayTransform.NONE);
                e.setBillboard(Display.Billboard.FIXED);
                e.setShadowRadius(0);
                e.setTeleportDuration(Math.min(59, smooth));
                e.setInterpolationDuration(smooth);
                if (setup != null) {
                    setup.accept(e);
                }
                e.setTransformation(transform(b, joints[b.index()], yaw));
            }));
        }
    }

    public static ItemStack item(String model, Color tint) {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        meta.setItemModel(new NamespacedKey("xsmp", model));
        if (tint != null) {
            CustomModelDataComponent data = meta.getCustomModelDataComponent();
            data.setColors(List.of(tint));
            meta.setCustomModelDataComponent(data);
        }
        stack.setItemMeta(meta);
        return stack;
    }

    /** Monte le modèle sur cette créature : il la suit tout seul. */
    public void mount(Entity vehicle) {
        this.vehicle = vehicle;
        for (ItemDisplay d : displays) {
            if (d != null) {
                vehicle.addPassenger(d);
            }
        }
        measure();
    }

    /** Le point d'accroche dépend de la créature et de sa taille : on le lit sur les objets montés. */
    private void measure() {
        for (ItemDisplay d : displays) {
            if (d != null && d.isInsideVehicle()) {
                lift = d.getLocation().getY() - vehicle.getLocation().getY();
                return;
            }
        }
    }

    /** Détache le modèle, qui reste où il est (la créature meurt). */
    public void detach() {
        if (vehicle == null) {
            return;
        }
        Location at = vehicle.getLocation().add(0, lift, 0);
        at.setYaw(0);
        at.setPitch(0);
        for (ItemDisplay d : displays) {
            if (d != null) {
                d.leaveVehicle();
                d.teleport(at);
            }
        }
        vehicle = null;
    }

    /** Téléporte la créature avec le modèle (un transport simple refuse les passagers). */
    public void teleport(Location to) {
        if (vehicle == null) {
            place(to);
            return;
        }
        Entity v = vehicle;
        for (ItemDisplay d : displays) {
            if (d != null) {
                d.leaveVehicle();
            }
        }
        v.teleport(to);
        for (ItemDisplay d : displays) {
            if (d != null) {
                d.teleport(new Location(to.getWorld(), to.getX(), to.getY() + lift, to.getZ(), 0, 0));
                v.addPassenger(d);
            }
        }
    }

    /** Pose le modèle ici (pieds), quand il n'est monté sur rien. */
    public void place(Location at) {
        Location l = new Location(at.getWorld(), at.getX(), at.getY() + lift, at.getZ(), 0, 0);
        for (ItemDisplay d : displays) {
            if (d != null && d.isValid()) {
                d.teleport(l);
            }
        }
    }

    /** Une image : {@code animate} remplit la posture, puis tous les os y vont. */
    public void frame(float yaw, Consumer<Pose> animate) {
        if (removed) {
            return;
        }
        if (vehicle != null) {
            for (ItemDisplay d : displays) {
                // Un tronçon rechargé peut les avoir fait descendre
                if (d != null && d.isValid() && !d.isInsideVehicle()) {
                    d.teleport(vehicle.getLocation().add(0, lift, 0));
                    vehicle.addPassenger(d);
                }
            }
            measure();
        }
        pose.clear();
        animate.accept(pose);
        Pose.Joint[] joints = pose.solve();
        for (Skeleton.Bone b : skeleton.bones()) {
            ItemDisplay d = displays.get(b.index());
            if (d == null || !d.isValid()) {
                continue;
            }
            Transformation next = transform(b, joints[b.index()], yaw);
            if (same(d.getTransformation(), next)) {
                continue;
            }
            d.setInterpolationDelay(0);
            d.setTransformation(next);
        }
    }

    private static boolean same(Transformation a, Transformation b) {
        return a.getTranslation().distanceSquared(b.getTranslation()) < 1.0E-7 && a.getScale().distanceSquared(b.getScale()) < 1.0E-7
                && Math.abs(a.getLeftRotation().dot(b.getLeftRotation())) > 0.9999995;
    }

    private Transformation transform(Skeleton.Bone b, Pose.Joint j, float yaw) {
        return transform(b, j, yaw, scale, lift);
    }

    /** Où va un os : le corps tourné, puis la posture, en compensant le demi-tour que le jeu fait faire à un objet. */
    static Transformation transform(Skeleton.Bone b, Pose.Joint j, float yaw, float scale, double lift) {
        Quaternionf base = new Quaternionf().rotationY((float) -Math.toRadians(yaw)).mul(FLIP);
        Vector3f at = new Vector3f(j.pos());
        Quaternionf turn = new Quaternionf(j.rot());
        if (b.skull()) {
            // L'objet du jeu pend sous son point d'accroche, et regarde derrière
            at.add(turn.transform(new Vector3f(0, 8 * j.size(), 0)));
            turn.mul(FLIP);
        }
        Vector3f t = base.transform(at).mul(scale / 16f).sub(0, (float) lift, 0);
        Quaternionf q = new Quaternionf(base).mul(turn).mul(UNFLIP);
        float s = Math.max(0.0001f, scale * j.size() * b.scale());
        return new Transformation(t, q, new Vector3f(s, s, s), new Quaternionf());
    }

    /** Point du monde d'un os (son pivot + {@code dx, dy, dz} dans son repère), d'après la dernière image. */
    public Location point(String bone, double dx, double dy, double dz, float yaw) {
        Pose.Joint j = pose.solve()[skeleton.index(bone)];
        Vector3f v = j.rot().transform(new Vector3f((float) dx, (float) dy, (float) dz)).mul(j.size()).add(j.pos()).mul(scale / 16f);
        new Quaternionf().rotationY((float) -Math.toRadians(yaw)).mul(FLIP).transform(v);
        Location feet = feet();
        return feet.add(v.x, v.y, v.z);
    }

    private Location feet() {
        if (vehicle != null) {
            return vehicle.getLocation();
        }
        for (ItemDisplay d : displays) {
            if (d != null) {
                return d.getLocation().subtract(0, lift, 0);
            }
        }
        throw new IllegalStateException("Modèle vide");
    }

    /** Teinte tout le modèle (coup reçu, rage) ; null : ses vraies couleurs. */
    public void tint(Color color) {
        if (java.util.Objects.equals(color, tint)) {
            return;
        }
        tint = color;
        for (Skeleton.Bone b : skeleton.bones()) {
            ItemDisplay d = displays.get(b.index());
            if (d != null && d.isValid() && b.model() != null) {
                d.setItemStack(item(b.model(), color));
            }
        }
    }

    /** Change l'objet que porte un os. */
    public void dress(String bone, ItemStack stack) {
        ItemDisplay d = displays.get(skeleton.index(bone));
        if (d != null && d.isValid()) {
            d.setItemStack(stack);
        }
    }

    /** Le nom du modèle. */
    public String name() {
        return skeleton.name();
    }

    /** Vers où il a été posé. */
    public float yaw() {
        return yaw;
    }

    public void scale(float scale) {
        this.scale = scale;
    }

    public float scale() {
        return scale;
    }

    public double lift() {
        return lift;
    }

    public List<ItemDisplay> displays() {
        return displays.stream().filter(java.util.Objects::nonNull).toList();
    }

    public boolean valid() {
        return !removed && displays.stream().allMatch(d -> d == null || d.isValid());
    }

    public void remove() {
        removed = true;
        for (ItemDisplay d : displays) {
            if (d != null) {
                d.remove();
            }
        }
    }
}
