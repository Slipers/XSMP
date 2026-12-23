package fr.slipers.xsmp.rig;

import static fr.slipers.xsmp.rig.Ease.hit;
import static fr.slipers.xsmp.rig.Ease.key;
import static fr.slipers.xsmp.rig.Ease.sin;

/**
 * Les gestes de l'Arpenteur Spectral. Il flotte, sa robe et sa cape ondulent, l'anneau de l'éclipse et les cercles de
 * l'orbe tournent sans arrêt. Gestes : {@code spawn}, {@code slash} et {@code reap} (coups de faux), {@code beam} (rayon
 * du masque), {@code slam} (onde), {@code chains} (il lance sa chaîne), {@code eclipse} et {@code summon} (bras ouverts).
 */
public final class ArpenteurAnim {

    /** Durées des gestes, en secondes, et instant où ils frappent. */
    public static final double SLASH = 1.3;
    public static final double SLASH_HIT = 0.65;
    public static final double REAP = 1.7;
    public static final double REAP_HIT = 0.85;
    public static final double SPAWN = 3.0;
    public static final double DEATH = 4.0;

    private ArpenteurAnim() {
    }

    public static void pose(Pose p, Frame f) {
        double t = f.t();
        double w = f.pace();
        double k = f.rage() ? 1.7 : 1;
        // ── Flotte et respire
        p.move("body", 0, 2.2 * sin(t * 0.32) + 1.5, 0);
        p.rot("body", -9 * w, 0, 2.2 * sin(t * 0.21));
        p.rot("torso", 1.6 * sin(t * 0.32 + 0.2) + 4 * w, 0, 0);
        double beat = Math.max(0, sin(t * (f.rage() ? 1.6 : 0.8)));
        p.size("heart", 1 + 0.22 * beat * beat);
        p.rot("heart", 0, t * 60 * k, 0);
        // ── Tissu : chaque pan ondule avec un peu de retard, et part en arrière quand il avance
        p.rot("robe_front", 5 * sin(t * 0.45) - 10 * w + 3 * w * sin(t * 1.4), 0, 2 * sin(t * 0.3));
        p.rot("robe_back", 5 * sin(t * 0.45 + 0.5) - 20 * w + 4 * w * sin(t * 1.4 + 0.4), 0, 2 * sin(t * 0.3 + 0.3));
        p.rot("robe_left", -9 * w, 0, 4 * sin(t * 0.4 + 0.25) + 3);
        p.rot("robe_right", -9 * w, 0, -4 * sin(t * 0.4 + 0.6) - 3);
        p.rot("cape", 4 + 4 * sin(t * 0.4 + 0.4) + 24 * w + 5 * w * sin(t * 1.3), 0, 2.5 * sin(t * 0.27));
        // ── Tête : suit la cible
        p.rot("head", f.pitch() * -0.7 + 2 * sin(t * 0.32 + 0.35), f.look() * -0.8, 1.5 * sin(t * 0.17));
        // ── Astres
        p.rot("eclipse_ring", 0, 0, t * 14 * k);
        p.rot("eclipse", 1.5 * sin(t * 0.2), 2.5 * sin(t * 0.13), 0);
        p.size("eclipse", 1 + (f.rage() ? 0.06 * sin(t * 1.6) + 0.06 : 0.015 * sin(t * 0.5)));
        p.move("orb", 0, 0.7 * sin(t * 0.5), 0);
        p.rot("orb", 0, t * 40 * k, 0);
        p.rot("orb_ring_1", 0, t * 90 * k, 0);
        p.rot("orb_ring_2", 0, -t * 70 * k, 0);
        p.rot("orb_ring_3", 0, t * 55 * k, 0);
        // ── Tablettes : elles tournent autour de lui
        for (int i = 1; i <= 4; i++) {
            p.move("tablet_" + i, 0, 2.6 * sin(t * 0.25 + i * 0.27), 1.5 * sin(t * 0.2 + i * 0.4));
            p.rot("tablet_" + i, 8 * sin(t * 0.22 + i * 0.3), 22 * sin(t * 0.12 + i * 0.25), 0);
        }
        // ── Bras au repos
        p.rot("upper_right_arm", 2.5 * sin(t * 0.32 + 0.1) - 6 * w, 0, 2 * sin(t * 0.32));
        p.rot("upper_left_arm", 3 * sin(t * 0.32 + 0.3), 0, -2.5 * sin(t * 0.32));
        p.both("lower_right_arm", "lower_left_arm", 3 * sin(t * 0.32 + 0.5), 0, 2 * sin(t * 0.4));
        p.rot("chain", 6 * sin(t * 0.36) - 12 * w, 0, 5 * sin(t * 0.29));
        p.rot("mask", 0, 0, 0);
        act(p, f);
        if (f.dying() >= 0) {
            die(p, f.dying());
        }
    }

