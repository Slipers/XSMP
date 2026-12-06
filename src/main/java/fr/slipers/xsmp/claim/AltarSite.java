package fr.slipers.xsmp.claim;

import fr.slipers.xsmp.XSMPPlugin;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.util.BiomeSearchResult;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * Cherche où tombera le nouvel autel : entre {@code min} et {@code max} blocs de l'ancien, sur un terrain plat d'un beau
 * biome (plaines, prairie, cerisaie...), hors des territoires, dans la bordure et loin des autres autels. Un chunk est
 * généré par essai, l'un après l'autre (sans geler le serveur). Si aucun beau biome ne convient, n'importe quelle terre
 * ferme fait l'affaire ; au pire, le meilleur terrain vu.
 */
final class AltarSite {

    /** L'emplacement retenu : (x, z) au centre d'un chunk, y = le sol (il devient celui de l'autel). */
    record Site(World world, int x, int y, int z, Biome biome) {
        Location ground() {
            return new Location(world, x + 0.5, y + 1, z + 0.5);
        }
    }

    private static final int ATTEMPTS = 48;
    /** Après autant d'essais, n'importe quelle terre ferme convient. */
    private static final int RELAX_AFTER = 28;
    /** Écart minimal avec tout autre autel. */
    private static final int MIN_GAP = 300;
    /** Dénivelé maximal sous l'autel pour un site idéal, puis acceptable. */
    private static final int FLAT = 3;
    private static final int ROUGH = 8;

    private final XSMPPlugin plugin;
    private final World world;
    private final int originX;
    private final int originZ;
    private final int min;
    private final int max;
    private final List<Altar> others;
    private final Set<Biome> nice;
    private final Consumer<Site> done;

    private int attempt;
    private boolean cancelled;
    private Site best;
    private int bestScore = Integer.MAX_VALUE;

    AltarSite(XSMPPlugin plugin, World world, int originX, int originZ, int min, int max, List<Altar> others, Set<Biome> nice, Consumer<Site> done) {
        this.plugin = plugin;
        this.world = world;
        this.originX = originX;
        this.originZ = originZ;
        this.min = min;
        this.max = Math.max(min, max);
        this.others = others;
        this.nice = nice;
        this.done = done;
    }

    void start() {
        next();
    }

    void cancel() {
        cancelled = true;
    }

    private void later() {
        Bukkit.getScheduler().runTaskLater(plugin, this::next, 1L);
    }

    private void next() {
        if (cancelled) {
            return;
        }
        if (attempt >= ATTEMPTS) {
            cancelled = true;
            done.accept(best);
            return;
        }
        attempt++;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double angle = r.nextDouble(Math.PI * 2);
        double dist = min + r.nextDouble() * (max - min);
        int x = originX + (int) Math.round(Math.cos(angle) * dist);
        int z = originZ + (int) Math.round(Math.sin(angle) * dist);
        if (attempt <= RELAX_AFTER && !nice.isEmpty()) {
            // Le beau biome le plus proche (sans générer de chunk : le bruit des biomes suffit)
            BiomeSearchResult found = world.locateNearestBiome(new Location(world, x, 90, z), 192, 16, 64, nice.toArray(Biome[]::new));
            if (found == null) {
                later();
                return;
            }
            x = found.getLocation().getBlockX();
            z = found.getLocation().getBlockZ();
        }
        int sx = (x >> 4 << 4) + 8;
        int sz = (z >> 4 << 4) + 8;
        if (!allowed(sx, sz)) {
            later();
            return;
        }
        world.getChunkAtAsync(sx >> 4, sz >> 4).whenComplete((chunk, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (cancelled) {
                return;
            }
            if (error == null && chunk != null) {
                evaluate(sx, sz);
            }
            if (!cancelled) {
                next();
            }
        }));
    }

    /** Distance à l'ancien autel, bordure, autres autels, territoires (3 chunks autour). */
    private boolean allowed(int x, int z) {
        double d = Math.hypot(x - originX, z - originZ);
        if (d < min * 0.85 || d > max * 1.15) {
            return false;
        }
        WorldBorder border = world.getWorldBorder();
        for (int[] c : new int[][]{{-48, -48}, {48, -48}, {-48, 48}, {48, 48}}) {
            if (!border.isInside(new Location(world, x + c[0], 64, z + c[1]))) {
                return false;
            }
        }
        for (Altar a : others) {
            if (a.flatDistance(world.getName(), x, z) < MIN_GAP) {
                return false;
            }
        }
        ClaimManager claims = plugin.claims();
        for (int cx = (x >> 4) - 3; cx <= (x >> 4) + 3; cx++) {
            for (int cz = (z >> 4) - 3; cz <= (z >> 4) + 3; cz++) {
                if (claims.ownerId(world.getName(), cx, cz) != null) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Le chunk est chargé : terre ferme, plat, beau biome ? Un site idéal clôt la recherche, sinon on garde le meilleur. */
    private void evaluate(int x, int z) {
        Block center = world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        int y = center.getY();
        if (y <= world.getMinHeight() + AltarStructure.FOUNDATION_DEPTH + 2 || y + AltarStructure.CLEAR_HEIGHT + 3 >= world.getMaxHeight()) {
            return;
        }
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        for (int dx = -6; dx <= 6; dx += 3) {
            for (int dz = -6; dz <= 6; dz += 3) {
                Block top = world.getHighestBlockAt(x + dx, z + dz, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                if (top.isLiquid() || !solidGround(top.getType())) {
                    return;
                }
                low = Math.min(low, top.getY());
                high = Math.max(high, top.getY());
            }
        }
        int rough = high - low;
        if (rough > ROUGH) {
            return;
        }
        Biome biome = world.getBiome(x, y + 1, z);
        boolean pretty = nice.contains(biome);
        if (!pretty && unwelcoming(biome)) {
            return;
        }
        if (!pretty && attempt <= RELAX_AFTER) {
            // Pas encore le moment de se contenter d'un biome quelconque : on le garde seulement en secours
            remember(new Site(world, x, y, z, biome), rough + 100);
            return;
        }
        Site site = new Site(world, x, y, z, biome);
        if (rough <= FLAT) {
            cancelled = true;
            done.accept(site);
            return;
        }
        remember(site, rough + (pretty ? 0 : 50));
    }

    private void remember(Site site, int score) {
        if (score < bestScore) {
            best = site;
            bestScore = score;
        }
    }

    private static boolean solidGround(Material m) {
        return m.isSolid() && m != Material.ICE && m != Material.PACKED_ICE && m != Material.BLUE_ICE && m != Material.MAGMA_BLOCK
                && !m.name().endsWith("_LOG") && !m.name().endsWith("_WOOD") && !m.name().contains("MUSHROOM_BLOCK");
    }

    /** Océans, rivières, plages, marais, déserts : pas pour un sanctuaire. */
    private static boolean unwelcoming(Biome b) {
        String k = b.getKey().getKey().toLowerCase(Locale.ROOT);
        return k.contains("ocean") || k.contains("river") || k.contains("beach") || k.contains("swamp") || k.contains("desert")
                || k.contains("badlands") || k.contains("shore") || k.contains("frozen");
    }
}
