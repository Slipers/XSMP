package fr.slipers.xsmp.minigame;

import fr.slipers.xsmp.duel.BotLevel;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Le chemin d'une course, un point tous les deux ticks, dans les coordonnées de la map : la course d'un joueur, rejouée en
 * fantôme, ou celle d'un fantôme de niveau, calculée d'après le tracé.
 */
final class Trace {

    static final int EVERY = 2;
    private static final int MAGIC = 0x58534D47;
    /** Au plus vingt minutes : au-delà, on n'enregistre plus. */
    private static final int MAX = 20 * 60 * 20 / EVERY;

    /** x, y, z, direction, inclinaison : cinq valeurs par point. */
    private final float[] v;
    /** Durée de la course, en ticks. */
    final int time;

    private Trace(float[] v, int time) {
        this.v = v;
        this.time = time;
    }

    int points() {
        return v.length / 5;
    }

    /** Où il en était à ce tick (entre deux points : à mi-chemin). */
    Plan.Spot at(double tick) {
        int n = points();
        double k = Math.max(0, Math.min(n - 1, tick / EVERY));
        int a = (int) k;
        int b = Math.min(n - 1, a + 1);
        double t = k - a;
        double turn = v[b * 5 + 3] - v[a * 5 + 3];
        turn -= Math.rint(turn / 360) * 360;
        return new Plan.Spot(mix(a, b, 0, t), mix(a, b, 1, t), mix(a, b, 2, t), (float) (v[a * 5 + 3] + turn * t), (float) mix(a, b, 4, t));
    }

    private double mix(int a, int b, int i, double t) {
        return v[a * 5 + i] + (v[b * 5 + i] - v[a * 5 + i]) * t;
    }

    // ───────────────────────────── Enregistrer ─────────────────────────────

    static final class Recorder {
        private float[] v = new float[5 * 256];
        private int n;

        void add(double x, double y, double z, float yaw, float pitch) {
            if (n / 5 >= MAX) {
                return;
            }
            if (n == v.length) {
                v = Arrays.copyOf(v, n * 2);
            }
            v[n++] = (float) x;
            v[n++] = (float) y;
            v[n++] = (float) z;
            v[n++] = yaw;
            v[n++] = pitch;
        }

        Trace done(int ticks) {
            return n == 0 ? null : new Trace(Arrays.copyOf(v, n), ticks);
        }
    }

