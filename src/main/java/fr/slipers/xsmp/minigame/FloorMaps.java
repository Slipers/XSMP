package fr.slipers.xsmp.minigame;

import fr.slipers.xsmp.minigame.Canvas.Skin;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;

import static fr.slipers.xsmp.minigame.Canvas.data;
import static fr.slipers.xsmp.minigame.Canvas.dots;
import static fr.slipers.xsmp.minigame.Canvas.of;
import static org.bukkit.Material.*;

/** Les maps à sols qui se cassent : trois plateaux l'un sous l'autre au milieu d'un décor, centrés en x = 0, z = 0. */
final class FloorMaps {

    /** Demi-largeur des plateaux. */
    static final double R = 17;

    private FloorMaps() {
    }

    private interface Shape {
        boolean in(int x, int z);
    }

    private static void floor(Plan p, int y, Shape s, Skin top, Material under) {
        java.util.List<Plan.Cell> cells = new java.util.ArrayList<>();
        int m = (int) Math.ceil(R) + 1;
        for (int x = -m; x <= m; x++) {
            for (int z = -m; z <= m; z++) {
                if (s.in(x, z)) {
                    cells.add(new Plan.Cell(x, z, top.at(x, y, z), under == null ? null : data(under)));
                }
            }
        }
        p.floors.add(new Plan.Floor(y, cells));
    }

