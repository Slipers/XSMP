package fr.slipers.xsmp.claim;

import org.bukkit.Axis;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Plan de l'Observatoire du Géomètre, l'autel du rituel des claims : un disque de 11 blocs de large en quartz, une rose
 * des vents en cuivre (bras nord plus clair), un socle d'améthyste, la magnétite au centre et quatre piliers de quartz
 * surmontés d'une ampoule de cuivre aux points cardinaux. Positions relatives au centre du sol (dy = 0 = le sol).
 */
public final class AltarStructure {

    /** Demi-largeur du disque. */
    public static final int RADIUS = 5;
    /** dx² + dz² maximum d'une case du disque (un rond de 11 de large). */
    public static final int DISC = 30;
    /** Hauteur vidée au-dessus du sol (arbres, terrain). */
    public static final int CLEAR_HEIGHT = 8;
    /** Profondeur max des fondations sous le sol (jusqu'au premier bloc plein). */
    public static final int FOUNDATION_DEPTH = 8;
    /** Hauteur de l'ampoule au sommet des piliers. */
    public static final int BULB_HEIGHT = 4;
    /** Piliers dans l'ordre où ils s'éveillent pendant le rituel : nord, est, sud, ouest. */
    public static final int[][] PILLARS = {{0, -RADIUS}, {RADIUS, 0}, {0, RADIUS}, {-RADIUS, 0}};

    /** Un bloc du plan. */
    public record Piece(int dx, int dy, int dz, Material material) {
    }

    private AltarStructure() {
    }

    public static boolean inDisc(int dx, int dz) {
        return dx * dx + dz * dz <= DISC;
    }

    /** Bloc du sol à cette case (le disque doit la contenir). */
    public static Material floor(int dx, int dz) {
        int ax = Math.abs(dx);
        int az = Math.abs(dz);
        if (ax == 0 && az == 0) {
            return Material.CHISELED_QUARTZ_BLOCK;
        }
        if (ax <= 1 && az <= 1) {
            return Material.AMETHYST_BLOCK;
        }
        int d = Math.max(ax, az);
        if ((dx == 0 || dz == 0) && d <= 4) {
            // Bras de la rose des vents ; le nord (z négatif) ressort
            return dx == 0 && dz < 0 ? Material.WAXED_COPPER_BLOCK : Material.WAXED_CUT_COPPER;
        }
        if (ax == az && ax <= 3) {
            return ax == 3 ? Material.WAXED_CHISELED_COPPER : Material.WAXED_CUT_COPPER;
        }
        return dx * dx + dz * dz > 20 ? Material.SMOOTH_QUARTZ : Material.QUARTZ_BRICKS;
    }

