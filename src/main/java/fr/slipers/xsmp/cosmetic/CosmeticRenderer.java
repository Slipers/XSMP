package fr.slipers.xsmp.cosmetic;

import com.destroystokyo.paper.event.player.PlayerArmorChangeEvent;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.doom.DoomPiece;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Montre les cosmétiques portés, à tous ceux qui voient le joueur (lobby, duels, SMP), et à lui-même. Le chapeau et la
 * couronne remplacent le casque à l'affichage (la protection du vrai casque reste) ; l'auréole et la lanterne le suivent
 * (voir {@link CosmeticRig}) ; les traînées sont des particules.
 */
public final class CosmeticRenderer implements Listener {

    private static final double RANGE = 96;

    private final XSMPPlugin plugin;
    private final Cosmetics cosmetics;
    /** Les cosmétiques de chaque porteur vus par les autres. */
    private final Map<UUID, CosmeticRig> rigs = new HashMap<>();
    /** Ceux qu'il voit lui-même (en vue de derrière ou de face) ; absents pendant les caméras des duels et les menus. */
    private final Map<UUID, CosmeticRig> selfRigs = new HashMap<>();
    /** Quand raccrocher les objets d'un porteur (le jeu des autres, ou le sien, doit d'abord les connaître). */
    private final Map<UUID, Long> mountAt = new HashMap<>();
    private final Map<UUID, Long> selfMountAt = new HashMap<>();
    /** Sur quoi les objets de chacun sont accrochés : lui, ou le mob dont il a l'apparence (pour les autres, puis pour lui). */
    private final Map<UUID, Integer> bodies = new HashMap<>();
    private final Map<UUID, Integer> selfBodies = new HashMap<>();
    /** Vitesse (blocs par tick) de chaque joueur, lissée. */
    private final Map<UUID, Vector> velocity = new HashMap<>();
    private final Map<UUID, Location> last = new HashMap<>();
    /** Qui voit le faux chapeau de qui (le porteur, puis ceux qui le voient). */
    private final Map<UUID, Set<UUID>> hats = new HashMap<>();
    /** Le compagnon 3D de chacun. */
    private final Map<UUID, Pet> pets = new HashMap<>();
    private final Map<Cosmetic, ItemStack> items = new EnumMap<>(Cosmetic.class);
    /** Traînées d'un monde figé (voir {@link #puff}) et le tick où elles s'effacent. */
    private final Map<TextDisplay, Long> puffs = new HashMap<>();
    private BukkitTask task;
    private long ticks;

    CosmeticRenderer(XSMPPlugin plugin, Cosmetics cosmetics) {
        this.plugin = plugin;
        this.cosmetics = cosmetics;
    }

