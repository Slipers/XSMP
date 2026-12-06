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
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * L'autel se brise (~4 s) : la lumière s'éteint, la pierre se fend, les piliers basculent un à un et se couchent au sol,
 * puis le cuivre s'oxyde. Les ruines restent : elles acceptent encore les paliers. Ensuite, à chaque cérémonie, elles
 * s'usent d'un cran ({@link #decay}) : les moignons s'effritent, la mousse et l'herbe gagnent, et au dernier cran la
 * magnétite éclate.
 */
final class AltarCollapse {

    /** Durée totale de la brisure (ticks). */
    static final int DURATION = 76;
    /** Durée d'un cran d'usure, puis de la mort de l'autel (ticks). */
    static final int DECAY = 64;
    static final int DEATH = 86;
    /** Les moignons s'effritent à ce tick ; l'usure gagne le sol du bord vers le centre entre WAVE et WAVE_END. */
    private static final int CRUMBLE = 8;
    private static final int WAVE = 16;
    private static final int WAVE_END = 56;
    /** À la mort de l'autel, la magnétite éclate à ce tick. */
    private static final int SHATTER = 70;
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
                apply(a, 1, record);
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
                    apply(a, 1, record);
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

    /** Durée de l'animation de ce cran d'usure (2 à 4). */
    static int duration(int wear) {
        return wear >= AltarStructure.MAX_WEAR ? DEATH : DECAY;
    }

    /**
     * L'autel s'use d'un cran (2 = usé, 3 = épuisé, 4 = mort), puis {@code after} : un grondement, les moignons
     * s'effritent en éclats de quartz, puis l'usure gagne le sol du bord vers le centre (le cuivre se descelle, la
     * calcite fend le quartz, la mousse, l'herbe et les fleurs poussent). À la mort, la magnétite éclate et l'esprit de
     * l'autel s'en va. Sans chunk chargé, le cran est posé d'un coup.
     */
    static void decay(XSMPPlugin plugin, Altar a, int wear, Consumer<Block> record, Runnable after) {
        World w = a.world();
        if (w == null || !a.chunkLoaded()) {
            if (w != null) {
                apply(a, wear, record);
            }
            after.run();
            return;
        }
        boolean death = wear >= AltarStructure.MAX_WEAR;
        List<AltarStructure.RuinPiece> stubs = new ArrayList<>();
        List<AltarStructure.RuinPiece> wave = new ArrayList<>();
        for (AltarStructure.RuinPiece piece : AltarStructure.worn(wear)) {
            if (block(w, a, piece).getBlockData().equals(data(piece.material(), piece.axis()))) {
                continue;
            }
            if (piece.dx() == 0 && piece.dy() == 1 && piece.dz() == 0) {
                continue; // la magnétite : elle éclate à la fin
            }
            if ((pillarCell(piece) && piece.dy() >= 1) || piece.material() == Material.QUARTZ_SLAB) {
                stubs.add(piece);
            } else {
                wave.add(piece);
            }
        }
        // Du bord vers le centre ; sur une même case, le sol avant ce qui pousse dessus
        wave.sort(Comparator.comparingInt((AltarStructure.RuinPiece p) -> -(p.dx() * p.dx() + p.dz() * p.dz())).thenComparingInt(AltarStructure.RuinPiece::dy));
        stubs.sort(Comparator.comparingInt((AltarStructure.RuinPiece p) -> -p.dy()));
        Location c = a.location();
        int end = duration(wear);
        new BukkitRunnable() {
            int t;
            int done;

            @Override
            public void run() {
                t++;
                if (t == 1) {
                    w.playSound(c, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, 1.4f, 0.45f);
                    w.playSound(c, Sound.BLOCK_GRINDSTONE_USE, 1.2f, 0.4f);
                    w.playSound(c, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1.2f, 0.4f);
                    w.spawnParticle(Particle.WHITE_ASH, c, 120, 3.5, 1.2, 3.5, 0);
                    w.spawnParticle(Particle.REVERSE_PORTAL, c, 30, 0.6, 0.6, 0.6, 0.04);
                }
                if (t < WAVE_END && t % 3 == 0) {
                    cracks(w, a, t);
                }
                if (t == CRUMBLE) {
                    crumble(w, a, stubs, record);
                }
                if (t >= WAVE && t < WAVE_END && done < wave.size()) {
                    int target = Math.min(wave.size(), (int) Math.ceil(wave.size() * (t - WAVE + 1) / (double) (WAVE_END - WAVE)));
                    Material last = null;
                    for (; done < target; done++) {
                        last = grow(w, a, wave.get(done), record);
                    }
                    if (last != null && t % 2 == 0) {
                        w.playSound(c, sound(last), 1.0f, 0.7f + ThreadLocalRandom.current().nextFloat() * 0.3f);
                    }
                }
                if (t == WAVE_END + 2) {
                    w.playSound(c, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1.0f, death ? 0.3f : 0.5f);
                    w.spawnParticle(Particle.WHITE_ASH, c, 60, 3, 0.8, 3, 0);
                }
                if (death && t == SHATTER) {
                    shatter(w, a, record);
                }
                if (t >= end) {
                    cancel();
                    apply(a, wear, record);
                    after.run();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    /** Les moignons s'effritent : leur haut tombe en éclats (dalles de quartz) vers le centre. */
    private static void crumble(World w, Altar a, List<AltarStructure.RuinPiece> stubs, Consumer<Block> record) {
        if (stubs.isEmpty()) {
            return;
        }
        for (AltarStructure.RuinPiece piece : stubs) {
            Block b = block(w, a, piece);
            BlockData old = b.getBlockData();
            Location at = b.getLocation().add(0.5, 0.5, 0.5);
            if (!old.getMaterial().isAir()) {
                w.spawnParticle(Particle.BLOCK, at, 18, 0.3, 0.3, 0.3, 0, old);
            }
            set(b, piece.material(), piece.axis(), record);
            if (piece.material() == Material.QUARTZ_SLAB) {
                w.spawnParticle(Particle.BLOCK, at, 12, 0.4, 0.1, 0.4, 0, Material.QUARTZ_PILLAR.createBlockData());
                w.playSound(at, Sound.BLOCK_STONE_PLACE, 1.2f, 0.6f);
            }
        }
        Location c = a.location();
        w.playSound(c, Sound.BLOCK_STONE_BREAK, 1.6f, 0.5f);
        w.playSound(c, Sound.BLOCK_DEEPSLATE_BRICKS_FALL, 1.4f, 0.6f);
        w.playSound(c, Sound.BLOCK_CALCITE_BREAK, 1.2f, 0.5f);
    }

    /** Un bloc s'use ou une plante pousse (avec ses particules) ; rend le nouveau matériau. */
    private static Material grow(World w, Altar a, AltarStructure.RuinPiece piece, Consumer<Block> record) {
        Block b = block(w, a, piece);
        BlockData old = b.getBlockData();
        set(b, piece.material(), piece.axis(), record);
        Location top = b.getLocation().add(0.5, 1.05, 0.5);
        Material m = piece.material();
        if (!old.getMaterial().isAir()) {
            w.spawnParticle(Particle.BLOCK, b.getLocation().add(0.5, 0.9, 0.5), 6, 0.3, 0.1, 0.3, 0, old);
        }
        if (m.name().contains("COPPER")) {
            w.spawnParticle(Particle.SCRAPE, top, 3, 0.3, 0.05, 0.3, 0.1);
        } else if (plant(m) || m == Material.MOSS_BLOCK || m == Material.GRASS_BLOCK) {
            w.spawnParticle(Particle.COMPOSTER, piece.dy() == 0 ? top : top.add(0, -0.6, 0), 4, 0.3, 0.2, 0.3, 0);
        }
        return m;
    }

    /** À la mort de l'autel, la magnétite éclate et la lumière de l'autel s'en va vers le ciel. */
    private static void shatter(World w, Altar a, Consumer<Block> record) {
        Block lode = w.getBlockAt(a.x(), a.y() + 1, a.z());
        Location at = lode.getLocation().add(0.5, 0.5, 0.5);
        if (lode.getType() == Material.LODESTONE) {
            w.spawnParticle(Particle.BLOCK, at, 70, 0.35, 0.35, 0.35, 0, lode.getBlockData());
        }
        set(lode, Material.AIR, null, record);
        w.spawnParticle(Particle.EXPLOSION, at, 1, 0, 0, 0, 0);
        w.spawnParticle(Particle.SOUL, at, 30, 0.4, 0.6, 0.4, 0.06);
        w.spawnParticle(Particle.END_ROD, at.clone().add(0, 0.5, 0), 40, 0.3, 1.8, 0.3, 0.08);
        w.spawnParticle(Particle.REVERSE_PORTAL, at, 60, 0.4, 0.4, 0.4, 0.08);
        w.playSound(at, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, 2f, 0.5f);
        w.playSound(at, Sound.BLOCK_BEACON_DEACTIVATE, 2f, 0.4f);
        w.playSound(at, Sound.BLOCK_GLASS_BREAK, 1.6f, 0.5f);
        w.playSound(at, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 1.6f, 0.4f);
    }

    private static boolean plant(Material m) {
        return m == Material.MOSS_CARPET || m == Material.SHORT_GRASS || m == Material.FERN || m == Material.WILDFLOWERS
                || m == Material.SMALL_AMETHYST_BUD || m == Material.MEDIUM_AMETHYST_BUD;
    }

    private static Sound sound(Material m) {
        if (m == Material.MOSS_BLOCK || m == Material.MOSS_CARPET) {
            return Sound.BLOCK_MOSS_PLACE;
        }
        if (m == Material.GRASS_BLOCK || m == Material.SHORT_GRASS || m == Material.FERN || m == Material.WILDFLOWERS) {
            return Sound.BLOCK_GRASS_PLACE;
        }
        if (m == Material.COARSE_DIRT) {
            return Sound.BLOCK_GRAVEL_BREAK;
        }
        if (m.name().contains("COPPER")) {
            return Sound.ITEM_AXE_SCRAPE;
        }
        if (m == Material.SMALL_AMETHYST_BUD || m == Material.MEDIUM_AMETHYST_BUD) {
            return Sound.BLOCK_AMETHYST_BLOCK_CHIME;
        }
        return Sound.BLOCK_CALCITE_BREAK;
    }

    private static Block block(World w, Altar a, AltarStructure.RuinPiece piece) {
        return w.getBlockAt(a.x() + piece.dx(), a.y() + piece.dy(), a.z() + piece.dz());
    }

    private static boolean pillarCell(AltarStructure.RuinPiece piece) {
        for (int[] p : AltarStructure.PILLARS) {
            if (p[0] == piece.dx() && p[1] == piece.dz()) {
                return true;
            }
        }
        return false;
    }

    /** Pose d'un coup tous les blocs de l'autel à ce cran d'usure (1 = brisé … 4 = mort). */
    static void apply(Altar a, int wear, Consumer<Block> record) {
        World w = a.world();
        if (w == null) {
            return;
        }
        for (AltarStructure.RuinPiece piece : AltarStructure.worn(wear)) {
            set(block(w, a, piece), piece.material(), piece.axis(), record);
        }
    }

    private static BlockData data(Material m, Axis axis) {
        BlockData data = m.createBlockData();
        if (axis != null && data instanceof Orientable o) {
            o.setAxis(axis);
        }
        return data;
    }

    static void set(Block b, Material m, Axis axis, Consumer<Block> record) {
        BlockData data = data(m, axis);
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