    private static void act(Pose p, Frame f) {
        double a = f.at();
        switch (f.act()) {
            case "spawn" -> {
                double k = key(a, 0, 1, 2.2, 0);
                p.move("body", 0, -95 * k, 0);
                p.rot("body", 0, 300 * k * k, 0);
                p.size("body", key(a, 0, 0.3, 1.6, 1));
                p.size("eclipse", key(a, 0, 0.01, 1.4, 0.01, 2.3, 1.25, 2.8, 1));
                open(p, key(a, 0, 0, 1.4, 0, 2.2, 1, 2.9, 0));
                p.rot("head", key(a, 0, -40, 1.8, -40, 2.4, 14, 2.9, 0), 0, 0);
            }
            case "slash" -> {
                // Armé à droite, puis la faux balaie devant lui
                double arm = a < 0.5 ? key(a, 0, 0, 0.5, -1) : hit(a, 0.5, -1, 0.75, 1.15);
                double back = key(a, 0.85, 1, SLASH, 0);
                sweep(p, arm * back);
            }
            case "reap" -> {
                // La faux monte au-dessus de la tête et s'abat
                double up = a < 0.7 ? key(a, 0, 0, 0.7, 1) : hit(a, 0.7, 1, 0.92, -0.55);
                double back = key(a, 1.05, 1, REAP, 0);
                up *= back;
                p.rot("torso", up > 0 ? 16 * up : 34 * up, -14 * up, 0);
                p.rot("body", up > 0 ? 6 * up : 16 * up, 0, 0);
                double cut = Math.max(0, -up);
                p.rot("upper_right_arm", up > 0 ? 105 * up : 40 * cut, 30 * cut, 18 * Math.max(0, up) - 40 * cut);
                p.rot("upper_right_forearm", up > 0 ? 30 * up : -20 * cut, 0, -20 * cut);
                p.rot("scythe", up > 0 ? 38 * up : -80 * cut, 0, -36 * cut);
                p.rot("cape", -20 * Math.max(0, up) + 26 * Math.max(0, -up), 0, 0);
                p.move("body", 0, 7 * up, -6 * Math.max(0, -up));
            }
            case "beam" -> {
                double k = key(a, 0, 0, 0.7, 1, 1.65, 1, 2.1, 0);
                double fire = hit(a, 1.55, 0, 1.62, 1) * key(a, 1.7, 1, 2.1, 0);
                p.rot("upper_left_arm", 34 * k, -16 * k, 0);
                p.rot("upper_left_forearm", 26 * k, 0, 0);
                p.size("orb", 1 + 0.5 * k + 0.6 * fire);
                p.rot("orb", 0, a * 500 * k, 0);
                p.rot("torso", 7 * k - 16 * fire, 0, 0);
                p.rot("head", 8 * k - 12 * fire, 0, 0);
                p.move("mask", 0, 0, -1.2 * k - 1.6 * fire);
                p.size("eclipse", 1 + 0.12 * k + 0.2 * fire);
                p.rot("eclipse_ring", 0, 0, -a * a * 120 * k);
                p.both("lower_right_arm", "lower_left_arm", -14 * k, 0, 16 * k);
            }
            case "slam" -> {
                // Il s'élève bras ouverts, puis retombe la faux plantée
                double up = a < 1.0 ? key(a, 0, 0, 0.9, 1) : hit(a, 1.0, 1, 1.2, -0.6);
                up *= key(a, 1.5, 1, 2.1, 0);
                p.move("body", 0, up > 0 ? 26 * up : 22 * up, 0);
                p.rot("torso", up > 0 ? 14 * up : 26 * up, 0, 0);
                p.rot("upper_right_arm", up > 0 ? 62 * up : 6 * up, 0, 14 * Math.max(0, up));
                p.rot("scythe", up > 0 ? 24 * up : -14 * up, 0, 0);
                p.rot("upper_left_arm", 48 * up, 0, -30 * Math.max(0, up));
                p.both("lower_right_arm", "lower_left_arm", 20 * up, 0, 34 * Math.max(0, up));
                flare(p, 26 * Math.max(0, -up) - 6 * Math.max(0, up));
            }
            case "chains" -> {
                double k = a < 0.5 ? key(a, 0, 0, 0.4, 1) : hit(a, 0.5, 1, 0.75, -1);
                k *= key(a, 1.0, 1, 1.6, 0);
                p.both("lower_right_arm", "lower_left_arm", k > 0 ? 60 * k : 26 * k, 0, 8 * k);
                p.both("lower_right_forearm", "lower_left_forearm", 24 * k, 0, 0);
                p.move("chain", 0, 4 * k, -12 * Math.max(0, k) + 7 * Math.max(0, -k));
                p.size("chain", 1 + 0.35 * Math.max(0, k));
                p.rot("torso", 10 * -k, 0, 0);
            }
            case "eclipse" -> {
                double k = key(a, 0, 0, 0.8, 1, 1.8, 1, 2.4, 0);
                open(p, k);
                p.size("eclipse", 1 + 0.55 * k);
                p.move("eclipse", 0, 6 * k, 0);
                p.rot("eclipse_ring", 0, 0, 260 * key(a, 0, 0, 2.4, 1));
                p.rot("head", 22 * k, 0, 0);
                p.move("body", 0, 9 * k, 0);
            }
            case "summon" -> {
                double k = key(a, 0, 0, 0.6, 1, 1.4, 1, 2.0, 0);
                open(p, k * 0.8);
                p.rot("torso", -12 * k, 0, 0);
                p.rot("head", -14 * k, 0, 0);
                for (int i = 1; i <= 4; i++) {
                    p.move("tablet_" + i, 0, 14 * k, 0);
                    p.rot("tablet_" + i, 0, 360 * key(a, 0, 0, 1.6, 1), 0);
                }
            }
            case "hurt" -> {
                double k = key(a, 0, 1, 0.35, 0);
                p.rot("torso", 12 * k, 0, 6 * k);
                p.rot("head", 14 * k, 0, -8 * k);
            }
            default -> {
            }
        }
    }

