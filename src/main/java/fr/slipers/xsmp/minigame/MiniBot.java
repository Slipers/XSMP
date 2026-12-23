package fr.slipers.xsmp.minigame;

import fr.slipers.xsmp.duel.BotLevel;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Snowball;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Un bot des mini-jeux à sol cassable. Il court, saute et creuse avec les mêmes règles qu'un joueur ; son niveau change la
 * distance à laquelle il voit les trous, le temps qu'il met à réagir et la précision de ses coups de pelle.
 */
final class MiniBot {

    static final String TAG = "xsmp_mini_bot";
    private static final String[] NAMES = {"Boulon", "Zigzag", "Flocon", "Turbo", "Patatras", "Pépin", "Gravier", "Moustik", "Caramel", "Tornade", "Pixel", "Biscotte"};
    /** Ticks entre deux décisions, ticks prévus à l'avance, hésitation, chance par tick de voir venir un trou. */
    private static final int[] THINK = {8, 6, 4, 2};
    private static final int[] AHEAD = {5, 7, 13, 20};
    /** TNT Run, à partir de Difficile : parcours essayés à chaque décision, et leur longueur en ticks. */
    private static final int[] TRIES = {0, 0, 5, 40};
    private static final int[] DEPTH = {0, 0, 16, 60};
    /** Et sa chance de sauter juste pour user moins de blocs. */
    private static final double[] THRIFT = {0, 0, 0, 0.12};
    private static final double[] NOISE = {1.6, 0.9, 0.4, 0.1};
    private static final double[] REFLEX = {0.3, 0.45, 0.85, 1};
    /** Spleef : ticks entre deux coups de pelle, chance de viser la bonne case, ticks entre deux boules de neige. */
    private static final int[] DIG = {12, 7, 4, 3};
    private static final double[] AIM = {0.4, 0.62, 0.85, 1};
    private static final int[] THROW = {0, 64, 36, 22};
    /** TNT Run : chance de rattraper une chute d'un double saut. */
    private static final double[] SAVE = {0, 0.45, 0.85, 1};
    private static final double REACH = 4.6;
    /** Il ne creuse pas si près de ses propres pieds (les débutants, si). */
    private static final double OWN = 1.6;

    final BotLevel level;
    final String name;
    final UUID id = UUID.randomUUID();
    private final Random r = new Random();
    private final MiniPlan plan = new MiniPlan();
    private Mannequin body;
    private float yaw;
    private float pitch;
    private Vector dir = new Vector();
    private boolean jump;
    private int ticks;
    private int nextThink;
    private int nextDig;
    private int nextThrow;
    private int floor = -1;
    private boolean saving;
    private Vector look;

    MiniBot(BotLevel level, String name) {
        this.level = level;
        this.name = name;
    }

    /** {@code n} noms différents, au hasard. */
    static List<String> names(int n) {
        List<String> all = new ArrayList<>(List.of(NAMES));
        Collections.shuffle(all);
        return all.subList(0, Math.min(n, all.size()));
    }

    Mannequin body() {
        return body;
    }

    boolean present() {
        return body != null && body.isValid() && !body.isDead();
    }

    void place(Location at, ItemStack tool) {
        if (!present()) {
            remove();
            body = at.getWorld().spawn(at, Mannequin.class, m -> {
                m.setPersistent(false);
                m.addScoreboardTag(TAG);
                m.setProfile(level.profile());
                m.setDescription(null);
                m.customName(Text.mm("<" + level.color + ">" + name));
                m.setCustomNameVisible(true);
                m.setCanPickupItems(false);
            });
        } else {
            body.teleport(at);
        }
        body.getEquipment().setItemInMainHand(tool);
        body.setVelocity(new Vector());
        yaw = at.getYaw();
        pitch = 0;
        body.setRotation(yaw, pitch);
        dir = new Vector();
        look = null;
        floor = -1;
        plan.forget();
        nextThink = 0;
        nextDig = 14 + r.nextInt(14);
        nextThrow = 50 + r.nextInt(30);
    }

