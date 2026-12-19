package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Glyphs;
import fr.slipers.xsmp.util.Text;
import com.destroystokyo.paper.profile.ProfileProperty;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.object.ObjectContents;
import net.kyori.adventure.text.object.PlayerHeadObjectContents;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Menu plein écran (façon menus de hub) : un panneau fait d'entités d'affichage (textes, rectangles, objets) que
 * seul le joueur voit, posé devant une caméra fixe. La souris déplace une flèche sur le panneau (on lit les
 * mouvements de la tête du joueur, assis, qui ne voit plus par ses yeux) ; un clic gauche choisit.
 * <p>
 * Coordonnées du panneau : x vers la droite, y vers le haut, centre (0, 0), {@link #WIDTH} × {@link #HEIGHT} (16:9).
 * Chaque élément est posé exactement sur la ligne qui va de l'œil à son point du panneau : ce qui est « devant »
 * (la flèche, les textes) tombe pile sur ce qui est derrière, quelle que soit la profondeur. La taille se règle une
 * fois par joueur (écran de calibrage) pour que le panneau remplisse son écran, quel que soit son champ de vision.
 */
abstract class WorldMenu {

    static final double HEIGHT = 2.1;
    static final double WIDTH = HEIGHT * 16 / 9;
    static final double DISTANCE = 1.5;
    static final double MIN_SIZE = 0.6;
    static final double MAX_SIZE = 2.6;
    private static final double SIZE_STEP = 0.04;
    /** Pixels de police → blocs, pour un texte d'échelle 1. */
    private static final double PX = 0.025;
    private static final double CURSOR_SCALE = 0.3;
    private static final double CURSOR_Z = 0.12;
    private static final Color CLEAR = Color.fromARGB(0, 0, 0, 0);
    static final Color WHITE = Color.fromARGB(255, 255, 255, 255);

    /** Zone cliquable : un rectangle du panneau, son fond et son cadre (changés au survol), son action. */
    private record Hot(double x, double y, double w, double h, Runnable action, TextDisplay fill, TextDisplay frame,
                       Color normal, Color hover, Color frameColor, String tip) {
        boolean contains(double px, double py, double margin) {
            return Math.abs(px - x) <= w / 2 + margin && Math.abs(py - y) <= h / 2 + margin;
        }
    }

    protected final XSMPPlugin plugin;
    protected final Player viewer;
    private final NamespacedKey tag;
    private final NamespacedKey sizeKey;
    private final World world;
    private final Location eye;
    private final Vector eyeVec;
    private final Vector forward;
    private final Vector right;
    private final float textYaw;
    private final float itemYaw;
    /** Rapprochement devant un mur (1 = pas de mur). */
    private double room;
    /** Taille choisie par le joueur (1 = remplit l'écran à 70° de champ de vision). */
    private double size;
    /** Vitesse du curseur (1 = 100 %). */
    private double speed;
    private boolean calibrating;
    private final List<Display> entities = new ArrayList<>();
    private final List<Hot> hots = new ArrayList<>();
    /** Pour chaque texte : échelle, profondeur, largeur maximale (0 = libre). */
    private final Map<TextDisplay, double[]> texts = new HashMap<>();
    private Hot hovered;
    private TextDisplay tipLine;
    private String tipDefault = "";
    private TextDisplay cursor;
    private double cx;
    private double cy;
    private float lastYaw;
    private float lastPitch;
    private long lastClick;

    protected WorldMenu(XSMPPlugin plugin, Player viewer, NamespacedKey tag, Location eye, double room, double size,
                        double speed, boolean calibrate) {
        this.plugin = plugin;
        this.viewer = viewer;
        this.tag = tag;
        this.sizeKey = new NamespacedKey(plugin, "menu_scale");
        this.room = room;
        this.size = size;
        this.speed = speed;
        this.calibrating = calibrate;
        this.world = eye.getWorld();
        this.eye = eye.clone();
        this.eye.setPitch(0);
        this.eyeVec = eye.toVector();
        double rad = Math.toRadians(eye.getYaw());
        this.forward = new Vector(-Math.sin(rad), 0, Math.cos(rad));
        this.right = new Vector(-Math.cos(rad), 0, -Math.sin(rad));
        // Un texte montre sa face du côté où il « regarde » ; un objet, du côté opposé
        this.textYaw = eye.getYaw() + 180f;
        this.itemYaw = eye.getYaw();
        Location now = viewer.getLocation();
        this.lastYaw = now.getYaw();
        this.lastPitch = now.getPitch();
    }

    /**
     * Place libre devant ces yeux (regard horizontal) pour un panneau de cette taille : 1 s'il tient à DISTANCE
     * blocs, moins s'il faut le rapprocher (mur, plafond, sol), ou -1 s'il n'y a vraiment pas la place.
     */
    static double room(Location eye, double size) {
        Location e = eye.clone();
        e.setPitch(0);
        double rad = Math.toRadians(e.getYaw());
        Vector f = new Vector(-Math.sin(rad), 0, Math.cos(rad));
        Vector r = new Vector(-Math.cos(rad), 0, -Math.sin(rad));
        Vector from = e.toVector();
        double w = WIDTH * size / 2;
        double h = HEIGHT * size / 2;
        double best = 1;
        double[][] points = {{0, 0}, {-w, h}, {w, h}, {-w, -h}, {w, -h}, {-w, 0}, {w, 0}, {0, h}, {0, -h},
                {-w / 2, h}, {w / 2, h}, {-w / 2, -h}, {w / 2, -h}};
        for (double[] pt : points) {
            Vector target = from.clone().add(f.clone().multiply(DISTANCE)).add(r.clone().multiply(pt[0])).add(new Vector(0, pt[1], 0));
            Vector dir = target.clone().subtract(from);
            double len = dir.length();
            RayTraceResult hit = e.getWorld().rayTraceBlocks(e, dir.normalize(), len, FluidCollisionMode.NEVER, true);
            if (hit != null) {
                best = Math.min(best, hit.getHitPosition().distance(from) / len);
            }
        }
        if (best < 1) {
            best *= 0.85;
        }
        return best < 0.08 ? -1 : best;
    }

    // ───────────────────────────── À écrire par chaque menu ─────────────────────────────

    /** Dessine tout le panneau (appelé à l'ouverture et à chaque {@link #render()}). */
    protected abstract void draw();

    /** Molette de la souris : -1 (vers le haut) ou +1 (vers le bas). */
    protected void scroll(int direction) {
    }

    // ───────────────────────────── Cycle de vie ─────────────────────────────

    /** Efface et redessine tout le panneau (la flèche reste). */
    final void render() {
        clearContent();
        if (calibrating) {
            drawCalibration();
        } else {
            draw();
        }
        placeCursor();
        hover(true);
    }

    private void clearContent() {
        for (Display d : entities) {
            d.remove();
        }
        entities.clear();
        hots.clear();
        texts.clear();
        hovered = null;
        tipLine = null;
    }

    /** Supprime tout (fermeture). */
    final void clear() {
        clearContent();
        if (cursor != null) {
            cursor.remove();
            cursor = null;
        }
    }

    double size() {
        return size;
    }

    double speed() {
        return speed;
    }

    void setSpeed(double value) {
        speed = value;
    }

    /** Ouvre l'écran de calibrage (taille du menu). */
    void calibrate() {
        calibrating = true;
        viewer.playSound(viewer.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.6f, 1.2f);
        render();
    }

    /** Position de la flèche (coordonnées du panneau). */
    protected final double cursorX() {
        return cx;
    }

    /** Chaque tick : la flèche suit les mouvements de la souris, le bouton dessous s'éclaire. */
    final void tick() {
        Location now = viewer.getLocation();
        float dyaw = wrap(now.getYaw() - lastYaw);
        float dpitch = now.getPitch() - lastPitch;
        lastYaw = now.getYaw();
        lastPitch = now.getPitch();
        if (dyaw == 0 && dpitch == 0) {
            return;
        }
        // 70° de souris = la hauteur de l'écran (une fois le menu calé sur l'écran), à 100 %
        double perDegree = HEIGHT / 70.0 * speed;
        cx = Math.max(-WIDTH / 2, Math.min(WIDTH / 2, cx + dyaw * perDegree));
        cy = Math.max(-HEIGHT / 2, Math.min(HEIGHT / 2, cy - dpitch * perDegree));
        if (cursor != null && cursor.isValid()) {
            cursor.teleport(at(cx, cy, CURSOR_Z, textYaw));
        }
        hover(false);
    }

    private static float wrap(float angle) {
        float a = angle % 360f;
        if (a >= 180f) {
            a -= 360f;
        } else if (a < -180f) {
            a += 360f;
        }
        return a;
    }

    final void click() {
        long now = System.currentTimeMillis();
        if (now - lastClick < 150) {
            return;
        }
        lastClick = now;
        if (calibrating) {
            calibrating = false;
            viewer.getPersistentDataContainer().set(sizeKey, PersistentDataType.DOUBLE, size);
            viewer.playSound(viewer.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f, 1.6f);
            render();
            return;
        }
        Hot h = hovered;
        if (h == null || h.action == null) {
            return;
        }
        viewer.playSound(viewer.getLocation(), Sound.UI_BUTTON_CLICK, 0.4f, 1f);
        try {
            h.action.run();
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("Menu plein écran : " + ex);
        }
    }

    final void wheel(int direction) {
        if (!calibrating) {
            scroll(direction);
            return;
        }
        double next = Math.round(Math.max(MIN_SIZE, Math.min(MAX_SIZE, size - direction * SIZE_STEP)) * 100) / 100.0;
        if (next == size) {
            return;
        }
        double r = room(eye, next);
        if (r <= 0) {
            viewer.sendActionBar(Text.mm("<red>Pas assez de place ici pour l'agrandir."));
            return;
        }
        size = next;
        room = r;
        viewer.playSound(viewer.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.25f, 1.5f);
        render();
    }

    // ───────────────────────────── Calibrage ─────────────────────────────

    private void drawCalibration() {
        double w = WIDTH / 2;
        double h = HEIGHT / 2;
        double arm = 0.3;
        double t = 0.018;
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sy = -1; sy <= 1; sy += 2) {
                rect(sx * (w - arm / 2), sy * (h - t / 2), arm, t, 0.01, WHITE);
                rect(sx * (w - t / 2), sy * (h - arm / 2), t, arm, 0.01, WHITE);
            }
        }
        rect(0, 0, 2.3, 0.66, 0.004, Color.fromARGB(200, 16, 16, 16));
        text(0, 0.19, 0.02, "<white><bold>Taille du menu : " + Math.round(size * 100) + " %", 0.34);
        text(0, 0.0, 0.02, "<gray>Tourne la molette jusqu'à ce que les 4 coins\n<gray>blancs touchent les bords de ton écran.", 0.24);
        text(0, -0.2, 0.02, "<white>Molette <gray>: taille   <dark_gray>·</dark_gray>   <white>Clic gauche <gray>: valider", 0.24);
    }

    // ───────────────────────────── Survol ─────────────────────────────

    private void hover(boolean force) {
        Hot found = null;
        if (!calibrating) {
            for (int i = hots.size() - 1; i >= 0; i--) {
                if (hots.get(i).contains(cx, cy, 0.006)) {
                    found = hots.get(i);
                    break;
                }
            }
        }
        if (found == hovered && !force) {
            return;
        }
        Hot old = hovered;
        hovered = found;
        if (old != null && old != found) {
            style(old, false);
        }
        if (found != null) {
            style(found, true);
            if (old != found && !force) {
                viewer.playSound(viewer.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.15f, 2f);
            }
        }
        if (tipLine != null && tipLine.isValid()) {
            retext(tipLine, found != null && found.tip != null ? found.tip : tipDefault);
        }
    }

    private void style(Hot h, boolean on) {
        if (h.fill != null && h.fill.isValid()) {
            h.fill.setBackgroundColor(on ? h.hover : h.normal);
        }
        if (h.frame != null && h.frame.isValid()) {
            h.frame.setBackgroundColor(on ? WHITE : h.frameColor);
        }
    }

    // ───────────────────────────── Dessin ─────────────────────────────

    /** Rapport de taille d'un élément posé {@code z} (unités du panneau) devant le panneau. */
    private double depth(double z) {
        return 1 - z * size / DISTANCE;
    }

    /** Échelle (blocs par unité du panneau) d'un élément à la profondeur {@code z}. */
    private double scale(double z) {
        return size * room * depth(z);
    }

    /** Point du panneau (x, y) ramené sur la ligne de l'œil, à la profondeur z. */
    private Location at(double x, double y, double z, float yaw) {
        double f = depth(z);
        double k = size * room * f;
        Vector v = eyeVec.clone().add(forward.clone().multiply(DISTANCE * room * f))
                .add(right.clone().multiply(x * k)).add(new Vector(0, y * k, 0));
        return new Location(world, v.getX(), v.getY(), v.getZ(), yaw, 0);
    }

    private <T extends Display> T spawn(Location loc, Class<T> type, Consumer<T> setup) {
        T d = world.spawn(loc, type, e -> {
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            e.setBillboard(Display.Billboard.FIXED);
            e.setBrightness(new Display.Brightness(15, 15));
            e.setShadowRadius(0);
            e.setTeleportDuration(0);
            e.getPersistentDataContainer().set(tag, PersistentDataType.BYTE, (byte) 1);
            setup.accept(e);
        });
        viewer.showEntity(plugin, d);
        return d;
    }

    private void placeCursor() {
        float s = (float) (CURSOR_SCALE * scale(CURSOR_Z));
        // La pointe de la flèche (coin haut gauche, 12 pixels de large avec l'espacement) sur le point visé
        Transformation tr = new Transformation(new Vector3f((float) (6 * PX * s), (float) (-9 * PX * s), 0), new Quaternionf(),
                new Vector3f(s, s, s), new Quaternionf());
        Component glyph = calibrating ? Component.empty() : Component.text("\ue200").font(Glyphs.FONT);
        if (cursor == null || !cursor.isValid()) {
            cursor = spawn(at(cx, cy, CURSOR_Z, textYaw), TextDisplay.class, d -> {
                d.setBackgroundColor(CLEAR);
                d.setShadowed(false);
                d.text(glyph);
                d.setTransformation(tr);
                d.setTeleportDuration(1);
            });
        } else {
            cursor.text(glyph);
            cursor.setTransformation(tr);
            cursor.teleport(at(cx, cy, CURSOR_Z, textYaw));
        }
    }

    /** Fond d'un texte « espace » (5 × 10 pixels) étiré à w × h unités, centré sur l'entité. */
    private Transformation rectTransform(double w, double h, double k) {
        float sx = (float) (w * k / 0.125);
        float sy = (float) (h * k / 0.25);
        return new Transformation(new Vector3f(-0.0125f * sx, -0.125f * sy, 0), new Quaternionf(), new Vector3f(sx, sy, 1), new Quaternionf());
    }

    /** Rectangle plein (couleur ARGB, transparence comprise), centré en (x, y). */
    protected final TextDisplay rect(double x, double y, double w, double h, double z, Color color) {
        double k = scale(z);
        TextDisplay d = spawn(at(x, y, z, textYaw), TextDisplay.class, e -> {
            e.text(Component.text(" "));
            e.setBackgroundColor(color);
            e.setTransformation(rectTransform(w, h, k));
        });
        entities.add(d);
        return d;
    }

    /** Texte MiniMessage centré en (x, y), éventuellement sur plusieurs lignes (« \n »). */
    protected final TextDisplay text(double x, double y, double z, String mm, double scale) {
        return text(x, y, z, mm, scale, 0);
    }

    /** Texte réduit si besoin pour tenir dans {@code maxWidth} unités. */
    protected final TextDisplay fitText(double x, double y, double z, String mm, double scale, double maxWidth) {
        return text(x, y, z, mm, scale, maxWidth);
    }

    /** Texte aligné à droite sur {@code xRight}. */
    protected final TextDisplay rightText(double xRight, double y, double z, String mm, double scale) {
        double w = textWidth(mm, scale);
        return text(xRight - w / 2, y, z, mm, scale, 0);
    }

    private TextDisplay text(double x, double y, double z, String mm, double scale, double maxWidth) {
        TextDisplay d = spawn(at(x, y, z, textYaw), TextDisplay.class, e -> {
            e.setBackgroundColor(CLEAR);
            e.setShadowed(true);
            e.setLineWidth(4000);
            e.setAlignment(TextDisplay.TextAlignment.CENTER);
        });
        entities.add(d);
        texts.put(d, new double[]{scale, z, maxWidth});
        retext(d, mm);
        return d;
    }

    /** Change le texte d'un élément déjà dessiné (sans tout redessiner). */
    protected final void retext(TextDisplay d, String mm) {
        double[] info = texts.get(d);
        if (info == null || !d.isValid()) {
            return;
        }
        double sc = info[2] > 0 ? fit(mm, info[0], info[2]) : info[0];
        int lines = mm.split("\n", -1).length;
        float s = (float) (sc * scale(info[1]));
        d.text(Text.mm(mm));
        d.setTransformation(new Transformation(new Vector3f(0, (float) (-(9 * lines + 1) * PX / 2 * s), 0), new Quaternionf(),
                new Vector3f(s, s, s), new Quaternionf()));
    }

    /** Objet (icône) centré en (x, y), d'environ {@code size} unités. */
    protected final ItemDisplay item(double x, double y, double z, ItemStack stack, double size) {
        double k = scale(z);
        ItemDisplay d = spawn(at(x, y, z, itemYaw), ItemDisplay.class, e -> {
            e.setItemStack(stack);
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GUI);
            float s = (float) (size * k);
            e.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(s, s, s), new Quaternionf()));
        });
        entities.add(d);
        return d;
    }

    /**
     * Tête d'un joueur à plat et de face (comme dans le chat), centrée en (x, y), haute de {@code height} unités.
     */
    protected final TextDisplay head(double x, double y, double z, Player player, double height) {
        List<PlayerHeadObjectContents.ProfileProperty> properties = new ArrayList<>();
        for (ProfileProperty p : player.getPlayerProfile().getProperties()) {
            properties.add(p.getSignature() == null ? PlayerHeadObjectContents.property(p.getName(), p.getValue())
                    : PlayerHeadObjectContents.property(p.getName(), p.getValue(), p.getSignature()));
        }
        return glyph(x, y, z, Component.object(ObjectContents.playerHead().id(player.getUniqueId()).name(player.getName())
                .profileProperties(properties).hat(true).build()), height);
    }

    /** Tête d'un joueur peut-être hors ligne (le jeu retrouve son skin tout seul). */
    protected final TextDisplay head(double x, double y, double z, java.util.UUID id, String name, double height) {
        Player online = org.bukkit.Bukkit.getPlayer(id);
        if (online != null) {
            return head(x, y, z, online, height);
        }
        return glyph(x, y, z, Component.object(ObjectContents.playerHead().id(id).name(name).hat(true).build()), height);
    }

    /** Un caractère image (tête, texture d'objet) à plat et de face, centré en (x, y), haut de {@code height} unités. */
    protected final TextDisplay glyph(double x, double y, double z, Component face, double height) {
        // La tête fait 8 pixels de haut dans une ligne de texte (boîte de 10 pixels)
        float s = (float) (height / (8 * PX) * scale(z));
        TextDisplay d = spawn(at(x, y, z, textYaw), TextDisplay.class, e -> {
            e.text(face);
            e.setBackgroundColor(CLEAR);
            e.setShadowed(false);
            e.setTransformation(new Transformation(new Vector3f(0, (float) (-10 * PX / 2 * s), 0), new Quaternionf(),
                    new Vector3f(s, s, s), new Quaternionf()));
        });
        entities.add(d);
        return d;
    }

    /**
     * Zone cliquable avec un cadre (blanc au survol, aucun si {@code frameColor} est nul) et un fond (changé au
     * survol). {@code tip} : texte de la ligne d'aide quand on la survole. Le reste (reflets, texte) se pose par-dessus.
     */
    protected final void hot(double x, double y, double w, double h, Color normal, Color hover, Color frameColor, String tip, Runnable action) {
        double b = 0.008;
        TextDisplay frame = frameColor == null ? null : rect(x, y, w + 2 * b, h + 2 * b, 0.004, frameColor);
        TextDisplay fill = rect(x, y, w, h, 0.008, normal);
        hots.add(new Hot(x, y, w, h, action, fill, frame, normal, hover, frameColor, tip));
    }

    /** Ligne d'aide qui décrit l'élément survolé ({@code fallback} quand rien n'est survolé). */
    protected final void tipLine(double x, double y, double scale, String fallback) {
        tipDefault = fallback;
        tipLine = text(x, y, 0.02, fallback, scale);
    }

    // ───────────────────────────── Largeur des textes ─────────────────────────────

    /** Largeur d'un texte en unités du panneau. */
    static double textWidth(String mm, double scale) {
        int px = 0;
        for (String line : Text.plain(Text.mm(mm)).split("\n")) {
            px = Math.max(px, width(line, mm.contains("<bold>") || mm.contains("<b>")));
        }
        return px * PX * scale;
    }

    /** Échelle à utiliser pour que le texte tienne dans {@code maxWidth} unités. */
    static double fit(String mm, double scale, double maxWidth) {
        double w = textWidth(mm, scale);
        return w <= maxWidth || w == 0 ? scale : scale * maxWidth / w;
    }

    /** Largeur approximative en pixels dans la police de Minecraft. */
    static int width(String s, boolean bold) {
        int w = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int a;
            if ("!,.:;|i'¡".indexOf(c) >= 0) {
                a = 2;
            } else if ("l`ìíîï".indexOf(c) >= 0) {
                a = 3;
            } else if (" It[](){}\"*".indexOf(c) >= 0) {
                a = 4;
            } else if ("fk<>".indexOf(c) >= 0) {
                a = 5;
            } else if ("@~".indexOf(c) >= 0) {
                a = 7;
            } else if (c > 0x2000) {
                a = 9;
            } else {
                a = 6;
            }
            w += a + (bold && c != ' ' ? 1 : 0);
        }
        return w;
    }
}