    void start() {
        // Restes d'un arrêt brutal (normalement jamais sauvegardés)
        for (var w : Bukkit.getWorlds()) {
            for (Entity e : w.getEntities()) {
                if (e.getScoreboardTags().contains(CosmeticRig.TAG)) {
                    e.remove();
                }
            }
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    void shutdown() {
        if (task != null) {
            task.cancel();
        }
        rigs.values().forEach(CosmeticRig::remove);
        rigs.clear();
        selfRigs.values().forEach(CosmeticRig::remove);
        selfRigs.clear();
        pets.values().forEach(Pet::remove);
        pets.clear();
        mountAt.clear();
        selfMountAt.clear();
        for (UUID owner : List.copyOf(hats.keySet())) {
            Player p = Bukkit.getPlayer(owner);
            if (p != null) {
                undress(p);
            }
        }
        hats.clear();
        puffs.keySet().forEach(Entity::remove);
        puffs.clear();
    }

    /** Ce joueur a changé de cosmétiques : sa tenue tout de suite (le reste suit au tick). */
    void refresh(UUID id) {
        Player p = Bukkit.getPlayer(id);
        if (p != null) {
            Bukkit.getScheduler().runTask(plugin, () -> dress(p));
        }
    }

    private ItemStack item(Cosmetic c) {
        return items.computeIfAbsent(c, Cosmetic::item);
    }

    // ───────────────────────────── Qui montrer ─────────────────────────────

    /** Le porteur est montré (ni spectateur, ni invisible, ni caché, ni dans le menu du lobby). */
    private boolean shown(Player p) {
        if (!p.isOnline() || p.isDead() || p.getGameMode() == GameMode.SPECTATOR || p.isSleeping() || !cosmetics.visible(p.getUniqueId())) {
            return false;
        }
        // Déguisé en mob, son vrai corps est invisible : c'est le mob qui porte ses cosmétiques
        if (mob(p) == null && (p.isInvisible() || p.hasPotionEffect(PotionEffectType.INVISIBILITY))) {
            return false;
        }
        if (plugin.vanish() != null && plugin.vanish().isVanished(p)) {
            return false;
        }
        return !(plugin.isLobby() && plugin.worldMenus() != null && plugin.worldMenus().isOpen(p));
    }

    /** Le mob dont ce joueur a l'apparence (/disguise), ou null. */
    private LivingEntity mob(Player p) {
        return plugin.disguises() == null ? null : plugin.disguises().mob(p);
    }

    /**
     * Il regarde autre chose que lui-même : caméra d'un duel ou du coup final (vol figé, écran noir), siège d'un menu ou
     * d'une cinématique, spectateur d'un autre.
     */
    private static boolean filmed(Player p) {
        if (Emotes.seated(p)) {
            return false; // assis, ou filmé avec son double : son compagnon reste avec lui
        }
        return p.getFlySpeed() == 0 || p.hasPotionEffect(PotionEffectType.BLINDNESS) || p.getSpectatorTarget() != null
                || p.getVehicle() instanceof org.bukkit.entity.Display || p.getVehicle() instanceof org.bukkit.entity.ArmorStand
                || p.getVehicle() instanceof org.bukkit.entity.Interaction;
    }

    private boolean sees(Player viewer, Player owner) {
        return viewer.getWorld() == owner.getWorld() && viewer.getLocation().distanceSquared(owner.getLocation()) < RANGE * RANGE
                && (viewer == owner || viewer.canSee(owner) || mob(owner) != null && viewer.canSee(mob(owner)));
    }

    // ───────────────────────────── Chaque tick ─────────────────────────────

    private void tick() {
        ticks++;
        Set<UUID> online = new HashSet<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            online.add(id);
            Cosmetics.Wallet w = cosmetics.wallet(id);
            boolean shown = w != null && !w.worn.isEmpty() && shown(p);
            LivingEntity mob = mob(p);
            List<Cosmetic> follow = new ArrayList<>();
            if (shown) {
                // Le chapeau et la couronne passent par le casque (voir dress), les traînées par des particules
                for (Cosmetic c : w.worn.values()) {
                    if (!c.trail() && c.rig() == null && (!c.worn() || mob != null)) {
                        follow.add(c);
                    }
                }
            }
            Location at = p.getLocation();
            Location before = last.put(id, at);
            // Vitesse lissée (un grand saut, une téléportation : remise à zéro)
            Vector step = before != null && before.getWorld() == at.getWorld() ? at.toVector().subtract(before.toVector()) : new Vector();
            if (step.lengthSquared() > 4) {
                step = new Vector();
            }
            Vector v = velocity.getOrDefault(id, new Vector()).multiply(0.5).add(step.multiply(0.5));
            velocity.put(id, v);
            float bodyYaw = p.getBodyYaw();
            if (shown) {
                trail(p, w, v);
            }
            Emote emote = plugin.emotes() == null ? null : plugin.emotes().current(p);
            boolean withPet = shown || plugin.emotes() != null && plugin.emotes().doubled(p) && w != null && cosmetics.visible(id);
            pet(p, withPet ? w.worn.get(Cosmetic.Slot.PET) : null, emote != null && emote.party);
            if (follow.isEmpty()) {
                drop(rigs, id);
                drop(selfRigs, id);
                mountAt.remove(id);
                selfMountAt.remove(id);
            } else {
                double speed = Math.hypot(v.getX(), v.getZ());
                boolean airborne = p.isFlying() || !((org.bukkit.entity.Entity) p).isOnGround() && !p.isInsideVehicle() && !p.isClimbing() && !p.isInWater();
                boolean sneaking = p.isSneaking();
                double eye = p.getEyeHeight();
                boolean ride = Riders.works();
                // Objets accrochés au joueur dans le jeu des autres : ils le suivent sans retard. Sinon (secours), ils
                // suivent avec le même retard que celui qu'a le joueur lui-même dans leur jeu.
                Entity body = mob != null ? mob : p;
                if (!Integer.valueOf(body.getEntityId()).equals(bodies.put(id, body.getEntityId()))) {
                    drop(rigs, id); // il vient de changer d'apparence : tout se raccroche au nouveau corps
                }
                CosmeticRig rig = rigs.get(id);
                if (rig == null) {
                    rig = new CosmeticRig(plugin, ride ? 2 : 3);
                    rigs.put(id, rig);
                }
                CosmeticRig.Pose pose = new CosmeticRig.Pose(at, bodyYaw, eye, sneaking, airborne, speed, 1, ride ? new Vector(0, p.getHeight(), 0) : null);
                if (mob != null) {
                    pose = pose(mob, at, speed, ride);
                }
                rig.update(pose, follow);
                // À chaque tick : un porteur caché (caméra d'un duel, joueur masqué) emporte aussitôt ses objets
                List<Player> viewers = new ArrayList<>();
                for (Player o : Bukkit.getOnlinePlayers()) {
                    if (o != p && sees(o, p)) {
                        viewers.add(o);
                    }
                }
                rig.viewers(viewers);
                if (ride) {
                    // Objets nouveaux ou nouveaux spectateurs : on les accroche deux ticks plus tard, une fois que leurs
                    // jeux les ont reçus. Et redit chaque seconde (un joueur revenu à portée recrée le porteur sans eux).
                    remount(p, body, rig, mountAt);
                    // Les siens, dans son jeu à lui seul (sans accrochage, ils le suivraient en retard : pas de copie)
                    // Déguisé : sur le mob qu'il est seul à voir, tant que celui-ci est montré
                    LivingEntity double_ = mob == null ? null : plugin.disguises().view(p);
                    if (filmed(p) || mob != null && double_ == null) {
                        drop(selfRigs, id);
                        selfMountAt.remove(id);
                    } else {
                        Entity ownBody = mob == null ? p : double_;
                        if (!Integer.valueOf(ownBody.getEntityId()).equals(selfBodies.put(id, ownBody.getEntityId()))) {
                            drop(selfRigs, id);
                        }
                        CosmeticRig own = selfRigs.get(id);
                        if (own == null) {
                            own = new CosmeticRig(plugin, 1);
                            selfRigs.put(id, own);
                        }
                        own.update(mob == null ? pose : pose(double_, at, speed, true), follow);
                        own.viewers(List.of(p));
                        remount(p, ownBody, own, selfMountAt);
                    }
                } else {
                    drop(selfRigs, id);
                }
            }
            if (ticks % 20 == Math.floorMod(id.hashCode(), 20)) {
                dress(p);
            }
            if (shown && mob == null && ticks % 50 == Math.floorMod(id.hashCode(), 50)) {
                sparkle(p, w);
            }
        }
        for (Map<UUID, CosmeticRig> map : List.of(rigs, selfRigs)) {
            map.entrySet().removeIf(e -> {
                if (online.contains(e.getKey())) {
                    return false;
                }
                e.getValue().remove();
                return true;
            });
        }
        pets.entrySet().removeIf(e -> {
            if (online.contains(e.getKey())) {
                return false;
            }
            e.getValue().remove();
            return true;
        });
        mountAt.keySet().retainAll(online);
        selfMountAt.keySet().retainAll(online);
        last.keySet().retainAll(online);
        velocity.keySet().retainAll(online);
        bodies.keySet().retainAll(online);
        selfBodies.keySet().retainAll(online);
        hats.keySet().retainAll(online);
        puffs.entrySet().removeIf(e -> {
            if (ticks < e.getValue() && e.getKey().isValid()) {
                return false;
            }
            e.getKey().remove();
            return true;
        });
    }

    // ───────────────────────────── Compagnon ─────────────────────────────

    /** Fait vivre le compagnon de ce joueur : jamais pendant un duel ou un mini-jeu (il gênerait), ni quand le monde est figé. */
    private void pet(Player p, Cosmetic c, boolean party) {
        UUID id = p.getUniqueId();
        Pet pet = pets.get(id);
        if (c == null || c.rig() == null || plugin.duels() != null && plugin.duels().match(id) != null || plugin.miniGames() != null && plugin.miniGames().playing(id) || Bukkit.getServerTickManager().isFrozen()) {
            if (pet != null) {
                pets.remove(id).remove();
            }
            return;
        }
        if (pet == null || pet.kind != c) {
            if (pet != null) {
                pet.remove();
            }
            pet = new Pet(plugin, c);
            pets.put(id, pet);
        }
        pet.update(p.getLocation(), p.getEyeHeight(), p.isGliding() || p.isFlying() || p.isInsideVehicle() && !Emotes.seated(p), party);
        if (ticks % 5 == 0) {
            List<Player> viewers = new ArrayList<>();
            for (Player o : Bukkit.getOnlinePlayers()) {
                if (o == p ? !filmed(p) : sees(o, p)) {
                    viewers.add(o);
                }
            }
            pet.viewers(viewers);
        }
    }

    /** Accroupi en regardant son compagnon : une caresse. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSneak(org.bukkit.event.player.PlayerToggleSneakEvent event) {
        Pet pet = event.isSneaking() ? pets.get(event.getPlayer().getUniqueId()) : null;
        if (pet != null && pet.watched(event.getPlayer().getEyeLocation())) {
            pet.cheer();
        }
    }

    /**
     * Objets nouveaux ou nouveaux spectateurs : on les accroche deux ticks plus tard, une fois que les jeux les ont reçus.
     * Et redit chaque seconde (un joueur revenu à portée, ou réapparu, recrée le porteur sans eux).
     */
    private void remount(Player p, Entity body, CosmeticRig rig, Map<UUID, Long> pending) {
        UUID id = p.getUniqueId();
        if (rig.takeChanged()) {
            pending.put(id, ticks + 2);
        }
        Long due = pending.get(id);
        if (due != null && ticks >= due || ticks % 20 == Math.floorMod(id.hashCode(), 20)) {
            pending.remove(id);
            mount(body, rig);
        }
    }

    /** Ce que fait un mob de déguisement : il regarde toujours là où regarde le joueur. */
    private static CosmeticRig.Pose pose(LivingEntity mob, Location at, double speed, boolean ride) {
        return new CosmeticRig.Pose(at, at.getYaw(), mob.getEyeHeight(), false, false, speed, MobHead.scale(mob),
                ride ? Riders.seat(mob) : null, MobHead.of(mob), at.getPitch());
    }

    /** Accroche les objets au joueur dans le jeu de chacun de ceux qui les voient. */
    private void mount(Entity owner, CosmeticRig rig) {
        List<org.bukkit.entity.ItemDisplay> riders = List.copyOf(rig.displays());
        for (UUID vid : rig.viewerIds()) {
            Player v = Bukkit.getPlayer(vid);
            if (v != null && v.getWorld() == owner.getWorld()) {
                Riders.send(v, owner, riders);
            }
        }
    }

    private static void drop(Map<UUID, CosmeticRig> map, UUID id) {
        CosmeticRig rig = map.remove(id);
        if (rig != null) {
            rig.remove();
        }
    }

    /** Une petite étincelle au-dessus de la couronne ou du chapeau, de temps en temps (vue par les autres). */
    private void sparkle(Player p, Cosmetics.Wallet w) {
        Cosmetic head = w.worn.get(Cosmetic.Slot.HEAD);
        if (head == null || !dressed(p) || ThreadLocalRandom.current().nextInt(3) != 0) {
            return;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Vector at = p.getEyeLocation().toVector().add(new Vector(r.nextDouble(-0.25, 0.25), 0.45 + r.nextDouble(0.15), r.nextDouble(-0.25, 0.25)));
        Particle particle = head == Cosmetic.CROWN ? Particle.WAX_ON : Particle.WAX_OFF;
        for (Player v : Bukkit.getOnlinePlayers()) {
            if (v != p && sees(v, p)) {
                v.spawnParticle(particle, at.getX(), at.getY(), at.getZ(), 1, 0, 0, 0, 0);
            }
        }
    }

    // ───────────────────────────── Traînée ─────────────────────────────

    /** Quelques particules derrière lui quand il avance, vues par ceux qui le voient (lui compris). */
    private void trail(Player p, Cosmetics.Wallet w, Vector v) {
        Cosmetic t = w.worn.get(Cosmetic.Slot.TRAIL);
        double speed = Math.hypot(v.getX(), v.getZ());
        if (t == null || t.particle == null || t.particle.getDataType() != Void.class || speed < 0.08 || ticks % 2 != 0
                || p.isInsideVehicle() || p.isSwimming()) {
            return;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Location at = p.getLocation();
        double x = at.getX() - v.getX() / speed * 0.35 + r.nextDouble(-0.12, 0.12);
        double y = at.getY() + 0.12 + r.nextDouble(0.18);
        double z = at.getZ() - v.getZ() / speed * 0.35 + r.nextDouble(-0.12, 0.12);
        List<Player> viewers = new ArrayList<>();
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (sees(o, p)) {
                viewers.add(o);
            }
        }
        if (Bukkit.getServerTickManager().isFrozen()) {
            puff(p, t, x, y, z, viewers);
            return;
        }
        int count = speed > 0.2 ? 2 : 1;
        double extra = t == Cosmetic.SPARKS ? 0.015 : t == Cosmetic.SOUL ? 0.004 : 0;
        for (Player o : viewers) {
            o.spawnParticle(t.particle, x, y, z, count, 0.07, 0.04, 0.07, extra);
        }
    }

    /**
     * Monde figé (/tick freeze : le SMP fermé par le planning) : les jeux n'ajoutent plus aucune particule (elles attendent
     * un tick du monde qui ne vient pas). La traînée devient de petits symboles posés derrière lui, effacés une demi-seconde
     * plus tard.
     */
    private void puff(Player p, Cosmetic t, double x, double y, double z, List<Player> viewers) {
        if (ticks % 4 != 0 || viewers.isEmpty()) {
            return;
        }
        String symbol = switch (t) {
            case PETALS -> "✿";
            case SNOW -> "❄";
            default -> "✦";
        };
        TextColor color = TextColor.color(switch (t) {
            case PETALS -> 0xF7A8D0;
            case SNOW -> 0xEAF6FF;
            case SOUL -> 0x5FE0E8;
            default -> 0xFFD75E;
        });
        float s = 0.4f + ThreadLocalRandom.current().nextFloat() * 0.25f;
        TextDisplay d = p.getWorld().spawn(new Location(p.getWorld(), x, y, z), TextDisplay.class, e -> {
            e.setPersistent(false);
            e.addScoreboardTag(CosmeticRig.TAG);
            e.setVisibleByDefault(false);
            e.setBillboard(Display.Billboard.CENTER);
            e.setBackgroundColor(Color.fromARGB(0));
            e.setShadowed(false);
            e.setBrightness(new Display.Brightness(15, 15));
            e.text(Component.text(symbol, color));
            e.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(s, s, s), new AxisAngle4f()));
        });
        for (Player o : viewers) {
            o.showEntity(plugin, d);
        }
        puffs.put(d, ticks + 10);
    }

