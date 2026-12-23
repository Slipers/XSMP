package fr.slipers.xsmp.minigame;

import fr.slipers.xsmp.minigame.Canvas.Skin;
import fr.slipers.xsmp.minigame.Course.Pad;
import fr.slipers.xsmp.minigame.Course.Stop;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;

import static fr.slipers.xsmp.minigame.Canvas.data;
import static fr.slipers.xsmp.minigame.Canvas.dots;
import static fr.slipers.xsmp.minigame.Canvas.of;
import static org.bukkit.Material.*;

/** Les maps de parkour : les îles célestes autour de l'arbre géant, et les toits de la ville au néon. */
final class RunMaps {

    private RunMaps() {
    }

    // ───────────────────────────── Îles célestes ─────────────────────────────

    private static final String[] LOOKS = {"pierre", "champignon", "tronc", "cerisier", "ruine", "goutte", "cristal", "branche"};

    static Plan islands(Canvas c) {
        Plan p = new Plan();
        Course k = new Course(p, 41);
        double[] ring = {40, 42, 38, 43, 39, 42, 38, 41};
        int[][] rise = {{1, 0, 1, 1, 0, 1}, {1, 1, 0, 1, 1, 0}, {1, 0, 1, 1, 1, 0, 1}, {0, 1, 1, -1, 1, 1, 1}, {1, 1, 0, 1, 1, 1, 0}, {1, -1, 1, 1, 1, 0, 1}, {1, 1, 1, 0, 1, 1, 1}};
        int[][] size = {{3, 3, 2, 3, 2, 2}, {3, 3, 3, 3, 3, 3}, {1, 2, 1, 2, 1, 2, 1}, {2, 3, 2, 2, 3, 2, 2}, {2, 2, 1, 2, 2, 1, 2}, {2, 1, 2, 2, 1, 2, 2}, {1, 1, 2, 1, 1, 2, 1}};
        double[] wide = {2.0, 2.4, 2.2, 2.6, 2.6, 2.8, 2.6};
        k.start(ring[0], 0, 94, 9.5, 1.5, Math.PI / 2);
        for (int s = 0; s < 7; s++) {
            for (int i = 0; i < rise[s].length; i++) {
                double zig = (i % 2 == 0 ? 0.34 : -0.34) * (s < 2 ? 0.7 : 1);
                k.jump(along(k, ring[s + 1]) + zig, wide[s] + (rise[s][i] <= 0 ? 0.6 : 0), rise[s][i], size[s][i], size[s][i], LOOKS[s]);
            }
            double in = along(k, ring[s + 1]);
            // On repart en suivant le cercle depuis l'autre bord de l'île
            double x = k.last.cx() + Math.cos(in) * 16;
            double z = k.last.cz() + Math.sin(in) * 16;
            double out = s == 6 ? Math.atan2(-z, -x) : Math.atan2(z, x) + Math.PI / 2 + 0.1;
            k.stop(in, 2.2, s % 2, s == 6 ? 7.5 : 8.5, 1.5, out, LOOKS[s]);
        }
        double deck = 10;
        int[] up = {1, 1, 0, 1, 1, 0, 1, 1};
        for (int i = 0; Math.hypot(k.last.cx(), k.last.cz()) > deck + 3.8 && i < up.length; i++) {
            k.jump(Math.atan2(-k.last.cz(), -k.last.cx()) + (i % 2 == 0 ? 0.3 : -0.3), 2.3, up[i], 2, 2, LOOKS[7]);
        }
        double a = Math.atan2(k.last.cz(), k.last.cx());
        double left = Math.hypot(k.last.cx(), k.last.cz()) - deck - 1;
        k.jump(a + Math.PI, Math.max(1.4, left), 0, 3, 3, "pont");
        double ex = Math.cos(a) * 7.2;
        double ez = Math.sin(a) * 7.2;
        k.run(ex, ez, 1.7);
        k.finish(ex, ez, 3, Course.yaw(a));
        int top = k.last.y();

        clouds(c);
        giant(c, top, deck);
        Skin rock = c.mix(5, STONE, ANDESITE, STONE, TUFF, MOSSY_COBBLESTONE);
        for (Stop s : k.stops) {
            Material g = s.part() == 2 ? MYCELIUM : s.part() == 7 ? MOSS_BLOCK : GRASS_BLOCK;
            isle(c, s, of(g), s.part() == 7 ? c.mix(4, CALCITE, SMOOTH_BASALT, CALCITE, AMETHYST_BLOCK) : rock);
        }
        far(c, rock);
        for (Stop s : k.stops) {
            decorate(c, s);
        }
        c.meadow(-62, -62, 62, 62, top + 2, 0.75, POPPY, DANDELION, OXEYE_DAISY, CORNFLOWER, ALLIUM, AZURE_BLUET);
        k.open(c);
        for (Stop s : k.stops) {
            docks(c, s, s.part() == 0);
        }
        deck(c, top, deck, a);
        for (Pad q : k.pads) {
            stone(c, q);
        }
        Stop f = k.stops.getFirst();
        for (int i = 0; i < 8; i++) {
            double side = (i % 4 - 1.5) * 1.3;
            double back = i < 4 ? -0.8 : -2.6;
            double cos = Math.cos(f.out());
            double sin = Math.sin(f.out());
            p.starts.add(new Plan.Spot(f.x() + cos * back - sin * side, f.y() + 1, f.z() + sin * back + cos * side, Course.yaw(f.out()), 0));
        }
        for (int i = 1; i < p.points.size(); i++) {
            boolean end = i == p.points.size() - 1;
            Plan.Point q = p.points.get(i);
            p.signs.add(new Plan.Sign(q.x(), q.y() + (end ? 4.2 : 3.6), q.z(), 0, end ? 2.6 : 1.8, end ? "i_trophee" : "i_drapeau", end ? 0xffd76a : 0x7bed9f, null, 40));
        }
        p.view = new Plan.Spot(0.5, 175, 60, 180, 35);
        return p;
    }

    /** La direction du cercle, en se recalant sur ce rayon. */
    private static double along(Course k, double want) {
        double x = k.last.cx();
        double z = k.last.cz();
        return Math.atan2(z, x) + Math.PI / 2 - Math.clamp((want - Math.hypot(x, z)) * 0.07, -0.5, 0.5);
    }

    /** La mer de nuages, sous les îles. */
    private static void clouds(Canvas c) {
        for (int x = -122; x <= 122; x++) {
            for (int z = -122; z <= 122; z++) {
                double r = Math.hypot(x, z);
                if (r > 122) {
                    continue;
                }
                double v = c.noise.layers(x / 26.0, z / 26.0, 3) + 0.06 - Math.max(0, r - 95) * 0.012;
                if (v <= -0.05) {
                    continue;
                }
                int tall = (int) Math.round(v * 15);
                int y = 56;
                for (int i = -tall / 3; i <= tall; i++) {
                    boolean skin = i == tall || i == -tall / 3 || tall < 2;
                    if (skin || Noise.dot(x, i, z) < 0.1) {
                        c.set(x, y + i, z, tall < 2 ? WHITE_STAINED_GLASS : v > 0.3 || i < 0 ? SNOW_BLOCK : WHITE_WOOL);
                    } else {
                        c.set(x, y + i, z, SNOW_BLOCK);
                    }
                }
            }
        }
    }

