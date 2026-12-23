package fr.slipers.xsmp.minigame;

import org.bukkit.util.Vector;

import java.util.Random;

/**
 * TNT Run, les bons bots courent d'abord dans leur tête : ils essaient des parcours entiers, avec la physique d'un joueur et
 * les blocs qu'ils useraient eux-mêmes, puis suivent le meilleur. À la décision suivante, il est repris s'il l'est encore.
 */
final class MiniPlan {

    private static final int LONG = 80;
    private static final int S = FloorMatch.S;
    private static final int N = S * 2 + 1;
    private static final double TURN = Math.PI / 8;

    private final Random r = new Random();
    /** Le parcours suivi : la direction de chaque tick, les sauts, et où il en est. */
    private double[] angle = new double[LONG];
    private boolean[] hop = new boolean[LONG];
    private int length;
    private int at;
    /** Celui qu'il essaie. */
    private double[] angle2 = new double[LONG];
    private boolean[] hop2 = new boolean[LONG];
    /** Les blocs usés par l'essai en cours : jusqu'à quel tick ils tiennent. */
    private final int[] until = new int[N * N];
    private final int[] stamp = new int[N * N];
    private int trial;

    private FloorMatch m;
    private int floor;
    private double saver;

    void forget() {
        length = 0;
        at = 0;
    }

    /** Le parcours continue : sa direction pour ce tick (null : plus rien de prévu). */
    Vector next(boolean[] jump) {
        if (at >= length) {
            return null;
        }
        jump[0] = hop[at];
        double a = angle[at++];
        return new Vector(Math.cos(a), 0, Math.sin(a));
    }

    /**
     * Cherche le meilleur parcours de {@code depth} ticks parmi {@code tries}, d'ici, avec cet élan ({@code y} : hauteur
     * au-dessus du sol ; {@code thrift} : chance par tick de sauter juste pour user moins de blocs).
     */
    void think(FloorMatch match, int f, double x, double z, double y, Vector v, int depth, int tries, double thrift) {
        saver = thrift;
        m = match;
        floor = f;
        depth = Math.min(depth, LONG);
        double top = -1e9;
        int left = length - at;
        if (left > 4) {
            // Ce qui reste du parcours suivi, puis la suite au hasard
            System.arraycopy(angle, at, angle2, 0, left);
            System.arraycopy(hop, at, hop2, 0, left);
            top = run(x, z, y, v, depth, Math.min(left, depth), 0) + 0.4;
            swap();
        }
        double base = r.nextDouble() * Math.PI * 2;
        for (int i = 0; i < tries; i++) {
            double s = run(x, z, y, v, depth, 0, base + i * Math.PI * 2 / tries);
            if (s > top) {
                top = s;
                swap();
            }
        }
        at = 0;
        length = depth;
    }

    private void swap() {
        double[] a = angle;
        angle = angle2;
        angle2 = a;
        boolean[] h = hop;
        hop = hop2;
        hop2 = h;
    }

    private boolean solid(double x, double z, int t) {
        int cx = (int) Math.floor(x);
        int cz = (int) Math.floor(z);
        if (m.left(floor, cx, cz) <= t) {
            return false;
        }
        int k = (cx + S) * N + cz + S;
        return stamp[k] != trial || until[k] > t;
    }

    private boolean holds(double x, double z, int t) {
        return solid(x - 0.22, z - 0.22, t) || solid(x + 0.22, z - 0.22, t) || solid(x - 0.22, z + 0.22, t) || solid(x + 0.22, z + 0.22, t);
    }

    private int use(double x, double z, int t) {
        int cx = (int) Math.floor(x);
        int cz = (int) Math.floor(z);
        if (m.left(floor, cx, cz) <= t) {
            return 0;
        }
        int k = (cx + S) * N + cz + S;
        if (stamp[k] == trial) {
            return 0;
        }
        stamp[k] = trial;
        until[k] = t + FloorMatch.FUSE;
        return 1;
    }

