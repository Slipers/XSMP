package fr.slipers.xsmp.duel;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.gui.Camera;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Le coup final au ralenti, en direct. Au moment même du dernier coup, les combattants sont figés (des copies à leur
 * place, les vrais cachés), la caméra sort de leurs yeux et se place de côté, et le coup se termine au ralenti : le
 * perdant est projeté, retombe lentement et s'écroule. Personne ne peut rien faire pendant ce temps.
 * <p>
 * Seuls les joueurs du duel et ses spectateurs le voient : le temps du serveur n'est pas touché, le reste du lobby joue
 * normalement.
 */
final class FinalBlow {

    /** Les copies (statues et corps du perdant). */
    static final String TAG = "xsmp_corps";

    /** Vitesse du ralenti (1 = normal). */
    private static final double SLOW = 0.2;
    /** Ticks : la caméra sort des yeux ; le perdant s'écroule une fois au sol (au plus tard) ; la fin après sa chute. */
    private static final int OUT = 20;
    private static final int DIES = 62;
    private static final int AFTER = 26;
    private static final int END = DIES + AFTER;
    private static final double EYE = 1.62;

    /** Le perdant juste avant de passer spectateur : où il était, d'où venait le coup, son apparence. */
    record Fall(UUID id, Location at, Vector push, ResolvableProfile profile, Component name, ItemStack[] outfit) {

        static Fall of(UUID id, LivingEntity body, ResolvableProfile profile, Component name, Location from) {
            Location at = body.getLocation();
            Vector push = new Vector(0, 0.3, 0);
            if (from != null && from.getWorld() == at.getWorld()) {
                Vector away = at.toVector().subtract(from.toVector()).setY(0);
                if (away.lengthSquared() > 1.0E-4) {
                    push = away.normalize().multiply(0.75).setY(0.45);
                }
            }
            return new Fall(id, at, push, profile, name, FinalBlow.outfit(body));
        }
    }

    private final XSMPPlugin plugin;
    private final Match match;
    private final Fall fall;
    private final UUID killer;
    private final Runnable then;
    private final Map<UUID, Mannequin> statues = new HashMap<>();
    private final List<Entity> spawned = new ArrayList<>();
    private final Map<UUID, ItemDisplay> cameras = new HashMap<>();
    /** D'où part la caméra de chacun : ses yeux. */
    private final Map<UUID, Location> eyes = new HashMap<>();
    private final Map<UUID, List<Entity>> hidden = new HashMap<>();
    private final Map<UUID, Object[]> flight = new HashMap<>();
    private Mannequin corpse;
    private Vector pos;
    private Vector vel;
    private Vector focus;
    private Vector offset;
    private double orbit;
    private BukkitTask task;
    private int tick;
    private int diedAt = -1;
    private boolean landed;
    private boolean ended;

    FinalBlow(XSMPPlugin plugin, Match match, Fall fall, UUID killer, Runnable then) {
        this.plugin = plugin;
        this.match = match;
        this.fall = fall;
        this.killer = killer;
        this.then = then;
    }

    private static ItemStack[] outfit(LivingEntity body) {
        EntityEquipment eq = body.getEquipment();
        if (eq == null) {
            return new ItemStack[6];
        }
        return new ItemStack[]{copy(eq.getHelmet()), copy(eq.getChestplate()), copy(eq.getLeggings()), copy(eq.getBoots()),
                copy(eq.getItemInMainHand()), copy(eq.getItemInOffHand())};
    }

    private static ItemStack copy(ItemStack item) {
        return item == null || item.isEmpty() ? null : item.clone();
    }