    /** L'arbre géant au milieu : son île, ses racines, son tronc, ses branches et sa couronne au-dessus du ponton. */
    private static void giant(Canvas c, int deckY, double deck) {
        Skin rock = c.mix(6, STONE, MOSSY_COBBLESTONE, TUFF, STONE);
        c.island(0, 90, 0, 20, 34, of(GRASS_BLOCK), of(DIRT), rock);
        Skin bark = (x, y, z) -> {
            double a = Math.atan2(z, x) * 3 + y * 0.05;
            double v = c.noise.layers(a, y / 14.0, 2);
            return data(v > 0.2 ? DARK_OAK_WOOD : v < -0.3 ? STRIPPED_SPRUCE_WOOD : Noise.dot(x, y / 3, z) < 0.3 ? OAK_WOOD : SPRUCE_WOOD);
        };
        int top = deckY + 16;
        for (int y = 84; y <= top; y++) {
            double t = (y - 90) / (double) (top - 90);
            double sway = Math.sin(y / 17.0) * 1.2 * Math.min(1, Math.max(0, t) * 3) * (y > deckY - 6 ? Math.max(0, (deckY - y + 6) / 6.0) : 1);
            for (int x = -16; x <= 16; x++) {
                for (int z = -16; z <= 16; z++) {
                    double a = Math.atan2(z, x);
                    double r = 4.6 - 1.4 * Math.max(0, t) + 7.5 * Math.exp(-(y - 90) / 5.5) * (0.62 + 0.38 * Math.cos(a * 5 + 1)) + 0.5 * Math.cos(a * 3 + y * 0.09);
                    double d = Math.hypot(x - sway, z);
                    if (d <= r && d > r - 2.6) {
                        c.set(x, y, z, bark);
                    }
                }
            }
        }
        // Des branches à mi-hauteur, avec chacune son bouquet
        Material[] leaf = {OAK_LEAVES, AZALEA_LEAVES, OAK_LEAVES, FLOWERING_AZALEA_LEAVES};
        for (int i = 0; i < 9; i++) {
            double a = i * 2.4 + 0.5;
            double y = 106 + i * (deckY - 118) / 8.0;
            double len = 12 + Noise.dot(i, 3, 3) * 7;
            double ex = Math.cos(a) * len;
            double ez = Math.sin(a) * len;
            double ey = y + 6 + Noise.dot(i, 4, 3) * 4;
            c.beam(Math.cos(a) * 3, y, Math.sin(a) * 3, ex, ey, ez, 1.7, 0.7, bark);
            c.leaves(ex, ey + 1.5, ez, 5.4, 3.2, leaf);
            c.leaves(ex * 0.75, ey + 2.5, ez * 0.75, 3.6, 2.6, leaf);
            drip(c, ex, ey, ez, 5, 9);
        }
        // La couronne
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4 + 0.2;
            double len = 17 + (i % 2) * 7;
            double ex = Math.cos(a) * len;
            double ez = Math.sin(a) * len;
            double ey = top + 1 + (i % 2) * 4;
            c.beam(0, top - 5, 0, ex * 0.55, top + 1, ez * 0.55, 2.2, 1.5, bark);
            c.beam(ex * 0.55, top + 1, ez * 0.55, ex, ey, ez, 1.5, 0.7, bark);
            c.leaves(ex, ey + 2, ez, 8.4, 5, leaf);
            c.leaves(ex * 0.6, ey + 6, ez * 0.6, 8, 5, leaf);
            drip(c, ex, ey - 1, ez, 8, 16);
        }
        c.leaves(0, top + 9, 0, 12, 6.5, leaf);
        c.leaves(0, top + 14, 0, 7, 4, leaf);
        for (int i = 0; i < 26; i++) {
            double a = i * 2.4;
            double r = 5 + i * 0.75;
            int x = (int) Math.round(Math.cos(a) * r);
            int z = (int) Math.round(Math.sin(a) * r);
            for (int y = deckY + 6; y < top + 12; y++) {
                if (Canvas.leaf(c.type(x, y, z)) && c.get(x, y - 1, z) == null) {
                    int len = 1 + i % 4;
                    for (int q = 1; q < len; q++) {
                        c.set(x, y - q, z, "iron_chain");
                    }
                    c.set(x, y - len, z, "lantern[hanging=true]");
                    break;
                }
            }
        }
    }

    /** Des lianes lumineuses sous un feuillage. */
    private static void drip(Canvas c, double cx, double cy, double cz, double r, int n) {
        for (int i = 0; i < n; i++) {
            int x = (int) Math.round(cx + (Noise.dot(i, (int) cx, 1) - 0.5) * 2 * r);
            int z = (int) Math.round(cz + (Noise.dot(i, (int) cz, 2) - 0.5) * 2 * r);
            for (int y = (int) cy - 5; y < cy + 9; y++) {
                if (Canvas.leaf(c.type(x, y, z)) && c.get(x, y - 1, z) == null) {
                    int len = 2 + (int) (Noise.dot(x, y, z) * 6);
                    for (int q = 1; q <= len && c.get(x, y - q, z) == null; q++) {
                        c.set(x, y - q, z, q == len ? "cave_vines[age=25,berries=true]" : "cave_vines_plant[berries=" + (q % 3 == 0) + "]");
                    }
                    break;
                }
            }
        }
    }

    /** Une île du parcours : dessus bien plat, bords irréguliers, dessous en pointe. */
    private static void isle(Canvas c, Stop s, Skin grass, Skin rock) {
        int m = (int) Math.ceil(s.r() * 1.4);
        for (int x = -m; x <= m; x++) {
            for (int z = -m; z <= m; z++) {
                int bx = (int) Math.floor(s.x()) + x;
                int bz = (int) Math.floor(s.z()) + z;
                double d = Math.hypot(x, z) / s.r();
                double edge = 1 + 0.3 * c.noise.layers(bx / 7.0, bz / 7.0, 2);
                if (d > edge) {
                    continue;
                }
                double in = 1 - d / edge;
                double down = s.r() * 1.7 * Math.pow(in, 0.6) * (0.7 + 0.6 * (c.noise.at(bx / 4.0, bz / 4.0) * 0.5 + 0.5)) + 1.4 + Noise.dot(bx, 7, bz) * 1.6;
                int low = s.y() - (int) Math.round(down);
                for (int y = low; y <= s.y(); y++) {
                    c.set(bx, y, bz, y == s.y() ? grass : y >= s.y() - 2 && y > low + 1 ? of(DIRT) : rock);
                }
                if (in > 0.1 && in < 0.7 && Noise.dot(bx, 4, bz) < 0.2) {
                    c.hang(bx, low - 1, bz, 1 + (int) (Noise.dot(bz, 4, bx) * 4), Noise.dot(bx, 5, bz) < 0.5 ? HANGING_ROOTS : MANGROVE_ROOTS);
                }
            }
        }
    }

    /** Des îles au loin, pour le paysage. */
    private static void far(Canvas c, Skin rock) {
        double[][] all = {{92, 118, 40, 13}, {-88, 104, 62, 16}, {-98, 132, -34, 11}, {60, 98, -92, 15}, {4, 142, -106, 10}, {24, 110, 100, 14}, {-40, 150, 96, 8}, {104, 146, -40, 8}, {-60, 88, -84, 10}, {84, 84, 82, 9}};
        for (int i = 0; i < all.length; i++) {
            double[] f = all[i];
            c.island(f[0], (int) f[1], f[2], f[3], f[3] * 1.8, of(GRASS_BLOCK), of(DIRT), rock);
            int x = (int) f[0];
            int z = (int) f[2];
            int y = c.top(x, z, (int) f[1] + 5) + 1;
            switch (i % 4) {
                case 0 -> c.tree(x, y, z, 8, 4.4, CHERRY_LOG, CHERRY_LEAVES);
                case 1 -> {
                    c.tree(x, y, z, 9, 4.6, OAK_LOG, OAK_LEAVES, AZALEA_LEAVES);
                    c.pine(x + 7, c.top(x + 7, z + 3, y + 4) + 1, z + 3, 9, false);
                    c.pine(x - 6, c.top(x - 6, z + 5, y + 4) + 1, z + 5, 11, false);
                }
                case 2 -> {
                    c.pine(x, y, z, 12, false);
                    c.pine(x + 5, c.top(x + 5, z - 2, y + 4) + 1, z - 2, 8, false);
                }
                default -> c.tree(x, y, z, 7, 3.8, BIRCH_LOG, BIRCH_LEAVES);
            }
            if (i % 3 == 1) {
                fall(c, x + (int) (f[3] * 0.55), z + (int) (f[3] * 0.4), (int) f[1] + 3, 60);
            }
        }
        for (int i = 0; i < 34; i++) {
            double a = i * 2.4;
            double r = 58 + Noise.dot(i, 1, 6) * 54;
            double y = 82 + Noise.dot(i, 2, 6) * 78;
            double q = 1.6 + Noise.dot(i, 3, 6) * 1.8;
            c.blob(Math.cos(a) * r, y, Math.sin(a) * r, q * 1.3, q, q * 1.3, 0.5, rock);
            c.set((int) Math.round(Math.cos(a) * r), c.top((int) Math.round(Math.cos(a) * r), (int) Math.round(Math.sin(a) * r), (int) y + 6), (int) Math.round(Math.sin(a) * r), GRASS_BLOCK);
        }
    }

    /** Une chute d'eau depuis le bord d'une île jusqu'aux nuages. */
    private static void fall(Canvas c, int x, int z, int from, int to) {
        int y = c.top(x, z, from);
        while (!c.empty(x, y, z) || !c.empty(x, y - 3, z)) {
            x += Integer.signum(x == 0 ? 1 : x);
            if (Math.abs(x) > 130) {
                return;
            }
            if (c.empty(x, y - 3, z) && c.empty(x, y, z)) {
                break;
            }
        }
        if (Math.hypot(x, z) > 112) {
            return; // plus de nuages dessous
        }
        for (int k = to; k <= y; k++) {
            for (int a = -1; a <= 1; a++) {
                c.set(x, k, z + a, k == y ? "water[level=0]" : "water[level=8]");
            }
            c.set(x + Integer.signum(x), k, z, k == y ? "water[level=0]" : "water[level=8]");
        }
    }

    /** Un endroit de l'île sur le côté du chemin : {@code side} −1 ou 1, {@code far} de 0 à 1. */
    private static int[] beside(Stop s, double turn, double far) {
        double a = s.out() + turn;
        return new int[]{(int) Math.floor(s.x() + Math.cos(a) * s.r() * far), (int) Math.floor(s.z() + Math.sin(a) * s.r() * far)};
    }

    private static void decorate(Canvas c, Stop s) {
        int y = s.y() + 1;
        double l = Math.PI / 2;
        int[] a = beside(s, l, 0.66);
        int[] b = beside(s, -l, 0.66);
        switch (s.part()) {
            case 0 -> {
                c.tree(a[0], y, a[1], 8, 4.4, CHERRY_LOG, CHERRY_LEAVES);
                c.tree(b[0], y, b[1], 7, 3.8, OAK_LOG, OAK_LEAVES, AZALEA_LEAVES);
                int[] d = beside(s, Math.PI, 0.75);
                c.tree(d[0], y, d[1], 9, 4.2, CHERRY_LOG, CHERRY_LEAVES);
                petals(c, s);
            }
            case 1 -> {
                c.tree(a[0], y, a[1], 8, 4.4, OAK_LOG, OAK_LEAVES, AZALEA_LEAVES);
                c.tree(b[0], y, b[1], 6, 3.4, BIRCH_LOG, BIRCH_LEAVES);
                int[] d = beside(s, l * 1.5, 0.75);
                c.fill(d[0], y, d[1], d[0] + 1, y, d[1], HAY_BLOCK);
                c.set(d[0], y + 1, d[1], HAY_BLOCK);
            }
            case 2 -> {
                mushroom(c, a[0], y, a[1], 7, 4, RED_MUSHROOM_BLOCK);
                mushroom(c, b[0], y, b[1], 5, 3, BROWN_MUSHROOM_BLOCK);
                int[] d = beside(s, l * 0.55, 0.8);
                mushroom(c, d[0], y, d[1], 3, 2, RED_MUSHROOM_BLOCK);
                scatter(c, s, RED_MUSHROOM, BROWN_MUSHROOM, RED_MUSHROOM);
            }
            case 3 -> {
                int[] d = beside(s, l * 0.9, 0.7);
                stump(c, d[0], y, d[1]);
                c.pine(b[0], y, b[1], 12, false);
                int[] e = beside(s, -l * 1.45, 0.75);
                c.pine(e[0], y, e[1], 9, false);
            }
            case 4 -> {
                c.tree(a[0], y, a[1], 9, 4.8, CHERRY_LOG, CHERRY_LEAVES);
                torii(c, s);
                petals(c, s);
            }
            case 5 -> {
                Skin q = dots(STONE_BRICKS, MOSSY_STONE_BRICKS, STONE_BRICKS, CRACKED_STONE_BRICKS);
                for (int i = 0; i < 8; i++) {
                    double t = i * Math.PI / 4 + Math.PI / 8;
                    int x = (int) Math.floor(s.x() + Math.cos(s.out() + t) * 6);
                    int z = (int) Math.floor(s.z() + Math.sin(s.out() + t) * 6);
                    int h = new int[]{7, 3, 6, 7, 2, 7, 4, 7}[i];
                    for (int k = 0; k < h; k++) {
                        c.set(x, y + k, z, k == 0 || k == 6 ? of(CHISELED_STONE_BRICKS) : q);
                    }
                    if (h == 7) {
                        c.set(x, y + 7, z, i % 2 == 0 ? "lantern" : "stone_brick_slab");
                    }
                }
                c.leaves(a[0], y, a[1], 2, 1.4, AZALEA_LEAVES, FLOWERING_AZALEA_LEAVES);
            }
            case 6 -> {
                c.disk(a[0], a[1], 0, 3.4, y - 2, y - 2, of(PRISMARINE));
                c.disk(a[0], a[1], 0, 2.9, y - 1, y - 1, of(WATER));
                c.set(a[0], y - 2, a[1], SEA_LANTERN);
                for (int i = 0; i < 9; i++) {
                    double t = i * 0.7;
                    c.set((int) Math.round(a[0] + Math.cos(t) * 3.5), y, (int) Math.round(a[1] + Math.sin(t) * 3.5), i % 3 == 0 ? data(MOSSY_COBBLESTONE) : data("mossy_cobblestone_slab"));
                }
                c.set(a[0] + 1, y, a[1], LILY_PAD);
                fall(c, a[0], a[1], y - 1, 58);
                c.tree(b[0], y, b[1], 7, 3.8, BIRCH_LOG, BIRCH_LEAVES);
            }
            default -> {
                Skin q = c.mix(2, AMETHYST_BLOCK, CALCITE, AMETHYST_BLOCK, PURPUR_BLOCK);
                for (int i = 0; i < 7; i++) {
                    double t = l * (i < 4 ? 1 : -1) + (i % 4 - 1.5) * 0.42;
                    double r = s.r() * (0.6 + Noise.dot(i, 3, 8) * 0.3);
                    double x = s.x() + Math.cos(s.out() + t) * r;
                    double z = s.z() + Math.sin(s.out() + t) * r;
                    double h = 4 + Noise.dot(i, 1, 8) * 7;
                    c.beam(x, y - 1, z, x + Math.cos(s.out() + t) * h * 0.35, y + h, z + Math.sin(s.out() + t) * h * 0.35, 1.1, 0.25, q);
                    c.set((int) Math.round(x) + 1, y, (int) Math.round(z) + 1, "amethyst_cluster[facing=up]");
                    c.light((int) Math.round(x) + 1, y + 2, (int) Math.round(z) - 1, 12);
                }
            }
        }
    }

    private static void petals(Canvas c, Stop s) {
        String[] face = {"north", "south", "east", "west"};
        for (int x = (int) -s.r(); x <= s.r(); x++) {
            for (int z = (int) -s.r(); z <= s.r(); z++) {
                int bx = (int) Math.floor(s.x()) + x;
                int bz = (int) Math.floor(s.z()) + z;
                if (c.type(bx, s.y(), bz) == GRASS_BLOCK && c.get(bx, s.y() + 1, bz) == null && Noise.dot(bx, 8, bz) < 0.35) {
                    c.set(bx, s.y() + 1, bz, "pink_petals[flower_amount=" + (1 + (int) (Noise.dot(bz, 8, bx) * 4)) + ",facing=" + face[Math.floorMod(bx + bz, 4)] + "]");
                }
            }
        }
    }

    private static void scatter(Canvas c, Stop s, Material... all) {
        for (int i = 0; i < 26; i++) {
            int x = (int) Math.floor(s.x() + (Noise.dot(i, 1, 9) - 0.5) * 2 * s.r());
            int z = (int) Math.floor(s.z() + (Noise.dot(i, 2, 9) - 0.5) * 2 * s.r());
            if (!c.empty(x, s.y(), z) && c.get(x, s.y() + 1, z) == null) {
                c.set(x, s.y() + 1, z, all[i % all.length]);
            }
        }
    }

    private static void mushroom(Canvas c, int x, int y, int z, int h, int r, Material cap) {
        for (int i = 0; i < h; i++) {
            c.set(x, y + i, z, MUSHROOM_STEM);
        }
        for (int a = -r; a <= r; a++) {
            for (int b = -r; b <= r; b++) {
                double d = Math.hypot(a, b);
                if (d <= r + 0.3) {
                    int lift = d < r * 0.45 ? 1 : d < r * 0.8 ? 0 : -1;
                    c.set(x + a, y + h + lift, z + b, cap == RED_MUSHROOM_BLOCK && Noise.dot(x + a, 1, z + b) < 0.13 ? data(WHITE_WOOL) : data(cap));
                    if (lift < 0) {
                        c.set(x + a, y + h - 2, z + b, d > r - 0.6 ? data(cap) : null);
                    }
                }
            }
        }
        c.set(x + 1, y + h - 1, z, SHROOMLIGHT);
        c.set(x - 1, y + h - 1, z, SHROOMLIGHT);
    }

    /** Une souche creuse où quelqu'un habite. */
    private static void stump(Canvas c, int x, int y, int z) {
        Skin wood = dots(SPRUCE_WOOD, DARK_OAK_WOOD, SPRUCE_WOOD);
        c.disk(x + 0.5, z + 0.5, 1.6, 3, y, y + 4, wood);
        c.disk(x + 0.5, z + 0.5, 0, 3.4, y + 5, y + 5, of(MOSS_BLOCK));
        c.disk(x + 0.5, z + 0.5, 0, 1.6, y + 6, y + 6, of(MOSS_BLOCK));
        for (int k = 0; k < 4; k++) {
            int dx = new int[]{3, -2, 0, 0}[k];
            int dz = new int[]{0, 0, 3, -2}[k];
            c.set(x + dx, y + 2, z + dz, SHROOMLIGHT);
        }
        c.leaves(x + 2, y + 6.5, z, 1.6, 1.1, AZALEA_LEAVES, FLOWERING_AZALEA_LEAVES);
    }

    /** Un portique rouge au-dessus du chemin, à la sortie. */
    private static void torii(Canvas c, Stop s) {
        double cos = Math.cos(s.out());
        double sin = Math.sin(s.out());
        double x = s.x() + cos * 5;
        double z = s.z() + sin * 5;
        int y = s.y() + 1;
        for (int e = -1; e <= 1; e += 2) {
            double px = x - sin * 3.4 * e;
            double pz = z + cos * 3.4 * e;
            for (int k = 0; k < 7; k++) {
                c.set((int) Math.round(px), y + k, (int) Math.round(pz), k == 0 ? POLISHED_BLACKSTONE : STRIPPED_MANGROVE_LOG);
            }
        }
        for (double t = -4.8; t <= 4.8; t += 0.25) {
            int px = (int) Math.round(x - sin * t);
            int pz = (int) Math.round(z + cos * t);
            c.set(px, y + 5, pz, STRIPPED_MANGROVE_WOOD);
            c.set(px, y + 7, pz, Math.abs(t) > 4.2 ? POLISHED_BLACKSTONE : STRIPPED_MANGROVE_WOOD);
            c.set(px, y + 8, pz, "polished_blackstone_slab");
        }
    }

    /** Les pontons par où l'on arrive et l'on repart, et la dalle du point de passage. */
    private static void docks(Canvas c, Stop s, boolean first) {
        Skin plank = dots(SPRUCE_PLANKS, SPRUCE_PLANKS, OAK_PLANKS, STRIPPED_SPRUCE_WOOD);
        for (int side = first ? 1 : 0; side < 2; side++) {
            double dir = side == 0 ? s.in() + Math.PI : s.out();
            double cos = Math.cos(dir);
            double sin = Math.sin(dir);
            for (double t = 3; t <= s.r() + 2.6; t += 0.25) {
                for (double w = -1.2; w <= 1.2; w += 0.3) {
                    int x = (int) Math.floor(s.x() + cos * t - sin * w);
                    int z = (int) Math.floor(s.z() + sin * t + cos * w);
                    c.set(x, s.y(), z, plank);
                    for (int k = 1; k <= 2; k++) {
                        if (c.get(x, s.y() + k, z) != null && c.type(x, s.y() + k, z) != LIGHT) {
                            c.set(x, s.y() + k, z, (BlockData) null);
                        }
                    }
                }
            }
            for (int e = -1; e <= 1; e += 2) {
                int x = (int) Math.floor(s.x() + cos * (s.r() - 0.5) - sin * 2.6 * e);
                int z = (int) Math.floor(s.z() + sin * (s.r() - 0.5) + cos * 2.6 * e);
                for (int k = -3; k <= 1; k++) {
                    c.set(x, s.y() + k, z, k < 1 ? data(STRIPPED_SPRUCE_LOG) : data("spruce_fence"));
                }
                c.set(x, s.y() + 2, z, "lantern");
            }
        }
        c.disk(s.x() - 0.5, s.z() - 0.5, 0, 3.4, s.y(), s.y(), of(POLISHED_ANDESITE));
        c.disk(s.x() - 0.5, s.z() - 0.5, 0, 2.4, s.y(), s.y(), of(first ? POLISHED_DIORITE : LIME_TERRACOTTA));
        c.disk(s.x() - 0.5, s.z() - 0.5, 0, 1.2, s.y(), s.y(), of(first ? LIGHT_BLUE_TERRACOTTA : VERDANT_FROGLIGHT));
        for (int x = -4; x <= 4; x++) {
            for (int z = -4; z <= 4; z++) {
                int bx = (int) Math.floor(s.x()) + x;
                int bz = (int) Math.floor(s.z()) + z;
                if (Math.hypot(x, z) < 4 && c.get(bx, s.y() + 1, bz) != null) {
                    c.set(bx, s.y() + 1, bz, (BlockData) null);
                    c.set(bx, s.y() + 2, bz, (BlockData) null);
                }
            }
        }
    }

    /** Le ponton de l'arrivée, autour du tronc. */
    private static void deck(Canvas c, int y, double r, double a) {
        for (int x = -12; x <= 12; x++) {
            for (int z = -12; z <= 12; z++) {
                double d = Math.hypot(x, z);
                if (d > r || !c.empty(x, y, z) && d < 5) {
                    continue;
                }
                boolean beam = d > r - 1 || Math.floorMod((int) Math.floor(Math.atan2(z, x) * 8 / Math.PI + 8), 4) == 0 && Noise.dot(x, 1, z) < 0.4;
                c.set(x, y, z, beam ? STRIPPED_DARK_OAK_WOOD : Math.floorMod(x + z, 3) == 0 ? OAK_PLANKS : SPRUCE_PLANKS);
                for (int k = 1; k <= 5; k++) {
                    if (!c.empty(x, y + k, z) && d > 5) {
                        c.set(x, y + k, z, (BlockData) null);
                    }
                }
                double turn = Math.abs(Math.atan2(Math.sin(Math.atan2(z, x) - a), Math.cos(Math.atan2(z, x) - a)));
                if (d > r - 1 && turn > 0.42) {
                    c.set(x, y + 1, z, "dark_oak_fence");
                    if (Noise.dot(x, 2, z) < 0.22) {
                        c.set(x, y + 2, z, "lantern");
                    }
                }
            }
        }
        for (int i = 0; i < 8; i++) {
            double t = i * Math.PI / 4;
            c.beam(Math.cos(t) * 3.4, y - 7, Math.sin(t) * 3.4, Math.cos(t) * 8.6, y - 1, Math.sin(t) * 8.6, 0.6, 0.5, of(STRIPPED_DARK_OAK_WOOD));
        }
        int fx = (int) Math.floor(Math.cos(a) * 7.2);
        int fz = (int) Math.floor(Math.sin(a) * 7.2);
        c.disk(fx, fz, 0, 2.3, y, y, of(GOLD_BLOCK));
        c.disk(fx, fz, 0, 1.2, y, y, of(OCHRE_FROGLIGHT));
        for (int i = 0; i < 6; i++) {
            double t = a + (i + 1) * Math.PI * 2 / 7;
            c.light((int) (Math.cos(t) * 8), y + 3, (int) (Math.sin(t) * 8), 13);
        }
    }

    /** Un appui du parcours, selon le morceau. */
    private static void stone(Canvas c, Pad q) {
        if (q.look().equals("pont") || q.w() == 3 && isDock(q)) {
            return;
        }
        int x0 = q.x0();
        int z0 = q.z0();
        int y = q.y();
        double cx = (q.x0() + q.x1()) / 2.0;
        double cz = (q.z0() + q.z1()) / 2.0;
        int w = q.w();
        switch (q.look()) {
            case "pierre" -> {
                Skin s = dots(STONE, MOSSY_COBBLESTONE, ANDESITE, STONE);
                taper(c, cx, y - 1, cz, w / 2.0 + 0.1, 2 + w, s);
                c.fill(x0, y, z0, q.x1(), y, q.z1(), w == 3 ? of(GRASS_BLOCK) : dots(MOSS_BLOCK, MOSSY_COBBLESTONE, STONE_BRICKS));
                if (w == 3) {
                    c.fill((int) cx, y, (int) cz, (int) cx, y, (int) cz, MOSS_BLOCK);
                }
            }
            case "champignon" -> {
                boolean red = Noise.dot(x0, 1, z0) < 0.6;
                Material cap = red ? RED_MUSHROOM_BLOCK : BROWN_MUSHROOM_BLOCK;
                c.fill(x0, y, z0, q.x1(), y, q.z1(), (x, yy, z) -> data(red && Noise.dot(x, 3, z) < 0.2 ? WHITE_WOOL : cap));
                for (int a = -1; a <= w; a++) {
                    for (int b = -1; b <= w; b++) {
                        boolean corner = (a == -1 || a == w) && (b == -1 || b == w);
                        if ((a == -1 || a == w || b == -1 || b == w) && !corner) {
                            c.set(x0 + a, y - 1, z0 + b, cap);
                        }
                    }
                }
                int mx = (x0 + q.x1()) / 2;
                int mz = (z0 + q.z1()) / 2;
                int len = 5 + (int) (Noise.dot(z0, 2, x0) * 5);
                for (int k = 1; k <= len; k++) {
                    c.set(mx, y - k, mz, MUSHROOM_STEM);
                }
                c.set(mx + 1, y - 1, mz, SHROOMLIGHT);
                c.set(mx - 1, y - 1, mz, SHROOMLIGHT);
                taper(c, mx, y - len, mz, 1.6, 3, dots(DIRT, ROOTED_DIRT, STONE));
            }
            case "tronc" -> {
                int len = 6 + (int) (Noise.dot(x0, 2, z0) * 7);
                for (int x = x0; x <= q.x1(); x++) {
                    for (int z = z0; z <= q.z1(); z++) {
                        int k = len + (int) (Noise.dot(x, 5, z) * 3);
                        for (int i = 0; i < k; i++) {
                            c.set(x, y - i, z, i == 0 ? STRIPPED_SPRUCE_WOOD : w == 1 ? SPRUCE_LOG : DARK_OAK_LOG);
                        }
                        c.hang(x, y - k, z, 2 + (int) (Noise.dot(z, 5, x) * 3), HANGING_ROOTS);
                    }
                }
                if (w == 1) {
                    c.set(x0 + 1, y - 2, z0, SHROOMLIGHT);
                }
            }
            case "cerisier" -> {
                c.fill(x0, y, z0, q.x1(), y, q.z1(), w == 3 ? of(STRIPPED_CHERRY_WOOD) : of(CHERRY_PLANKS));
                c.leaves(cx, y - 1.4, cz, w / 2.0 + 1.6, 1.5, CHERRY_LEAVES);
                for (int i = 0; i < 4; i++) {
                    int x = i % 2 == 0 ? x0 - 1 : q.x1() + 1;
                    int z = i < 2 ? z0 - 1 : q.z1() + 1;
                    if (c.get(x, y - 1, z) == null) {
                        c.set(x, y - 1, z, CHERRY_LEAVES);
                    }
                }
                c.set((int) cx, y - 3, (int) cz, "lantern[hanging=true]");
            }
            case "ruine" -> {
                Skin s = dots(STONE_BRICKS, MOSSY_STONE_BRICKS, CRACKED_STONE_BRICKS, STONE_BRICKS);
                int len = 5 + (int) (Noise.dot(x0, 2, z0) * 6);
                for (int x = x0; x <= q.x1(); x++) {
                    for (int z = z0; z <= q.z1(); z++) {
                        int k = len + (int) (Noise.dot(x, 5, z) * 3);
                        for (int i = 0; i < k; i++) {
                            c.set(x, y - i, z, i == 0 ? of(CHISELED_STONE_BRICKS) : i == 1 ? of(POLISHED_ANDESITE) : s);
                        }
                    }
                }
                c.set(q.x1() + 1, y - 2, z0, "wall_torch[facing=east]");
                c.set(x0 - 1, y - 2, z0, "wall_torch[facing=west]");
            }
            case "goutte" -> {
                Skin s = dots(PRISMARINE_BRICKS, DARK_PRISMARINE, PRISMARINE);
                taper(c, cx, y - 1, cz, w / 2.0 + 0.1, 3, s);
                c.fill(x0, y, z0, q.x1(), y, q.z1(), w == 1 ? of(SEA_LANTERN) : of(PRISMARINE_BRICKS));
                c.set((int) Math.round(cx), y - 1, (int) Math.round(cz), SEA_LANTERN);
            }
            case "cristal" -> {
                taper(c, cx, y - 1, cz, w / 2.0 + 0.1, 5, dots(AMETHYST_BLOCK, BUDDING_AMETHYST, AMETHYST_BLOCK, CALCITE));
                c.fill(x0, y, z0, q.x1(), y, q.z1(), w == 1 ? of(PEARLESCENT_FROGLIGHT) : of(AMETHYST_BLOCK));
                c.light(x0, y - 7, z0, 12);
                c.light(x0 + 2, y - 1, z0 + 2, 10);
            }
            default -> {
                double a = Math.atan2(cz, cx);
                c.leaves(cx, y - 1.6, cz, 2.8, 1.7, OAK_LEAVES, AZALEA_LEAVES, FLOWERING_AZALEA_LEAVES);
                c.fill(x0, y, z0, q.x1(), y, q.z1(), STRIPPED_OAK_WOOD);
                c.beam(cx, y - 1, cz, cx - Math.cos(a) * 2.5, y - 2.6, cz - Math.sin(a) * 2.5, 0.8, 0.5, of(OAK_WOOD));
                c.set((int) cx, y - 4, (int) cz, "lantern[hanging=true]");
            }
        }
    }

    private static boolean isDock(Pad q) {
        return !q.look().equals("champignon") && !q.look().equals("pierre") && !q.look().equals("cerisier");
    }

    /** Un dessous en pointe. */
    private static void taper(Canvas c, double cx, int y, double cz, double r, int depth, Skin s) {
        for (int k = 0; k < depth; k++) {
            double q = r * (1 - k / (double) depth) + 0.15;
            for (int x = (int) Math.floor(cx - q); x <= Math.ceil(cx + q); x++) {
                for (int z = (int) Math.floor(cz - q); z <= Math.ceil(cz + q); z++) {
                    if (Math.max(Math.abs(x - cx), Math.abs(z - cz)) <= q && (k == 0 || Noise.dot(x, y - k, z) < 0.86)) {
                        c.set(x, y - k, z, s);
                    }
                }
            }
        }
    }

    // ───────────────────────────── Néon ─────────────────────────────

    private static final int STREET = 40;
    private static final Material[] GLOW = {MAGENTA_WOOL, DIAMOND_BLOCK, AMETHYST_BLOCK, LIGHT_BLUE_WOOL, ORANGE_WOOL, PINK_WOOL};
    private static final Material[] LAMP = {PEARLESCENT_FROGLIGHT, SEA_LANTERN, PEARLESCENT_FROGLIGHT, SEA_LANTERN, SHROOMLIGHT, VERDANT_FROGLIGHT};

    static Plan neon(Canvas c) {
        Plan p = new Plan();
        Course k = new Course(p, 77);
        double e = 0;
        double s = Math.PI / 2;
        double[] go = {e, s, e, -s, e, -s, e, s, e};
        String[] look = {"clim", "voiture", "enseigne", "grue", "drone", "verre", "antenne", "voiture"};
        int[][] rise = {{1, 0, 1, 0, 1}, {1, 1, 0, 1, 0}, {1, 0, 1, 1, 0, 1}, {1, 1, 0, 1, 1}, {0, 1, 1, -1, 1, 1}, {1, 1, 1, 0, 1, 1}, {1, -1, 1, 1, 1, 0, 1}, {1, 1, 0, 1, 1, 1}};
        double[] wide = {2.2, 2.4, 2.4, 2.6, 2.8, 2.5, 2.4, 2.6};
        k.start(-112, 0, 98, 7, -1.5, go[0]);
        for (int i = 0; i < 8; i++) {
            double dir = go[i];
            boolean x = Math.abs(Math.cos(dir)) > 0.5;
            for (int j = 0; j < rise[i].length; j++) {
                double zig = j % 2 == 0 ? 0.36 : -0.36;
                int a;
                int b;
                switch (look[i]) {
                    case "voiture" -> {
                        a = j % 2 == 0 ? 4 : 2;
                        b = 2;
                    }
                    case "enseigne" -> {
                        a = j % 2 == 0 ? 1 : 4;
                        b = j % 2 == 0 ? 4 : 1;
                    }
                    case "grue" -> {
                        a = 5;
                        b = 1;
                    }
                    case "drone", "clim" -> a = b = 2 + (j + 1) % 2 * (i == 0 ? 1 : 0);
                    case "antenne" -> a = b = 1;
                    default -> a = b = j % 3 == 1 ? 1 : 2;
                }
                k.jump(dir + zig, wide[i] + (rise[i][j] <= 0 ? 0.6 : 0), rise[i][j], x ? a : b, x ? b : a, look[i]);
            }
            k.stop(dir, 2.2, i % 2, 7, -1.5, i == 7 ? dir : go[i + 1], look[i]);
        }
        Stop end = k.stops.getLast();
        // Le dernier toit est l'arrivée : on ne repart pas
        k.pads.removeLast();
        p.steps.removeLast();
        Plan.Point last = p.points.removeLast();
        k.finish(end.x(), end.z(), 3.6, last.yaw());

        city(c, p, k);
        k.open(c);
        for (Stop q : k.stops) {
            roof(c, p, q, q == k.stops.getFirst(), q == end);
        }
        for (Pad q : k.pads) {
            boolean own = k.stops.stream().anyMatch(o -> Math.abs(q.cx() - o.x()) < o.r() + 0.6 && Math.abs(q.cz() - o.z()) < o.r() + 0.6);
            if (!own) {
                tile(c, p, q);
            }
        }
        Stop f = k.stops.getFirst();
        for (int i = 0; i < 8; i++) {
            p.starts.add(new Plan.Spot(f.x() - 1 - i / 4 * 1.8, f.y() + 1, f.z() + (i % 4 - 1.5) * 1.3, -90, 0));
        }
        for (int i = 1; i < p.points.size(); i++) {
            boolean fin = i == p.points.size() - 1;
            Plan.Point q = p.points.get(i);
            p.signs.add(new Plan.Sign(q.x(), q.y() + (fin ? 4.4 : 3.6), q.z(), 0, fin ? 2.6 : 1.8, fin ? "i_trophee" : "i_drapeau", fin ? 0xffd76a : 0xff5cf0, null, 50));
        }
        p.view = new Plan.Spot(end.x() - 40, end.y() + 30, end.z() + 30, -130, 30);
        return p;
    }

    /** La ville autour du parcours : rues, immeubles, enseignes. */
    private static void city(Canvas c, Plan p, Course k) {
        int cell = 27;
        for (int x = -238; x <= 238; x++) {
            for (int z = -150; z <= 150; z++) {
                int a = Math.floorMod(x + 13, cell);
                int b = Math.floorMod(z + 13, cell);
                boolean road = a < 7 || b < 7;
                if (!road) {
                    c.set(x, STREET, z, a == 7 || b == 7 || a == cell - 1 || b == cell - 1 ? SMOOTH_STONE : GRAY_CONCRETE);
                    continue;
                }
                boolean cross = a < 7 && b < 7;
                boolean line = !cross && (a == 3 && Math.floorMod(z, 6) < 3 || b == 3 && Math.floorMod(x, 6) < 3);
                boolean zebra = !cross && (a < 7 && (b == 8 || b == cell - 2) && a % 2 == 0 || b < 7 && (a == 8 || a == cell - 2) && b % 2 == 0);
                c.set(x, STREET, z, line ? YELLOW_CONCRETE : zebra ? WHITE_CONCRETE : BLACK_CONCRETE);
            }
        }
        for (int gx = -9; gx <= 9; gx++) {
            for (int gz = -6; gz <= 6; gz++) {
                double cx = gx * cell + 3.5;
                double cz = gz * cell + 3.5;
                int seed = gx * 31 + gz * 17;
                int hx = 6 + (int) (Noise.dot(gx, 1, gz) * 4);
                int hz = 6 + (int) (Noise.dot(gx, 2, gz) * 4);
                int x0 = (int) cx - hx;
                int x1 = (int) cx + hx;
                int z0 = (int) cz - hz;
                int z1 = (int) cz + hz;
                double tall = 74 + 58 * Math.pow(Noise.dot(gx, 3, gz), 1.4) + 26 * Math.exp(-(gx * gx * 0.02 + gz * gz * 0.09));
                int top = (int) tall;
                int over = k.over(x0, z0, x1, z1, 4);
                if (over < 9999) {
                    top = Math.min(top, over - 9);
                }
                boolean mine = false;
                for (Stop s : k.stops) {
                    if (x1 + 1 >= s.x() - s.r() - 1 && x0 - 1 <= s.x() + s.r() + 1 && z1 + 1 >= s.z() - s.r() - 1 && z0 - 1 <= s.z() + s.r() + 1) {
                        mine = true;
                    }
                }
                if (mine) {
                    top = Math.min(top, 62 + Math.floorMod(seed, 9));
                }
                tower(c, p, x0, z0, x1, z1, STREET + 1, top, seed, over < 9999 || Math.abs(gz) <= 2 && Math.abs(gx) <= 5);
                rooftop(c, p, x0, z0, x1, z1, top, seed);
            }
        }
        // Des voitures dans les rues et des lampadaires
        for (int i = 0; i < 150; i++) {
            boolean ew = i % 2 == 0;
            int g = (int) (Noise.dot(i, 1, 2) * 15) - 7;
            int lane = g * cell - 13 + (i % 4 < 2 ? 1 : 5);
            int at = (int) (Noise.dot(i, 2, 2) * (ew ? 440 : 270)) - (ew ? 220 : 135);
            Material body = new Material[]{RED_CONCRETE, WHITE_CONCRETE, BLUE_CONCRETE, YELLOW_CONCRETE, LIGHT_GRAY_CONCRETE}[i % 5];
            int way = i % 4 < 2 ? 1 : -1;
            for (int q = 0; q < 4; q++) {
                int x = ew ? at + q * way : lane;
                int z = ew ? lane : at + q * way;
                c.set(x, STREET + 1, z, q == 3 ? SEA_LANTERN : q == 0 ? REDSTONE_BLOCK : body);
                if (q == 1 || q == 2) {
                    c.set(x, STREET + 2, z, BLACK_STAINED_GLASS);
                }
            }
        }
    }

    /** Un immeuble creux : façade à fenêtres, certaines éclairées, coins au néon. */
    private static void tower(Canvas c, Plan p, int x0, int z0, int x1, int z1, int from, int top, int seed, boolean near) {
        int style = Math.floorMod(seed, 5);
        Material wall = new Material[]{BLACK_CONCRETE, GRAY_CONCRETE, DEEPSLATE_TILES, POLISHED_BLACKSTONE, CYAN_TERRACOTTA}[style];
        Material trim = new Material[]{GRAY_CONCRETE, BLACK_CONCRETE, POLISHED_DEEPSLATE, GRAY_CONCRETE, BLACK_CONCRETE}[style];
        Material lamp = LAMP[Math.floorMod(seed / 3, LAMP.length)];
        Material lamp2 = OCHRE_FROGLIGHT;
        BlockData glass = data(style % 2 == 0 ? BLACK_STAINED_GLASS : BLUE_STAINED_GLASS);
        for (int y = from; y <= top; y++) {
            int f = Math.floorMod(y - from, 5);
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z += x == x0 || x == x1 ? 1 : z1 - z0) {
                    int u = x == x0 || x == x1 ? z - z0 : x - x0;
                    int len = x == x0 || x == x1 ? z1 - z0 : x1 - x0;
                    boolean corner = (x == x0 || x == x1) && (z == z0 || z == z1);
                    BlockData d;
                    if (corner || y == top) {
                        d = data(trim);
                    } else if (style == 3 ? u % 4 == 0 : f == 0) {
                        d = data(wall);
                    } else if (style != 3 && u % 4 == 0 && style != 1) {
                        d = data(wall);
                    } else {
                        int room = style == 3 ? u / 4 * 31 + (y - from) / 5 : u / 4 * 31 + (y - from) / 5;
                        double v = Noise.dot(room + x * 0 + (x == x0 ? 7 : x == x1 ? 11 : z == z0 ? 13 : 17), y / 5, seed);
                        boolean on = v < 0.3;
                        d = on && (f == 2 || f == 3) ? data(v < 0.13 ? lamp2 : lamp) : f == 1 || f == 4 ? data(wall) : glass;
                        if (!on && d == glass) {
                            // Une pièce sombre derrière la vitre
                            int ix = x == x0 ? x + 1 : x == x1 ? x - 1 : x;
                            int iz = x == x0 || x == x1 ? z : z == z0 ? z + 1 : z - 1;
                            c.set(ix, y, iz, BLACK_CONCRETE);
                        }
                    }
                    c.set(x, y, z, d);
                    if (len == 0) {
                        break;
                    }
                }
            }
        }
        c.fill(x0, top, z0, x1, top, z1, dots(GRAY_CONCRETE, GRAY_CONCRETE_POWDER, GRAY_CONCRETE));
        for (int x = x0; x <= x1; x++) {
            c.set(x, top + 1, z0, trim);
            c.set(x, top + 1, z1, trim);
        }
        for (int z = z0; z <= z1; z++) {
            c.set(x0, top + 1, z, trim);
            c.set(x1, top + 1, z, trim);
        }
        if (near && top > 66) {
            BlockData g = data(GLOW[Math.floorMod(seed, GLOW.length)]);
            int low = Math.max(from + 12, top - 46);
            double t = 0.24;
            if (Math.floorMod(seed, 4) != 0) {
                p.glows.add(new Plan.Glow(x0 - t, low, z0 - t, t, top + 1.6 - low, t, g));
                p.glows.add(new Plan.Glow(x1 + 1, low, z1 + 1, t, top + 1.6 - low, t, g));
                p.glows.add(new Plan.Glow(x0 - t, low, z1 + 1, t, top + 1.6 - low, t, g));
                p.glows.add(new Plan.Glow(x1 + 1, low, z0 - t, t, top + 1.6 - low, t, g));
            }
            // Un seul bloc à peine plus large que le toit : on n'en voit que le tour
            p.glows.add(new Plan.Glow(x0 - t, top + 0.35, z0 - t, x1 - x0 + 1 + 2 * t, 0.3, z1 - z0 + 1 + 2 * t, g));
        }
    }

    /** Ce qui traîne sur un toit ordinaire. */
    private static void rooftop(Canvas c, Plan p, int x0, int z0, int x1, int z1, int top, int seed) {
        int x = (x0 + x1) / 2;
        int z = (z0 + z1) / 2;
        int y = top + 1;
        switch (Math.floorMod(seed, 4)) {
            case 0 -> {
                for (int i = 0; i < 3; i++) {
                    unit(c, x0 + 2 + i * 4, y, z0 + 3);
                }
                mast(c, x1 - 3, y, z1 - 3, 9 + Math.floorMod(seed, 7));
            }
            case 1 -> {
                for (int a = 0; a < 4; a++) {
                    c.fill(x + (a % 2) * 3 - 2, y, z + a / 2 * 3 - 2, x + (a % 2) * 3 - 2, y + 2, z + a / 2 * 3 - 2, SPRUCE_LOG);
                }
                c.disk(x - 0.5, z - 0.5, 0, 2.6, y + 3, y + 6, dots(SPRUCE_PLANKS, STRIPPED_SPRUCE_WOOD));
                c.disk(x - 0.5, z - 0.5, 0, 2.1, y + 7, y + 7, of(DARK_OAK_PLANKS));
                c.disk(x - 0.5, z - 0.5, 0, 1, y + 8, y + 8, of(DARK_OAK_PLANKS));
            }
            case 2 -> {
                c.fill(x - 3, y, z - 3, x + 3, y + 3, z + 3, GRAY_CONCRETE);
                c.fill(x - 3, y + 2, z - 3, x + 3, y + 2, z + 3, (a, b, d) -> data(LAMP[Math.floorMod(seed, LAMP.length)]));
                c.fill(x - 2, y + 4, z - 2, x + 2, y + 5, z + 2, BLACK_CONCRETE);
                mast(c, x, y + 6, z, 14);
            }
            default -> {
                unit(c, x - 3, y, z);
                unit(c, x + 1, y, z + 2);
                c.fill(x0 + 1, y, z1 - 2, x0 + 4, y + 2, z1 - 1, LIGHT_GRAY_CONCRETE);
                c.set(x0 + 5, y, z1 - 2, SEA_LANTERN);
            }
        }
    }

    private static void unit(Canvas c, int x, int y, int z) {
        c.fill(x, y, z, x + 1, y + 1, z + 1, LIGHT_GRAY_CONCRETE);
        for (int a = 0; a < 2; a++) {
            for (int b = 0; b < 2; b++) {
                c.set(x + a, y + 2, z + b, "iron_trapdoor[half=bottom,open=false]");
            }
        }
    }

    private static void mast(Canvas c, int x, int y, int z, int h) {
        for (int i = 0; i < h; i++) {
            c.set(x, y + i, z, i < 3 ? data(IRON_BLOCK) : data("iron_bars"));
        }
        c.set(x, y + h, z, REDSTONE_BLOCK);
        c.light(x, y + h + 1, z, 9);
    }

    /** Un toit du parcours : l'immeuble dessous, le marquage, l'enseigne. */
    private static void roof(Canvas c, Plan p, Stop s, boolean first, boolean end) {
        int x0 = (int) Math.floor(s.x() - s.r());
        int z0 = (int) Math.floor(s.z() - s.r());
        int x1 = x0 + 14;
        int z1 = z0 + 14;
        int y = s.y();
        int seed = s.part() * 7 + 2;
        tower(c, p, x0, z0, x1, z1, STREET + 1, y, seed, true);
        // Pas de rebord : on court et on saute
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
                c.set(x, y + 1, z, (BlockData) null);
                c.set(x, y, z, edge ? data(GRAY_CONCRETE) : data(Math.floorMod(x + z, 5) == 0 && Noise.dot(x, 1, z) < 0.3 ? GRAY_CONCRETE : BLACK_CONCRETE));
            }
        }
        int cx = (int) Math.floor(s.x());
        int cz = (int) Math.floor(s.z());
        Material ink = end ? GOLD_BLOCK : first ? CYAN_CONCRETE : MAGENTA_CONCRETE;
        c.disk(cx, cz, 3.4, 4.4, y, y, of(ink));
        if (end) {
            // Une piste d'hélicoptère
            c.disk(cx, cz, 5.2, 6, y, y, of(OCHRE_FROGLIGHT));
            c.fill(cx - 2, y, cz - 2, cx - 2, y, cz + 2, WHITE_CONCRETE);
            c.fill(cx + 2, y, cz - 2, cx + 2, y, cz + 2, WHITE_CONCRETE);
            c.fill(cx - 1, y, cz, cx + 1, y, cz, WHITE_CONCRETE);
        } else {
            c.disk(cx, cz, 0, 1.2, y, y, of(first ? SEA_LANTERN : PEARLESCENT_FROGLIGHT));
        }
        // Des flèches lumineuses vers la suite
        if (!end) {
            int dx = (int) Math.round(Math.cos(s.out()));
            int dz = (int) Math.round(Math.sin(s.out()));
            for (int i = 0; i < 2; i++) {
                int t = 5 + i;
                for (int w = -1; w <= 1; w++) {
                    c.set(cx + dx * (t - Math.abs(w)) - dz * w, y, cz + dz * (t - Math.abs(w)) + dx * w, i == 0 ? ink : ink);
                }
            }
        }
        // Le mobilier, dans les coins que le chemin ne prend pas
        double in = s.in() + Math.PI;
        for (int i = 0; i < 4; i++) {
            int sx = i % 2 == 0 ? -1 : 1;
            int sz = i < 2 ? -1 : 1;
            boolean busy = Math.cos(in) * sx + Math.sin(in) * sz > 1.2 || Math.cos(s.out()) * sx + Math.sin(s.out()) * sz > 1.2;
            if (busy) {
                continue;
            }
            int bx = cx + sx * 6 - (sx > 0 ? 1 : 0);
            int bz = cz + sz * 6 - (sz > 0 ? 1 : 0);
            switch (Math.floorMod(i + s.part(), 3)) {
                case 0 -> unit(c, bx, y + 1, bz);
                case 1 -> mast(c, bx, y + 1, bz, 7 + s.part());
                default -> {
                    c.fill(bx, y + 1, bz, bx + 1, y + 1, bz + 1, POLISHED_DEEPSLATE);
                    c.set(bx, y + 2, bz, LAMP[s.part() % LAMP.length]);
                }
            }
        }
        for (int i = 0; i < 4; i++) {
            c.light(cx + (i % 2 == 0 ? -5 : 5), y + 4, cz + (i < 2 ? -5 : 5), 11);
        }
        c.light(cx, y + 4, cz, 11);
    }

    /** Un appui entre deux toits. */
    private static void tile(Canvas c, Plan p, Pad q) {
        int x0 = q.x0();
        int x1 = q.x1();
        int z0 = q.z0();
        int z1 = q.z1();
        int y = q.y();
        int n = Math.floorMod(x0 * 7 + z0 * 3, 6);
        BlockData g = data(GLOW[n]);
        double t = 0.14;
        switch (q.look()) {
            case "clim" -> {
                c.fill(x0, y - 1, z0, x1, y - 1, z1, LIGHT_GRAY_CONCRETE);
                c.fill(x0, y, z0, x1, y, z1, (x, yy, z) -> data(x == x0 || x == x1 || z == z0 || z == z1 ? GRAY_CONCRETE : IRON_BLOCK));
                c.fill((x0 + x1) / 2, STREET + 1, (z0 + z1) / 2, (x0 + x1) / 2, y - 2, (z0 + z1) / 2, (x, yy, z) -> data(yy % 9 == 0 ? LAMP[n] : POLISHED_DEEPSLATE));
                edges(p, x0, y + 0.35, z0, x1, z1, t, g);
            }
            case "voiture" -> {
                // Une voiture volante : coque, vitres, réacteurs
                boolean ew = q.w() > q.d();
                Material body = new Material[]{WHITE_CONCRETE, RED_CONCRETE, YELLOW_CONCRETE, BLUE_CONCRETE, LIGHT_GRAY_CONCRETE, ORANGE_CONCRETE}[n];
                c.fill(x0, y, z0, x1, y, z1, body);
                c.fill(x0, y - 1, z0, x1, y - 1, z1, BLACK_CONCRETE);
                if (ew || q.w() == q.d()) {
                    c.fill(x0 - 1, y - 1, z0, x0 - 1, y - 1, z1, REDSTONE_BLOCK);
                    c.fill(x1 + 1, y - 1, z0, x1 + 1, y - 1, z1, SEA_LANTERN);
                } else {
                    c.fill(x0, y - 1, z0 - 1, x1, y - 1, z0 - 1, REDSTONE_BLOCK);
                    c.fill(x0, y - 1, z1 + 1, x1, y - 1, z1 + 1, SEA_LANTERN);
                }
                p.glows.add(new Plan.Glow(x0 + 0.1, y - 1.25, z0 + 0.1, q.w() - 0.2, 0.25, q.d() - 0.2, g));
            }
            case "enseigne" -> {
                // Un panneau lumineux vertical, sur son mât
                c.fill(x0, y - 4, z0, x1, y, z1, (x, yy, z) -> yy == y || yy == y - 4 ? data(GRAY_CONCRETE) : data(BLACK_CONCRETE));
                int mx = (x0 + x1) / 2;
                int mz = (z0 + z1) / 2;
                c.fill(mx, STREET + 1, mz, mx, y - 5, mz, POLISHED_DEEPSLATE);
                boolean ew = q.w() > q.d();
                for (int side = 0; side < 2; side++) {
                    double gap = 0.06;
                    if (ew) {
                        p.glows.add(new Plan.Glow(x0 + 0.2, y - 2.8, side == 0 ? z0 - gap : z1 + 1, q.w() - 0.4, 0.3, gap, g));
                        p.glows.add(new Plan.Glow(x0 + 0.2, y - 1.4, side == 0 ? z0 - gap : z1 + 1, (q.w() - 0.4) * 0.62, 0.3, gap, data(WHITE_CONCRETE)));
                    } else {
                        p.glows.add(new Plan.Glow(side == 0 ? x0 - gap : x1 + 1, y - 2.8, z0 + 0.2, gap, 0.3, q.d() - 0.4, g));
                        p.glows.add(new Plan.Glow(side == 0 ? x0 - gap : x1 + 1, y - 1.4, z0 + 0.2, gap, 0.3, (q.d() - 0.4) * 0.62, data(WHITE_CONCRETE)));
                    }
                }
                edges(p, x0, y + 0.35, z0, x1, z1, t, g);
            }
            case "grue" -> {
                c.fill(x0, y, z0, x1, y, z1, (x, yy, z) -> data(Math.floorMod(x + z, 2) == 0 ? YELLOW_CONCRETE : BLACK_CONCRETE));
                for (int i = 0; i < 2; i++) {
                    int x = i == 0 ? x0 : x1;
                    int z = i == 0 ? z0 : z1;
                    for (int k = 1; k <= 12; k++) {
                        c.set(x, y - k, z, k == 12 ? data("lantern[hanging=true]") : data("iron_chain"));
                    }
                }
                edges(p, x0, y + 0.35, z0, x1, z1, t, data(ORANGE_CONCRETE));
            }
            case "drone" -> {
                c.fill(x0, y, z0, x1, y, z1, GRAY_CONCRETE);
                c.fill(x0, y - 1, z0, x1, y - 1, z1, BLACK_CONCRETE);
                for (int i = 0; i < 4; i++) {
                    int x = i % 2 == 0 ? x0 - 1 : x1 + 1;
                    int z = i < 2 ? z0 - 1 : z1 + 1;
                    c.set(x, y - 1, z, i % 2 == 0 ? SEA_LANTERN : PEARLESCENT_FROGLIGHT);
                    c.set(x, y - 2, z, "end_rod[facing=down]");
                }
                edges(p, x0, y + 0.35, z0, x1, z1, t, g);
            }
            case "antenne" -> {
                for (int k = 0; k < 16; k++) {
                    c.set(x0, y - k, z0, k == 0 ? data(LAMP[n]) : k < 3 ? data(IRON_BLOCK) : k % 5 == 0 ? data(GRAY_CONCRETE) : data("iron_bars"));
                }
                c.set(x0, y - 16, z0, REDSTONE_BLOCK);
                edges(p, x0, y + 0.35, z0, x1, z1, t, g);
            }
            default -> {
                Material glass = new Material[]{MAGENTA_STAINED_GLASS, CYAN_STAINED_GLASS, PURPLE_STAINED_GLASS, LIGHT_BLUE_STAINED_GLASS, ORANGE_STAINED_GLASS, LIME_STAINED_GLASS}[n];
                c.fill(x0, y, z0, x1, y, z1, glass);
                c.fill(x0, y - 1, z0, x1, y - 1, z1, LAMP[n]);
                edges(p, x0, y - 0.65, z0, x1, z1, t, g);
            }
        }
        c.light(x0, y + 3, z0, 11);
        c.light(x1 + 2, y - 2, z1 + 2, 9);
    }

    /** Un liseré lumineux autour d'un appui. */
    private static void edges(Plan p, int x0, double y, int z0, int x1, int z1, double t, BlockData g) {
        p.glows.add(new Plan.Glow(x0 - t, y, z0 - t, x1 - x0 + 1 + 2 * t, 0.3, z1 - z0 + 1 + 2 * t, g));
    }
}