    /** Il peut courir tout droit par là un moment. */
    private boolean clear(double x, double z, double a, int t) {
        double c = Math.cos(a);
        double s = Math.sin(a);
        return holds(x + c * 0.75, z + s * 0.75, t + 3) && holds(x + c * 1.5, z + s * 1.5, t + 6);
    }

    /** En sautant par là maintenant, il retombe sur du solide. */
    private boolean leap(double x, double z, double vx, double vz, double a, int t) {
        double c = Math.cos(a);
        double s = Math.sin(a);
        vx += c * 0.2;
        vz += s * 0.2;
        double bx = x;
        double bz = z;
        for (int i = 0; i < 12; i++) {
            bx = x;
            bz = z;
            double k = (i == 0 ? 0.13 : 0.026) * 0.98;
            vx += c * k;
            vz += s * k;
            x += vx;
            z += vz;
            double rub = i == 0 ? 0.546 : 0.91;
            vx *= rub;
            vz *= rub;
        }
        // Le jeu le pose avant de l'avancer : il faut du sol sous sa place du tick d'avant aussi
        return holds(bx, bz, t + 12) && holds(x, z, t + 12) && holds(x + c * 0.5, z + s * 0.5, t + 14);
    }

    /** Un essai : suit {@code given} ticks déjà écrits, puis improvise. Renvoie ce qu'il vaut. */
    private double run(double x, double z, double y, Vector v, int depth, int given, double a) {
        trial++;
        double vx = v.getX();
        double vz = v.getZ();
        double vy = v.getY();
        boolean air = y > 0.02;
        int used = 0;
        int t = 0;
        boolean fell = false;
        int side = r.nextBoolean() ? 1 : -1;
        while (t < depth) {
            boolean jump = false;
            if (t < given) {
                a = angle2[t];
                jump = hop2[t] && !air;
            } else if (!air) {
                if (r.nextInt(9) == 0) {
                    a += (r.nextDouble() - 0.5) * 1.6;
                }
                if (!clear(x, z, a, t)) {
                    if (leap(x, z, vx, vz, a, t)) {
                        jump = true;
                    } else {
                        for (int k = 1; k <= 8; k++) {
                            double b = a + (k + 1) / 2 * TURN * 2 * (k % 2 == 0 ? side : -side);
                            if (clear(x, z, b, t)) {
                                a = b;
                                break;
                            }
                            if (leap(x, z, vx, vz, b, t)) {
                                a = b;
                                jump = true;
                                break;
                            }
                        }
                    }
                } else if (r.nextDouble() < saver && leap(x, z, vx, vz, a, t)) {
                    jump = true;
                }
            }
            angle2[t] = a;
            hop2[t] = jump;
            t++;
            double c = Math.cos(a);
            double s = Math.sin(a);
            if (jump) {
                vx += c * 0.2;
                vz += s * 0.2;
                vy = 0.42;
            }
            double k = (air ? 0.026 : 0.13) * 0.98;
            double bx = x;
            double bz = z;
            vx += c * k;
            vz += s * k;
            x += vx;
            z += vz;
            double rub = air ? 0.91 : 0.546;
            vx *= rub;
            vz *= rub;
            if (jump) {
                air = true;
            }
            if (air) {
                y += vy;
                vy = (vy - 0.08) * 0.98;
                if (y > 0) {
                    continue;
                }
                air = false;
                y = 0;
                if (!holds(bx, bz, t)) { // posé avant d'avancer
                    fell = true;
                    break;
                }
            }
            if (!holds(x, z, t)) {
                fell = true;
                break;
            }
            used += use(x, z, t);
        }
        for (int i = t; i < depth; i++) {
            angle2[i] = a;
            hop2[i] = false;
        }
        double score = 10.0 * t / depth - used * 0.05;
        return score + (fell ? m.floors() > floor + 1 ? 2.5 * m.open(floor + 1, x, z) : 0 : 3 * m.open(floor, x, z) + 2 * m.region(floor, x, z, 160));
    }
}
