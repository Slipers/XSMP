package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Un voyage de caméra vers un lieu de jeu (l'arène d'un duel, la map d'un mini-jeu). Au lobby, la caméra du menu a reculé et
 * l'écran est passé au noir (voir {@code WorldMenus.depart}). Ici, l'écran reste noir pendant le changement de monde, un
 * écran de chargement va jusqu'à 100 % (les tronçons que son jeu a vraiment reçus), les joueurs s'attendent, puis le noir
 * s'efface et la caméra suit le trajet propre à chaque lieu ({@link #frame}).
 * <p>
 * Au retour ({@link #leave}), elle quitte ses yeux, s'élève au-dessus du lieu et passe au noir ; au lobby, elle descend
 * jusqu'au menu.
 */
public abstract class CameraFlight {

    /** Recul de la caméra du menu, au lobby, avant le départ (en ticks). */
    public static final int DEPART = 18;
    /** Départ vers le menu : la caméra s'élève, l'écran passe au noir à la fin. */
    public static final int LEAVE = 54;
    /** Attente maximale du changement de monde par le jeu du joueur, puis des tronçons du lieu, avant le survol. */
    private static final int WORLD_WAIT = 60;
    private static final int CHUNK_WAIT = 260;
    /** L'écran de chargement reste au moins ce temps-là, et la barre avance d'au plus {@code STEP} % par tick. */
    private static final int LOAD_MIN = 50;
    private static final double STEP = 2.2;
    public static final int LOAD_WAIT = WORLD_WAIT + CHUNK_WAIT + 40;
    /** Petite question sans effet posée à son jeu : il n'y répond qu'après avoir digéré tout ce qu'il a reçu. */
    private static final NamespacedKey PROBE = new NamespacedKey("xsmp", "pret");
    protected static final double EYE = 1.62;

    /** Joueurs dont le jeu a fini de charger le monde où ils arrivent. */
    private static final Set<UUID> LOADED = ConcurrentHashMap.newKeySet();

    public static void loaded(UUID id) {
        LOADED.add(id);
    }

    protected final XSMPPlugin plugin;
    protected final Player p;
    /** Ceux qui ne doivent pas le voir voler (les autres joueurs de la partie, les spectateurs). */
    protected final List<Player> others;
    /** Les survols de toute la partie : personne ne part avant que tout soit prêt chez tout le monde. */
    private final List<CameraFlight> group;
    protected ItemDisplay camera;
    protected BukkitTask task;
    protected int tick;
    protected Consumer<Player> done;
    protected boolean finished;
    protected boolean leaving;
    private TextDisplay curtain;
    private int waited;
    private boolean started;
    /** Écran de chargement : barre, pourcentage ; avancement affiché et tronçons à attendre. */
    private final List<TextDisplay> loading = new ArrayList<>();
    private boolean viewing;
    private double percent;
    private long[] chunks;
    private int full;
    /** Le lieu est prêt chez lui : reçu, et son jeu suit. */
    private boolean ready;
    private long asked;
    private int askedAt = -1;
    private int calm;
    private boolean answered;
    private int waitingSince = -1;
    private Location from;
    private double lift;

    protected CameraFlight(XSMPPlugin plugin, Player p, List<Player> others, List<? extends CameraFlight> group) {
        this.plugin = plugin;
        this.p = p;
        this.others = others;
        this.group = Collections.unmodifiableList(group); // une vue : la liste se remplit joueur après joueur
    }

    // ───────────────────────────── À chaque lieu ─────────────────────────────

    protected abstract World world();

    /** D'où part le survol, et ce qu'il regarde alors. */
    protected abstract Vector start();

    protected abstract Vector center();

    /** Le titre de l'écran de chargement, et la ligne d'en dessous. */
    protected abstract String[] title();

    /** Tous les tronçons du lieu ({@link Chunk#getChunkKey}) : on attend ceux qui sont à portée de sa vue. */
    protected abstract long[] area();

    /** Le noir s'efface : le survol commence. */
    protected abstract void begun();

    /** Une image du survol ({@code tick} : depuis son début). */
    protected abstract void frame(int tick);

    /** Arrêté en route : range ce que ce lieu a posé pour lui. */
    protected void dropped() {
    }

    /** Il n'y a plus rien qui le porte. */
    protected boolean lost() {
        return camera == null;
    }

    // ───────────────────────────── Arrivée ─────────────────────────────

    /** {@code percent} : avancement déjà affiché dans le menu (la construction du lieu). */
    public void start(int percent, Consumer<Player> onDone) {
        this.done = onDone;
        this.percent = percent;
        for (Player o : others) {
            o.hidePlayer(plugin, p);
        }
        Location first = look(world(), start(), center());
        LOADED.remove(p.getUniqueId());
        // Noir dès l'arrivée : la caméra et son écran ne sont montrés que quand son jeu a changé de monde
        p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, PotionEffect.INFINITE_DURATION, 0, true, false, false));
        p.teleport(first.clone().subtract(0, EYE, 0));
        p.setGameMode(GameMode.ADVENTURE);
        Camera.hideHands(p, true);
        Camera.fakeSpectator(p, true);
        p.getInventory().clear();
        hang();
        setUpView(first);
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::step, 1L, 1L);
    }

    /** Suspendu dans les airs : c'est la caméra qui l'emmène. */
    private void hang() {
        p.setAllowFlight(true);
        p.setFlying(true);
        p.setFlySpeed(0f);
        p.setFallDistance(0);
    }

    /** La caméra et son écran noir (encore noir : la suite du fondu commencé au lobby). */
    private void setUpView(Location at) {
        camera = eye(at);
        curtain = curtain(at.getWorld(), at, p);
    }

    private ItemDisplay eye(Location at) {
        ItemDisplay e = at.getWorld().spawn(at, ItemDisplay.class, d -> {
            d.setVisibleByDefault(false);
            d.setPersistent(false);
            d.setTeleportDuration(0);
        });
        p.showEntity(plugin, e);
        return e;
    }

    /** Écran noir juste devant la caméra ; son opacité fait le fondu. */
    private TextDisplay curtain(World w, Location cam, Player viewer) {
        TextDisplay d = w.spawn(curtainAt(cam), TextDisplay.class, e -> {
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            e.setTeleportDuration(0);
            e.setBillboard(Display.Billboard.CENTER);
            e.setBrightness(new Display.Brightness(15, 15));
            e.text(Component.text(" "));
            e.setBackgroundColor(Color.fromARGB(255, 0, 0, 0));
            e.setTransformation(new Transformation(new Vector3f(-0.0125f * 48, -0.125f * 24, 0), new Quaternionf(),
                    new Vector3f(48, 24, 1), new Quaternionf()));
        });
        viewer.showEntity(plugin, d);
        return d;
    }

    private static Location curtainAt(Location cam) {
        return cam.clone().add(cam.getDirection().multiply(0.35));
    }

    private void step() {
        if (!p.isOnline() || lost()) {
            stop();
            return;
        }
        // On attend que son jeu ait chargé le lieu (écran de chargement du changement de monde) : il voit tout le survol
        if (!started) {
            if (!load()) {
                return;
            }
            started = true;
            p.removePotionEffect(PotionEffectType.BLINDNESS);
            begun();
        }
        tick++;
        if (tick == 1) {
            camera.setTeleportDuration(2);
            if (curtain != null) {
                curtain.setTeleportDuration(2);
            }
        }
        if (tick % 20 == 0 && camera != null) {
            Camera.hideHands(p, true);
        }
        // Le noir s'efface au début du survol
        if (curtain != null && tick > 3) {
            int a = 255 - (tick - 3) * 18;
            if (a <= 0) {
                curtain.remove();
                curtain = null;
            } else {
                curtain.setBackgroundColor(Color.fromARGB(a, 0, 0, 0));
            }
        }
        frame(tick);
    }

    /** Amène la caméra ici (et le joueur avec : son jeu reçoit ce qu'il y a autour d'elle). */
    protected final void move(Location cam) {
        camera.teleport(cam);
        if (curtain != null) {
            curtain.teleport(curtainAt(cam));
        }
        p.teleport(cam.clone().subtract(0, EYE, 0));
    }

    /** La caméra lui rend ses yeux : il est déjà au même endroit, tourné dans le même sens. */
    protected final void eyes() {
        Camera.set(p, p);
        Camera.fakeSpectator(p, false);
        Camera.hideHands(p, false);
        camera.remove();
        camera = null;
        if (curtain != null) {
            curtain.remove();
            curtain = null;
        }
    }

    // ───────────────────────────── Chargement ─────────────────────────────

    /** Un tick de chargement ; vrai quand tout est là (ou qu'on a assez attendu). */
    private boolean load() {
        waited++;
        if (!viewing) {
            if (!LOADED.contains(p.getUniqueId()) && waited < WORLD_WAIT) {
                return false; // son jeu change encore de monde
            }
            if (!camera.isValid() || !curtain.isValid()) {
                // Posés loin de tout, ils ont pu partir avec un tronçon qui finissait de se décharger : on les refait,
                // et son jeu les reçoit avant qu'on lui donne la caméra
                camera.remove();
                curtain.remove();
                setUpView(look(world(), start(), center()));
                return false;
            }
            LOADED.remove(p.getUniqueId());
            viewing = true;
            waited = 0;
            Camera.hideHands(p, true);
            Camera.set(p, camera);
            Camera.fakeSpectator(p, true);
            chunks = near(area());
            loadingScreen();
            return false;
        }
        int sent = 0;
        for (long c : chunks) {
            if (p.isChunkSent(c)) {
                sent++;
            }
        }
        boolean all = sent == chunks.length;
        if (!ready && (waited >= CHUNK_WAIT || all && follows() && waited >= LOAD_MIN)) {
            ready = true;
        }
        boolean together = ready && group.stream().allMatch(c -> c.ready || c.finished || !c.p.isOnline());
        // Les tronçons d'abord, puis son jeu qui les digère ; les derniers % quand tout le monde est prêt
        double target = together ? 100 : ready ? 99 : chunks.length == 0 ? 90 : 90.0 * sent / chunks.length;
        // La barre avance en douceur vers le vrai chiffre, sans jamais reculer ni le dépasser
        if (target > percent) {
            percent = Math.min(target, percent + Math.max(0.5, Math.min(STEP, (target - percent) / 6)));
        }
        showPercent();
        if (ready && !together) {
            if (waitingSince < 0) {
                waitingSince = waited;
            } else if (waited == waitingSince + 15) {
                loading.get(1).text(Text.mm("<gray>On attend les autres joueurs…"));
            }
        }
        if (!together || group.stream().anyMatch(c -> !c.finished && c.p.isOnline() && c.percent < 100) || percent < 100) {
            return false;
        }
        // Quelques images de plus à 100 % : son jeu finit de dessiner les derniers tronçons, derrière le noir
        if (++full < 14) {
            return false;
        }
        loading.forEach(Display::remove);
        loading.clear();
        return true;
    }

    /**
     * Son jeu suit-il ? On lui pose une petite question : il n'y répond qu'une fois tout ce qui précède traité. Deux
     * réponses rapides de suite (à son ping près) : son PC a fini d'avaler la carte. Pas de réponse du tout (proxy,
     * version) : deux secondes de marge.
     */
    private boolean follows() {
        if (calm >= 2) {
            return true;
        }
        if (askedAt < 0) {
            askedAt = waited;
            long at = asked = System.nanoTime();
            try {
                p.retrieveCookie(PROBE).whenComplete((value, error) -> {
                    long ms = (System.nanoTime() - at) / 1_000_000;
                    Bukkit.getScheduler().runTask(plugin, () -> answer(at, ms, error == null));
                });
            } catch (RuntimeException e) {
                return true;
            }
            return false;
        }
        return !answered && waited - askedAt > 40;
    }

    private void answer(long at, long ms, boolean ok) {
        if (at != asked || !ok) {
            return;
        }
        answered = true;
        askedAt = -1; // question suivante au prochain tick
        calm = ms <= Math.min(300, Math.max(0, p.getPing())) + 120 ? calm + 1 : 0;
    }

    /** Ceux de ces tronçons que son jeu doit recevoir : dans sa distance de vue. */
    private long[] near(long[] all) {
        int view = Math.min(p.getSendViewDistance() > 0 ? p.getSendViewDistance() : p.getViewDistance(), Math.max(2, p.getClientViewDistance())) - 1;
        int px = p.getLocation().getBlockX() >> 4;
        int pz = p.getLocation().getBlockZ() >> 4;
        return Arrays.stream(all).filter(k -> {
            long x = (int) k - px;
            long z = (int) (k >> 32) - pz;
            return x * x + z * z < (long) view * view;
        }).toArray();
    }

    private static final float BAR_WIDTH = 0.3f;
    private static final float BAR_HEIGHT = 0.011f;

    private void loadingScreen() {
        String[] title = title();
        panel("<white><bold>" + title[0], 0.042f, 0.085f);
        panel("<gray>" + title[1], 0.014f, 0.06f);
        bar(BAR_WIDTH + 0.005f, BAR_HEIGHT + 0.005f, 0.001f, Color.fromARGB(255, 96, 96, 100));
        bar(BAR_WIDTH, BAR_HEIGHT, 0.002f, Color.fromARGB(255, 28, 28, 28));
        bar(BAR_WIDTH, BAR_HEIGHT, 0.003f, Color.fromARGB(255, 255, 92, 158));
        panel("", -0.052f, 0.08f);
        showPercent();
    }

    private void showPercent() {
        TextDisplay fill = loading.get(4);
        float w = Math.max(0.0001f, BAR_WIDTH * (float) (percent / 100));
        fill.setInterpolationDuration(2);
        fill.setInterpolationDelay(0);
        fill.setTransformation(rect(w, BAR_HEIGHT, (w - BAR_WIDTH) / 2, -0.026f, 0.003f));
        loading.get(5).text(Text.mm("<#ff8fb8><bold>" + (int) percent + " %"));
    }

    /** Un texte de l'écran de chargement, devant le noir : {@code y} et l'échelle pour une caméra à 0,35 bloc. */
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
        TextDisplay d = world().spawn(curtainAt(camera.getLocation()), TextDisplay.class, e -> {
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            e.setTeleportDuration(0);
            e.setBillboard(Display.Billboard.CENTER);
            e.setBrightness(new Display.Brightness(15, 15));
            setup.accept(e);
        });
        p.showEntity(plugin, d);
        loading.add(d);
    }

    // ───────────────────────────── Retour au menu ─────────────────────────────

    /** Fin de la partie : la caméra part de ses yeux, s'élève en regardant le lieu, et l'écran passe au noir. */
    public void leave() {
        leaving = true;
        World w = world();
        from = p.getEyeLocation();
        if (p.isInsideVehicle()) {
            p.leaveVehicle();
        }
        for (Player o : others) {
            o.hidePlayer(plugin, p);
        }
        p.setGameMode(GameMode.ADVENTURE);
        p.getInventory().clear();
        hang();
        camera = eye(from);
        curtain = curtain(w, from, p);
        curtain.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::leaveStep, 1L, 1L);
    }

    /** Ampleur de l'envol : moins haut et moins loin s'il passerait dans un toit, un arbre ou un mur. */
    private double lift(Vector eye, Vector out) {
        for (double k : new double[]{1, 0.8, 0.6, 0.45, 0.3, 0.2}) {
            boolean free = true;
            for (int i = 1; i <= 24 && free; i++) {
                Material m = bezier(eye, mid(eye, k), high(eye, out, k), i / 24.0).toLocation(world()).getBlock().getType();
                free = !m.isOccluding() && !Tag.LEAVES.isTagged(m) || m == Material.BARRIER;
            }
            if (free) {
                return k;
            }
        }
        return 0.1;
    }

    private static Vector mid(Vector eye, double k) {
        return eye.clone().add(new Vector(0, 14 * k, 0));
    }

    private static Vector high(Vector eye, Vector out, double k) {
        return eye.clone().add(out.clone().multiply(16 * k)).add(new Vector(0, 30 * k, 0));
    }

    private void leaveStep() {
        if (!p.isOnline() || camera == null) {
            stop();
            return;
        }
        tick++;
        if (tick == 1) {
            return; // son jeu reçoit la caméra
        }
        if (tick == 2) {
            Camera.hideHands(p, true);
            Camera.set(p, camera);
            Camera.fakeSpectator(p, true);
            camera.setTeleportDuration(2);
            curtain.setTeleportDuration(2);
            p.playSound(p, Sound.ITEM_ELYTRA_FLYING, 0.25f, 1.2f);
            p.playSound(p, Sound.ITEM_TRIDENT_RIPTIDE_1, 0.4f, 0.8f);
        }
        double u = Math.min(1, (tick - 2) / (double) (LEAVE - 6));
        // Il s'éloigne du centre en montant ; du centre même, il recule
        Vector out = from.toVector().subtract(center()).setY(0);
        if (out.lengthSquared() < 4) {
            out = from.getDirection().setY(0).multiply(-1);
        }
        out = out.lengthSquared() < 1.0e-4 ? new Vector(0, 0, 1) : out.normalize();
        Vector eye = from.toVector();
        if (lift == 0) {
            lift = lift(eye, out);
        }
        Vector pos = bezier(eye, mid(eye, lift), high(eye, out, lift), smooth(u));
        Location to = look(world(), pos, center().add(new Vector(0, 1, 0)));
        float turn = (float) smooth(u / 0.55);
        float yaw = from.getYaw() + wrap(to.getYaw() - from.getYaw()) * turn;
        float pitch = from.getPitch() + (to.getPitch() - from.getPitch()) * turn;
        move(new Location(world(), pos.getX(), pos.getY(), pos.getZ(), yaw, pitch));
        curtain.setBackgroundColor(Color.fromARGB((int) (255 * Math.max(0, Math.min(1, (u - 0.68) / 0.3))), 0, 0, 0));
    }

    // ───────────────────────────── Fin ─────────────────────────────

    /** Il retrouve ses yeux et ses mains, et les autres le revoient. */
    protected final void release() {
        p.removePotionEffect(PotionEffectType.BLINDNESS);
        Camera.set(p, p);
        Camera.fakeSpectator(p, false);
        Camera.hideHands(p, false);
        p.setFlying(false);
        p.setAllowFlight(false);
        p.setFlySpeed(0.1f);
        for (Player o : others) {
            if (o.isOnline()) {
                o.showPlayer(plugin, p);
            }
        }
    }

    /** Arrivé au bout : il retrouve ses yeux (faux si le voyage était déjà fini). */
    protected final boolean arrive() {
        if (finished) {
            return false;
        }
        finished = true;
        task.cancel();
        clearDisplays();
        release();
        p.stopSound(Sound.ITEM_ELYTRA_FLYING);
        return true;
    }

    /** Fini, arrivé ou arrêté. */
    public final boolean over() {
        return finished;
    }

    /** Arrêt en cours de route (déconnexion, partie annulée ou finie). */
    public final void stop() {
        if (finished) {
            return;
        }
        finished = true;
        if (task != null) {
            task.cancel();
        }
        dropped();
        clearDisplays();
        if (p.isOnline()) {
            release();
            p.stopSound(Sound.ITEM_ELYTRA_FLYING);
        }
    }

    protected void clearDisplays() {
        if (camera != null) {
            camera.remove();
            camera = null;
        }
        if (curtain != null) {
            curtain.remove();
            curtain = null;
        }
        loading.forEach(Display::remove);
        loading.clear();
    }

    // ───────────────────────────── Calculs ─────────────────────────────

    /**
     * Rayon et hauteur d'un tour complet autour de {@code c}, au plus près de ceux voulus : aussi ample que possible, sans
     * traverser un bloc ni avoir un toit, un mur ou des arbres devant ce qu'on regarde.
     */
    protected static double[] circle(World w, Vector c, double radius, double height) {
        double[] tour = null;
        double best = Double.MAX_VALUE;
        for (double h : new double[]{1, 0.8, 1.3, 0.6, 1.6, 0.45, 0.3}) {
            for (double r : new double[]{1, 0.85, 1.15, 0.7, 0.55, 0.4, 0.28}) {
                double cost = tourCost(w, c, radius * r, height * h, best) + Math.abs(1 - r) * 4 + Math.abs(1 - h) * 4;
                if (cost < best) {
                    best = cost;
                    tour = new double[]{radius * r, height * h};
                }
                if (best < 1) {
                    return tour;
                }
            }
        }
        return tour;
    }

    /** Ce qui gêne sur ce tour : la caméra dans un bloc (grave), le lieu caché (de 0 à 40, selon la part du tour). */
    private static double tourCost(World w, Vector c, double radius, double height, double best) {
        double cost = 0;
        // Tout le cercle, tous les demi-blocs, avec une marge : un pan de mur fin ne passe pas entre deux mesures
        int fine = (int) Math.ceil(2 * Math.PI * radius / 0.5);
        for (int i = 0; i < fine && cost < best; i++) {
            double a = 2 * Math.PI * i / fine;
            double x = c.getX() + Math.cos(a) * radius;
            double y = c.getY() + height;
            double z = c.getZ() + Math.sin(a) * radius;
            if (!clear(w, x, y, z) || !clear(w, x, y - 0.6, z) || !clear(w, x, y + 0.6, z)
                    || !clear(w, x + Math.cos(a) * 0.6, y, z + Math.sin(a) * 0.6) || !clear(w, x - Math.cos(a) * 0.6, y, z - Math.sin(a) * 0.6)) {
                cost += 10;
            }
        }
        int steps = 72;
        for (int i = 0; i < steps && cost < best; i++) {
            double a = 2 * Math.PI * i / steps;
            // Du bord de la zone de jeu jusqu'à la caméra : rien ne doit la cacher
            Vector from = c.clone().add(new Vector(0, 1.5, 0));
            Vector to = c.clone().add(new Vector(Math.cos(a) * radius, height, Math.sin(a) * radius));
            if (!sees(w, from, to, 4)) {
                cost += 40.0 / steps;
            }
        }
        return cost;
    }

    /** Rien entre ces deux points, à partir de {@code skip} blocs du premier. */
    protected static boolean sees(World w, Vector from, Vector to, double skip) {
        Vector d = to.clone().subtract(from);
        double reach = d.length();
        for (double k = skip; k < reach; k += 1) {
            double f = k / reach;
            if (!clear(w, from.getX() + d.getX() * f, from.getY() + d.getY() * f, from.getZ() + d.getZ() * f)) {
                return false;
            }
        }
        return true;
    }

    /** L'air (et les barrières, invisibles) laisse passer la caméra et la vue. */
    protected static boolean clear(World w, double x, double y, double z) {
        Material m = w.getBlockAt((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)).getType();
        return m == Material.BARRIER || !m.isOccluding() && !Tag.LEAVES.isTagged(m);
    }

    protected static double smooth(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    protected static Vector bezier(Vector a, Vector b, Vector c, double t) {
        double u = 1 - t;
        return a.clone().multiply(u * u).add(b.clone().multiply(2 * u * t)).add(c.clone().multiply(t * t));
    }

    protected static Location look(World w, Vector from, Vector at) {
        Location l = new Location(w, from.getX(), from.getY(), from.getZ());
        l.setDirection(at.clone().subtract(from));
        return l;
    }

    protected static float wrap(float a) {
        float r = a % 360f;
        return r >= 180f ? r - 360f : r < -180f ? r + 360f : r;
    }
}
