package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.util.Text;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Un panneau du kit des menus, posé dans le monde : images et textes placés autour d'un centre, en unités de menu (256
 * points d'image). Il peut grossir, avancer vers celui qui le regarde, et ses images tourner sur elles-mêmes.
 */
public final class HoloBoard {

    private static final double PX = 0.025;
    private static final Color CLEAR = Color.fromARGB(0, 0, 0, 0);

    /** {@code h} : hauteur d'une image en pixels de police (0 : un texte) ; {@code size} : son échelle. */
    private static final class Part {
        final TextDisplay display;
        final double x;
        final double y;
        final double z;
        final double h;
        double size;
        int lines = 1;
        double degrees;
        int every;

        Part(TextDisplay display, double x, double y, double z, double h, double size) {
            this.display = display;
            this.x = x;
            this.y = y;
            this.z = z;
            this.h = h;
            this.size = size;
        }
    }

    private final double unit;
    private final Consumer<Display> setup;
    private final List<Part> parts = new ArrayList<>();
    private Location at;
    private double grow = 1;
    private double lift;
    private int age;

    /** {@code at} : le centre, tourné vers celui qui regarde ; {@code unit} : blocs par unité de menu. */
    public HoloBoard(Location at, double unit, Consumer<Display> setup) {
        this.at = at.clone();
        this.at.setPitch(0);
        this.unit = unit;
        this.setup = setup;
    }

    /** Taille de départ (avant de grandir avec {@link #pose}). */
    public HoloBoard grow(double k) {
        grow = k;
        return this;
    }

    public TextDisplay image(double x, double y, double z, String name, Color tint, double size) {
        Part p = new Part(spawn(), x, y, z, Holo.sprite(name).h() / 8.0, size);
        p.display.text(Holo.image(name, tint));
        if (Holo.over(name)) {
            p.display.setTextOpacity(WorldMenu.OVER); // après les fonds : jamais de trou derrière une lueur
        }
        parts.add(p);
        p.display.setTransformation(shape(p, 0));
        return p.display;
    }

    /** Un texte centré, réduit s'il dépasse {@code maxWidth} unités (0 : jamais). */
    public TextDisplay text(double x, double y, double z, String mm, double size, double maxWidth) {
        Part p = new Part(spawn(), x, y, z, 0, maxWidth > 0 ? WorldMenu.fit(mm, size, maxWidth) : size);
        p.lines = mm.split("\n", -1).length;
        p.display.text(Text.mm(Holo.theme(mm)));
        p.display.setShadowed(!mm.contains("<font:xsmp:t"));
        p.display.setTextOpacity(WorldMenu.OVER);
        parts.add(p);
        p.display.setTransformation(shape(p, 0));
        return p.display;
    }

    public void retint(TextDisplay d, String name, Color tint) {
        d.text(Holo.image(name, tint));
    }

    /** Cette image tourne sans fin : {@code degrees} tous les {@code every} ticks (voir {@link #tick}). */
    public void spin(TextDisplay d, double degrees, int every) {
        for (Part p : parts) {
            if (p.display == d) {
                p.degrees = degrees;
                p.every = every;
            }
        }
    }

    private TextDisplay spawn() {
        return at.getWorld().spawn(at, TextDisplay.class, d -> {
            d.setPersistent(false);
            d.setBillboard(Display.Billboard.FIXED);
            d.setBackgroundColor(CLEAR);
            d.setLineWidth(4000);
            d.setBrightness(new Display.Brightness(15, 15));
            setup.accept(d);
        });
    }

    private Transformation shape(Part p, double angle) {
        double k = unit * grow;
        Vector3f to = new Vector3f((float) (p.x * k), (float) (p.y * k), (float) (p.z * unit + lift));
        if (p.h == 0) {
            float s = (float) (p.size * k);
            return new Transformation(to.add(0, (float) (-(9 * p.lines + 1) * PX / 2 * s), 0), new Quaternionf(), new Vector3f(s), new Quaternionf());
        }
        // Une image commence 9 pixels au-dessus du point d'accroche, un pixel vers la droite
        float s = (float) (Holo.SCALE * k * p.size);
        Quaternionf rot = new Quaternionf().rotateZ((float) Math.toRadians(angle));
        Vector3f center = rot.transform(new Vector3f((float) (PX * s), (float) ((9 - p.h / 2) * PX * s), 0));
        return new Transformation(to.sub(center), rot, new Vector3f(s, s, 1), new Quaternionf());
    }

    private double angle(Part p, int when) {
        return p.every == 0 ? 0 : p.degrees * when / p.every;
    }

    /** Le panneau prend cette taille et s'avance de {@code lift} blocs, en {@code ticks}. */
    public void pose(double k, double lift, int ticks) {
        this.grow = k;
        this.lift = lift;
        for (Part p : parts) {
            to(p, shape(p, angle(p, age + ticks)), ticks);
        }
    }

    private static void to(Part p, Transformation t, int ticks) {
        p.display.setInterpolationDelay(0);
        p.display.setInterpolationDuration(ticks);
        p.display.setTransformation(t);
    }

    /** Chaque tick : fait tourner ce qui tourne. */
    public void tick() {
        age++;
        for (Part p : parts) {
            if (p.every > 0 && age % p.every == 0) {
                to(p, shape(p, angle(p, age + p.every)), p.every);
            }
        }
    }

    public void move(Location to) {
        at = to.clone();
        at.setPitch(0);
        parts.forEach(p -> p.display.teleport(at));
    }

    public List<TextDisplay> displays() {
        return parts.stream().map(p -> p.display).toList();
    }

    public void remove() {
        parts.forEach(p -> p.display.remove());
        parts.clear();
    }
}
