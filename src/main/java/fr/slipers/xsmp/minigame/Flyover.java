package fr.slipers.xsmp.minigame;

import fr.slipers.xsmp.duel.BotLevel;
import fr.slipers.xsmp.gui.CameraFlight;
import fr.slipers.xsmp.gui.Holo;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * L'arrivée dans une map de mini-jeu. Sols qui se cassent : la caméra fait le tour des plateaux, descend derrière le joueur
 * et entre dans ses yeux. Courses : elle remonte le parcours à reculons (les anneaux, les plateformes défilent), dépasse la
 * ligne de départ, et finit de même. Tout le trajet est tracé d'avance, sans passer dans un bloc.
 */
final class Flyover extends CameraFlight {

    /** Une image du trajet, dans les coordonnées de la map. */
    record Shot(double x, double y, double z, float yaw, float pitch) {
    }

    /** Durées (ticks) : le tour ou le parcours, en entier puis en court (tout le monde a déjà vu la map). */
    private static final int FLOORS = 160;
    private static final int FLOORS_BRIEF = 64;
    private static final int COURSE = 124;
    private static final int COURSE_BRIEF = 40;
    /** Courses : ticks entre le bout du recul et l'arrivée dans ses yeux, et avant ce bout où l'on commence à y aller. */
    private static final int ENTER = 22;
    private static final int TURN = 26;
    /** Le regard est la moyenne de celui des ticks d'avant et d'après. */
    private static final int SOFT = 7;
    /** Part de son recul que la caméra passe à freiner. */
    private static final double BRAKE = 0.55;
    static final int LONGEST = FLOORS;
    /** Demi-tour au-delà de la ligne de départ : jusqu'où la caméra recule derrière lui, et de combien elle le domine. */
    private static final double BEHIND = 5.5;
    private static final double OVER = 2.1;

    private final MiniMatch match;
    private final Ground ground;
    private final List<Shot> shots;
    private Vector focus;

    /** L'arrivée, jusqu'à cette place. */
    Flyover(MiniMatch match, Player p, Plan.Spot spot, boolean brief, List<Player> others, List<Flyover> group) {
        super(match.plugin, p, others, group);
        this.match = match;
        this.ground = match.ground;
        this.shots = path(ground, spot, brief);
    }

    /** Le retour au menu. */
    Flyover(MiniMatch match, Player p, List<Player> others) {
        super(match.plugin, p, others, List.of());
        this.match = match;
        this.ground = match.ground;
        this.shots = List.of();
    }

    // ───────────────────────────── Le voyage ─────────────────────────────

    @Override
    protected World world() {
        return ground.world;
    }

    private Location place(Shot s) {
        return new Location(ground.world, ground.ox + s.x(), s.y(), ground.oz + s.z(), s.yaw(), s.pitch());
    }

    @Override
    protected Vector start() {
        return place(shots.getFirst()).toVector();
    }

    /** Ce qu'il regarde au début ; au retour, ce dont il s'éloigne. */
    @Override
    protected Vector center() {
        if (leaving) {
            return focus.clone();
        }
        Location first = place(shots.getFirst());
        return first.toVector().add(first.getDirection().multiply(10));
    }

    @Override
    protected String[] title() {
        return new String[]{"Chargement de la map", match.stage.label};
    }

    @Override
    protected long[] area() {
        return ground.area();
    }

    @Override
    protected void begun() {
        p.playSound(p, Sound.ITEM_ELYTRA_FLYING, 0.25f, 1.4f);
        p.playSound(p, Sound.ENTITY_BREEZE_WIND_BURST, 0.5f, 0.7f);
        ground.parade(p);
        String under = match.stage.game.label + (match.party.training ? " · Entraînement" : "");
        p.showTitle(Title.title(Text.mm(Holo.title("<" + match.stage.color + ">" + match.stage.label)), Text.mm(Holo.tech("<gray>" + under)),
                Title.Times.times(Duration.ofMillis(400), Duration.ofMillis(2300), Duration.ofMillis(600))));
    }

