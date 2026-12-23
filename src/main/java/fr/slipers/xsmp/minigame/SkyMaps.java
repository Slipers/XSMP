package fr.slipers.xsmp.minigame;

import fr.slipers.xsmp.minigame.Canvas.Skin;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;

import java.util.function.DoubleUnaryOperator;

import static fr.slipers.xsmp.minigame.Canvas.data;
import static fr.slipers.xsmp.minigame.Canvas.dots;
import static fr.slipers.xsmp.minigame.Canvas.of;
import static org.bukkit.Material.*;

/** Les maps de la course en élytres, tout en longueur le long de X : le canyon et l'archipel. */
final class SkyMaps {

    /** De −LONG à LONG. */
    private static final int LONG = 600;

    private SkyMaps() {
    }

    /** Pose les anneaux le long d'une ligne : un tous les {@code every} blocs, orientés dans le sens de la course. */
    private static void rings(Plan p, double from, double to, double every, double r, DoubleUnaryOperator y, DoubleUnaryOperator z) {
        int n = (int) Math.round((to - from) / every);
        for (int i = 0; i <= n; i++) {
            double x = from + (to - from) * i / n;
            double dx = 2;
            double dy = y.applyAsDouble(x + 1) - y.applyAsDouble(x - 1);
            double dz = z.applyAsDouble(x + 1) - z.applyAsDouble(x - 1);
            double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
            p.rings.add(new Plan.Ring(x, y.applyAsDouble(x), z.applyAsDouble(x), dx / len, dy / len, dz / len, r));
        }
    }

    /** Une courbe douce qui passe par ces hauteurs, régulièrement espacées. */
    private static DoubleUnaryOperator curve(double from, double to, double... v) {
        return x -> {
            double t = Math.clamp((x - from) / (to - from), 0, 1) * (v.length - 1);
            int i = Math.min(v.length - 2, (int) t);
            double f = t - i;
            double a = v[Math.max(0, i - 1)];
            double b = v[i];
            double c = v[i + 1];
            double d = v[Math.min(v.length - 1, i + 2)];
            return b + 0.5 * f * (c - a + f * (2 * a - 5 * b + 4 * c - d + f * (3 * (b - c) + d - a)));
        };
    }

    /** Le passage des joueurs : rien ne doit dépasser à moins de {@code r} blocs de la ligne. */
    private static void open(Canvas c, double from, double to, double r, DoubleUnaryOperator y, DoubleUnaryOperator z) {
        for (double x = from; x <= to; x += 1) {
            double cy = y.applyAsDouble(x);
            double cz = z.applyAsDouble(x);
            for (int a = (int) -r; a <= r; a++) {
                for (int b = (int) -r; b <= r; b++) {
                    if (a * a + b * b <= r * r) {
                        int by = (int) Math.floor(cy) + a;
                        int bz = (int) Math.floor(cz) + b;
                        if (c.get((int) x, by, bz) != null) {
                            c.set((int) x, by, bz, (BlockData) null);
                        }
                    }
                }
            }
        }
    }

    private static void line(Plan p, double x, double y, double z) {
        for (int i = 0; i < 8; i++) {
            p.starts.add(new Plan.Spot(x - i / 4 * 2.2, y, z + (i % 4 - 1.5) * 2.2, -90, 0));
        }
    }

    // ───────────────────────────── Canyon ─────────────────────────────

    private static final Material[] STRATA = {TERRACOTTA, TERRACOTTA, ORANGE_TERRACOTTA, TERRACOTTA, YELLOW_TERRACOTTA, YELLOW_TERRACOTTA, TERRACOTTA, WHITE_TERRACOTTA, LIGHT_GRAY_TERRACOTTA, TERRACOTTA, ORANGE_TERRACOTTA, ORANGE_TERRACOTTA, RED_TERRACOTTA, TERRACOTTA, BROWN_TERRACOTTA, TERRACOTTA, ORANGE_TERRACOTTA, YELLOW_TERRACOTTA, WHITE_TERRACOTTA, TERRACOTTA, RED_TERRACOTTA, RED_TERRACOTTA, ORANGE_TERRACOTTA, TERRACOTTA};

