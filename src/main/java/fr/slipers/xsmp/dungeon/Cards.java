package fr.slipers.xsmp.dungeon;

import fr.slipers.xsmp.gui.Holo;
import fr.slipers.xsmp.gui.HoloBoard;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Des cartes de verre qui flottent devant un joueur (lui seul les voit) : il en regarde une, elle s'avance, il clique pour
 * la prendre. Elles restent posées dans la salle, et se remettent devant lui s'il s'éloigne.
 */
public final class Cards {

    /** {@code icon} : une icône des menus ; {@code text} : une ou deux lignes ; {@code level} : petit repère en haut (vide si aucun). */
    public record Card(String title, String color, String text, String level, String icon, Runnable pick) {
        Color tint() {
            return Color.fromRGB(Integer.parseInt(color.substring(1), 16));
        }
    }

    private static final double UNIT = 2;
    private static final double W = 0.56 * UNIT;
    private static final double H = 0.88 * UNIT;
    private static final double GAP = W + 0.18;
    private static final double AWAY = 2.7;
    /** Où il y a de la place pour les cartes, si un mur ou un coffre est juste devant. */
    private static final int[] TURNS = {0, 40, -40, 80, -80, 120, -120, 160, -160};

    private final Plugin plugin;
    private final Player viewer;
    private final List<Card> cards;
    private final Consumer<Display> tag;
    private final List<HoloBoard> shown = new ArrayList<>();
    private final List<TextDisplay> glass = new ArrayList<>();
    private Location center;
    /** Taille des cartes : plus petites quand la place manque, elles tiennent toujours dans la vue. */
    private double size = 1;
    private float yaw;
    private int over = -1;
    private int age;
    private boolean done;

    public Cards(Plugin plugin, Player viewer, List<Card> cards, Consumer<Display> tag) {
        this.plugin = plugin;
        this.viewer = viewer;
        this.cards = cards;
        this.tag = tag;
        place();
        for (int i = 0; i < cards.size(); i++) {
            shown.add(draw(i));
        }
        viewer.playSound(viewer, Sound.BLOCK_ENCHANTMENT_TABLE_USE, 0.7f, 1.6f);
    }

    private void place() {
        Location eye = viewer.getEyeLocation();
        double half = (cards.size() - 1) / 2.0 * GAP + W / 2;
        yaw = eye.getYaw();
        double away = 0;
        for (int turn : TURNS) {
            double free = Math.min(AWAY, room(eye, eye.getYaw() + turn, half));
            if (free > away + 0.2) {
                yaw = eye.getYaw() + turn;
                away = free;
            }
            if (away >= 1.5) {
                break;
            }
        }
        away = Math.max(1.3, away);
        size = away / AWAY;
        double r = Math.toRadians(yaw);
        center = eye.clone().add(-Math.sin(r) * away, -0.05, Math.cos(r) * away);
        center.setYaw(yaw + 180);
        center.setPitch(0);
        // Une marche ou un socle dessous : les cartes passent au-dessus
        double need = H / 2 * size + 0.12;
        double up = 0;
        for (int i = 0; i < cards.size(); i++) {
            RayTraceResult hit = center.getWorld().rayTraceBlocks(spot(i), new Vector(0, -1, 0), need, FluidCollisionMode.NEVER, true);
            if (hit != null) {
                up = Math.max(up, need - (center.getY() - hit.getHitPosition().getY()));
            }
        }
        center.add(0, Math.min(0.7, up), 0);
    }

    /** La place libre devant l'œil dans cette direction, sur toute la largeur des cartes. */
    private static double room(Location eye, float yaw, double half) {
        double r = Math.toRadians(yaw);
        double free = AWAY + 1;
        for (int i = -2; i <= 2; i++) {
            for (int j = -1; j <= 1; j += 2) {
                double x = i / 2.0 * half;
                Vector to = new Vector(-Math.sin(r) * AWAY - Math.cos(r) * x, j * 0.7, Math.cos(r) * AWAY - Math.sin(r) * x);
                RayTraceResult hit = eye.getWorld().rayTrace(eye, to, to.length() * 1.2, FluidCollisionMode.NEVER, true, 0, e -> e instanceof Interaction);
                if (hit != null) {
                    double part = hit.getHitPosition().distance(eye.toVector()) / to.length();
                    free = Math.min(free, part * AWAY - 0.3);
                }
            }
        }
        return free;
    }

    /** Le milieu de la carte {@code i}. */
    private Vector at(int i) {
        double x = (i - (cards.size() - 1) / 2.0) * GAP * size;
        double r = Math.toRadians(yaw);
        return center.toVector().add(new Vector(-Math.cos(r) * x, 0, -Math.sin(r) * x));
    }