    @Override
    protected void frame(int tick) {
        move(place(shots.get(Math.min(tick, shots.size()) - 1)));
        if (tick == shots.size() - 30) {
            p.playSound(p, Sound.ENTITY_PHANTOM_FLAP, 0.4f, 0.7f);
        }
        if (tick >= shots.size() && arrive()) {
            p.playSound(p, Sound.ENTITY_BREEZE_LAND, 0.6f, 1.2f);
            done.accept(p);
        }
    }

    @Override
    public void leave() {
        Location eye = p.getEyeLocation();
        if (ground.plan.floors.isEmpty()) {
            Vector ahead = eye.getDirection().setY(0);
            focus = eye.toVector().add(ahead.lengthSquared() < 1.0e-4 ? new Vector(14, 0, 0) : ahead.normalize().multiply(14)).subtract(new Vector(0, 2, 0));
        } else {
            focus = new Vector(ground.ox + 0.5, eye.getY() - 2, ground.oz + 0.5);
        }
        super.leave();
    }

    // ───────────────────────────── Le trajet ─────────────────────────────

    static List<Shot> path(Ground g, Plan.Spot spot, boolean brief) {
        return g.plan.floors.isEmpty() ? along(g, spot, brief) : around(g, spot, brief);
    }

    /** Sols : trois quarts de tour en tournant de moins en moins vite, puis une descente derrière lui jusqu'à ses yeux. */
    private static List<Shot> around(Ground g, Plan.Spot spot, boolean brief) {
        Vector mid = new Vector(0.5, spot.y(), 0.5);
        if (g.tour == null) {
            g.tour = circle(g.world, mid.clone().add(new Vector(g.ox, 0, g.oz)), 42, 27);
        }
        double r0 = Math.hypot(spot.x() - mid.getX(), spot.z() - mid.getZ());
        double a0 = Math.atan2(spot.z() - mid.getZ(), spot.x() - mid.getX());
        int n = brief ? FLOORS_BRIEF : FLOORS;
        double turn = brief ? 1.3 : 4.7;
        List<Shot> best = null;
        double least = Double.MAX_VALUE;
        for (double low : new double[]{1.4, 1, 2, 0.7, 3}) {
            for (int way = 1; way >= -1; way -= 2) {
                List<Shot> all = new ArrayList<>(n);
                double cost = 0;
                for (int i = 1; i <= n && cost < least; i++) {
                    double u = i / (double) n;
                    double a = a0 - way * turn * (1 - coast(u / 0.9, 0.55));
                    double k = smoother((u - (brief ? 0.1 : 0.48)) / (brief ? 0.9 : 0.52));
                    double r = g.tour[0] + (r0 - g.tour[0]) * k;
                    double y = g.tour[1] + (EYE - g.tour[1]) * (1 - Math.pow(1 - k, low));
                    Vector at = mid.clone().add(new Vector(Math.cos(a) * r, y, Math.sin(a) * r));
                    all.add(shot(at, mid.clone().add(new Vector(0, EYE * k, 0)).subtract(at)));
                    cost += blocked(g, at);
                }
                if (cost < least) {
                    least = cost;
                    best = all;
                }
                if (least == 0) {
                    return end(best, spot);
                }
            }
        }
        return end(best, spot);
    }