    static Plan canyon(Canvas c) {
        Plan p = new Plan();
        Noise n = c.noise;
        DoubleUnaryOperator mid = x -> 44 * Math.sin(x / 118.0) + 20 * Math.sin(x / 47.0 + 1.3) * Math.clamp((560 - Math.abs(x)) / 120, 0, 1);
        DoubleUnaryOperator wide = x -> 17 + 5 * Math.sin(x / 71.0 + 2) + 4 * Math.sin(x / 29.0) + Noise.smooth((x - 470) / 70) * 16;
        Skin rock = (x, y, z) -> {
            int k = y + (int) Math.round(n.layers(x / 55.0, z / 55.0, 2) * 3);
            return data(STRATA[Math.floorMod(k, STRATA.length)]);
        };
        int far = 92;
        int x0 = -LONG - 60;
        int x1 = LONG + 70;
        int w = x1 - x0 + 1;
        int span = 2 * (far + 70) + 1;
        int[][] h = new int[w][span];
        int base = far + 70;
        for (int i = 0; i < w; i++) {
            int x = x0 + i;
            double zc = mid.applyAsDouble(x);
            double half = wide.applyAsDouble(x);
            for (int j = 0; j < span; j++) {
                int z = j - base;
                double d = Math.abs(z - zc);
                if (d > far + 6 * n.at(x / 20.0, z / 20.0)) {
                    h[i][j] = Integer.MIN_VALUE;
                    continue;
                }
                double u = d - half + 5.5 * n.layers(x / 17.0, z / 17.0, 3);
                // Le fond du canyon est fermé des deux côtés
                double end = Math.max(-LONG - 22 - x, x - (LONG + 4)) * 1.4;
                u = Math.max(u, end);
                double y;
                double plate = 127 + 9 * n.layers(x / 38.0, z / 38.0, 2);
                if (u < 0) {
                    y = 64 + Math.min(3, Math.max(0, d - 6 - 2 * n.at(x / 9.0, z / 9.0)) * 0.35) + n.at(x / 6.0, z / 6.0) * 0.8;
                } else if (u < 3.2) {
                    y = 67 + u * 4.6;
                } else if (u < 8.5) {
                    y = 82 + (u - 3.2) * 0.3;
                } else if (u < 11.5) {
                    y = 84 + (u - 8.5) * 7;
                } else if (u < 17.5) {
                    y = 105 + (u - 11.5) * 0.35;
                } else if (u < 20.5) {
                    y = 107 + (u - 17.5) * (plate - 107) / 3;
                } else {
                    double butte = n.layers(x / 27.0 + 90, z / 27.0, 2);
                    y = plate + (butte > 0.2 ? Math.min(22, (butte - 0.2) * 260) : 0) * Noise.smooth((u - 24) / 6);
                }
                h[i][j] = (int) Math.round(y);
            }
        }
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < span; j++) {
                int y = h[i][j];
                if (y == Integer.MIN_VALUE) {
                    continue;
                }
                int x = x0 + i;
                int z = j - base;
                int low = y - 3;
                for (int k = 0; k < 4; k++) {
                    int a = i + (k == 0 ? 1 : k == 1 ? -1 : 0);
                    int b = j + (k == 2 ? 1 : k == 3 ? -1 : 0);
                    int o = a < 0 || b < 0 || a >= w || b >= span ? Integer.MIN_VALUE : h[a][b];
                    low = Math.min(low, o == Integer.MIN_VALUE ? y - 22 : o - 1);
                }
                boolean flat = y - low <= 5;
                for (int k = low; k <= y; k++) {
                    c.set(x, k, z, k > y - 1 && flat && y > 80 ? of(RED_SAND) : k > y - 2 && flat && y > 80 ? of(RED_SANDSTONE) : rock);
                }
                if (y <= 69) {
                    double d = Math.abs(z - mid.applyAsDouble(x)) + 2.2 * n.at(x / 9.0, z / 9.0);
                    if (d < 7.5) {
                        for (int k = 60; k <= 64; k++) {
                            c.set(x, k, z, k < 61 ? n.at(x / 5.0, z / 5.0) > 0.1 ? CLAY : SAND : WATER);
                        }
                        c.set(x, 65, z, (BlockData) null);
                        c.set(x, 66, z, (BlockData) null);
                    } else {
                        c.set(x, y, z, d < 9.5 ? data(SAND) : n.at(x / 7.0, z / 7.0) > -0.1 ? data(GRASS_BLOCK) : data(RED_SAND));
                    }
                } else if (flat && y > 80) {
                    double v = Noise.dot(x, 3, z);
                    if (v < 0.004) {
                        int t = 2 + (int) (Noise.dot(z, 3, x) * 3);
                        for (int k = 1; k <= t; k++) {
                            c.set(x, y + k, z, CACTUS);
                        }
                    } else if (v < 0.022) {
                        c.set(x, y + 1, z, DEAD_BUSH);
                    }
                }
            }
        }
        c.meadow(x0, -base, x1, base, 72, 0.8, POPPY, ORANGE_TULIP, DANDELION);
        // Des acacias le long de la rivière
        for (int i = 0; i < 120; i++) {
            int x = -LONG + (int) (Noise.dot(i, 1, 4) * 2 * LONG);
            double side = i % 2 == 0 ? -1 : 1;
            int z = (int) (mid.applyAsDouble(x) + side * (10 + Noise.dot(i, 2, 4) * 5));
            int y = c.top(x, z, 74);
            while (y > 60 && c.type(x, y, z) != GRASS_BLOCK && !c.type(x, y, z).isOccluding()) {
                y--;
            }
            if (c.type(x, y, z) == GRASS_BLOCK) {
                int t = 4 + i % 3;
                for (int k = 1; k <= t; k++) {
                    c.set(x, y + k, z, ACACIA_LOG);
                }
                c.leaves(x, y + t + 1, z, 3.4, 1.2, ACACIA_LEAVES);
                c.leaves(x + side * -2, y + t - 0.5, z + 1, 2, 0.9, ACACIA_LEAVES);
            }
        }
        DoubleUnaryOperator fy = curve(-LONG + 40, LONG - 14, 132, 112, 92, 84, 96, 110, 92, 78, 76, 88, 104, 112, 96, 80, 78, 92, 108, 100, 86, 78, 82, 86);
        DoubleUnaryOperator fz = x -> mid.applyAsDouble(x) + 7 * Math.sin(x / 33.0) * Math.clamp((LONG - 60 - x) / 80, 0, 1);
        // De grandes arches d'un bord à l'autre
        double[] arches = {-478, -330, -214, -60, 92, 232, 372};
        for (int i = 0; i < arches.length; i++) {
            double ax = arches[i];
            double zc = mid.applyAsDouble(ax);
            double half = wide.applyAsDouble(ax) + 11;
            boolean above = i % 2 == 0;
            double foot = above ? 88 : 84;
            double peak = above ? fy.applyAsDouble(ax) + 15 : fy.applyAsDouble(ax) + 17;
            double lean = (Noise.dot(i, 5, 5) - 0.5) * 22;
            for (double t = 0; t <= 1; t += 0.012) {
                double y = foot + (peak - foot) * Math.pow(Math.sin(Math.PI * t), 0.62);
                double r = 5.6 - 2.2 * Math.sin(Math.PI * t);
                c.blob(ax + lean * (t - 0.5), y, zc - half + 2 * half * t, r, r * 0.85, r, 0.22, rock);
            }
        }
        // Des cheminées de fée plantées dans la rivière
        for (int i = 0; i < 16; i++) {
            double x = -520 + i * 62 + Noise.dot(i, 6, 1) * 16;
            double side = i % 2 == 0 ? 1 : -1;
            double z = mid.applyAsDouble(x) + side * (10 + Noise.dot(i, 7, 1) * 3);
            double top = 88 + Noise.dot(i, 8, 1) * 24;
            c.beam(x, 60, z, x + 2, top, z + side, 4.6, 1.7, rock);
            c.blob(x + 2, top + 1.5, z + side, 3.4, 2, 3.4, 0.3, of(BROWN_TERRACOTTA));
        }
        villages(c, mid, wide);
        bridge(c, -140, mid, wide, 107);
        bridge(c, 164, mid, wide, 106);
        bridge(c, 306, mid, wide, 107);
        // La plateforme de départ, en haut du premier mur
        double sz = mid.applyAsDouble(-LONG + 4);
        int sy = 139;
        Skin plank = dots(ACACIA_PLANKS, STRIPPED_ACACIA_WOOD, ACACIA_PLANKS);
        for (int x = -LONG - 18; x <= -LONG + 12; x++) {
            for (int z = (int) sz - 7; z <= sz + 7; z++) {
                c.set(x, sy, z, Math.abs(z - Math.floor(sz)) == 7 || x == -LONG + 12 ? of(STRIPPED_ACACIA_WOOD) : plank);
                for (int k = 1; k < 14; k++) {
                    c.set(x, sy + k, z, (BlockData) null);
                }
            }
        }
        for (int i = 0; i < 4; i++) {
            for (int e = -1; e <= 1; e += 2) {
                int x = -LONG - 16 + i * 8;
                int z = (int) Math.floor(sz) + e * 6;
                c.beam(x, sy - 1, z, x - (i == 3 ? 12 : 0), sy - 30, z, 0.6, 0.6, of(STRIPPED_ACACIA_LOG));
                for (int k = 1; k <= 7; k++) {
                    c.set(x, sy + k, z, STRIPPED_ACACIA_LOG);
                }
                c.set(x, sy + 4, z - e, "lantern");
                c.set(x, sy + 3, z - e, "acacia_fence");
            }
        }
        for (int x = -LONG - 18; x <= -LONG + 10; x++) {
            for (int z = -7; z <= 7; z++) {
                int bz = (int) Math.floor(sz) + z;
                c.set(x, sy + 8 - Math.abs(z) / 4, bz, Math.floorMod(x + LONG, 6) < 3 ? ORANGE_WOOL : WHITE_WOOL);
            }
        }
        c.fill(-LONG + 11, sy, (int) sz - 5, -LONG + 11, sy, (int) sz + 5, ORANGE_CONCRETE);
        // Là où le passage entame une paroi, la roche continue derrière
        for (int x = -LONG + 13; x < LONG - 10; x++) {
            for (int a = -10; a <= 10; a++) {
                for (int b = -10; b <= 10; b++) {
                    double r = Math.hypot(a, b);
                    int y = (int) Math.floor(fy.applyAsDouble(x)) + a;
                    int z = (int) Math.floor(fz.applyAsDouble(x)) + b;
                    if (r > 6 && r < 9.6 && y < h[x - x0][z + base] && c.empty(x, y, z)) {
                        c.set(x, y, z, rock);
                    }
                }
            }
        }
        temple(c, mid, rock);
        open(c, -LONG + 13, LONG + 2, 6.4, fy, fz);
        rings(p, -LONG + 46, LONG - 14, 42, 5.2, fy, fz);
        line(p, -LONG + 6, sy + 1, Math.floor(sz) + 0.5);
        p.low = 58;
        p.view = new Plan.Spot(-LONG + 30, 150, sz, -90, 12);
        return p;
    }

    /** Des maisons creusées dans les corniches, avec leurs lampes et leurs échelles. */
    private static void villages(Canvas c, DoubleUnaryOperator mid, DoubleUnaryOperator wide) {
        Skin wall = dots(SMOOTH_RED_SANDSTONE, CUT_RED_SANDSTONE, SMOOTH_SANDSTONE, SMOOTH_RED_SANDSTONE);
        for (int i = 0; i < 74; i++) {
            int zone = i % 4;
            int x = new int[]{-420, -270, 20, 420}[zone] + (int) ((Noise.dot(i, 1, 7) - 0.5) * 90);
            int side = Noise.dot(i, 2, 7) < 0.5 ? -1 : 1;
            int level = i % 3 == 0 ? 105 : 82;
            double zc = mid.applyAsDouble(x);
            int z = (int) Math.round(zc + side * (wide.applyAsDouble(x) + (level == 82 ? 3 : 11)));
            int found = 0;
            for (int k = 0; k < 16 && found == 0; k++) {
                int y = c.top(x, z + side * k, level + 16);
                if (y >= level - 1 && y <= level + 4) {
                    found = y;
                    z += side * (k + 2);
                }
            }
            if (found == 0) {
                continue;
            }
            int w = 2 + i % 2;
            int tall = 4 + (int) (Noise.dot(i, 3, 7) * 5);
            c.fill(x - w, found, z, x + w, found + tall, z + side * 5, wall);
            for (int k = -w; k <= w; k++) {
                c.set(x + k, found + tall + 1, z, k % 2 == 0 ? data(CUT_RED_SANDSTONE) : null);
                if (k == -w + 1 || k == w - 1) {
                    c.set(x + k, found + tall - 1, z - side, "oak_trapdoor[half=top,open=false]");
                }
            }
            c.set(x, found + 1, z, BLACK_CONCRETE);
            c.set(x, found + 2, z, BLACK_CONCRETE);
            if (tall > 5) {
                c.set(x - 1, found + tall - 2, z, i % 3 == 0 ? SHROOMLIGHT : BLACK_CONCRETE);
                c.set(x + 1, found + tall - 2, z, SHROOMLIGHT);
            }
            c.set(x + 1, found + 3, z - side, "wall_torch[facing=" + (side > 0 ? "north" : "south") + "]");
        }
    }

    /** Un pont de cordes en travers du canyon. */
    private static void bridge(Canvas c, int x, DoubleUnaryOperator mid, DoubleUnaryOperator wide, int y) {
        double zc = mid.applyAsDouble(x);
        double half = wide.applyAsDouble(x) + 13;
        for (double z = zc - half; z <= zc + half; z++) {
            double t = (z - zc) / half;
            int by = (int) Math.round(y - 6 * (1 - t * t));
            for (int a = -1; a <= 1; a++) {
                if (Noise.dot(x + a, 1, (int) z) < 0.93) {
                    c.set(x + a, by, (int) z, "spruce_slab[type=top]");
                }
            }
            for (int e = -2; e <= 2; e += 4) {
                c.set(x + e, by + 1, (int) z, "spruce_fence");
                if (Math.floorMod((int) z, 6) == 0) {
                    c.set(x + e, by + 2, (int) z, "lantern");
                }
            }
        }
    }

    /** Le temple taillé dans la falaise : on finit en entrant par sa grande porte. */
    private static void temple(Canvas c, DoubleUnaryOperator mid, Skin rock) {
        int zc = (int) Math.round(mid.applyAsDouble(LONG));
        int x = LONG;
        int floor = 68;
        Skin s = dots(SMOOTH_RED_SANDSTONE, SMOOTH_RED_SANDSTONE, CUT_RED_SANDSTONE);
        Skin s2 = dots(SMOOTH_SANDSTONE, CUT_SANDSTONE, SMOOTH_SANDSTONE);
        // La falaise derrière, bien droite
        c.fill(x, floor - 6, zc - 38, x + 6, 134, zc + 38, rock);
        // Le parvis
        c.fill(x - 26, floor - 5, zc - 26, x - 1, floor, zc + 26, (a, y, z) -> y < floor ? rock.at(a, y, z) : Math.floorMod(a + z, 6) == 0 ? data(ORANGE_TERRACOTTA) : s2.at(a, y, z));
        for (int k = 0; k < 4; k++) {
            c.fill(x - 27 - k, floor - 6, zc - 22, x - 27 - k, floor - 1 - k, zc + 22, s);
        }
        // Façade : socle, colonnes, étage, fronton
        c.fill(x - 3, floor + 1, zc - 27, x - 1, floor + 3, zc + 27, s2);
        for (int i = -4; i <= 4; i++) {
            if (i == 0 || Math.abs(i) == 1) {
                continue;
            }
            int z = zc + i * 6;
            for (int y = floor + 1; y <= floor + 30; y++) {
                boolean cap = y < floor + 4 || y > floor + 27;
                c.disk(x - 4, z, 0, cap ? 2.3 : 1.7, y, y, y == floor + 4 || y == floor + 27 ? of(GOLD_BLOCK) : s);
            }
        }
        c.fill(x - 7, floor + 31, zc - 28, x, floor + 33, zc + 28, s2);
        c.fill(x - 8, floor + 34, zc - 29, x, floor + 34, zc + 29, CUT_SANDSTONE);
        for (int z = -28; z <= 28; z += 4) {
            c.fill(x - 8, floor + 32, zc + z, x - 8, floor + 32, zc + z + 1, ORANGE_TERRACOTTA);
        }
        for (int i = -2; i <= 2; i++) {
            if (i == 0) {
                continue;
            }
            int z = zc + i * 9;
            c.fill(x - 3, floor + 35, z - 3, x - 1, floor + 50, z + 3, s);
            c.fill(x - 4, floor + 36, z - 1, x - 2, floor + 45, z + 1, BLACK_CONCRETE);
            c.set(x - 3, floor + 37, z, SHROOMLIGHT);
            c.fill(x - 5, floor + 35, z - 3, x - 5, floor + 50, z - 3, s2);
            c.fill(x - 5, floor + 35, z + 3, x - 5, floor + 50, z + 3, s2);
        }
        c.disk(x - 4, zc, 0, 6, floor + 35, floor + 49, s2);
        c.disk(x - 4, zc, 5, 6.5, floor + 50, floor + 51, of(CUT_RED_SANDSTONE));
        for (int k = 0; k < 6; k++) {
            c.disk(x - 4, zc, 0, 5.5 - k, floor + 50 + k, floor + 50 + k, of(k % 2 == 0 ? ORANGE_TERRACOTTA : SMOOTH_SANDSTONE));
        }
        c.fill(x - 4, floor + 56, zc, x - 4, floor + 58, zc, GOLD_BLOCK);
        c.fill(x - 6, floor + 51, zc - 27, x, floor + 52, zc - 7, s2);
        c.fill(x - 6, floor + 51, zc + 7, x, floor + 52, zc + 27, s2);
        // La grande porte et la salle derrière
        for (int a = x - 8; a <= x + 46; a++) {
            boolean hall = a > x + 3;
            int half = hall ? 17 : 8;
            int tall = hall ? 34 : 27;
            for (int z = -half - 2; z <= half + 2; z++) {
                for (int y = floor - 1; y <= floor + tall + 2; y++) {
                    double arch = Math.abs(z) / (double) half;
                    double roof = floor + tall - (arch > 0.55 ? Math.pow((arch - 0.55) / 0.45, 2) * 8 : 0);
                    boolean in = Math.abs(z) <= half && y > floor && y <= roof;
                    if (in) {
                        c.set(a, y, zc + z, (BlockData) null);
                    } else if (a > x + 1 || Math.abs(z) > half || y > roof || y <= floor) {
                        c.set(a, y, zc + z, y == floor ? of(Math.abs(z) < 2 ? GOLD_BLOCK : Math.floorMod(a + z, 4) == 0 ? CUT_SANDSTONE : SMOOTH_SANDSTONE) : Math.abs(z) == half + 1 && y % 6 == 0 ? of(ORANGE_TERRACOTTA) : s);
                    }
                }
            }
        }
        c.fill(x + 47, floor - 1, zc - 19, x + 48, floor + 36, zc + 19, s);
        c.disk(0, 0, 0, 0, 0, 0, of(AIR));
        for (int y = 4; y <= 26; y++) {
            for (int z = -11; z <= 11; z++) {
                double r = Math.hypot(z, y - 15);
                if (r < 11.4) {
                    double t = Math.atan2(y - 15, z) * 8 / Math.PI;
                    c.set(x + 46, floor + y, zc + z, r < 4 ? OCHRE_FROGLIGHT : r < 5.4 ? GOLD_BLOCK : r > 10 ? GOLD_BLOCK : Math.floorMod((int) Math.floor(t), 2) == 0 ? OCHRE_FROGLIGHT : ORANGE_TERRACOTTA);
                }
            }
        }
        for (int i = 0; i < 4; i++) {
            for (int e = -1; e <= 1; e += 2) {
                int a = x + 9 + i * 10;
                for (int y = floor + 1; y < floor + 28; y++) {
                    c.disk(a, zc + e * 13, 0, y < floor + 3 || y > floor + 25 ? 2 : 1.4, y, y, y == floor + 3 || y == floor + 25 ? of(GOLD_BLOCK) : s2);
                }
                c.set(a, floor + 8, zc + e * 11, SHROOMLIGHT);
                c.light(a + 4, floor + 6, zc + e * 7, 14);
                c.light(a + 4, floor + 18, zc + e * 7, 13);
            }
        }
        for (int e = -1; e <= 1; e += 2) {
            for (int i = 0; i < 2; i++) {
                int a = x - 12 - i * 9;
                c.fill(a - 1, floor + 1, zc + e * 14 - 1, a + 1, floor + 3, zc + e * 14 + 1, s);
                c.set(a, floor + 4, zc + e * 14, NETHERRACK);
                c.set(a, floor + 5, zc + e * 14, FIRE);
            }
        }
    }

    // ───────────────────────────── Archipel ─────────────────────────────

    private static final int SEA = 62;

    static Plan archipelago(Canvas c) {
        Plan p = new Plan();
        Noise n = c.noise;
        DoubleUnaryOperator fz = x -> 52 * Math.sin(x / 128.0 + 0.4) + 20 * Math.sin(x / 53.0);
        DoubleUnaryOperator fy = curve(-LONG + 40, LONG - 20, 128, 104, 86, 78, 84, 98, 90, 76, 74, 84, 102, 116, 100, 82, 74, 76, 90, 104, 92, 80, 76, 80);
        // La mer, plus claire près des îles
        for (int x = -LONG - 150; x <= LONG + 150; x++) {
            for (int z = -190; z <= 190; z++) {
                double v = n.layers(x / 34.0, z / 34.0, 3);
                double reef = n.layers(x / 13.0 + 60, z / 13.0, 2);
                int bed = 57 + (int) Math.round(v * 5);
                bed = Math.min(60, bed);
                c.set(x, bed, z, reef > 0.34 && bed > 56 ? reef > 0.44 ? BRAIN_CORAL_BLOCK : HORN_CORAL_BLOCK : reef < -0.3 ? PRISMARINE : SAND);
                for (int y = bed + 1; y <= SEA; y++) {
                    c.set(x, y, z, WATER);
                }
                if (reef > 0.4 && Noise.dot(x, 2, z) < 0.05) {
                    c.set(x, bed, z, SEA_LANTERN);
                }
            }
        }
        Skin rock = c.mix(6, STONE, ANDESITE, TUFF, STONE, MOSSY_COBBLESTONE);
        // Des îles des deux côtés du passage
        double[][] isles = {{-470, 40, 26, 30}, {-420, -46, 32, 44}, {-352, 58, 24, 26}, {-292, -40, 28, 52}, {-226, 44, 34, 38}, {-150, -52, 26, 30}, {-96, 46, 30, 58}, {-20, -48, 36, 40}, {48, 48, 26, 28}, {112, -44, 30, 60}, {178, 50, 34, 34}, {250, -50, 28, 46}, {316, 46, 30, 30}, {384, -46, 34, 50}, {448, 52, 26, 30}, {-540, -70, 24, 20}, {-60, 120, 34, 34}, {200, -130, 38, 40}, {-300, 130, 30, 30}, {340, 140, 36, 44}, {-180, -140, 36, 38}, {60, -150, 28, 26}, {470, -130, 32, 34}};
        for (int i = 0; i < isles.length; i++) {
            double[] s = isles[i];
            land(c, s[0], fz.applyAsDouble(s[0]) + s[1], s[2], s[3], rock, i);
        }
        // Une arche marine dans l'axe, puis une grotte, puis une deuxième arche
        seaArch(c, -258, fz.applyAsDouble(-258), fy.applyAsDouble(-258), 24, rock);
        cave(c, 20, fz, fy, rock);
        seaArch(c, 282, fz.applyAsDouble(282), fy.applyAsDouble(282), 22, rock);
        wreck(c, -386, (int) fz.applyAsDouble(-386) + 6, rock);
        bones(c, 150, fz, fy);
        stacks(c, fz, rock);
        double sz = fz.applyAsDouble(-LONG);
        lighthouse(c, -LONG, (int) sz, rock);
        harbor(c, LONG - 6, fz.applyAsDouble(LONG - 6), rock);
        open(c, -LONG + 14, LONG + 2, 6.4, fy, fz);
        rings(p, -LONG + 46, LONG - 20, 42, 5.2, fy, fz);
        line(p, -LONG + 6, 133, Math.floor(sz) + 0.5);
        p.low = 61;
        p.view = new Plan.Spot(-LONG + 30, 146, sz, -90, 12);
        return p;
    }

    /** Une île : plage, prairie, piton rocheux. */
    private static void land(Canvas c, double cx, double cz, double r, double tall, Skin rock, int seed) {
        Noise n = c.noise;
        int m = (int) Math.ceil(r * 1.5);
        for (int x = (int) cx - m; x <= cx + m; x++) {
            for (int z = (int) cz - m; z <= cz + m; z++) {
                double a = Math.atan2(z - cz, x - cx);
                double edge = 1 + 0.36 * n.layers(Math.cos(a) * 1.8 + seed, Math.sin(a) * 1.8, 2) + 0.12 * n.at(x / 6.0, z / 6.0);
                double t = Math.hypot(x - cx, z - cz) / r / edge;
                if (t > 1.25) {
                    continue;
                }
                double y;
                if (t > 0.8) {
                    y = SEA + 1.6 - (t - 0.8) * 17;
                } else if (t > 0.52) {
                    y = SEA + 2 + (0.8 - t) * 12 + n.at(x / 7.0, z / 7.0) * 1.2;
                } else {
                    double k = (0.52 - t) / 0.52;
                    double crag = Math.pow(k, 0.75) * tall * (0.75 + 0.45 * n.layers(x / 9.0, z / 9.0, 2));
                    y = SEA + 5.4 + Math.round(crag / 5) * 5 * 0.6 + crag * 0.4;
                }
                int h = (int) Math.round(y);
                boolean cliff = t < 0.5;
                int low = cliff ? h - 12 : Math.min(h - 3, 58);
                if (t < 0.4) {
                    low = Math.max(low, SEA - 1);
                }
                for (int k = low; k <= h; k++) {
                    boolean top = k == h;
                    Skin s = t > 0.74 ? of(SAND) : !cliff ? top ? of(GRASS_BLOCK) : of(DIRT) : top && Noise.dot(x, 1, z) < 0.62 + 0.3 * n.at(x / 5.0, z / 5.0) ? of(GRASS_BLOCK) : rock;
                    c.set(x, k, z, s);
                }
            }
        }
        for (int i = 0; i < r * 0.9; i++) {
            double a = Noise.dot(i, seed, 1) * Math.PI * 2;
            double q = r * (0.6 + Noise.dot(i, seed, 2) * 0.32);
            int x = (int) (cx + Math.cos(a) * q);
            int z = (int) (cz + Math.sin(a) * q);
            int y = c.top(x, z, SEA + 14);
            Material g = c.type(x, y, z);
            if (y > SEA && (g == SAND || g == GRASS_BLOCK)) {
                if (i % 4 == 3) {
                    c.leaves(x, y + 1, z, 1.8, 1.2, JUNGLE_LEAVES, AZALEA_LEAVES, FLOWERING_AZALEA_LEAVES);
                } else {
                    c.palm(x, y + 1, z, 7 + i % 5, Math.cos(a) * 3.4, Math.sin(a) * 3.4);
                }
            }
        }
        // Quelques arbres accrochés au piton
        for (int i = 0; i < 5; i++) {
            double a = Noise.dot(i, seed, 4) * Math.PI * 2;
            double q = r * 0.34 * Noise.dot(i, seed, 5);
            int x = (int) (cx + Math.cos(a) * q);
            int z = (int) (cz + Math.sin(a) * q);
            int y = c.top(x, z, 190);
            if (y > SEA + 8 && !Canvas.leaf(c.type(x, y, z))) {
                c.tree(x, y + 1, z, 5, 3.2, JUNGLE_LOG, JUNGLE_LEAVES, OAK_LEAVES);
            }
        }
        c.meadow((int) (cx - m), (int) (cz - m), (int) (cx + m), (int) (cz + m), 190, 0.7, POPPY, ORANGE_TULIP, ALLIUM, DANDELION);
    }

    private static void seaArch(Canvas c, double x, double z, double y, double half, Skin rock) {
        for (double t = 0; t <= 1; t += 0.01) {
            double s = Math.sin(Math.PI * t);
            double r = 9 - 4.4 * s;
            double top = y + 13;
            c.blob(x + (t - 0.5) * 10, 56 + (top + 2 - 56) * Math.pow(s, 0.5), z - half + 2 * half * t, r, r * 0.8, r, 0.3, rock);
        }
        green(c, x, z, half + 8);
        c.leaves(x, y + 18.5, z, 7, 1.6, OAK_LEAVES, AZALEA_LEAVES);
        c.palm((int) x + 1, (int) y + 17, (int) z - 3, 6, 2, -2);
        for (int i = 0; i < 16; i++) {
            int bx = (int) (x + (Noise.dot(i, 1, 3) - 0.5) * 9);
            int bz = (int) (z + (Noise.dot(i, 2, 3) - 0.5) * half);
            for (int k = (int) y + 16; k > y + 6; k--) {
                if (!c.empty(bx, k, bz) && c.get(bx, k - 1, bz) == null) {
                    int len = 1 + i % 3;
                    for (int q = 1; q <= len; q++) {
                        c.set(bx, k - q, bz, q == len ? "cave_vines[age=25,berries=true]" : "cave_vines_plant[berries=true]");
                    }
                    break;
                }
            }
        }
    }

    /** De l'herbe et des buissons sur les dessus rocheux de ce coin. */
    private static void green(Canvas c, double cx, double cz, double r) {
        for (int x = (int) (cx - r); x <= cx + r; x++) {
            for (int z = (int) (cz - r); z <= cz + r; z++) {
                int y = c.top(x, z, 170);
                if (y < SEA + 3 || !c.type(x, y, z).isOccluding() || c.type(x, y, z) == SAND || c.noise.at(x / 6.0, z / 6.0) + Noise.dot(x, 1, z) * 0.5 < 0) {
                    continue;
                }
                c.set(x, y, z, GRASS_BLOCK);
                double v = Noise.dot(x, 6, z);
                if (v < 0.35) {
                    c.set(x, y + 1, z, v < 0.05 ? FLOWERING_AZALEA : v < 0.12 ? FERN : SHORT_GRASS);
                } else if (v > 0.99) {
                    c.leaves(x, y + 1, z, 2, 1.3, AZALEA_LEAVES, FLOWERING_AZALEA_LEAVES, JUNGLE_LEAVES);
                }
            }
        }
    }

    /** Des rochers dressés dans l'eau de part et d'autre du passage : on sent la vitesse. */
    private static void stacks(Canvas c, DoubleUnaryOperator fz, Skin rock) {
        for (int i = 0; i < 46; i++) {
            double x = -510 + i * 23 + Noise.dot(i, 1, 21) * 12;
            double side = i % 2 == 0 ? 1 : -1;
            double z = fz.applyAsDouble(x) + side * (14 + Noise.dot(i, 2, 21) * 16);
            double top = SEA + 5 + Noise.dot(i, 3, 21) * 26;
            double r = 2.6 + Noise.dot(i, 4, 21) * 2.6;
            c.beam(x, 56, z, x + (Noise.dot(i, 5, 21) - 0.5) * 6, top, z + side * 2, r + 1.4, r * 0.6, rock);
            green(c, x, z + side, r + 4);
        }
    }

    /** Une île creuse que l'on traverse, éclairée par des cristaux. */
    private static void cave(Canvas c, double cx, DoubleUnaryOperator fz, DoubleUnaryOperator fy, Skin rock) {
        for (double x = cx - 46; x <= cx + 46; x += 3) {
            double t = (x - cx) / 46;
            double s = Math.sqrt(Math.max(0, 1 - t * t));
            double y = fy.applyAsDouble(x);
            double z = fz.applyAsDouble(x);
            c.blob(x, (y + 58) / 2 + 2, z, 9, (y - 58) / 2 + 4 + 14 * s, 15 + 13 * s, 0.3, rock);
        }
        for (double x = cx - 60; x <= cx + 60; x += 2) {
            double y = fy.applyAsDouble(x);
            double z = fz.applyAsDouble(x);
            double r = 10.5 + 1.5 * Math.sin(x / 7);
            for (int a = (int) -r - 1; a <= r + 1; a++) {
                for (int b = (int) -r - 1; b <= r + 1; b++) {
                    if (Math.hypot(a, b) <= r + c.noise.at(x / 5, a / 4.0, b / 4.0) * 2) {
                        for (int e = 0; e < 2; e++) {
                            int by = (int) y + a;
                            if (by > SEA) {
                                c.set((int) x + e, by, (int) z + b, (BlockData) null);
                            }
                        }
                    }
                }
            }
        }
        green(c, cx, fz.applyAsDouble(cx), 58);
        Skin gem = dots(AMETHYST_BLOCK, SEA_LANTERN, PRISMARINE_BRICKS, AMETHYST_BLOCK);
        for (int i = 0; i < 26; i++) {
            double x = cx - 40 + i * 3.2;
            double a = i * 2.4;
            double y = fy.applyAsDouble(x);
            double z = fz.applyAsDouble(x);
            c.beam(x, y + Math.sin(a) * 12.5, z + Math.cos(a) * 12.5, x + 1.5, y + Math.sin(a) * 8.6, z + Math.cos(a) * 8.6, 1.4, 0.3, gem);
            c.light((int) x, (int) (y + Math.sin(a) * 6), (int) (z + Math.cos(a) * 6), 12);
        }
        for (int i = 0; i < 12; i++) {
            double a = Noise.dot(i, 1, 13) * Math.PI * 2;
            int x = (int) (cx + Math.cos(a) * 30 * Noise.dot(i, 2, 13));
            int z = (int) (fz.applyAsDouble(x) + Math.sin(a) * 14);
            int y = c.top(x, z, 180);
            if (y > SEA + 4) {
                c.set(x, y, z, GRASS_BLOCK);
                c.palm(x, y + 1, z, 7 + i % 4, Math.cos(a) * 3, Math.sin(a) * 3);
            }
        }
    }

    /** Une épave couchée sur les rochers. */
    private static void wreck(Canvas c, int x0, int z0, Skin rock) {
        Skin hull = dots(DARK_OAK_PLANKS, SPRUCE_PLANKS, DARK_OAK_PLANKS, STRIPPED_DARK_OAK_WOOD);
        for (int i = -22; i <= 22; i++) {
            double t = i / 22.0;
            double w = 7.5 * Math.pow(1 - Math.abs(t) * Math.abs(t), 0.6);
            int lift = (int) Math.round(t * t * 5 + (t < 0 ? -2 : 1));
            for (int y = 0; y <= 9; y++) {
                double half = w * Math.sqrt(Math.min(1, (y + 1) / 5.0));
                for (int z = (int) -half; z <= half; z++) {
                    boolean skin = Math.abs(z) >= half - 1.1 || y == 0 || y == 7;
                    if (skin && Noise.dot(i / 2, y, z) > 0.1 && !(i > 4 && i < 12 && z > 0 && y > 2)) {
                        c.set(x0 + i, 60 + y + lift, z0 + z + (y - 4) / 3, hull);
                    }
                }
            }
        }
        for (int m = -1; m <= 1; m++) {
            int x = x0 + m * 11;
            int h = m == 0 ? 30 : 21;
            c.beam(x, 66, z0, x + 3, 66 + h, z0 + 5, 0.9, 0.5, of(STRIPPED_SPRUCE_LOG));
            for (int s = 0; s < 2; s++) {
                double y = 66 + h * (0.5 + s * 0.35);
                double k = 0.5 + s * 0.35;
                c.beam(x + 3 * k, y, z0 + 5 * k - 8 + s * 3, x + 3 * k, y, z0 + 5 * k + 8 - s * 3, 0.5, 0.5, of(SPRUCE_LOG));
                for (int a = (int) (-7 + s * 3); a <= 7 - s * 3; a++) {
                    int len = 5 - s + (int) (Noise.dot(a, s, m) * 3);
                    for (int q = 1; q < len; q++) {
                        if (Noise.dot(a, q + s * 9, m) < 0.8) {
                            c.set((int) Math.round(x + 3 * k + Math.sin(q * 0.8)), (int) y - q, (int) Math.round(z0 + 5 * k + a), WHITE_WOOL);
                        }
                    }
                }
            }
        }
        for (int i = 0; i < 9; i++) {
            c.blob(x0 + (i - 4) * 6, 60, z0 + (i % 2 == 0 ? -9 : 9), 3.5, 3.5 + i % 3, 3.5, 0.5, rock);
        }
        c.set(x0 - 20, 72, z0, "lantern");
        c.set(x0 + 18, 73, z0, "lantern");
    }

    /** Le squelette d'un géant des mers : on file entre ses côtes. */
    private static void bones(Canvas c, double cx, DoubleUnaryOperator fz, DoubleUnaryOperator fy) {
        Skin bone = dots(BONE_BLOCK, CALCITE, BONE_BLOCK);
        for (int i = 0; i < 9; i++) {
            double x = cx - 46 + i * 11.5;
            double z = fz.applyAsDouble(x);
            double y = fy.applyAsDouble(x);
            double r = 14.5 - Math.abs(i - 3.5) * 0.8;
            for (double a = -0.62; a <= Math.PI + 0.62; a += 0.035) {
                double w = 1.7 - 0.8 * Math.abs(a - Math.PI / 2) / 2.2;
                c.beam(x, y + Math.sin(a) * r, z + Math.cos(a) * r, x, y + Math.sin(a) * r, z + Math.cos(a) * r, w, w, bone);
            }
        }
        for (double x = cx - 54; x <= cx + 60; x += 0.7) {
            double r = 14.5 - Math.abs((x - cx + 46) / 11.5 - 3.5) * 0.8;
            boolean joint = Math.floorMod((int) x, 5) < 2;
            c.beam(x, fy.applyAsDouble(x) + r, fz.applyAsDouble(x), x, fy.applyAsDouble(x) + r, fz.applyAsDouble(x), joint ? 2.2 : 1.4, joint ? 2.2 : 1.4, bone);
        }
        // Le crâne, posé dans l'eau à côté
        double hx = cx + 74;
        double hz = fz.applyAsDouble(hx) + 26;
        c.blob(hx, 68, hz, 12, 9, 10, 0.12, bone);
        c.blob(hx + 13, 64, hz, 9, 5, 7, 0.12, bone);
        for (int e = -1; e <= 1; e += 2) {
            c.blob(hx + 6, 70, hz + e * 8, 3.4, 3, 3.4, 0, of(AIR));
            for (int a = -4; a <= 4; a++) {
                for (int b = -4; b <= 4; b++) {
                    for (int d = -4; d <= 4; d++) {
                        if (a * a + b * b + d * d < 13) {
                            c.set((int) hx + 6 + a, 71 + b, (int) hz + e * 8 + d, (BlockData) null);
                        }
                    }
                }
            }
            c.set((int) hx + 5, 70, (int) hz + e * 5, SEA_LANTERN);
        }
    }

    /** Le phare du départ, sur son rocher. */
    private static void lighthouse(Canvas c, int x, int z, Skin rock) {
        land(c, x - 6, z, 30, 26, rock, 77);
        c.blob(x - 4, 66, z, 15, 26, 15, 0.35, rock);
        int y0 = 86;
        int top = 132;
        for (int y = 74; y <= top; y++) {
            double r = 6.6 - (y - y0) * 0.045;
            Material m = Math.floorMod((y - y0) / 7, 2) == 0 ? WHITE_CONCRETE : RED_CONCRETE;
            c.disk(x - 4, z, y < y0 ? 0 : r - 1.6, r, y, y, y < y0 ? rock : of(m));
            if (y > y0 && y % 7 == 3) {
                c.set(x - 4 + (int) Math.round(r) - 1, y, z, SHROOMLIGHT);
                c.set(x - 4, y, z + (int) Math.round(r) - 1, SHROOMLIGHT);
                c.set(x - 4, y, z - (int) Math.round(r) + 1, SHROOMLIGHT);
            }
        }
        // La plateforme de départ, en surplomb vers le large
        Skin plank = dots(SPRUCE_PLANKS, STRIPPED_SPRUCE_WOOD, SPRUCE_PLANKS);
        c.disk(x - 4, z, 0, 9.4, top, top, plank);
        c.fill(x, top, z - 6, x + 12, top, z + 6, plank);
        c.fill(x + 11, top, z - 5, x + 11, top, z + 5, CYAN_CONCRETE);
        for (int e = -1; e <= 1; e += 2) {
            c.beam(x + 11, top - 1, z + e * 5, x, top - 14, z + e * 3, 0.7, 0.7, of(STRIPPED_SPRUCE_LOG));
            for (int i = 0; i <= 12; i++) {
                c.set(x + i, top + 1, z + e * 6, "spruce_fence");
                if (i % 4 == 0) {
                    c.set(x + i, top + 2, z + e * 6, "lantern");
                }
            }
        }
        for (int i = 0; i < 40; i++) {
            double a = i * Math.PI / 20;
            int bx = (int) Math.round(x - 4 + Math.cos(a) * 9);
            int bz = (int) Math.round(z + Math.sin(a) * 9);
            if (bx < x) {
                c.set(bx, top + 1, bz, "spruce_fence");
            }
        }
        // La lanterne, derrière les joueurs
        c.disk(x - 8, z, 0, 3.6, top + 1, top + 1, of(RED_CONCRETE));
        c.disk(x - 8, z, 0, 1.6, top + 2, top + 5, of(OCHRE_FROGLIGHT));
        c.disk(x - 8, z, 2.5, 3.4, top + 2, top + 5, (a, y, b) -> Math.floorMod(a + b, 3) == 0 ? data(IRON_BLOCK) : data(GLASS));
        for (int k = 0; k < 4; k++) {
            c.disk(x - 8, z, 0, 4.2 - k * 1.1, top + 6 + k, top + 6 + k, of(RED_CONCRETE));
        }
        c.set(x - 8, top + 10, z, "lightning_rod");
    }

    /** Le port de l'arrivée : pontons, maisons à lanternes, grande porte sur l'eau. */
    private static void harbor(Canvas c, int x, double fz, Skin rock) {
        int z = (int) Math.round(fz);
        land(c, x + 74, z, 58, 40, rock, 91);
        Skin plank = dots(SPRUCE_PLANKS, OAK_PLANKS, SPRUCE_PLANKS, STRIPPED_SPRUCE_WOOD);
        // Le grand ponton où l'on se pose
        for (int a = 0; a <= 46; a++) {
            for (int b = -10; b <= 10; b++) {
                c.set(x + 4 + a, SEA + 3, z + b, Math.abs(b) == 10 || a == 0 ? of(STRIPPED_DARK_OAK_WOOD) : plank);
            }
            if (a % 6 == 0) {
                for (int e = -1; e <= 1; e += 2) {
                    c.fill(x + 4 + a, 57, z + e * 10, x + 4 + a, SEA + 5, z + e * 10, STRIPPED_DARK_OAK_LOG);
                    c.set(x + 4 + a, SEA + 6, z + e * 10, "lantern");
                }
            }
        }
        // La porte : deux mâts et une traverse, des lampions
        for (int e = -1; e <= 1; e += 2) {
            c.fill(x, 57, z + e * 11, x + 1, 100, z + e * 11 + (e > 0 ? 1 : -1), (a, y, b) -> data(y % 8 == 0 ? POLISHED_BLACKSTONE : STRIPPED_MANGROVE_WOOD));
            for (int k = 0; k < 6; k++) {
                c.set(x, 94 - k * 5, z + e * 9, "iron_chain");
                c.set(x, 93 - k * 5, z + e * 9, k % 2 == 0 ? SHROOMLIGHT : PEARLESCENT_FROGLIGHT);
            }
        }
        for (int b = -16; b <= 16; b++) {
            int lift = Math.abs(b) > 13 ? 1 : 0;
            c.fill(x, 98, z + b, x + 1, 98, z + b, STRIPPED_MANGROVE_WOOD);
            c.fill(x - 1, 102 + lift, z + b, x + 2, 102 + lift, z + b, POLISHED_BLACKSTONE);
            c.fill(x, 101 + lift, z + b, x + 1, 101 + lift, z + b, STRIPPED_MANGROVE_WOOD);
        }
        c.fill(x, 99, z - 2, x + 1, 100, z + 2, GOLD_BLOCK);
        // Les maisons sur pilotis
        for (int i = 0; i < 12; i++) {
            int side = i % 2 == 0 ? -1 : 1;
            int hx = x + 12 + i / 2 * 13;
            int hz = z + side * (22 + (int) (Noise.dot(i, 4, 6) * 8) + (i / 2 > 3 ? 6 : 0));
            int y = Math.max(SEA + 3, c.top(hx, hz, SEA + 30) + 1);
            house(c, hx, y, hz, i, side);
            for (int a = Math.min(Math.abs(hz - z), 40); a > 9; a--) {
                for (int b = 0; b < 2; b++) {
                    if (c.empty(hx + b, SEA + 3, z + side * a) || c.type(hx + b, SEA + 3, z + side * a) == WATER) {
                        c.set(hx + b, SEA + 3, z + side * a, plank);
                    }
                }
            }
        }
        // Des guirlandes au-dessus du ponton et des barques
        for (int i = 0; i < 7; i++) {
            int a = x + 7 + i * 6;
            for (int b = -10; b <= 10; b++) {
                double t = b / 10.0;
                int y = (int) Math.round(SEA + 14 - 4 * (1 - t * t));
                c.set(a, y, z + b, Math.floorMod(b, 4) == 2 ? data(i % 2 == 0 ? SHROOMLIGHT : OCHRE_FROGLIGHT) : data("iron_chain[axis=z]"));
            }
            for (int e = -1; e <= 1; e += 2) {
                c.fill(a, SEA + 4, z + e * 10, a, SEA + 14, z + e * 10, STRIPPED_SPRUCE_LOG);
            }
        }
        for (int i = 0; i < 8; i++) {
            int bx = x - 30 + i * 9;
            int bz = z + (i % 2 == 0 ? -1 : 1) * (20 + (int) (Noise.dot(i, 6, 6) * 24));
            c.fill(bx - 3, SEA + 1, bz - 1, bx + 3, SEA + 1, bz + 1, OAK_PLANKS);
            c.fill(bx - 2, SEA + 1, bz, bx + 2, SEA + 1, bz, SPRUCE_PLANKS);
            c.fill(bx - 3, SEA + 2, bz - 1, bx - 3, SEA + 2, bz + 1, OAK_PLANKS);
            c.fill(bx + 3, SEA + 2, bz, bx + 3, SEA + 2, bz, OAK_PLANKS);
            c.fill(bx, SEA + 2, bz, bx, SEA + 8, bz, SPRUCE_FENCE);
            for (int k = 0; k < 5; k++) {
                c.fill(bx, SEA + 3 + k, bz + 1, bx, SEA + 3 + k, bz + 5 - k, i % 3 == 0 ? RED_WOOL : i % 3 == 1 ? WHITE_WOOL : CYAN_WOOL);
            }
        }
    }

    private static void house(Canvas c, int x, int y, int z, int seed, int side) {
        Material roof = new Material[]{DARK_PRISMARINE, RED_NETHER_BRICKS, DEEPSLATE_TILES}[seed % 3];
        for (int a = -4; a <= 4; a += 8) {
            for (int b = -3; b <= 3; b += 6) {
                c.fill(x + a, 57, z + b, x + a, y, z + b, STRIPPED_DARK_OAK_LOG);
            }
        }
        c.fill(x - 5, y, z - 4, x + 5, y, z + 4, SPRUCE_PLANKS);
        for (int k = 1; k <= 5; k++) {
            for (int a = -4; a <= 4; a++) {
                for (int b = -3; b <= 3; b++) {
                    if (Math.abs(a) == 4 || Math.abs(b) == 3) {
                        boolean post = Math.abs(a) == 4 && Math.abs(b) == 3 || k == 5;
                        boolean window = k >= 2 && k <= 3 && (Math.abs(a) == 2 || Math.abs(b) == 1);
                        c.set(x + a, y + k, z + b, post ? STRIPPED_DARK_OAK_WOOD : window ? OCHRE_FROGLIGHT : WHITE_TERRACOTTA);
                    } else {
                        c.set(x + a, y + k, z + b, (BlockData) null);
                    }
                }
            }
        }
        c.set(x, y + 1, z - side * 3, DARK_OAK_PLANKS);
        c.set(x, y + 2, z - side * 3, DARK_OAK_PLANKS);
        for (int k = 0; k <= 4; k++) {
            int b = 5 - k;
            c.fill(x - 5, y + 5 + k, z - b, x + 5, y + 5 + k, z - b, roof);
            c.fill(x - 5, y + 5 + k, z + b, x + 5, y + 5 + k, z + b, roof);
            for (int e = -4; e <= 4; e += 8) {
                if (b > 1) {
                    c.fill(x + e, y + 5 + k, z - b + 1, x + e, y + 5 + k, z + b - 1, WHITE_TERRACOTTA);
                }
            }
        }
        c.fill(x - 6, y + 10, z, x + 6, y + 10, z, STRIPPED_DARK_OAK_WOOD);
        c.set(x - 3, y + 3, z - side * 5, "lantern[hanging=true]");
        c.set(x - 3, y + 4, z - side * 5, "dark_oak_fence");
        c.set(x + 3, y + 3, z - side * 5, "lantern[hanging=true]");
        c.set(x + 3, y + 4, z - side * 5, "dark_oak_fence");
    }
}