    /** Tous les blocs de l'autel (sans le vide au-dessus ni les fondations). */
    public static List<Piece> pieces() {
        List<Piece> list = new ArrayList<>();
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                if (inDisc(dx, dz)) {
                    list.add(new Piece(dx, 0, dz, floor(dx, dz)));
                }
            }
        }
        list.add(new Piece(0, 1, 0, Material.LODESTONE));
        for (int[] p : PILLARS) {
            for (int dy = 1; dy < BULB_HEIGHT; dy++) {
                list.add(new Piece(p[0], dy, p[1], Material.QUARTZ_PILLAR));
            }
            list.add(new Piece(p[0], BULB_HEIGHT, p[1], Material.WAXED_COPPER_BULB));
        }
        return list;
    }
    // ───────────────────────────── L'autel usé ─────────────────────────────

    /** Usure finale : l'autel est mort, ses ruines ne sont plus qu'un décor. */
    public static final int MAX_WEAR = 4;
    /** Hauteur restante de chaque pilier quand l'autel est brisé (nord, est, sud, ouest). */
    public static final int[] RUIN_HEIGHTS = {2, 1, 3, 0};
    /** Hauteur des moignons à chaque cran d'usure, du 1er (brisé) au 4e (mort) : ils s'effritent peu à peu. */
    private static final int[][] STUBS = {RUIN_HEIGHTS, {2, 1, 2, 0}, {1, 1, 1, 0}, {0, 0, 1, 0}};
    /** Sens où bascule chaque pilier (le long du bord du disque). */
    public static final int[][] FALL = {{-1, 0}, {0, -1}, {1, 0}, {0, 1}};

    /** Un bloc des ruines ; {@code axis} couche les morceaux de pilier tombés (null sinon). */
    public record RuinPiece(int dx, int dy, int dz, Material material, Axis axis) {
    }

    private static int clamp(int wear) {
        return Math.max(1, Math.min(MAX_WEAR, wear));
    }

    /** Hauteur du moignon de ce pilier à ce cran d'usure (1 à 4). */
    public static int stub(int pillar, int wear) {
        return STUBS[clamp(wear) - 1][pillar];
    }

    /** Le sol de l'autel brisé (1er cran). */
    public static Material ruinFloor(int dx, int dz) {
        return wornFloor(dx, dz, 1);
    }

    /**
     * Le sol à ce cran d'usure : le cuivre s'oxyde puis se descelle (terre battue), le quartz se fend (calcite), la mousse
     * et l'herbe gagnent. Le socle d'améthyste se ternit (tuf) quand l'autel est épuisé, le cœur se fend quand il meurt.
     */
    public static Material wornFloor(int dx, int dz, int wear) {
        Material m = floor(dx, dz);
        if (wear <= 0) {
            return m;
        }
        int w = clamp(wear);
        int h = Math.floorMod(dx * 7 + dz * 13 + dx * dz * 3, 11);
        return switch (m) {
            case CHISELED_QUARTZ_BLOCK -> w >= 4 ? Material.CALCITE : m;
            case AMETHYST_BLOCK -> w >= 3 && Math.abs(dx) == 1 && Math.abs(dz) == 1 ? Material.TUFF : m;
            case WAXED_COPPER_BLOCK -> w >= 4 && h < 4 ? Material.MOSS_BLOCK : Material.WAXED_OXIDIZED_COPPER;
            case WAXED_CUT_COPPER -> switch (w) {
                case 1 -> h % 2 == 0 ? Material.WAXED_OXIDIZED_CUT_COPPER : Material.WAXED_WEATHERED_CUT_COPPER;
                case 2 -> Material.WAXED_OXIDIZED_CUT_COPPER;
                case 3 -> h < 2 ? Material.COARSE_DIRT : Material.WAXED_OXIDIZED_CUT_COPPER;
                default -> h < 3 ? Material.COARSE_DIRT : h < 5 ? Material.MOSS_BLOCK : Material.WAXED_OXIDIZED_CUT_COPPER;
            };
            case WAXED_CHISELED_COPPER -> w >= 4 && h < 5 ? Material.MOSS_BLOCK : Material.WAXED_OXIDIZED_CHISELED_COPPER;
            case QUARTZ_BRICKS -> switch (w) {
                case 1 -> h < 3 ? Material.CALCITE : m;
                case 2 -> h < 1 ? Material.MOSS_BLOCK : h < 5 ? Material.CALCITE : m;
                case 3 -> h < 2 ? Material.MOSS_BLOCK : h < 6 ? Material.CALCITE : m;
                default -> h < 3 ? Material.MOSS_BLOCK : h < 5 ? Material.COARSE_DIRT : h < 8 ? Material.CALCITE : m;
            };
            case SMOOTH_QUARTZ -> switch (w) {
                case 1 -> h < 2 ? Material.MOSS_BLOCK : h < 5 ? Material.CALCITE : m;
                case 2 -> h < 3 ? Material.MOSS_BLOCK : h < 7 ? Material.CALCITE : m;
                case 3 -> h < 3 ? Material.MOSS_BLOCK : h < 5 ? Material.GRASS_BLOCK : h < 8 ? Material.CALCITE : m;
                default -> h < 4 ? Material.MOSS_BLOCK : h < 7 ? Material.GRASS_BLOCK : h < 9 ? Material.CALCITE : m;
            };
            default -> m;
        };
    }

    /** Où se couche le k-ième morceau tombé de ce pilier (au sol, dy = 1), ramené dans le disque. */
    public static int[] fallen(int pillar, int k) {
        int[] p = PILLARS[pillar];
        int dx = p[0] + FALL[pillar][0] * (k + 1);
        int dz = p[1] + FALL[pillar][1] * (k + 1);
        while (!inDisc(dx, dz)) {
            dx -= Integer.signum(p[0]);
            dz -= Integer.signum(p[1]);
        }
        return new int[]{dx, dz};
    }

    /** Les morceaux tombés de ce pilier, couchés au sol (le plus haut, l'ampoule oxydée, roule le plus loin). */
    public static List<RuinPiece> fallenPieces(int pillar) {
        List<RuinPiece> list = new ArrayList<>();
        int h = RUIN_HEIGHTS[pillar];
        Axis axis = FALL[pillar][0] != 0 ? Axis.X : Axis.Z;
        for (int k = 0; k < BULB_HEIGHT - h; k++) {
            int[] f = fallen(pillar, k);
            boolean bulb = h + 1 + k == BULB_HEIGHT;
            list.add(new RuinPiece(f[0], 1, f[1], bulb ? Material.WAXED_OXIDIZED_COPPER_BULB : Material.QUARTZ_PILLAR, bulb ? null : axis));
        }
        return list;
    }

    /** Les éclats du moignon de ce pilier qui s'est effrité depuis la brisure (des dalles de quartz, vers le centre). */
    public static List<RuinPiece> rubble(int pillar, int wear) {
        List<RuinPiece> list = new ArrayList<>();
        int[] p = PILLARS[pillar];
        int lost = RUIN_HEIGHTS[pillar] - stub(pillar, wear);
        for (int k = 1; k <= lost; k++) {
            list.add(new RuinPiece(p[0] - Integer.signum(p[0]) * k, 1, p[1] - Integer.signum(p[1]) * k, Material.QUARTZ_SLAB, null));
        }
        return list;
    }

    /** Une toile d'araignée sur ce moignon ? (l'autel épuisé, puis mort) */
    private static boolean cobweb(int pillar, int w) {
        return (w == 3 && (pillar == 0 || pillar == 2)) || (w == 4 && pillar == 2);
    }

    /** Sur le socle : rien tant que l'autel vit (les offrandes s'y posent) ; mort, des bourgeons d'améthyste y percent. */
    private static Material daisTop(int dx, int dz, int w) {
        if (w < MAX_WEAR) {
            return Material.AIR;
        }
        if (dx == 1 && dz == 0) {
            return Material.SMALL_AMETHYST_BUD;
        }
        return dx == 0 && dz == -1 ? Material.MEDIUM_AMETHYST_BUD : Material.AIR;
    }

    /** Ce qui pousse sur une case libre du disque : la mousse d'abord, puis herbe, fougères et fleurs sur la terre. */
    private static Material growth(int dx, int dz, int w, Material ground) {
        int g = Math.floorMod(dx * 5 + dz * 11 + dx * dz, 9);
        int v = Math.floorMod(dx * 3 + dz * 7 + dx * dz * 5, 7);
        boolean soil = ground == Material.MOSS_BLOCK || ground == Material.GRASS_BLOCK || ground == Material.COARSE_DIRT;
        if (soil) {
            if (w == 2 && v == 1 || w == 3 && (v == 1 || v == 5) || w >= 4 && (v == 1 || v == 5 || v == 6)) {
                return Material.SHORT_GRASS;
            }
            if (w >= 3 && v == 4) {
                return Material.FERN;
            }
            if (w >= 4 && v == 2) {
                return Material.WILDFLOWERS;
            }
        }
        boolean carpet = switch (w) {
            case 1 -> g == 0;
            case 2 -> g == 0 || g == 4;
            case 3 -> g == 0 || g == 4 || g == 7;
            default -> g == 0 || g == 4 || g == 7 || g == 2;
        };
        return carpet ? Material.MOSS_CARPET : Material.AIR;
    }

    /** Tous les blocs de l'autel brisé (1er cran). */
    public static List<RuinPiece> ruins() {
        return worn(1);
    }

    /**
     * Tous les blocs de l'autel à ce cran d'usure (1 = brisé, 2 = usé, 3 = épuisé, 4 = mort) : le sol, chaque case juste
     * au-dessus du disque (morceaux tombés, éclats, végétation ou air) et les piliers. Le socle reste libre (sauf la
     * magnétite) tant que l'autel vit ; à sa mort, la magnétite a disparu.
     */
    public static List<RuinPiece> worn(int wear) {
        int w = clamp(wear);
        List<RuinPiece> list = new ArrayList<>();
        Map<Integer, RuinPiece> above = new LinkedHashMap<>();
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                if (inDisc(dx, dz)) {
                    list.add(new RuinPiece(dx, 0, dz, wornFloor(dx, dz, w), null));
                }
            }
        }
        above.put(cell(0, 0), new RuinPiece(0, 1, 0, w >= MAX_WEAR ? Material.AIR : Material.LODESTONE, null));
        for (int i = 0; i < PILLARS.length; i++) {
            int[] p = PILLARS[i];
            int h = stub(i, w);
            for (int dy = 1; dy <= BULB_HEIGHT; dy++) {
                Material m = dy <= h ? Material.QUARTZ_PILLAR : dy == h + 1 && cobweb(i, w) ? Material.COBWEB : Material.AIR;
                RuinPiece piece = new RuinPiece(p[0], dy, p[1], m, null);
                if (dy == 1) {
                    above.put(cell(p[0], p[1]), piece);
                } else {
                    list.add(piece);
                }
            }
            for (RuinPiece f : fallenPieces(i)) {
                above.put(cell(f.dx(), f.dz()), f);
            }
            for (RuinPiece r : rubble(i, w)) {
                above.put(cell(r.dx(), r.dz()), r);
            }
        }
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                if (!inDisc(dx, dz) || above.containsKey(cell(dx, dz))) {
                    continue;
                }
                boolean dais = Math.abs(dx) <= 1 && Math.abs(dz) <= 1;
                Material m = dais ? daisTop(dx, dz, w) : growth(dx, dz, w, wornFloor(dx, dz, w));
                above.put(cell(dx, dz), new RuinPiece(dx, 1, dz, m, null));
            }
        }
        list.addAll(above.values());
        return list;
    }

    private static int cell(int dx, int dz) {
        return (dx + 32) * 64 + dz + 32;
    }
}
