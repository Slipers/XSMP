package fr.slipers.xsmp.rig;

/**
 * Ce que fait une créature à cet instant, pour l'animer. {@code t} : secondes depuis son apparition ; {@code walk} :
 * distance parcourue (blocs) ; {@code pace} : 0 immobile, 1 en marche ; {@code act} : geste en cours ("" : aucun) et
 * {@code at} : secondes depuis son début ; {@code look}, {@code pitch} : vers où elle regarde par rapport à son corps ;
 * {@code rage} : deuxième phase ; {@code dying} : secondes depuis sa mort (-1 : en vie).
 */
public record Frame(double t, double walk, double pace, String act, double at, float look, float pitch, boolean rage, double dying) {

    public static Frame idle(double t) {
        return new Frame(t, 0, 0, "", 0, 0, 0, false, -1);
    }

    public static Frame act(double t, String act, double at) {
        return new Frame(t, 0, 0, act, at, 0, 0, false, -1);
    }

    /** L'animation d'un modèle : remplit la posture pour cet instant. */
    @FunctionalInterface
    public interface Animator {
        void pose(Pose p, Frame f);
    }
}
