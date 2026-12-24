package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * L'écran de chargement : un titre, une ligne, une barre et son pourcentage, posés devant une caméra immobile, par-dessus
 * un écran noir ({@link CameraFlight#curtain}). Seul ce joueur le voit.
 */
public final class LoadingBar {

    private static final float WIDTH = 0.3f;
    private static final float HEIGHT = 0.011f;

    private final Plugin plugin;
    private final Player p;
    private final Location at;
    private final List<TextDisplay> pieces = new ArrayList<>();

    /** {@code at} : là où est l'écran noir (voir {@link CameraFlight#curtainAt}). */
    public LoadingBar(Plugin plugin, Player p, Location at, String title, String line, double percent) {
        this.plugin = plugin;
        this.p = p;
        this.at = at;
        panel("<white><bold>" + title, 0.042f, 0.085f);
        panel("<gray>" + line, 0.014f, 0.06f);
        bar(WIDTH + 0.005f, HEIGHT + 0.005f, 0.001f, Color.fromARGB(255, 96, 96, 100));
        bar(WIDTH, HEIGHT, 0.002f, Color.fromARGB(255, 28, 28, 28));
        bar(WIDTH, HEIGHT, 0.003f, Color.fromARGB(255, 255, 92, 158));
        panel("", -0.052f, 0.08f);
        show(percent);
    }

    /**
     * L'avancement à afficher au tick suivant : en douceur vers le vrai chiffre ({@code step} % par tick au plus), sans
     * jamais reculer ni le dépasser.
     */
    public static double towards(double percent, double target, double step) {
        return target > percent ? Math.min(target, percent + Math.max(0.5, Math.min(step, (target - percent) / 6))) : percent;
    }

    /** La ligne sous le titre. */
    public void line(String mm) {
        pieces.get(1).text(Text.mm(mm));
    }

    public void show(double percent) {
        TextDisplay fill = pieces.get(4);
        float w = Math.max(0.0001f, WIDTH * (float) (percent / 100));
        fill.setInterpolationDuration(2);
        fill.setInterpolationDelay(0);
        fill.setTransformation(rect(w, HEIGHT, (w - WIDTH) / 2, -0.026f, 0.003f));
        pieces.get(5).text(Text.mm("<#ff8fb8><bold>" + (int) percent + " %"));
    }

    public void remove() {
        pieces.forEach(Display::remove);
    }

    /** Un texte, devant le noir : {@code y} et l'échelle pour une caméra à 0,35 bloc. */
    private void panel(String mm, float y, float scale) {
        piece(d -> {
            d.text(Text.mm(mm));
            d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            d.setTransformation(new Transformation(new Vector3f(0, y - 0.125f * scale, 0.004f), new Quaternionf(),
                    new Vector3f(scale, scale, scale), new Quaternionf()));
        });
    }

    private void bar(float w, float h, float z, Color color) {
        piece(d -> {
            d.text(Component.text(" "));
            d.setBackgroundColor(color);
            d.setTransformation(rect(w, h, 0, -0.026f, z));
        });
    }

    /** Un fond d'« espace » (5 × 10 pixels) étiré à w × h, centré en (x, y), avancé de z vers la caméra. */
    private static Transformation rect(float w, float h, float x, float y, float z) {
        float sx = w / 0.125f;
        float sy = h / 0.25f;
        return new Transformation(new Vector3f(x - 0.0125f * sx, y - 0.125f * sy, z), new Quaternionf(), new Vector3f(sx, sy, 1), new Quaternionf());
    }

    private void piece(Consumer<TextDisplay> setup) {
        TextDisplay d = at.getWorld().spawn(at, TextDisplay.class, e -> {
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            e.setTeleportDuration(0);
            e.setBillboard(Display.Billboard.CENTER);
            e.setBrightness(new Display.Brightness(15, 15));
            setup.accept(e);
        });
        p.showEntity(plugin, d);
        pieces.add(d);
    }
}
