package fr.slipers.xsmp.minigame;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Leaves;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Le dessin d'une map, par petits cubes de 16 blocs (seuls ceux qui contiennent quelque chose prennent de la place). Se
 * remplit hors du fil principal ; les tronçons du monde viennent ensuite y lire leurs blocs. Hauteurs : celles du monde.
 */
final class Canvas {

    /** Le bloc à mettre à cet endroit (null : rien). */
    interface Skin {
        BlockData at(int x, int y, int z);
    }

    private static final Map<Material, BlockData> DATA = new HashMap<>();
    private static final Map<String, BlockData> TEXTS = new HashMap<>();

    private final Map<Long, short[]> cubes = new HashMap<>();
    private final List<BlockData> palette = new ArrayList<>();
    private final Map<BlockData, Short> index = new IdentityHashMap<>();
    final Random random;
    final Noise noise;

    Canvas(long seed) {
        random = new Random(seed);
        noise = new Noise(seed);
        palette.add(null);
    }

    static BlockData data(Material m) {
        synchronized (DATA) {
            return DATA.computeIfAbsent(m, k -> {
                BlockData d = k.createBlockData();
                if (d instanceof Leaves l) {
                    l.setPersistent(true);
                }
                return d;
            });
        }
    }

    /** Un bloc décrit comme dans une commande : {@code oak_stairs[facing=east]}. */
    static BlockData data(String s) {
        synchronized (TEXTS) {
            return TEXTS.computeIfAbsent(s, Bukkit::createBlockData);
        }
    }

    static Skin of(Material m) {
        BlockData d = data(m);
        return (x, y, z) -> d;
    }

    static Skin of(String s) {
        BlockData d = data(s);
        return (x, y, z) -> d;
    }

    /** Un mélange au hasard, bloc par bloc. */
    static Skin dots(Material... all) {
        BlockData[] d = of(all);
        return (x, y, z) -> d[(int) (Noise.dot(x, y, z) * d.length)];
    }

    /** Un mélange par taches de {@code size} blocs, dans cet ordre. */
    Skin mix(double size, Material... all) {
        BlockData[] d = of(all);
        return (x, y, z) -> {
            double v = noise.layers(x / size, y / size, z / size, 2) * 0.75 + 0.5 + (Noise.dot(x, y, z) - 0.5) * 0.22;
            return d[Math.clamp((int) (v * d.length), 0, d.length - 1)];
        };
    }

    private static BlockData[] of(Material... all) {
        BlockData[] d = new BlockData[all.length];
        for (int i = 0; i < d.length; i++) {
            d[i] = data(all[i]);
        }
        return d;
    }

    // ───────────────────────────── Blocs ─────────────────────────────

    private static long key(int cx, int cy, int cz) {
        return (long) (cx & 0xFFFFF) << 40 | (long) (cy & 0xFFFF) << 24 | cz & 0xFFFFFF;
    }

    void set(int x, int y, int z, BlockData d) {
        long k = key(x >> 4, y >> 4, z >> 4);
        short[] c = cubes.get(k);
        if (c == null) {
            if (d == null || d.getMaterial() == Material.AIR) {
                return;
            }
            c = new short[4096];
            cubes.put(k, c);
        }
        short id = 0;
        if (d != null && d.getMaterial() != Material.AIR) {
            Short known = index.get(d);
            if (known == null) {
                known = (short) palette.size();
                palette.add(d);
                index.put(d, known);
            }
            id = known;
        }
        c[(y & 15) << 8 | (z & 15) << 4 | x & 15] = id;
    }

    void set(int x, int y, int z, Material m) {
        set(x, y, z, m == Material.AIR ? null : data(m));
    }

    void set(int x, int y, int z, String s) {
        set(x, y, z, data(s));
    }

    void set(int x, int y, int z, Skin s) {
        BlockData d = s.at(x, y, z);
        if (d != null) {
            set(x, y, z, d);
        }
    }

    BlockData get(int x, int y, int z) {
        short[] c = cubes.get(key(x >> 4, y >> 4, z >> 4));
        return c == null ? null : palette.get(c[(y & 15) << 8 | (z & 15) << 4 | x & 15]);
    }

    boolean empty(int x, int y, int z) {
        BlockData d = get(x, y, z);
        return d == null || d.getMaterial() == Material.LIGHT;
    }

    Material type(int x, int y, int z) {
        BlockData d = get(x, y, z);
        return d == null ? Material.AIR : d.getMaterial();
    }