    void remove() {
        if (body != null) {
            body.remove();
            body = null;
        }
    }

    private static java.lang.reflect.Field activated;
    private static java.lang.reflect.Field now;
    private static boolean noClock;

    /** Paper met en veille les entités loin des joueurs : il resterait figé, puis partirait d'un coup. */
    void stayAwake() {
        if (noClock || !present()) {
            return;
        }
        try {
            Object handle = body.getClass().getMethod("getHandle").invoke(body);
            if (activated == null) {
                activated = Class.forName("net.minecraft.world.entity.Entity").getField("activatedTick");
                now = Class.forName("net.minecraft.server.MinecraftServer").getField("currentTick");
            }
            activated.setLong(handle, now.getInt(null) + 20L);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            noClock = true; // autre version du serveur : il se réveille en approchant
        }
    }

    // ───────────────────────────── Chaque tick ─────────────────────────────

    void tick(FloorMatch m, MiniMatch.Seat me) {
        if (!present() || !body.isTicking()) {
            return;
        }
        ticks++;
        stayAwake();
        jump = false;
        int lv = level.ordinal();
        Location l = body.getLocation();
        double x = l.getX() - m.ground.ox;
        double z = l.getZ() - m.ground.oz;
        boolean onGround = body.isOnGround();
        int f = m.floorAt(l.getY());
        boolean tnt = m.stage.game == Game.TNT_RUN;
        if (onGround && f >= 0) {
            floor = f;
            saving = r.nextDouble() < SAVE[lv];
        }
        // Il vient de passer à travers le sol
        if (tnt && !onGround && floor >= 0 && saving && me.jumps > 0 && l.getY() < m.top(floor) - 0.35 && body.getVelocity().getY() < 0) {
            double[] to = m.shelter(floor, x, z, 4.5);
            saving = lv == 3;
            if (to == null && lv == 3 && floor == m.floors() - 1) {
                to = new double[]{x, z}; // plus rien autour : au moins une seconde de gagnée
            }
            if (to != null) {
                plan.forget();
                me.jumps--;
                Vector d = new Vector(to[0] - x, 0, to[1] - z);
                dir = d.lengthSquared() < 0.01 ? new Vector() : d.normalize();
                body.setVelocity(dir.clone().multiply(FloorMatch.HOP_SIDE).setY(FloorMatch.HOP_UP));
                m.hopEffect(l);
                return;
            }
        }
        if (f < 0) {
            f = Math.max(0, floor);
        }
        MiniMatch.Seat target = tnt ? null : m.nearest(me, l);
        if (tnt && TRIES[lv] > 0) {
            if (ticks >= nextThink && l.getY() > m.top(f) - 0.1) {
                nextThink = ticks + THINK[lv] + (lv == 3 ? 0 : r.nextInt(3));
                plan.think(m, f, x, z, onGround ? 0 : l.getY() - m.top(f), body.getVelocity(), DEPTH[lv], TRIES[lv], THRIFT[lv]);
            }
            boolean[] hop = new boolean[1];
            Vector d = plan.next(hop);
            if (d != null) {
                dir = d;
                jump = hop[0];
            }
        } else if (onGround) {
            Vector v = body.getVelocity();
            if (ticks >= nextThink || r.nextDouble() < REFLEX[lv] && hold(m, f, x, z, v, dir.getX(), dir.getZ(), false, 5, new double[2]) != CLEAR) {
                nextThink = ticks + THINK[lv] + r.nextInt(3);
                choose(m, f, x, z, v, target, tnt);
            }
        }
        if (!tnt) {
            fight(m, me, f, l, target);
        }
        walk(dir, true);
        turn();
    }

    /** Aucun trou en vue. */
    private static final int CLEAR = 1000;

