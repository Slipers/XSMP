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
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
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
 * Entre deux manches ({@link #relaunch}) : il est projeté en l'air, porté dans les airs et reposé sur sa trappe.
 */
final class Cinematic {

    /** Recul de la caméra du menu, au lobby, avant le départ (en ticks). */
    static final int DEPART = 18;
    static final int FLY = 64;
    static final int DIVE = 24;
    static final int RISE = 70;
    static final int TOTAL = FLY + DIVE + RISE;
    /** Attente maximale du chargement de l'arène par le jeu du joueur, avant le survol. */
    static final int LOAD_WAIT = 60;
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
    private float lastPitch;
    private Consumer<Player> done;
    private boolean finished;
    private Vector launchFrom;

    Cinematic(XSMPPlugin plugin, Player p, Arena arena, int side, int lane, List<Player> others) {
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

    private Vector start() {
        return center().add(forward().multiply(-44)).add(lateral().multiply(24)).add(new Vector(0, 30, 0));
    }

    private Vector control() {
        return center().add(forward().multiply(-18)).add(lateral().multiply(9)).add(new Vector(0, 22, 0));
    }

    /** Au-dessus de la trappe, un peu en arrière : on la regarde de haut avant d'y plonger. */
    private Vector above() {
        return pad().add(forward().multiply(-4)).add(new Vector(0, 9, 0));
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

    void start(Consumer<Player> onDone) {
        this.done = onDone;
        World w = arena.world();
        for (Player o : others) {
            o.hidePlayer(plugin, p);
        }
        Location first = look(w, start(), center());
        LOADED.remove(p.getUniqueId());
        p.teleport(first.clone().subtract(0, EYE, 0));
        p.setGameMode(GameMode.ADVENTURE);
        p.getInventory().clear();
        p.setAllowFlight(true);
        p.setFlying(true);
        p.setFlySpeed(0f);
        p.setFallDistance(0);
        camera = w.spawn(first, ItemDisplay.class, d -> {
            d.setVisibleByDefault(false);
            d.setPersistent(false);
            d.setTeleportDuration(0);
        });
        p.showEntity(plugin, camera);
        // Encore noir : la suite du fondu commencé au lobby
        curtain = curtain(w, first, p);
        buildCabin(w);
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::step, 1L, 1L);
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
            if (!LOADED.contains(p.getUniqueId()) && ++waited < LOAD_WAIT) {
                return;
            }
            started = true;
            LOADED.remove(p.getUniqueId());
            p.playSound(p, Sound.ITEM_ELYTRA_FLYING, 0.25f, 1.4f);
            p.playSound(p, arena.theme().arrival, 0.8f, 0.8f);
        }
        tick++;
        World w = arena.world();
        if (tick == 1) {
            Camera.hideHands(p, true);
            Camera.set(p, camera);
            Camera.fakeSpectator(p, true);
            camera.setTeleportDuration(2);
            if (curtain != null) {
                curtain.setTeleportDuration(2);
            }
        }
        if (tick % 20 == 0 && tick < FLY + DIVE) {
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
        if (tick <= FLY + DIVE) {
            Location cam;
            if (tick <= FLY) {
                double t = tick / (double) FLY;
                Vector pos = bezier(start(), control(), above(), smooth(t));
                Vector target = center().clone().multiply(1 - smooth((t - 0.35) / 0.65)).add(pad().multiply(smooth((t - 0.35) / 0.65)));
                cam = look(w, pos, target);
                lastPitch = cam.getPitch();
                if (tick == FLY / 2) {
                    p.playSound(p, Sound.ENTITY_PHANTOM_FLAP, 0.5f, 0.6f);
                }
            } else {
                int k = tick - FLY;
                double u = smooth(k / (double) DIVE);
                if (k == 3) {
                    openPad();
                }
                Vector pos = bezier(above(), pad().add(new Vector(0, 3, 0)), eyeAt(Arena.BOTTOM), u);
                cam = new Location(w, pos.getX(), pos.getY(), pos.getZ(), Arena.yaw(side), (float) (lastPitch * (1 - u)));
            }
            camera.teleport(cam);
            if (curtain != null) {
                curtain.teleport(curtainAt(cam));
            }
            p.teleport(cam.clone().subtract(0, EYE, 0));
            if (tick == FLY + DIVE) {
                board(w);
            }
            return;
        }
        // La montée : la cabine et son siège glissent ensemble ; lui regarde où il veut
        int k = tick - FLY - DIVE;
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

    @SuppressWarnings("removal") // le seul moyen, sur cette version, de déplacer le siège avec le joueur dessus
    private void moveSeat(Location feet) {
        if (seat != null && seat.isValid()) {
            seat.teleport(feet.clone().add(0, SEAT, 0), TeleportFlag.EntityState.RETAIN_PASSENGERS);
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
    @SuppressWarnings("removal") // rotation relative : sa tête ne bouge pas
    private void land() {
        Location spawn = arena.spawn(side, lane);
        spawn.setYaw(0);
        spawn.setPitch(0);
        p.teleport(spawn, TeleportFlag.Relative.YAW, TeleportFlag.Relative.PITCH);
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
        if (launchFrom == null) {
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