    /** Seulement s'il n'y a rien. */
    void add(int x, int y, int z, BlockData d) {
        if (empty(x, y, z)) {
            set(x, y, z, d);
        }
    }

    /** Le plus haut bloc de cette colonne, en partant de {@code from} vers le bas ({@code from} − 200 : rien). */
    int top(int x, int z, int from) {
        for (int y = from; y > from - 200; y--) {
            if (!empty(x, y, z)) {
                return y;
            }
        }
        return from - 200;
    }

    void light(int x, int y, int z, int level) {
        if (get(x, y, z) == null) {
            set(x, y, z, "light[level=" + level + "]");
        }
    }

    /** Les blocs du tronçon ({@code cx}, {@code cz}) du dessin, un par un. */
    void chunk(int cx, int cz, int minY, int maxY, Reader out) {
        for (int cy = minY >> 4; cy <= maxY >> 4; cy++) {
            short[] c = cubes.get(key(cx, cy, cz));
            if (c == null) {
                continue;
            }
            for (int i = 0; i < 4096; i++) {
                if (c[i] != 0) {
                    out.block(i & 15, cy << 4 | i >> 8, i >> 4 & 15, palette.get(c[i]));
                }
            }
        }
    }

    interface Reader {
        void block(int x, int y, int z, BlockData d);
    }

    /** Les tronçons où il y a quelque chose, en paires x, z. */
    int[] columns() {
        Set<Long> seen = new java.util.LinkedHashSet<>();
        for (long k : cubes.keySet()) {
            seen.add(k & ~(0xFFFFL << 24));
        }
        int[] all = new int[seen.size() * 2];
        int i = 0;
        for (long k : seen) {
            all[i++] = (int) (k >> 40) << 12 >> 12;
            all[i++] = (int) (k & 0xFFFFFF) << 8 >> 8;
        }
        return all;
    }

    int cubes() {
        return cubes.size();
    }

    // ───────────────────────────── Formes ─────────────────────────────

