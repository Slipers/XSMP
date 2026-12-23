package fr.slipers.xsmp.dungeon;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.boss.Fx;
import fr.slipers.xsmp.doom.Doom;
import fr.slipers.xsmp.doom.DoomPiece;
import fr.slipers.xsmp.doom.Story;
import fr.slipers.xsmp.rig.Rig;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Les quatre pièces de l'armure de Doom, en suspens devant sa forge, vues par un seul visiteur : ce que chacune demande,
 * éteinte tant qu'il lui manque quelque chose. Un clic : elle va sur l'enclume, trois coups de marteau, et la sienne change.
 */
final class ForgeStand {

    private static final double[] ANGLES = {-42, -14, 14, 42};
    private static final double RADIUS = 3.4;
    private static final double FROM_Z = 155.4;
    static final double ANVIL_Z = 161.5;
    private static final double HEIGHT = 1.95;
    private static final int FORGING = 86;

    private static final class Slot {
        final DoomPiece piece;
        final double x;
        final double z;
        ItemDisplay item;
        TextDisplay text;
        Interaction box;
        boolean lit;
        boolean near;
        String shown = "";
        /** Forge en cours : ticks passés (0 : au repos). */
        int forging;

        Slot(DoomPiece piece, double x, double z) {
            this.piece = piece;
            this.x = x;
            this.z = z;
        }
    }

    private final XSMPPlugin plugin;
    private final Doom doom;
    private final Player viewer;
    private final World world;
    private final double ox;
    private final double oy;
    private final List<Slot> slots = new ArrayList<>();
    private int ticks;

    /** {@code origin} : le point (0, 0, 0) du plan de la salle. */
    ForgeStand(XSMPPlugin plugin, Player viewer, Location origin) {
        this.plugin = plugin;
        this.doom = plugin.doom();
        this.viewer = viewer;
        this.world = origin.getWorld();
        this.ox = origin.getX();
        this.oy = origin.getY();
        for (DoomPiece p : DoomPiece.values()) {
            double a = Math.toRadians(ANGLES[p.ordinal()]);
            // Vu de l'entrée, +X est à gauche : le masque d'abord
            Slot s = new Slot(p, 0.5 - Math.sin(a) * RADIUS, FROM_Z + Math.cos(a) * RADIUS);
            slots.add(s);
            s.item = world.spawn(at(s, HEIGHT), ItemDisplay.class, d -> {
                own(d);
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                d.setTeleportDuration(3);
                d.setInterpolationDuration(3);
            });
            s.text = world.spawn(at(s, 0.26), TextDisplay.class, d -> {
                own(d);
                d.setBillboard(Display.Billboard.VERTICAL);
                d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                d.setShadowed(true);
                d.setLineWidth(260);
                d.setBrightness(new Display.Brightness(15, 15));
                d.setInterpolationDuration(3);
            });
            s.box = world.spawn(at(s, 0.3), Interaction.class, i -> {
                i.setInteractionWidth(1.25f);
                i.setInteractionHeight(2.3f);
                own(i);
            });
            viewer.showEntity(plugin, s.item);
            viewer.showEntity(plugin, s.text);
            viewer.showEntity(plugin, s.box);
        }
        refresh();
        slots.forEach(this::pose);
    }

    private static void own(Entity e) {
        e.setPersistent(false);
        e.setVisibleByDefault(false);
        e.addScoreboardTag(Dungeons.TAG);
    }

    private Location at(Slot s, double y) {
        return new Location(world, ox + s.x, oy + y, s.z);
    }

    private Location anvil(double y) {
        return new Location(world, ox + 0.5, oy + y, ANVIL_Z);
    }

    // ───────────────────────────── État ─────────────────────────────

    private void refresh() {
        Story st = doom.story(viewer.getUniqueId());
        int have = Doom.count(viewer);
        for (Slot s : slots) {
            if (s.forging > 0) {
                continue;
            }
            boolean base = Doom.hasBase(viewer, s.piece);
            boolean ok = have >= s.piece.cost && base;
            boolean done = st.has(s.piece);
            String t = "<" + (ok ? "#3dff8e" : done ? "#e2c46a" : "#c4cfca") + "><bold>" + s.piece.label + "</bold>" + (done ? " ✔" : "") + "\n"
                    + (done && !ok ? "<gray>Forgé" + (s.piece == DoomPiece.JAMBIERES || s.piece == DoomPiece.BOTTES ? "es" : "")
                    : "<" + (have >= s.piece.cost ? "#3dff8e" : "#ff8f95") + ">" + Math.min(have, s.piece.cost) + " / " + s.piece.cost + " fragments\n<" + (base ? "#3dff8e>✔ " : "#ff8f95>✘ ") + s.piece.wants + " en netherite")
                    + (ok ? "\n<white>Clique pour forger" : "");
            if (!t.equals(s.shown)) {
                s.shown = t;
                s.text.text(Text.mm(t));
            }
            boolean lit = ok || done;
            if (lit != s.lit || s.item.getItemStack().isEmpty()) {
                s.lit = lit;
                s.item.setItemStack(Rig.item(s.piece.model(done && st.awake() || ok), null));
                s.item.setBrightness(new Display.Brightness(lit ? 15 : 3, 0));
            }
        }
    }

