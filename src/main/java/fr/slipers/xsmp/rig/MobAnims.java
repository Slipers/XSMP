package fr.slipers.xsmp.rig;

import static fr.slipers.xsmp.rig.Ease.hit;
import static fr.slipers.xsmp.rig.Ease.key;
import static fr.slipers.xsmp.rig.Ease.sin;

/** Les gestes des neuf créatures des donjons. {@code spawn} et la mort existent pour toutes. */
public final class MobAnims {

    /** Durée de la mort, la même pour toutes (secondes). */
    public static final double DEATH = 1.1;
    public static final double SPAWN = 1.1;
    /** Le Scarabée-bombe explose à la fin de ce geste. */
    public static final double FUSE = 1.4;

    private MobAnims() {
    }

    // ───────────────────────────── La Carrière d'Améthyste ─────────────────────────────

    /** Éclat : petite bête à quatre pattes, elle se ramasse puis saute. */
    static void eclat(Pose p, Frame f) {
        double t = f.t();
        double w = f.pace();
        double c = f.walk() * 0.95;
        p.move("body", 0, 0.5 * sin(t * 0.7) + w * 0.7 * Math.abs(sin(c)), 0);
        p.rot("body", 0, 0, 3 * w * sin(c));
        leg(p, "leg_fr", c, 1, w);
        leg(p, "leg_bl", c, -1, w);
        leg(p, "leg_fl", c + 0.5, -1, w);
        leg(p, "leg_br", c + 0.5, 1, w);
        p.rot("head", f.pitch() * -0.5 + 3 * sin(t * 0.5), f.look() * -0.8, 3 * sin(t * 0.23));
        double a = f.at();
        switch (f.act()) {
            case "spawn" -> rise(p, "body", a, 16);
            case "leap" -> {
                double k = a < 0.45 ? key(a, 0, 0, 0.45, 1) : hit(a, 0.45, 1, 0.6, -1) * key(a, 0.7, 1, 1.1, 0);
                p.move("body", 0, k > 0 ? -3.4 * k : -2 * k, 3 * k);
                p.rot("body", k > 0 ? 12 * k : 16 * k, 0, 0);
                p.rot("head", k > 0 ? -10 * k : 24 * -k, 0, 0);
                p.rot("leg_fr", 0, 30 * Math.min(0, k), 0).rot("leg_fl", 0, -30 * Math.min(0, k), 0);
            }
            default -> {
            }
        }
        if (f.dying() >= 0) {
            double k = key(f.dying(), 0, 0, 0.45, 1);
            p.rot("body", 0, 0, 178 * k);
            p.move("body", 0, 4 * sin(k * 0.5) - 5 * k, 0);
            for (String s : new String[]{"leg_fr", "leg_br"}) {
                p.rot(s, 0, 0, -40 * k);
            }
            for (String s : new String[]{"leg_fl", "leg_bl"}) {
                p.rot(s, 0, 0, 40 * k);
            }
            vanish(p, "body", f.dying());
        }
    }

    private static void leg(Pose p, String bone, double c, int side, double w) {
        p.rot(bone, 0, side * 26 * w * sin(c), side * 16 * w * Math.max(0, sin(c + 0.25)));
    }

