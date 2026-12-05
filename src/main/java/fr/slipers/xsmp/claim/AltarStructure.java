package fr.slipers.xsmp.claim;

import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;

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
}