    void fill(int x0, int y0, int z0, int x1, int y1, int z1, Skin s) {
        for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++) {
            for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++) {
                for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) {
                    set(x, y, z, s);
                }
            }
        }
    }

    void fill(int x0, int y0, int z0, int x1, int y1, int z1, Material m) {
        fill(x0, y0, z0, x1, y1, z1, of(m));
    }

    void clear(int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++) {
            for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++) {
                for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) {
                    set(x, y, z, (BlockData) null);
                }
            }
        }
    }

    /** Un disque plein (ou un anneau si {@code in} > 0), sur ces hauteurs. */
    void disk(double cx, double cz, double in, double out, int y0, int y1, Skin s) {
        for (int x = (int) Math.floor(cx - out); x <= Math.ceil(cx + out); x++) {
            for (int z = (int) Math.floor(cz - out); z <= Math.ceil(cz + out); z++) {
                double d = Math.hypot(x - cx, z - cz);
                if (d <= out && d >= in) {
                    for (int y = y0; y <= y1; y++) {
                        set(x, y, z, s);
                    }
                }
            }
        }
    }

    /** Une boule un peu cabossée ({@code rough} : de 0 à 0,6). */
    void blob(double cx, double cy, double cz, double rx, double ry, double rz, double rough, Skin s) {
        double k = 1 + rough;
        for (int x = (int) Math.floor(cx - rx * k); x <= Math.ceil(cx + rx * k); x++) {
            for (int y = (int) Math.floor(cy - ry * k); y <= Math.ceil(cy + ry * k); y++) {
                for (int z = (int) Math.floor(cz - rz * k); z <= Math.ceil(cz + rz * k); z++) {
                    double d = Math.sqrt(sq((x - cx) / rx) + sq((y - cy) / ry) + sq((z - cz) / rz));
                    double size = Math.max(3, Math.min(rx, Math.min(ry, rz)) * 0.9);
                    if (d <= 1 + rough * noise.layers(x / size, y / size, z / size, 2) * 1.6) {
                        set(x, y, z, s);
                    }
                }
            }
        }
    }

    /** Une barre épaisse d'un point à l'autre, de rayon {@code r0} puis {@code r1} (pointes, branches, câbles, poutres). */
    void beam(double x0, double y0, double z0, double x1, double y1, double z1, double r0, double r1, Skin s) {
        double r = Math.max(r0, r1) + 1;
        double dx = x1 - x0;
        double dy = y1 - y0;
        double dz = z1 - z0;
        double len = dx * dx + dy * dy + dz * dz;
        for (int x = (int) Math.floor(Math.min(x0, x1) - r); x <= Math.ceil(Math.max(x0, x1) + r); x++) {
            for (int y = (int) Math.floor(Math.min(y0, y1) - r); y <= Math.ceil(Math.max(y0, y1) + r); y++) {
                for (int z = (int) Math.floor(Math.min(z0, z1) - r); z <= Math.ceil(Math.max(z0, z1) + r); z++) {
                    double t = len == 0 ? 0 : Math.clamp(((x - x0) * dx + (y - y0) * dy + (z - z0) * dz) / len, 0, 1);
                    double w = r0 + (r1 - r0) * t;
                    if (sq(x - x0 - t * dx) + sq(y - y0 - t * dy) + sq(z - z0 - t * dz) <= w * w + 0.2) {
                        set(x, y, z, s);
                    }
                }
            }
        }
    }

    static double sq(double v) {
        return v * v;
    }

    // ───────────────────────────── Nature ─────────────────────────────

    /**
     * Une île qui flotte : dessus presque plat (herbe et terre), dessous en pointe rocheuse. {@code y} : son sol au milieu.
     */
    void island(double cx, int y, double cz, double r, double depth, Skin grass, Skin dirt, Skin rock) {
        int m = (int) Math.ceil(r * 1.35);
        for (int x = (int) cx - m; x <= cx + m; x++) {
            for (int z = (int) cz - m; z <= cz + m; z++) {
                double d = Math.hypot(x - cx, z - cz) / r;
                double edge = 1 + 0.34 * noise.layers(x / (r * 0.7), z / (r * 0.7), 2);
                if (d > edge) {
                    continue;
                }
                double in = 1 - d / edge;
                int h = y + (int) Math.round(noise.layers(x / 9.0, z / 9.0, 2) * 1.6 * Math.min(1, in * 3) - (in < 0.12 ? 1 : 0));
                double down = depth * Math.pow(in, 0.62) * (0.75 + 0.5 * (noise.at(x / 4.5, z / 4.5) * 0.5 + 0.5)) + 1.5 + Noise.dot(x, 7, z) * 1.5;
                int low = h - (int) Math.round(down);
                for (int k = low; k <= h; k++) {
                    set(x, k, z, k == h ? grass : k >= h - 2 && k > low + 1 ? dirt : rock);
                }
            }
        }
    }

    /** De l'herbe et des fleurs sur ce qui est vert, dans ce carré. */
    void meadow(int x0, int z0, int x1, int z1, int from, double much, Material... flowers) {
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                int y = top(x, z, from);
                Material m = type(x, y, z);
                if (m != Material.GRASS_BLOCK && m != Material.MOSS_BLOCK && m != Material.PODZOL || get(x, y + 1, z) != null) {
                    continue;
                }
                double v = Noise.dot(x, y + 3, z);
                double zone = noise.at(x / 6.0, z / 6.0) * 0.5 + 0.5;
                if (v < much * 0.32 * zone && flowers.length > 0) {
                    set(x, y + 1, z, flowers[(int) (Noise.dot(x, 1, z + 9) * flowers.length)]);
                } else if (v < much * (0.35 + zone * 0.6)) {
                    if (Noise.dot(z, 5, x) < 0.12 && get(x, y + 2, z) == null) {
                        set(x, y + 1, z, "tall_grass[half=lower]");
                        set(x, y + 2, z, "tall_grass[half=upper]");
                    } else {
                        set(x, y + 1, z, Noise.dot(z, 2, x) < 0.25 ? Material.FERN : Material.SHORT_GRASS);
                    }
                }
            }
        }
    }

    /** Un feuillage en boule, troué par endroits. */
    void leaves(double cx, double cy, double cz, double rx, double ry, Material... m) {
        Skin s = mix(3, m);
        for (int x = (int) Math.floor(cx - rx - 1); x <= Math.ceil(cx + rx + 1); x++) {
            for (int y = (int) Math.floor(cy - ry - 1); y <= Math.ceil(cy + ry + 1); y++) {
                for (int z = (int) Math.floor(cz - rx - 1); z <= Math.ceil(cz + rx + 1); z++) {
                    double d = Math.sqrt(sq((x - cx) / rx) + sq((y - cy) / ry) + sq((z - cz) / rx));
                    if (d < 0.8 + 0.28 * noise.at(x / 2.3, y / 2.3, z / 2.3) + (Noise.dot(x, y, z) - 0.5) * 0.25 && get(x, y, z) == null) {
                        set(x, y, z, s.at(x, y, z));
                    }
                }
            }
        }
    }

    /** Un sapin ; {@code snow} : de la neige sur ses branches. */
    void pine(int x, int y, int z, int h, boolean snow) {
        for (int i = 0; i < h; i++) {
            set(x, y + i, z, Material.SPRUCE_LOG);
        }
        double max = 1.6 + h * 0.19;
        for (int i = 2; i <= h + 1; i++) {
            double t = (i - 2) / (double) (h - 1);
            double r = max * (1 - t) * ((i & 1) == 0 ? 1 : 0.62) + 0.35;
            for (int a = (int) -Math.ceil(r); a <= Math.ceil(r); a++) {
                for (int b = (int) -Math.ceil(r); b <= Math.ceil(r); b++) {
                    if (a * a + b * b <= r * r + 0.3) {
                        add(x + a, y + i, z + b, data(Material.SPRUCE_LEAVES));
                        if (snow && empty(x + a, y + i + 1, z + b) && Noise.dot(x + a, y + i, z + b) < 0.62) {
                            set(x + a, y + i + 1, z + b, "snow[layers=" + (1 + (int) (Noise.dot(b, i, a) * 2)) + "]");
                        }
                    }
                }
            }
        }
        add(x, y + h + 1, z, data(Material.SPRUCE_LEAVES));
    }

    /** Un palmier penché de {@code dx}, {@code dz} blocs à sa cime. */
    void palm(int x, int y, int z, int h, double dx, double dz) {
        double px = x;
        double pz = z;
        for (int i = 0; i < h; i++) {
            double t = i / (double) h;
            px = x + dx * t * t;
            pz = z + dz * t * t;
            set((int) Math.round(px), y + i, (int) Math.round(pz), i == 0 ? Material.STRIPPED_JUNGLE_WOOD : Material.JUNGLE_WOOD);
        }
        int cx = (int) Math.round(px);
        int cz = (int) Math.round(pz);
        int cy = y + h;
        for (int k = 0; k < 8; k++) {
            double a = k * Math.PI / 4 + 0.2;
            int len = k % 2 == 0 ? 5 : 4;
            for (int i = 0; i <= len; i++) {
                int lx = cx + (int) Math.round(Math.cos(a) * i);
                int lz = cz + (int) Math.round(Math.sin(a) * i);
                int ly = cy + (i < 3 ? 0 : i < 5 ? -1 : -2);
                add(lx, ly, lz, data(Material.JUNGLE_LEAVES));
                if (i == len) {
                    add(lx, ly - 1, lz, data(Material.JUNGLE_LEAVES));
                }
            }
        }
        add(cx, cy + 1, cz, data(Material.JUNGLE_LEAVES));
        set(cx + 1, cy - 1, cz, "cocoa[age=2,facing=west]");
        set(cx - 1, cy - 1, cz, "cocoa[age=2,facing=east]");
    }

    /** Un arbre rond : tronc, branches, boules de feuilles. */
    void tree(int x, int y, int z, int h, double crown, Material log, Material... leaf) {
        for (int i = 0; i < h; i++) {
            set(x, y + i, z, log);
        }
        int n = crown > 3.4 ? 5 : 3;
        for (int i = 0; i < n; i++) {
            double a = i * 2 * Math.PI / n + Noise.dot(x, i, z) * 1.5;
            double d = crown * 0.62;
            double bx = x + Math.cos(a) * d;
            double bz = z + Math.sin(a) * d;
            double by = y + h - 1 + Noise.dot(z, i, x) * 2;
            beam(x, y + h * 0.62, z, bx, by, bz, 0.3, 0.2, of(log));
            leaves(bx, by + 0.6, bz, crown * 0.72, crown * 0.5, leaf);
        }
        leaves(x, y + h + crown * 0.3, z, crown * 0.86, crown * 0.62, leaf);
    }

    /** Une liane (ou des racines) qui pend sous ce bloc. */
    void hang(int x, int y, int z, int len, Material m) {
        for (int i = 0; i < len; i++) {
            if (get(x, y - i, z) != null) {
                return;
            }
            set(x, y - i, z, m);
        }
    }

    /** Vrai si ce bloc touche l'air sur le côté. */
    boolean exposed(int x, int y, int z) {
        return empty(x + 1, y, z) || empty(x - 1, y, z) || empty(x, y, z + 1) || empty(x, y, z - 1);
    }

    static boolean leaf(Material m) {
        return Tag.LEAVES.isTagged(m);
    }
}
