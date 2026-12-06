package fr.slipers.xsmp.claim;

import org.bukkit.Axis;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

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

    // ───────────────────────────── L'autel brisé ─────────────────────────────

    /** Hauteur restante de chaque pilier quand l'autel est brisé (nord, est, sud, ouest). */
    public static final int[] RUIN_HEIGHTS = {2, 1, 3, 0};
    /** Sens où bascule chaque pilier (le long du bord du disque). */
    public static final int[][] FALL = {{-1, 0}, {0, -1}, {1, 0}, {0, 1}};

    /** Un bloc des ruines ; {@code axis} couche les morceaux de pilier tombés (null sinon). */
    public record RuinPiece(int dx, int dy, int dz, Material material, Axis axis) {
    }

    /** Le sol usé : cuivre oxydé, quartz fendu de calcite, un peu de mousse. Le socle et la magnétite ne bougent pas. */
    public static Material ruinFloor(int dx, int dz) {
        Material m = floor(dx, dz);
        int h = Math.floorMod(dx * 7 + dz * 13 + dx * dz * 3, 11);
        return switch (m) {
            case WAXED_COPPER_BLOCK -> Material.WAXED_OXIDIZED_COPPER;
            case WAXED_CUT_COPPER -> h % 2 == 0 ? Material.WAXED_OXIDIZED_CUT_COPPER : Material.WAXED_WEATHERED_CUT_COPPER;
            case WAXED_CHISELED_COPPER -> Material.WAXED_OXIDIZED_CHISELED_COPPER;
            case QUARTZ_BRICKS -> h < 3 ? Material.CALCITE : Material.QUARTZ_BRICKS;
            case SMOOTH_QUARTZ -> h < 2 ? Material.MOSS_BLOCK : h < 5 ? Material.CALCITE : Material.SMOOTH_QUARTZ;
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

    /** Tous les blocs de l'autel brisé, y compris l'air là où les piliers se sont rompus. */
    public static List<RuinPiece> ruins() {
        List<RuinPiece> list = new ArrayList<>();
        Set<Integer> used = new HashSet<>();
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                if (inDisc(dx, dz)) {
                    list.add(new RuinPiece(dx, 0, dz, ruinFloor(dx, dz), null));
                }
            }
        }
        list.add(new RuinPiece(0, 1, 0, Material.LODESTONE, null));
        used.add(cell(0, 0));
        for (int i = 0; i < PILLARS.length; i++) {
            int[] p = PILLARS[i];
            used.add(cell(p[0], p[1]));
            for (int dy = 1; dy <= BULB_HEIGHT; dy++) {
                list.add(new RuinPiece(p[0], dy, p[1], dy <= RUIN_HEIGHTS[i] ? Material.QUARTZ_PILLAR : Material.AIR, null));
            }
            for (RuinPiece f : fallenPieces(i)) {
                list.add(f);
                used.add(cell(f.dx(), f.dz()));
            }
        }
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                boolean dais = Math.abs(dx) <= 1 && Math.abs(dz) <= 1;
                if (inDisc(dx, dz) && !dais && !used.contains(cell(dx, dz)) && Math.floorMod(dx * 5 + dz * 11 + dx * dz, 9) == 0) {
                    list.add(new RuinPiece(dx, 1, dz, Material.MOSS_CARPET, null));
                }
            }
        }
        return list;
    }

    private static int cell(int dx, int dz) {
        return (dx + 32) * 64 + dz + 32;
    }
}