    /** Courses : à reculons le long du parcours, puis derrière lui et dans ses yeux. */
    private static List<Shot> along(Ground g, Plan.Spot spot, boolean brief) {
        boolean fly = !g.plan.rings.isEmpty();
        List<Vector> way = g.way == null ? g.way = way(g) : g.way;
        double from = Math.min(way.size() - 2, brief ? fly ? 44 : 26 : fly ? 150 : 92);
        double ahead = fly ? 34 : 18;
        int back = brief ? COURSE_BRIEF : COURSE;
        int n = back + ENTER;
        Vector eye = new Vector(spot.x(), spot.y() + EYE, spot.z());
        Vector dir = new Location(null, 0, 0, 0, spot.yaw(), 0).getDirection();
        // D'abord la hauteur au-dessus du parcours, puis la façon de passer derrière lui : la première qui ne gêne rien
        double up = 0;
        double least = Double.MAX_VALUE;
        for (double u : fly ? new double[]{0, 1.5, 3, 5} : new double[]{7, 9, 6, 11, 14, 18, 5, 23}) {
            double cost = 0;
            for (int i = 1; i <= back && cost < least; i++) {
                double s = from - (from + BEHIND) * coast(i / (double) back, BRAKE);
                if (s < 16) {
                    break;
                }
                Vector at = at(way, s).add(new Vector(0, u, 0));
                cost += blocked(g, at) + (i % 3 == 0 && !shows(g, at, at(way, s + ahead * 0.6)) ? 0.3 : 0);
            }
            if (cost < least) {
                least = cost;
                up = u;
            }
            if (least == 0) {
                break;
            }
        }
        List<Shot> best = null;
        least = Double.MAX_VALUE;
        for (double behind : new double[]{BEHIND, 4, 2.8, 1.6, 0.4}) {
            for (double over : new double[]{OVER, 1.2, 3.2}) {
                List<Shot> all = new ArrayList<>(n);
                double cost = 0;
                for (int i = 1; i <= n && cost < least; i++) {
                    double s = from - (from + behind) * coast(i / (double) back, BRAKE);
                    // Sur le parcours, un peu au-dessus ; près du départ, dans l'axe de sa place, puis derrière lui
                    Vector on = at(way, s).add(new Vector(0, up, 0));
                    Vector line = eye.clone().add(dir.clone().multiply(s)).add(new Vector(0, over, 0));
                    double into = smoother((i - back + TURN) / (double) (TURN + ENTER));
                    Vector at = mix(mix(on, line, smooth(fly ? (36 - s) / 34 : (20 - s) / 18)), eye, into);
                    Vector look = at(way, s + ahead).subtract(at).normalize();
                    all.add(shot(at, mix(look, dir, smooth((i - back + 20) / (double) (20 + ENTER)))));
                    cost += s < 36 ? blocked(g, at) : 0;
                }
                if (cost < least) {
                    least = cost;
                    best = all;
                }
                if (least == 0) {
                    return end(best, spot);
                }
            }
        }
        return end(best, spot);
    }

    /** De cette caméra, on voit bien cet endroit : ni mur, ni feuillage, ni eau devant. */
    private static boolean shows(Ground g, Vector from, Vector to) {
        Vector d = to.clone().add(new Vector(0, 1, 0)).subtract(from);
        int reach = (int) d.length();
        for (int k = 1; k < reach; k++) {
            Vector v = from.clone().add(d.clone().multiply(k / (double) reach));
            Material m = g.world.getBlockAt((int) Math.floor(g.ox + v.getX()), (int) Math.floor(v.getY()), (int) Math.floor(g.oz + v.getZ())).getType();
            if (m.isOccluding() && m != Material.BARRIER || org.bukkit.Tag.LEAVES.isTagged(m) || m == Material.WATER || m == Material.LAVA) {
                return false;
            }
        }
        return true;
    }

