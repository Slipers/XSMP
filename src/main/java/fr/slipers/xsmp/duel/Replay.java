package fr.slipers.xsmp.duel;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.gui.Camera;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.SpectralArrow;
import org.bukkit.entity.ThrowableProjectile;
import org.bukkit.entity.Trident;
import org.bukkit.entity.WindCharge;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Le ralenti du coup final. Pendant le combat, {@link Tape} garde les 4 dernières secondes : la place, le regard et
 * l'objet en main de chacun, ses coups, ce qui vole (flèches, potions...) et les explosions. Quand le duel se joue, les
 * joueurs et les spectateurs regardent, de côté, des copies (mannequins) rejouer les derniers instants : en vitesse
 * normale, puis de plus en plus lentement jusqu'au coup, qui passe au ralenti. Ensuite les feux d'artifice
 * ({@link Duels#finish}).
 * <p>
 * Les vrais joueurs ne bougent pas pendant ce temps (vol sans vitesse) et sont cachés ; tout ce qui est montré n'existe
 * que pour ceux qui regardent.
 */
final class Replay {

    /** Ce qu'on rejoue avant le coup, au plus (ticks enregistrés). */
    private static final int BEFORE = 30;
    /** Temps passé sur la dernière image, avant les feux d'artifice. */
    private static final int HOLD = 12;
    private static final double EYE = 1.62;

    // ───────────────────────────── Enregistrement ─────────────────────────────

    /** Un combattant à un instant. {@code hand} : le même objet d'une image à l'autre tant qu'il ne change pas. */
    record Stance(double x, double y, double z, float yaw, float pitch, float body, boolean sneak, ItemStack hand, boolean swing, boolean hurt) {
        Vector at() {
            return new Vector(x, y, z);
        }
    }

    /** Ce qui vole : une flèche (posée dans sa direction) ou un objet lancé. */
    record Shot(int entity, ItemStack item, boolean arrow, double x, double y, double z, Vector dir) {
    }

    static final class Frame {
        final Map<UUID, Stance> stances = new HashMap<>();
        final List<Shot> shots = new ArrayList<>();
        final List<Vector> booms = new ArrayList<>();
    }

    /** Les derniers instants du combat. */
    static final class Tape {
        private static final int KEEP = 80;
        private final ArrayDeque<Frame> frames = new ArrayDeque<>();
        /** Images enregistrées depuis le début (pour retrouver celle du coup). */
        private long recorded;
        private final Set<UUID> swings = new HashSet<>();
        private final Set<UUID> hurts = new HashSet<>();
        private final List<Vector> booms = new ArrayList<>();
        private final Map<UUID, ItemStack> hands = new HashMap<>();
        /** Armure et main gauche de chacun (relevées de temps en temps : le bot vaincu n'est plus là au moment du ralenti). */
        final Map<UUID, ItemStack[]> outfits = new HashMap<>();
        long killAt = -1;
        UUID victim;
        UUID killer;

        void clear() {
            frames.clear();
            swings.clear();
            hurts.clear();
            booms.clear();
            killAt = -1;
            victim = null;
            killer = null;
        }

        void swing(UUID id) {
            swings.add(id);
        }

        void hurt(UUID id) {
            hurts.add(id);
        }

        void boom(Location at) {
            booms.add(at.toVector());
        }

        /** Un joueur à terre (le dernier est le coup qui finit le duel) : entre la dernière image et la suivante. */
        void kill(UUID victim, UUID killer) {
            this.killAt = recorded;
            this.victim = victim;
            this.killer = killer;
        }

        void record(Match m) {
            Frame f = new Frame();
            World w = m.arena.world();
            for (UUID id : m.participants()) {
                LivingEntity e = m.isBot(id) ? (m.bot.present() ? m.bot.body() : null) : Bukkit.getPlayer(id);
                if (e == null || !m.alive.contains(id) || e.getWorld() != w) {
                    continue;
                }
                EntityEquipment eq = e.getEquipment();
                ItemStack hand = eq == null ? ItemStack.empty() : eq.getItemInMainHand();
                ItemStack before = hands.get(id);
                ItemStack keep = before != null && (before.isSimilar(hand) || before.isEmpty() && hand.isEmpty()) ? before : hand.clone();
                hands.put(id, keep);
                if (eq != null && (recorded % 10 == 0 || !outfits.containsKey(id))) {
                    outfits.put(id, new ItemStack[]{copy(eq.getHelmet()), copy(eq.getChestplate()), copy(eq.getLeggings()), copy(eq.getBoots()),
                            copy(eq.getItemInOffHand())});
                }
                Location l = e.getLocation();
                f.stances.put(id, new Stance(l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch(), e.getBodyYaw(),
                        e instanceof Player p && p.isSneaking(), keep, swings.remove(id), hurts.remove(id)));
            }
            swings.clear();
            hurts.clear();
            Location c = m.arena.center();
            for (Entity e : w.getNearbyEntities(c, m.arena.halfX + 10, 48, m.arena.halfZ + 10, x -> x instanceof Projectile && !(x instanceof FishHook))) {
                if (e instanceof AbstractArrow a && a.isInBlock()) {
                    continue; // plantée : elle est encore là, en vrai
                }
                ItemStack item;
                boolean arrow = false;
                if (e instanceof Trident t) {
                    item = t.getItemStack();
                } else if (e instanceof AbstractArrow) {
                    item = new ItemStack(e instanceof SpectralArrow ? Material.SPECTRAL_ARROW : Material.ARROW);
                    arrow = true;
                } else if (e instanceof ThrowableProjectile t) {
                    item = t.getItem();
                } else if (e instanceof WindCharge) {
                    item = new ItemStack(Material.WIND_CHARGE);
                } else {
                    continue;
                }
                Vector v = e.getVelocity();
                Location l = e.getLocation();
                f.shots.add(new Shot(e.getEntityId(), item, arrow, l.getX(), l.getY(), l.getZ(), v.lengthSquared() < 1.0e-6 ? new Vector(0, 0, 1) : v.normalize()));
            }
            f.booms.addAll(booms);
            booms.clear();
            frames.addLast(f);
            recorded++;
            if (frames.size() > KEEP) {
                frames.removeFirst();
            }
        }

        private static ItemStack copy(ItemStack i) {
            return i == null || i.isEmpty() ? null : i.clone();
        }

        /** Place du coup dans les images gardées (-1 : pas de coup, ou trop peu d'images). */
        int killIndex() {
            if (killAt < 0 || victim == null) {
                return -1;
            }
            long first = recorded - frames.size();
            long i = killAt - first;
            return i < 6 || i > frames.size() ? -1 : (int) i;
        }

        List<Frame> frames() {
            return new ArrayList<>(frames);
        }
    }

    // ───────────────────────────── Lecture ─────────────────────────────

    private final XSMPPlugin plugin;
    private final Match m;
    private final Runnable done;
    private final List<Frame> frames;
    private final int first;
    private final int last;
    private final int kill;
    private final UUID victim;
    private final UUID killer;
    /** La position de chacun à chaque image (la dernière connue quand il n'y est plus). */
    private final Map<UUID, Stance[]> track = new HashMap<>();
    private final Map<UUID, Mannequin> ghosts = new HashMap<>();
    /** Tout ce que le ralenti a fait apparaître : retiré à la fin quoi qu'il arrive. */
    private final List<Entity> spawned = new ArrayList<>();
    private final Map<Integer, ItemDisplay> flying = new HashMap<>();
    private final Map<UUID, ItemDisplay> cameras = new HashMap<>();
    /** Pour chaque spectateur du ralenti : ceux qu'on lui a cachés, et son vol d'avant. */
    private final Map<UUID, List<Entity>> hidden = new HashMap<>();
    private final Map<UUID, Object[]> flight = new HashMap<>();
    private final Map<UUID, ItemStack> shownHand = new HashMap<>();
    private final Map<UUID, Boolean> shownSneak = new HashMap<>();
    private BukkitTask task;
    private int tick;
    private int held;
    private double f;
    private boolean ended;
    private boolean victimGone;
    /** La caméra : décalage autour du point regardé, sens du lent tour, point regardé (lissé), recul. */
    private Vector offset;
    private double orbit;
    private Vector focus;
    private double slow;

    private Replay(XSMPPlugin plugin, Match m, Tape tape, int kill, Runnable done) {
        this.plugin = plugin;
        this.m = m;
        this.done = done;
        this.frames = tape.frames();
        this.kill = kill;
        this.first = Math.max(0, kill - BEFORE);
        this.last = frames.size() - 1;
        this.victim = tape.victim;
        Set<UUID> present = new LinkedHashSet<>();
        for (Frame fr : frames.subList(first, last + 1)) {
            present.addAll(fr.stances.keySet());
        }
        for (UUID id : present) {
            Stance[] s = new Stance[frames.size()];
            Stance known = null;
            for (int i = 0; i < frames.size(); i++) {
                Stance here = frames.get(i).stances.get(id);
                known = here != null ? here : known == null ? null : new Stance(known.x, known.y, known.z, known.yaw, known.pitch, known.body,
                        known.sneak, known.hand, false, false);
                s[i] = known;
            }
            // Avant sa première image : à sa première place
            Stance firstSeen = null;
            for (Stance x : s) {
                if (x != null) {
                    firstSeen = x;
                    break;
                }
            }
            for (int i = 0; i < s.length && s[i] == null; i++) {
                s[i] = firstSeen;
            }
            track.put(id, s);
        }
        this.killer = killerOf(tape.killer);
        tape.outfits.forEach((id, items) -> outfit.put(id, items));
    }

    private final Map<UUID, ItemStack[]> outfit = new HashMap<>();

    /** Le ralenti de ce duel, s'il y a de quoi (sinon null : on passe directement à la suite). */
    static Replay of(XSMPPlugin plugin, Match m, Tape tape, Runnable done) {
        int kill = tape.killIndex();
        if (kill < 0 || m.arena == null) {
            return null;
        }
        Replay r = new Replay(plugin, m, tape, kill, done);
        return r.track.containsKey(r.victim) ? r : null;
    }

    /** Le vainqueur du coup : celui qui l'a donné, sinon l'adversaire le plus proche de la victime. */
    private UUID killerOf(UUID given) {
        if (given != null && track.containsKey(given) && !given.equals(victim)) {
            return given;
        }
        int side = m.team(victim);
        Stance v = track.get(victim)[Math.max(0, kill - 1)];
        UUID best = null;
        double d = Double.MAX_VALUE;
        for (Map.Entry<UUID, Stance[]> e : track.entrySet()) {
            Stance s = e.getValue()[Math.max(0, kill - 1)];
            if (m.team(e.getKey()) == side || s == null || v == null) {
                continue;
            }
            double dd = s.at().distanceSquared(v.at());
            if (dd < d) {
                d = dd;
                best = e.getKey();
            }
        }
        return best;
    }

    void start() {
        World w = m.arena.world();
        f = first;
        // Les copies, là où elles commencent
        for (Map.Entry<UUID, Stance[]> e : track.entrySet()) {
            UUID id = e.getKey();
            Stance s = e.getValue()[first];
            if (s == null) {
                continue;
            }
            Mannequin g = w.spawn(new Location(w, s.x, s.y, s.z, s.yaw, s.pitch), Mannequin.class, x -> {
                x.setVisibleByDefault(false);
                x.setPersistent(false);
                x.setGravity(false);
                x.setImmovable(true);
                x.setInvulnerable(true);
                x.setSilent(true);
                x.setCollidable(false);
                x.setCanPickupItems(false);
                x.setDescription(null);
                x.setProfile(profile(id));
                x.customName(Text.mm("<white>" + Text.escape(m.name(id))));
                x.setCustomNameVisible(true);
                ItemStack[] o = outfit.get(id);
                if (o != null) {
                    EntityEquipment eq = x.getEquipment();
                    eq.setHelmet(o[0]);
                    eq.setChestplate(o[1]);
                    eq.setLeggings(o[2]);
                    eq.setBoots(o[3]);
                    eq.setItemInOffHand(o[4]);
                }
            });
            ghosts.put(id, g);
            spawned.add(g);
        }
        chooseCamera();
        Location cam = cameraAt();
        for (Player v : viewers()) {
            UUID vid = v.getUniqueId();
            flight.put(vid, new Object[]{v.getAllowFlight(), v.isFlying(), v.getFlySpeed()});
            v.setAllowFlight(true);
            v.setFlying(true);
            v.setFlySpeed(0f);
            List<Entity> hide = new ArrayList<>();
            for (UUID id : m.participants()) {
                Entity real = m.isBot(id) ? (m.bot.present() ? m.bot.body() : null) : Bukkit.getPlayer(id);
                if (real != null && real != v && v.canSee(real)) {
                    v.hideEntity(plugin, real);
                    hide.add(real);
                }
            }
            hidden.put(vid, hide);
            ghosts.values().forEach(g -> v.showEntity(plugin, g));
            ItemDisplay c = w.spawn(cam, ItemDisplay.class, d -> {
                d.setVisibleByDefault(false);
                d.setPersistent(false);
                d.setTeleportDuration(0);
            });
            spawned.add(c);
            v.showEntity(plugin, c);
            cameras.put(vid, c);
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::step, 1L, 1L);
    }

    private List<Player> viewers() {
        List<Player> list = new ArrayList<>();
        for (UUID id : m.humans()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) {
                list.add(p);
            }
        }
        for (UUID id : m.spectators) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) {
                list.add(p);
            }
        }
        return list;
    }

    private ResolvableProfile profile(UUID id) {
        if (m.isBot(id)) {
            return Bot.skin(m.bot.level);
        }
        Player p = Bukkit.getPlayer(id);
        return p != null ? ResolvableProfile.resolvableProfile(p.getPlayerProfile()) : Mannequin.defaultProfile();
    }

    private void step() {
        try {
            advance();
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Ralenti du duel : " + e);
            end(); // on passe directement à la suite
        }
    }

    private void advance() {
        if (ended) {
            return;
        }
        if (m.state == Match.State.ENDED || m.arena == null) {
            stop(); // fini autrement (forfait, arrêt) : rien à enchaîner
            return;
        }
        tick++;
        if (tick == 2) {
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
        if (tick < 4) {
            return; // leur jeu passe sur la caméra
        }
        double rel = f - kill;
        double speed = rel < -14 ? 1 : rel < -4 ? 1 - 0.75 * (rel + 14) / 10 : rel < 3 ? 0.25 : 0.5;
        slow += ((1 - speed) / 0.75 - slow) * 0.15;
        int before = (int) Math.floor(f);
        f = Math.min(last, f + speed);
        int now = (int) Math.floor(f);
        for (int i = before + 1; i <= now; i++) {
            events(i);
        }
        if (!victimGone && f >= kill + 2) {
            vanish();
        }
        pose();
        shots();
        Location cam = cameraAt();
        cameras.values().forEach(c -> c.teleport(cam));
        if (f >= last && ++held > HOLD) {
            end();
        }
    }

    /** Ce qui se passe à cette image : coups, blessures, explosions, et le coup final. */
    private void events(int i) {
        Frame fr = frames.get(i);
        for (Map.Entry<UUID, Stance> e : fr.stances.entrySet()) {
            Mannequin g = ghosts.get(e.getKey());
            if (g == null) {
                continue;
            }
            if (e.getValue().swing()) {
                g.swingMainHand();
            }
            if (e.getValue().hurt()) {
                g.playHurtAnimation(0);
                sound(g.getLocation(), Sound.ENTITY_PLAYER_HURT, 0.6f, slowPitch());
            }
        }
        for (Vector b : fr.booms) {
            Location at = b.toLocation(m.arena.world());
            for (Player v : viewers()) {
                v.spawnParticle(Particle.EXPLOSION_EMITTER, at, 1);
            }
            sound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, slowPitch());
        }
        if (i == kill) {
            Mannequin g = ghosts.get(victim);
            if (g != null) {
                g.playHurtAnimation(0);
                sound(g.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.6f);
                sound(g.getLocation(), Sound.ENTITY_PLAYER_HURT, 0.9f, 0.5f);
                for (Player v : viewers()) {
                    v.spawnParticle(Particle.CRIT, g.getLocation().add(0, 1.1, 0), 24, 0.3, 0.4, 0.3, 0.4);
                }
            }
        }
    }

    /** La victime s'efface, comme l'éclair du vrai coup. */
    private void vanish() {
        victimGone = true;
        Mannequin g = ghosts.remove(victim);
        if (g == null) {
            return;
        }
        Location at = g.getLocation();
        g.remove();
        for (Player v : viewers()) {
            v.spawnParticle(Particle.FLASH, at.clone().add(0, 1, 0), 1, 0, 0, 0, 0, org.bukkit.Color.WHITE);
            v.spawnParticle(Particle.CLOUD, at.clone().add(0, 1, 0), 30, 0.3, 0.6, 0.3, 0.05);
        }
        sound(at, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.35f, 1.3f);
    }

    private float slowPitch() {
        return (float) (1 - 0.45 * slow);
    }

    private void sound(Location at, Sound s, float volume, float pitch) {
        for (Player v : viewers()) {
            v.playSound(at, s, volume, pitch);
        }
    }

    /** Chacun à sa place, entre deux images. */
    private void pose() {
        int a = (int) Math.floor(f);
        int b = Math.min(last, a + 1);
        double t = f - a;
        for (Map.Entry<UUID, Mannequin> e : ghosts.entrySet()) {
            Stance[] s = track.get(e.getKey());
            Stance x = s[a];
            Stance y = s[b] == null ? x : s[b];
            if (x == null) {
                continue;
            }
            Mannequin g = e.getValue();
            float yaw = x.yaw + wrap(y.yaw - x.yaw) * (float) t;
            float pitch = x.pitch + (y.pitch - x.pitch) * (float) t;
            Location to = new Location(g.getWorld(), x.x + (y.x - x.x) * t, x.y + (y.y - x.y) * t, x.z + (y.z - x.z) * t, yaw, pitch);
            g.teleport(to);
            g.setRotation(yaw, pitch);
            g.setBodyYaw(x.body + wrap(y.body - x.body) * (float) t);
            if (shownHand.get(e.getKey()) != x.hand) {
                shownHand.put(e.getKey(), x.hand);
                g.getEquipment().setItemInMainHand(x.hand);
            }
            if (!Boolean.valueOf(x.sneak).equals(shownSneak.get(e.getKey()))) {
                shownSneak.put(e.getKey(), x.sneak);
                if (Mannequin.validPoses().contains(Pose.SNEAKING)) {
                    g.setPose(x.sneak ? Pose.SNEAKING : Pose.STANDING, true);
                }
            }
        }
    }

    /** Les flèches et objets lancés de cette image. */
    private void shots() {
        int a = (int) Math.floor(f);
        int b = Math.min(last, a + 1);
        double t = f - a;
        Map<Integer, Shot> next = new HashMap<>();
        frames.get(b).shots.forEach(s -> next.put(s.entity(), s));
        Set<Integer> seen = new HashSet<>();
        World w = m.arena.world();
        for (Shot s : frames.get(a).shots) {
            seen.add(s.entity());
            Shot n = next.getOrDefault(s.entity(), s);
            Location at = new Location(w, s.x() + (n.x() - s.x()) * t, s.y() + (n.y() - s.y()) * t, s.z() + (n.z() - s.z()) * t);
            ItemDisplay d = flying.get(s.entity());
            if (d == null) {
                d = w.spawn(at, ItemDisplay.class, x -> {
                    x.setVisibleByDefault(false);
                    x.setPersistent(false);
                    x.setItemStack(s.item());
                    if (s.arrow()) {
                        // L'image de la flèche est en biais (pointe en haut à droite) : redressée, puis tournée dans sa direction
                        Quaternionf q = new Quaternionf().rotationTo(new Vector3f(1, 0, 0), s.dir().toVector3f()).rotateZ((float) Math.toRadians(-45));
                        x.setTransformation(new Transformation(new Vector3f(), q, new Vector3f(0.7f, 0.7f, 0.7f), new Quaternionf()));
                    } else {
                        x.setBillboard(Display.Billboard.CENTER);
                        x.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(0.45f, 0.45f, 0.45f), new Quaternionf()));
                    }
                });
                for (Player v : viewers()) {
                    v.showEntity(plugin, d);
                }
                flying.put(s.entity(), d);
                spawned.add(d);
            } else {
                d.setTeleportDuration(1);
                d.teleport(at);
            }
        }
        flying.entrySet().removeIf(e -> {
            if (seen.contains(e.getKey())) {
                return false;
            }
            e.getValue().remove();
            return true;
        });
    }

    // ───────────────────────────── Caméra ─────────────────────────────

    /** Le point regardé : entre le vainqueur du coup et la victime, à hauteur de poitrine. */
    private Vector target(double at) {
        Vector v = place(victim, at);
        Vector k = killer == null ? null : place(killer, at);
        Vector c = k == null ? v : v.clone().add(k).multiply(0.5);
        return c.add(new Vector(0, 1.2, 0));
    }

    private Vector place(UUID id, double at) {
        Stance[] s = track.get(id);
        int a = (int) Math.floor(at);
        Stance x = s[Math.min(a, last)];
        Stance y = s[Math.min(last, a + 1)];
        if (x == null) {
            return y == null ? m.arena.center().toVector() : y.at();
        }
        if (y == null) {
            return x.at();
        }
        double t = at - a;
        return x.at().add(y.at().subtract(x.at()).multiply(t));
    }

    /**
     * De côté, à quelques blocs, assez haut : la première place d'où l'on voit les deux combattants sans mur ni arbre
     * devant, au début, au coup et à la fin.
     */
    private void chooseCamera() {
        Vector at = target(kill - 1);
        Vector v = place(victim, kill - 1);
        Vector k = killer == null ? null : place(killer, kill - 1);
        Vector line = k == null ? new Vector(0, 0, 1) : v.clone().subtract(k).setY(0);
        if (line.lengthSquared() < 0.04) {
            Stance s = track.get(victim)[Math.max(0, kill - 1)];
            line = new Location(null, 0, 0, 0, s.yaw, 0).getDirection().setY(0);
        }
        line.normalize();
        Vector side = new Vector(-line.getZ(), 0, line.getX());
        double best = Double.MAX_VALUE;
        for (double dist : new double[]{5.5, 4.4, 3.4}) {
            for (double angle : new double[]{0, 25, -25, 50, -50, 80, -80}) {
                for (int sign : new int[]{1, -1}) {
                    for (double h : new double[]{1.4, 2.4, 0.7}) {
                        Vector o = side.clone().multiply(sign).rotateAroundY(Math.toRadians(angle)).multiply(dist).setY(h);
                        double cost = blocked(o) * 10 + Math.abs(angle) / 40 + Math.abs(h - 1.4) + (5.5 - dist) * 0.6;
                        if (cost < best) {
                            best = cost;
                            offset = o;
                            orbit = -sign * Math.toRadians(20);
                        }
                    }
                }
            }
            if (best < 2) {
                break;
            }
        }
        if (best >= 10) {
            // Rien de dégagé : par au-dessus
            offset = side.clone().multiply(1.5).setY(6);
        }
        focus = target(first);
    }

    /** Obstacles entre cette place de la caméra et les combattants, au début, au coup et à la fin. */
    private int blocked(Vector o) {
        World w = m.arena.world();
        int n = 0;
        for (double at : new double[]{first, kill - 1, last}) {
            Vector cam = target(at).add(o);
            if (solid(w, cam)) {
                n += 3;
            }
            for (UUID id : new UUID[]{victim, killer}) {
                if (id != null) {
                    n += obstacles(w, cam, place(id, at).add(new Vector(0, EYE - 0.3, 0)));
                }
            }
        }
        return n;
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

    private static boolean solid(World w, Vector p) {
        Material mat = w.getBlockAt(p.getBlockX(), p.getBlockY(), p.getBlockZ()).getType();
        return mat != Material.BARRIER && (mat.isOccluding() || Tag.LEAVES.isTagged(mat));
    }

    /** La caméra suit le coup en douceur, tourne lentement et s'approche pendant le ralenti. */
    private Location cameraAt() {
        Vector t = target(f);
        focus = focus == null ? t : focus.add(t.subtract(focus).multiply(0.3));
        double u = (f - first) / Math.max(1, last - first);
        Vector o = offset.clone().rotateAroundY(orbit * u);
        Vector flat = o.clone().setY(0).multiply(1 - 0.2 * slow);
        Vector pos = focus.clone().add(flat).add(new Vector(0, o.getY(), 0));
        Location l = pos.toLocation(m.arena.world());
        l.setDirection(focus.clone().subtract(pos));
        return l;
    }

    private static float wrap(float a) {
        float r = a % 360f;
        return r >= 180f ? r - 360f : r < -180f ? r + 360f : r;
    }

    // ───────────────────────────── Fin ─────────────────────────────

    /** Fini : chacun retrouve ses yeux, puis la suite (feux d'artifice). */
    private void end() {
        stop();
        done.run();
    }

    /** Arrêt : tout disparaît, chacun retrouve ses yeux et son vol ; la suite n'est pas lancée. */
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
        ghosts.values().forEach(Entity::remove);
        ghosts.clear();
        flying.values().forEach(Entity::remove);
        flying.clear();
        spawned.forEach(Entity::remove);
        spawned.clear();
    }

    /** Ce spectateur s'en va (déconnecté, parti) : il retrouve ses yeux. */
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