    /** Tailleur : golem lourd, il abat sa pioche. */
    static void tailleur(Pose p, Frame f) {
        double t = f.t();
        double w = f.pace();
        double c = f.walk() * 0.42;
        biped(p, c, w, 30);
        p.move("hips", 0, 0.4 * sin(t * 0.4) - w * 1.1 * Math.abs(sin(c)), 0);
        p.rot("torso", 1.4 * sin(t * 0.4), 7 * w * sin(c), 3 * w * sin(c));
        p.rot("head", f.pitch() * -0.6, f.look() * -0.8, 0);
        p.rot("arm_r", 2 * sin(t * 0.4) + 12 * w * sin(c + 0.5), 0, 0);
        p.rot("arm_l", 2 * sin(t * 0.4 + 0.2) + 24 * w * sin(c), 0, 0);
        double a = f.at();
        switch (f.act()) {
            case "spawn" -> rise(p, "hips", a, 34);
            case "smash" -> {
                double k = a < 0.7 ? key(a, 0, 0, 0.6, 1) : hit(a, 0.7, 1, 0.88, -0.6);
                k *= key(a, 1.05, 1, 1.6, 0);
                p.rot("torso", k > 0 ? 22 * k : 44 * k, -10 * k, 0);
                p.rot("arm_r", k > 0 ? 128 * k : -52 * k, 0, 6 * k);
                p.rot("fore_r", k > 0 ? 26 * k : 10 * k, 0, 0);
                p.rot("pick", k > 0 ? 20 * k : 150 * k, 0, 0);
                p.rot("arm_l", k > 0 ? 70 * k : -26 * k, 0, -18 * k);
                p.move("hips", 0, k > 0 ? 1.4 * k : 4 * k, k > 0 ? 2 * k : 5 * k);
            }
            case "throw" -> {
                double k = a < 0.6 ? key(a, 0, 0, 0.55, 1) : hit(a, 0.6, 1, 0.8, -1);
                k *= key(a, 1.0, 1, 1.4, 0);
                p.rot("torso", k > 0 ? 10 * k : 22 * k, 26 * k, 0);
                p.rot("arm_l", k > 0 ? 150 * k : -40 * k, 0, 0);
                p.rot("arm_r", -10 * k, 0, 10 * Math.abs(k));
            }
            default -> {
            }
        }
        collapse(p, f, "hips", "torso", "head");
    }

    /** Géode : elle flotte fermée, s'ouvre pour tirer. */
    static void geode(Pose p, Frame f) {
        double t = f.t();
        double w = f.pace();
        p.move("body", 0, 1.8 * sin(t * 0.4), 0);
        p.rot("body", f.pitch() * -0.4 - 10 * w, f.look() * -0.9, 4 * sin(t * 0.27));
        p.rot("shards", 0, t * 70, 6 * sin(t * 0.3));
        p.rot("core", t * 40, t * 90, 0);
        double open = 0.1 + 0.06 * sin(t * 0.4);
        double a = f.at();
        switch (f.act()) {
            case "spawn" -> {
                p.size("body", key(a, 0, 0.02, 0.8, 1.12, 1.05, 1));
                p.rot("body", 0, 400 * (1 - key(a, 0, 0, 1.0, 1)), 0);
                p.size("shards", key(a, 0, 2.2, 1.0, 1));
            }
            case "open" -> {
                double k = key(a, 0, 0, 0.6, 1, 1.35, 1, 1.75, 0);
                double fire = hit(a, 0.82, 0, 0.9, 1) * key(a, 0.95, 1, 1.3, 0);
                open += 0.9 * k;
                p.size("core", 1 + 0.5 * k + 0.3 * fire);
                p.size("shards", 1 + 0.25 * k + 0.35 * fire);
                p.move("body", 0, 0, 3 * fire);
            }
            default -> {
            }
        }
        p.rot("top", 34 * open, 0, 0).rot("bottom", -34 * open, 0, 0);
        if (f.dying() >= 0) {
            double d = f.dying();
            double k = key(d, 0, 0, 0.5, 1);
            p.move("top", 0, 14 * k, 6 * k).rot("top", 80 * k, 0, 40 * k);
            p.move("bottom", 0, -14 * k, 6 * k).rot("bottom", -80 * k, 0, -30 * k);
            p.size("core", 1 - 0.98 * key(d, 0.1, 0, 0.5, 1));
            p.size("shards", 1 + 1.6 * k);
            vanish(p, "body", d);
        }
    }

    // ───────────────────────────── La Crypte des Arpenteurs ─────────────────────────────

