package fr.slipers.xsmp.cosmetic;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.gui.Camera;
import fr.slipers.xsmp.rig.Anims;
import fr.slipers.xsmp.rig.Avatar;
import fr.slipers.xsmp.rig.EmoteAnims;
import fr.slipers.xsmp.rig.Frame;
import fr.slipers.xsmp.rig.Rig;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Les émotes. S'asseoir : le joueur s'assoit pour de vrai (par terre, ou sur un escalier d'un clic main vide) et garde sa
 * vue. Les autres : son corps laisse la place à un double animé qui a son skin, et sa caméra passe devant lui. Bouger,
 * s'accroupir ou prendre un coup y met fin.
 */
public final class Emotes implements Listener {

    /** Étiquette du siège : voir {@link #seated}. */
    static final String SEAT = "xsmp_siege";
    /** Hauteur du bassin d'un joueur assis au-dessus de ses pieds. */
    private static final double PELVIS = 0.6;
    /** Ticks pour que la caméra passe devant lui, puis pour qu'elle revienne. */
    private static final int OUT = 16;
    private static final int BACK = 7;

    private static final class Act {
        final Player player;
        final Emote emote;
        /** Où il était : il y revient à la fin. */
        final Location home;
        final ItemDisplay seat;
        Rig rig;
        ItemDisplay camera;
        boolean filming;
        int tick;
        /** Depuis combien de ticks c'est fini (la caméra revient) ; -1 : en cours. */
        int leaving = -1;
        Location from;
        /** Il y avait bien un bloc sous lui au départ : s'il disparaît, c'est fini. */
        boolean supported;

        Act(Player player, Emote emote, Location home, ItemDisplay seat) {
            this.player = player;
            this.emote = emote;
            this.home = home;
            this.seat = seat;
        }
    }

    private final XSMPPlugin plugin;
    private final NamespacedKey hidden;
    private final Map<UUID, Act> acts = new HashMap<>();
    private BukkitTask task;
    private int ticks;
    private boolean busy;

    public Emotes(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.hidden = new NamespacedKey(plugin, "emote");
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        Bukkit.getOnlinePlayers().forEach(this::recover);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
        }
        for (Act a : List.copyOf(acts.values())) {
            end(a);
        }
    }

    // ───────────────────────────── État ─────────────────────────────

    /** L'émote en cours de ce joueur, ou null. */
    public Emote current(Player p) {
        Act a = acts.get(p.getUniqueId());
        return a == null || a.leaving >= 0 ? null : a.emote;
    }

    /** Son corps est remplacé par son double (il est invisible, mais bien là). */
    boolean doubled(Player p) {
        Act a = acts.get(p.getUniqueId());
        return a != null && a.rig != null;
    }

    static boolean seated(Player p) {
        return p.getVehicle() != null && p.getVehicle().getScoreboardTags().contains(SEAT);
    }

    // ───────────────────────────── Commencer ─────────────────────────────

    /** Joue cette émote (la même une deuxième fois : il l'arrête). Renvoie la raison si c'est impossible. */
    public String play(Player p, Emote e) {
        Act now = acts.get(p.getUniqueId());
        if (now != null) {
            boolean same = now.emote == e && now.leaving < 0;
            end(now);
            if (same) {
                return null;
            }
        }
        if (plugin.isLobby()) {
            return "Les émotes, c'est sur le SMP.";
        }
        if (p.isDead() || p.isSleeping() || p.getGameMode() == GameMode.SPECTATOR || plugin.worldMenus().isOpen(p) || p.isInsideVehicle()) {
            return "Pas maintenant.";
        }
        if (plugin.combat().inCombat(p)) {
            return "Pas en plein combat.";
        }
        if (plugin.duels() != null && plugin.duels().match(p.getUniqueId()) != null) {
            return "Pas en duel.";
        }
        if (plugin.disguises() != null && plugin.disguises().current(p) != null && plugin.disguises().mob(p) != null) {
            return "Pas sous cette apparence.";
        }
        if (plugin.vanish() != null && plugin.vanish().isVanished(p) || p.hasPotionEffect(PotionEffectType.INVISIBILITY)) {
            return "Personne ne te voit.";
        }
        if (p.isInWater() || p.isInLava() || p.isGliding() || p.isFlying() || !((Entity) p).isOnGround()) {
            return "Il te faut les pieds sur terre.";
        }
        Location at = p.getLocation();
        if (e == Emote.ASSEOIR) {
            return sit(p, at, at);
        }
        at.setPitch(0);
        ItemDisplay seat = seat(at.clone().add(0, PELVIS, 0));
        Act a = new Act(p, e, p.getLocation(), seat);
        busy = true;
        try {
            if (!seat.addPassenger(p)) {
                seat.remove();
                return "Impossible ici.";
            }
        } finally {
            busy = false;
        }
        acts.put(p.getUniqueId(), a);
        p.getPersistentDataContainer().set(hidden, PersistentDataType.BYTE, (byte) 1);
        p.setInvisible(true);
        strip(p);
        a.rig = Avatar.spawn(plugin, p, at, at.getYaw(), Avatar.SCALE, 2, null, d -> d.addScoreboardTag(CosmeticRig.TAG));
        hat(a.rig, plugin.cosmetics().shownHead(p.getUniqueId()));
        a.supported = !at.clone().subtract(0, 0.1, 0).getBlock().isPassable();
        Location eye = p.getEyeLocation();
        a.camera = p.getWorld().spawn(eye, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setVisibleByDefault(false);
            d.addScoreboardTag(CosmeticRig.TAG);
            d.setTeleportDuration(2);
        });
        a.from = eye;
        p.showEntity(plugin, a.camera);
        return null;
    }

    /** L'assoit : {@code where} : sous ses fesses. */
    private String sit(Player p, Location home, Location where) {
        ItemDisplay seat = seat(where);
        busy = true;
        try {
            if (!seat.addPassenger(p)) {
                seat.remove();
                return "Impossible ici.";
            }
        } finally {
            busy = false;
        }
        Act a = new Act(p, Emote.ASSEOIR, home, seat);
        a.supported = !where.clone().subtract(0, 0.1, 0).getBlock().isPassable();
        acts.put(p.getUniqueId(), a);
        p.playSound(where, Sound.ITEM_ARMOR_EQUIP_LEATHER, 0.4f, 0.8f);
        return null;
    }

    private ItemDisplay seat(Location at) {
        return at.getWorld().spawn(new Location(at.getWorld(), at.getX(), at.getY(), at.getZ(), at.getYaw(), 0), ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.addScoreboardTag(CosmeticRig.TAG);
            d.addScoreboardTag(SEAT);
        });
    }

    /** Clic droit main vide sur un escalier ou une dalle libre : il s'y assoit. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onClick(PlayerInteractEvent event) {
        Player p = event.getPlayer();
        Block b = event.getClickedBlock();
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND || b == null || plugin.isLobby()
                || !(b.getBlockData() instanceof Stairs stairs) || stairs.getHalf() != Bisected.Half.BOTTOM || event.getBlockFace() == BlockFace.DOWN) {
            return;
        }
        if (!p.getInventory().getItemInMainHand().isEmpty() || !p.getInventory().getItemInOffHand().isEmpty() || p.isSneaking() || p.isInsideVehicle()
                || p.getGameMode() == GameMode.SPECTATOR || p.isGliding() || acts.containsKey(p.getUniqueId()) || plugin.combat().inCombat(p)
                || !b.getRelative(BlockFace.UP).isPassable() || !b.getRelative(BlockFace.UP, 2).isPassable()
                || p.getLocation().distanceSquared(b.getLocation().add(0.5, 0.5, 0.5)) > 6.5) {
            return;
        }
        for (Act a : acts.values()) {
            if (a.seat.getWorld() == b.getWorld() && a.seat.getLocation().getBlock().equals(b)) {
                return; // déjà pris
            }
        }
        BlockFace back = stairs.getFacing();
        Location where = b.getLocation().add(0.5 - back.getModX() * 0.12, 0.5, 0.5 - back.getModZ() * 0.12);
        where.setDirection(new Vector(-back.getModX(), 0, -back.getModZ()));
        Location home = p.getLocation();
        if (sit(p, home, where) == null) {
            event.setCancelled(true);
            p.setRotation(where.getYaw(), 8);
        }
    }

    // ───────────────────────────── Chaque tick ─────────────────────────────

    private void tick() {
        ticks++;
        for (Act a : List.copyOf(acts.values())) {
            a.tick++;
            Player p = a.player;
            if (!p.isOnline() || p.isDead() || p.getWorld() != a.home.getWorld() || !a.seat.isValid() || p.getVehicle() != a.seat) {
                end(a);
                continue;
            }
            if (a.emote == Emote.ASSEOIR) {
                Location under = a.seat.getLocation().subtract(0, 0.1, 0);
                if (a.supported && a.tick % 10 == 0 && under.getBlock().isPassable()) {
                    end(a); // on a cassé ce sur quoi il est assis
                }
                continue;
            }
            perform(a, p);
        }
    }

    /** C'est fini : la caméra revient à ses yeux, puis son corps reprend sa place. */
    private static void leave(Act a) {
        a.leaving = 0;
        a.from = a.camera.getLocation();
    }

    private void perform(Act a, Player p) {
        double at = a.tick / 20.0;
        if (a.leaving < 0) {
            var in = p.getCurrentInput();
            boolean moves = a.tick > 10 && (in.isForward() || in.isBackward() || in.isLeft() || in.isRight() || in.isJump() || in.isSneak());
            if (moves || !a.emote.loop && at > EmoteAnims.WAVE || a.supported && a.home.clone().subtract(0, 0.1, 0).getBlock().isPassable()) {
                leave(a);
            }
        }
        if (a.tick % 10 == 5) {
            strip(p);
        }
        double t = ticks / 20.0;
        String act = a.leaving >= 0 ? "" : a.emote.id();
        Frame f = new Frame(t, 0, 0, act, at, 0, 0, false, -1);
        a.rig.frame(a.home.getYaw(), pose -> Anims.of(a.rig.name()).pose(pose, f));
        if (a.leaving < 0) {
            sounds(a, t);
        }
        // La caméra : deux ticks pour que son jeu la connaisse, puis elle passe devant lui
        if (a.tick == 2) {
            Camera.hideHands(p, true);
            a.filming = Camera.set(p, a.camera);
            Camera.fakeSpectator(p, true);
        }
        if (a.tick < 3) {
            return;
        }
        if (a.leaving >= 0) {
            a.leaving++;
            Location eye = a.home.clone().add(0, p.getEyeHeight(), 0);
            a.camera.teleport(between(a.from, eye, ease(a.leaving / (double) BACK)));
            if (a.leaving > BACK) {
                end(a);
            }
            return;
        }
        double u = ease((a.tick - 3) / (double) OUT);
        Location shot = shot(a, t);
        a.camera.teleport(u >= 1 ? shot : between(a.from, shot, u));
    }

    /** Le plan : devant lui, qui va et vient lentement ; plus près s'il y a un mur. */
    private Location shot(Act a, double t) {
        double swing = a.emote == Emote.SALUER ? 14 : 14 + 26 * Math.sin((a.tick - 3) / 20.0 * 0.45);
        double yaw = Math.toRadians(a.home.getYaw() + swing);
        Vector target = a.home.toVector().add(new Vector(0, 1.05, 0));
        Vector dir = new Vector(-Math.sin(yaw), 0.16, Math.cos(yaw)).normalize();
        double far = 3.3;
        RayTraceResult hit = a.home.getWorld().rayTraceBlocks(target.toLocation(a.home.getWorld()), dir, far + 0.3, FluidCollisionMode.NEVER, true);
        if (hit != null) {
            far = Math.max(0.9, hit.getHitPosition().distance(target) - 0.3);
        }
        Location at = target.clone().add(dir.clone().multiply(far)).toLocation(a.home.getWorld());
        at.setDirection(target.clone().subtract(at.toVector()));
        return at;
    }

    private static double ease(double u) {
        u = Math.clamp(u, 0, 1);
        return u * u * (3 - 2 * u);
    }

    private static Location between(Location a, Location b, double u) {
        Location at = a.clone().add(b.toVector().subtract(a.toVector()).multiply(u));
        float d = (b.getYaw() - a.getYaw()) % 360;
        d = d > 180 ? d - 360 : d < -180 ? d + 360 : d;
        at.setYaw((float) (a.getYaw() + d * u));
        at.setPitch((float) (a.getPitch() + (b.getPitch() - a.getPitch()) * u));
        return at;
    }

    /** Un petit rythme pour les danses, les mains qui claquent : entendu juste autour. */
    private void sounds(Act a, double t) {
        Location at = a.home;
        if (a.emote == Emote.APPLAUDIR) {
            if (ticks % 6 == 0) {
                at.getWorld().playSound(at, Sound.ENTITY_PLAYER_ATTACK_NODAMAGE, SoundCategory.PLAYERS, 0.35f, 1.7f);
            }
            return;
        }
        if (!a.emote.party || a.emote == Emote.SALUER || ticks % 5 != 0) {
            return;
        }
        int step = ticks / 5 % 16;
        boolean first = acts.values().stream().filter(o -> o.emote.party && o.rig != null && o.home.getWorld() == at.getWorld() && o.home.distanceSquared(at) < 100).findFirst().orElse(a) == a;
        if (first) {
            // Un seul joue la musique quand ils sont plusieurs à danser ensemble
            if (step % 4 == 0) {
                at.getWorld().playSound(at, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, SoundCategory.RECORDS, 0.28f, 0.9f);
            }
            if (step % 4 == 2) {
                at.getWorld().playSound(at, Sound.BLOCK_NOTE_BLOCK_HAT, SoundCategory.RECORDS, 0.2f, 1.6f);
            }
            float note = BASS[step];
            if (note > 0) {
                at.getWorld().playSound(at, Sound.BLOCK_NOTE_BLOCK_BASS, SoundCategory.RECORDS, 0.3f, note);
            }
        }
        if (step % 8 == 0) {
            at.getWorld().spawnParticle(Particle.NOTE, at.clone().add(0, 2.2, 0), 0, (step + 4) / 24.0, 0, 0, 1);
        }
    }

    /** Une ligne de basse sur quatre temps (hauteur de chaque note, 0 : silence). */
    private static final float[] BASS = {0.75f, 0, 0, 0.75f, 0, 0.89f, 0, 0, 1f, 0, 0, 0.89f, 0, 0.67f, 0, 0};

    // ───────────────────────────── Finir ─────────────────────────────

    /** Arrête son émote tout de suite. */
    public void stop(Player p) {
        Act a = acts.get(p.getUniqueId());
        if (a != null) {
            end(a);
        }
    }

    private void end(Act a) {
        if (!acts.remove(a.player.getUniqueId(), a)) {
            return;
        }
        Player p = a.player;
        if (a.rig != null) {
            a.rig.remove();
            p.setInvisible(false);
            p.getPersistentDataContainer().remove(hidden);
            if (p.isOnline()) {
                Camera.hideHands(p, false);
                if (a.filming) {
                    Camera.set(p, p);
                    Camera.fakeSpectator(p, false);
                }
                dress(p);
            }
        }
        if (a.camera != null) {
            a.camera.remove();
        }
        boolean here = p.getVehicle() == a.seat;
        busy = true;
        try {
            if (here) {
                p.leaveVehicle();
            }
            a.seat.remove();
        } finally {
            busy = false;
        }
        if (!here || a.rig == null || !p.isOnline() || p.isDead()) {
            return; // assis, le jeu le remet debout tout seul
        }
        // À sa place et dans sa direction d'avant (le temps que son jeu soit descendu du siège)
        Runnable restore = () -> {
            if (p.isOnline() && !p.isDead() && !p.isInsideVehicle() && p.getWorld() == a.home.getWorld() && p.getLocation().distanceSquared(a.home) < 4) {
                p.teleport(a.home);
            }
        };
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTaskLater(plugin, restore, 2L);
        } else {
            restore.run();
        }
    }

    /** Pose son chapeau (ou rien) sur la tête du double. */
    public static void hat(Rig rig, Cosmetic head) {
        if (head != null && head.worn()) {
            rig.dress("hat", head.item());
        }
    }

    // ───────────────────────────── Corps caché ─────────────────────────────

    private static final Map<EquipmentSlot, ItemStack> BARE = Map.of(EquipmentSlot.HAND, ItemStack.empty(), EquipmentSlot.OFF_HAND, ItemStack.empty(),
            EquipmentSlot.HEAD, ItemStack.empty(), EquipmentSlot.CHEST, ItemStack.empty(), EquipmentSlot.LEGS, ItemStack.empty(), EquipmentSlot.FEET, ItemStack.empty());

    /** Pour les autres : ni armure ni objet en main sur ce corps invisible. */
    private void strip(Player p) {
        for (Player o : near(p)) {
            o.sendEquipmentChange(p, BARE);
        }
    }

    private void dress(Player p) {
        Map<EquipmentSlot, ItemStack> real = new HashMap<>();
        BARE.keySet().forEach(s -> real.put(s, p.getInventory().getItem(s)));
        for (Player o : near(p)) {
            o.sendEquipmentChange(p, real);
        }
        plugin.cosmetics().refresh(p);
    }

    private static List<Player> near(Player p) {
        return p.getWorld().getPlayers().stream().filter(o -> o != p && o.canSee(p) && o.getLocation().distanceSquared(p.getLocation()) < 128 * 128).toList();
    }

    /** Resté invisible après un arrêt brutal du serveur : il redevient visible. */
    private void recover(Player p) {
        if (p.getPersistentDataContainer().has(hidden) && !acts.containsKey(p.getUniqueId())) {
            p.getPersistentDataContainer().remove(hidden);
            p.setInvisible(false);
        }
    }

    // ───────────────────────────── Ce qui y met fin ─────────────────────────────

    @EventHandler(priority = EventPriority.LOW)
    public void onJoin(PlayerJoinEvent event) {
        recover(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        stop(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player p && event.getFinalDamage() > 0) {
            stop(p);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent event) {
        stop(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMode(PlayerGameModeChangeEvent event) {
        stop(event.getPlayer());
    }

    /** Un voyage (/home, admin, portail) : son siège reste là, son émote s'arrête. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Act a = busy ? null : acts.get(event.getPlayer().getUniqueId());
        if (a != null && event.getCause() != PlayerTeleportEvent.TeleportCause.DISMOUNT) {
            Bukkit.getScheduler().runTask(plugin, () -> end(a));
        }
    }

    /** Il s'accroupit : assis, il se lève ; avec un double, la caméra revient d'abord. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStand(EntityDismountEvent event) {
        Act a = busy || !(event.getEntity() instanceof Player p) ? null : acts.get(p.getUniqueId());
        if (a == null || event.getDismounted() != a.seat) {
            return;
        }
        if (a.rig != null && a.player.isSneaking() && event.isCancellable()) {
            event.setCancelled(true);
            if (a.leaving < 0) {
                leave(a);
            }
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> end(a));
    }
}