    /** L'objet tourne sur lui-même ; plus grand sous le regard. */
    private void pose(Slot s) {
        double t = ticks / 20.0;
        float size = s.near ? 1.5f : 1.2f;
        float bob = (float) (Math.sin(t * 1.6 + s.piece.ordinal()) * 0.05);
        s.item.setInterpolationDelay(0);
        // De face pour celui qui arrive, avec un léger balancement
        s.item.setTransformation(new Transformation(new Vector3f(0, bob, 0), new Quaternionf().rotationY((float) (Math.PI + Math.sin(t * 0.8 + s.piece.ordinal() * 0.7) * 0.45)),
                new Vector3f(size, size, size), new Quaternionf()));
    }

    private boolean looked(Slot s) {
        Location eye = viewer.getEyeLocation();
        Vector to = at(s, 1.6).toVector().subtract(eye.toVector());
        double d = to.length();
        return d < 5.5 && to.multiply(1 / d).dot(eye.getDirection()) > Math.cos(Math.atan(0.75 / d));
    }

    void tick() {
        ticks++;
        if (ticks % 10 == 0) {
            refresh();
        }
        for (Slot s : slots) {
            if (s.forging > 0) {
                forging(s);
                continue;
            }
            if (ticks % 2 == 0) {
                boolean near = looked(s);
                if (near && !s.near) {
                    viewer.playSound(viewer, Sound.BLOCK_AMETHYST_BLOCK_STEP, 0.6f, 1.2f);
                }
                s.near = near;
                float k = near ? 0.62f : 0.5f;
                Vector3f size = s.text.getTransformation().getScale();
                if (Math.abs(size.x - k) > 0.001) {
                    s.text.setInterpolationDelay(0);
                    s.text.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(k, k, k), new Quaternionf()));
                }
            }
            if (ticks % 3 == 0) {
                pose(s);
            }
        }
    }

    // ───────────────────────────── Forger ─────────────────────────────

    boolean click(Entity e) {
        for (Slot s : slots) {
            if (e.equals(s.box)) {
                if (slots.stream().anyMatch(o -> o.forging > 0)) {
                    return true;
                }
                String no = doom.forge(viewer, s.piece);
                if (no != null) {
                    viewer.sendActionBar(Text.mm("<#ff8f95>" + no));
                    viewer.playSound(viewer, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, 0.7f, 0.8f);
                    return true;
                }
                s.forging = 1;
                s.near = false;
                s.text.text(Text.mm(""));
                s.shown = "";
                s.item.setBrightness(new Display.Brightness(15, 15));
                s.item.setTeleportDuration(16);
                s.item.teleport(anvil(2.65));
                viewer.playSound(viewer, Sound.BLOCK_TRIAL_SPAWNER_OMINOUS_ACTIVATE, 0.8f, 0.8f);
                return true;
            }
        }
        return false;
    }

    private void forging(Slot s) {
        int t = s.forging++;
        Location at = anvil(2.55);
        if (t == 22 || t == 34 || t == 46) {
            world.playSound(at, Sound.BLOCK_ANVIL_USE, 0.9f, 0.55f + t * 0.006f);
            world.playSound(at, Sound.ENTITY_IRON_GOLEM_ATTACK, 0.8f, 0.6f);
            world.spawnParticle(Particle.LAVA, at, 8, 0.2, 0.1, 0.2, 0);
            world.spawnParticle(Particle.ELECTRIC_SPARK, at, 24, 0.3, 0.2, 0.3, 0.3);
            Fx.ring(anvil(0.1), 1.4 + (t - 22) / 12.0 * 0.8, Fx.dust(0x3dff8e, 1.4), 0.3);
        }
        if (t >= 22 && t <= 46 && t % 3 == 0) {
            double k = t % 12 == 10 ? 1.32 : 1.2;
            s.item.setInterpolationDelay(0);
            s.item.setTransformation(new Transformation(new Vector3f(), new Quaternionf().rotationY((float) Math.PI + (t - 34) * 0.03f), new Vector3f((float) k, (float) (2.4 - k), (float) k), new Quaternionf()));
        }
        if (t == 56) {
            // La forge lui rend la vie : un trait de lumière, puis elle s'élève
            Fx.line(world, anvil(3.6).toVector(), at.toVector(), Fx.dust(0xd2ffe4, 1.6), 0.08);
            world.playSound(at, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1f, 0.7f);
            world.playSound(at, Sound.BLOCK_RESPAWN_ANCHOR_SET_SPAWN, 1f, 0.8f);
            world.spawnParticle(Particle.FLASH, at, 1, 0, 0, 0, 0, Color.fromRGB(0x3dff8e));
            world.spawnParticle(Particle.DUST, at, 50, 0.6, 0.6, 0.6, 0, Fx.dust(0x3dff8e, 1.4));
            s.item.setItemStack(Rig.item(s.piece.model(true), null));
            s.item.setTeleportDuration(12);
            s.item.teleport(anvil(3.5));
        }
        if (t == 72) {
            s.item.setTeleportDuration(8);
            s.item.teleport(viewer.getLocation().add(0, 1.1, 0));
            viewer.playSound(viewer, Sound.ITEM_ARMOR_EQUIP_NETHERITE, 1f, 0.7f);
        }
        if (t >= FORGING) {
            s.forging = 0;
            s.lit = false;
            s.item.setItemStack(null);
            s.item.setTeleportDuration(3);
            s.item.teleport(at(s, HEIGHT));
            refresh();
            pose(s);
        }
    }

    void remove() {
        for (Slot s : slots) {
            s.item.remove();
            s.text.remove();
            s.box.remove();
        }
    }
}