    private Location spot(int i) {
        Vector v = at(i);
        return new Location(center.getWorld(), v.getX(), v.getY(), v.getZ(), yaw + 180, 0);
    }

    private HoloBoard draw(int i) {
        Card c = cards.get(i);
        HoloBoard b = new HoloBoard(spot(i), UNIT, d -> {
            d.setVisibleByDefault(false);
            d.setTeleportDuration(3);
            tag.accept(d);
        }).grow(0.02);
        glass.add(b.image(0, 0, 0, "carte", c.tint(), 1));
        TextDisplay ring = b.image(0, 0.17, 0.006, "anneau", c.tint(), 0.66);
        b.spin(ring, i % 2 == 0 ? 24 : -24, 20);
        b.image(0, 0.17, 0.012, c.icon(), Color.WHITE, 1.02);
        b.text(0, -0.15, 0.012, Holo.title("<" + c.color() + ">" + c.title()), 0.36, 0.49);
        b.text(0, -0.285, 0.012, Holo.tech("<#d5deef>" + c.text()), 0.2, 0.49);
        if (!c.level().isEmpty()) {
            b.text(0, 0.385, 0.012, Holo.tech("<white>" + c.level()), 0.15, 0.4);
        }
        b.displays().forEach(d -> viewer.showEntity(plugin, d));
        return b;
    }

    /** Un tick : la carte regardée s'avance ; trop loin, les cartes reviennent devant lui. */
    public void tick() {
        if (done || !viewer.isOnline()) {
            return;
        }
        age++;
        shown.forEach(HoloBoard::tick);
        if (age == 2) {
            shown.forEach(b -> b.pose(size, 0, 4));
        }
        if (age < 7) {
            return;
        }
        Location eye = viewer.getEyeLocation();
        if (eye.getWorld() != center.getWorld()) {
            return;
        }
        if (eye.distanceSquared(center) > 34) {
            place();
            light(-1);
            for (int i = 0; i < shown.size(); i++) {
                shown.get(i).move(spot(i));
                shown.get(i).pose(size, 0, 3);
            }
            return;
        }
        int found = looked(eye);
        if (found != over) {
            light(found);
            if (found >= 0) {
                viewer.playSound(viewer, Sound.BLOCK_NOTE_BLOCK_HAT, 0.3f, 1.8f);
            }
        }
    }

    /** Éclaire cette carte et l'avance ; l'ancienne reprend sa place. */
    private void light(int next) {
        for (int i : new int[]{over, next}) {
            if (i >= 0) {
                boolean on = i == next;
                shown.get(i).pose(on ? size * 1.1 : size, on ? size * 0.26 : 0, 3);
                shown.get(i).retint(glass.get(i), on ? "carte_on" : "carte", cards.get(i).tint());
            }
        }
        over = next;
    }

    /** La carte que croise son regard (-1 : aucune). */
    private int looked(Location eye) {
        Vector dir = eye.getDirection();
        double r = Math.toRadians(yaw);
        Vector normal = new Vector(-Math.sin(r), 0, Math.cos(r));
        double k = dir.dot(normal);
        if (k < 0.05) {
            return -1;
        }
        double t = center.toVector().subtract(eye.toVector()).dot(normal) / k;
        if (t < 0) {
            return -1;
        }
        Vector hit = eye.toVector().add(dir.multiply(t));
        for (int i = 0; i < cards.size(); i++) {
            Vector v = at(i);
            double dx = Math.hypot(hit.getX() - v.getX(), hit.getZ() - v.getZ());
            if (dx < GAP / 2 * size && Math.abs(hit.getY() - v.getY()) < H / 2 * size + 0.1) {
                return i;
            }
        }
        return -1;
    }

    /** Un clic : vrai s'il a pris une carte. */
    public boolean click() {
        if (done || over < 0 || age < 8) {
            return false;
        }
        take(over);
        return true;
    }

    /** Prend une carte au hasard (temps écoulé). */
    public void random() {
        if (!done) {
            take(java.util.concurrent.ThreadLocalRandom.current().nextInt(cards.size()));
        }
    }

    private void take(int i) {
        done = true;
        viewer.playSound(viewer, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.4f);
        viewer.playSound(viewer, Sound.ENTITY_PLAYER_LEVELUP, 0.5f, 1.6f);
        Runnable pick = cards.get(i).pick();
        remove();
        pick.run();
    }

    public boolean done() {
        return done;
    }

    public int size() {
        return cards.size();
    }

    public void remove() {
        done = true;
        shown.forEach(HoloBoard::remove);
        shown.clear();
        glass.clear();
    }
}
