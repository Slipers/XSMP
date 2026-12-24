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
    /** Taille par défaut, affichée « 100 % » (elle remplit l'écran avec le champ de vision habituel des joueurs). */
    static final double BASE_SIZE = 1.0;
    static final double MIN_SIZE = 0.8;
    static final double MAX_SIZE = 3.2;
    private static final double SIZE_STEP = 0.04;
    /** Pixels de police → blocs, pour un texte d'échelle 1. */
    private static final double PX = 0.025;
    private static final double CURSOR_SCALE = 0.3;
    /** Devant les personnages posés sur le panneau, bras tendus compris. */
    private static final double CURSOR_Z = 0.66;
    private static final Color CLEAR = Color.fromARGB(0, 0, 0, 0);
    private static final int RESERVE_TEXTS = 40;
    private static final int RESERVE_ITEMS = 6;
    private static final Transformation HIDDEN = new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(), new Quaternionf());
    static final Color WHITE = Color.fromARGB(255, 255, 255, 255);

    /** Zone cliquable : un rectangle du panneau, ce qui change quand la flèche passe dessus, son action. */
    private static final class Hot {
        final double x;
        final double y;
        final double w;
        final double h;
        final Runnable action;
        final Consumer<Boolean> style;
        final String tip;
        final boolean diamond;
        /** Ce qui grandit avec elle au survol, et sa place au repos. */
        Map<Display, Transformation> group = Map.of();
        double growth;

        Hot(double x, double y, double w, double h, Runnable action, Consumer<Boolean> style, String tip, boolean diamond) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.action = action;
            this.style = style;
            this.tip = tip;
            this.diamond = diamond;
        }

        boolean contains(double px, double py, double margin) {
            if (diamond) {
                // Losange : w est sa diagonale
                return Math.abs(px - x) + Math.abs(py - y) <= w / 2 + margin;
            }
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
    /** Rien autour (la grotte du menu) : toutes les tailles tiennent. */
    private boolean free;
    private final List<Display> entities = new ArrayList<>();
    /** Un mouvement : d'où, vers où, après combien de ticks, et si l'élément apparaît en fondu. */
    private record Glide(Transformation from, Transformation to, int delay, boolean fade) {
    }

    /** Éléments en mouvement depuis le dernier dessin (voir {@link #glide}). */
    private final Map<Display, Glide> glides = new java.util.LinkedHashMap<>();
    private int glideTick;
    /** Pendant le dessin : le survol se pose sans mouvement (voir render). */
    private boolean instant;
    /** La profondeur de chaque élément du dessin. */
    private final Map<Display, Double> depths = new HashMap<>();
    /** Images qui tournent sur elles-mêmes (voir {@link #spin}). */
    private final List<Spin> spins = new ArrayList<>();
    private int spinTick;
    /** Éléments des dessins précédents, cachés, prêts à resservir. */
    private final List<Display> spare = new ArrayList<>();
    private final List<Hot> hots = new ArrayList<>();
    /** Pour chaque texte : échelle, profondeur, largeur maximale (0 = libre). */
    private final Map<TextDisplay, double[]> texts = new HashMap<>();
    private Hot hovered;
    private TextDisplay tipLine;
    private String tipDefault = "";
    private TextDisplay cursor;
    /** Menu fermé : le clic qui l'a fermé (départ en partie) ne doit plus rien redessiner. */
    private boolean closed;
    /** Éléments de la couche du dessus (voir {@link #OVER}). */
    private final java.util.Set<Display> over = new java.util.HashSet<>();
    private double cx;
    private double cy;
    private float lastYaw;
    private float lastPitch;
    /** Ticks pendant lesquels on ignore les grands écarts (son jeu n'a peut-être pas encore reçu le regard recentré). */
    private int recentered;
    /** Éléments changés par le survol, à envoyer tout de suite avec la flèche (voir look). */
    private final List<Display> dirty = new ArrayList<>();
    private long lastClick;

    protected WorldMenu(XSMPPlugin plugin, Player viewer, NamespacedKey tag, Location eye, double room, double size,
                        double speed, boolean calibrate) {
        this.plugin = plugin;
        this.viewer = viewer;
        this.tag = tag;
        this.sizeKey = new NamespacedKey(plugin, "menu_size");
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

    /** Chaque tick, menu affiché : pour un texte qui change tout seul (compte à rebours), avec {@link #retext}. */
    protected void animate() {
    }

    /** Fermeture du menu : pour ce qu'un menu gère lui-même, hors du dessin (un personnage...). */
    protected void onClear() {
    }

    /** Le point (x, y) du panneau, à la profondeur z, tourné vers l'œil (pour poser une entité devant le panneau). */
    /** Orientation, depuis {@code at}, pour regarder l'œil. */
    final float toward(Location at) {
        return (float) Math.toDegrees(Math.atan2(at.getX() - eyeVec.getX(), eyeVec.getZ() - at.getZ()));
    }

    final Location place(double x, double y, double z) {
        return at(x, y, z, textYaw);
    }

    /** Blocs par unité du panneau à la profondeur z. */
    final double blocks(double z) {
        return scale(z);
    }

    // ───────────────────────────── Cycle de vie ─────────────────────────────

    /**
     * Redessine tout le panneau (la flèche reste). Les éléments déjà là sont <b>réutilisés et changés sur place</b>
     * au lieu d'être supprimés puis recréés : le client applique tous les changements d'un coup, alors qu'un élément
     * neuf n'apparaît qu'un tick après la disparition de l'ancien (le panneau clignotait à chaque onglet).
     */
    final void render() {
        if (closed) {
            return;
        }
        // Tout ce qui change part d'un coup, appliqué par le client dans la même image
        Camera.bundleTick(viewer);
        spare.addAll(entities);
        // Chaque élément reprend le plus ancien libre : à couche égale, le fond est plus souvent dessiné avant ce qui
        // est devant (l'ordre sûr, c'est celui des deux couches, voir OVER)
        spare.removeIf(d -> gone(d));
        spare.sort(java.util.Comparator.comparingInt(Display::getEntityId));
        entities.clear();
        hots.clear();
        texts.clear();
        glides.clear();
        depths.clear();
        spins.clear();
        over.clear();
        hovered = null;
        tipLine = null;
        if (calibrating) {
            drawCalibration();
        } else {
            draw();
        }
        placeCursor();
        // Le bouton sous la flèche est grossi d'un coup : ses éléments viennent peut-être d'ailleurs (réutilisés), un
        // mouvement les ferait traverser l'écran depuis leur ancienne place
        instant = true;
        hover(true);
        instant = false;
        // Ce qui n'a pas resservi est caché (taille nulle), gardé pour un prochain dessin
        for (Display d : spare) {
            if (!gone(d)) {
                still(d);
                d.setTransformation(HIDDEN);
            }
        }
    }

    // ───────────────────────────── Mouvements ─────────────────────────────

    /** Le mouvement part vite (la plus grande partie du trajet), puis se pose en douceur : {ticks, part du trajet}. */
    private static final int GLIDE_FAST = 3;
    private static final int GLIDE_SOFT = 4;
    private static final float GLIDE_PART = 0.72f;

    /** Part du trajet faite par un glissement lancé il y a {@code ticks} ticks (de 0 à 1, voir advanceGlides). */
    protected static double glided(int ticks) {
        if (ticks <= 1) {
            return 0;
        }
        if (ticks <= 1 + GLIDE_FAST) {
            return GLIDE_PART * (ticks - 1) / GLIDE_FAST;
        }
        return Math.min(1, GLIDE_PART + (1 - GLIDE_PART) * (ticks - 1 - GLIDE_FAST) / GLIDE_SOFT);
    }

    /**
     * Fait glisser un élément déjà dessiné en (x, y), à la profondeur z : il part de {@code from} et arrive en {@code to}
     * ({x, y, taille}, la taille en part de celle du dessin). Le jeu du joueur fait le mouvement lui-même, image par image.
     */
    protected final void glide(Display d, double x, double y, double z, double[] from, double[] to) {
        glide(d, x, y, z, from, to, 0, false);
    }

    private void glide(Display d, double x, double y, double z, double[] from, double[] to, int delay, boolean fade) {
        Transformation drawn = d.getTransformation();
        Transformation start = moved(drawn, x, y, z, from, d instanceof ItemDisplay);
        glides.put(d, new Glide(start, moved(drawn, x, y, z, to, d instanceof ItemDisplay), delay, fade));
        glideTick = 0;
        d.setTransformation(start);
        if (fade && d instanceof TextDisplay t) {
            t.setTextOpacity(FAINT);
        }
    }

    /**
     * Fait apparaître tout ce qui a été dessiné depuis ce repère, en fondu, depuis un point décalé de (dx, dy) et
     * {@code size} fois sa taille, après {@code delay} ticks.
     */
    protected final void appear(int first, double x, double y, double dx, double dy, double size, int delay) {
        for (Display d : List.copyOf(entities.subList(first, entities.size()))) {
            glide(d, x, y, depths.getOrDefault(d, 0.02), new double[]{x + dx, y + dy, size}, new double[]{x, y, 1}, delay, true);
        }
    }

    /** Nombre d'éléments dessinés jusqu'ici (repère pour {@link #glideSince}). */
    protected final int drawn() {
        return entities.size();
    }

    /** Fait venir de {@code from} ({x, y, taille}) tout ce qui a été dessiné depuis ce repère, autour de (x, y). */
    protected final void glideSince(int first, double x, double y, double[] from) {
        for (Display d : List.copyOf(entities.subList(first, entities.size()))) {
            glide(d, x, y, depths.getOrDefault(d, 0.02), from, new double[]{x, y, 1});
        }
    }

    /** Tout ce qui a été dessiné depuis ce repère grandit avec la dernière zone cliquable quand la flèche passe dessus. */
    protected final void group(int first, double growth) {
        Hot h = hots.getLast();
        Map<Display, Transformation> all = new java.util.LinkedHashMap<>();
        for (Display d : entities.subList(first, entities.size())) {
            all.put(d, d.getTransformation());
        }
        h.group = all;
        h.growth = growth;
    }

    private void grow(Hot h, boolean on) {
        h.group.forEach((d, rest) -> {
            if (gone(d) || glides.containsKey(d) || spins.stream().anyMatch(s -> s.display == d)) {
                return;
            }
            if (instant) {
                still(d);
            } else {
                d.setInterpolationDuration(2);
                d.setInterpolationDelay(0);
            }
            d.setTransformation(on ? moved(rest, h.x, h.y, depths.getOrDefault(d, 0.02), new double[]{h.x, h.y, h.growth}, d instanceof ItemDisplay) : rest);
            dirty.add(d);
        });
    }

    /**
     * Un élément qui tourne sans fin autour de son centre : {@code degrees} tous les {@code every} ticks, depuis l'angle
     * {@code from} au tick {@code since}.
     */
    private record Spin(Display display, java.util.function.DoubleFunction<Transformation> at, double degrees, int every, int since, double from) {
    }

    /** L'angle suit l'horloge du menu : un nouveau dessin reprend la rotation là où elle en était. */
    private double angle(double degrees, int every) {
        return spinTick * degrees / every;
    }

    private void advanceSpins() {
        spinTick++;
        for (Spin s : spins) {
            int t = spinTick - s.since;
            if (gone(s.display) || glides.containsKey(s.display) || t % s.every != 1 && s.every > 1) {
                continue;
            }
            s.display.setInterpolationDuration(s.every);
            s.display.setInterpolationDelay(0);
            s.display.setTransformation(s.at.apply(s.from + (t / s.every + 1) * s.degrees));
        }
    }

    private Transformation moved(Transformation t, double x, double y, double z, double[] pose, boolean item) {
        float k = (float) pose[2];
        Vector3f shift = new Vector3f(t.getTranslation()).sub(offset(x, y, z, item)).mul(k).add(offset(pose[0], pose[1], z, item));
        boolean leaning = item && Math.abs(t.getRightRotation().y()) > 1e-4;
        return leaning ? straight(shift, t.getScale().y() * k, pose[0])
                : new Transformation(shift, t.getLeftRotation(), new Vector3f(t.getScale()).mul(k), t.getRightRotation());
    }

    /** Un tick après le dessin (le joueur a alors les positions de départ), les éléments se mettent en route. */
    private void advanceGlides() {
        if (glides.isEmpty()) {
            return;
        }
        glideTick++;
        boolean told = false;
        for (var i = glides.entrySet().iterator(); i.hasNext(); ) {
            var e = i.next();
            Display d = e.getKey();
            Glide t = e.getValue();
            boolean soft = glideTick == 1 + t.delay + GLIDE_FAST;
            if (glideTick != 1 + t.delay && !soft) {
                continue;
            }
            if (!gone(d)) {
                if (!told) {
                    Camera.bundleTick(viewer);
                    told = true;
                }
                d.setInterpolationDuration(soft ? GLIDE_SOFT : GLIDE_FAST);
                d.setInterpolationDelay(0);
                d.setTransformation(soft ? t.to : new Transformation(
                        new Vector3f(t.from.getTranslation()).lerp(t.to.getTranslation(), GLIDE_PART), new Quaternionf(t.from.getLeftRotation()).slerp(t.to.getLeftRotation(), GLIDE_PART),
                        new Vector3f(t.from.getScale()).lerp(t.to.getScale(), GLIDE_PART), new Quaternionf(t.from.getRightRotation()).slerp(t.to.getRightRotation(), GLIDE_PART)));
                if (t.fade && d instanceof TextDisplay x) {
                    x.setTextOpacity(!soft ? MIDWAY : over.contains(x) ? OVER : OPAQUE);
                }
            }
            if (soft) {
                i.remove();
            }
        }
        if (glides.isEmpty() && hovered != null) {
            grow(hovered, true);
        }
    }

    /** Opacités d'un texte qui apparaît : au départ, à mi-chemin, à l'arrivée. */
    private static final byte FAINT = 30;
    private static final byte MIDWAY = (byte) 170;
    private static final byte OPAQUE = -1;
    /**
     * Presque opaque (254 sur 255) : le jeu dessine ces textes après tous ceux qui sont opaques. À l'intérieur d'une couche,
     * l'ordre dépend de l'endroit où chaque image est rangée dans sa mémoire : une lueur dessinée avant le panneau qui est
     * derrière elle y ferait un trou. Les fonds vont donc dans la première couche, et tout ce qui a des bords translucides
     * (lueurs, traits, icônes, textes) dans celle-ci.
     */
    static final byte OVER = (byte) 254;
    /** Un trait passe à peine devant son fond. */
    private static final double EDGE = 0.0006;

    /** Ce texte va dans la couche du dessus. */
    private void over(TextDisplay d) {
        d.setTextOpacity(OVER);
        over.add(d);
    }

    /** Un élément qui resservira ailleurs y va d'un coup, sans glisser. */
    private static void still(Display d) {
        if (d.getInterpolationDuration() != 0) {
            d.setInterpolationDuration(0);
        }
    }

    private void clearContent() {
        for (Display d : entities) {
            d.remove();
        }
        for (Display d : spare) {
            d.remove();
        }
        entities.clear();
        spare.clear();
        hots.clear();
        texts.clear();
        glides.clear();
        depths.clear();
        spins.clear();
        over.clear();
        hovered = null;
        tipLine = null;
    }

    /** La souris repart d'ici (après une rotation imposée au joueur, pour que la flèche ne saute pas). */
    final void resync() {
        Location now = viewer.getLocation();
        lastYaw = now.getYaw();
        lastPitch = now.getPitch();
    }

    /** Supprime tout (fermeture). */
    final void clear() {
        closed = true;
        onClear();
        clearContent();
        if (cursor != null) {
            cursor.remove();
            cursor = null;
        }
    }

    /** Ouvert dans un espace dégagé (la grotte) : pas de mur à éviter. */
    final void openSpace() {
        free = true;
        room = 1;
    }

    /** Les yeux du menu (la caméra, une fois l'animation finie). */
    final Location eye() {
        return eye.clone();
    }

    /** Un son joué là où est la caméra (le joueur peut être loin d'elle). */
    protected final void sound(Sound sound, float volume, float pitch) {
        viewer.playSound(eye, sound, volume, pitch);
    }

    double size() {
        return size;
    }

    /** Taille telle qu'on l'affiche au joueur (100 % = {@link #BASE_SIZE}). */
    static long percent(double size) {
        return Math.round(size / BASE_SIZE * 100);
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
        sound(Sound.ITEM_BOOK_PAGE_TURN, 0.6f, 1.2f);
        render();
    }

    /** Position de la flèche (coordonnées du panneau). */
    protected final double cursorX() {
        return cx;
    }

    protected final double cursorY() {
        return cy;
    }

    /** Chaque tick : la flèche suit les mouvements de la souris, le bouton dessous s'éclaire. */
    /**
     * Garde des éléments cachés en réserve, envoyés au client d'avance : un onglet plus chargé que le précédent les
     * reprend au lieu d'en créer, qui n'apparaîtraient qu'un tick après le reste.
     */
    private void reserve() {
        int texts = 0;
        int items = 0;
        for (Display d : spare) {
            if (d instanceof TextDisplay) {
                texts++;
            } else {
                items++;
            }
        }
        for (int i = 0; i < 8 && texts < RESERVE_TEXTS; i++, texts++) {
            spare.add(create(anchor(textYaw), TextDisplay.class, e -> e.setTransformation(HIDDEN)));
        }
        for (int i = 0; i < 2 && items < RESERVE_ITEMS; i++, items++) {
            spare.add(create(anchor(itemYaw), ItemDisplay.class, e -> e.setTransformation(HIDDEN)));
        }
    }

    final void tick() {
        if (closed) {
            return;
        }
        reserve();
        if (recentered > 0) {
            recentered--;
        }
        look(false);
        advanceGlides();
        advanceSpins();
        if (!calibrating) {
            animate();
        }
    }

    /**
     * Fait suivre la souris à la flèche, comme un vrai curseur : un geste lent est précis, un geste rapide va plus loin
     * (accélération). {@code now} : appelé dès l'arrivée du mouvement (entre deux ticks) ; la flèche et le survol
     * partent alors tout de suite chez lui, sans attendre la fin du tick suivant.
     */
    final void look(boolean now) {
        if (closed) {
            return;
        }
        Location loc = viewer.getLocation();
        float dyaw = wrap(loc.getYaw() - lastYaw);
        float dpitch = loc.getPitch() - lastPitch;
        lastYaw = loc.getYaw();
        lastPitch = loc.getPitch();
        if (recentered > 0 && Math.abs(dpitch) > 30) {
            return; // regard d'avant le recentrage : pas un vrai geste
        }
        if (dyaw != 0 || dpitch != 0) {
            // À 100 % : un geste lent de 90° traverse la hauteur de l'écran (précis pour viser un bouton), un geste
            // rapide va jusqu'à 2 fois plus loin, comme le curseur de l'ordinateur
            double accel = 1 + Math.min(Math.hypot(dyaw, dpitch), 15) / 15;
            double perDegree = HEIGHT / 90.0 * speed * accel;
            cx = Math.max(-WIDTH / 2, Math.min(WIDTH / 2, cx + dyaw * perDegree));
            cy = Math.max(-HEIGHT / 2, Math.min(HEIGHT / 2, cy - dpitch * perDegree));
            if (cursor != null && !gone(cursor)) {
                cursor.teleport(at(cx, cy, CURSOR_Z, textYaw));
            }
            hover(false);
            if (now) {
                Camera.flush(cursor);
                for (Display d : dirty) {
                    Camera.flush(d);
                }
            }
            dirty.clear();
        }
        // Le jeu bloque le regard à ±90° : avant d'y arriver, on le recentre (invisible, la caméra est ailleurs)
        if (Math.abs(loc.getPitch()) > 55) {
            viewer.setRotation(loc.getYaw(), 0);
            lastPitch = 0;
            recentered = 5;
        }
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
        if (closed || now - lastClick < 150) {
            return;
        }
        lastClick = now;
        if (calibrating) {
            calibrating = false;
            viewer.getPersistentDataContainer().set(sizeKey, PersistentDataType.DOUBLE, size);
            sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f, 1.6f);
            render();
            return;
        }
        Hot h = hovered;
        if (h == null || h.action == null) {
            return;
        }
        sound(Sound.UI_BUTTON_CLICK, 0.4f, 1f);
        try {
            h.action.run();
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("Menu plein écran : " + ex);
        }
    }

    final void wheel(int direction) {
        if (closed) {
            return;
        }
        if (!calibrating) {
            scroll(direction);
            return;
        }
        double next = Math.round(Math.max(MIN_SIZE, Math.min(MAX_SIZE, size - direction * SIZE_STEP)) * 100) / 100.0;
        if (next == size) {
            return;
        }
        double r = free ? 1 : room(eye, next);
        if (r <= 0) {
            viewer.sendActionBar(Text.mm("<red>Pas assez de place ici pour l'agrandir."));
            return;
        }
        size = next;
        room = r;
        sound(Sound.BLOCK_NOTE_BLOCK_HAT, 0.25f, 1.5f);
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
        frame(0, 0, 2.3, 0.7, 0.004, Color.fromRGB(0x0e1528), Holo.ICE);
        text(0, 0.19, 0.02, Holo.title("<white>Taille du menu : " + percent(size) + " %"), 0.42);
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
                sound(Sound.BLOCK_NOTE_BLOCK_HAT, 0.15f, 2f);
            }
        }
        if (tipLine != null && !gone(tipLine)) {
            retext(tipLine, found != null && found.tip != null ? found.tip : tipDefault);
            dirty.add(tipLine);
        }
    }

    private void style(Hot h, boolean on) {
        if (h.style != null) {
            h.style.accept(on);
        }
        if (!h.group.isEmpty()) {
            grow(h, on);
        }
    }

    /** Change le texte d'un élément au survol (il part tout de suite, avec la flèche). */
    private void swap(TextDisplay d, Component text) {
        if (d != null && !gone(d)) {
            d.text(text);
            dirty.add(d);
        }
    }

    private void paint(TextDisplay d, Color background) {
        if (d != null && !gone(d)) {
            d.setBackgroundColor(background);
            dirty.add(d);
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

    /**
     * Où sont posés tous les éléments : le centre du panneau. Chacun n'est placé que par sa transformation (voir
     * {@link #offset}) : un élément qui resservait ailleurs ne bouge donc pas. Le client applique une position tout
     * de suite, mais une transformation ou un texte seulement à son tick suivant : un élément déplacé apparaîtrait
     * un instant à sa nouvelle place avec son ancien aspect.
     */
    private Location anchor(float yaw) {
        Vector v = eyeVec.clone().add(forward.clone().multiply(DISTANCE * room));
        return new Location(world, v.getX(), v.getY(), v.getZ(), yaw, 0);
    }

    /**
     * Décalage, dans le repère de l'élément, du point (x, y) du panneau à la profondeur z, depuis le centre du
     * panneau. Un texte regarde l'œil : son X est la droite du panneau, son Z va vers l'œil ; un objet, l'inverse.
     */
    private Vector3f offset(double x, double y, double z, boolean item) {
        double k = scale(z);
        double towardEye = room * size * z;
        return item ? new Vector3f((float) (-x * k), (float) (y * k), (float) -towardEye)
                : new Vector3f((float) (x * k), (float) (y * k), (float) towardEye);
    }

    /**
     * Retiré du monde ? Et pas {@code isValid()}, qui dit non aussi tant que le tronçon n'a pas fini de charger : l'élément
     * est pourtant bien là (sinon, au retour d'un duel, le menu s'affichait parfois sans ses textes).
     */
    static boolean gone(org.bukkit.entity.Entity e) {
        return e.isDead();
    }

    private <T extends Display> T spawn(Location loc, Class<T> type, Consumer<T> setup) {
        // Un élément du dessin d'avant, de la même sorte : déplacé et changé sur place
        for (int i = 0; i < spare.size(); i++) {
            Display old = spare.get(i);
            if (type.isInstance(old) && !gone(old)) {
                spare.remove(i);
                T e = type.cast(old);
                still(e);
                if (e instanceof TextDisplay t) {
                    t.text(Component.empty());
                    t.setBackgroundColor(CLEAR);
                    t.setShadowed(false);
                    t.setLineWidth(200);
                    t.setAlignment(TextDisplay.TextAlignment.CENTER);
                    t.setTextOpacity(OPAQUE);
                }
                e.teleport(loc);
                setup.accept(e);
                return e;
            }
        }
        return create(loc, type, setup);
    }

    /** Nouvel élément, visible par lui seul (le client ne l'affiche qu'un tick après l'avoir reçu). */
    private <T extends Display> T create(Location loc, Class<T> type, Consumer<T> setup) {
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
        if (cursor == null || gone(cursor)) {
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

    /**
     * Rectangle plein, centré en (x, y). Toujours opaque : il est dessiné avec la couche du dessus ({@link #OVER}), dans
     * un ordre qui n'est pas sûr, et un rectangle translucide cacherait ce qui est derrière lui au lieu de le teinter.
     */
    protected final TextDisplay rect(double x, double y, double w, double h, double z, Color color) {
        return rect(x, y, w, h, z, color, 0);
    }

    /** Losange plein (carré tourné de 45°) centré en (x, y), de diagonale {@code diagonal}. */
    protected final TextDisplay diamond(double x, double y, double diagonal, double z, Color color) {
        double side = diagonal / Math.sqrt(2);
        return rect(x, y, side, side, z, color, 45);
    }

    private TextDisplay rect(double x, double y, double w, double h, double z, Color color, double degrees) {
        double k = scale(z);
        Transformation base = rectTransform(w, h, k);
        Transformation tr;
        if (degrees == 0) {
            Vector3f shift = new Vector3f(base.getTranslation()).add(offset(x, y, z, false));
            tr = new Transformation(shift, base.getLeftRotation(), base.getScale(), base.getRightRotation());
        } else {
            // Tourné autour de son centre, dans le plan du panneau (l'axe Z d'un texte va vers l'œil)
            Quaternionf rot = new Quaternionf().rotateZ((float) Math.toRadians(degrees));
            Vector3f center = new Vector3f(base.getTranslation()).negate();
            Vector3f shift = rot.transform(center).negate().add(offset(x, y, z, false));
            tr = new Transformation(shift, rot, base.getScale(), new Quaternionf());
        }
        TextDisplay d = spawn(anchor(textYaw), TextDisplay.class, e -> {
            e.text(Component.text(" "));
            e.setBackgroundColor(color);
            e.setTransformation(tr);
        });
        return drawn(d, z);
    }

    private <T extends Display> T drawn(T d, double z) {
        entities.add(d);
        depths.put(d, z);
        return d;
    }

    // ───────────────────────────── Kit « Holo » ─────────────────────────────

    /** Image du kit centrée en (x, y), {@code k} fois sa taille naturelle ; ce qui est blanc prend la couleur {@code tint}. */
    protected final TextDisplay sprite(double x, double y, double z, String name, Color tint, double k) {
        return sprite(x, y, z, name, tint, k, k);
    }

    /** La même, étirée séparément en largeur et en hauteur. */
    protected final TextDisplay sprite(double x, double y, double z, String name, Color tint, double kx, double ky) {
        Holo.Sprite s = Holo.sprite(name);
        TextDisplay d = spawn(anchor(textYaw), TextDisplay.class, e -> {
            e.setBackgroundColor(CLEAR);
            e.setLineWidth(4000);
            e.text(Holo.image(name, tint));
            e.setTransformation(spriteTransform(x, y, z, s.h() / 8.0, kx, ky, 0));
        });
        if (Holo.over(name)) {
            over(d);
        }
        return drawn(d, z);
    }

    /** Fait tourner sans fin une image du kit déjà dessinée en (x, y), à plat ({@code degrees} toutes les {@code every} ticks). */
    protected final void spin(TextDisplay d, double x, double y, String name, double k, double degrees, int every) {
        double z = depths.get(d);
        double h = Holo.sprite(name).h() / 8.0;
        double from = angle(degrees, every);
        d.setTransformation(spriteTransform(x, y, z, h, k, k, from));
        spins.add(new Spin(d, a -> spriteTransform(x, y, z, h, k, k, a), degrees, every, spinTick, from));
    }

    /**
     * Pose un texte-image haut de {@code h} pixels de police, son centre en (x, y). Le jeu met le premier pixel de l'image 9
     * pixels au-dessus du point d'accroche, et la décale d'un pixel vers la droite.
     */
    private Transformation spriteTransform(double x, double y, double z, double h, double kx, double ky, double degrees) {
        double k = Holo.SCALE * scale(z);
        Vector3f center = new Vector3f((float) (PX * k * kx), (float) ((9 - h / 2) * PX * k * ky), 0);
        Quaternionf rot = new Quaternionf().rotateZ((float) Math.toRadians(degrees));
        return new Transformation(offset(x, y, z, false).sub(rot.transform(center)), rot, new Vector3f((float) (k * kx), (float) (k * ky), 1), new Quaternionf());
    }

    /** Une bande dessinée : son fond, puis son trait dans la couche du dessus ({@code null} : sans trait). */
    private record Band(Holo.Strip strip, TextDisplay fill, TextDisplay edge) {
    }

    private Band strip(double x, double y, double z, Holo.Strip s, Color fill, Color edge) {
        TextDisplay under = half(x, y, z, s, s.fill(fill));
        TextDisplay line = edge == null ? null : half(x, y, z + EDGE, s, s.edge(edge));
        if (line != null) {
            over(line);
        }
        return new Band(s, under, line);
    }

    private TextDisplay half(double x, double y, double z, Holo.Strip s, Component text) {
        return drawn(spawn(anchor(textYaw), TextDisplay.class, e -> {
            e.setBackgroundColor(CLEAR);
            e.setLineWidth(4000);
            e.text(text);
            e.setTransformation(spriteTransform(x, y, z, s.height(), s.sx(), s.sy(), 0));
        }), z);
    }

    private void repaint(Band b, Color fill, Color edge) {
        swap(b.fill, b.strip.fill(fill));
        if (b.edge != null) {
            swap(b.edge, b.strip.edge(edge));
        }
    }

    /** Bande du kit (btn, sel, info, main), de la taille voulue, avec son fond et son trait. */
    protected final void bar(double x, double y, double w, double h, double z, String style, Color fill, Color edge) {
        strip(x, y, z, Holo.strip(style, w, h), fill, edge);
    }

    /** Grand cadre de verre à coins coupés. */
    protected final void frame(double x, double y, double w, double h, double z, Color fill, Color edge) {
        glass(x, y, w, h, z, fill, edge);
    }

    private static final double CORNER = 32 / Holo.DENSITY;

    /** Les morceaux d'un cadre (haut, milieu, bas), et de quoi changer leurs couleurs. */
    private Consumer<Color[]> glass(double x, double y, double w, double h, double z, Color fill, Color edge) {
        double c = Math.min(CORNER, h * 0.4);
        Holo.Strip[] s = {Holo.piece("cadreh", w, c), Holo.piece("cadrem", w, h - 2 * c), Holo.piece("cadreb", w, c)};
        double[] at = {y + h / 2 - c / 2, y, y - h / 2 + c / 2};
        Band[] d = new Band[3];
        for (int i = 0; i < 3; i++) {
            d[i] = strip(x, at[i], z, s[i], fill, edge);
        }
        return colors -> {
            for (Band b : d) {
                repaint(b, colors[0], colors[1]);
            }
        };
    }

    /**
     * Carte cliquable faite d'une image du kit : {@code name} au repos, {@code name_on} sous la flèche ou si elle est
     * choisie. Ce qui est dessiné ensuite dessus peut grandir avec elle ({@link #group}).
     */
    protected final void hotSprite(double x, double y, double w, double h, String name, Color rest, Color lit, double k, boolean chosen, String tip, Runnable action) {
        TextDisplay d = sprite(x, y, 0.008, chosen ? name + "_on" : name, chosen ? lit : rest, k);
        hots.add(new Hot(x, y, w, h, action, on -> swap(d, Holo.image(on || chosen ? name + "_on" : name, on || chosen ? lit : rest)), tip, false));
    }

    /** Zone cliquable sans dessin : {@code style} dit quoi changer quand la flèche arrive ou part. */
    protected final void hotArea(double x, double y, double w, double h, Consumer<Boolean> style, String tip, Runnable action) {
        hots.add(new Hot(x, y, w, h, action, style, tip, false));
    }

    /** Change le texte d'un élément au survol. */
    protected final void recolor(TextDisplay d, String mm) {
        retext(d, mm);
        dirty.add(d);
    }

    /** Change la couleur d'une image du kit au survol. */
    protected final void retint(TextDisplay d, String name, Color tint) {
        swap(d, Holo.image(name, tint));
    }

    /** Bouton principal : plein, penché, avec son halo (à poser sur le décor, pas sur un panneau). */
    protected final void hotMain(double x, double y, double w, double h, Color color, String tip, Runnable action) {
        Band b = strip(x, y, 0.008, Holo.strip("main", w, h), color, color);
        Color light = blend(color, WHITE, 0.45);
        hots.add(new Hot(x, y, w, h, action, on -> repaint(b, on ? light : color, on ? WHITE : color), tip, false));
    }

    static Color blend(Color a, Color b, double t) {
        return Color.fromRGB((int) (a.getRed() + (b.getRed() - a.getRed()) * t), (int) (a.getGreen() + (b.getGreen() - a.getGreen()) * t), (int) (a.getBlue() + (b.getBlue() - a.getBlue()) * t));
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

    /** Texte aligné à gauche sur {@code xLeft}. */
    protected final TextDisplay leftText(double xLeft, double y, double z, String mm, double scale) {
        return text(xLeft + textWidth(mm, scale) / 2, y, z, mm, scale, 0);
    }

    /** Texte aligné à gauche, réduit si besoin pour tenir dans {@code maxWidth} unités. */
    protected final TextDisplay leftFit(double xLeft, double y, double z, String mm, double scale, double maxWidth) {
        return leftText(xLeft, y, z, mm, fit(mm, scale, maxWidth));
    }

    private TextDisplay text(double x, double y, double z, String mm, double scale, double maxWidth) {
        TextDisplay d = spawn(anchor(textYaw), TextDisplay.class, e -> {
            e.setBackgroundColor(CLEAR);
            e.setShadowed(true);
            e.setLineWidth(4000);
            e.setAlignment(TextDisplay.TextAlignment.CENTER);
        });
        over(d);
        drawn(d, z);
        texts.put(d, new double[]{scale, z, maxWidth, x, y});
        retext(d, mm);
        return d;
    }

    /** Change le texte d'un élément déjà dessiné (sans tout redessiner). */
    protected final void retext(TextDisplay d, String mm) {
        double[] info = texts.get(d);
        if (info == null || gone(d)) {
            return;
        }
        double sc = info[2] > 0 ? fit(mm, info[0], info[2]) : info[0];
        int lines = mm.split("\n", -1).length;
        float s = (float) (sc * scale(info[1]));
        d.text(Text.mm(Holo.theme(mm)));
        d.setShadowed(!mm.contains("<font:xsmp:t"));
        Vector3f shift = new Vector3f(0, (float) (-(9 * lines + 1) * PX / 2 * s), 0).add(offset(info[3], info[4], info[1], false));
        d.setTransformation(new Transformation(shift, new Quaternionf(), new Vector3f(s, s, s), new Quaternionf()));
    }

    /** Objet (icône) centré en (x, y), d'environ {@code size} unités. */
    protected final ItemDisplay item(double x, double y, double z, ItemStack stack, double size) {
        // Un bloc est un vrai cube : en vue d'inventaire, son coin arrière s'enfonce d'environ 0,54 fois sa taille. Sans
        // l'avancer d'autant, il passe derrière le fond de sa case et paraît rogné (bloc d'herbe, cible du carrousel).
        // Pareil pour un modèle 3D du pack (chapeau, auréole, compagnon).
        double depth = stack.getType().isBlock() || stack.hasItemMeta() && stack.getItemMeta().hasItemModel() ? z + size * 0.55 : z;
        double k = scale(depth);
        ItemDisplay d = spawn(anchor(itemYaw), ItemDisplay.class, e -> {
            e.setItemStack(stack);
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GUI);
            float s = (float) (size * k);
            e.setTransformation(straight(offset(x, y, depth, true), s, x));
        });
        return drawn(d, depth);
    }

    /**
     * Un modèle du pack qui tourne lentement sur lui-même, centré en (x, y) et haut d'environ {@code size} unités.
     * {@code middle} : la hauteur de son milieu, en blocs du modèle ; {@code tall} : sa hauteur, en blocs.
     */
    protected final ItemDisplay turning(double x, double y, double z, ItemStack stack, double size, double middle, double tall, double tilt, double start) {
        double k = scale(z) * size / tall;
        double from = angle(30, 20);
        java.util.function.DoubleFunction<Transformation> at = a -> {
            Quaternionf rot = new Quaternionf().rotateX((float) Math.toRadians(-tilt)).rotateY((float) Math.toRadians(start + a));
            Vector3f center = rot.transform(new Vector3f(0, (float) (middle * k), 0));
            return new Transformation(offset(x, y, z, true).sub(center), rot, new Vector3f((float) k), new Quaternionf());
        };
        ItemDisplay d = spawn(anchor(itemYaw), ItemDisplay.class, e -> {
            e.setItemStack(stack);
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            e.setTransformation(at.apply(from));
        });
        spins.add(new Spin(d, at, 30, 20, spinTick, from));
        return drawn(d, z);
    }

    /**
     * Un bloc est un vrai cube : loin du milieu de l'écran, la perspective le penche vers le centre. On l'incline
     * d'autant dans l'autre sens (sa profondeur suit la ligne de l'œil) : il a partout l'aspect qu'il a au milieu,
     * comme dans un inventaire. Le jeu veut cette inclinaison sous la forme rotation, échelle, rotation.
     */
    private Transformation straight(Vector3f shift, float s, double x) {
        return lean(shift, s, (float) (-x * size / DISTANCE));
    }

    /** Échelle {@code s}, et chaque point décalé en X de {@code c} fois sa profondeur Z. */
    static Transformation lean(Vector3f shift, float s, float c) {
        float k = (c + (float) Math.sqrt(c * c + 4)) / 2;
        return new Transformation(shift, new Quaternionf().rotateY((float) -Math.atan(1 / k)), new Vector3f(s * k, s, s / k),
                new Quaternionf().rotateY((float) Math.atan(k)));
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
        TextDisplay d = spawn(anchor(textYaw), TextDisplay.class, e -> {
            e.text(face);
            e.setBackgroundColor(CLEAR);
            e.setShadowed(false);
            e.setTransformation(new Transformation(new Vector3f(0, (float) (-10 * PX / 2 * s), 0).add(offset(x, y, z, false)),
                    new Quaternionf(), new Vector3f(s, s, s), new Quaternionf()));
        });
        return drawn(d, z);
    }

    /**
     * Zone cliquable en verre, à coins coupés : son trait et son fond s'éclairent sous la flèche. Un trait blanc
     * ({@link #WHITE}) la montre comme choisie ; sans trait, seul son fond change. Sans action, c'est une simple information.
     * {@code tip} : texte de la ligne d'aide quand on la survole. Le reste (texte, icône) se pose par-dessus.
     */
    protected final void hot(double x, double y, double w, double h, Color normal, Color hover, Color frameColor, String tip, Runnable action) {
        if (frameColor == null) {
            TextDisplay fill = rect(x, y, w, h, 0.008, normal);
            hots.add(new Hot(x, y, w, h, action, on -> paint(fill, on ? hover : normal), tip, false));
            return;
        }
        boolean chosen = frameColor.equals(WHITE);
        Color edge = chosen ? Holo.PINK : frameColor;
        Color lit = chosen ? Holo.PINK : action == null ? frameColor : Holo.ICE;
        if (h > 0.27) {
            Consumer<Color[]> glass = glass(x, y, w, h, 0.008, normal, edge);
            hots.add(new Hot(x, y, w, h, action, on -> glass.accept(new Color[]{on ? hover : normal, on ? lit : edge}), tip, false));
            return;
        }
        Band b = strip(x, y, 0.008, Holo.strip(chosen ? "sel" : action == null ? "info" : "btn", w, h), normal, edge);
        hots.add(new Hot(x, y, w, h, action, on -> repaint(b, on ? hover : normal, on ? lit : edge), tip, false));
    }

    /** Petite zone cliquable posée sur une autre (elle passe devant) : son fond n'apparaît qu'au survol. */
    protected final void hotOver(double x, double y, double w, double h, Color hover, String tip, Runnable action) {
        TextDisplay fill = rect(x, y, w, h, 0.014, CLEAR);
        hots.add(new Hot(x, y, w, h, action, on -> paint(fill, on ? hover : CLEAR), tip, false));
    }

    /** Plaque en losange (diagonale {@code diagonal}) du carrousel ; {@code action} nul : pas cliquable. */
    protected final TextDisplay plate(double x, double y, double diagonal, Color color, Color lit, boolean chosen, String tip, Runnable action) {
        double k = diagonal / (152 / Holo.DENSITY);
        TextDisplay d = sprite(x, y, 0.008, chosen ? "plaque_on" : "plaque", chosen ? lit : color, k);
        if (action != null) {
            hots.add(new Hot(x, y, diagonal, diagonal, action, on -> swap(d, Holo.image(on || chosen ? "plaque_on" : "plaque", on || chosen ? lit : color)), tip, true));
        }
        return d;
    }

    /** Ligne d'aide qui décrit l'élément survolé ({@code fallback} quand rien n'est survolé). */
    protected final void tipLine(double x, double y, double scale, String fallback) {
        tipDefault = fallback;
        tipLine = text(x, y, 0.02, fallback, scale);
    }

    // ───────────────────────────── Largeur des textes ─────────────────────────────

    /** Largeur d'un texte en unités du panneau. */
    static double textWidth(String mm, double scale) {
        return Holo.width(mm) * PX * scale;
    }

    /** Échelle à utiliser pour que le texte tienne dans {@code maxWidth} unités. */
    static double fit(String mm, double scale, double maxWidth) {
        double w = textWidth(mm, scale);
        return w <= maxWidth || w == 0 ? scale : scale * maxWidth / w;
    }

    /** Largeur approximative d'un caractère, en pixels, dans la police de Minecraft. */
    static int width(int c, boolean bold) {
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
        return a + (bold && c != ' ' ? 1 : 0);
    }
}