    /** Fossoyeur : squelette voûté, coups de pelle, il réveille les morts à la lanterne. */
    static void fossoyeur(Pose p, Frame f) {
        double t = f.t();
        double w = f.pace();
        double c = f.walk() * 0.52;
        biped(p, c, w, 34);
        p.move("hips", 0, 0.3 * sin(t * 0.5) - w * 0.9 * Math.abs(sin(c)), 0);
        p.rot("torso", 2 * sin(t * 0.5) - 4 * w, 6 * w * sin(c), 2 * sin(t * 0.21) + 4 * w * sin(c));
        p.rot("head", f.pitch() * -0.6 + 2 * sin(t * 0.5 + 0.3), f.look() * -0.8, 5 * sin(t * 0.19));
        p.rot("cloak", 4 * sin(t * 0.4) + 22 * w + 5 * w * sin(c * 2), 0, 3 * sin(t * 0.3));
        p.rot("arm_r", 2 * sin(t * 0.5) + 12 * w * sin(c + 0.5), 0, 0);
        p.rot("arm_l", 3 * sin(t * 0.5 + 0.2) + 14 * w * sin(c), 0, 0);
        p.rot("lantern", 8 * sin(t * 0.6) - 10 * w, 0, 6 * sin(t * 0.43));
        double a = f.at();
        switch (f.act()) {
            case "spawn" -> {
                rise(p, "hips", a, 38);
                p.both("arm_r", "arm_l", 60 * (1 - key(a, 0.5, 0, 1.1, 1)), 0, 0);
            }
            case "swing" -> {
                double k = a < 0.5 ? key(a, 0, 0, 0.45, -1) : hit(a, 0.5, -1, 0.68, 1);
                k *= key(a, 0.8, 1, 1.2, 0);
                p.rot("torso", -10 * Math.max(0, k), 44 * k, 0);
                p.rot("arm_r", k < 0 ? 22 * -k : 16 * k, k > 0 ? 30 * k : 0, k < 0 ? 58 * -k : -6 * k);
                p.rot("shovel", k < 0 ? -34 * -k : -72 * k, 0, 0);
                p.rot("arm_l", -14 * k, 0, -20 * Math.abs(k));
                p.rot("head", 0, -34 * k, 0);
                p.move("hips", 0, -1.4 * Math.abs(k), -3 * Math.max(0, k));
            }
            case "call" -> {
                double k = key(a, 0, 0, 0.6, 1, 1.4, 1, 1.9, 0);
                p.rot("arm_l", 118 * k, 0, -8 * k);
                p.size("lantern", 1 + 0.35 * k);
                p.rot("torso", 20 * k, 0, 0);
                p.rot("head", 18 * k, 0, 0);
            }
            default -> {
            }
        }
        collapse(p, f, "hips", "torso", "head");
    }

    /** Scribe : il lévite et trace ses runes. */
    static void scribe(Pose p, Frame f) {
        double t = f.t();
        double w = f.pace();
        p.move("body", 0, 1.6 * sin(t * 0.35) + 1, 0);
        p.rot("body", -8 * w, 0, 2 * sin(t * 0.22));
        p.rot("robe_f", 5 * sin(t * 0.42) - 12 * w, 0, 2 * sin(t * 0.3));
        p.rot("robe_b", 5 * sin(t * 0.42 + 0.5) - 26 * w, 0, 2 * sin(t * 0.3 + 0.3));
        p.rot("head", f.pitch() * -0.6 - 8 + 3 * sin(t * 0.31), f.look() * -0.7, 2 * sin(t * 0.21));
        p.rot("arm_r", 4 * sin(t * 0.9), 8 * sin(t * 0.7), 3 * sin(t * 0.6));
        p.rot("arm_l", 2 * sin(t * 0.35), 0, 0);
        p.move("book", 0, 0.7 * sin(t * 0.4), 0).rot("book", 3 * sin(t * 0.33), 0, 3 * sin(t * 0.27));
        p.rot("pages", 0, t * 50, 0);
        double a = f.at();
        switch (f.act()) {
            case "spawn" -> {
                p.size("body", key(a, 0, 0.02, 0.9, 1));
                p.rot("body", 0, -500 * (1 - key(a, 0, 0, 1.0, 1)), 0);
                p.size("pages", key(a, 0, 3, 1.1, 1));
            }
            case "write" -> {
                double k = key(a, 0, 0, 0.35, 1, 0.95, 1, 1.5, 0);
                double fire = hit(a, 0.9, 0, 1.0, 1) * key(a, 1.05, 1, 1.45, 0);
                p.rot("arm_r", 22 * k + 34 * fire, 26 * k * sin(a * 2.4), 22 * k * sin(a * 1.9) - 20 * fire);
                p.rot("body", 6 * k - 12 * fire, 0, 0);
                p.move("book", 0, 1.6 * k, 0);
                p.rot("book", 16 * k, 0, 0);
                p.rot("pages", 0, 160 * k, 0);
            }
            case "ward" -> {
                double k = key(a, 0, 0, 0.6, 1, 1.5, 1, 2.0, 0);
                p.both("arm_r", "arm_l", 50 * k, 0, 40 * k);
                p.move("body", 0, 5 * k, 0);
                p.size("pages", 1 + 0.7 * k);
                p.rot("pages", 0, 340 * key(a, 0, 0, 2.0, 1), 0);
                p.rot("head", 26 * k, 0, 0);
            }
            default -> {
            }
        }
        if (f.dying() >= 0) {
            double d = f.dying();
            double k = key(d, 0, 0, 0.6, 1);
            p.rot("body", 34 * k, 0, 10 * k);
            p.rot("head", 30 * k, 0, 0);
            p.both("arm_r", "arm_l", 20 * k, 0, 60 * k);
            p.move("book", 0, -20 * d * d, -4 * d).rot("book", 60 * d, 0, 80 * d);
            p.size("pages", 1 + 1.4 * k).move("pages", 0, 10 * k, 0);
            p.move("body", 0, 6 * k, 0);
            vanish(p, "body", d);
        }
    }