    void save(File f, int design) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(new FileOutputStream(tmp))))) {
            out.writeInt(MAGIC);
            out.writeInt(design);
            out.writeInt(time);
            out.writeInt(v.length);
            for (float x : v) {
                out.writeFloat(x);
            }
        }
        java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    /** Null si le fichier manque, est abîmé, ou date d'un autre dessin de la map. */
    static Trace load(File f, int design) {
        if (!f.isFile()) {
            return null;
        }
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(new FileInputStream(f))))) {
            if (in.readInt() != MAGIC || in.readInt() != design) {
                return null;
            }
            int time = in.readInt();
            int n = in.readInt();
            if (n < 5 || n > MAX * 5 + 5 || n % 5 != 0) {
                return null;
            }
            float[] v = new float[n];
            for (int i = 0; i < n; i++) {
                v[i] = in.readFloat();
            }
            return new Trace(v, time);
        } catch (IOException e) {
            return null;
        }
    }

    // ───────────────────────────── Fantômes de niveau ─────────────────────────────

    /** Ticks d'arrêt avant chaque saut, et vitesse à la course (blocs par tick). */
    private static final int[] PAUSE = {38, 21, 9, 3};
    private static final double[] RUN = {0.215, 0.24, 0.27, 0.285};
    /** Vitesse en courant et en sautant (blocs par tick). */
    private static final double HOP = 0.36;
    /** Vitesse en élytres (blocs par tick). */
    private static final double[] FLIGHT = {0.85, 1.08, 1.32, 1.56};

    /** La course type de ce niveau sur cette map. */
    static Trace level(Stage s, Plan p, BotLevel level) {
        return s.game == Game.ELYTRA ? flight(p, FLIGHT[level.ordinal()]) : jumps(p, PAUSE[level.ordinal()], RUN[level.ordinal()], level.ordinal());
    }

    /** Durée du saut (ticks) jusqu'à retomber {@code dy} plus haut, avec l'élan d'un joueur. */
    static int air(double dy) {
        double y = 0;
        double v = 0.42;
        for (int t = 1; t < 80; t++) {
            y += v;
            v = (v - 0.08) * 0.98;
            if (v < 0 && y <= dy) {
                return t;
            }
        }
        return 80;
    }

    private static double height(int tick, double dy, int total) {
        double y = 0;
        double v = 0.42;
        for (int t = 0; t < tick; t++) {
            y += v;
            v = (v - 0.08) * 0.98;
        }
        return tick >= total ? dy : Math.max(y, Math.min(0, dy));
    }

    private static Trace jumps(Plan p, int pause, double run, int seed) {
        List<double[]> all = new ArrayList<>();
        Random r = new Random(7L + seed);
        Plan.Spot s = p.starts.getFirst();
        double x = s.x();
        double y = s.y();
        double z = s.z();
        double yaw = s.yaw();
        for (int i = 1; i < p.steps.size(); i++) {
            Plan.Step to = p.steps.get(i);
            double far = Math.hypot(to.x() - x, to.z() - z);
            double want = far < 0.01 ? yaw : Math.toDegrees(Math.atan2(-(to.x() - x), to.z() - z));
            int wait = to.run() ? 0 : Math.max(1, (int) Math.round(pause * (0.7 + 0.6 * r.nextDouble())));
            for (int t = 0; t < wait; t++) {
                yaw = turn(yaw, want, 0.25);
                all.add(new double[]{x, y, z, yaw, 14});
            }
            // Un long saut commence et finit en courant sur ses appuis : on ne va jamais plus vite qu'un joueur
            int fly = to.run() ? 0 : air(to.y() - y);
            int ticks = to.run() ? Math.max(1, (int) Math.ceil(far / run)) : Math.max(fly, (int) Math.ceil(far / HOP));
            int before = (ticks - fly) / 2;
            for (int t = 1; t <= ticks; t++) {
                double k = t / (double) ticks;
                yaw = turn(yaw, want, 0.35);
                all.add(new double[]{x + (to.x() - x) * k, y + (to.run() ? (to.y() - y) * k : t <= before ? 0 : height(t - before, to.y() - y, fly)), z + (to.z() - z) * k, yaw, to.run() ? 4 : 12});
            }
            x = to.x();
            y = to.y();
            z = to.z();
        }
        return of(all);
    }

    private static double turn(double from, double to, double k) {
        double d = to - from;
        d -= Math.rint(d / 360) * 360;
        return from + d * k;
    }

    private static Trace flight(Plan p, double speed) {
        // La courbe qui passe par le départ, puis au milieu de chaque anneau
        List<double[]> knots = new ArrayList<>();
        Plan.Spot s = p.starts.getFirst();
        knots.add(new double[]{s.x(), s.y() + 1, s.z()});
        for (Plan.Ring r : p.rings) {
            knots.add(new double[]{r.x(), r.y(), r.z()});
        }
        List<double[]> line = new ArrayList<>();
        for (int i = 0; i + 1 < knots.size(); i++) {
            double[] a = knots.get(Math.max(0, i - 1));
            double[] b = knots.get(i);
            double[] c = knots.get(i + 1);
            double[] d = knots.get(Math.min(knots.size() - 1, i + 2));
            for (int k = 0; k < 40; k++) {
                double t = k / 40.0;
                double[] q = new double[3];
                for (int j = 0; j < 3; j++) {
                    q[j] = 0.5 * (2 * b[j] + (c[j] - a[j]) * t + (2 * a[j] - 5 * b[j] + 4 * c[j] - d[j]) * t * t + (3 * b[j] - a[j] - 3 * c[j] + d[j]) * t * t * t);
                }
                line.add(q);
            }
        }
        line.add(knots.getLast());
        List<double[]> all = new ArrayList<>();
        double v = 0.3;
        double left = 0;
        double yaw = s.yaw();
        double pitch = 0;
        int i = 0;
        double[] at = line.getFirst();
        while (i + 1 < line.size()) {
            v = Math.min(speed, v + speed / 30);
            left += v;
            while (i + 1 < line.size()) {
                double[] to = line.get(i + 1);
                double d = Math.sqrt(Canvas.sq(to[0] - at[0]) + Canvas.sq(to[1] - at[1]) + Canvas.sq(to[2] - at[2]));
                if (d > left) {
                    double k = left / d;
                    at = new double[]{at[0] + (to[0] - at[0]) * k, at[1] + (to[1] - at[1]) * k, at[2] + (to[2] - at[2]) * k};
                    left = 0;
                    double flat = Math.hypot(to[0] - at[0], to[2] - at[2]);
                    yaw = turn(yaw, Math.toDegrees(Math.atan2(-(to[0] - at[0]), to[2] - at[2])), 0.4);
                    pitch += (Math.toDegrees(-Math.atan2(to[1] - at[1], flat)) - pitch) * 0.3;
                    break;
                }
                left -= d;
                at = to;
                i++;
            }
            all.add(new double[]{at[0], at[1], at[2], yaw, pitch});
        }
        return of(all);
    }

    /** D'une position par tick à une trace. */
    private static Trace of(List<double[]> all) {
        Recorder r = new Recorder();
        for (int i = 0; i < all.size(); i += EVERY) {
            double[] q = all.get(i);
            r.add(q[0], q[1], q[2], (float) q[3], (float) q[4]);
        }
        double[] q = all.getLast();
        r.add(q[0], q[1], q[2], (float) q[3], (float) q[4]);
        return r.done(all.size());
    }

    /** « 1:23.45 ». */
    static String clock(int ticks) {
        int cs = ticks * 5;
        int s = cs / 100;
        return s / 60 + ":" + String.format("%02d.%02d", s % 60, cs % 100);
    }

    /** « +1.35 », « −0.40 ». */
    static String gap(int ticks) {
        int cs = Math.abs(ticks) * 5;
        return (ticks < 0 ? "−" : "+") + cs / 100 + "." + String.format("%02d", cs % 100);
    }
}