    /** Un regard qui ne tourne jamais sec, et la dernière image exactement dans ses yeux : on ne sent pas la caméra les lui rendre. */
    private static List<Shot> end(List<Shot> all, Plan.Spot spot) {
        int n = all.size();
        all.set(n - 1, new Shot(spot.x(), spot.y() + EYE, spot.z(), spot.yaw(), spot.pitch()));
        float[] yaw = new float[n];
        for (int i = 0; i < n; i++) {
            yaw[i] = i == 0 ? all.getFirst().yaw() : yaw[i - 1] + wrap(all.get(i).yaw() - yaw[i - 1]);
        }
        List<Shot> soft = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            int w = Math.min(SOFT, Math.min(i, n - 1 - i));
            float y = 0;
            float p = 0;
            for (int k = i - w; k <= i + w; k++) {
                y += yaw[k];
                p += all.get(k).pitch();
            }
            Shot s = all.get(i);
            soft.add(new Shot(s.x(), s.y(), s.z(), wrap(y / (2 * w + 1)), p / (2 * w + 1)));
        }
        return soft;
    }

    private static Shot shot(Vector at, Vector look) {
        Location l = new Location(null, 0, 0, 0).setDirection(look);
        return new Shot(at.getX(), at.getY(), at.getZ(), l.getYaw(), l.getPitch());
    }

    /** Le début du parcours, un point par bloc parcouru, en courbe douce : la ligne des anneaux, ou le dessus des appuis. */
    private static List<Vector> way(Ground g) {
        List<Vector> raw = new ArrayList<>();
        if (g.plan.rings.isEmpty()) {
            g.plan.steps.forEach(s -> raw.add(new Vector(s.x(), s.y(), s.z())));
        } else {
            Trace t = Trace.level(g.stage, g.plan, BotLevel.EXPERT);
            for (int k = 0; k <= t.time; k += Trace.EVERY) {
                Plan.Spot s = t.at(k);
                raw.add(new Vector(s.x(), s.y(), s.z()));
            }
        }
        List<Vector> even = new ArrayList<>();
        double left = 0;
        for (int i = 0; i + 1 < raw.size() && even.size() < 220; i++) {
            Vector a = raw.get(i);
            Vector b = raw.get(i + 1);
            double d = a.distance(b);
            for (; left < d; left += 1) {
                even.add(mix(a, b, left / d));
            }
            left -= d;
        }
        int wide = g.plan.rings.isEmpty() ? 9 : 5;
        List<Vector> soft = new ArrayList<>(even.size());
        for (int i = 0; i < even.size(); i++) {
            int w = Math.min(wide, Math.min(i, even.size() - 1 - i));
            Vector sum = new Vector();
            for (int k = i - w; k <= i + w; k++) {
                sum.add(even.get(k));
            }
            soft.add(sum.multiply(1.0 / (2 * w + 1)));
        }
        return soft;
    }

    private static Vector at(List<Vector> way, double s) {
        double k = Math.max(0, Math.min(way.size() - 1.001, s));
        return mix(way.get((int) k), way.get((int) k + 1), k - (int) k);
    }

    private static Vector mix(Vector a, Vector b, double k) {
        return a.clone().multiply(1 - k).add(b.clone().multiply(k));
    }

    /** 1 si la caméra serait dans un bloc (ou l'effleurerait). */
    private static int blocked(Ground g, Vector v) {
        for (double[] m : MARGIN) {
            Material b = g.world.getBlockAt((int) Math.floor(g.ox + v.getX() + m[0]), (int) Math.floor(v.getY() + m[1]), (int) Math.floor(g.oz + v.getZ() + m[2])).getType();
            if (!b.isAir() && b != Material.BARRIER && b != Material.LIGHT && (b.isSolid() || b == Material.WATER || b == Material.LAVA)) {
                return 1;
            }
        }
        return 0;
    }

    private static final double[][] MARGIN = {{0, 0, 0}, {0.3, 0, 0.3}, {-0.3, 0, -0.3}, {0.3, 0, -0.3}, {-0.3, 0, 0.3}, {0, 0.3, 0}, {0, -0.3, 0}};

    /** Part du chemin faite au temps {@code u} (0 → 1) : vitesse égale, puis un freinage tout en douceur sur la fin. */
    private static double coast(double u, double brake) {
        u = Math.max(0, Math.min(1, u));
        double x = u - (1 - brake);
        double done = x <= 0 ? u : 1 - brake + x / 2 + brake / (2 * Math.PI) * Math.sin(Math.PI * x / brake);
        return done / (1 - brake / 2);
    }

    /** Départ et arrivée sans le moindre à-coup. */
    private static double smoother(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * t * (10 - 15 * t + 6 * t * t);
    }
}