    /**
     * Combien de ticks il tiendrait debout en courant par là avec son élan de maintenant ({@link #CLEAR} : pas de trou en
     * {@code ahead} ticks) ; {@code hop} : en sautant tout de suite (0 : il retomberait dans un trou). {@code end} reçoit où
     * il serait alors.
     */
    private static int hold(FloorMatch m, int f, double x, double z, Vector v, double dx, double dz, boolean hop, int ahead, double[] end) {
        double vx = v.getX() + (hop ? dx * 0.2 : 0);
        double vz = v.getZ() + (hop ? dz * 0.2 : 0);
        double y = 0;
        double vy = 0.42;
        boolean air = hop;
        end[0] = x;
        end[1] = z;
        for (int t = 1; t <= ahead || air; t++) {
            double a = (air ? 0.026 : 0.13) * 0.98;
            double bx = x;
            double bz = z;
            vx += dx * a;
            vz += dz * a;
            x += vx;
            z += vz;
            double rub = air ? 0.91 : 0.546;
            vx *= rub;
            vz *= rub;
            if (air) {
                y += vy;
                vy = (vy - 0.08) * 0.98;
                if (y > 0) {
                    continue;
                }
                air = false;
                if (!m.holds(f, bx, bz, t) || !m.holds(f, x, z, t)) { // le jeu le pose avant de l'avancer
                    return 0;
                }
            }
            if (!m.holds(f, x, z, t)) {
                return t;
            }
            end[0] = x;
            end[1] = z;
        }
        return CLEAR;
    }

    /** Choisit où courir : loin des trous, vers les endroits encore pleins, et vers l'adversaire au Spleef. */
    private void choose(FloorMatch m, int f, double x, double z, Vector v, MiniMatch.Seat target, boolean tnt) {
        int lv = level.ordinal();
        int ahead = AHEAD[lv];
        double base = r.nextDouble() * Math.PI / 8;
        Vector best = new Vector();
        double top = -1e9;
        double[] end = new double[2];
        Vector goal = null;
        double far = 0;
        if (target != null) {
            Location t = m.where(target);
            if (t != null) {
                goal = new Vector(t.getX() - m.ground.ox - x, 0, t.getZ() - m.ground.oz - z);
                far = goal.length();
                goal = far < 0.01 ? null : goal.multiply(1 / far);
            }
        }
        boolean leap = false;
        for (int i = tnt ? 1 : 0; i <= 16; i++) {
            // 0 : ne plus bouger (il freine), seulement au Spleef
            double a = base + i * Math.PI / 8;
            double dx = i == 0 ? 0 : Math.cos(a);
            double dz = i == 0 ? 0 : Math.sin(a);
            int t = hold(m, f, x, z, v, dx, dz, false, ahead, end);
            boolean hop = false;
            if (t != CLEAR && lv >= 1 && i > 0) {
                double[] over = new double[2];
                int j = hold(m, f, x, z, v, dx, dz, true, ahead, over);
                if (j > t) {
                    t = j;
                    hop = true;
                    end = over;
                }
            }
            double score = t == CLEAR ? 3 : 3.0 * t / (ahead + 1) - (t <= 5 ? 2.2 : 0);
            if (t > 5) {
                score += m.open(f, end[0], end[1]) * (tnt ? 2.4 : 1.2) - (hop && !tnt ? 0.5 : 0);
            }
            score += (dir.getX() * dx + dir.getZ() * dz) * 0.6 + r.nextDouble() * NOISE[lv] - (i == 0 ? 0.6 : 0);
            if (goal != null && i > 0) {
                double toward = goal.getX() * dx + goal.getZ() * dz;
                score += far > 3.8 ? toward * 1.1 : far < 2.6 ? -toward * 1.3 : 0;
            }
            if (score > top) {
                top = score;
                best = new Vector(dx, 0, dz);
                leap = hop;
            }
        }
        dir = best;
        jump = leap;
    }