    // ───────────────────────────── Chapeau ─────────────────────────────

    /**
     * Le chapeau ou la couronne, montré à la place du casque à chacun de ceux qui voient le porteur, et à lui-même (même
     * en créatif : voir {@link #onCreative}).
     */
    private void dress(Player owner) {
        if (!owner.isOnline()) {
            return;
        }
        Cosmetics.Wallet w = cosmetics.wallet(owner.getUniqueId());
        // Le masque de Doom se voit toujours : il passe avant un chapeau
        boolean mask = DoomPiece.of(owner.getInventory().getHelmet()) != null;
        Cosmetic head = w != null && !mask && mob(owner) == null && shown(owner) ? w.worn.get(Cosmetic.Slot.HEAD) : null;
        fake(owner, EquipmentSlot.HEAD, hats, head != null && head.worn() ? item(head) : null);
    }

    /** {@code shown} (ou rien : le vrai) dans cet emplacement, pour chacun de ceux qui voient le porteur. */
    private void fake(Player owner, EquipmentSlot slot, Map<UUID, Set<UUID>> sent, ItemStack shown) {
        Set<UUID> had = sent.computeIfAbsent(owner.getUniqueId(), k -> new HashSet<>());
        for (Player v : Bukkit.getOnlinePlayers()) {
            if (shown != null && sees(v, owner)) {
                v.sendEquipmentChange(owner, slot, shown);
                had.add(v.getUniqueId());
            } else if (had.remove(v.getUniqueId())) {
                v.sendEquipmentChange(owner, slot, real(owner, slot));
            }
        }
    }

