package fr.slipers.xsmp.minigame;

import org.bukkit.block.data.BlockData;

import java.util.ArrayList;
import java.util.List;

/** Ce qu'il faut savoir d'une map pour y jouer : départs, sols qui se cassent, points de passage, anneaux, chemin du fantôme. */
final class Plan {

    /** Un endroit et vers où l'on regarde. */
    record Spot(double x, double y, double z, float yaw, float pitch) {
        static Spot toward(double x, double y, double z, double tx, double tz) {
            return new Spot(x, y, z, (float) Math.toDegrees(Math.atan2(-(tx - x), tz - z)), 0);
        }
    }

    /** Un bloc d'un sol qui se casse ; {@code under} : celui d'en dessous, qui part avec lui (TNT Run ; null : aucun). */
    record Cell(int x, int z, BlockData data, BlockData under) {
    }

    /** Un sol qui se casse, à cette hauteur (les joueurs marchent un bloc au-dessus). */
    record Floor(int y, List<Cell> cells) {
    }

    /** Un point de passage du parkour : on y revient en tombant plus bas que {@code low}. */
    record Point(double x, double y, double z, double r, float yaw, double low) {
    }

    /** Un anneau de la course en élytres, traversé dans la direction ({@code dx}, {@code dy}, {@code dz}). */
    record Ring(double x, double y, double z, double dx, double dy, double dz, double r) {
    }

    /** Un appui du parkour : son dessus, au milieu. {@code run} : atteint en courant (pas de saut). */
    record Step(double x, double y, double z, boolean run) {
    }

    final List<Spot> starts = new ArrayList<>();
    final List<Floor> floors = new ArrayList<>();
    final List<Point> points = new ArrayList<>();
    final List<Ring> rings = new ArrayList<>();
    /** Parkour : tous les appuis dans l'ordre. */
    final List<Step> steps = new ArrayList<>();
    /** Plus bas : éliminé (sols), ou ramené au dernier point (courses). */
    double low;
    /** Où regarder la partie de haut (éliminés), et le milieu de la map. */
    Spot view;
    /** Panneaux lumineux dans la map : endroit, taille, et ce qu'ils montrent. */
    final List<Sign> signs = new ArrayList<>();

    /** Des blocs allongés qui brillent (néons) : coin, tailles, matière. */
    final List<Glow> glows = new ArrayList<>();

    record Glow(double x, double y, double z, double w, double h, double d, BlockData data) {
    }

    /** Une image du kit des menus affichée dans la map ({@code spin} : degrés par seconde). */
    record Sign(double x, double y, double z, float yaw, double unit, String image, int color, String text, double spin) {
    }
}
