package fr.slipers.xsmp.duel;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.gui.Camera;
import io.papermc.paper.entity.TeleportFlag;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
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
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * L'arrivée dans l'arène, façon hub de PvP. Au lobby, la caméra du menu recule et l'écran passe au noir (voir
 * {@code WorldMenus.depart}) ; dans l'arène, le noir s'efface sur un survol : la caméra part de haut et de loin, plonge
 * par la trappe de son ascenseur (qui s'ouvre) jusqu'à la cabine en bois au fond du puits. Là, le joueur retrouve ses
 * yeux, assis sur un siège invisible : la cabine monte en douceur jusqu'au sol de l'arène, et il peut regarder autour
 * de lui pendant la montée.
 * <p>
 * Avant le survol, un écran de chargement va jusqu'à 100 % : les tronçons de l'arène que son jeu a vraiment reçus.
 * <p>
 * À la fin du duel ({@link #leave}) : la caméra quitte ses yeux, s'élève au-dessus de l'arène et passe au noir ; au lobby,
 * elle descend jusqu'au menu (voir {@code WorldMenus}).
 * <p>
 * Entre deux manches ({@link #relaunch}) : il est projeté en l'air, porté dans les airs et reposé sur sa trappe.
 */
final class Cinematic {

    /** Recul de la caméra du menu, au lobby, avant le départ (en ticks). */
    static final int DEPART = 18;
    /** Tour complet autour de l'arène, pour la présenter (6,5 s). */
    static final int TOUR = 130;
    static final int FLY = 56;
    static final int DIVE = 24;
    static final int RISE = 70;
    static final int TOTAL = TOUR + FLY + DIVE + RISE;
    /** Attente maximale du changement de monde par le jeu du joueur, puis des tronçons de l'arène, avant le survol. */
    private static final int WORLD_WAIT = 60;
    private static final int CHUNK_WAIT = 260;
    /** L'écran de chargement reste au moins ce temps-là, et la barre avance d'au plus {@code STEP} % par tick. */
    private static final int LOAD_MIN = 50;
    private static final double STEP = 2.2;
    static final int LOAD_WAIT = WORLD_WAIT + CHUNK_WAIT + 40;
    /** Petite question sans effet posée à son jeu : il n'y répond qu'après avoir digéré tout ce qu'il a reçu. */
    private static final NamespacedKey PROBE = new NamespacedKey("xsmp", "pret");
    /** Départ vers le menu : la caméra s'élève, l'écran passe au noir à la fin. */
    static final int LEAVE = 54;
    static final int LAUNCH = 14;
    static final int CARRY = 34;
    static final int LAND = 14;
    static final int RELAUNCH = LAUNCH + CARRY + LAND;
    private static final double EYE = 1.62;
    /** Le jeu assoit un joueur 0,6 bloc sous le point d'attache de sa monture : le siège est donc 0,6 au-dessus des pieds. */
    private static final double SEAT = 0.6;

    /** Joueurs assis sur un siège de l'ascenseur ou du vol (on ne peut pas en descendre). */
    private static final Set<UUID> RIDERS = ConcurrentHashMap.newKeySet();
    /** Joueurs dont le jeu a fini de charger l'arène (après le changement de monde). */
    private static final Set<UUID> LOADED = ConcurrentHashMap.newKeySet();

    static boolean riding(UUID id) {
        return RIDERS.contains(id);
    }

    static void loaded(UUID id) {
        LOADED.add(id);
    }

    private final XSMPPlugin plugin;
    private final Player p;
    private final Arena arena;
    private final int side;
    private final int lane;
    /** Ceux qui ne doivent pas le voir voler (les autres joueurs du duel, les spectateurs). */
    private final List<Player> others;
    private final List<BlockDisplay> cabin = new ArrayList<>();
    private ItemDisplay camera;
    private TextDisplay curtain;
    private ItemDisplay seat;
    private BukkitTask task;
    private int tick;
    private int waited;
    private boolean started;
    /** Écran de chargement : barre, pourcentage ; avancement affiché et tronçons à attendre. */
    private final List<TextDisplay> loading = new ArrayList<>();
    private boolean viewing;
    private double percent;
    private long[] chunks;
    private int full;
    /** Les survols de tout le duel : personne ne part avant que l'arène soit prête chez tout le monde. */
    private final List<Cinematic> group;
    /** L'arène est prête chez lui : reçue, et son jeu suit. */
    private boolean ready;
    private long asked;
    private int askedAt = -1;
    private int calm;
    private boolean answered;
    private int waitingSince = -1;
    private boolean leaving;
    private Location from;
    private float lastPitch;
    private Consumer<Player> done;
    private boolean finished;
    private Vector launchFrom;

    Cinematic(XSMPPlugin plugin, Player p, Arena arena, int side, int lane, List<Player> others) {
        this(plugin, p, arena, side, lane, others, List.of());
    }

    /** {@code group} : les survols du duel, qui s'attendent à la fin du chargement. */
    Cinematic(XSMPPlugin plugin, Player p, Arena arena, int side, int lane, List<Player> others, List<Cinematic> group) {
        this.group = group;
        this.plugin = plugin;
        this.p = p;
        this.arena = arena;
        this.side = side;
        this.lane = lane;
        this.others = others;
    }

    // ───────────────────────────── Points du trajet ─────────────────────────────

    private Vector center() {
        return arena.center().toVector();
    }

    private Vector pad() {
        return new Vector(arena.padX(lane) + 0.5, Arena.SURFACE, arena.padZ(side) + 0.5);
    }

    /** Vers le centre de l'arène, depuis ce côté. */
    private Vector forward() {
        return new Vector(0, 0, Arena.facing(side));
    }

    /** Sur le côté (chaque équipe arrive par sa droite). */
    private Vector lateral() {
        return new Vector(side == 0 ? -1 : 1, 0, 0);
    }

    /** Point de départ du tour : derrière son camp, sur le côté (les deux équipes partent face à face). */
    private Vector start() {
        return around(0);
    }

    /** Le point du tour après avoir tourné de {@code angle} autour du centre. */
    private Vector around(double angle) {
        double[] t = tour(arena);
        double a = Math.atan2(24, -44) + angle;
        return center().add(forward().multiply(Math.cos(a) * t[0])).add(lateral().multiply(Math.sin(a) * t[0])).add(new Vector(0, t[1], 0));
    }

    /**
     * Rayon et hauteur du tour : aussi ample que possible, sans traverser un bloc ni avoir un toit, un mur ou des arbres
     * devant l'arène.
     */
    static double[] tour(Arena arena) {
        if (arena.tour != null) {
            return arena.tour;
        }
        double k = arena.camera();
        double radius = 50 * k;
        double height = Math.max(9, 30 * k);
        double best = Double.MAX_VALUE;
        for (double h : new double[]{1, 0.8, 1.3, 0.6, 1.6, 0.45, 0.3}) {
            for (double r : new double[]{1, 0.85, 1.15, 0.7, 0.55, 0.4, 0.28}) {
                double cost = tourCost(arena, radius * r, height * h, best) + Math.abs(1 - r) * 4 + Math.abs(1 - h) * 4;
                if (cost < best) {
                    best = cost;
                    arena.tour = new double[]{radius * r, height * h};
                }
                if (best < 1) {
                    return arena.tour;
                }
            }
        }
        return arena.tour;
    }

    /** Ce qui gêne sur ce tour : la caméra dans un bloc (grave), l'arène cachée (de 0 à 40, selon la part du tour). */
    private static double tourCost(Arena arena, double radius, double height, double best) {
        World w = arena.world();
        Location c = arena.center();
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
            double x = Math.cos(a) * radius;
            double z = Math.sin(a) * radius;
            // Du bord de la zone de combat jusqu'à la caméra : rien ne doit la cacher
            double reach = Math.sqrt(radius * radius + height * height);
            for (double d = 4; d < reach; d += 1) {
                double f = d / reach;
                if (!clear(w, c.getX() + x * f, c.getY() + 1.5 + (height - 1.5) * f, c.getZ() + z * f)) {
                    cost += 40.0 / steps;
                    break;
                }
            }
        }
        return cost;
    }

    /** L'air (et les barrières, invisibles) laisse passer la caméra et la vue. */
    private static boolean clear(World w, double x, double y, double z) {
        Material m = w.getBlockAt((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)).getType();
        return m == Material.BARRIER || !m.isOccluding() && !org.bukkit.Tag.LEAVES.isTagged(m);
    }

    /** Part du tour faite au temps t (0 → 1) : départ en douceur, et il ralentit avant de plonger vers la trappe. */
    static double turned(double t) {
        t = Math.max(0, Math.min(1, t));
        double area;
        if (t < 0.2) {
            area = t * t / 0.4;
        } else if (t < 0.65) {
            area = 0.1 + (t - 0.2);
        } else {
            double d = t - 0.65;
            area = 0.55 + d - (1 - TOUR_END) * d * d / 0.7;
        }
        return area / TOUR_AREA;
    }

    /** Vitesse gardée à la fin du tour (1 : celle du milieu), et l'aire sous la courbe de vitesse. */
    private static final double TOUR_END = 0.3;
    private static final double TOUR_AREA = 0.55 + 0.35 * (1 + TOUR_END) / 2;

    /** Du bout du tour jusqu'au-dessus de la trappe, sans à-coup : il repart à la vitesse du tour, et arrive arrêté. */
    private Vector approach(double t) {
        Vector a = start();
        Vector speed = around(1e-3).subtract(a).multiply(1e3 * 2 * Math.PI * TOUR_END / TOUR_AREA / TOUR * FLY);
        double t2 = t * t;
        double t3 = t2 * t;
        double bump = Math.sin(Math.PI * t);
        return new Vector(0, bump * bump * Math.max(0, over), 0).add(a.multiply(2 * t3 - 3 * t2 + 1).add(speed.multiply(t3 - 2 * t2 + t)).add(above().multiply(3 * t2 - 2 * t3)));
    }

    /** De combien il passe par-dessus ce qui se trouve entre le tour et la trappe (un mur, un arbre). */
    private double over = -1;
    /** Recul et hauteur du point d'où il plonge vers la trappe. */
    private double back = 4;
    private double height = 9;

    /** Choisit un trajet libre du tour jusqu'à la trappe : le plus proche du trajet habituel qui ne traverse rien. */
    private void clearApproach() {
        double[] best = {0, 4, 9};
        int least = Integer.MAX_VALUE;
        search:
        for (double h : new double[]{9, 7, 5.5, 12, 4}) {
            for (double b : new double[]{4, 2.5, 1, 6}) {
                for (double o : new double[]{0, 4, 8, 12, 18}) {
                    over = o;
                    back = b;
                    height = h;
                    int hit = hits(least);
                    if (hit < least) {
                        least = hit;
                        best = new double[]{o, b, h};
                    }
                    if (hit == 0) {
                        break search;
                    }
                }
            }
        }
        over = best[0];
        back = best[1];
        height = best[2];
    }

    /** Ticks passés dans un bloc, du bout du tour jusqu'à la trappe (on s'arrête à {@code limit}). */
    private int hits(int limit) {
        int hit = 0;
        for (int i = 0; i <= FLY && hit < limit; i++) {
            hit += blocked(approach(i / (double) FLY));
        }
        for (int i = 1; i <= DIVE && hit < limit; i++) {
            Vector v = dive(smooth(i / (double) DIVE));
            if (v.getY() > Arena.SURFACE + 0.5) {
                hit += blocked(v);
            }
        }
        return hit;
    }

    private int blocked(Vector v) {
        return clear(arena.world(), v.getX(), v.getY(), v.getZ()) ? 0 : 1;
    }

    /** La plongée, jusqu'à ses yeux au fond du puits. */
    private Vector dive(double u) {
        return bezier(above(), pad().add(new Vector(0, 3, 0)), eyeAt(Arena.BOTTOM), u);
    }

    /** Au-dessus de la trappe, un peu en arrière : on la regarde de haut avant d'y plonger. */
    private Vector above() {
        return pad().add(forward().multiply(-back)).add(new Vector(0, height, 0));
    }

    private Vector eyeAt(double floorY) {
        return new Vector(arena.padX(lane) + 0.5, floorY + EYE, arena.padZ(side) + 0.5);
    }

    private static double smooth(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    private static double easeOut(double t) {
        t = Math.max(0, Math.min(1, t));
        return 1 - (1 - t) * (1 - t);
    }

    private static Vector bezier(Vector a, Vector b, Vector c, double t) {
        double u = 1 - t;
        return a.clone().multiply(u * u).add(b.clone().multiply(2 * u * t)).add(c.clone().multiply(t * t));
    }

    private static Location look(World w, Vector from, Vector at) {
        Location l = new Location(w, from.getX(), from.getY(), from.getZ());
        l.setDirection(at.clone().subtract(from));
        return l;
    }

    // ───────────────────────────── Arrivée ─────────────────────────────

    /** {@code percent} : avancement déjà affiché dans le menu (la construction de l'arène). */
    void start(int percent, Consumer<Player> onDone) {
        this.done = onDone;
        this.percent = percent;
        World w = arena.world();
        for (Player o : others) {
            o.hidePlayer(plugin, p);
        }
        Location first = look(w, start(), center());
        LOADED.remove(p.getUniqueId());
        // Noir dès l'arrivée : la caméra et son écran ne sont montrés que quand son jeu a changé de monde
        p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, PotionEffect.INFINITE_DURATION, 0, true, false, false));
        p.teleport(first.clone().subtract(0, EYE, 0));
        p.setGameMode(GameMode.ADVENTURE);
        Camera.hideHands(p, true);
        Camera.fakeSpectator(p, true);
        p.getInventory().clear();
        p.setAllowFlight(true);
        p.setFlying(true);
        p.setFlySpeed(0f);
        p.setFallDistance(0);
        setUpView(first);
        buildCabin(w);
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::step, 1L, 1L);
    }

    /** La caméra et son écran noir (encore noir : la suite du fondu commencé au lobby). */
    private void setUpView(Location at) {
        camera = at.getWorld().spawn(at, ItemDisplay.class, d -> {
            d.setVisibleByDefault(false);
            d.setPersistent(false);
            d.setTeleportDuration(0);
        });
        p.showEntity(plugin, camera);
        curtain = curtain(at.getWorld(), at, p);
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
        if (!p.isOnline() || camera == null && seat == null) {
            stop();
            return;
        }
        // On attend que son jeu ait chargé l'arène (écran de chargement du changement de monde) : il voit tout le survol
        if (!started) {
            if (!load()) {
                return;
            }
            started = true;
            p.removePotionEffect(PotionEffectType.BLINDNESS);
            p.playSound(p, Sound.ITEM_ELYTRA_FLYING, 0.25f, 1.4f);
            p.playSound(p, arena.theme().arrival, 0.8f, 0.8f);
        }
        tick++;
        World w = arena.world();
        if (tick == 1) {
            camera.setTeleportDuration(2);
            if (curtain != null) {
                curtain.setTeleportDuration(2);
            }
        }
        if (tick % 20 == 0 && tick < TOUR + FLY + DIVE) {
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
        if (tick <= TOUR + FLY + DIVE) {
            Location cam;
            if (tick <= TOUR) {
                cam = look(w, around(2 * Math.PI * turned(tick / (double) TOUR)), center());
            } else if (tick <= TOUR + FLY) {
                double t = (tick - TOUR) / (double) FLY;
                if (over < 0) {
                    clearApproach();
                }
                Vector target = center().clone().multiply(1 - smooth((t - 0.35) / 0.65)).add(pad().multiply(smooth((t - 0.35) / 0.65)));
                cam = look(w, approach(t), target);
                lastPitch = cam.getPitch();
                if (tick == TOUR + 4) {
                    p.playSound(p, Sound.ENTITY_PHANTOM_FLAP, 0.5f, 0.6f);
                }
            } else {
                int k = tick - TOUR - FLY;
                double u = smooth(k / (double) DIVE);
                if (k == 3) {
                    openPad();
                }
                Vector pos = dive(u);
                cam = new Location(w, pos.getX(), pos.getY(), pos.getZ(), Arena.yaw(side), (float) (lastPitch * (1 - u)));
            }
            camera.teleport(cam);
            if (curtain != null) {
                curtain.teleport(curtainAt(cam));
            }
            p.teleport(cam.clone().subtract(0, EYE, 0));
            if (tick == TOUR + FLY + DIVE) {
                board(w);
            }
            return;
        }
        // La montée : la cabine et son siège glissent ensemble ; lui regarde où il veut
        int k = tick - TOUR - FLY - DIVE;
        if (k == 1) {
            for (Player o : others) {
                if (o.isOnline()) {
                    o.showPlayer(plugin, p); // on le voit dans sa cabine
                }
            }
            p.playSound(p, Sound.BLOCK_PISTON_EXTEND, 0.7f, 0.6f);
            p.playSound(p, Sound.ENTITY_MINECART_INSIDE, 0.3f, 0.7f);
        }
        if (k % 14 == 7) {
            w.playSound(pad().toLocation(w), Sound.BLOCK_LADDER_STEP, 0.6f, 0.6f);
        }
        double floor = Arena.BOTTOM + (Arena.SURFACE - Arena.BOTTOM) * smooth(k / (double) RISE);
        moveCabin(w, floor);
        moveSeat(new Location(w, arena.padX(lane) + 0.5, floor, arena.padZ(side) + 0.5));
        if (tick >= TOTAL) {
            finish();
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
                // Posés loin de l'arène, ils ont pu partir avec un tronçon qui finissait de se décharger : on les refait,
                // et son jeu les reçoit avant qu'on lui donne la caméra
                camera.remove();
                curtain.remove();
                setUpView(look(arena.world(), start(), center()));
                return false;
            }
            LOADED.remove(p.getUniqueId());
            viewing = true;
            waited = 0;
            Camera.hideHands(p, true);
            Camera.set(p, camera);
            Camera.fakeSpectator(p, true);
            chunks = chunks();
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
                loading.get(1).text(fr.slipers.xsmp.util.Text.mm("<gray>On attend les autres joueurs…"));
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

    /** Les tronçons de l'arène (décor compris) que son jeu doit recevoir : ceux dans sa distance de vue. */
    private long[] chunks() {
        int view = Math.min(p.getSendViewDistance() > 0 ? p.getSendViewDistance() : p.getViewDistance(), Math.max(2, p.getClientViewDistance())) - 1;
        int px = p.getLocation().getBlockX() >> 4;
        int pz = p.getLocation().getBlockZ() >> 4;
        int r = arena.reach();
        List<Long> list = new ArrayList<>();
        for (int x = (arena.cx - r) >> 4; x <= (arena.cx + r) >> 4; x++) {
            for (int z = (arena.cz - r) >> 4; z <= (arena.cz + r) >> 4; z++) {
                if ((x - px) * (x - px) + (z - pz) * (z - pz) < view * view) {
                    list.add(org.bukkit.Chunk.getChunkKey(x, z));
                }
            }
        }
        return list.stream().mapToLong(Long::longValue).toArray();
    }

    private static final float BAR_WIDTH = 0.3f;
    private static final float BAR_HEIGHT = 0.011f;

    private void loadingScreen() {
        panel("<white><bold>Chargement de l'arène", 0.042f, 0.085f);
        panel("<gray>" + arena.theme().label, 0.014f, 0.06f);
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
        loading.get(5).text(fr.slipers.xsmp.util.Text.mm("<#ff8fb8><bold>" + (int) percent + " %"));
    }

    /** Un texte de l'écran de chargement, devant le noir : {@code y} et l'échelle pour une caméra à 0,35 bloc. */
    private void panel(String mm, float y, float scale) {
        piece(d -> {
            d.text(fr.slipers.xsmp.util.Text.mm(mm));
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
        TextDisplay d = arena.world().spawn(curtainAt(camera.getLocation()), TextDisplay.class, e -> {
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

    /** Fin du duel : la caméra part de ses yeux, s'élève en regardant l'arène, et l'écran passe au noir. */
    void leave() {
        leaving = true;
        World w = arena.world();
        from = p.getEyeLocation();
        if (p.isInsideVehicle()) {
            p.leaveVehicle();
        }
        for (Player o : others) {
            o.hidePlayer(plugin, p);
        }
        p.setGameMode(GameMode.ADVENTURE);
        p.getInventory().clear();
        p.setAllowFlight(true);
        p.setFlying(true);
        p.setFlySpeed(0f);
        p.setFallDistance(0);
        camera = w.spawn(from, ItemDisplay.class, d -> {
            d.setVisibleByDefault(false);
            d.setPersistent(false);
            d.setTeleportDuration(0);
        });
        p.showEntity(plugin, camera);
        curtain = curtain(w, from, p);
        curtain.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::leaveStep, 1L, 1L);
    }

    /** Ampleur de l'envol : moins haut et moins loin s'il passerait dans un toit, un arbre ou un mur. */
    private double lift(Vector eye, Vector out) {
        for (double k : new double[]{1, 0.8, 0.6, 0.45, 0.3, 0.2}) {
            boolean free = true;
            for (int i = 1; i <= 24 && free; i++) {
                org.bukkit.Material m = bezier(eye, mid(eye, k), high(eye, out, k), i / 24.0).toLocation(arena.world()).getBlock().getType();
                free = !m.isOccluding() && !org.bukkit.Tag.LEAVES.isTagged(m) || m == org.bukkit.Material.BARRIER;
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

    private double lift;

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
        World w = arena.world();
        double u = Math.min(1, (tick - 2) / (double) (LEAVE - 6));
        // Il s'éloigne du centre en montant ; du centre même, il recule
        Vector out = from.toVector().subtract(center()).setY(0);
        if (out.lengthSquared() < 4) {
            out = from.getDirection().setY(0).multiply(-1);
        }
        out = out.lengthSquared() < 1.0e-4 ? forward().multiply(-1) : out.normalize();
        Vector eye = from.toVector();
        if (lift == 0) {
            lift = lift(eye, out);
        }
        Vector pos = bezier(eye, mid(eye, lift), high(eye, out, lift), smooth(u));
        Location to = look(w, pos, center().add(new Vector(0, 1, 0)));
        float turn = (float) smooth(u / 0.55);
        float yaw = from.getYaw() + wrap(to.getYaw() - from.getYaw()) * turn;
        float pitch = from.getPitch() + (to.getPitch() - from.getPitch()) * turn;
        Location cam = new Location(w, pos.getX(), pos.getY(), pos.getZ(), yaw, pitch);
        camera.teleport(cam);
        curtain.teleport(curtainAt(cam));
        p.teleport(cam.clone().subtract(0, EYE, 0));
        curtain.setBackgroundColor(Color.fromARGB((int) (255 * Math.max(0, Math.min(1, (u - 0.68) / 0.3))), 0, 0, 0));
    }

    private static float wrap(float a) {
        float r = a % 360f;
        return r >= 180f ? r - 360f : r < -180f ? r + 360f : r;
    }

    /** Au fond du puits : la caméra lui rend ses yeux, au même endroit et dans le même sens ; il s'assoit dans la cabine. */
    private void board(World w) {
        Location feet = new Location(w, arena.padX(lane) + 0.5, Arena.BOTTOM, arena.padZ(side) + 0.5, Arena.yaw(side), 0);
        p.teleport(feet);
        sit(feet);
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

    /** Siège invisible sous lui (il bouge la tête librement ; il ne peut pas en descendre). */
    private void sit(Location feet) {
        seat = feet.getWorld().spawn(feet.clone().add(0, SEAT, 0), ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setTeleportDuration(2);
        });
        RIDERS.add(p.getUniqueId());
        seat.addPassenger(p);
    }

    /** Déplace le siège sans le tourner : le jeu fait pivoter le passager d'autant que sa monture. */
    @SuppressWarnings("removal") // le seul moyen, sur cette version, de déplacer le siège avec le joueur dessus
    private void moveSeat(Location feet) {
        if (seat != null && seat.isValid()) {
            Location to = feet.clone().add(0, SEAT, 0);
            to.setRotation(seat.getYaw(), seat.getPitch());
            seat.teleport(to, TeleportFlag.EntityState.RETAIN_PASSENGERS);
        }
    }

    /** Descend du siège (sans rien changer à son regard). */
    private void stand() {
        RIDERS.remove(p.getUniqueId());
        if (seat != null) {
            seat.eject();
            seat.remove();
            seat = null;
        }
    }

    /** Remis exactement sur sa trappe, le regard là où il est. */
    private void land() {
        Location spawn = arena.spawn(side, lane);
        // Paper ignore désormais TeleportFlag.Relative.YAW/PITCH : on redonne son regard actuel
        spawn.setRotation(p.getYaw(), p.getPitch());
        p.teleport(spawn);
        p.setFallDistance(0);
    }

    private void openPad() {
        for (Block b : arena.pad(side, lane)) {
            b.setType(Material.AIR, false);
        }
        Location at = pad().toLocation(arena.world());
        arena.world().playSound(at, Sound.BLOCK_WOODEN_TRAPDOOR_OPEN, 1f, 0.7f);
        arena.world().playSound(at, Sound.BLOCK_PISTON_CONTRACT, 0.6f, 0.8f);
    }

    private void closePad() {
        for (Block b : arena.pad(side, lane)) {
            b.setType(Material.OAK_PLANKS, false);
        }
    }

    private void finish() {
        if (finished) {
            return;
        }
        finished = true;
        task.cancel();
        stand();
        closePad();
        clearDisplays();
        release();
        land();
        p.stopSound(Sound.ENTITY_MINECART_INSIDE);
        p.playSound(p, Sound.BLOCK_WOODEN_DOOR_CLOSE, 0.9f, 0.8f);
        p.playSound(p, Sound.BLOCK_ANVIL_LAND, 0.25f, 1.6f);
        if (done != null) {
            done.accept(p);
        }
    }

    private void release() {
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

    // ───────────────────────────── Entre deux manches ─────────────────────────────

    /** Fin de manche : projeté en l'air, porté au-dessus de l'arène, puis reposé sur sa trappe. */
    void relaunch(Consumer<Player> onDone) {
        this.done = onDone;
        World w = arena.world();
        if (p.getGameMode() == GameMode.SPECTATOR) {
            p.setGameMode(GameMode.ADVENTURE);
        }
        p.getInventory().clear();
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.leaveVehicle();
        Location from = p.getLocation();
        if (!w.equals(from.getWorld()) || !arena.inside(from) || from.getY() < Arena.SURFACE - 3) {
            from = arena.center(); // tombé, ou spectateur au-dessus du centre
        }
        launchFrom = from.toVector();
        // Tourné vers l'adversaire dès le décollage (il peut ensuite regarder où il veut pendant le vol)
        from.setRotation(Arena.yaw(side), 0);
        p.teleport(from);
        sit(from);
        w.spawnParticle(Particle.GUST_EMITTER_SMALL, from.clone().add(0, 0.2, 0), 1);
        w.playSound(from, Sound.ENTITY_WIND_CHARGE_WIND_BURST, 0.9f, 0.9f);
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::flyStep, 1L, 1L);
    }

    private void flyStep() {
        if (!p.isOnline() || seat == null || !seat.isValid()) {
            stop();
            return;
        }
        tick++;
        World w = arena.world();
        Vector pad = pad();
        Vector apex = launchFrom.clone().add(new Vector(0, 9, 0));
        Vector over = pad.clone().add(new Vector(0, 5, 0));
        Vector mid = apex.clone().add(over).multiply(0.5).add(new Vector(0, 5, 0));
        Vector pos;
        if (tick <= LAUNCH) {
            pos = launchFrom.clone().add(apex.clone().subtract(launchFrom).multiply(easeOut(tick / (double) LAUNCH)));
        } else if (tick <= LAUNCH + CARRY) {
            pos = bezier(apex, mid, over, smooth((tick - LAUNCH) / (double) CARRY));
        } else {
            pos = over.clone().add(pad.clone().subtract(over).multiply(smooth((tick - LAUNCH - CARRY) / (double) LAND)));
        }
        moveSeat(pos.toLocation(w));
        if (tick % 2 == 0 && tick < LAUNCH + CARRY) {
            w.spawnParticle(Particle.CLOUD, pos.toLocation(w), 2, 0.2, 0.1, 0.2, 0.01);
        }
        if (tick == LAUNCH) {
            p.playSound(p, Sound.ITEM_ELYTRA_FLYING, 0.2f, 1.6f);
        }
        if (tick == LAUNCH + CARRY) {
            p.stopSound(Sound.ITEM_ELYTRA_FLYING);
            p.playSound(p, Sound.ENTITY_BREEZE_LAND, 0.6f, 1.2f);
        }
        if (tick >= RELAUNCH) {
            finished = true;
            task.cancel();
            stand();
            land();
            w.spawnParticle(Particle.POOF, pad.toLocation(w), 8, 0.4, 0.05, 0.4, 0.02);
            if (done != null) {
                done.accept(p);
            }
        }
    }

    /** Arrêt en cours de route (déconnexion, duel annulé ou fini). */
    void stop() {
        if (finished) {
            return;
        }
        finished = true;
        if (task != null) {
            task.cancel();
        }
        stand();
        if (launchFrom == null && !leaving) {
            closePad();
        }
        clearDisplays();
        if (p.isOnline()) {
            release();
            p.stopSound(Sound.ENTITY_MINECART_INSIDE);
            p.stopSound(Sound.ITEM_ELYTRA_FLYING);
        }
    }

    private void clearDisplays() {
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
        cabin.forEach(Display::remove);
        cabin.clear();
    }

    // ───────────────────────────── Cabine en bois ─────────────────────────────

    /** La cabine : plancher, poteaux, cadre du haut, garde-corps et petit mur au fond (côté opposé à l'arène), lanterne. */
    private void buildCabin(World w) {
        Location at = new Location(w, arena.padX(lane) + 0.5, Arena.BOTTOM, arena.padZ(side) + 0.5, 0, 0);
        int back = -Arena.facing(side);
        float zBack = back < 0 ? -1.5f : 1.3f;
        part(w, at, "oak_planks", -1.5f, -0.3f, -1.5f, 3f, 0.3f, 3f);
        for (float x : new float[]{-1.5f, 1.3f}) {
            for (float z : new float[]{-1.5f, 1.3f}) {
                part(w, at, "stripped_oak_log", x, 0, z, 0.2f, 2.8f, 0.2f);
            }
        }
        for (float z : new float[]{-1.5f, 1.3f}) {
            part(w, at, "spruce_planks", -1.5f, 2.8f, z, 3f, 0.2f, 0.2f);
        }
        for (float x : new float[]{-1.5f, 1.3f}) {
            part(w, at, "spruce_planks", x, 2.8f, -1.5f, 0.2f, 0.2f, 3f);
            part(w, at, "stripped_spruce_log", x + 0.025f, 1.0f, -1.5f, 0.15f, 0.15f, 3f);
            part(w, at, "spruce_planks", x + 0.05f, 0f, -1.5f, 0.1f, 0.55f, 3f);
        }
        part(w, at, "stripped_spruce_log", -1.5f, 1.0f, zBack + 0.025f, 3f, 0.15f, 0.15f);
        part(w, at, "spruce_planks", -1.5f, 0f, zBack + 0.05f, 3f, 1.0f, 0.1f);
        // Lanterne au fond (pas au milieu : la caméra descend par là)
        part(w, at, "lantern[hanging=true]", -0.5f, 1.95f, back < 0 ? -1.3f : 0.3f, 1f, 1f, 1f);
    }

    private void part(World w, Location at, String block, float x, float y, float z, float sx, float sy, float sz) {
        BlockDisplay d = w.spawn(at, BlockDisplay.class, e -> {
            e.setBlock(Bukkit.createBlockData("minecraft:" + block));
            e.setPersistent(false);
            e.setTeleportDuration(2);
            e.setBrightness(new Display.Brightness(13, 15));
            e.setTransformation(new Transformation(new Vector3f(x, y, z), new Quaternionf(), new Vector3f(sx, sy, sz), new Quaternionf()));
        });
        cabin.add(d);
    }

    private void moveCabin(World w, double floorY) {
        Location at = new Location(w, arena.padX(lane) + 0.5, floorY, arena.padZ(side) + 0.5, 0, 0);
        for (BlockDisplay d : cabin) {
            d.teleport(at);
        }
    }
}