    private void undress(Player owner) {
        Set<UUID> had = hats.remove(owner.getUniqueId());
        if (had == null) {
            return;
        }
        for (UUID id : had) {
            Player v = Bukkit.getPlayer(id);
            if (v != null) {
                v.sendEquipmentChange(owner, EquipmentSlot.HEAD, real(owner, EquipmentSlot.HEAD));
            }
        }
    }

    private static ItemStack real(Player owner, EquipmentSlot slot) {
        ItemStack item = owner.getInventory().getItem(slot);
        return item == null ? ItemStack.empty() : item;
    }

    /** Il voit sa propre tenue (son jeu peut l'avoir remplacée par le vrai casque ou plastron). */
    private boolean dressed(Player p) {
        UUID id = p.getUniqueId();
        return hats.getOrDefault(id, Set.of()).contains(id);
    }

    private void dressSoon(Player owner) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> dress(owner), 2L);
    }

    /** Le vrai casque ou plastron change (usure comprise) : le jeu le renvoie à tous, la tenue repasse par-dessus. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onArmor(PlayerArmorChangeEvent event) {
        if (event.getSlot() == EquipmentSlot.HEAD) {
            dressSoon(event.getPlayer());
        }
    }

    /** Quelqu'un commence à voir le porteur : le jeu lui envoie la vraie armure, puis on remet la tenue. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onTrack(PlayerTrackEntityEvent event) {
        Player disguised = plugin.disguises() == null ? null : plugin.disguises().ownerOf(event.getEntity());
        if (disguised != null) {
            mountSoon(disguised);
        } else if (event.getEntity() instanceof Player owner) {
            Set<UUID> had = hats.get(owner.getUniqueId());
            if (had != null) {
                had.remove(event.getPlayer().getUniqueId());
            }
            dressSoon(owner);
            // Son jeu recrée le porteur sans ses objets accrochés : on les raccroche
            mountSoon(owner);
        }
    }

    private void mountSoon(Player owner) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            CosmeticRig rig = rigs.get(owner.getUniqueId());
            if (rig != null && owner.isOnline() && Riders.works()) {
                LivingEntity mob = mob(owner);
                mount(mob != null ? mob : owner, rig);
            }
        }, 3L);
    }

    /** Son inventaire touché ou son mode changé : son jeu a pu reprendre la vraie armure, on remet la tenue. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onClick(org.bukkit.event.inventory.InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player p && dressed(p)) {
            dressSoon(p);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDrag(org.bukkit.event.inventory.InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player p && dressed(p)) {
            dressSoon(p);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(org.bukkit.event.inventory.InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player p && dressed(p)) {
            dressSoon(p);
        }
    }

    /**
     * Créatif : le jeu du joueur envoie lui-même ce qu'il met dans chaque case. Il ne doit jamais faire un vrai objet du
     * chapeau qu'il voit sur lui, ni vider son vrai casque en le prenant : refusé, son inventaire est renvoyé.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onCreative(org.bukkit.event.inventory.InventoryCreativeEvent event) {
        if (!(event.getWhoClicked() instanceof Player p)) {
            return;
        }
        boolean helmet = event.getSlotType() == org.bukkit.event.inventory.InventoryType.SlotType.ARMOR && event.getSlot() == 39;
        if (Cosmetic.fake(event.getCursor()) || Cosmetic.fake(event.getCurrentItem()) || helmet && dressed(p)) {
            event.setCancelled(true);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (p.isOnline()) {
                    p.updateInventory();
                    dressSoon(p);
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onMode(org.bukkit.event.player.PlayerGameModeChangeEvent event) {
        dressSoon(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent event) {
        hats.remove(event.getPlayer().getUniqueId());
        dressSoon(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        dressSoon(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        drop(rigs, id);
        drop(selfRigs, id);
        Pet pet = pets.remove(id);
        if (pet != null) {
            pet.remove();
        }
        mountAt.remove(id);
        selfMountAt.remove(id);
        hats.remove(id);
        for (Set<UUID> s : hats.values()) {
            s.remove(id);
        }
    }
}