    void start() {
        World w = fall.at().getWorld();
        // Les combattants encore debout, figés là où ils sont
        for (UUID id : match.participants()) {
            if (id.equals(fall.id())) {
                continue;
            }
            LivingEntity real = body(id);
            if (real == null || !real.isValid() || real.getWorld() != w) {
                continue;
            }
            Location at = real.getLocation();
            if (id.equals(killer)) {
                Vector look = fall.at().toVector().subtract(at.toVector());
                if (look.lengthSquared() > 1.0E-4) {
                    at.setDirection(look);
                    at.setPitch(Math.max(-30, Math.min(30, at.getPitch())));
                }
            }
            ResolvableProfile profile = real instanceof Player p ? ResolvableProfile.resolvableProfile(p.getPlayerProfile()) : Bot.skin(match.bot.level);
            Mannequin s = copyOf(at, profile, Text.mm("<white>" + Text.escape(match.name(id))), outfit(real), real.getHealth() + real.getAbsorptionAmount());
            s.setGravity(false);
            statues.put(id, s);
        }
        // Le perdant, tel qu'il était au moment du coup
        corpse = copyOf(fall.at(), fall.profile(), fall.name(), fall.outfit(), 0);
        corpse.setGravity(false);
        pos = fall.at().toVector();
        vel = fall.push().clone();
        chooseCamera(w);
        Location side = cameraAt(0);
        for (Player v : viewers()) {
            UUID vid = v.getUniqueId();
            flight.put(vid, new Object[]{v.getAllowFlight(), v.isFlying(), v.getFlySpeed()});
            v.setAllowFlight(true);
            v.setFlying(true);
            v.setFlySpeed(0f);
            List<Entity> hide = new ArrayList<>();
            for (UUID id : match.participants()) {
                Entity real = body(id);
                if (real != null && real != v && v.canSee(real)) {
                    v.hideEntity(plugin, real);
                    hide.add(real);
                }
            }
            hidden.put(vid, hide);
            statues.values().forEach(s -> v.showEntity(plugin, s));
            v.showEntity(plugin, corpse);
            // Ses yeux (le perdant : là où il était au moment du coup)
            Location eye = vid.equals(fall.id()) ? fall.at().clone().add(0, EYE, 0) : v.getEyeLocation();
            if (eye.getWorld() != w || eye.distanceSquared(side) > 60 * 60) {
                eye = side;
            }
            eyes.put(vid, eye);
            Location from = eye;
            ItemDisplay c = w.spawn(from, ItemDisplay.class, d -> {
                d.setVisibleByDefault(false);
                d.setPersistent(false);
                d.setTeleportDuration(0);
            });
            spawned.add(c);
            v.showEntity(plugin, c);
            cameras.put(vid, c);
            v.playSound(v, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.6f);
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::step, 1L, 1L);
    }

