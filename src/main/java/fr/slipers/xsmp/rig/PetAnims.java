package fr.slipers.xsmp.rig;

import static fr.slipers.xsmp.rig.Ease.key;
import static fr.slipers.xsmp.rig.Ease.sin;

/**
 * Les petits compagnons. Gestes : {@code sit} (son joueur ne bouge plus : il se pose ; {@code at} compte depuis), {@code joy}
 * (une petite fête, 1,6 s).
 */
public final class PetAnims {

    public static final double JOY = 1.6;

    private PetAnims() {
    }

    private static double sit(Frame f) {
        return "sit".equals(f.act()) ? key(f.at(), 0, 0, 0.5, 1) : 0;
    }

    private static double joy(Frame f) {
        return "joy".equals(f.act()) ? key(f.at(), 0, 0, 0.25, 1, JOY - 0.3, 1, JOY, 0) : 0;
    }

    static void arpenteur(Pose p, Frame f) {
        double t = f.t();
        double w = f.pace();
        double j = joy(f);
        p.move("body", 0, 1.1 * sin(t * 0.5) + 1 + 3 * j, 0);
        p.rot("body", -14 * w, j > 0 ? 720 * key(f.at(), 0, 0, JOY, 1) : 0, 3 * sin(t * 0.3));
        p.rot("robe", -16 * w + 4 * sin(t * 0.6), 0, 3 * sin(t * 0.4));
        p.rot("head", f.pitch() * -0.6 + 3 * sin(t * 0.5 + 0.2), f.look() * -0.8, 4 * sin(t * 0.23));
        p.rot("eclipse", 0, 0, t * 24).size("eclipse", 1 + 0.03 * sin(t * 0.7) + 0.25 * j);
        p.rot("arm_r", 4 * sin(t * 0.5 + 0.1) - 10 * w + 60 * j, 0, 3 * sin(t * 0.4));
        p.rot("arm_l", 5 * sin(t * 0.5 + 0.4) + 50 * j, 0, 0);
        p.rot("orb", 0, t * 90, 0).move("orb", 0, 0.4 * sin(t * 0.8), 0);
        p.rot("scythe", 4 * sin(t * 0.33), 0, 0);
    }

    static void renard(Pose p, Frame f) {
        double t = f.t();
        double w = f.pace();
        double c = f.walk() * 1.5;
        double s = sit(f);
        double j = joy(f);
        p.move("body", 0, 0.2 * sin(t * 0.7) + 0.9 * w * Math.abs(sin(c)) + 4 * j * Math.abs(sin(f.at() * 1.6)) - 1.1 * s, 0);
        p.rot("body", 30 * s + 6 * w * sin(c * 2), 0, 0);
        p.rot("leg_fr", 36 * w * sin(c) - 30 * s, 0, 0).rot("leg_fl", 36 * w * sin(c + 0.5) - 30 * s, 0, 0);
        p.rot("leg_br", 36 * w * sin(c + 0.5) + 46 * s, 0, 0).rot("leg_bl", 36 * w * sin(c) + 46 * s, 0, 0);
        p.move("leg_br", 0, 0, -1.4 * s).move("leg_bl", 0, 0, -1.4 * s);
        p.rot("head", f.pitch() * -0.6 - 26 * s + 2 * sin(t * 0.6), f.look() * -0.8, 6 * sin(t * 0.17) * (1 - w));
        double twitch = Math.max(0, sin(t * 0.37) - 0.9) * 10;
        p.rot("ear_r", 0, 0, 14 * twitch * sin(t * 6)).rot("ear_l", -10 * twitch, 0, 0);
        p.rot("tail", 8 * sin(t * 0.5) - 26 * w - 34 * s, 22 * sin(t * (0.8 + 1.6 * j)), 0);
        p.rot("tail_tip", 8 * sin(t * 0.5 + 0.2) + 14 * s, 18 * sin(t * (0.8 + 1.6 * j) - 0.15), 0);
    }

    static void chouette(Pose p, Frame f) {
        double t = f.t();
        double w = f.pace();
        double j = joy(f);
        double flap = sin(t * (2.2 + 1.2 * w + 1.2 * j));
        p.move("body", 0, 1.3 * sin(t * 0.55) - 0.7 * flap, 0);
        p.rot("body", -30 * w, j > 0 ? 360 * key(f.at(), 0, 0, JOY, 1) : 0, 3 * sin(t * 0.3));
        p.rot("head", f.pitch() * -0.6 + 26 * w, f.look() * -0.8 + 60 * turn(t), 18 * sin(t * 0.13) * (1 - w));
        p.rot("wing_r", -14 * flap, 0, 62 + 40 * flap).rot("wing_l", -14 * flap, 0, -62 - 40 * flap);
        p.rot("feet", -40 * w, 0, 0);
    }

    /** De temps en temps, la chouette tourne la tête d'un coup. */
    private static double turn(double t) {
        double u = t % 9;
        return key(u, 5, 0, 5.3, 1, 6.6, 1, 6.9, -0.6, 7.8, -0.6, 8.1, 0);
    }

    static void dragonnet(Pose p, Frame f) {
        double t = f.t();
        double w = f.pace();
        double j = joy(f);
        double beat = 1.7 + 0.9 * w + j;
        double flap = sin(t * beat);
        p.move("body", 0, 1.4 * sin(t * 0.5) - 1.1 * flap, 0);
        p.rot("body", 14 - 22 * w, 0, 5 * sin(t * 0.27) + (j > 0 ? 360 * key(f.at(), 0, 0, JOY, 1) : 0));
        p.rot("wing_r", 0, 0, 44 * flap).rot("wing_l", 0, 0, -44 * flap);
        double late = sin(t * beat - 0.16);
        p.rot("wing_rt", 0, 0, 38 * late).rot("wing_lt", 0, 0, -38 * late);
        p.rot("head", f.pitch() * -0.6 - 8 + 14 * w + 4 * sin(t * 0.5), f.look() * -0.8, 4 * sin(t * 0.19));
        p.rot("jaw", -8 - 22 * j - 6 * Math.max(0, sin(t * 0.21)), 0, 0);
        p.rot("tail", 8 * sin(t * 0.5) + 10 * w, 16 * sin(t * 0.45), 0);
        p.rot("tail_b", 10 * sin(t * 0.5 - 0.15), 20 * sin(t * 0.45 - 0.14), 0);
        p.rot("legs", -30 * w + 6 * sin(t * 0.5), 0, 0);
    }

    static void golem(Pose p, Frame f) {
        double t = f.t();
        double w = f.pace();
        double c = f.walk() * 1.15;
        double s = sit(f);
        double j = joy(f);
        p.move("body", 0, 0.15 * sin(t * 0.5) + 0.5 * w * Math.abs(sin(c)) - 2.6 * s + 3 * j * Math.abs(sin(f.at() * 1.5)), 0);
        p.rot("body", 0, 0, 7 * w * sin(c));
        p.rot("leg_r", 38 * w * sin(c) + 78 * s, 0, 6 * s).rot("leg_l", -38 * w * sin(c) + 78 * s, 0, -6 * s);
        p.rot("arm_r", 2 * sin(t * 0.5) - 34 * w * sin(c) + 140 * j, 0, 3 * sin(t * 0.4)).rot("arm_l", 2 * sin(t * 0.5) + 34 * w * sin(c) + 140 * j, 0, -3 * sin(t * 0.4));
        p.rot("head", f.pitch() * -0.6 + 2 * sin(t * 0.4), f.look() * -0.8, 5 * sin(t * 0.16));
    }
}
