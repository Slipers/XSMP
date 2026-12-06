package fr.slipers.xsmp.claim;

import fr.slipers.xsmp.XSMPPlugin;
import org.bukkit.Axis;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Orientable;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * L'autel se brise (~4 s) : la lumière s'éteint, la pierre se fend, les piliers basculent un à un et se couchent au sol,
 * puis le cuivre s'oxyde. Les ruines restent : elles acceptent encore les paliers.
 */
final class AltarCollapse {

    /** Durée totale (ticks). */
    static final int DURATION = 76;
    /** Durée de la bascule d'un pilier (ticks). */
    private static final int TOPPLE = 14;
    /** Le premier pilier bascule à ce tick, les suivants tous les {@link #GAP} ticks. */
    private static final int FIRST = 10;
    private static final int GAP = 11;
    /** Le sol s'oxyde à ce tick. */
    private static final int WEATHER = 62;

    private AltarCollapse() {
    }

    /**
     * Joue l'effondrement puis appelle {@code after}. {@code record} note chaque bloc avant qu'il change (terrain d'origine).
     * Sans chunk chargé, les ruines sont posées d'un coup.
     */
    static void play(XSMPPlugin plugin, Altar a, Consumer<Block> record, Runnable after) {
        World w = a.world();
        if (w == null || !a.chunkLoaded()) {
            if (w != null) {
                apply(a, record);
            }
            after.run();
            return;
        }
        List<List<BlockDisplay>> falling = new ArrayList<>();
        for (int i = 0; i < AltarStructure.PILLARS.length; i++) {
            falling.add(new ArrayList<>());
        }
        Location c = a.location();
        new BukkitRunnable() {
            int t;

            @Override
            public void run() {
                t++;
                if (t == 1) {
                    w.playSound(c, Sound.BLOCK_BEACON_DEACTIVATE, 2f, 0.5f);
                    w.playSound(c, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, 1.6f, 0.6f);
                    w.playSound(c, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1.4f, 0.5f);
                    w.spawnParticle(Particle.REVERSE_PORTAL, c, 80, 0.7, 0.7, 0.7, 0.06);
                }
                if (t < WEATHER && t % 3 == 0) {
                    cracks(w, a, t);
                }
                for (int i = 0; i < AltarStructure.PILLARS.length; i++) {
                    int at = FIRST + i * GAP;
                    if (t == at) {
                        topple(plugin, w, a, i, falling.get(i), record);
                    } else if (t == at + TOPPLE + 3) {
                        land(w, a, i, falling.get(i), record);
                    }
                }
                if (t == WEATHER) {
                    for (List<BlockDisplay> list : falling) {
                        list.forEach(BlockDisplay::remove);
                        list.clear();
                    }
                    apply(a, record);
                    Location floor = c.clone().add(0, -1.4, 0);
                    w.spawnParticle(Particle.SCRAPE, floor, 90, 3.0, 0.1, 3.0, 0.2);
                    w.spawnParticle(Particle.WAX_OFF, floor, 40, 3.0, 0.2, 3.0, 0.3);
                    w.playSound(c, Sound.ITEM_AXE_SCRAPE, 1.6f, 0.6f);
                    w.playSound(c, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 1.4f, 0.5f);
                }
                if (t >= DURATION) {
                    cancel();
                    after.run();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    /** Pose toutes les ruines d'un coup. */
    static void apply(Altar a, Consumer<Block> record) {
        World w = a.world();
        if (w == null) {
            return;
        }
        for (AltarStructure.RuinPiece piece : AltarStructure.ruins()) {
            set(w.getBlockAt(a.x() + piece.dx(), a.y() + piece.dy(), a.z() + piece.dz()), piece.material(), piece.axis(), record);
        }
    }

    static void set(Block b, Material m, Axis axis, Consumer<Block> record) {
        BlockData data = m.createBlockData();
        if (axis != null && data instanceof Orientable o) {
            o.setAxis(axis);
        }
        if (b.getBlockData().equals(data)) {
            return;
        }
        record.accept(b);
        b.setBlockData(data, false);
    }

    /** La pierre se fend : éclats de quartz sur un pilier encore debout, poussière au sol. */
    private static void cracks(World w, Altar a, int t) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int i = r.nextInt(AltarStructure.PILLARS.length);
        int[] p = AltarStructure.PILLARS[i];
        Location mid = new Location(w, a.x() + p[0] + 0.5, a.y() + 2.5, a.z() + p[1] + 0.5);
        w.spawnParticle(Particle.BLOCK, mid, 10, 0.3, 1.0, 0.3, 0, Material.QUARTZ_PILLAR.createBlockData());
        w.spawnParticle(Particle.DUST_PILLAR, new Location(w, a.x() + 0.5 + r.nextDouble(-4, 4), a.y() + 1.05, a.z() + 0.5 + r.nextDouble(-4, 4)),
                6, 0.4, 0, 0.4, 0, Material.QUARTZ_BRICKS.createBlockData());
        if (t % 9 == 0) {
            w.playSound(mid, Sound.BLOCK_CALCITE_BREAK, 1.2f, 0.5f + r.nextFloat() * 0.3f);
        }
    }

    /**
     * Le haut du pilier bascule d'un bloc : chaque morceau devient un bloc animé qui pivote de 90° autour de l'arête du
     * moignon et descend jusqu'au sol.
     */
    private static void topple(XSMPPlugin plugin, World w, Altar a, int pillar, List<BlockDisplay> into, Consumer<Block> record) {
        int[] p = AltarStructure.PILLARS[pillar];
        int h = AltarStructure.RUIN_HEIGHTS[pillar];
        int fx = AltarStructure.FALL[pillar][0];
        int fz = AltarStructure.FALL[pillar][1];
        int px = a.x() + p[0];
        int pz = a.z() + p[1];
        Location pivot = new Location(w, px + 0.5 + fx * 0.5, a.y() + h + 1, pz + 0.5 + fz * 0.5);
        Quaternionf rot = new Quaternionf(new AxisAngle4f((float) (Math.PI / 2), fz, 0, -fx));
        for (int k = 0; k < AltarStructure.BULB_HEIGHT - h; k++) {
            Block b = w.getBlockAt(px, a.y() + h + 1 + k, pz);
            BlockData data = b.getBlockData();
            if (data.getMaterial().isAir()) {
                continue;
            }
            Vector3f start = new Vector3f(-0.5f - fx * 0.5f, k, -0.5f - fz * 0.5f);
            Vector3f end = rot.transform(new Vector3f(start)).sub(0, h, 0);
            BlockDisplay d = w.spawn(pivot, BlockDisplay.class, e -> {
                e.setBlock(data);
                e.setPersistent(false);
                e.setTransformation(new Transformation(start, new Quaternionf(), new Vector3f(1, 1, 1), new Quaternionf()));
            });
            into.add(d);
            record.accept(b);
            b.setType(Material.AIR, false);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (d.isValid()) {
                    d.setInterpolationDelay(0);
                    d.setInterpolationDuration(TOPPLE);
                    d.setTransformation(new Transformation(end, rot, new Vector3f(1, 1, 1), new Quaternionf()));
                }
            }, 2L);
        }
        w.spawnParticle(Particle.BLOCK, pivot, 30, 0.3, 0.2, 0.3, 0, Material.QUARTZ_PILLAR.createBlockData());
        w.spawnParticle(Particle.EXPLOSION, pivot, 1, 0, 0, 0, 0);
        w.playSound(pivot, Sound.BLOCK_STONE_BREAK, 1.6f, 0.6f);
        w.playSound(pivot, Sound.ENTITY_ZOMBIE_ATTACK_IRON_DOOR, 0.9f, 0.5f);
        w.playSound(pivot, Sound.BLOCK_COPPER_BULB_BREAK, 1.2f, 0.7f);
    }

    /** Le morceau touche le sol : les blocs animés laissent place aux vrais blocs couchés. */
    private static void land(World w, Altar a, int pillar, List<BlockDisplay> displays, Consumer<Block> record) {
        displays.forEach(BlockDisplay::remove);
        displays.clear();
        for (AltarStructure.RuinPiece piece : AltarStructure.fallenPieces(pillar)) {
            Block b = w.getBlockAt(a.x() + piece.dx(), a.y() + piece.dy(), a.z() + piece.dz());
            set(b, piece.material(), piece.axis(), record);
            Location l = b.getLocation().add(0.5, 0.2, 0.5);
            w.spawnParticle(Particle.BLOCK, l, 14, 0.4, 0.1, 0.4, 0, piece.material().createBlockData());
        }
        int[] p = AltarStructure.PILLARS[pillar];
        Location at = new Location(w, a.x() + p[0] + 0.5, a.y() + 1.2, a.z() + p[1] + 0.5);
        w.playSound(at, Sound.BLOCK_STONE_PLACE, 1.6f, 0.5f);
        w.playSound(at, Sound.BLOCK_DEEPSLATE_BRICKS_FALL, 1.4f, 0.6f);
    }
}