    private void fight(FloorMatch m, MiniMatch.Seat me, int f, Location l, MiniMatch.Seat target) {
        int lv = level.ordinal();
        look = null;
        if (target == null) {
            return;
        }
        Location t = m.where(target);
        if (t == null) {
            return;
        }
        double dist = t.distance(l);
        Vector v = m.speed(target);
        if (dist < REACH + 1.5) {
            look = t.toVector();
        }
        if (dist < REACH && ticks >= nextDig && m.floorAt(t.getY()) == f) {
            nextDig = ticks + DIG[lv] + r.nextInt(3);
            double lead = lv >= 2 ? 5 : lv == 1 ? 2 : 0;
            double tx = t.getX() - m.ground.ox + v.getX() * lead;
            double tz = t.getZ() - m.ground.oz + v.getZ() * lead;
            if (r.nextDouble() > AIM[lv]) {
                tx += r.nextInt(3) - 1;
                tz += r.nextInt(3) - 1;
            }
            int cx = (int) Math.floor(tx);
            int cz = (int) Math.floor(tz);
            int mx = (int) Math.floor(l.getX() - m.ground.ox);
            int mz = (int) Math.floor(l.getZ() - m.ground.oz);
            if (!m.solid(f, tx, tz) && lv >= 1) {
                // Déjà creusé : une case voisine, du côté où il va
                int[] near = m.beside(f, cx, cz, v);
                if (near != null) {
                    cx = near[0];
                    cz = near[1];
                }
            }
            double own = Math.hypot(cx + 0.5 - (l.getX() - m.ground.ox), cz + 0.5 - (l.getZ() - m.ground.oz));
            if ((cx != mx || cz != mz) && (lv == 0 || own > OWN) && m.dig(f, cx, cz)) {
                look = new Vector(m.ground.ox + cx + 0.5, m.top(f), m.ground.oz + cz + 0.5);
                body.swingMainHand();
            }
        } else if (THROW[lv] > 0 && ticks >= nextThrow && dist > 5 && dist < 18) {
            nextThrow = ticks + THROW[lv] + r.nextInt(12);
            Vector aim = t.toVector().add(v.clone().multiply(dist / 1.5 * 0.8)).add(new Vector(0, -0.6 + dist * dist * 0.0062, 0));
            Vector from = l.toVector().add(new Vector(0, 1.52, 0));
            Vector shot = aim.subtract(from).normalize().multiply(1.5);
            double miss = 0.05 * (3 - lv);
            shot.add(new Vector((r.nextDouble() - 0.5) * miss, (r.nextDouble() - 0.5) * miss, (r.nextDouble() - 0.5) * miss));
            body.launchProjectile(Snowball.class, shot);
            body.swingMainHand();
            l.getWorld().playSound(l, Sound.ENTITY_SNOWBALL_THROW, SoundCategory.PLAYERS, 0.5f, 0.5f);
            look = t.toVector();
        }
    }

    private void walk(Vector to, boolean sprint) {
        Vector v = body.getVelocity();
        boolean ground = body.isOnGround();
        if (to.lengthSquared() > 1.0e-4) {
            v.add(to.clone().multiply((ground ? sprint ? 0.13 : 0.1 : sprint ? 0.026 : 0.02) * 0.98));
        }
        if (jump && ground) {
            v.setY(0.42);
            if (sprint) {
                v.add(to.clone().multiply(0.2));
            }
        }
        body.setVelocity(v);
    }

    /** La tête tourne vers ce qu'il regarde, à une vitesse de joueur. */
    private void turn() {
        double wantYaw = yaw;
        double wantPitch = 8;
        if (look != null) {
            Vector d = look.clone().subtract(body.getEyeLocation().toVector());
            wantYaw = Math.toDegrees(Math.atan2(-d.getX(), d.getZ()));
            wantPitch = Math.toDegrees(-Math.atan2(d.getY(), Math.hypot(d.getX(), d.getZ())));
        } else if (dir.lengthSquared() > 0.01) {
            wantYaw = Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ()));
        }
        double speed = 14 + level.ordinal() * 9;
        double dy = wantYaw - yaw;
        dy -= Math.rint(dy / 360) * 360;
        yaw += (float) Math.max(-speed, Math.min(speed, dy));
        pitch += (float) Math.max(-speed, Math.min(speed, wantPitch - pitch));
        body.setRotation(yaw, pitch);
    }

    static ItemStack hand(Game g) {
        return g == Game.SPLEEF ? new ItemStack(Material.DIAMOND_SHOVEL) : null;
    }
}
