package fr.slipers.xsmp.dungeon;

import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.MultipleFacing;
import org.bukkit.block.data.type.Lantern;
import org.bukkit.block.data.type.Stairs;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Dessine un donjon : une entrée, une grande nef à piliers, une rotonde sous coupole, une salle à deux niveaux coupée par
 * une tranchée, l'arène du boss et la salle du trésor, à la suite. Le volume de chaque salle vient d'une formule (voûtes,
 * coupoles) ; ses murs, son sol et ses décors viennent du lieu.
 */
public final class Architect {

    static final int ENTRANCE = 0;
    static final int NAVE = 1;
    static final int ROTUNDA = 2;
    static final int BRIDGES = 3;
    static final int BOSS = 4;
    static final int TREASURE = 5;

    // Où commence et finit chaque salle (z)
    private static final int[][] Z = {{0, 16}, {20, 56}, {60, 94}, {98, 134}, {138, 184}, {188, 202}};
    private static final double ROTUNDA_R = 17;
    private static final double BOSS_R = 23;
    static final int DOOR_W = 2;
    static final int DOOR_H = 6;

    private final Lair lair;
    private final Blueprint out = new Blueprint();
    private final Random random;
    private final long seed;
    private final List<double[]> blocked = new ArrayList<>();

    private Architect(Lair lair, long seed) {
        this.lair = lair;
        this.seed = seed;
        this.random = new Random(seed);
    }

    public static Blueprint draw(Lair lair, long seed) {
        Architect a = new Architect(lair, seed);
        a.build();
        return a.out;
    }

    /** La salle du trône de Doom, toute seule : la forge au milieu, le trône au fond. */
    static Blueprint throne(long seed) {
        Architect a = new Architect(Lair.CITADELLE, seed);
        a.only = BOSS;
        a.build();
        return a.out;
    }

    /** Une galerie claire bordée de vitrines ({@code n} au total), une statue au fond. */
    static Blueprint gallery(int n, long seed) {
        Architect a = new Architect(Lair.CARRIERE, seed);
        a.gallery(n);
        return a.out;
    }

    /** -1 : tout le donjon ; sinon une seule salle. */
    private int only = -1;

    private void build() {
        for (int i = 0; i < Z.length; i++) {
            if (only < 0 || only == i) {
                shell(i);
            }
        }
        if (only < 0) {
            for (int i = 0; i < Z.length - 1; i++) {
                passage(i);
            }
        }
        for (int i = 0; i < Z.length; i++) {
            if (only < 0 || only == i) {
                blocked.clear();
                switch (i) {
                    case ENTRANCE -> entrance();
                    case NAVE -> nave();
                    case ROTUNDA -> rotunda();
                    case BRIDGES -> bridges();
                    case BOSS -> {
                        if (only == BOSS) {
                            throneRoom();
                        } else {
                            boss();
                        }
                    }
                    default -> treasure();
                }
                if (only < 0 && i >= NAVE && i <= BRIDGES) {
                    seals(i);
                }
                lights(i);
                out.rooms.add(new Blueprint.Room(i, 0.5, (Z[i][0] + Z[i][1]) / 2.0 + 0.5, radius(i), Z[i][0], Z[i][1], spots(i)));
            }
        }
    }

    private static double radius(int room) {
        return switch (room) {
            case ENTRANCE, TREASURE -> 8;
            case ROTUNDA -> ROTUNDA_R;
            case BOSS -> BOSS_R;
            default -> 24;
        };
    }

    // ───────────────────────────── Volumes ─────────────────────────────

    private static double mid(int room) {
        return (Z[room][0] + Z[room][1]) / 2.0;
    }

    /** De combien la roche brute de la Carrière avance ou recule ici. Rien devant les portes : elle les boucherait. */
    private double rough(int room, int x, int y, int z) {
        if (lair != Lair.CARRIERE || y <= 1) {
            return 0;
        }
        double free = Math.min(z - Z[room][0], Z[room][1] - z) < 5 ? Math.clamp((Math.abs(x) - DOOR_W - 2) / 4.0, 0, 1) : 1;
        return free * (noise(x * 0.17, y * 0.2, z * 0.17) - 0.5) * 3.4;
    }

    /** Vrai si ce bloc est dans le vide de la salle. */
    private boolean inside(int room, int x, int y, int z) {
        double rough = rough(room, x, y, z);
        int z0 = Z[room][0];
        int z1 = Z[room][1];
        if (z < z0 || z > z1 || y < 0) {
            return false;
        }
        double ax = Math.abs(x);
        return switch (room) {
            case ENTRANCE -> ax <= 8 && y < 6 + 4 * vault(ax / 9);
            case TREASURE -> ax <= 8 && y < 6 + 4 * vault(ax / 9);
            case NAVE -> ax <= 15 + rough && y < (ax > 10 ? 10.5 : 10.5 + 5 * vault(ax / 10.5)) + rough;
            case BRIDGES -> ax <= 16 + rough && y < 13.5 + 3 * vault(ax / 17) + rough;
            default -> {
                double r = Math.hypot(x, z - mid(room));
                double max = room == BOSS ? BOSS_R : ROTUNDA_R;
                double low = room == BOSS ? 14.5 : 10.5;
                yield r <= max + 0.4 + rough * 0.6 && y < low + (room == BOSS ? 9 : 7) * vault(r / (max + 0.5)) + rough;
            }
        };
    }

    private static double vault(double u) {
        return u >= 1 ? 0 : Math.sqrt(1 - u * u);
    }

    private static int half(int room) {
        return switch (room) {
            case ENTRANCE, TREASURE -> 9;
            case BOSS -> 26;
            default -> 19;
        };
    }

    private static int top(int room) {
        return room == BOSS ? 28 : room == ENTRANCE || room == TREASURE ? 12 : 21;
    }

    private void shell(int room) {
        int h = half(room);
        for (int z = Z[room][0] - 1; z <= Z[room][1] + 1; z++) {
            for (int x = -h; x <= h; x++) {
                for (int y = -1; y <= top(room); y++) {
                    if (inside(room, x, y, z)) {
                        if (rib(room, x, y, z)) {
                            out.set(x, y, z, trim(x, y, z));
                        }
                        continue;
                    }
                    if (y == -1) {
                        if (inside(room, x, 0, z) || inside(room, x - 1, 0, z) || inside(room, x + 1, 0, z) || inside(room, x, 0, z - 1) || inside(room, x, 0, z + 1)) {
                            out.set(x, y, z, floor(room, x, z));
                        }
                    } else if (inside(room, x, y - 1, z)) {
                        out.set(x, y, z, ceiling(x, y, z));
                    } else if (inside(room, x - 1, y, z) || inside(room, x + 1, y, z) || inside(room, x, y, z - 1) || inside(room, x, y, z + 1)
                            || inside(room, x, y + 1, z)) {
                        out.set(x, y, z, wall(x, y, z));
                    }
                }
            }
        }
    }

