package fr.slipers.xsmp.minigame;

import org.bukkit.block.data.BlockData;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Le tracé d'un parkour : pose les appuis l'un après l'autre, toujours à portée de saut, et retient le passage à laisser
 * libre dans le décor. Les hauteurs sont celles du bloc où l'on pose les pieds (on marche un bloc au-dessus).
 */
final class Course {

    /** Un appui rectangulaire, coins compris ; {@code look} : son allure, {@code part} : le morceau du parcours. */
    record Pad(int x0, int z0, int x1, int z1, int y, String look, int part) {
        double cx() {
            return (x0 + x1 + 1) / 2.0;
        }

        double cz() {
            return (z0 + z1 + 1) / 2.0;
        }

        int w() {
            return x1 - x0 + 1;
        }

        int d() {
            return z1 - z0 + 1;
        }
    }

    /** Une île ou un toit, avec son point de passage ; {@code in}, {@code out} : par où l'on arrive et l'on repart. */
    record Stop(double x, double z, int y, double r, double in, double out, int part) {
    }

    final Plan plan;
    final Random random;
    final List<Pad> pads = new ArrayList<>();
    final List<Stop> stops = new ArrayList<>();
    private final Set<Long> way = new HashSet<>();
    Pad last;
    int part;

    Course(Plan plan, long seed) {
        this.plan = plan;
        this.random = new Random(seed);
    }

    /** Le plus grand vide à franchir sans être un expert, selon la différence de hauteur. */
    static double reach(int dy) {
        return dy > 0 ? 2.3 : dy == 0 ? 3.2 : 4.1;
    }

    /** Le vide entre deux appuis, d'un bord à l'autre. */
    static double gap(Pad a, Pad b) {
        return Math.hypot(Math.max(0, Math.max(b.x0 - a.x1 - 1, a.x0 - b.x1 - 1)), Math.max(0, Math.max(b.z0 - a.z1 - 1, a.z0 - b.z1 - 1)));
    }

    /** Le prochain appui, dans cette direction (radians), à ce vide et cette hauteur près. */
    Pad jump(double dir, double gap, int dy, int w, int d, String look) {
        double max = reach(dy);
        double want = Math.min(gap, max);
        double ux = Math.cos(dir);
        double uz = Math.sin(dir);
        double far = Math.abs(ux) * (last.w() + w) / 2.0 + Math.abs(uz) * (last.d() + d) / 2.0 + want;
        double tx = last.cx() + ux * far;
        double tz = last.cz() + uz * far;
        Pad best = null;
        double score = 1e9;
        for (int i = -4; i <= 4; i++) {
            for (int j = -4; j <= 4; j++) {
                int x0 = (int) Math.round(tx - w / 2.0) + i;
                int z0 = (int) Math.round(tz - d / 2.0) + j;
                Pad b = new Pad(x0, z0, x0 + w - 1, z0 + d - 1, last.y + dy, look, part);
                double g = gap(last, b);
                if (g > max + 0.01 || g < 1) {
                    continue;
                }
                double s = Math.abs(g - want) * 1.5 + Math.hypot(b.cx() - tx, b.cz() - tz);
                if (s < score) {
                    score = s;
                    best = b;
                }
            }
        }
        if (best == null) {
            throw new IllegalStateException("Saut impossible : " + gap + " / " + dy);
        }
        sweep(last.cx(), last.y + 1, last.cz(), best.cx(), best.y + 1, best.cz(), 1.3, 1.3);
        pads.add(best);
        plan.steps.add(new Plan.Step(best.cx(), best.y + 1, best.cz(), false));
        last = best;
        return best;
    }

    /** La première île : on y démarre, vers {@code out}. */
    Stop start(double x, double z, int y, double r, double edge, double out) {
        Stop s = new Stop(x, z, y, r, out, out, 0);
        stops.add(s);
        plan.steps.add(new Plan.Step(x, y + 1, z, true));
        plan.points.add(new Plan.Point(x, y + 1, z, 3.2, yaw(out), y - 6));
        leave(s, edge);
        return s;
    }

