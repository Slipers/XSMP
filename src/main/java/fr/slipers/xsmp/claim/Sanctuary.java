package fr.slipers.xsmp.claim;

import fr.slipers.xsmp.XSMPPlugin;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.FlowerBed;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Le « Sanctuaire du Géomètre » : un biome doré (herbe ambrée, ciel pêche, brume dorée, lucioles, musique de la cerisaie)
 * peint autour de chaque autel tombé du ciel. Le biome vient d'un petit datapack que le plugin écrit dans le monde
 * principal : il n'existe qu'après un redémarrage du serveur.
 */
public final class Sanctuary {

    public static final NamespacedKey KEY = new NamespacedKey("xsmp", "sanctuaire");
    private static final String PACK = "xsmp_sanctuaire";
    /** Formats de datapack acceptés : de Minecraft 26.3 (121) à 26.4.1 (129). */
    private static final int MIN_FORMAT = 121;
    private static final int MAX_FORMAT = 129;
    private static final Material[] FLOWERS = {Material.WILDFLOWERS, Material.WILDFLOWERS, Material.WILDFLOWERS, Material.DANDELION,
            Material.DANDELION, Material.ORANGE_TULIP, Material.TORCHFLOWER, Material.FIREFLY_BUSH, Material.FIREFLY_BUSH};

    private Sanctuary() {
    }

    /** Le biome, ou null tant que le datapack n'est pas chargé (premier démarrage). */
    public static Biome biome() {
        try {
            return RegistryAccess.registryAccess().getRegistry(RegistryKey.BIOME).get(KEY);
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static boolean active() {
        return biome() != null;
    }

    /** Écrit (ou met à jour) le datapack dans le monde principal. Rend vrai s'il a changé : il sera actif au prochain démarrage. */
    static boolean install(XSMPPlugin plugin) {
        File root = levelFolder();
        if (root == null) {
            plugin.getLogger().warning("Sanctuaire : dossier du monde principal introuvable, biome non installé.");
            return false;
        }
        File dir = new File(root, "datapacks/" + PACK);
        String meta = "{\n  \"pack\": {\n    \"description\": \"XSMP : biome Sanctuaire du Géomètre (autour des autels)\",\n    \"min_format\": "
                + MIN_FORMAT + ",\n    \"max_format\": " + MAX_FORMAT + "\n  }\n}\n";
        try (InputStream in = plugin.getResource("sanctuaire/biome.json")) {
            if (in == null) {
                plugin.getLogger().warning("Sanctuaire : biome.json absent du plugin.");
                return false;
            }
            String biome = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            boolean changed = write(new File(dir, "pack.mcmeta"), meta);
            changed |= write(new File(dir, "data/xsmp/worldgen/biome/sanctuaire.json"), biome);
            return changed;
        } catch (IOException e) {
            plugin.getLogger().warning("Sanctuaire : impossible d'écrire le datapack (" + e.getMessage() + ")");
            return false;
        }
    }

    private static boolean write(File file, String content) throws IOException {
        if (file.isFile() && Files.readString(file.toPath(), StandardCharsets.UTF_8).equals(content)) {
            return false;
        }
        File parent = file.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("dossier " + parent + " impossible à créer");
        }
        Files.writeString(file.toPath(), content, StandardCharsets.UTF_8);
        return true;
    }

    /** Le dossier du monde principal (celui qui contient level.dat et datapacks/). */
    private static File levelFolder() {
        File f = Bukkit.getWorlds().getFirst().getWorldFolder().getAbsoluteFile();
        for (int i = 0; i < 6 && f != null; i++, f = f.getParentFile()) {
            if (new File(f, "level.dat").isFile()) {
                return f;
            }
        }
        return null;
    }

    /**
     * Peint le biome sur un disque autour de l'autel, du sous-sol proche jusqu'au ciel (les chunks doivent être chargés).
     * Les biomes d'origine sont notés pour pouvoir les rendre.
     */
    static void paint(World w, int cx, int groundY, int cz, int radius, Biome biome, AltarSnapshot snapshot) {
        int minY = Math.max(w.getMinHeight(), groundY - 16) & ~3;
        int maxY = Math.min(w.getMaxHeight() - 1, groundY + 112);
        Set<Long> chunks = new HashSet<>();
        for (int bx = (cx - radius) & ~3; bx <= cx + radius; bx += 4) {
            for (int bz = (cz - radius) & ~3; bz <= cz + radius; bz += 4) {
                double dx = bx + 2 - cx;
                double dz = bz + 2 - cz;
                if (dx * dx + dz * dz > (double) radius * radius) {
                    continue;
                }
                for (int by = minY; by <= maxY; by += 4) {
                    Biome old = w.getBiome(bx, by, bz);
                    if (!old.equals(biome)) {
                        snapshot.biome(bx, by, bz, old);
                        w.setBiome(bx, by, bz, biome);
                    }
                }
                chunks.add(AltarSnapshot.chunkKey(bx >> 4, bz >> 4));
            }
        }
        for (long c : chunks) {
            w.refreshChunk(AltarSnapshot.chunkX(c), AltarSnapshot.chunkZ(c));
        }
    }

    /** Sème des fleurs dorées et des buissons à lucioles dans l'herbe autour de l'autel. */
    static void decorate(World w, int cx, int cz, int radius, AltarSnapshot snapshot) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int placed = 0;
        int max = Math.max(8, radius);
        for (int attempt = 0; attempt < radius * 4 && placed < max; attempt++) {
            double angle = r.nextDouble(Math.PI * 2);
            double dist = r.nextDouble(Altar.ZONE + 2, Math.max(Altar.ZONE + 3, radius * 0.6));
            int x = cx + (int) Math.round(Math.cos(angle) * dist);
            int z = cz + (int) Math.round(Math.sin(angle) * dist);
            if (!w.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            Block ground = w.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            Block above = ground.getRelative(BlockFace.UP);
            if (ground.getType() != Material.GRASS_BLOCK || !above.getType().isAir()) {
                continue;
            }
            Material m = FLOWERS[r.nextInt(FLOWERS.length)];
            BlockData data = m.createBlockData();
            if (data instanceof FlowerBed bed) {
                bed.setFlowerAmount(1 + r.nextInt(bed.getMaximumFlowerAmount()));
            }
            if (data instanceof Directional dir) {
                BlockFace[] faces = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
                BlockFace face = faces[r.nextInt(faces.length)];
                if (dir.getFaces().contains(face)) {
                    dir.setFacing(face);
                }
            }
            snapshot.block(above);
            above.setBlockData(data, false);
            placed++;
        }
    }
}