    /** Les nervures : elles suivent les murs et la voûte, tous les 8 blocs (ou tous les 45° dans une salle ronde). */
    private boolean rib(int room, int x, int y, int z) {
        boolean edge = !inside(room, x + Integer.signum(x), y, z) || !inside(room, x, y + 1, z);
        if (room == ROTUNDA || room == BOSS) {
            double dz = z - mid(room);
            double r = Math.hypot(x, dz);
            double max = room == BOSS ? BOSS_R : ROTUNDA_R;
            int n = room == BOSS ? 10 : 8;
            double step = Math.PI * 2 / n;
            double a = Math.atan2(x, dz) + step / 2;
            double off = Math.abs(a - Math.round(a / step) * step) * r;
            boolean near = !inside(room, x, y + 1, z) || r > max - 0.9;
            return near && off < 0.75 && r > 2;
        }
        if (!edge) {
            return false;
        }
        int period = room == ENTRANCE || room == TREASURE ? 7 : 9;
        return Math.floorMod(z - Z[room][0] - 4, period) == 0;
    }

    // ───────────────────────────── Matières ─────────────────────────────

    private double noise(double x, double y, double z) {
        int ix = (int) Math.floor(x);
        int iy = (int) Math.floor(y);
        int iz = (int) Math.floor(z);
        double fx = smooth(x - ix);
        double fy = smooth(y - iy);
        double fz = smooth(z - iz);
        double v = 0;
        for (int i = 0; i < 8; i++) {
            int dx = i & 1;
            int dy = i >> 1 & 1;
            int dz = i >> 2 & 1;
            v += hash(ix + dx, iy + dy, iz + dz) * (dx == 1 ? fx : 1 - fx) * (dy == 1 ? fy : 1 - fy) * (dz == 1 ? fz : 1 - fz);
        }
        return v;
    }