    /** Limier : chien d'os rapide, il mord. */
    static void limier(Pose p, Frame f) {
        double t = f.t();
        double w = f.pace();
        double c = f.walk() * 0.55;
        p.move("body", 0, 0.4 * sin(t * 0.8) + 2.2 * w * sin(c * 2 + 0.1), 0);
        p.rot("body", 5 * w * sin(c * 2 + 0.3), 0, 0);
        p.rot("leg_fr", 38 * w * sin(c), 0, 0).rot("leg_fl", 38 * w * sin(c + 0.12), 0, 0);
        p.rot("leg_br", 38 * w * sin(c + 0.5), 0, 0).rot("leg_bl", 38 * w * sin(c + 0.62), 0, 0);
        p.rot("head", f.pitch() * -0.5 + 3 * sin(t * 0.6) - 6 * w, f.look() * -0.8, 4 * sin(t * 0.21));
        p.rot("jaw", 6 + 5 * sin(t * 1.6), 0, 0);
        p.rot("tail", 5 * sin(t * 0.7), 16 * sin(t * 1.3), 0);
        double a = f.at();
        switch (f.act()) {
            case "spawn" -> rise(p, "body", a, 24);
            case "bite" -> {
                double k = a < 0.25 ? key(a, 0, 0, 0.25, 1) : hit(a, 0.25, 1, 0.4, -1);
                k *= key(a, 0.5, 1, 0.75, 0);
                p.move("body", 0, k > 0 ? -2 * k : -1.6 * k, k > 0 ? 3 * k : 6 * k);
                p.rot("head", k > 0 ? 16 * k : 10 * k, 0, 0);
                p.rot("jaw", k > 0 ? -34 * k : 0, 0, 0);
                p.rot("body", k > 0 ? 6 * k : 9 * k, 0, 0);
            }
            case "howl" -> {
                double k = key(a, 0, 0, 0.35, 1, 1.2, 1, 1.6, 0);
                p.rot("head", 52 * k, 0, 4 * k * sin(a * 6));
                p.rot("jaw", -26 * k, 0, 0);
                p.rot("body", 10 * k, 0, 0).move("body", 0, -1.4 * k, 1.5 * k);
                p.rot("tail", 26 * k, 0, 0);
            }
            default -> {
            }
        }
        if (f.dying() >= 0) {
            double k = key(f.dying(), 0, 0, 0.5, 1);
            p.rot("body", 0, 0, 88 * k).move("body", 0, -8.5 * k, 0);
            p.rot("head", -20 * k, 0, 20 * k).rot("tail", -30 * k, 0, 0);
            vanish(p, "body", f.dying());
        }
    }

    // ───────────────────────────── La Fonderie ─────────────────────────────

