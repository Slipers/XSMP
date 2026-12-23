package fr.slipers.xsmp.minigame;

import fr.slipers.xsmp.gui.HoloBoard;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Ce qui s'ajoute au décor en blocs le temps d'une partie : néons et panneaux lumineux. */
final class Scenery {

    final List<Entity> entities = new ArrayList<>();
    final List<HoloBoard> boards = new ArrayList<>();

    /** {@code setup} : réglages communs à tout ce qui apparaît (jamais enregistré, visible de qui…). */
    Scenery(World w, Plan p, int ox, int oz, Consumer<Display> setup) {
        for (Plan.Glow g : p.glows) {
            entities.add(w.spawn(new Location(w, ox + g.x(), g.y(), oz + g.z()), BlockDisplay.class, d -> {
                d.setBlock(g.data());
                d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f((float) g.w(), (float) g.h(), (float) g.d()), new Quaternionf()));
                d.setBrightness(new Display.Brightness(15, 15));
                d.setViewRange(3);
                setup.accept(d);
            }));
        }
        for (Plan.Sign s : p.signs) {
            HoloBoard b = new HoloBoard(new Location(w, ox + s.x(), s.y(), oz + s.z(), s.yaw(), 0), s.unit(), d -> {
                d.setBillboard(Display.Billboard.VERTICAL); // lisible d'où que l'on arrive
                d.setViewRange(3);
                setup.accept(d);
            });
            Color c = Color.fromRGB(s.color());
            var ring = b.image(0, 0, 0, "anneau_fin", c, 0.62);
            b.spin(ring, s.spin(), 10);
            b.image(0, 0, 0.02, s.image(), c, 0.3);
            boards.add(b);
        }
    }

    void remove() {
        entities.forEach(Entity::remove);
        boards.forEach(HoloBoard::remove);
        entities.clear();
        boards.clear();
    }
}