    private static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }

    private double hash(int x, int y, int z) {
        long h = seed * 31 + x * 73428767L ^ y * 912931L ^ z * 42317861L;
        h = (h ^ h >>> 13) * 1274126177L;
        return ((h ^ h >>> 16) & 0xFFFFFF) / (double) 0xFFFFFF;
    }

    private BlockData pick(int x, int y, int z, Material... list) {
        return Blueprint.data(list[(int) (hash(x * 3 + 1, y * 7 + 5, z * 5 + 2) * 0.99999 * list.length)]);
    }

    private BlockData wall(int x, int y, int z) {
        double n = noise(x * 0.16, y * 0.2, z * 0.16);
        return switch (lair) {
            case CARRIERE -> {
                if (y > 1 && n > 0.70) {
                    // Une géode dans la roche : cœur d'améthyste, puis calcite, puis basalte
                    yield Blueprint.data(n > 0.765 ? hash(x, y, z) > 0.8 ? Material.BUDDING_AMETHYST : Material.AMETHYST_BLOCK : n > 0.735 ? Material.CALCITE : Material.SMOOTH_BASALT);
                }
                yield y <= 1 ? pick(x, y, z, Material.POLISHED_DEEPSLATE, Material.DEEPSLATE_BRICKS, Material.DEEPSLATE_BRICKS, Material.COBBLED_DEEPSLATE)
                        : n < 0.36 ? pick(x, y, z, Material.TUFF, Material.TUFF, Material.TUFF_BRICKS) : pick(x, y, z, Material.DEEPSLATE, Material.DEEPSLATE, Material.COBBLED_DEEPSLATE, Material.DEEPSLATE_BRICKS);
            }
            case CRYPTE -> y == 0 ? Blueprint.data(Material.POLISHED_BLACKSTONE_BRICKS) : y == 1 ? Blueprint.data(Material.CHISELED_STONE_BRICKS)
                    : y >= 9 ? pick(x, y, z, Material.DEEPSLATE_BRICKS, Material.DEEPSLATE_BRICKS, Material.CRACKED_DEEPSLATE_BRICKS, Material.DEEPSLATE_TILES)
                    : n > 0.62 ? pick(x, y, z, Material.MOSSY_STONE_BRICKS, Material.MOSSY_STONE_BRICKS, Material.MOSSY_COBBLESTONE, Material.STONE_BRICKS)
                    : n < 0.34 ? pick(x, y, z, Material.CRACKED_STONE_BRICKS, Material.STONE_BRICKS, Material.ANDESITE) : pick(x, y, z, Material.STONE_BRICKS, Material.STONE_BRICKS, Material.STONE_BRICKS, Material.CRACKED_STONE_BRICKS);
            case FONDERIE -> y == 0 ? Blueprint.data(Material.POLISHED_BLACKSTONE) : y == 1 || y == 9 ? pick(x, y, z, Material.WAXED_CUT_COPPER, Material.WAXED_CUT_COPPER, Material.WAXED_EXPOSED_CUT_COPPER)
                    : n > 0.66 ? pick(x, y, z, Material.CRACKED_POLISHED_BLACKSTONE_BRICKS, Material.GILDED_BLACKSTONE, Material.POLISHED_BLACKSTONE_BRICKS)
                    : n < 0.33 ? pick(x, y, z, Material.BASALT, Material.SMOOTH_BASALT, Material.BLACKSTONE) : pick(x, y, z, Material.POLISHED_BLACKSTONE_BRICKS, Material.POLISHED_BLACKSTONE_BRICKS, Material.CRACKED_POLISHED_BLACKSTONE_BRICKS);
            case CITADELLE -> y == 0 ? Blueprint.data(Material.POLISHED_BLACKSTONE) : y == 1 || y == 9 ? pick(x, y, z, Material.WAXED_OXIDIZED_CUT_COPPER, Material.WAXED_OXIDIZED_CUT_COPPER, Material.WAXED_WEATHERED_CUT_COPPER)
                    : n > 0.66 ? pick(x, y, z, Material.DARK_PRISMARINE, Material.DARK_PRISMARINE, Material.DEEPSLATE_TILES)
                    : n < 0.34 ? pick(x, y, z, Material.POLISHED_BLACKSTONE_BRICKS, Material.BLACKSTONE, Material.DEEPSLATE_BRICKS) : pick(x, y, z, Material.DEEPSLATE_BRICKS, Material.DEEPSLATE_BRICKS, Material.DEEPSLATE_TILES, Material.CRACKED_DEEPSLATE_BRICKS);
        };
    }

    private BlockData ceiling(int x, int y, int z) {
        double n = noise(x * 0.18, y * 0.1 + 9, z * 0.18);
        return switch (lair) {
            case CARRIERE -> n > 0.68 ? Blueprint.data(n > 0.74 ? Material.AMETHYST_BLOCK : Material.CALCITE) : pick(x, y, z, Material.DEEPSLATE, Material.DEEPSLATE, Material.TUFF, Material.COBBLED_DEEPSLATE);
            case CRYPTE -> pick(x, y, z, Material.DEEPSLATE_TILES, Material.DEEPSLATE_TILES, Material.CRACKED_DEEPSLATE_TILES, Material.DEEPSLATE_BRICKS);
            case FONDERIE -> n > 0.62 ? pick(x, y, z, Material.WAXED_WEATHERED_CUT_COPPER, Material.WAXED_OXIDIZED_CUT_COPPER) : pick(x, y, z, Material.BLACKSTONE, Material.POLISHED_BLACKSTONE_BRICKS, Material.SMOOTH_BASALT);
            case CITADELLE -> n > 0.64 ? pick(x, y, z, Material.DARK_PRISMARINE, Material.WAXED_OXIDIZED_CUT_COPPER) : pick(x, y, z, Material.DEEPSLATE_TILES, Material.DEEPSLATE_TILES, Material.CRACKED_DEEPSLATE_TILES, Material.POLISHED_DEEPSLATE);
        };
    }

    private BlockData trim(int x, int y, int z) {
        return switch (lair) {
            case CARRIERE -> Blueprint.data(Material.DARK_OAK_WOOD);
            case CRYPTE -> y == 0 ? Blueprint.data(Material.CHISELED_DEEPSLATE) : Blueprint.data(Material.POLISHED_DEEPSLATE);
            case FONDERIE -> y == 0 ? Blueprint.data(Material.POLISHED_BASALT) : pick(x, y, z, Material.WAXED_CUT_COPPER, Material.WAXED_EXPOSED_CUT_COPPER, Material.WAXED_CUT_COPPER);
            case CITADELLE -> y == 0 ? Blueprint.data(Material.GILDED_BLACKSTONE) : pick(x, y, z, Material.POLISHED_BLACKSTONE, Material.POLISHED_BLACKSTONE, Material.POLISHED_BLACKSTONE_BRICKS);
        };
    }

    /** Le sol : une allée au milieu, une bordure, et le motif du lieu. */
    private BlockData floor(int room, int x, int z) {
        double c = mid(room);
        double r = Math.hypot(x, z - c);
        boolean round = room == ROTUNDA || room == BOSS;
        double max = room == BOSS ? BOSS_R : ROTUNDA_R;
        boolean path = round ? Math.abs(r - max * 0.55) < 0.7 || Math.abs(r - max * 0.92) < 0.7 : Math.abs(x) <= 2;
        boolean border = round ? Math.abs(r - max * 0.55) < 1.7 && !path : Math.abs(x) == 3;
        double n = noise(x * 0.22, 3, z * 0.22);
        return switch (lair) {
            case CARRIERE -> path ? pick(x, 0, z, Material.CALCITE, Material.CALCITE, Material.DIORITE, Material.POLISHED_DIORITE) : border ? Blueprint.data(Material.CHISELED_TUFF_BRICKS)
                    : n > 0.72 ? Blueprint.data(Material.AMETHYST_BLOCK) : n > 0.66 ? Blueprint.data(Material.SMOOTH_BASALT) : pick(x, 0, z, Material.TUFF_BRICKS, Material.TUFF_BRICKS, Material.POLISHED_TUFF, Material.TUFF);
            case CRYPTE -> path ? Blueprint.data(Material.POLISHED_DIORITE) : border ? Blueprint.data(Material.CHISELED_DEEPSLATE)
                    : n > 0.75 ? pick(x, 0, z, Material.SOUL_SOIL, Material.CRACKED_DEEPSLATE_TILES) : Blueprint.data((Math.floorDiv(x, 2) + Math.floorDiv(z, 2) & 1) == 0 ? Material.POLISHED_DEEPSLATE : Material.DEEPSLATE_TILES);
            case FONDERIE -> path ? pick(x, 0, z, Material.WAXED_CUT_COPPER, Material.WAXED_CUT_COPPER, Material.WAXED_EXPOSED_CUT_COPPER) : border ? Blueprint.data(Material.POLISHED_BASALT)
                    : Math.floorMod(x, 5) == 0 || Math.floorMod(z, 5) == 0 ? Blueprint.data(Material.WAXED_EXPOSED_CUT_COPPER) : n > 0.68 ? pick(x, 0, z, Material.MAGMA_BLOCK, Material.CRACKED_POLISHED_BLACKSTONE_BRICKS, Material.CRACKED_POLISHED_BLACKSTONE_BRICKS) : Blueprint.data(Material.POLISHED_BLACKSTONE_BRICKS);
            case CITADELLE -> path ? pick(x, 0, z, Material.DARK_PRISMARINE, Material.DARK_PRISMARINE, Material.WAXED_OXIDIZED_CUT_COPPER) : border ? Blueprint.data(Material.GILDED_BLACKSTONE)
                    : n > 0.74 ? pick(x, 0, z, Material.CRACKED_DEEPSLATE_TILES, Material.CRACKED_POLISHED_BLACKSTONE_BRICKS) : Blueprint.data((Math.floorDiv(x, 3) + Math.floorDiv(z, 3) & 1) == 0 ? Material.POLISHED_BLACKSTONE : Material.DEEPSLATE_TILES);
        };
    }

    // ───────────────────────────── Portes ─────────────────────────────

    /** Le passage entre deux salles : trois blocs de mur, une porte au milieu, une arche de chaque côté. */
    private void passage(int room) {
        int a = Z[room][1] + 1;
        int b = Z[room + 1][0] - 1;
        for (int z = a; z <= b; z++) {
            for (int x = -DOOR_W - 1; x <= DOOR_W + 1; x++) {
                for (int y = -1; y <= DOOR_H; y++) {
                    boolean hole = Math.abs(x) <= DOOR_W && y >= 0 && y < DOOR_H;
                    if (hole) {
                        out.set(x, y, z, z == (a + b) / 2 ? Material.BARRIER : Material.AIR);
                    } else {
                        out.set(x, y, z, y == -1 ? floor(room, 0, z) : trim(x, y, z));
                    }
                }
            }
            // Au-dessus, du plein : la porte y monte
            for (int x = -DOOR_W - 1; x <= DOOR_W + 1; x++) {
                for (int y = DOOR_H + 1; y <= DOOR_H * 2 + 1; y++) {
                    if (z != a - 1 && z != b + 1 && out.empty(x, y, z)) {
                        out.set(x, y, z, wall(x, y, z));
                    }
                }
            }
        }
        out.gates.add(new Blueprint.Gate(room, (a + b) / 2));
        // Une arche côté salle d'avant, une côté salle d'après (elles dépassent d'un bloc)
        out.prop(lair.prop("arche"), 0.5, 0, a - 0.1, 180, 1f, room);
        out.prop(lair.prop("arche"), 0.5, 0, b + 1.1, 0, 1f, room + 1);
        for (int z : new int[]{a - 1, b + 1}) {
            out.solid(-4, 0, z, -3, 4, z);
            out.solid(3, 0, z, 4, 4, z);
        }
    }

    // ───────────────────────────── Salles ─────────────────────────────

    private void pillar(double x, double z, float scale, int room) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        int base = scale > 1.2f ? 2 : 1;
        out.prop(lair.prop("pilier"), bx + 0.5, 0, bz + 0.5, 0, scale, room);
        out.solid(bx - 1, 0, bz - 1, bx + 1, 0, bz + 1);
        out.solid(bx - base + 1, 0, bz - base + 1, bx + base - 1, (int) Math.ceil(9 * scale) - 1, bz + base - 1);
        blocked.add(new double[]{bx + 0.5, bz + 0.5, 2.4 * scale});
    }

    private void brazier(double x, double z, int room) {
        out.prop(lair.prop("brasero"), x, 0, z, 0, 1f, room);
        out.solid((int) Math.floor(x), 0, (int) Math.floor(z), (int) Math.floor(x), 0, (int) Math.floor(z));
        light((int) Math.floor(x), 2, (int) Math.floor(z), 14);
        blocked.add(new double[]{x, z, 1.4});
    }

    private void clutter(String model, double x, double z, float yaw, float scale, int room, int w, int d) {
        out.prop(model, x, 0, z, yaw, scale, room);
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        out.solid(bx - w, 0, bz - d, bx + w, 0, bz + d);
        blocked.add(new double[]{x, z, Math.max(w, d) + 1.6});
    }

    private void light(int x, int y, int z, int level) {
        if (out.empty(x, y, z)) {
            Levelled l = (Levelled) Blueprint.data(Material.LIGHT).clone();
            l.setLevel(level);
            out.set(x, y, z, l);
        }
    }

    /** Une clarté douce partout : des lumières invisibles en quinconce, plus faibles vers la voûte. */
    private void lights(int room) {
        int h = half(room);
        for (int z = Z[room][0] + 2; z <= Z[room][1]; z += 5) {
            for (int x = -(h / 5) * 5; x <= h; x += 5) {
                int at = x + (z / 5 % 2 == 0 ? 2 : 0);
                for (int y = 2; y <= top(room); y += 5) {
                    if (inside(room, at, y, z)) {
                        light(at, y, z, y == 2 ? 15 : y == 7 ? 13 : 12);
                    }
                }
            }
        }
    }

    /** Une baie lumineuse dans un mur de côté ({@code side} : -1 à gauche, 1 à droite), 3 de large, centrée en z. */
    private void bay(int x, int z, int side, int y0, int y1) {
        for (int dz = -1; dz <= 1; dz++) {
            for (int y = y0; y <= (dz == 0 ? y1 : y1 - 1); y++) {
                // Le premier bloc plein en partant de la salle
                int at = x;
                for (int k = 0; k < 6 && out.empty(at, y, z + dz); k++) {
                    at += side;
                }
                glow(at, y, z + dz, side, 0);
            }
        }
    }

    private void glow(int x, int y, int z, int dx, int dz) {
        switch (lair) {
            case CARRIERE -> {
                out.set(x, y, z, Material.PURPLE_STAINED_GLASS);
                out.set(x + dx, y, z + dz, Material.PEARLESCENT_FROGLIGHT);
            }
            case CRYPTE -> {
                out.set(x, y, z, hash(x, y, z) > 0.5 ? Material.CYAN_STAINED_GLASS : Material.LIGHT_BLUE_STAINED_GLASS);
                out.set(x + dx, y, z + dz, Material.SEA_LANTERN);
            }
            case FONDERIE -> {
                out.set(x, y, z, Material.WAXED_COPPER_GRATE);
                out.set(x + dx, y, z + dz, Material.SHROOMLIGHT);
            }
            case CITADELLE -> {
                out.set(x, y, z, hash(x, y, z) > 0.4 ? Material.LIME_STAINED_GLASS : Material.GREEN_STAINED_GLASS);
                out.set(x + dx, y, z + dz, Material.VERDANT_FROGLIGHT);
            }
        }
    }

    /** Une lanterne qui pend du plafond par une chaîne. */
    private void hang(int room, int x, int z, int length) {
        int y = 0;
        while (inside(room, x, y + 1, z) && y < 40) {
            y++;
        }
        for (int i = 0; i < length; i++) {
            if (!out.empty(x, y - i, z)) {
                return;
            }
        }
        for (int i = 0; i < length - 1; i++) {
            out.set(x, y - i, z, Material.IRON_CHAIN);
        }
        Lantern l = (Lantern) Blueprint.data(lair == Lair.CRYPTE ? Material.SOUL_LANTERN : lair == Lair.CITADELLE ? Material.WAXED_OXIDIZED_COPPER_LANTERN : Material.LANTERN).clone();
        l.setHanging(true);
        out.set(x, y - length + 1, z, l);
    }

    private void chandelier(int room, double z, float scale) {
        int y = 0;
        while (inside(room, 0, y + 1, (int) z) && y < 40) {
            y++;
        }
        out.prop(lair.prop("lustre"), 0.5, y + 1, z + 0.5, 0, scale, room);
        light(0, y - 3, (int) z, 13);
    }

    private void entrance() {
        int r = ENTRANCE;
        // Le portail d'où l'on arrive, l'autel qui lance le donjon, deux gardiens de pierre
        out.prop("portail", 0.5, 0, 1.2, 0, 1f, r);
        out.solid(-1, 0, 0, 1, 0, 0);
        out.prop(lair.prop("autel"), 0.5, 0, 10.5, 180, 1f, r);
        out.solid(0, 0, 10, 0, 0, 10);
        light(0, 2, 10, 14);
        for (int s = -1; s <= 1; s += 2) {
            clutter(lair.prop("statue"), 0.5 + s * 5.5, 11.5, s * 55 + 180, 1.15f, r, 1, 1);
            out.solid((int) Math.floor(0.5 + s * 5.5), 0, 11, (int) Math.floor(0.5 + s * 5.5), 3, 11);
            brazier(0.5 + s * 6, 4.5, r);
            out.prop(lair.prop("mural"), 0.5 + s * 8.4, 0.4, 8.5, s * 90, 1f, r);
            bay(s * 8, 2, s, 3, 6);
            bay(s * 8, 15, s, 3, 6);
        }
        blocked.add(new double[]{0.5, 10.5, 2});
    }

    private void nave() {
        int r = NAVE;
        int z0 = Z[r][0];
        // Quatre paires de piliers qui portent une poutre, les bas-côtés derrière
        for (int s = -1; s <= 1; s += 2) {
            for (int i = 0; i < 4; i++) {
                pillar(s * 9 + 0.5, z0 + 5 + i * 9, 1f, r);
            }
            for (int z = z0; z <= Z[r][1]; z++) {
                for (int x = 8; x <= 10; x++) {
                    for (int y = 9; y <= 10; y++) {
                        if (inside(r, s * x, y, z)) {
                            out.set(s * x, y, z, x == 9 && y == 9 ? wall(s * x, 1, z) : trim(s * x, y, z));
                        }
                    }
                }
            }
            for (int i = 0; i < 4; i++) {
                int z = z0 + 9 + i * 9;
                if (z < Z[r][1] - 1) {
                    if (i == 1) {
                        out.prop(lair.prop("mural"), 0.5 + s * 15.2, 0.6, z + 0.5, s * 90, 1.15f, r);
                    } else {
                        bay(s * 14, z, s, 3, 7);
                    }
                }
            }
            brazier(s * 12 + 0.5, z0 + 5.5, r);
            brazier(s * 12 + 0.5, z0 + 32.5, r);
            hang(r, s * 12, z0 + 14, 4);
            hang(r, s * 12, z0 + 23, 4);
        }
        clutter(lair.prop("amas"), 12.5, z0 + 18.5, -70, 1.1f, r, 1, 1);
        clutter(lair.prop("amas"), -12.5, z0 + 27.5, 80, 1.2f, r, 1, 1);
        clutter(second(), -12.5, z0 + 11.5, lair == Lair.CRYPTE ? 0 : 60, 1f, r, 1, 1);
        chandelier(r, z0 + 10, 1.1f);
        chandelier(r, z0 + 26, 1.1f);
        details(r);
    }

    private String second() {
        return switch (lair) {
            case CARRIERE -> "chariot_carriere";
            case CRYPTE -> "tombe_crypte";
            case FONDERIE -> "cuve_fonderie";
            case CITADELLE -> "cage_citadelle";
        };
    }

    private void rotunda() {
        int r = ROTUNDA;
        double c = mid(r);
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i + Math.PI / 8;
            pillar(Math.sin(a) * 12.6 + 0.5, c + Math.cos(a) * 12.6 + 0.5, 1f, r);
        }
        // Couronne au-dessus des piliers
        for (int x = -15; x <= 15; x++) {
            for (int z = (int) c - 15; z <= c + 15; z++) {
                double d = Math.hypot(x, z - c);
                if (d > 11.4 && d < 14.2) {
                    for (int y = 9; y <= 10; y++) {
                        if (inside(r, x, y, z)) {
                            out.set(x, y, z, y == 9 ? trim(x, y, z) : wall(x, 1, z));
                        }
                    }
                }
            }
        }
        // Estrade au milieu, avec sa pièce maîtresse
        for (int x = -4; x <= 4; x++) {
            for (int z = -4; z <= 4; z++) {
                double d = Math.hypot(x, z);
                if (d < 4.4) {
                    out.set(x, 0, (int) c + z, d > 3.3 ? slab() : trim(x, 1, z));
                }
            }
        }
        out.prop(lair.prop("grand"), 0.5, 1, c + 1.5, 180, 0.72f, r);
        out.solid(-1, 1, (int) c, 1, 3, (int) c + 1);
        blocked.add(new double[]{0.5, c + 0.5, 6});
        for (int s = -1; s <= 1; s += 2) {
            clutter(lair.prop("statue"), 0.5 + s * 15.2, c + 0.5, s * 90, 1.2f, r, 1, 1);
            out.solid((int) Math.floor(0.5 + s * 15.2), 0, (int) c, (int) Math.floor(0.5 + s * 15.2), 3, (int) c);
            for (int t = -1; t <= 1; t += 2) {
                brazier(0.5 + s * 7, c + t * 7 + 0.5, r);
                double a = Math.PI / 4;
                roundBay(r, c, s * a * 1.5 + (t < 0 ? Math.PI : 0), 3, 7);
                roundBay(r, c, s * a * 0.5 + (t < 0 ? Math.PI : 0), 3, 7);
            }
        }
        details(r);
    }

    private BlockData slab() {
        return Blueprint.data(switch (lair) {
            case CARRIERE -> Material.POLISHED_TUFF_SLAB;
            case CRYPTE -> Material.POLISHED_DEEPSLATE_SLAB;
            case FONDERIE -> Material.WAXED_CUT_COPPER_SLAB;
            case CITADELLE -> Material.DARK_PRISMARINE_SLAB;
        });
    }

    private BlockData stairs(BlockFace up) {
        Stairs s = (Stairs) Blueprint.data(switch (lair) {
            case CARRIERE -> Material.POLISHED_TUFF_STAIRS;
            case CRYPTE -> Material.POLISHED_DEEPSLATE_STAIRS;
            case FONDERIE -> Material.WAXED_CUT_COPPER_STAIRS;
            case CITADELLE -> Material.DARK_PRISMARINE_STAIRS;
        }).clone();
        s.setFacing(up);
        return s;
    }

    /** Une baie lumineuse dans un mur rond, à cet angle. */
    private void roundBay(int room, double c, double angle, int y0, int y1) {
        double sx = Math.sin(angle);
        double sz = Math.cos(angle);
        for (int k = -1; k <= 1; k++) {
            for (int y = y0; y <= (k == 0 ? y1 : y1 - 1); y++) {
                double r = radius(room) - 2;
                for (int i = 0; i < 14; i++) {
                    int x = (int) Math.round(sx * r - sz * k * 0.9);
                    int z = (int) Math.round(c + sz * r + sx * k * 0.9);
                    if (!out.empty(x, y, z)) {
                        int ox = Math.abs(sx) > Math.abs(sz) ? (int) Math.signum(sx) : 0;
                        int oz = ox == 0 ? (int) Math.signum(sz) : 0;
                        glow(x, y, z, ox, oz);
                        break;
                    }
                    r += 0.5;
                }
            }
        }
    }

    private void bridges() {
        int r = BRIDGES;
        int z0 = Z[r][0];
        int z1 = Z[r][1];
        // La tranchée du milieu, franchie par deux ponts
        for (int z = z0 + 7; z <= z1 - 7; z++) {
            boolean bridge = Math.abs(z - (z0 + 13)) <= 1 || Math.abs(z - (z1 - 13)) <= 1;
            for (int x = -3; x <= 3; x++) {
                if (bridge) {
                    out.set(x, -1, z, Math.abs(x) == 3 ? trim(x, 1, z) : floor(r, 0, z));
                    out.set(x, -2, z, trim(x, 1, z));
                    continue;
                }
                boolean edge = Math.abs(x) == 3;
                if (edge) {
                    out.set(x, -1, z, trim(x, 1, z));
                    out.set(x, -2, z, trim(x, 1, z));
                    continue;
                }
                switch (lair) {
                    case CARRIERE -> {
                        out.set(x, -1, z, Material.WATER);
                        out.set(x, -2, z, hash(x, 2, z) > 0.6 ? Material.AMETHYST_BLOCK : Material.PEARLESCENT_FROGLIGHT);
                    }
                    case CRYPTE -> {
                        out.set(x, -1, z, Material.AIR);
                        out.set(x, -2, z, hash(x, 2, z) > 0.88 ? Material.SEA_LANTERN : hash(x, 2, z) > 0.4 ? Material.SOUL_SAND : Material.BONE_BLOCK);
                    }
                    case FONDERIE -> {
                        out.set(x, -1, z, Material.LAVA);
                        out.set(x, -2, z, Material.MAGMA_BLOCK);
                    }
                    case CITADELLE -> {
                        out.set(x, -1, z, Material.WATER);
                        out.set(x, -2, z, hash(x, 2, z) > 0.35 ? Material.VERDANT_FROGLIGHT : Material.DARK_PRISMARINE);
                    }
                }
            }
        }
        // Deux galeries de côté, un étage plus haut, avec leurs escaliers aux deux bouts
        for (int s = -1; s <= 1; s += 2) {
            for (int z = z0 + 5; z <= z1 - 5; z++) {
                for (int x = 11; x <= 18; x++) {
                    for (int y = 0; y <= 3; y++) {
                        if (inside(r, s * x, y, z)) {
                            out.set(s * x, y, z, y == 3 ? x == 11 ? trim(x, 1, z) : floor(r, 7 + x, z) : x == 11 ? wall(s * x, y, z) : Blueprint.data(Material.STONE));
                        }
                    }
                }
                if (Math.floorMod(z, 3) != 0) {
                    out.set(s * 11, 4, z, parapet());
                } else {
                    out.set(s * 11, 4, z, trim(s * 11, 1, z));
                }
            }
            for (int i = 0; i < 4; i++) {
                for (int x = 12; x <= 14; x++) {
                    int up = z0 + 1 + i;
                    int down = z1 - 1 - i;
                    out.set(s * x, i, up, stairs(BlockFace.SOUTH));
                    out.set(s * x, i, down, stairs(BlockFace.NORTH));
                    for (int y = 0; y < i; y++) {
                        out.set(s * x, y, up, trim(x, 1, up));
                        out.set(s * x, y, down, trim(x, 1, down));
                    }
                }
            }
            // Sur les galeries : piliers, baies, lanternes
            for (int i = 0; i < 3; i++) {
                int z = z0 + 9 + i * 9;
                out.prop(lair.prop("pilier"), s * 14 + 0.5, 4, z + 0.5, 0, 1f, r);
                out.solid(s * 14, 4, z, s * 14, 12, z);
                if (i < 2) {
                    bay(s * 15, z + 4, s, 6, 10);
                    hang(r, s * 7, z + 4, 5);
                }
                blocked.add(new double[]{s * 14 + 0.5, z + 0.5, 1.6});
            }
            brazier(s * 8 + 0.5, z0 + 3.5, r);
            brazier(s * 8 + 0.5, z1 - 2.5, r);
        }
        clutter(second(), 7.5, mid(r) + 0.5, lair == Lair.CRYPTE ? 0 : -60, 1f, r, 1, 1);
        clutter(lair.prop("amas"), -7.5, mid(r) - 3.5, 30, 1.1f, r, 1, 1);
        chandelier(r, z0 + 13, 1.2f);
        chandelier(r, z1 - 13, 1.2f);
        details(r);
    }

    private BlockData parapet() {
        MultipleFacing d = (MultipleFacing) Blueprint.data(switch (lair) {
            case CARRIERE -> Material.DARK_OAK_FENCE;
            case CRYPTE -> Material.IRON_BARS;
            case FONDERIE -> Material.WAXED_COPPER_BARS;
            case CITADELLE -> Material.WAXED_OXIDIZED_COPPER_BARS;
        }).clone();
        d.setFace(BlockFace.NORTH, true);
        d.setFace(BlockFace.SOUTH, true);
        return d;
    }

    private void boss() {
        int r = BOSS;
        double c = mid(r);
        out.prop("sceau", 0.5, 0.02, c + 0.5, 0, 2.1f, r);
        for (int i = 0; i < 10; i++) {
            double a = Math.PI * 2 / 10 * i + Math.PI / 10;
            pillar(Math.sin(a) * 18.6 + 0.5, c + Math.cos(a) * 18.6 + 0.5, 1.45f, r);
        }
        for (int x = -22; x <= 22; x++) {
            for (int z = (int) c - 22; z <= c + 22; z++) {
                double d = Math.hypot(x, z - c);
                if (d > 16.6 && d < 20.8) {
                    for (int y = 13; y <= 14; y++) {
                        if (inside(r, x, y, z)) {
                            out.set(x, y, z, y == 13 ? trim(x, y, z) : wall(x, 1, z));
                        }
                    }
                }
            }
        }
        for (int i = 0; i < 10; i++) {
            double a = Math.PI * 2 / 10 * i;
            if (i != 0 && i != 5) {
                roundBay(r, c, a, 4, 11);
            }
        }
        for (int s = -1; s <= 1; s += 2) {
            // Les deux grandes pièces du lieu, de part et d'autre du fond
            double a = s * Math.toRadians(52);
            double px = Math.sin(a) * 18.4;
            double pz = c + Math.cos(a) * 18.4;
            out.prop(lair.prop("grand"), px + 0.5, 0, pz + 0.5, (float) (180 - Math.toDegrees(a)), 0.95f, r);
            out.solid((int) px - 1, 0, (int) pz - 1, (int) px + 1, 4, (int) pz + 1);
            blocked.add(new double[]{px, pz, 5});
            for (int t = -1; t <= 1; t += 2) {
                double b = Math.toRadians(90 + t * 36);
                brazier(Math.floor(s * Math.sin(b) * 14.5) + 0.5, Math.floor(c + Math.cos(b) * 14.5) + 0.5, r);
            }
        }
        details(r);
    }

    // ───────────────────────────── Salle du trône ─────────────────────────────

    /** Le trône au fond (+Z), la forge au milieu, l'armée d'armures sur les côtés, un tapis de l'entrée au trône. */
    private void throneRoom() {
        int r = BOSS;
        double c = mid(r);
        int zc = (int) c;
        for (int i = 0; i < 10; i++) {
            double a = Math.PI * 2 / 10 * i + Math.PI / 10;
            pillar(Math.sin(a) * 18.6 + 0.5, c + Math.cos(a) * 18.6 + 0.5, 1.45f, r);
        }
        for (int x = -22; x <= 22; x++) {
            for (int z = zc - 22; z <= c + 22; z++) {
                double d = Math.hypot(x, z - c);
                if (d > 16.6 && d < 20.8) {
                    for (int y = 13; y <= 14; y++) {
                        if (inside(r, x, y, z)) {
                            out.set(x, y, z, y == 13 ? trim(x, y, z) : wall(x, 1, z));
                        }
                    }
                }
            }
        }
        for (int i = 1; i < 10; i++) {
            if (i != 5) {
                roundBay(r, c, Math.PI * 2 / 10 * i, 4, 11);
            }
        }
        for (int z = zc - 21; z <= zc + 13; z++) {
            for (int x = -2; x <= 2; x++) {
                if (out.empty(x, 0, z)) {
                    out.set(x, 0, z, Math.abs(x) == 2 ? Material.YELLOW_CARPET : Material.GREEN_CARPET);
                }
            }
        }
        out.prop("portail", 0.5, 0, zc - 20.6, 0, 1f, r);
        out.solid(-1, 0, zc - 22, 1, 0, zc - 22);
        out.prop("forge_doom", 0.5, 0, c + 0.5, 180, 1.15f, r);
        out.solid(-1, 0, zc, 1, 1, zc);
        blocked.add(new double[]{0.5, c + 0.5, 4});
        out.prop("trone_doom", 0.5, 0, c + 16.2, 180, 1.35f, r);
        out.solid(-2, 0, zc + 14, 2, 0, zc + 18);
        out.solid(-2, 1, zc + 17, 2, 6, zc + 18);
        blocked.add(new double[]{0.5, c + 16.5, 6});
        out.prop("grand_citadelle", 0.5, 7.4, c + 20.6, 180, 1.05f, r);
        for (int s = -1; s <= 1; s += 2) {
            for (int i = 0; i < 3; i++) {
                double a = s * Math.toRadians(54 + i * 36);
                double px = 0.5 + Math.sin(a) * 20.4;
                double pz = c + 0.5 + Math.cos(a) * 20.4;
                out.prop(i == 1 ? "statue_citadelle" : "cage_citadelle", px, 0, pz, (float) (180 - Math.toDegrees(a)), 1.1f, r);
                out.solid((int) Math.floor(px), 0, (int) Math.floor(pz), (int) Math.floor(px), 3, (int) Math.floor(pz));
                blocked.add(new double[]{px, pz, 2});
            }
            for (int i = 0; i < 4; i++) {
                brazier(0.5 + s * 5, zc - 14.5 + i * 8.5 + (i > 1 ? 2 : 0), r);
            }
            out.prop("mural_citadelle", 0.5 + s * 9.6, 1.2, c + 19.4, (float) (180 + s * 26), 1.2f, r);
        }
        chandelier(r, c - 9, 1.5f);
        chandelier(r, c + 9, 1.5f);
        details(r);
    }

    // ───────────────────────────── Sceaux cachés ─────────────────────────────

    /** Des places à portée de main contre les murs de cette salle, loin des portes et des décors. */
    private void seals(int room) {
        int h = half(room);
        for (int tries = 0, found = 0; tries < 4000 && found < 6; tries++) {
            int x = random.nextInt(h * 2 + 1) - h;
            int z = Z[room][0] + 5 + random.nextInt(Z[room][1] - Z[room][0] - 9);
            int y = room == BRIDGES && Math.abs(x) >= 12 ? 4 : 0;
            if (!inside(room, x, y, z) || near(x + 0.5, z + 0.5, 0) || out.empty(x, y - 1, z)) {
                continue;
            }
            for (BlockFace f : new BlockFace[]{BlockFace.WEST, BlockFace.EAST, BlockFace.NORTH, BlockFace.SOUTH}) {
                boolean good = true;
                for (int dy = 0; dy <= 3 && good; dy++) {
                    BlockData wall = out.get(x + f.getModX(), y + dy, z + f.getModZ());
                    good = out.empty(x, y + dy, z) && (dy == 0 || wall != null && wall.getMaterial().isOccluding());
                }
                double fx = x + 0.5 + f.getModX() * 0.36;
                double fz = z + 0.5 + f.getModZ() * 0.36;
                if (good && out.seals.stream().noneMatch(o -> (int) o[4] == room && Math.hypot(o[0] - fx, o[2] - fz) < 6)) {
                    float yaw = switch (f) {
                        case WEST -> -90;
                        case EAST -> 90;
                        case NORTH -> 0;
                        default -> 180;
                    };
                    out.seals.add(new double[]{fx, y + 1.9, fz, yaw, room});
                    found++;
                    break;
                }
            }
        }
    }

    // ───────────────────────────── Musée ─────────────────────────────

    static final int GALLERY_STEP = 5;

    /** Combien de fond pour {@code n} vitrines (deux rangées). */
    static int galleryLength(int n) {
        return 10 + (n + 1) / 2 * GALLERY_STEP + 8;
    }

    private void gallery(int n) {
        int end = galleryLength(n);
        int w = 9;
        for (int z = -1; z <= end + 1; z++) {
            for (int x = -w - 1; x <= w + 1; x++) {
                int ax = Math.abs(x);
                int roof = 7 + (int) Math.round(4 * vault(ax / 9.5));
                boolean side = ax == w + 1;
                boolean front = z == -1 || z == end + 1;
                boolean arch = Math.floorMod(z, GALLERY_STEP) == 0;
                for (int y = -1; y <= roof + 1; y++) {
                    if (y == -1) {
                        out.set(x, y, z, ax <= 1 ? Material.POLISHED_BLACKSTONE : ax == 2 ? Material.GILDED_BLACKSTONE : (Math.floorDiv(x, 2) + Math.floorDiv(z, 2) & 1) == 0 ? Material.POLISHED_DIORITE : Material.SMOOTH_QUARTZ);
                    } else if (side || front) {
                        out.set(x, y, z, y == 0 ? Material.POLISHED_BLACKSTONE : y == 1 ? Material.GILDED_BLACKSTONE : arch && side ? Material.QUARTZ_PILLAR : y == 7 ? Material.CHISELED_QUARTZ_BLOCK : Material.SMOOTH_QUARTZ);
                    } else if (y > roof) {
                        out.set(x, y, z, arch ? Material.QUARTZ_BRICKS : ax <= 2 ? Material.LIGHT_BLUE_STAINED_GLASS : ax == 3 ? Material.GILDED_BLACKSTONE : Material.QUARTZ_BRICKS);
                        if (!arch && ax <= 2) {
                            out.set(x, y + 1, z, Material.SEA_LANTERN);
                        }
                    } else if (arch && y >= roof - (ax >= 7 ? 2 : 0) && ax >= 3) {
                        out.set(x, y, z, y == roof ? Material.QUARTZ_BRICKS : Material.QUARTZ_PILLAR);
                    }
                }
                if (ax == w && !front && arch) {
                    for (int y = 0; y < 6; y++) {
                        out.set(x, y, z, y == 0 ? Material.CHISELED_QUARTZ_BLOCK : Material.QUARTZ_PILLAR);
                    }
                }
            }
        }
        for (int z = 0; z <= end - 6; z++) {
            for (int x = -1; x <= 1; x++) {
                out.set(x, 0, z, Material.RED_CARPET);
            }
        }
        out.prop("portail", 0.5, 0, 1.2, 0, 1f, 0);
        out.solid(-1, 0, 0, 1, 0, 0);
        for (int i = 0; i < n; i++) {
            double[] at = galleryAt(i);
            out.prop("vitrine", at[0], 0, at[1], 0, 1f, 0);
            out.solid((int) Math.floor(at[0]), 0, (int) Math.floor(at[1]), (int) Math.floor(at[0]), 1, (int) Math.floor(at[1]));
        }
        // Au fond, l'Arpenteur et sa faux, sous une baie
        out.prop("statue_crypte", 0.5 - 4.5, 0, end - 3.5, 180, 1.2f, 0);
        out.prop("statue_carriere", 0.5 + 4.5, 0, end - 3.5, 180, 1.2f, 0);
        out.prop("sceau", 0.5, 0.02, end - 4, 0, 0.55f, 0);
        for (int s = -1; s <= 1; s += 2) {
            out.solid(s * 4, 0, end - 4, s * 4 + (s > 0 ? 1 : 0), 3, end - 4);
            for (int z = 3; z < end - 6; z += 10) {
                out.prop("lustre_crypte", 0.5, 12, z + 4.5, 0, 0.8f, 0);
            }
        }
        for (int z = 1; z <= end; z += 4) {
            for (int x = -8; x <= 8; x += 4) {
                light(x, 2, z, 15);
                light(x, 6, z, 14);
            }
        }
        out.rooms.add(new Blueprint.Room(0, 0.5, end / 2.0, end / 2.0, 0, end, List.of()));
    }

    /** Le milieu de la vitrine {@code i} : x, z. Les paires à gauche, les impaires à droite. */
    static double[] galleryAt(int i) {
        return new double[]{i % 2 == 0 ? -5.5 : 6.5, 7.5 + i / 2 * GALLERY_STEP};
    }

    private void treasure() {
        int r = TREASURE;
        int z = Z[r][0] + 8;
        for (int x = -3; x <= 3; x++) {
            for (int dz = -3; dz <= 3; dz++) {
                out.set(x, 0, z + dz, Math.abs(x) == 3 || Math.abs(dz) == 3 ? slab() : trim(x, 1, z + dz));
            }
        }
        out.prop("coffre", 0.5, 1, z + 0.5, 180, 1.25f, r);
        out.solid(-1, 1, z, 1, 1, z);
        light(0, 3, z, 15);
        out.prop("portail", 0.5, 0, Z[r][1] + 0.1, 180, 1f, r);
        for (int s = -1; s <= 1; s += 2) {
            clutter(lair.prop("amas"), 0.5 + s * 6, z + 4.5, s * 40, 0.9f, r, 0, 0);
            clutter(lair.prop("statue"), 0.5 + s * 6.4, z - 3.5, s * 90, 1f, r, 1, 1);
            out.prop(lair.prop("mural"), 0.5 + s * 8.4, 0.4, z + 0.5, s * 90, 1f, r);
            // Tas d'or au pied de l'estrade
            for (int i = 0; i < 7; i++) {
                int gx = s * (4 + random.nextInt(2));
                int gz = z - 3 + random.nextInt(8);
                if (out.empty(gx, 0, gz)) {
                    out.set(gx, 0, gz, random.nextInt(3) == 0 ? Material.GOLD_BLOCK : random.nextInt(2) == 0 ? Material.RAW_GOLD_BLOCK : Material.CUT_SANDSTONE_SLAB);
                }
            }
        }
    }

    /** Les petits détails du lieu : cristaux, toiles, bougies, chaînes, posés au hasard contre les murs. */
    private void details(int room) {
        int h = half(room);
        int n = room == BOSS ? 260 : 170;
        for (int i = 0; i < n; i++) {
            int x = random.nextInt(h * 2 + 1) - h;
            int z = Z[room][0] + random.nextInt(Z[room][1] - Z[room][0] + 1);
            int y = random.nextInt(4) == 0 ? 0 : 2 + random.nextInt(top(room) - 4);
            if (!inside(room, x, y, z) || !out.empty(x, y, z) || near(x + 0.5, z + 0.5, 0)) {
                continue;
            }
            BlockFace wall = null;
            for (BlockFace f : new BlockFace[]{BlockFace.WEST, BlockFace.EAST, BlockFace.NORTH, BlockFace.SOUTH}) {
                BlockData d = out.get(x + f.getModX(), y, z + f.getModZ());
                if (d != null && d.getMaterial().isOccluding()) {
                    wall = f;
                    break;
                }
            }
            boolean roof = !inside(room, x, y + 1, z) && !out.empty(x, y + 1, z);
            boolean ground = y == 0;
            if (wall == null && !roof) {
                continue;
            }
            switch (lair) {
                case CARRIERE -> {
                    Directional d = (Directional) Blueprint.data(random.nextInt(3) == 0 ? Material.LARGE_AMETHYST_BUD : Material.AMETHYST_CLUSTER).clone();
                    d.setFacing(ground ? BlockFace.UP : roof ? BlockFace.DOWN : wall.getOppositeFace());
                    out.set(x, y, z, d);
                }
                case CRYPTE -> {
                    if (roof || y > 6) {
                        out.set(x, y, z, roof && random.nextInt(3) == 0 ? Material.IRON_CHAIN : Material.COBWEB);
                    } else if (ground) {
                        org.bukkit.block.data.type.Candle c = (org.bukkit.block.data.type.Candle) Blueprint.data(random.nextBoolean() ? Material.CYAN_CANDLE : Material.WHITE_CANDLE).clone();
                        c.setCandles(1 + random.nextInt(4));
                        c.setLit(true);
                        out.set(x, y, z, c);
                    }
                }
                case FONDERIE -> {
                    if (roof) {
                        int len = 2 + random.nextInt(4);
                        for (int k = 0; k < len && inside(room, x, y - k, z) && out.empty(x, y - k, z) && y - k > 5; k++) {
                            out.set(x, y - k, z, Material.IRON_CHAIN);
                        }
                    } else if (!ground && random.nextInt(3) == 0) {
                        org.bukkit.block.data.type.CopperBulb b = (org.bukkit.block.data.type.CopperBulb) Blueprint.data(Material.WAXED_COPPER_BULB).clone();
                        b.setLit(true);
                        out.set(x + wall.getModX(), y, z + wall.getModZ(), b);
                    }
                }
                case CITADELLE -> {
                    if (roof) {
                        int len = 2 + random.nextInt(5);
                        for (int k = 0; k < len && inside(room, x, y - k, z) && out.empty(x, y - k, z) && y - k > 5; k++) {
                            out.set(x, y - k, z, Material.WAXED_OXIDIZED_COPPER_CHAIN);
                        }
                    } else if (ground) {
                        org.bukkit.block.data.type.Candle c = (org.bukkit.block.data.type.Candle) Blueprint.data(random.nextBoolean() ? Material.GREEN_CANDLE : Material.LIME_CANDLE).clone();
                        c.setCandles(1 + random.nextInt(4));
                        c.setLit(true);
                        out.set(x, y, z, c);
                    } else if (random.nextInt(4) == 0) {
                        org.bukkit.block.data.type.CopperBulb b = (org.bukkit.block.data.type.CopperBulb) Blueprint.data(Material.WAXED_OXIDIZED_COPPER_BULB).clone();
                        b.setLit(true);
                        out.set(x + wall.getModX(), y, z + wall.getModZ(), b);
                    }
                }
            }
        }
    }

    private boolean near(double x, double z, double margin) {
        for (double[] b : blocked) {
            if (Math.hypot(x - b[0], z - b[1]) < b[2] + margin) {
                return true;
            }
        }
        return Math.abs(x - 0.5) < 5 && only < 0 && (doorNear(z));
    }

    private static boolean doorNear(double z) {
        for (int[] r : Z) {
            if (Math.abs(z - r[0]) < 3 || Math.abs(z - r[1]) < 3) {
                return true;
            }
        }
        return false;
    }

    /** Les points au sol où une créature peut apparaître : loin des décors, avec trois blocs libres au-dessus. */
    private List<double[]> spots(int room) {
        List<double[]> list = new ArrayList<>();
        int h = half(room);
        for (int z = Z[room][0] + 2; z <= Z[room][1] - 2; z += 2) {
            for (int x = -h + 2; x <= h - 2; x += 2) {
                for (int y : room == BRIDGES ? new int[]{0, 4} : new int[]{0}) {
                    if (!inside(room, x, y, z) || near(x + 0.5, z + 0.5, 0.4)) {
                        continue;
                    }
                    BlockData below = out.get(x, y - 1, z);
                    if (below == null || !below.getMaterial().isOccluding() || !out.empty(x, y, z) || !out.empty(x, y + 1, z) || !out.empty(x, y + 2, z)
                            || !out.empty(x + 1, y, z) || !out.empty(x - 1, y, z) || !out.empty(x, y, z + 1) || !out.empty(x, y, z - 1)) {
                        continue;
                    }
                    list.add(new double[]{x + 0.5, y, z + 0.5});
                }
            }
        }
        return list;
    }
}