    /** Coup de faux de droite à gauche : {@code s} de -1 (armé) à 1 (passé). */
    private static void sweep(Pose p, double s) {
        double load = Math.max(0, -s);
        double cut = Math.max(0, s);
        p.rot("body", -4 * cut, -26 * load + 34 * cut, 0);
        p.rot("torso", 6 * load - 12 * cut, -20 * load + 30 * cut, 0);
        p.rot("upper_right_arm", 26 * load + 34 * cut, 22 * cut, 26 * load - 14 * cut);
        p.rot("upper_right_forearm", -10 * load + 22 * cut, 0, 0);
        p.rot("scythe", 20 * load - 66 * cut, 0, 30 * load - 34 * cut);
        p.rot("upper_left_arm", -26 * cut, 0, -16 * cut);
        p.rot("head", 0, 24 * load - 34 * cut, 0);
        p.rot("cape", 10 * cut, 0, -16 * load + 20 * cut);
        flare(p, 10 * cut);
        p.move("body", 0, -4 * cut, -7 * cut + 4 * load);
    }

    /** Les quatre bras grands ouverts. */
    private static void open(Pose p, double k) {
        p.rot("upper_right_arm", 12 * k, 0, 38 * k);
        p.rot("upper_left_arm", -24 * k, 0, -44 * k);
        p.rot("upper_left_forearm", -26 * k, 0, 0);
        p.both("lower_right_arm", "lower_left_arm", 10 * k, 0, 46 * k);
        p.rot("torso", 9 * k, 0, 0);
        flare(p, 12 * k);
    }

    /** La robe s'ouvre en corolle. */
    private static void flare(Pose p, double deg) {
        p.rot("robe_front", deg, 0, 0).rot("robe_back", -deg, 0, 0).rot("robe_right", 0, 0, deg).rot("robe_left", 0, 0, -deg);
    }

    /** Il lâche sa faux, l'éclipse l'avale, puis elle se referme. */
    private static void die(Pose p, double d) {
        double fall = key(d, 0, 0, 0.8, 1);
        p.rot("torso", 26 * key(d, 0, 0, 0.5, 1, 1.2, 0.4), 0, 0);
        p.rot("head", 30 * key(d, 0, 0, 0.5, 1), 0, 0);
        open(p, key(d, 0, 0, 0.6, 1));
        // La faux tombe
        double drop = Math.min(1.4, d);
        p.move("scythe", 6 * drop, -34 * drop * drop, -6 * drop);
        p.rot("scythe", 50 * drop, 0, 60 * drop);
        // Aspiré dans l'éclipse
        double suck = key(d, 1.3, 0, 3.1, 1);
        p.size("torso", 1 - 0.98 * suck);
        p.move("torso", 0, 30 * suck, 11 * suck);
        for (String bone : new String[]{"robe_front", "robe_back", "robe_left", "robe_right"}) {
            p.size(bone, 1 - 0.98 * suck);
            p.move(bone, 0, 34 * suck, 11 * suck);
        }
        p.size("scythe", 1 - 0.9 * suck);
        for (int i = 1; i <= 4; i++) {
            p.size("tablet_" + i, 1 - 0.98 * suck);
            p.rot("tablet_" + i, d * 200, d * 160, 0);
        }
        p.size("eclipse", key(d, 0, 1, 1.3, 1.1, 2.9, 1.7, 3.6, 0.01));
        p.rot("eclipse_ring", 0, 0, 60 * d * d * d);
        p.move("body", 0, 8 * fall, 0);
        p.size("body", key(d, 3.5, 1, DEATH - 0.1, 0.02));
    }
}