    /** Une île au bout du dernier saut : on arrive sur son bord, on la traverse, on repart vers {@code out}. */
    Stop stop(double in, double gap, int dy, double r, double edge, double out, String look) {
        jump(in, gap, dy, 3, 3, look);
        double x = last.cx() + Math.cos(in) * (r + edge);
        double z = last.cz() + Math.sin(in) * (r + edge);
        Stop s = new Stop(x, z, last.y, r, in, out, part);
        stops.add(s);
        run(x, z, 1.7);
        plan.points.add(new Plan.Point(x, last.y + 1, z, 3.4, yaw(out), last.y - 6));
        leave(s, edge);
        return s;
    }

    private void leave(Stop s, double edge) {
        int x = (int) Math.floor(s.x + Math.cos(s.out) * (s.r + edge));
        int z = (int) Math.floor(s.z + Math.sin(s.out) * (s.r + edge));
        Pad from = last;
        last = new Pad(x - 1, z - 1, x + 1, z + 1, s.y, from == null ? "" : from.look, part);
        pads.add(last);
        sweep(s.x, s.y + 1, s.z, last.cx(), s.y + 1, last.cz(), 0, 1.7);
        plan.steps.add(new Plan.Step(last.cx(), s.y + 1, last.cz(), true));
        part++;
    }

    /** On court jusqu'à cet endroit, à la même hauteur. */
    void run(double x, double z, double wide) {
        sweep(last.cx(), last.y + 1, last.cz(), x, last.y + 1, z, 0, wide);
        plan.steps.add(new Plan.Step(x, last.y + 1, z, true));
    }

    /** L'arrivée, à cet endroit. */
    void finish(double x, double z, double r, float yaw) {
        plan.points.add(new Plan.Point(x, last.y + 1, z, r, yaw, last.y - 6));
        // En dessous du point le plus bas de chaque morceau : on est tombé
        for (int i = 0; i < plan.points.size(); i++) {
            Plan.Point q = plan.points.get(i);
            int n = i;
            double low = pads.stream().filter(a -> a.part == n || a.part == n + 1).mapToDouble(Pad::y).min().orElse(q.y());
            plan.points.set(i, new Plan.Point(q.x(), q.y(), q.z(), q.r(), q.yaw(), Math.min(low, q.y()) - 6));
        }
        plan.low = plan.points.stream().mapToDouble(Plan.Point::low).min().orElse(0);
    }

    static float yaw(double dir) {
        return (float) Math.toDegrees(Math.atan2(-Math.cos(dir), Math.sin(dir)));
    }

    private static long key(int x, int y, int z) {
        return (long) (x & 0xFFFFF) << 40 | (long) (y & 0xFFFF) << 24 | z & 0xFFFFFF;
    }

    private void sweep(double x0, double y0, double z0, double x1, double y1, double z1, double hop, double wide) {
        int n = Math.max(1, (int) Math.ceil(Math.hypot(x1 - x0, z1 - z0) * 2));
        for (int i = 0; i <= n; i++) {
            double t = i / (double) n;
            double x = x0 + (x1 - x0) * t;
            double z = z0 + (z1 - z0) * t;
            double line = y0 + (y1 - y0) * t;
            int top = (int) Math.floor(line + hop * 4 * t * (1 - t) + 2.7);
            for (int a = (int) Math.floor(x - wide); a <= Math.floor(x + wide); a++) {
                for (int b = (int) Math.floor(z - wide); b <= Math.floor(z + wide); b++) {
                    for (int y = (int) Math.floor(line + 0.01); y <= top; y++) {
                        way.add(key(a, y, b));
                    }
                }
            }
        }
    }

    /** Vrai si le décor peut occuper ce bloc sans gêner les joueurs. */
    boolean free(int x, int y, int z) {
        return !way.contains(key(x, y, z));
    }

    /** La plus basse hauteur du passage à moins de {@code r} blocs de ce rectangle (très haut : rien). */
    int over(double x0, double z0, double x1, double z1, double r) {
        int low = 9999;
        for (Pad p : pads) {
            if (p.x1 + r >= x0 && p.x0 - r <= x1 && p.z1 + r >= z0 && p.z0 - r <= z1) {
                low = Math.min(low, p.y);
            }
        }
        return low;
    }

    /** Enlève le décor qui dépasse dans le passage : avant de poser les appuis. */
    void open(Canvas c) {
        for (long k : way) {
            int x = (int) (k >> 40) << 12 >> 12;
            int y = (int) (k >> 24 & 0xFFFF);
            int z = (int) (k & 0xFFFFFF) << 8 >> 8;
            if (c.get(x, y, z) != null) {
                c.set(x, y, z, (BlockData) null);
            }
        }
    }
}