    /** Scarabée-bombe : il trottine, puis ouvre ses ailes et explose. */
    static void scarabee(Pose p, Frame f) {
        double t = f.t();
        double w = f.pace();
        double c = f.walk() * 1.5;
        p.move("body", 0, 0.3 * sin(t * 0.8) + 0.5 * w * Math.abs(sin(c)), 0);
        p.rot("body", 0, 0, 4 * w * sin(c));
        p.rot("legs_a", 0, 20 * w * sin(c), 5 * w * sin(c + 0.25));
        p.rot("legs_b", 0, -20 * w * sin(c), -5 * w * sin(c + 0.25));
        p.rot("head", f.pitch() * -0.4 + 3 * sin(t * 0.7), f.look() * -0.7, 0);
        p.size("core", 1 + 0.05 * sin(t * 1.2));
        double a = f.at();
        switch (f.act()) {
            case "spawn" -> rise(p, "body", a, 14);
            case "fuse" -> {
                double k = key(a, 0, 0, 0.35, 1);
                double beat = sin(a * a * 3.2);
                p.rot("shell_r", 34 * k, -44 * k, 26 * k).rot("shell_l", 34 * k, 44 * k, -26 * k);
                p.size("core", 1 + 0.35 * k + 0.55 * a * a / 2 + 0.16 * k * beat);
                p.move("body", 0, 1.2 * k + 0.6 * k * beat, 0);
                p.rot("body", 6 * k, 0, 5 * k * sin(a * 9));
            }
            default -> {
            }
        }
        if (f.dying() >= 0) {
            double k = key(f.dying(), 0, 0, 0.4, 1);
            p.rot("body", 0, 0, -176 * k).move("body", 0, 6 * sin(k * 0.5) - 3 * k, 0);
            p.size("core", 1 - 0.7 * k);
            vanish(p, "body", f.dying());
        }
    }

    /** Automate : bouclier levé, coup de piston, charge. */
    static void automate(Pose p, Frame f) {
        double t = f.t();
        double w = f.pace();
        double c = f.walk() * 0.44;
        biped(p, c, w, 28);
        // Une mécanique : chaque pas s'arrête net
        p.move("hips", 0, -w * 1.2 * Math.abs(sin(c)), 0);
        p.rot("torso", 0.8 * sin(t * 0.5), 6 * w * sin(c), 0);
        p.rot("head", f.pitch() * -0.5, f.look() * -0.8, 0);
        p.rot("gear", 0, 0, t * 70 + f.walk() * 60);
        p.rot("arm_r", 14 * w * sin(c + 0.5), 0, 0);
        p.rot("arm_l", 8 + 4 * sin(t * 0.5), 0, 0);
        p.move("piston", 0, 0.5 * sin(t * 0.5), 0);
        double a = f.at();
        switch (f.act()) {
            case "spawn" -> rise(p, "hips", a, 34);
            case "punch" -> {
                double k = a < 0.55 ? key(a, 0, 0, 0.5, -1) : hit(a, 0.55, -1, 0.68, 1);
                k *= key(a, 0.85, 1, 1.35, 0);
                p.rot("torso", -8 * Math.max(0, k), 34 * k, 0);
                p.rot("arm_r", k < 0 ? 34 * k : 48 * k, 0, 10 * Math.max(0, -k));
                p.rot("fore_r", k < 0 ? 44 * -k : 4 * k, 0, 0);
                p.move("piston", 0, k < 0 ? 4.4 * -k : -9 * k, 0);
                p.move("hips", 0, -1.2 * Math.abs(k), k < 0 ? 2 * -k : -4 * k);
                p.rot("head", 0, -30 * k, 0);
            }
            case "guard" -> {
                double k = key(a, 0, 0, 0.3, 1, 1.7, 1, 2.0, 0);
                p.rot("arm_l", 34 * k, -34 * k, 12 * k);
                p.rot("torso", -10 * k, -18 * k, 0);
                p.move("hips", 0, -2.4 * k, 0);
                p.rot("head", -6 * k, 16 * k, 0);
            }
            case "charge" -> {
                double k = key(a, 0, 0, 0.5, 1, 1.5, 1, 1.9, 0);
                p.rot("torso", -26 * k, 0, 0);
                p.rot("arm_l", 44 * k, -30 * k, 10 * k);
                p.rot("arm_r", -44 * k, 0, 0);
                p.rot("head", 20 * k, 0, 0);
                p.rot("gear", 0, 0, 900 * k * a);
            }
            default -> {
            }
        }
        collapse(p, f, "hips", "torso", "head");
    }

