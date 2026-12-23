package fr.slipers.xsmp.rig;

import static fr.slipers.xsmp.rig.Ease.key;
import static fr.slipers.xsmp.rig.Ease.sin;

/**
 * Les émotes, jouées par le double d'un joueur. {@code act} : laquelle ; {@code at} : secondes depuis son début ; {@code t} : le
 * temps du serveur, le même pour tous (deux danseurs côte à côte sont en rythme). Deux temps par seconde.
 */
public final class EmoteAnims {

    /** Durée du salut, en secondes. */
    public static final double WAVE = 2.8;

    private EmoteAnims() {
    }

    static void pose(Pose p, Frame f) {
        double k = key(f.at(), 0, 0, 0.3, 1);
        p.rot("head", f.pitch() * -0.6, f.look() * -0.8, 0);
        switch (f.act()) {
            case "saluer" -> wave(p, f.at());
            case "danser" -> groove(p, f.t() * 2, k);
            case "robot" -> robot(p, f.t() * 2, k);
            case "cosaque" -> cossack(p, f.t() * 2, k);
            case "applaudir" -> clap(p, f.t(), k);
            case "asseoir" -> sit(p, f.t(), k);
            default -> {
                // Debout, il respire
                p.rot("arm_r", 1.5 * sin(f.t() * 0.3), 0, 3 + sin(f.t() * 0.3)).rot("arm_l", -1.5 * sin(f.t() * 0.3), 0, -3 - sin(f.t() * 0.3));
                p.rot("fore_r", 6, 0, 0).rot("fore_l", 6, 0, 0);
            }
        }
    }

    /** Plie les deux genoux pour descendre le bassin de {@code drop} pixels, pieds au sol ; {@code side} : le bassin glisse à droite. */
    private static void squat(Pose p, double drop, double side) {
        double a = Math.toDegrees(Math.acos(Math.clamp(1 - drop / 12, -1, 1)));
        double s = Math.toDegrees(Math.atan2(side, 12 - drop));
        p.move("hips", side, -drop, 0);
        for (String l : new String[]{"_r", "_l"}) {
            p.rot("leg" + l, a, 0, -s).rot("shin" + l, -2 * a, 0, 0);
        }
    }

    /** Le bras droit bien haut, la main qui va et vient, l'autre poing sur la hanche. */
    private static void wave(Pose p, double t) {
        double k = key(t, 0, 0, 0.32, 1, WAVE - 0.4, 1, WAVE, 0);
        double w = sin(t * 2.1) * key(t, 0.25, 0, 0.45, 1, WAVE - 0.55, 1, WAVE - 0.35, 0);
        p.rot("arm_r", 0, 0, k * (138 + 9 * w)).rot("fore_r", 0, 0, k * (22 + 34 * w));
        p.rot("arm_l", -8 * k, 0, -34 * k).rot("fore_l", 20 * k, 0, 78 * k);
        p.rot("head", 5 * k * sin(t * 1.05), 0, -9 * k - 3 * w);
        p.rot("belly", 0, 0, 3 * k).rot("chest", 0, 0, 5 * k + 2 * w);
        p.move("hips", -0.9 * k, 0, 0).rot("leg_r", 0, 0, 4 * k).rot("leg_l", 0, 0, 4 * k);
    }

    /** Une vraie danse sur seize temps : pas chassés et poings qui pompent, puis les bras en l'air, et un tour. */
    private static void groove(Pose p, double b, double k) {
        double ph = b % 16;
        double up = key(ph, 7.6, 0, 8.4, 1, 15.2, 1, 16, 0);
        double lo = 1 - up;
        double beat = 0.5 + 0.5 * Math.cos(b * Math.PI * 2);
        double s = sin(b / 2);
        double late = sin(b / 2 - 0.08);
        squat(p, k * (0.5 + 1.5 * beat), k * 1.9 * s);
        p.rot("root", 0, k * 360 * key(ph, 13.4, 0, 15.4, 1), 0);
        p.rot("hips", 0, k * 10 * s, 0);
        p.rot("belly", -3 * k * beat, 0, -8 * k * s).rot("chest", -4 * k * beat, k * 14 * late * lo, 11 * k * late);
        p.rot("head", k * (-4 + 12 * beat), -10 * k * late, -7 * k * s);
        // Poings qui pompent, l'un puis l'autre
        p.rot("arm_r", k * lo * (34 + 34 * s), 0, k * (lo * 18 + up * (148 + 14 * s)));
        p.rot("arm_l", k * lo * (34 - 34 * s), 0, -k * (lo * 18 + up * (148 - 14 * s)));
        p.rot("fore_r", k * lo * (84 + 26 * late), 0, k * up * (18 + 30 * late));
        p.rot("fore_l", k * lo * (84 - 26 * late), 0, -k * up * (18 - 30 * late));
    }