    private Mannequin copyOf(Location at, ResolvableProfile profile, Component name, ItemStack[] o, double health) {
        Mannequin m = at.getWorld().spawn(at, Mannequin.class, x -> {
            x.setVisibleByDefault(false);
            x.setPersistent(false);
            x.addScoreboardTag(TAG);
            x.setInvulnerable(true);
            x.setSilent(true);
            x.setCollidable(false);
            x.setCanPickupItems(false);
            x.setProfile(profile);
            x.customName(name);
            x.setCustomNameVisible(true);
            x.setDescription(match.duels.heartsShown() ? Text.mm("<white>" + (int) Math.ceil(health) + " <red>❤") : null);
            // Le coup de bras se voit au ralenti
            x.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, PotionEffect.INFINITE_DURATION, 4, false, false, false));
            EntityEquipment eq = x.getEquipment();
            eq.setHelmet(o[0]);
            eq.setChestplate(o[1]);
            eq.setLeggings(o[2]);
            eq.setBoots(o[3]);
            eq.setItemInMainHand(o[4]);
            eq.setItemInOffHand(o[5]);
        });
        spawned.add(m);
        return m;
    }

    private LivingEntity body(UUID id) {
        if (match.isBot(id)) {
            return match.bot != null && match.bot.present() ? match.bot.body() : null;
        }
        return Bukkit.getPlayer(id);
    }

    private List<Player> viewers() {
        List<Player> list = new ArrayList<>();
        for (UUID id : match.humans()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) {
                list.add(p);
            }
        }
        for (UUID id : match.spectators) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline() && !list.contains(p)) {
                list.add(p);
            }
        }
        return list;
    }

    private void step() {
        try {
            advance();
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Coup final au ralenti : " + e);
            end();
        }
    }

    private void advance() {
        if (ended) {
            return;
        }
        if (match.state == Match.State.ENDED) {
            stop(); // fini autrement (forfait, arrêt) : rien à enchaîner
            return;
        }
        tick++;
        World w = fall.at().getWorld();
        if (tick == 1) {
            for (Map.Entry<UUID, ItemDisplay> e : cameras.entrySet()) {
                Player v = Bukkit.getPlayer(e.getKey());
                if (v != null) {
                    Camera.hideHands(v, true);
                    Camera.set(v, e.getValue());
                    Camera.fakeSpectator(v, true);
                    e.getValue().setTeleportDuration(2);
                }
            }
        }
        if (tick == 2) {
            // Le coup : le bras du vainqueur, le perdant touché
            Mannequin k = killer == null ? null : statues.get(killer);
            if (k != null) {
                k.swingMainHand();
            }
            corpse.playHurtAnimation(0);
            w.spawnParticle(Particle.CRIT, fall.at().clone().add(0, 1.1, 0), 40, 0.3, 0.5, 0.3, 0.35);
        }
        if (tick >= 2 && diedAt < 0) {
            fly(w);
        }
        if (diedAt < 0 && (tick >= DIES || landed && tick >= 22)) {
            diedAt = tick;
            corpse.setInvulnerable(false);
            corpse.setHealth(0); // il s'écroule comme dans le jeu
            for (Player v : viewers()) {
                v.playSound(corpse.getLocation(), Sound.ENTITY_PLAYER_DEATH, 0.8f, 0.6f);
            }
        }
        if (diedAt > 0 && tick == diedAt + 18) {
            w.spawnParticle(Particle.FLASH, pos.toLocation(w).add(0, 0.8, 0), 1, 0, 0, 0, 0, Color.WHITE);
            w.spawnParticle(Particle.CLOUD, pos.toLocation(w).add(0, 0.6, 0), 14, 0.25, 0.3, 0.25, 0.02);
        }
        Location cam = cameraAt(tick);
        for (Map.Entry<UUID, ItemDisplay> e : cameras.entrySet()) {
            Location c = cam;
            if (tick < OUT) {
                // Sort des yeux vers la place de côté
                double t = ease(tick / (double) OUT);
                Location from = eyes.get(e.getKey());
                Vector p = from.toVector().add(cam.toVector().subtract(from.toVector()).multiply(t));
                c = p.toLocation(cam.getWorld());
                c.setDirection(focus.clone().subtract(p));
            }
            e.getValue().teleport(c);
        }
        if (diedAt > 0 && tick >= diedAt + AFTER || tick >= END) {
            end();
        }
    }

    /** La chute du perdant au ralenti : élan du coup, pesanteur, sol et murs. */
    private void fly(World w) {
        Vector next = pos.clone().add(new Vector(vel.getX(), 0, vel.getZ()).multiply(SLOW));
        if (solid(w, next.clone().add(new Vector(0, 0.2, 0))) || solid(w, next.clone().add(new Vector(0, 1.2, 0)))) {
            next = pos.clone();
            vel.setX(0).setZ(0);
        }
        double y = next.getY() + vel.getY() * SLOW;
        if (vel.getY() <= 0 && ground(w, new Vector(next.getX(), y, next.getZ()))) {
            y = Math.floor(y) + 1;
            vel.setY(0);
            landed = true;
            vel.setX(vel.getX() * Math.pow(0.6, SLOW)).setZ(vel.getZ() * Math.pow(0.6, SLOW));
        } else {
            vel.setY((vel.getY() - 0.08 * SLOW) * Math.pow(0.98, SLOW));
        }
        vel.setX(vel.getX() * Math.pow(0.91, SLOW)).setZ(vel.getZ() * Math.pow(0.91, SLOW));
        next.setY(Math.max(y, fall.at().getY() - 12));
        pos = next;
        Location l = pos.toLocation(w);
        l.setYaw(fall.at().getYaw());
        l.setPitch(fall.at().getPitch());
        corpse.teleport(l);
    }

    private static double ease(double t) {
        return t * t * (3 - 2 * t);
    }

    // ───────────────────────────── Caméra ─────────────────────────────

    private Vector killerAt() {
        Mannequin k = killer == null ? null : statues.get(killer);
        return k == null ? null : k.getLocation().toVector();
    }

    /** Le point regardé : entre le vainqueur du coup et le perdant, à hauteur de poitrine. */
    private Vector target() {
        Vector k = killerAt();
        Vector c = k == null ? pos.clone() : pos.clone().add(k).multiply(0.5);
        return c.add(new Vector(0, 1.1, 0));
    }

    /** De côté, à quelques blocs : la première place d'où l'on voit les deux sans mur devant. */
    private void chooseCamera(World w) {
        Vector at = target();
        Vector k = killerAt();
        Vector line = k == null ? fall.push().clone().setY(0) : pos.clone().subtract(k).setY(0);
        if (line.lengthSquared() < 0.04) {
            line = new Location(null, 0, 0, 0, fall.at().getYaw(), 0).getDirection().setY(0);
        }
        line.normalize();
        Vector side = new Vector(-line.getZ(), 0, line.getX());
        double best = Double.MAX_VALUE;
        for (double dist : new double[]{5.5, 4.4, 3.4}) {
            for (double angle : new double[]{0, 25, -25, 50, -50, 80, -80}) {
                for (int sign : new int[]{1, -1}) {
                    for (double h : new double[]{1.2, 2.2, 0.6}) {
                        Vector o = side.clone().multiply(sign).rotateAroundY(Math.toRadians(angle)).multiply(dist).setY(h);
                        Vector cam = at.clone().add(o);
                        int blocked = solid(w, cam) ? 3 : 0;
                        blocked += obstacles(w, cam, pos.clone().add(new Vector(0, 1.2, 0)));
                        if (k != null) {
                            blocked += obstacles(w, cam, k.clone().add(new Vector(0, 1.2, 0)));
                        }
                        // Du côté où le perdant part : on le voit voler
                        double cost = blocked * 10 + Math.abs(angle) / 40 + Math.abs(h - 1.2) + (5.5 - dist) * 0.6;
                        if (cost < best) {
                            best = cost;
                            offset = o;
                            orbit = -sign * Math.toRadians(22);
                        }
                    }
                }
            }
            if (best < 2) {
                break;
            }
        }
        if (best >= 10) {
            offset = side.clone().multiply(1.5).setY(6); // rien de dégagé : par au-dessus
        }
        focus = at;
    }

    private static int obstacles(World w, Vector from, Vector to) {
        Vector d = to.clone().subtract(from);
        int steps = (int) Math.ceil(d.length() / 0.5);
        int n = 0;
        for (int i = 1; i < steps; i++) {
            if (solid(w, from.clone().add(d.clone().multiply(i / (double) steps)))) {
                n++;
            }
        }
        return n;
    }

    /** Le sol sous ses pieds (dalles, tapis... compris). */
    private static boolean ground(World w, Vector p) {
        return w.getBlockAt(p.getBlockX(), p.getBlockY(), p.getBlockZ()).getType().isSolid();
    }

    private static boolean solid(World w, Vector p) {
        Material mat = w.getBlockAt(p.getBlockX(), p.getBlockY(), p.getBlockZ()).getType();
        return mat != Material.BARRIER && (mat.isOccluding() || Tag.LEAVES.isTagged(mat));
    }

    /** La place de côté : suit le coup en douceur, tourne lentement et s'approche un peu. */
    private Location cameraAt(int t) {
        Vector aim = target();
        focus = focus == null ? aim : focus.add(aim.subtract(focus).multiply(0.15));
        double u = Math.min(1, t / (double) END);
        Vector o = offset.clone().rotateAroundY(orbit * u);
        Vector flat = o.clone().setY(0).multiply(1 - 0.18 * u);
        Vector p = focus.clone().add(flat).add(new Vector(0, o.getY(), 0));
        Location l = p.toLocation(fall.at().getWorld());
        l.setDirection(focus.clone().subtract(p));
        return l;
    }

    // ───────────────────────────── Fin ─────────────────────────────

    /** Là où le perdant est tombé. */
    Location where() {
        return pos == null ? fall.at() : pos.toLocation(fall.at().getWorld());
    }

    /** Fini : chacun retrouve ses yeux, puis la suite (feux d'artifice). */
    private void end() {
        stop();
        then.run();
    }

    /** Arrêt : tout disparaît, chacun retrouve ses yeux ; la suite n'est pas lancée. */
    void stop() {
        if (ended) {
            return;
        }
        ended = true;
        if (task != null) {
            task.cancel();
        }
        for (UUID id : List.copyOf(cameras.keySet())) {
            release(id);
        }
        spawned.forEach(e -> {
            if (e.isValid()) {
                e.remove();
            }
        });
        spawned.clear();
        statues.clear();
    }

    /** Ce joueur s'en va (déconnecté, parti) : il retrouve ses yeux. */
    void release(UUID id) {
        ItemDisplay c = cameras.remove(id);
        if (c != null) {
            c.remove();
        }
        Player v = Bukkit.getPlayer(id);
        List<Entity> hide = hidden.remove(id);
        Object[] fl = flight.remove(id);
        if (v == null || !v.isOnline()) {
            return;
        }
        Camera.set(v, v);
        Camera.fakeSpectator(v, false);
        Camera.hideHands(v, false);
        if (fl != null) {
            v.setFlySpeed((Float) fl[2]);
            v.setAllowFlight((Boolean) fl[0]);
            v.setFlying((Boolean) fl[0] && (Boolean) fl[1]);
        }
        if (hide != null) {
            for (Entity e : hide) {
                if (e.isValid()) {
                    v.showEntity(plugin, e);
                }
            }
        }
    }
}