    /** Huit départs en rond sur le plateau du haut, tournés vers le milieu. */
    private static void starts(Plan p, int y, double r) {
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4 + Math.PI / 8;
            double x = Math.floor(Math.cos(a) * r) + 0.5;
            double z = Math.floor(Math.sin(a) * r) + 0.5;
            p.starts.add(Plan.Spot.toward(x, y, z, 0.5, 0.5));
        }
    }

    private static boolean round(int x, int z) {
        return x * x + z * z <= R * R + 4;
    }

    /** Un relief rempli juste assez pour qu'on n'en voie pas l'intérieur. */
    private static void terrain(Canvas c, int m, int[][] h, int deep, Skin s) {
        for (int x = -m; x <= m; x++) {
            for (int z = -m; z <= m; z++) {
                int y = h[x + m][z + m];
                if (y == Integer.MIN_VALUE) {
                    continue;
                }
                int low = y - deep;
                for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    int nx = x + m + d[0];
                    int nz = z + m + d[1];
                    int o = nx < 0 || nz < 0 || nx > 2 * m || nz > 2 * m ? Integer.MIN_VALUE : h[nx][nz];
                    low = Math.min(low, o == Integer.MIN_VALUE ? y - 24 : o - 1);
                }
                for (int k = Math.max(low, y - 70); k <= y; k++) {
                    c.set(x, k, z, s);
                }
            }
        }
    }

    private static int slope(int[][] h, int i, int j) {
        int max = 0;
        for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            int a = i + d[0];
            int b = j + d[1];
            if (a >= 0 && b >= 0 && a < h.length && b < h.length && h[a][b] != Integer.MIN_VALUE) {
                max = Math.max(max, Math.abs(h[a][b] - h[i][j]));
            }
        }
        return max;
    }

    // ───────────────────────────── Glacier ─────────────────────────────

    /** Un flocon à six branches. */
    private static boolean flake(int x, int z, double size) {
        double r = Math.hypot(x, z);
        double a = Math.atan2(z, x);
        double sector = a - Math.round(a / (Math.PI / 3)) * (Math.PI / 3);
        double u = r * Math.cos(sector);
        double v = Math.abs(r * Math.sin(sector));
        if (v < 0.75 && u < size) {
            return true;
        }
        for (double at : new double[]{0.28, 0.52, 0.76}) {
            double from = at * size;
            double len = size * (0.34 - at * 0.2);
            if (u >= from && v < len && Math.abs(v - (u - from) * 1.5) < 1.05) {
                return true;
            }
        }
        return false;
    }

    static Plan glacier(Canvas c) {
        Plan p = new Plan();
        Noise n = c.noise;
        int m = 86;
        int[][] h = new int[2 * m + 1][2 * m + 1];
        for (int x = -m; x <= m; x++) {
            for (int z = -m; z <= m; z++) {
                double r = Math.hypot(x, z);
                double a = Math.atan2(z, x);
                double wave = n.layers(Math.cos(a) * 2.2 + 9, Math.sin(a) * 2.2, 2);
                double r0 = 25 + 3.5 * wave;
                if (r > 80 + 8 * wave) {
                    h[x + m][z + m] = Integer.MIN_VALUE;
                    continue;
                }
                if (r < r0) {
                    h[x + m][z + m] = 72;
                    continue;
                }
                double t = (r - r0) / (19 + 7 * wave);
                double y = 72 + 40 * Math.pow(Noise.smooth(t), 0.75) + n.layers(x / 15.0, z / 15.0, 3) * 13 * Math.min(1, t * 1.6);
                if (r > 48) {
                    y -= Canvas.sq((r - 48) / 32) * 34;
                }
                y = y * 0.42 + Math.round(y / 7) * 7 * 0.58;
                h[x + m][z + m] = (int) Math.round(y);
            }
        }
        Skin rock = c.mix(7, ANDESITE, STONE, TUFF, STONE);
        Skin ice = (x, y, z) -> {
            double v = n.layers(x / 15.0, y / 4.0, z / 15.0, 2);
            if (v > 0.2) {
                return data(BLUE_ICE);
            }
            if (v < -0.36 && y < 96) {
                return rock.at(x, y, z);
            }
            return data(v < -0.24 ? SNOW_BLOCK : PACKED_ICE);
        };
        terrain(c, m, h, 4, ice);
        for (int x = -m; x <= m; x++) {
            for (int z = -m; z <= m; z++) {
                int y = h[x + m][z + m];
                double r = Math.hypot(x, z);
                if (y == Integer.MIN_VALUE || y == 72 && r < 30) {
                    continue;
                }
                if (slope(h, x + m, z + m) <= 3) {
                    c.set(x, y, z, SNOW_BLOCK);
                    c.set(x, y - 1, z, SNOW_BLOCK);
                    if (Noise.dot(x, y, z) < 0.45) {
                        c.set(x, y + 1, z, "snow[layers=" + (1 + (int) (3 * Math.abs(n.at(x / 5.0, z / 5.0)) + Noise.dot(z, y, x))) + "]");
                    }
                }
            }
        }
        // Le lac gelé, fendu de lumière
        for (int x = -30; x <= 30; x++) {
            for (int z = -30; z <= 30; z++) {
                if (h[x + m][z + m] != 72) {
                    continue;
                }
                double crack = Math.abs(n.layers(x / 9.0, z / 9.0, 2));
                double v = n.at(x / 6.0 + 40, z / 6.0);
                c.set(x, 71, z, crack < 0.045 ? SEA_LANTERN : BLUE_ICE);
                c.set(x, 72, z, crack < 0.045 ? LIGHT_BLUE_STAINED_GLASS : v > 0.2 ? SNOW_BLOCK : v < -0.25 ? BLUE_ICE : PACKED_ICE);
                if (v > 0.32) {
                    c.set(x, 73, z, "snow[layers=2]");
                }
            }
        }
        // De grandes pointes sortent du lac autour des plateaux, une lueur au cœur
        Skin tip = c.mix(3, PACKED_ICE, BLUE_ICE, PACKED_ICE);
        for (int i = 0; i < 9; i++) {
            double a = i * 2 * Math.PI / 9 + 0.35 + (Noise.dot(i, 3, 1) - 0.5) * 0.3;
            double r = 23.5 + Noise.dot(i, 1, 1) * 2;
            double x = Math.cos(a) * r;
            double z = Math.sin(a) * r;
            double top = 90 + Noise.dot(i, 2, 5) * 26;
            double lean = -2.5 + Noise.dot(i, 9, 2) * 7;
            double tx = Math.cos(a + 0.12) * (r + lean);
            double tz = Math.sin(a + 0.12) * (r + lean);
            c.beam(x, 70, z, tx, top, tz, 3.1, 0.35, tip);
            for (int y = 76; y < top - 6; y += 5) {
                double t = (y - 70) / (top - 70);
                double gx = x + (tx - x) * t;
                double gz = z + (tz - z) * t;
                double w = 3.1 - 2.75 * t;
                double b = a + Math.PI + (Noise.dot(i, y, 0) - 0.5) * 2;
                int lx = (int) Math.round(gx + Math.cos(b) * w);
                int lz = (int) Math.round(gz + Math.sin(b) * w);
                if (!c.empty(lx, y, lz)) {
                    c.set(lx, y, lz, SEA_LANTERN);
                }
            }
            c.beam(x + 3, 70, z + 1, x + 4.5, 70 + (top - 70) * 0.45, z + 2, 1.7, 0.3, tip);
            c.beam(x - 2, 70, z - 3, x - 3, 70 + (top - 70) * 0.32, z - 4.5, 1.5, 0.3, tip);
        }
        for (int i = 0; i < 20; i++) {
            double a = i * 2 * Math.PI / 20 + Noise.dot(i, 4, 4);
            double r = 36 + Noise.dot(i, 5, 4) * 24;
            int x = (int) (Math.cos(a) * r);
            int z = (int) (Math.sin(a) * r);
            int y = h[x + m][z + m];
            if (y == Integer.MIN_VALUE) {
                continue;
            }
            double len = 12 + Noise.dot(i, 6, 4) * 20;
            c.beam(x, y - 3, z, x + (Noise.dot(i, 7, 7) - 0.6) * 8 * Math.cos(a), y + len, z + (Noise.dot(i, 8, 7) - 0.6) * 8 * Math.sin(a), 2.8, 0.3, tip);
        }
        // Des sapins sur les replats
        for (int i = 0; i < 260; i++) {
            int x = c.random.nextInt(2 * m - 12) - m + 6;
            int z = c.random.nextInt(2 * m - 12) - m + 6;
            int y = h[x + m][z + m];
            if (y < 90 || slope(h, x + m, z + m) > 2 || Math.hypot(x, z) < 31) {
                continue;
            }
            boolean room = true;
            for (int a = -3; a <= 3 && room; a++) {
                for (int b = -3; b <= 3 && room; b++) {
                    room = c.type(x + a, y + 4, z + b) == AIR;
                }
            }
            if (room) {
                c.pine(x, y + 1, z, 7 + c.random.nextInt(8), true);
            }
        }
        // L'aurore : deux rubans de verre au-dessus du cirque
        Material[][] ribbon = {{LIME_STAINED_GLASS, CYAN_STAINED_GLASS, LIGHT_BLUE_STAINED_GLASS, PURPLE_STAINED_GLASS}, {CYAN_STAINED_GLASS, LIGHT_BLUE_STAINED_GLASS, MAGENTA_STAINED_GLASS, PURPLE_STAINED_GLASS}};
        for (int k = 0; k < 2; k++) {
            for (double s = 0; s <= 1; s += 0.0022) {
                double x = -78 + 156 * s;
                double z = (k == 0 ? -30 : 26) + 17 * Math.sin(s * 8 + k * 2) + 7 * Math.sin(s * 19 + k);
                double y = 142 + k * 7 + 5 * Math.sin(s * 6 + k);
                double tall = (9 + 5 * Math.sin(s * 13 + k)) * Math.min(1, Math.min(s, 1 - s) * 6);
                for (int i = 0; i < tall; i++) {
                    int ax = (int) Math.round(x);
                    int ay = (int) Math.round(y) + i;
                    int az = (int) Math.round(z);
                    c.set(ax, ay, az, ribbon[k][Math.min(3, (int) (i / tall * 4))]);
                    if (i % 4 == 1 && ax % 3 == 0) {
                        c.light(ax, ay, az + 1, 15);
                    }
                }
            }
        }
        glowWall(c, 76, 122, 7, 30, 13);
        for (int[] y : new int[][]{{104, 15}, {96, 15}, {88, 15}, {78, 13}}) {
            for (int x = -24; x <= 24; x += 8) {
                for (int z = -24; z <= 24; z += 8) {
                    c.light(x, y[0], z, y[1]);
                }
            }
        }
        for (int i = 0; i < 40; i++) {
            double a = i * Math.PI / 20;
            for (int r = 34; r <= 70; r += 12) {
                int x = (int) (Math.cos(a) * r);
                int z = (int) (Math.sin(a) * r);
                if (h[x + m][z + m] != Integer.MIN_VALUE) {
                    c.light(x, h[x + m][z + m] + 4, z, 11);
                }
            }
        }
        BlockData snow = data(SNOW_BLOCK);
        floor(p, 100, FloorMaps::round, (x, y, z) -> flake(x, z, 16) ? data(SEA_LANTERN) : x * x + z * z > 252 ? data(LIGHT_BLUE_WOOL) : snow, null);
        floor(p, 92, FloorMaps::round, (x, y, z) -> {
            double r = Math.hypot(x, z) % 6;
            return r > 5 ? data(SEA_LANTERN) : r > 4 ? data(LIGHT_BLUE_WOOL) : snow;
        }, null);
        floor(p, 84, FloorMaps::round, (x, y, z) -> {
            double a = Math.atan2(z, x) * 4 / Math.PI + Math.hypot(x, z) * 0.16;
            double f = a - Math.floor(a);
            return f < 0.16 ? data(SEA_LANTERN) : f < 0.34 ? data(CYAN_WOOL) : snow;
        }, null);
        starts(p, 101, 12);
        p.low = 78;
        p.view = new Plan.Spot(0.5, 116, 19.5, 180, 42);
        return p;
    }

    /** Des lueurs invisibles le long des parois, tout autour du vide. */
    private static void glowWall(Canvas c, int from, int to, int every, double far, int level) {
        for (int y = from; y <= to; y += every) {
            for (int i = 0; i < 14; i++) {
                double a = i * Math.PI / 7 + y * 0.3;
                for (double r = 19; r < far + 14; r += 1) {
                    int x = (int) Math.round(Math.cos(a) * r);
                    int z = (int) Math.round(Math.sin(a) * r);
                    if (!c.empty(x, y, z)) {
                        c.light((int) Math.round(Math.cos(a) * (r - 2)), y, (int) Math.round(Math.sin(a) * (r - 2)), level);
                        break;
                    }
                }
            }
        }
    }

    /** Un rideau de lave ou d'eau bien droit, collé à la bosse la plus avancée de la paroi, de {@code from} à {@code to}. */
    private static void curtain(Canvas c, double a, double wide, int from, int to, BlockData flow, Skin back) {
        double near = 60;
        for (int y = to; y <= from; y++) {
            for (double r = 17.5; r < 48; r += 0.5) {
                if (!c.empty((int) Math.round(Math.cos(a) * r), y, (int) Math.round(Math.sin(a) * r)) && c.type((int) Math.round(Math.cos(a) * r), y, (int) Math.round(Math.sin(a) * r)) != flow.getMaterial()) {
                    near = Math.min(near, r);
                    break;
                }
            }
        }
        for (double b = -wide; b <= wide; b += 0.25) {
            for (double r = near; r < near + 9; r += 0.5) {
                int x = (int) Math.round(Math.cos(a) * r - Math.sin(a) * b);
                int z = (int) Math.round(Math.sin(a) * r + Math.cos(a) * b);
                for (int y = to; y <= from; y++) {
                    if (r < near + 1) {
                        c.set(x, y, z, flow);
                    } else if (c.empty(x, y, z)) {
                        c.set(x, y, z, back);
                    }
                }
            }
        }
    }

    // ───────────────────────────── Volcan ─────────────────────────────

    /** Écart entre les deux plus proches centres d'un pavage irrégulier : petit sur les fêlures. */
    static double cracks(double x, double z, double size, int salt) {
        int cx = (int) Math.floor(x / size);
        int cz = (int) Math.floor(z / size);
        double a = 1e9;
        double b = 1e9;
        for (int i = cx - 2; i <= cx + 2; i++) {
            for (int j = cz - 2; j <= cz + 2; j++) {
                double px = (i + 0.15 + 0.7 * Noise.dot(i, salt, j)) * size;
                double pz = (j + 0.15 + 0.7 * Noise.dot(j, salt + 1, i)) * size;
                double d = Math.hypot(px - x, pz - z);
                if (d < a) {
                    b = a;
                    a = d;
                } else if (d < b) {
                    b = d;
                }
            }
        }
        return b - a;
    }

    static Plan volcano(Canvas c) {
        Plan p = new Plan();
        Noise n = c.noise;
        Skin stone = (x, y, z) -> {
            double vein = Math.abs(n.layers(x / 11.0, y / 13.0, z / 11.0, 2));
            double v = n.layers(x / 7.0 + 50, y / 4.0, z / 7.0, 2);
            if (vein < 0.022) {
                return data(y < 104 ? MAGMA_BLOCK : NETHERRACK);
            }
            return data(v > 0.26 ? BLACKSTONE : v < -0.2 ? TUFF : v < -0.08 ? BASALT : SMOOTH_BASALT);
        };
        int top = 152;
        for (int y = 62; y <= top; y++) {
            double t = (y - 70) / (double) (top - 70);
            double in = 31 - 5 * Math.clamp(t, 0, 1) - 11 * Math.pow(Math.max(0, t), 2.2);
            double out = 84 - 62 * Math.pow(Math.max(0, t), 0.72);
            int w = (int) Math.ceil(out + 6);
            for (int x = -w; x <= w; x++) {
                for (int z = -w; z <= w; z++) {
                    double r = Math.hypot(x, z);
                    double wave = n.layers(x / 12.0, y / 9.0, z / 12.0, 2);
                    double a = in + 5 * wave;
                    double b = Math.max(a + 5, out + 6 * wave);
                    boolean skin = r >= a && r <= a + 4.5 || r <= b && r >= b - 3.5;
                    if (skin && r <= b) {
                        c.set(x, y, z, stone);
                    }
                }
            }
        }
        // Le lac de lave et ses croûtes
        for (int x = -36; x <= 36; x++) {
            for (int z = -36; z <= 36; z++) {
                double r = Math.hypot(x, z);
                if (r > 36) {
                    continue;
                }
                double v = n.layers(x / 7.0, z / 7.0, 2);
                double k = cracks(x, z, 5, 3);
                c.set(x, 68, z, BLACKSTONE);
                if (c.empty(x, 70, z)) {
                    boolean crust = v > 0.12 && k > 1.1;
                    c.set(x, 69, z, crust ? BLACKSTONE : LAVA);
                    c.set(x, 70, z, crust ? k > 2 ? BLACKSTONE : MAGMA_BLOCK : LAVA);
                }
            }
        }
        // Des orgues de basalte montent du lac, sur les bords
        for (int i = 0; i < 150; i++) {
            double a = c.random.nextDouble() * Math.PI * 2;
            double r = 21.5 + c.random.nextDouble() * 9;
            double wave = n.layers(Math.cos(a) * 2.4, Math.sin(a) * 2.4 + 7, 2);
            int x = (int) Math.round(Math.cos(a) * r);
            int z = (int) Math.round(Math.sin(a) * r);
            int tall = (int) (72 + (r - 20) * 2.2 + 26 * Math.max(0, wave + 0.12) + c.random.nextInt(4));
            for (int dx = 0; dx <= 1; dx++) {
                for (int dz = 0; dz <= 1; dz++) {
                    for (int y = 68; y <= tall - (dx & dz); y++) {
                        c.set(x + dx, y, z + dz, y == tall - (dx & dz) ? SMOOTH_BASALT : BASALT);
                    }
                }
            }
        }
        // Les coulées, dans des rigoles du mur
        for (int i = 0; i < 6; i++) {
            double a = i * Math.PI / 3 + 0.4 + (Noise.dot(i, 1, 8) - 0.5) * 0.4;
            int from = 104 + (int) (Noise.dot(i, 2, 8) * 26);
            curtain(c, a, 0.8 + Noise.dot(i, 3, 8) * 1.4, from, 71, data(LAVA), dots(MAGMA_BLOCK, SMOOTH_BASALT, BLACKSTONE, SMOOTH_BASALT));
        }
        // De grosses chaînes tiennent les plateaux
        Skin link = dots(POLISHED_BLACKSTONE_BRICKS, POLISHED_BLACKSTONE, GILDED_BLACKSTONE, POLISHED_BLACKSTONE_BRICKS);
        for (int f = 0; f < 3; f++) {
            for (int i = 0; i < 4; i++) {
                double a = i * Math.PI / 2 + f * 0.52 + 0.3;
                int y = 100 - 8 * f;
                double x0 = Math.cos(a) * 19.6;
                double z0 = Math.sin(a) * 19.6;
                double x1 = Math.cos(a) * 31;
                double z1 = Math.sin(a) * 31;
                for (double t = 0; t <= 1; t += 0.02) {
                    double x = x0 + (x1 - x0) * t;
                    double z = z0 + (z1 - z0) * t;
                    double yy = y + 11 * t * t;
                    boolean flat = Math.floorMod((int) (t * 14), 4) < 2;
                    c.beam(x, yy, z, x, yy + (flat ? 0 : 0.9), z, flat ? 0.95 : 0.45, flat ? 0.95 : 0.45, link);
                }
                c.blob(x0, y, z0, 1.3, 1.3, 1.3, 0, link);
                c.set((int) Math.round(x0), y - 2, (int) Math.round(z0), "lantern[hanging=true]");
            }
        }
        // Des braises qui pendent en haut du cratère
        for (int i = 0; i < 60; i++) {
            double a = c.random.nextDouble() * Math.PI * 2;
            double r = 15 + c.random.nextDouble() * 13;
            int x = (int) (Math.cos(a) * r);
            int z = (int) (Math.sin(a) * r);
            for (int y = 112; y < 146; y++) {
                if (!c.empty(x, y, z)) {
                    if (c.empty(x, y - 1, z)) {
                        int len = 1 + c.random.nextInt(5);
                        for (int k = 1; k <= len; k++) {
                            c.set(x, y - k, z, k == len && i % 3 == 0 ? data(SHROOMLIGHT) : data(BASALT));
                        }
                    }
                    break;
                }
            }
        }
        glowWall(c, 74, 142, 6, 30, 14);
        for (int y : new int[]{74, 82, 90, 98, 106, 116, 128}) {
            int lv = y > 110 ? 9 : 13;
            for (int i = 0; i < 12; i++) {
                c.light((int) (Math.cos(i * Math.PI / 6) * 21), y, (int) (Math.sin(i * Math.PI / 6) * 21), lv);
            }
            c.light(0, y, 0, lv);
        }
        Material[][] crust = {{BLACK_TERRACOTTA, GRAY_TERRACOTTA, BROWN_TERRACOTTA}, {BROWN_TERRACOTTA, RED_TERRACOTTA, BLACK_TERRACOTTA}, {RED_NETHER_BRICKS, NETHER_BRICKS, BLACK_TERRACOTTA}};
        for (int f = 0; f < 3; f++) {
            Skin s = c.mix(4, crust[f]);
            int salt = 20 + f * 5;
            floor(p, 100 - 8 * f, FloorMaps::round, (x, y, z) -> {
                double k = cracks(x, z, 6.2, salt);
                return k < 0.75 ? data(SHROOMLIGHT) : k < 1.5 ? data(ORANGE_TERRACOTTA) : s.at(x, y, z);
            }, null);
        }
        starts(p, 101, 12);
        p.low = 77;
        p.view = new Plan.Spot(0.5, 115, 17.5, 180, 45);
        return p;
    }

    // ───────────────────────────── Temple ─────────────────────────────

    private static boolean cut(int x, int z) {
        return Math.abs(x) <= 16 && Math.abs(z) <= 16 && Math.abs(x) + Math.abs(z) <= 25;
    }

    /** Un soleil gravé : anneaux et rayons. */
    private static BlockData sun(int x, int z, Material base, Material alt, Material line, Material core) {
        double r = Math.hypot(x, z);
        double a = Math.atan2(z, x);
        if (r < 2.6) {
            return data(core);
        }
        if (r < 4.2 || r > 8.4 && r < 9.5 || r > 14.6 && r < 15.5) {
            return data(line);
        }
        if (r > 4.2 && r < 8.4) {
            double t = Math.abs((a / (Math.PI / 4) % 1 + 1) % 1 - 0.5) * 2;
            return data(t > (r - 4.2) / 4.6 ? core : base);
        }
        if (r > 9.5 && r < 14.6) {
            return data(Math.floorMod((int) Math.floor(a / (Math.PI / 12)), 2) == 0 ? alt : base);
        }
        return data(Math.floorMod(x + z, 2) == 0 ? base : alt);
    }

    static Plan temple(Canvas c) {
        Plan p = new Plan();
        Noise n = c.noise;
        int m = 82;
        int ground = 112;
        Skin wall = (x, y, z) -> {
            double v = n.layers(x / 6.0, y / 3.2, z / 6.0, 2);
            double k = Noise.dot(x, y, z);
            if (v > 0.26) {
                return data(k < 0.5 ? MOSS_BLOCK : MOSSY_COBBLESTONE);
            }
            return data(v < -0.25 ? ANDESITE : v < -0.05 ? k < 0.3 ? COBBLESTONE : STONE : k < 0.2 ? MOSSY_COBBLESTONE : STONE);
        };
        // Le sol de la jungle, percé d'un gouffre
        for (int x = -m; x <= m; x++) {
            for (int z = -m; z <= m; z++) {
                double r = Math.hypot(x, z);
                double a = Math.atan2(z, x);
                double end = 76 + 9 * n.layers(Math.cos(a) * 2, Math.sin(a) * 2, 2);
                if (r > end) {
                    continue;
                }
                int h = ground + (int) Math.round(n.layers(x / 17.0, z / 17.0, 3) * 7 * Math.clamp((r - 30) / 14, 0, 1));
                boolean plaza = Math.abs(x) < 26 && z < -28 && z > -84;
                if (plaza) {
                    h = ground;
                }
                double in = 1 - r / end;
                for (int y = 70; y <= h; y++) {
                    double hole = 26.5 + 4.2 * n.layers(x / 9.0, y / 8.0, z / 9.0, 2) + (y > 107 ? (y - 107) * 0.25 : 0);
                    boolean shell = r >= hole && r < hole + 4.5 || y > h - 4 || r > end - 3 && y > h - 26 * in - 14;
                    if (r >= hole && shell) {
                        c.set(x, y, z, y == h && r > 28 ? data(GRASS_BLOCK) : y > h - 3 && r > hole + 1.5 ? data(DIRT) : wall.at(x, y, z));
                    }
                }
            }
        }
        // L'eau au fond, éclairée d'en dessous
        for (int x = -32; x <= 32; x++) {
            for (int z = -32; z <= 32; z++) {
                if (Math.hypot(x, z) > 32) {
                    continue;
                }
                double v = n.layers(x / 6.0, z / 6.0, 2);
                c.set(x, 70, z, STONE);
                c.set(x, 71, z, v > 0.25 ? PRISMARINE : v < -0.24 ? SEA_LANTERN : SAND);
                for (int y = 72; y <= 76; y++) {
                    if (c.empty(x, y, z)) {
                        c.set(x, y, z, WATER);
                    }
                }
                if (c.type(x, 72, z) == WATER && c.type(x, 71, z) == SAND && Noise.dot(x, 3, z) < 0.3) {
                    c.set(x, 72, z, SEAGRASS);
                }
                if (c.type(x, 76, z) == WATER && v > 0.1 && Noise.dot(x, 9, z) < 0.12) {
                    c.set(x, 77, z, LILY_PAD);
                }
            }
        }
        // Verdure accrochée aux parois
        for (int i = 0; i < 620; i++) {
            double a = c.random.nextDouble() * Math.PI * 2;
            int y = 80 + c.random.nextInt(31);
            for (double r = 20; r < 36; r += 0.5) {
                int x = (int) Math.round(Math.cos(a) * r);
                int z = (int) Math.round(Math.sin(a) * r);
                if (!c.empty(x, y, z)) {
                    int bx = (int) Math.round(Math.cos(a) * (r - 1));
                    int bz = (int) Math.round(Math.sin(a) * (r - 1));
                    if (i % 3 == 0) {
                        c.leaves(bx, y, bz, 1.7, 1.2, AZALEA_LEAVES, FLOWERING_AZALEA_LEAVES, JUNGLE_LEAVES);
                    }
                    int len = 2 + c.random.nextInt(9);
                    for (int k = 1; k <= len; k++) {
                        if (c.get(bx, y - k, bz) != null) {
                            break;
                        }
                        c.set(bx, y - k, bz, (k == len ? "cave_vines[age=25,berries=" : "cave_vines_plant[berries=") + (c.random.nextInt(4) == 0) + "]");
                    }
                    break;
                }
            }
        }
        // Trois cascades
        for (int i = 0; i < 3; i++) {
            double a = 0.6 + i * 1.45;
            for (double k = -1.6; k <= 1.6; k += 0.25) {
                for (double r = 24; r < 42; r += 0.5) {
                    int x = (int) Math.round(Math.cos(a) * r - Math.sin(a) * k);
                    int z = (int) Math.round(Math.sin(a) * r + Math.cos(a) * k);
                    if (!c.empty(x, ground - 2, z) || r > 32) {
                        for (int y = ground + 5; y > ground - 1; y--) {
                            c.set(x, y, z, (BlockData) null);
                        }
                        c.set(x, ground - 1, z, WATER);
                        c.set(x, ground - 2, z, STONE);
                    }
                }
            }
            curtain(c, a, 1.6, ground - 1, 77, data("water[level=8]"), wall);
        }
        // Le tour du gouffre : dalles moussues, colonnes brisées et braseros
        Skin brick = c.mix(4, STONE_BRICKS, MOSSY_STONE_BRICKS, CRACKED_STONE_BRICKS, MOSSY_STONE_BRICKS);
        for (int x = -37; x <= 37; x++) {
            for (int z = -37; z <= 37; z++) {
                double r = Math.hypot(x, z);
                if (r > 29 && r < 35.5 && c.type(x, ground, z) == GRASS_BLOCK && Noise.dot(x, 4, z) < 0.86) {
                    c.set(x, ground, z, brick);
                }
            }
        }
        for (int i = 0; i < 12; i++) {
            double a = i * Math.PI / 6 + 0.26;
            int x = (int) Math.round(Math.cos(a) * 32.5);
            int z = (int) Math.round(Math.sin(a) * 32.5);
            if (c.type(x, ground - 1, z) == WATER || c.type(x + 1, ground - 1, z + 1) == WATER) {
                continue;
            }
            int tall = i % 3 == 0 ? 11 : 4 + (int) (Noise.dot(i, 5, 5) * 5);
            c.fill(x - 1, ground + 1, z - 1, x + 1, ground + 1, z + 1, brick);
            for (int y = ground + 2; y <= ground + tall; y++) {
                c.set(x, y, z, y % 4 == 0 ? of(CHISELED_STONE_BRICKS) : brick);
                if (tall == 11) {
                    c.set(x + 1, y, z, brick);
                    c.set(x, y, z + 1, brick);
                    c.set(x + 1, y, z + 1, brick);
                }
            }
            if (tall == 11) {
                c.fill(x - 1, ground + 12, z - 1, x + 2, ground + 12, z + 2, brick);
                c.fill(x, ground + 13, z, x + 1, ground + 13, z + 1, NETHERRACK);
                c.fill(x, ground + 14, z, x + 1, ground + 14, z + 1, FIRE);
            } else if (i % 3 == 1) {
                c.set(x, ground + tall + 1, z, "campfire[lit=true]");
            }
        }
        pyramid(c, 0, ground, -58, brick);
        // La jungle
        for (int i = 0; i < 420; i++) {
            int x = c.random.nextInt(2 * m) - m;
            int z = c.random.nextInt(2 * m) - m;
            double r = Math.hypot(x, z);
            int y = c.top(x, z, 126);
            if (r < 38 || Math.abs(x) < 29 && z < -30 || c.type(x, y, z) != GRASS_BLOCK) {
                continue;
            }
            boolean room = true;
            for (int a = -4; a <= 4 && room; a += 2) {
                for (int b = -4; b <= 4 && room; b += 2) {
                    room = c.type(x + a, y + 6, z + b) == AIR;
                }
            }
            if (!room) {
                continue;
            }
            int h = 9 + c.random.nextInt(11);
            c.tree(x, y + 1, z, h, 3.2 + h * 0.14, JUNGLE_LOG, JUNGLE_LEAVES, JUNGLE_LEAVES, OAK_LEAVES);
            for (int k = 0; k < 9; k++) {
                int vx = x + c.random.nextInt(9) - 4;
                int vz = z + c.random.nextInt(9) - 4;
                for (int q = y + h + 5; q > y + 5; q--) {
                    if (c.type(vx, q, vz) == JUNGLE_LEAVES && c.get(vx, q - 1, vz) == null) {
                        int len = 2 + c.random.nextInt(6);
                        for (int e = 1; e <= len && c.get(vx, q - e, vz) == null; e++) {
                            c.set(vx, q - e, vz, e == len ? "cave_vines[age=25]" : "cave_vines_plant");
                        }
                        break;
                    }
                }
            }
        }
        for (int i = 0; i < 90; i++) {
            int x = c.random.nextInt(2 * m) - m;
            int z = c.random.nextInt(2 * m) - m;
            int y = c.top(x, z, 120);
            if (Math.hypot(x, z) > 36 && c.type(x, y, z) == GRASS_BLOCK) {
                c.leaves(x, y + 1, z, 2.1, 1.5, JUNGLE_LEAVES, OAK_LEAVES, AZALEA_LEAVES);
            }
        }
        c.meadow(-m, -m, m, m, 122, 0.8, FERN, BLUE_ORCHID, POPPY, FERN, ALLIUM);
        for (int y : new int[]{80, 91, 100, 109}) {
            for (int i = 0; i < 12; i++) {
                c.light((int) (Math.cos(i * Math.PI / 6) * 21), y, (int) (Math.sin(i * Math.PI / 6) * 21), 13);
            }
            c.light(0, y, 0, 13);
        }
        floor(p, 106, FloorMaps::cut, (x, y, z) -> sun(x, z, SMOOTH_SANDSTONE, CUT_SANDSTONE, ORANGE_TERRACOTTA, YELLOW_TERRACOTTA), TNT);
        floor(p, 97, FloorMaps::cut, (x, y, z) -> sun(x, z, CUT_RED_SANDSTONE, SMOOTH_RED_SANDSTONE, WHITE_TERRACOTTA, RED_TERRACOTTA), TNT);
        floor(p, 88, FloorMaps::cut, (x, y, z) -> sun(x, z, PRISMARINE_BRICKS, DARK_PRISMARINE, SMOOTH_SANDSTONE, CYAN_TERRACOTTA), TNT);
        starts(p, 107, 12);
        p.low = 80;
        p.view = new Plan.Spot(0.5, 120, 20.5, 180, 42);
        return p;
    }

    /** Une pyramide à degrés : escalier au milieu, chapelle au sommet, tournée vers +Z. */
    private static void pyramid(Canvas c, int cx, int y, int cz, Skin brick) {
        int levels = 7;
        for (int l = 0; l < levels; l++) {
            int w = 22 - l * 2;
            int y0 = y + 1 + l * 3;
            for (int x = -w; x <= w; x++) {
                for (int z = -w; z <= w; z++) {
                    boolean edge = Math.abs(x) >= w - 2 || Math.abs(z) >= w - 2;
                    for (int k = 0; k < 3; k++) {
                        if (edge) {
                            boolean trim = k == 2 && (Math.abs(x) == w || Math.abs(z) == w);
                            c.set(cx + x, y0 + k, cz + z, trim ? of(Math.floorMod(x + z, 4) == 0 ? CHISELED_STONE_BRICKS : STONE_BRICKS) : brick);
                        }
                    }
                }
            }
        }
        int peak = y + levels * 3;
        int w = 22 - levels * 2 + 2;
        c.fill(cx - w, peak, cz - w, cx + w, peak, cz + w, brick);
        // L'escalier
        BlockData step = data("mossy_stone_brick_stairs[facing=north]");
        BlockData step2 = data("stone_brick_stairs[facing=north]");
        for (int i = 0; i < levels * 3; i++) {
            int z = cz + 22 + 2 - i;
            for (int x = -3; x <= 3; x++) {
                c.set(cx + x, y + 1 + i, z, Noise.dot(x, i, 3) < 0.5 ? step : step2);
                for (int k = y + 1; k < y + 1 + i; k++) {
                    c.set(cx + x, k, z, brick);
                }
            }
            for (int s = -1; s <= 1; s += 2) {
                for (int k = y + 1; k <= y + 2 + i; k++) {
                    c.set(cx + s * 4, k, z, brick);
                }
                if (i % 6 == 2) {
                    c.set(cx + s * 4, y + 3 + i, z, CHISELED_STONE_BRICKS);
                    c.set(cx + s * 4, y + 4 + i, z, "lantern");
                }
            }
        }
        // La chapelle
        int f = peak + 1;
        for (int x = -5; x <= 5; x++) {
            for (int z = -5; z <= 5; z++) {
                boolean edge = Math.abs(x) == 5 || Math.abs(z) == 5;
                for (int k = 0; k < 6; k++) {
                    boolean door = z == 5 && Math.abs(x) <= 1 && k < 4;
                    if (edge && !door) {
                        c.set(cx + x, f + k, cz + z, k == 4 && Math.abs(x) != 5 && Math.abs(z) == 5 && Math.floorMod(x, 2) == 0 ? of(GOLD_BLOCK) : brick);
                    }
                }
                c.set(cx + x, f + 6, cz + z, brick);
            }
        }
        for (int l = 0; l < 3; l++) {
            c.fill(cx - 6 + l * 2, f + 7 + l, cz - 6 + l * 2, cx + 6 - l * 2, f + 7 + l, cz + 6 - l * 2, brick);
        }
        c.fill(cx - 1, f + 10, cz - 1, cx + 1, f + 11, cz + 1, GOLD_BLOCK);
        c.set(cx, f + 12, cz, "end_rod");
        c.fill(cx, f, cz - 1, cx, f + 1, cz - 1, GOLD_BLOCK);
        c.set(cx, f + 2, cz - 1, "soul_lantern");
        c.light(cx, f + 2, cz + 2, 14);
        for (int s = -1; s <= 1; s += 2) {
            c.set(cx + s * 5, f, cz + 7, NETHERRACK);
            c.set(cx + s * 5, f + 1, cz + 7, FIRE);
        }
    }

    // ───────────────────────────── Station ─────────────────────────────

    private static double hex(double x, double z) {
        x = Math.abs(x);
        z = Math.abs(z);
        return Math.max(z, x * 0.866 + z * 0.5);
    }

    /** Une dalle d'un sol à carreaux hexagonaux : vrai sur les joints. */
    private static boolean joint(double x, double z, double size) {
        double best = 1e9;
        double second = 1e9;
        double w = size * 1.7320508;
        int j0 = (int) Math.round(z / (size * 1.5));
        for (int j = j0 - 2; j <= j0 + 2; j++) {
            double off = (j & 1) == 0 ? 0 : w / 2;
            int i0 = (int) Math.round((x - off) / w);
            for (int i = i0 - 1; i <= i0 + 1; i++) {
                double d = Math.hypot(x - i * w - off, z - j * size * 1.5);
                if (d < best) {
                    second = best;
                    best = d;
                } else if (d < second) {
                    second = d;
                }
            }
        }
        return second - best < 0.9;
    }

    static Plan station(Canvas c) {
        Plan p = new Plan();
        Noise n = c.noise;
        // Deux grands anneaux inclinés, en segments éclairés
        for (int k = 0; k < 2; k++) {
            double r = k == 0 ? 28 : 36;
            double tilt = k == 0 ? 0.42 : -0.5;
            double turn = k == 0 ? 0.3 : 1.7;
            for (double a = 0; a < Math.PI * 2; a += 0.012) {
                double u = r * Math.cos(a);
                double v = r * Math.sin(a);
                double y = 112 + v * Math.sin(tilt);
                double q = v * Math.cos(tilt);
                double x = u * Math.cos(turn) - q * Math.sin(turn);
                double z = u * Math.sin(turn) + q * Math.cos(turn);
                double part = a / (Math.PI / 9) % 1;
                Skin s = part < 0.13 ? of(k == 0 ? SEA_LANTERN : PEARLESCENT_FROGLIGHT) : part < 0.2 || part > 0.93 ? of(GRAY_CONCRETE) : part > 0.5 && part < 0.6 ? of(LIGHT_GRAY_CONCRETE) : of(SMOOTH_QUARTZ);
                c.blob(x, y, z, 1.75, 1.75, 1.75, 0, s);
            }
        }
        // Le réacteur sous les plateaux, et ses trois bras
        c.blob(0, 86, 0, 5.4, 5.4, 5.4, 0, dots(PEARLESCENT_FROGLIGHT, SEA_LANTERN, PEARLESCENT_FROGLIGHT));
        for (int i = 0; i < 6; i++) {
            double a = i * Math.PI / 3;
            for (double t = -1.35; t <= 1.35; t += 0.05) {
                double r = 7.4 * Math.cos(t);
                c.beam(Math.cos(a) * r, 86 + 7.4 * Math.sin(t), Math.sin(a) * r, Math.cos(a) * r, 86 + 7.4 * Math.sin(t), Math.sin(a) * r, 0.75, 0.75, of(i % 2 == 0 ? POLISHED_DEEPSLATE : WAXED_COPPER_BLOCK));
            }
            c.beam(Math.cos(a) * 7, 86, Math.sin(a) * 7, Math.cos(a) * 24, 90 + (i % 2) * 5, Math.sin(a) * 24, 1.1, 0.7, of(i % 2 == 0 ? LIGHT_GRAY_CONCRETE : GRAY_CONCRETE));
            // Six pylônes lumineux autour des plateaux
            double px = Math.cos(a) * 24;
            double pz = Math.sin(a) * 24;
            int x = (int) Math.round(px);
            int z = (int) Math.round(pz);
            for (int y = 88; y <= 127; y++) {
                boolean lamp = y % 8 == 3 || y % 8 == 4;
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        boolean corner = dx != 0 && dz != 0;
                        if (!corner) {
                            c.set(x + dx, y, z + dz, lamp && (dx != 0 || dz != 0) ? i % 2 == 0 ? SEA_LANTERN : PEARLESCENT_FROGLIGHT : y % 8 == 0 ? GRAY_CONCRETE : WHITE_CONCRETE);
                        }
                    }
                }
            }
            c.set(x, 128, z, SMOOTH_QUARTZ);
            c.set(x, 129, z, "end_rod");
            c.set(x, 130, z, "end_rod");
        }
        // Les panneaux solaires
        for (int s = -1; s <= 1; s += 2) {
            c.beam(s * 37, 112, 0, s * 47, 112, 0, 1.4, 1.4, of(LIGHT_GRAY_CONCRETE));
            for (int x = 46; x <= 92; x++) {
                for (int z = -13; z <= 13; z++) {
                    if (Math.abs(z) < 2) {
                        c.set(s * x, 112, z, Math.floorMod(x, 9) == 1 ? SEA_LANTERN : LIGHT_GRAY_CONCRETE);
                        continue;
                    }
                    int y = 112 + (int) Math.round((Math.abs(z) - 2) * 0.32);
                    boolean frame = x == 46 || x == 92 || Math.abs(z) == 13 || Math.floorMod(x - 46, 11) == 0;
                    boolean grid = Math.floorMod(x, 3) == 0 || Math.floorMod(z, 4) == 0;
                    c.set(s * x, y, z, frame ? SMOOTH_QUARTZ : grid ? BLUE_CONCRETE : LAPIS_BLOCK);
                }
            }
            for (int x = 50; x < 92; x += 9) {
                c.light(s * x, 118, 8, 13);
                c.light(s * x, 118, -8, 13);
            }
        }
        // Le trou noir : un disque de feu qui tourne autour du vide
        for (int x = -46; x <= 46; x++) {
            for (int z = -46; z <= 46; z++) {
                double r = Math.hypot(x, z);
                if (r > 46) {
                    continue;
                }
                double y = 58 + 3.5 * Math.cos(Math.atan2(z, x) * 2 + 0.6) * Math.min(1, r / 40);
                if (r < 11) {
                    double k = Math.sqrt(121 - r * r);
                    for (int i = (int) -k; i <= k; i++) {
                        if (Math.abs(i) > k - 2.2) {
                            c.set(x, 58 + i, z, BLACK_CONCRETE);
                        }
                    }
                    continue;
                }
                if (r < 13.5) {
                    continue;
                }
                double arm = Math.sin(Math.atan2(z, x) * 3 + Math.log(r) * 7.5) + n.at(x / 5.0, z / 5.0) * 0.9;
                double fade = (r - 13.5) / 32;
                if (arm < -0.35 + fade * 0.9) {
                    continue;
                }
                double heat = 1 - fade + arm * 0.18;
                c.set(x, (int) Math.round(y), z, heat > 1.0 ? OCHRE_FROGLIGHT : heat > 0.82 ? SHROOMLIGHT : heat > 0.6 ? ORANGE_CONCRETE : heat > 0.42 ? MAGENTA_CONCRETE : heat > 0.25 ? PURPLE_CONCRETE : PURPLE_STAINED_GLASS);
                if (Math.floorMod(x, 6) == 0 && Math.floorMod(z, 6) == 0) {
                    c.light(x, (int) Math.round(y) + 2, z, 13);
                }
            }
        }
        // Une planète et sa lune, éclairées d'un côté
        planet(c, -78, 158, -92, 27, BLUE_CONCRETE, LIGHT_BLUE_CONCRETE, GREEN_CONCRETE, LIME_CONCRETE, WHITE_CONCRETE);
        planet(c, -38, 178, -112, 7, LIGHT_GRAY_CONCRETE, WHITE_CONCRETE, GRAY_CONCRETE, LIGHT_GRAY_CONCRETE, WHITE_CONCRETE);
        // Des astéroïdes
        for (int i = 0; i < 26; i++) {
            double a = i * 2.399;
            double r = 58 + Noise.dot(i, 1, 1) * 58;
            double x = Math.cos(a) * r;
            double z = Math.sin(a) * r;
            double y = 84 + Noise.dot(i, 2, 1) * 62;
            if (Math.abs(z) < 22 && Math.abs(x) > 34 && y < 126 && y > 100) {
                continue;
            }
            double s = 2 + Noise.dot(i, 3, 1) * 4;
            c.blob(x, y, z, s * 1.2, s, s, 0.55, c.mix(3, TUFF, DEEPSLATE, COBBLED_DEEPSLATE, i % 3 == 0 ? AMETHYST_BLOCK : DEEPSLATE));
            for (int q = 0; q < 6; q++) {
                double b = q * Math.PI / 3;
                c.light((int) Math.round(x + Math.cos(b) * (s * 1.2 + 2)), (int) Math.round(y + s * 0.5), (int) Math.round(z + Math.sin(b) * (s * 1.2 + 2)), 13);
            }
            c.light((int) x, (int) (y + s + 3), (int) z, 14);
        }
        for (int y : new int[]{92, 100, 106, 115, 124}) {
            for (int i = 0; i < 12; i++) {
                c.light((int) (Math.cos(i * Math.PI / 6 + 0.26) * 21), y, (int) (Math.sin(i * Math.PI / 6 + 0.26) * 21), 14);
            }
            c.light(0, y, 0, 13);
        }
        Shape hexa = (x, z) -> hex(x, z) <= 16.6;
        Material[][] look = {{WHITE_CONCRETE, SEA_LANTERN, LIGHT_BLUE_CONCRETE, CYAN_CONCRETE}, {LIGHT_GRAY_CONCRETE, PEARLESCENT_FROGLIGHT, MAGENTA_CONCRETE, PURPLE_CONCRETE}, {GRAY_CONCRETE, OCHRE_FROGLIGHT, ORANGE_CONCRETE, BROWN_CONCRETE}};
        for (int f = 0; f < 3; f++) {
            Material[] k = look[f];
            floor(p, 120 - 9 * f, hexa, (x, y, z) -> {
                double d = hex(x, z);
                if (d > 15.6 || Math.abs(d - 6) < 0.55) {
                    return data(k[2]);
                }
                return joint(x, z, 3.6) ? data(k[1]) : data(d < 5.4 ? k[3] : k[0]);
            }, TNT);
        }
        starts(p, 121, 12);
        p.low = 94;
        p.view = new Plan.Spot(0.5, 136, 22.5, 180, 42);
        return p;
    }

    private static void planet(Canvas c, int cx, int cy, int cz, double r, Material sea, Material shore, Material land, Material plain, Material snow) {
        Noise n = c.noise;
        for (int x = (int) -r - 1; x <= r + 1; x++) {
            for (int y = (int) -r - 1; y <= r + 1; y++) {
                for (int z = (int) -r - 1; z <= r + 1; z++) {
                    double d = Math.sqrt(x * x + y * y + z * z);
                    if (d > r || d < r - 1.8) {
                        continue;
                    }
                    double v = n.layers(x / (r * 0.45) + 3, y / (r * 0.45), z / (r * 0.45), 3);
                    double pole = Math.abs(y) / r + v * 0.25;
                    c.set(cx + x, cy + y, cz + z, pole > 0.86 ? snow : v > 0.14 ? land : v > 0.03 ? plain : v > -0.03 ? shore : sea);
                }
            }
        }
        // Le soleil l'éclaire d'un seul côté
        for (int i = 0; i < 220; i++) {
            double t = Math.acos(1 - 2 * (i + 0.5) / 220);
            double a = i * 2.39996;
            double x = Math.sin(t) * Math.cos(a);
            double y = Math.cos(t);
            double z = Math.sin(t) * Math.sin(a);
            double lit = x * 0.72 + y * 0.42 + z * 0.55;
            if (lit > -0.15) {
                c.light((int) Math.round(cx + x * (r + 1.6)), (int) Math.round(cy + y * (r + 1.6)), (int) Math.round(cz + z * (r + 1.6)), Math.clamp((int) (8 + lit * 12), 1, 15));
            }
        }
    }
}
