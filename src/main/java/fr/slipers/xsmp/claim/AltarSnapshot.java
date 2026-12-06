package fr.slipers.xsmp.claim;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Le terrain qu'un autel a remplacé (blocs et biomes d'origine), pour le rendre tel quel si un admin supprime l'autel.
 * Seule la première valeur de chaque position compte : c'est celle d'avant l'autel.
 */
final class AltarSnapshot {

    private final Map<Long, String> blocks = new LinkedHashMap<>();
    private final Map<Long, String> biomes = new LinkedHashMap<>();
    private boolean dirty;

    /** Note ce bloc avant qu'il change. */
    void block(Block b) {
        if (blocks.putIfAbsent(pack(b.getX(), b.getY(), b.getZ()), b.getBlockData().getAsString()) == null) {
            dirty = true;
        }
    }

    /** Note le biome d'origine de cette cellule (4×4×4) avant qu'elle soit peinte. */
    void biome(int x, int y, int z, Biome old) {
        if (biomes.putIfAbsent(pack(x, y, z), old.getKey().toString()) == null) {
            dirty = true;
        }
    }

    boolean isEmpty() {
        return blocks.isEmpty() && biomes.isEmpty();
    }

    /** Les chunks à charger pour tout rendre ([x, z]). */
    Set<Long> chunks() {
        Set<Long> set = new HashSet<>();
        for (long p : blocks.keySet()) {
            set.add(chunkKey(unpackX(p) >> 4, unpackZ(p) >> 4));
        }
        for (long p : biomes.keySet()) {
            set.add(chunkKey(unpackX(p) >> 4, unpackZ(p) >> 4));
        }
        return set;
    }

    /** Rend le terrain d'origine (les chunks doivent être chargés). */
    void restore(World w) {
        Set<Long> touched = new HashSet<>();
        for (Map.Entry<Long, String> e : blocks.entrySet()) {
            long p = e.getKey();
            BlockData data;
            try {
                data = Bukkit.createBlockData(e.getValue());
            } catch (IllegalArgumentException ex) {
                continue;
            }
            w.getBlockAt(unpackX(p), unpackY(p), unpackZ(p)).setBlockData(data, false);
        }
        Registry<Biome> registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.BIOME);
        for (Map.Entry<Long, String> e : biomes.entrySet()) {
            long p = e.getKey();
            NamespacedKey key = NamespacedKey.fromString(e.getValue());
            Biome biome = key == null ? null : registry.get(key);
            if (biome != null) {
                w.setBiome(unpackX(p), unpackY(p), unpackZ(p), biome);
                touched.add(chunkKey(unpackX(p) >> 4, unpackZ(p) >> 4));
            }
        }
        for (long c : touched) {
            w.refreshChunk(chunkX(c), chunkZ(c));
        }
    }

    // ───────────────────────────── Fichier ─────────────────────────────

    static AltarSnapshot load(File file) {
        AltarSnapshot s = new AltarSnapshot();
        if (!file.isFile()) {
            return s;
        }
        try (BufferedReader in = new BufferedReader(new InputStreamReader(new GZIPInputStream(new FileInputStream(file)), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                String[] parts = line.split(" ", 5);
                if (parts.length < 5) {
                    continue;
                }
                try {
                    long p = pack(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
                    (parts[0].equals("V") ? s.biomes : s.blocks).putIfAbsent(p, parts[4]);
                } catch (NumberFormatException ignored) {
                    // ligne abîmée
                }
            }
        } catch (IOException e) {
            Bukkit.getLogger().warning("[XSMP] Terrain d'autel illisible (" + file.getName() + ") : " + e.getMessage());
        }
        return s;
    }

    /** Enregistre si quelque chose a changé (écriture atomique). */
    void save(File file) throws IOException {
        if (!dirty && file.isFile()) {
            return;
        }
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("dossier " + parent + " impossible à créer");
        }
        File tmp = new File(file.getPath() + ".tmp");
        try (BufferedWriter out = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(new FileOutputStream(tmp)), StandardCharsets.UTF_8))) {
            write(out, "B", blocks);
            write(out, "V", biomes);
        }
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        dirty = false;
    }

    private static void write(BufferedWriter out, String kind, Map<Long, String> map) throws IOException {
        for (Map.Entry<Long, String> e : map.entrySet()) {
            long p = e.getKey();
            out.write(kind + " " + unpackX(p) + " " + unpackY(p) + " " + unpackZ(p) + " " + e.getValue());
            out.newLine();
        }
    }

    // ───────────────────────────── Positions ─────────────────────────────

    static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    static int unpackX(long p) {
        return (int) (p >> 38);
    }

    static int unpackY(long p) {
        return (int) (p << 52 >> 52);
    }

    static int unpackZ(long p) {
        return (int) (p << 26 >> 38);
    }

    static long chunkKey(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    static int chunkX(long key) {
        return (int) (key >> 32);
    }

    static int chunkZ(long key) {
        return (int) key;
    }
}
