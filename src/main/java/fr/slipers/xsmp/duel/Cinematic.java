package fr.slipers.xsmp.duel;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.gui.CameraFlight;
import io.papermc.paper.entity.TeleportFlag;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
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
 * L'arrivée dans l'arène, façon hub de PvP. Le chargement, le noir et le retour au menu sont ceux de tous les jeux (voir
 * {@link CameraFlight}) ; ici, le noir s'efface sur un survol : la caméra part de haut et de loin, fait le tour de l'arène,
 * plonge par la trappe de son ascenseur (qui s'ouvre) jusqu'à la cabine en bois au fond du puits. Là, le joueur retrouve ses
 * yeux, assis sur un siège invisible : la cabine monte en douceur jusqu'au sol de l'arène, et il peut regarder autour de lui
 * pendant la montée.
 * <p>
 * Entre deux manches ({@link #relaunch}) : il est projeté en l'air, porté dans les airs et reposé sur sa trappe.
 */
final class Cinematic extends CameraFlight {

    /** Tour complet autour de l'arène, pour la présenter (6,5 s). */
    static final int TOUR = 130;
    static final int FLY = 56;
    static final int DIVE = 24;
    static final int RISE = 70;
    static final int TOTAL = TOUR + FLY + DIVE + RISE;
    static final int LAUNCH = 14;
    static final int CARRY = 34;
    static final int LAND = 14;
    static final int RELAUNCH = LAUNCH + CARRY + LAND;
    /** Le jeu assoit un joueur 0,6 bloc sous le point d'attache de sa monture : le siège est donc 0,6 au-dessus des pieds. */
    private static final double SEAT = 0.6;

    /** Joueurs assis sur un siège de l'ascenseur ou du vol (on ne peut pas en descendre). */
    private static final Set<UUID> RIDERS = ConcurrentHashMap.newKeySet();

    static boolean riding(UUID id) {
        return RIDERS.contains(id);
    }

    private final Arena arena;
    private final int side;
    private final int lane;
    private final List<BlockDisplay> cabin = new ArrayList<>();
    private ItemDisplay seat;
    private float lastPitch;
    private Vector launchFrom;

    Cinematic(XSMPPlugin plugin, Player p, Arena arena, int side, int lane, List<Player> others) {
        this(plugin, p, arena, side, lane, others, List.of());
    }

    /** {@code group} : les survols du duel, qui s'attendent à la fin du chargement. */
    Cinematic(XSMPPlugin plugin, Player p, Arena arena, int side, int lane, List<Player> others, List<Cinematic> group) {
        super(plugin, p, others, group);
        this.arena = arena;
        this.side = side;
        this.lane = lane;
    }

    // ───────────────────────────── Points du trajet ─────────────────────────────

    @Override
    protected Vector center() {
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
    @Override
    protected Vector start() {
        return around(0);
    }

    /** Le point du tour après avoir tourné de {@code angle} autour du centre. */
    private Vector around(double angle) {
        double[] t = tour(arena);
        double a = Math.atan2(24, -44) + angle;
        return center().add(forward().multiply(Math.cos(a) * t[0])).add(lateral().multiply(Math.sin(a) * t[0])).add(new Vector(0, t[1], 0));
    }

    /** Rayon et hauteur du tour (voir {@link #circle}), cherchés une seule fois par arène. */
    static double[] tour(Arena arena) {
        if (arena.tour == null) {
            double k = arena.camera();
            arena.tour = circle(arena.world(), arena.center().toVector(), 50 * k, Math.max(9, 30 * k));
        }
        return arena.tour;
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

    private static double easeOut(double t) {
        t = Math.max(0, Math.min(1, t));
        return 1 - (1 - t) * (1 - t);
    }

    // ───────────────────────────── Arrivée ─────────────────────────────

    @Override
    protected World world() {
        return arena.world();
    }

    @Override
    protected String[] title() {
        return new String[]{"Chargement de l'arène", arena.theme().label};
    }

    /** L'arène, décor compris. */
    @Override
    protected long[] area() {
        int r = arena.reach();
        List<Long> list = new ArrayList<>();
        for (int x = (arena.cx - r) >> 4; x <= (arena.cx + r) >> 4; x++) {
            for (int z = (arena.cz - r) >> 4; z <= (arena.cz + r) >> 4; z++) {
                list.add(Chunk.getChunkKey(x, z));
            }
        }
        return list.stream().mapToLong(Long::longValue).toArray();
    }

    @Override
    public void start(int percent, Consumer<Player> onDone) {
        super.start(percent, onDone);
        buildCabin(arena.world());
    }

    @Override
    protected void begun() {
        p.playSound(p, Sound.ITEM_ELYTRA_FLYING, 0.25f, 1.4f);
        p.playSound(p, arena.theme().arrival, 0.8f, 0.8f);
    }

    /** Dans la cabine, c'est le siège qui le porte. */
    @Override
    protected boolean lost() {
        return camera == null && seat == null;
    }

    @Override
    protected void frame(int tick) {
        World w = arena.world();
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
            move(cam);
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

    /** Au fond du puits : la caméra lui rend ses yeux, au même endroit et dans le même sens ; il s'assoit dans la cabine. */
    private void board(World w) {
        Location feet = new Location(w, arena.padX(lane) + 0.5, Arena.BOTTOM, arena.padZ(side) + 0.5, Arena.yaw(side), 0);
        p.teleport(feet);
        sit(feet);
        eyes();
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

    @Override
    protected void dropped() {
        stand();
        if (launchFrom == null && !leaving) {
            closePad();
        }
        if (p.isOnline()) {
            p.stopSound(Sound.ENTITY_MINECART_INSIDE);
        }
    }

    @Override
    protected void clearDisplays() {
        super.clearDisplays();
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