    /** Les poses du robot : bras droit (x, z), avant-bras droit (x, z), les mêmes à gauche, torse, tête, bassin penché. */
    private static final double[][] ROBOT = {
            {0, 4, 90, 0, 0, 4, 90, 0, 0, 0, 0},
            {0, 4, 90, 0, 0, 4, 90, 0, 34, 34, 0},
            {88, 4, 88, 0, 0, 4, 90, 0, 34, -20, 0},
            {88, 4, 88, 0, 88, 4, 88, 0, 0, 0, 0},
            {0, 90, 0, 90, 0, 90, 0, -90, 0, 30, 0},
            {0, 90, 0, -90, 0, 90, 0, 90, 0, -30, 0},
            {0, 90, 0, 90, 0, 90, 0, -90, -32, -32, 0},
            {20, 4, 10, 0, 20, 4, 10, 0, 0, 0, -26},
    };

    /** Chaque temps, une pose : il y claque, puis se fige. */
    private static void robot(Pose p, double b, double k) {
        int n = (int) Math.floor(b);
        double u = Math.min(1, (b - n) * 3.4);
        double e = u * u * (3 - 2 * u) + (u < 1 ? 0 : 0.05 * Math.exp(-(b - n - 0.29) * 9) * Math.cos((b - n - 0.29) * 40));
        double[] from = ROBOT[Math.floorMod(n - 1, ROBOT.length)];
        double[] to = ROBOT[Math.floorMod(n, ROBOT.length)];
        double[] v = new double[to.length];
        for (int i = 0; i < v.length; i++) {
            v[i] = k * (from[i] + (to[i] - from[i]) * e);
        }
        p.rot("arm_r", v[0], 0, v[1]).rot("fore_r", v[2], 0, v[3]);
        p.rot("arm_l", v[4], 0, -v[5]).rot("fore_l", v[6], 0, -v[7]);
        p.rot("belly", v[10] * 0.5, v[8] * 0.4, 0).rot("chest", v[10] * 0.5, v[8] * 0.6, 0).rot("head", v[10] * -0.4, v[9], 0);
        squat(p, k * (0.6 + 0.5 * (1 - e)), 0);
    }

    /** Accroupi, bras croisés, une jambe lancée à chaque temps. */
    private static void cossack(Pose p, double b, double k) {
        double hop = Math.abs(sin(b / 2));
        double drop = k * (6.4 - 2.2 * hop);
        double a = Math.toDegrees(Math.acos(Math.clamp(1 - drop / 12, -1, 1)));
        double right = Math.max(0, Math.cos(b * Math.PI));
        double left = Math.max(0, -Math.cos(b * Math.PI));
        right = Math.pow(right, 0.7) * k;
        left = Math.pow(left, 0.7) * k;
        p.move("hips", 0, -drop, 0).rot("hips", 4 * k, 7 * k * Math.cos(b * Math.PI), 0);
        p.rot("leg_r", a + (82 - a) * right, 0, 5 * k).rot("shin_r", -2 * a * (1 - right), 0, 0);
        p.rot("leg_l", a + (82 - a) * left, 0, -5 * k).rot("shin_l", -2 * a * (1 - left), 0, 0);
        p.rot("belly", 3 * k, 0, 0).rot("chest", 2 * k, 0, 4 * k * Math.cos(b * Math.PI));
        p.rot("arm_r", 58 * k, 0, 4 * k).rot("fore_r", 6 * k, 0, -84 * k);
        p.rot("arm_l", 72 * k, 0, -4 * k).rot("fore_l", 4 * k, 0, 84 * k);
        p.rot("head", k * (-4 + 7 * hop), 0, -5 * k * Math.cos(b * Math.PI));
    }

    /** Trois applaudissements par seconde, en se dandinant. */
    private static void clap(Pose p, double t, double k) {
        double c = Math.abs(sin(t * 10 / 6));
        double s = sin(t * 0.6);
        squat(p, k * (0.4 + 0.4 * Math.abs(sin(t * 1.2))), k * 0.9 * s);
        double in = k * (22 - 15 * c);
        p.rot("arm_r", 46 * k, in, 0).rot("fore_r", 40 * k, 0, 0);
        p.rot("arm_l", 46 * k, -in, 0).rot("fore_l", 44 * k, 0, 0);
        p.rot("chest", -4 * k, 0, 4 * k * s).rot("head", k * (4 + 5 * sin(t * 1.2)), 0, -7 * k * s);
    }

    /** Assis par terre, appuyé sur les mains, un pied qui bat la mesure (dans le menu : en jeu, le joueur s'assoit pour de vrai). */
    private static void sit(Pose p, double t, double k) {
        p.move("hips", 0, -10 * k, 1.5 * k).rot("belly", 9 * k, 0, 0).rot("chest", 5 * k, 0, 2 * k * sin(t * 0.25));
        p.rot("leg_r", 86 * k, 8 * k, 0).rot("leg_l", 86 * k, -8 * k, 0);
        p.rot("shin_r", -5 * k - 3 * k * Math.max(0, sin(t)), 0, 0);
        p.rot("arm_r", -34 * k, 0, 13 * k).rot("arm_l", -34 * k, 0, -13 * k);
        p.rot("head", -6 * k + 3 * sin(t * 0.3), 16 * k * sin(t * 0.13), 4 * k * sin(t * 0.21));
    }
}