    /** Vigie : œil mécanique volant, elle vise puis tire un rayon. */
    static void vigie(Pose p, Frame f) {
        double t = f.t();
        double w = f.pace();
        p.move("body", 0, 1.6 * sin(t * 0.45), 0);
        p.rot("body", f.pitch() * -0.9, f.look() * -1, 6 * sin(t * 0.21) - 8 * w);
        p.rot("ring", 0, t * 60, 0);
        p.rot("fins", 0, 0, 14 * sin(t * 0.3) + t * 12);
        p.move("iris", 0.7 * sin(t * 0.37), 0.5 * sin(t * 0.53), 0);
        p.rot("lens", 0, 0, t * -30);
        double a = f.at();
        switch (f.act()) {
            case "spawn" -> {
                p.size("body", key(a, 0, 0.02, 0.8, 1.1, 1.05, 1));
                p.rot("ring", 0, 700 * (1 - key(a, 0, 0, 1.1, 1)), 0);
                p.move("body", 0, 26 * (1 - key(a, 0, 0, 0.9, 1)), 0);
            }
            case "aim" -> {
                double k = key(a, 0, 0, 0.5, 1, 1.7, 1, 2.1, 0);
                double fire = hit(a, 1.42, 0, 1.5, 1) * key(a, 1.6, 1, 2.0, 0);
                p.size("iris", 1 - 0.3 * k + 0.75 * fire);
                p.move("lens", 0, 0, -3 * k + 4 * fire);
                p.rot("lens", 0, 0, 320 * key(a, 0, 0, 1.5, 1));
                p.rot("ring", 0, 500 * key(a, 0, 0, 1.5, 1), 0);
                p.move("body", 0, 0, 5 * fire);
                p.size("fins", 1 + 0.16 * k);
            }
            default -> {
            }
        }
        if (f.dying() >= 0) {
            double d = f.dying();
            double k = key(d, 0, 0, 0.7, 1);
            p.move("body", 0, -15 * k * k, 0).rot("body", -70 * k, 0, 130 * k);
            p.size("iris", 1 - 0.9 * k);
            p.move("ring", 0, -4 * k, 0).rot("ring", 60 * k, 0, 40 * k);
            vanish(p, "body", d);
        }
    }

    // ───────────────────────────── Commun ─────────────────────────────

    private static void biped(Pose p, double c, double w, double swing) {
        p.rot("leg_r", swing * w * sin(c), 0, 0);
        p.rot("leg_l", -swing * w * sin(c), 0, 0);
    }

    /** Sort du sol en tournant un peu. */
    private static void rise(Pose p, String root, double a, double depth) {
        double k = 1 - key(a, 0, 0, SPAWN - 0.15, 1);
        p.move(root, 0, -depth * k, 0).rot(root, 0, 50 * k, 5 * k * sin(a * 7));
    }

    /** Tombe à genoux, s'écroule en avant. */
    private static void collapse(Pose p, Frame f, String root, String torso, String head) {
        double d = f.dying();
        if (d < 0) {
            return;
        }
        double k = key(d, 0, 0, 0.35, 0.45, 0.7, 1);
        p.move(root, 0, -7 * k, -4 * k).rot(root, -58 * k, 0, 8 * k);
        p.rot(torso, -14 * k, 0, 0).rot(head, -20 * k, 0, 14 * k);
        p.rot("leg_r", -20 * k, 0, 0).rot("leg_l", 34 * k, 0, 0);
        p.both("arm_r", "arm_l", 30 * k, 0, 22 * k);
        vanish(p, root, d);
    }

    private static void vanish(Pose p, String root, double d) {
        p.size(root, key(d, DEATH - 0.35, 1, DEATH - 0.05, 0.03));
    }
}
