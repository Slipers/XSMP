package fr.slipers.xsmp.duel;

import fr.slipers.xsmp.util.Text;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.key.Key;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.SplashPotion;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Un adversaire d'entraînement : un mannequin (corps de joueur, sans compte ni connexion) qui joue avec les règles d'un
 * joueur : mêmes accélérations et mêmes sauts, coups rechargés, critiques en retombant, recul en courant, objets du kit
 * en quantité limitée. Il ne touche que s'il vise vraiment l'adversaire (rayon depuis ses yeux). Le moteur du jeu
 * s'occupe du reste (armure, recul reçu, bouclier, pommes, potions, totems).
 */
final class Bot {

    static final String TAG = "xsmp_duel_bot";
    private static final double EYE = 1.62;
    private static final int MEMORY = 12;

    private enum Use {NONE, EAT, DRINK, BOW, SHIELD}

    final UUID id = UUID.randomUUID();
    final BotLevel level;
    private final Duels duels;
    private final Random r = new Random();
    private Match match;
    private Mannequin body;
    /** Rangé comme un inventaire de joueur (voir {@link Kit}). */
    private final ItemStack[] inv = new ItemStack[Kit.SIZE];
    private int held;

    private int ticks;
    private final List<Vector> memory = new ArrayList<>();
    private float yaw;
    private float pitch;
    private double noiseYaw;
    private double noisePitch;
    private double noiseYawTo;
    private double noisePitchTo;

    private Use use = Use.NONE;
    private int useSlot;
    private int useTicks;
    private int lastAttack;
    private int nextSwing;
    private boolean critPlan;
    private int sprintReady;
    private boolean sprinting;
    private int nextHeal;
    private int nextBow;
    private int nextPearl;
    private int nextWeb;
    private int shieldUntil;
    private int shieldReady;
    private int nextAct;
    private int totemAt;
    private int nextSmash;
    private boolean smashing;
    private int smashSince = -1000;
    private int strafeSide = 1;
    private int strafeUntil;
    private int detourUntil;
    private int detourSide = 1;
    private boolean jump;
    private Vector stuckAt;
    private Block mining;
    private int mined;
    private int unreachable;

    Bot(Duels duels, BotLevel level) {
        this.duels = duels;
        this.level = level;
    }

    void join(Match m) {
        this.match = m;
    }

    // ───────────────────────────── Corps ─────────────────────────────

    boolean present() {
        return body != null && body.isValid() && !body.isDead();
    }

    Mannequin body() {
        return body;
    }

    /** Posé sur sa trappe (il apparaît s'il n'est pas là). */
    void place(Location at) {
        if (!present()) {
            remove();
            body = at.getWorld().spawn(at, Mannequin.class, m -> {
                m.setPersistent(false);
                m.addScoreboardTag(TAG);
                m.setProfile(skin(level));
                m.setDescription(null);
                m.customName(Text.mm(dummy ? "<#ffcf5c>" + DUMMY_NAME : "<" + level.color + ">" + level.botName()));
                if (dummy) {
                    m.setDescription(Text.mm("<gray>Frappe-moi !"));
                }
                m.setCustomNameVisible(true);
                m.setCanPickupItems(false);
            });
            duels.botBodies.put(body.getUniqueId(), this);
        } else {
            body.teleport(at);
        }
        body.setVelocity(new Vector());
        body.setFallDistance(0);
        yaw = at.getYaw();
        pitch = 0;
        body.setRotation(yaw, pitch);
    }

    /** Son apparence : un skin de base du jeu (aucun compte n'est imité). */
    static ResolvableProfile skin(BotLevel level) {
        return ResolvableProfile.resolvableProfile().skinPatch(s -> s.body(Key.key("entity/player/wide/" + level.skin))).build();
    }

    private void swing() {
        body.swingMainHand();
    }

    private int shownHp = -1;
    /** Le mannequin de l'entraînement au combo : il ne bouge pas, ne frappe pas, ne perd pas de vie. */
    boolean dummy;
    static final String DUMMY_NAME = "Mannequin";

    /** Ses cœurs sous son nom, comme ceux des joueurs (score sous le pseudo). */
    private void showHearts() {
        if (!duels.heartsShown() || dummy) {
            return;
        }
        int hp = (int) Math.ceil(body.getHealth() + body.getAbsorptionAmount());
        if (hp != shownHp) {
            shownHp = hp;
            body.setDescription(Text.mm("<white>" + hp + " <red>❤"));
        }
    }

    void remove() {
        shownHp = -1;
        if (body != null) {
            duels.botBodies.remove(body.getUniqueId());
            body.remove();
            body = null;
        }
    }

    /** Début de manche : vie pleine, kit neuf. */
    void equip(ItemStack[] items, Kit kit) {
        for (int i = 0; i < inv.length; i++) {
            inv[i] = i >= items.length || items[i] == null || items[i].isEmpty() ? null : items[i].clone();
        }
        body.clearActiveItem();
        body.getActivePotionEffects().forEach(e -> body.removePotionEffect(e.getType()));
        var eq = body.getEquipment();
        eq.setBoots(inv[36]);
        eq.setLeggings(inv[37]);
        eq.setChestplate(inv[38]);
        eq.setHelmet(inv[39]);
        eq.setItemInOffHand(inv[Kit.OFFHAND]);
        held = Integer.MIN_VALUE;
        hold(meleeSlot(false));
        AttributeInstance max = body.getAttribute(Attribute.MAX_HEALTH);
        body.setHealth(max == null ? 20 : max.getValue());
        body.setAbsorptionAmount(0);
        body.setFireTicks(0);
        body.setNoDamageTicks(0);
        if (kit == Kit.BOXING) {
            body.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, PotionEffect.INFINITE_DURATION, 1, false, false, false));
        }
        use = Use.NONE;
        memory.clear();
        smashing = false;
        smashSince = ticks - 1000;
        critPlan = false;
        mining = null;
        stuckAt = null;
        unreachable = 0;
        nextHeal = nextBow = nextAct = shieldReady = sprintReady = nextSwing = detourUntil = totemAt = ticks;
        // Les gestes rares ne partent pas tous à la première seconde
        nextSmash = ticks + 80 + r.nextInt(20);
        nextPearl = ticks + 120;
        nextWeb = ticks + 60;
    }

    /** Pendant le 3, 2, 1 : il regarde l'adversaire, sans bouger. */
    void wait(Player target) {
        ticks++;
        showHearts();
        stayAwake();
        if (present() && target != null) {
            aim(target.getLocation().toVector().add(new Vector(0, 1.3, 0)), 12);
        }
    }

    private static java.lang.reflect.Field activated;
    private static java.lang.reflect.Field clock;
    private static boolean noClock;

    /**
     * Paper met en veille les entités loin des joueurs : il resterait figé, son élan s'accumulerait sans freinage, et il
     * partirait d'un coup comme une fusée. On le garde éveillé pendant le combat.
     */
    private void stayAwake() {
        if (noClock || !present()) {
            return;
        }
        try {
            Object handle = body.getClass().getMethod("getHandle").invoke(body);
            if (activated == null) {
                activated = Class.forName("net.minecraft.world.entity.Entity").getField("activatedTick");
                clock = Class.forName("net.minecraft.server.MinecraftServer").getField("currentTick");
            }
            activated.setLong(handle, clock.getInt(null) + 20L);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            noClock = true; // autre version du serveur : il se réveille en approchant
        }
    }

    /** Chute après un saut à la charge de vent : sans dégâts, comme pour un joueur. */
    boolean softLanding() {
        return smashing || ticks - smashSince < 60;
    }

    // ───────────────────────────── Chaque tick du combat ─────────────────────────────

    void tick(Player target) {
        if (!present() || !body.isTicking()) {
            return; // son tronçon n'est pas encore actif : l'élan s'ajouterait sans aucun freinage
        }
        ticks++;
        showHearts();
        stayAwake();
        jump = false;
        if (match.kit.regen() && ticks % 80 == 0) {
            body.heal(1, EntityRegainHealthEvent.RegainReason.SATIATED);
        }
        refillTotem();
        if (target == null) {
            stopUse();
            return;
        }
        memory.addFirst(target.getLocation().toVector());
        if (memory.size() > MEMORY) {
            memory.removeLast();
        }
        Vector me = body.getLocation().toVector();
        Vector seen = seen();
        double dist = me.distance(seen);
        boolean sight = sees(target);
        unreachable = !sight || seen.getY() - me.getY() > 2.2 ? unreachable + 1 : 0;

        if (use == Use.EAT || use == Use.DRINK) {
            aim(chest(seen), level.turn);
            consume();
            walk(away(me, seen), false);
            return;
        }
        if (smashing) {
            smash(target, seen);
            return;
        }
        if (throwHeal() || startEating() || startDrinking(dist)) {
            walk(away(me, seen), false);
            return;
        }
        if (throwPearl(seen, dist, sight)) {
            walk(flat(me, seen), true);
            return;
        }
        if (leap(me, seen, dist, sight)) {
            return;
        }
        if (shootBow(seen, dist, sight)) {
            walk(rangedMove(me, seen, dist), false);
            return;
        }
        if (crystals(target, seen, dist)) {
            if (present() && match.fighting(target.getUniqueId())) {
                walk(meleeMove(me, seen, dist), false);
            }
            return;
        }
        if (webs(target, seen, dist, sight)) {
            return;
        }
        if (unreachable > 25 && dig(target)) {
            walk(flat(me, seen), false);
            return;
        }
        aim(chest(seen), level.turn);
        guard(target, dist);
        melee(target, dist);
        if (!present() || !match.fighting(target.getUniqueId())) {
            return;
        }
        walk(meleeMove(me, seen, dist), sprintWanted(dist));
    }

    // ───────────────────────────── Ce qu'il voit ─────────────────────────────

    /** Position de l'adversaire telle qu'il la perçoit : en retard, plus ou moins bien anticipée. */
    private Vector seen() {
        int d = Math.min(level.delay, memory.size() - 1);
        return memory.get(d).clone().add(speed(d).multiply(d * level.lead));
    }

    /** Vitesse de l'adversaire (blocs par tick), mesurée sur ses dernières positions connues. */
    private Vector speed(int from) {
        int last = Math.min(from + 4, memory.size() - 1);
        if (last <= from) {
            return new Vector();
        }
        Vector v = memory.get(from).clone().subtract(memory.get(last)).multiply(1.0 / (last - from));
        return v.lengthSquared() > 4 ? new Vector() : v; // une téléportation n'est pas une vitesse
    }

    private static Vector chest(Vector feet) {
        return feet.clone().add(new Vector(0, 1.1, 0));
    }

    private Vector eye() {
        return body.getLocation().toVector().add(new Vector(0, EYE, 0));
    }

    private boolean sees(Player t) {
        return clear(t.getEyeLocation().toVector()) || clear(chest(t.getLocation().toVector()));
    }

    private boolean clear(Vector to) {
        Vector from = eye();
        Vector d = to.clone().subtract(from);
        double len = d.length();
        return len < 0.1 || body.getWorld().rayTraceBlocks(from.toLocation(body.getWorld()), d.normalize(), len, FluidCollisionMode.NEVER, true) == null;
    }

    /** Vise-t-il vraiment l'adversaire, à portée et sans bloc entre eux ? */
    private boolean onTarget(Player t, double reach) {
        BoundingBox box = t.getBoundingBox();
        Vector from = eye();
        if (box.contains(from)) {
            return true;
        }
        Vector look = body.getLocation().getDirection();
        RayTraceResult hit = box.rayTrace(from, look, reach);
        return hit != null && body.getWorld().rayTraceBlocks(from.toLocation(body.getWorld()), look,
                Math.max(0.01, hit.getHitPosition().distance(from)), FluidCollisionMode.NEVER, true) == null;
    }

    private void aim(Vector point, double turn) {
        if (ticks % 7 == 0) {
            noiseYawTo = r.nextGaussian() * level.noise;
            noisePitchTo = r.nextGaussian() * level.noise * 0.5;
        }
        noiseYaw += (noiseYawTo - noiseYaw) * 0.3;
        noisePitch += (noisePitchTo - noisePitch) * 0.3;
        Vector d = point.clone().subtract(eye());
        if (d.lengthSquared() < 1.0e-4) {
            return;
        }
        Location l = new Location(null, 0, 0, 0).setDirection(d);
        yaw += (float) clamp(wrap(l.getYaw() + noiseYaw - yaw), turn);
        pitch = (float) Math.max(-90, Math.min(90, pitch + clamp(l.getPitch() + noisePitch - pitch, turn)));
        body.setRotation(yaw, pitch);
    }

    private void look(Vector dir) {
        Location l = new Location(null, 0, 0, 0).setDirection(dir);
        yaw = l.getYaw();
        pitch = l.getPitch();
        body.setRotation(yaw, pitch);
    }

    private static double wrap(double a) {
        return ((a + 180) % 360 + 360) % 360 - 180;
    }

    private static double clamp(double v, double max) {
        return Math.max(-max, Math.min(max, v));
    }

    // ───────────────────────────── Objets ─────────────────────────────

    private ItemStack hand() {
        return held < 0 ? null : inv[held];
    }

    private void hold(int slot) {
        if (held == slot) {
            return;
        }
        held = slot;
        body.getEquipment().setItemInMainHand(hand());
        lastAttack = ticks; // changer d'objet recharge le coup, comme pour un joueur
    }

    private void take(int slot) {
        ItemStack it = slot < 0 ? null : inv[slot];
        if (it == null) {
            return;
        }
        if (it.getAmount() <= 1) {
            inv[slot] = null;
        } else {
            it.setAmount(it.getAmount() - 1);
        }
        if (slot == held) {
            body.getEquipment().setItemInMainHand(hand());
        }
    }

    private int find(Material m) {
        for (int i = 0; i < 36; i++) {
            if (inv[i] != null && inv[i].getType() == m) {
                return i;
            }
        }
        return -1;
    }

    private int findPotion(Material m, PotionType type) {
        for (int i = 0; i < 36; i++) {
            if (inv[i] != null && inv[i].getType() == m && inv[i].getItemMeta() instanceof PotionMeta meta && meta.getBasePotionType() == type) {
                return i;
            }
        }
        return -1;
    }

    private static double modifiers(ItemStack it, Attribute a) {
        return it == null ? 0 : it.getType().getDefaultAttributeModifiers(EquipmentSlot.HAND).get(a).stream()
                .mapToDouble(AttributeModifier::getAmount).sum();
    }

    private static double attackDamage(ItemStack it) {
        return 1 + modifiers(it, Attribute.ATTACK_DAMAGE);
    }

    private static double attackSpeed(ItemStack it) {
        return 4 + modifiers(it, Attribute.ATTACK_SPEED);
    }

    /** La meilleure arme au corps à corps ({@code axe} : une hache d'abord, pour casser un bouclier) ; -1 : les poings. */
    private int meleeSlot(boolean axe) {
        int best = -1;
        double top = 4;
        for (int i = 0; i < 36; i++) {
            if (inv[i] == null) {
                continue;
            }
            if (axe && inv[i].getType().name().endsWith("_AXE")) {
                return i;
            }
            double dps = attackDamage(inv[i]) * attackSpeed(inv[i]);
            if (spear(inv[i])) {
                dps = Math.max(dps, 4.1); // frappe peu, mais de loin : toujours mieux que les poings
            }
            if (dps > top) {
                top = dps;
                best = i;
            }
        }
        return best;
    }

    private static boolean spear(ItemStack it) {
        return it != null && it.getType().name().endsWith("_SPEAR");
    }

    /** Sa portée : une lance touche plus loin. */
    private double reach() {
        return level.reach + (spear(hand()) ? 1.2 : 0);
    }

    private void stopUse() {
        if (use != Use.NONE) {
            use = Use.NONE;
            body.clearActiveItem();
        }
    }

    private void refillTotem() {
        ItemStack off = inv[Kit.OFFHAND];
        if (off != null && off.getType() == Material.TOTEM_OF_UNDYING
                && body.getEquipment().getItemInOffHand().getType() != Material.TOTEM_OF_UNDYING) {
            inv[Kit.OFFHAND] = null; // il vient de le sauver
            totemAt = ticks + level.act * 2;
        }
        if (inv[Kit.OFFHAND] == null && ticks >= totemAt) {
            int slot = find(Material.TOTEM_OF_UNDYING);
            if (slot >= 0) {
                inv[Kit.OFFHAND] = inv[slot];
                inv[slot] = null;
                body.getEquipment().setItemInOffHand(inv[Kit.OFFHAND]);
                if (slot == held) {
                    body.getEquipment().setItemInMainHand(null);
                }
            }
        }
    }

    // ───────────────────────────── Soins ─────────────────────────────

    private boolean hurt() {
        return body.getHealth() <= level.healAt && ticks >= nextHeal && !match.kit.noDamage();
    }

    /** Soupe avalée d'un geste, ou potion de soin jetée à ses pieds. */
    private boolean throwHeal() {
        if (!hurt()) {
            return false;
        }
        int soup = find(Material.MUSHROOM_STEW);
        if (soup >= 0) {
            stopUse();
            hold(soup);
            swing();
            body.heal(Duels.SOUP_HEAL, EntityRegainHealthEvent.RegainReason.EATING);
            sound(Sound.ENTITY_GENERIC_DRINK, 0.6f, 1.3f);
            take(soup);
            nextHeal = ticks + level.healDelay;
            return true;
        }
        int slot = findPotion(Material.SPLASH_POTION, PotionType.STRONG_HEALING);
        if (slot < 0) {
            return false;
        }
        stopUse();
        hold(slot);
        pitch = 85;
        body.setRotation(yaw, pitch);
        swing();
        ItemStack potion = inv[slot].clone();
        Vector v = body.getVelocity().setY(0).multiply(0.8).add(new Vector(0, -0.6, 0));
        body.launchProjectile(SplashPotion.class, v, p -> p.setItem(potion));
        sound(Sound.ENTITY_SPLASH_POTION_THROW, 0.5f, 0.5f);
        take(slot);
        nextHeal = ticks + level.healDelay;
        return true;
    }

    private boolean startEating() {
        if (!hurt() || body.getAbsorptionAmount() > 0) {
            return false;
        }
        int slot = find(Material.GOLDEN_APPLE);
        if (slot < 0) {
            return false;
        }
        begin(Use.EAT, slot);
        return true;
    }

    private boolean startDrinking(double dist) {
        if (!level.atLeast(BotLevel.MEDIUM) || dist < 8 || ticks < nextHeal || body.hasPotionEffect(PotionEffectType.SPEED)) {
            return false;
        }
        int slot = findPotion(Material.POTION, PotionType.STRONG_SWIFTNESS);
        if (slot < 0) {
            return false;
        }
        begin(Use.DRINK, slot);
        return true;
    }

    private void begin(Use what, int slot) {
        stopUse();
        hold(slot);
        use = what;
        useSlot = slot;
        useTicks = 0;
        body.startUsingItem(EquipmentSlot.HAND);
    }

    /** La pomme ou la potion est-elle finie ? (le jeu applique ses effets tout seul) */
    private void consume() {
        useTicks++;
        if (body.hasActiveItem() && useTicks < 60) {
            return;
        }
        boolean done = !body.hasActiveItem() && useTicks >= 20;
        stopUse();
        if (done) {
            take(useSlot);
        }
        nextHeal = ticks + level.healDelay;
        hold(meleeSlot(false));
    }

    // ───────────────────────────── Corps à corps ─────────────────────────────

    private double charge() {
        if (match != null && match.kit == Kit.RETRO) {
            return ticks - lastAttack >= 2 ? 1 : 0.3; // pas de temps de recharge, comme en 1.8
        }
        return Math.min(1, (ticks - lastAttack + 0.5) * attackSpeed(hand()) / 20);
    }

    private void melee(Player t, double dist) {
        hold(meleeSlot(t.isBlocking() && level.atLeast(BotLevel.MEDIUM)));
        double charge = charge();
        boolean ground = body.isOnGround();
        if (critPlan && ground && dist < 3.6 && charge > 0.55 && use == Use.NONE && !match.arena.sumo) {
            jump = true;
        }
        if (charge < 0.92 || ticks < nextSwing || use == Use.SHIELD) {
            return;
        }
        if (critPlan && dist < 3.6 && ticks - nextSwing < 16 && (ground || body.getVelocity().getY() > -0.05)) {
            return; // il attend de retomber
        }
        if (t.getNoDamageTicks() > t.getMaximumNoDamageTicks() / 2 && level.atLeast(BotLevel.HARD)) {
            return;
        }
        if (onTarget(t, reach())) {
            strike(t, false);
        } else if (lunge(dist)) {
            swung();
        } else if (dist < reach() && r.nextInt(12) == 0) {
            // Un coup dans le vide, ça arrive
            swing();
            sound(Sound.ENTITY_PLAYER_ATTACK_NODAMAGE, 0.6f, 1f);
            swung();
        }
    }

    /** Ruée de la lance : un coup dans le vide le lance vers l'adversaire, à mi-distance. */
    private boolean lunge(double dist) {
        ItemStack w = hand();
        int l = w == null ? 0 : w.getEnchantmentLevel(Enchantment.LUNGE);
        if (l == 0 || dist < 5 || dist > 9 || match.arena.sumo || !body.isOnGround() || !level.atLeast(BotLevel.MEDIUM) || r.nextInt(10) != 0) {
            return false;
        }
        swing();
        sound(Sound.ITEM_TRIDENT_RIPTIDE_1, 0.5f, 1.5f);
        body.setVelocity(body.getVelocity().add(body.getLocation().getDirection().setY(0).multiply(0.35 * l)));
        return true;
    }

    private void swung() {
        lastAttack = ticks;
        nextSwing = ticks + (int) Math.ceil(20 / attackSpeed(hand())) + (level.lazy == 0 ? 0 : r.nextInt(level.lazy + 1));
        critPlan = !match.kit.noDamage() && !spear(hand()) && r.nextDouble() < level.crit;
    }

    /** Un coup, avec la formule de dégâts d'un joueur. {@code smash} : coup de masse en tombant. */
    private void strike(Player t, boolean smash) {
        ItemStack w = hand();
        double f = charge();
        float fall = body.getFallDistance();
        boolean falling = !body.isOnGround() && fall > 0 && !body.isInWater();
        boolean sprint = sprinting && !falling && f > 0.9 && ticks >= sprintReady;
        boolean crit = falling && f > 0.9 && !smash && !spear(w); // une lance ne fait pas de coup critique
        double damage = attackDamage(w) * (0.2 + f * f * 0.8);
        if (smash) {
            damage += fall <= 3 ? 4 * fall : fall <= 8 ? 12 + 2 * (fall - 3) : 22 + (fall - 8);
            damage += 0.5 * w.getEnchantmentLevel(Enchantment.DENSITY) * fall;
        }
        if (crit) {
            damage *= 1.5;
        }
        int sharp = w == null ? 0 : w.getEnchantmentLevel(Enchantment.SHARPNESS);
        damage += sharp > 0 ? (0.5 * sharp + 0.5) * f : 0;

        Vector dir = t.getLocation().toVector().subtract(body.getLocation().toVector()).setY(0);
        dir = dir.lengthSquared() < 1.0e-4 ? body.getLocation().getDirection().setY(0) : dir;
        dir = dir.lengthSquared() < 1.0e-4 ? new Vector(0, 0, 1) : dir.normalize();
        boolean blocked = t.isBlocking() && t.getLocation().getDirection().setY(0).dot(dir) < 0;
        boolean lands = t.getNoDamageTicks() <= t.getMaximumNoDamageTicks() / 2;
        boolean ground = ((Entity) t).isOnGround();

        swing();
        t.damage(damage, DamageSource.builder(smash ? DamageType.MACE_SMASH : DamageType.PLAYER_ATTACK)
                .withCausingEntity(body).withDirectEntity(body).build());
        if (!present()) {
            return; // manche finie sur ce coup
        }
        sound(smash ? Sound.ITEM_MACE_SMASH_GROUND : crit ? Sound.ENTITY_PLAYER_ATTACK_CRIT : sprint ? Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK
                : Sound.ENTITY_PLAYER_ATTACK_STRONG, 1f, 1f);
        swung();
        if (!match.fighting(t.getUniqueId())) {
            return;
        }
        if (blocked && w != null && w.getType().name().endsWith("_AXE")) {
            t.setCooldown(Material.SHIELD, 100);
            t.clearActiveItem();
        }
        if (lands && !blocked) {
            if (crit) {
                t.getWorld().spawnParticle(Particle.CRIT, t.getLocation().add(0, 1.2, 0), 10, 0.3, 0.4, 0.3, 0.2);
            }
            int fire = w == null ? 0 : w.getEnchantmentLevel(Enchantment.FIRE_ASPECT);
            if (fire > 0) {
                t.setFireTicks(Math.max(t.getFireTicks(), 80 * fire));
            }
            // Recul d'un coup entre joueurs : celui d'un monstre s'ajoute au précédent et enverrait de plus en plus loin
            AttributeInstance kr = t.getAttribute(Attribute.KNOCKBACK_RESISTANCE);
            double keep = 1 - Math.min(1, kr == null ? 0 : kr.getValue());
            double push = (sprint ? 0.7 : 0.4) * keep;
            t.setVelocity(dir.clone().multiply(push).setY(ground ? 0.4 * keep : 0));
        }
        if (sprint) {
            sprintReady = ticks + level.sprintReset;
            body.setVelocity(body.getVelocity().multiply(new Vector(0.6, 1, 0.6)));
        }
    }

    /**
     * Pare-t-il ce coup avec son bouclier, levé et tourné du bon côté ? Le serveur ne le gère que pour les vrais joueurs :
     * un mannequin qui bloque prendrait le coup entier, sans même son armure.
     */
    boolean parries(EntityDamageEvent event) {
        if (use != Use.SHIELD || !body.hasActiveItem() || body.getActiveItemUsedTime() < 5) {
            return false;
        }
        switch (event.getCause()) {
            case ENTITY_ATTACK, ENTITY_SWEEP_ATTACK, PROJECTILE, ENTITY_EXPLOSION, BLOCK_EXPLOSION -> { }
            default -> {
                return false;
            }
        }
        Location from = event.getDamageSource().getSourceLocation();
        if (from == null || from.getWorld() != body.getWorld()) {
            return false;
        }
        Vector to = from.toVector().subtract(body.getLocation().toVector()).setY(0);
        if (to.dot(body.getEyeLocation().getDirection().setY(0)) <= 0) {
            return false; // dans le dos
        }
        boolean axe = event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                && event.getDamageSource().getCausingEntity() instanceof LivingEntity by && by.getEquipment() != null
                && by.getEquipment().getItemInMainHand().getType().name().endsWith("_AXE");
        sound(axe ? Sound.ITEM_SHIELD_BREAK : Sound.ITEM_SHIELD_BLOCK, 1f, 1f);
        if (axe) {
            stopUse(); // une hache casse la garde pour 5 s, comme pour un joueur
            shieldReady = ticks + 100;
        }
        return true;
    }

    /** Lève et baisse son bouclier entre ses coups. */
    private void guard(Player t, double dist) {
        ItemStack off = inv[Kit.OFFHAND];
        if (off == null || off.getType() != Material.SHIELD) {
            return;
        }
        if (use == Use.SHIELD) {
            if (!body.hasActiveItem()) {
                use = Use.NONE; // cassé par une hache
                shieldReady = ticks + 100;
            } else if (ticks >= shieldUntil || dist < 4 && charge() >= 0.7) {
                stopUse();
                shieldReady = ticks + 10;
            }
            return;
        }
        boolean shot = dist > 5 && t.hasActiveItem() && t.getActiveItem().getType() == Material.BOW;
        if (use == Use.NONE && ticks >= shieldReady && (shot || dist < 4.5 && charge() < 0.6) && r.nextDouble() < level.shield * level.shield) {
            use = Use.SHIELD;
            shieldUntil = ticks + 12 + r.nextInt(20);
            body.startUsingItem(EquipmentSlot.OFF_HAND);
        }
    }

    // ───────────────────────────── Masse et charge de vent ─────────────────────────────

    private boolean leap(Vector me, Vector seen, double dist, boolean sight) {
        int mace = find(Material.MACE);
        int wind = find(Material.WIND_CHARGE);
        if (mace < 0 || wind < 0 || ticks < nextSmash || dist < 2.5 || dist > 10 || !sight || !body.isOnGround() || match.arena.sumo) {
            return false;
        }
        stopUse();
        take(wind);
        swing();
        pitch = 85;
        body.setRotation(yaw, pitch);
        body.getWorld().spawnParticle(Particle.GUST_EMITTER_SMALL, body.getLocation(), 1);
        sound(Sound.ENTITY_WIND_CHARGE_WIND_BURST, 1f, 1f);
        // Environ 6 blocs de haut ; l'élan l'amène au-dessus de l'adversaire
        body.setVelocity(flat(me, seen).multiply(dist / 10.5).setY(1.05));
        hold(mace);
        smashing = true;
        smashSince = ticks;
        return true;
    }

    private void smash(Player t, Vector seen) {
        Vector v = body.getVelocity();
        if (body.isOnGround() && ticks - smashSince > 4 || body.isInWater() || ticks - smashSince > 100) {
            smashing = false;
            nextSmash = ticks + 30 + level.lazy * 12 + r.nextInt(40);
            return;
        }
        hold(find(Material.MACE));
        aim(chest(seen), Math.max(30, level.turn));
        Vector to = flat(body.getLocation().toVector(), seen);
        double off = Math.hypot(seen.getX() - body.getX(), seen.getZ() - body.getZ());
        body.setVelocity(v.add(to.multiply(Math.min(1, off) * 0.026)));
        if (v.getY() < 0 && body.getFallDistance() > 1.5 && onTarget(t, level.reach)) {
            strike(t, true);
            if (present()) {
                body.setFallDistance(0);
                body.setVelocity(body.getVelocity().setY(0.1));
            }
        }
    }

    // ───────────────────────────── Arc et perles ─────────────────────────────

    private boolean shootBow(Vector seen, double dist, boolean sight) {
        int slot = find(Material.BOW);
        if (slot < 0) {
            return false;
        }
        boolean infinite = inv[slot].containsEnchantment(Enchantment.INFINITY);
        int arrows = find(Material.ARROW);
        boolean archer = match.kit == Kit.BOW;
        double near = archer ? 4.5 : 10;
        if (arrows < 0 || use == Use.BOW && (dist < 3 || !sight && useTicks > 40)) {
            if (use == Use.BOW) {
                stopUse();
                nextBow = ticks + 10;
            }
            return false;
        }
        if (use == Use.BOW) {
            useTicks++;
            Vector feet = seen.clone().add(speed(0).multiply(dist / 2.8 * level.lead));
            Vector arc = arc(eye(), chest(feet), 3, 0.05);
            aim(eye().add(arc), level.turn);
            if (useTicks >= 21 + level.lazy / 2 && sight) {
                stopUse();
                nextBow = ticks + level.lazy / 2;
                ItemStack bow = inv[slot].clone();
                body.launchProjectile(Arrow.class, miss(arc, level.bowError), a -> {
                    a.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
                    a.setCritical(true);
                    a.setWeapon(bow);
                });
                sound(Sound.ENTITY_ARROW_SHOOT, 1f, 1f);
                if (!infinite) {
                    take(arrows);
                }
            }
            return true;
        }
        if (sight && dist > near && ticks >= nextBow && use == Use.NONE) {
            begin(Use.BOW, slot);
            return true;
        }
        if (archer && sight && dist > near) {
            aim(chest(seen), level.turn);
            return true;
        }
        return false;
    }

    private boolean throwPearl(Vector seen, double dist, boolean sight) {
        if (!level.atLeast(BotLevel.HARD) || dist < 12 || ticks < nextPearl || !sight) {
            return false;
        }
        int slot = find(Material.ENDER_PEARL);
        if (slot < 0) {
            return false;
        }
        stopUse();
        hold(slot);
        Vector me = body.getLocation().toVector();
        Vector v = arc(eye(), seen.clone().subtract(flat(me, seen).multiply(2)), 1.5, 0.03);
        look(v);
        swing();
        body.launchProjectile(EnderPearl.class, v);
        sound(Sound.ENTITY_ENDER_PEARL_THROW, 0.5f, 0.5f);
        take(slot);
        nextPearl = ticks + 240;
        return true;
    }

    private Vector miss(Vector v, double degrees) {
        double speed = v.length();
        Location l = new Location(null, 0, 0, 0).setDirection(v);
        l.setYaw((float) (l.getYaw() + r.nextGaussian() * degrees));
        l.setPitch((float) Math.max(-90, Math.min(90, l.getPitch() + r.nextGaussian() * degrees * 0.6)));
        return l.getDirection().multiply(speed);
    }

    /**
     * Vitesse de départ d'un projectile pour passer par {@code to} : il vise au-dessus, de ce que la gravité fera perdre
     * en route (frottement de l'air : 1 % par tick).
     */
    static Vector arc(Vector from, Vector to, double speed, double gravity) {
        Vector d = to.clone().subtract(from);
        double flat = Math.hypot(d.getX(), d.getZ());
        double up = d.getY();
        for (int i = 0; i < 6; i++) {
            double len = Math.hypot(flat, up);
            double t = -Math.log(Math.max(0.05, 1 - len * 0.01 / speed)) / 0.01;
            double drop = gravity / 0.01 * (t - (1 - Math.pow(0.99, t)) / 0.01);
            up = d.getY() + drop;
        }
        return new Vector(d.getX(), up, d.getZ()).normalize().multiply(speed);
    }

    // ───────────────────────────── Cristaux ─────────────────────────────

    /** Obsidienne près de l'adversaire, cristal dessus, puis explosion : un geste à la fois. Vrai : geste fait. */
    private boolean crystals(Player t, Vector seen, double dist) {
        if (match.kit != Kit.CRYSTAL && !match.kit.custom() || ticks < nextAct || dist > 5.5 || use != Use.NONE) {
            return false;
        }
        World w = body.getWorld();
        Vector eye = eye();
        Vector me = body.getLocation().toVector();
        // Un cristal à portée, pas sous ses propres pieds (et de quoi encaisser) : il le fait sauter
        boolean safe = body.getHealth() + body.getAbsorptionAmount() > 12 || inv[Kit.OFFHAND] != null;
        for (Entity e : w.getNearbyEntities(seen.toLocation(w), 3, 3, 3, x -> x instanceof EnderCrystal)) {
            Vector at = e.getLocation().toVector();
            if (safe && at.distance(eye) < 4.5 && at.distance(seen) < 3.5 && at.distance(me) > 1.5) {
                look(at.clone().subtract(eye));
                swing();
                duels.blame(t.getUniqueId(), id);
                nextAct = ticks + level.act;
                Location l = e.getLocation();
                w.createExplosion(e, l, 6f, false, true);
                e.remove();
                return true;
            }
        }
        if (find(Material.END_CRYSTAL) < 0) {
            return false;
        }
        Block best = null;
        double score = Double.NEGATIVE_INFINITY;
        Block feet = seen.toLocation(w).getBlock();
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                for (int y = -1; y <= 0; y++) {
                    Block b = feet.getRelative(x, y, z);
                    boolean ready = b.getType() == Material.OBSIDIAN || b.getType() == Material.BEDROCK;
                    Vector top = b.getLocation().toVector().add(new Vector(0.5, 1, 0.5));
                    if (top.distance(eye) > 4.5 || top.distance(me) < 2 || !empty(b.getRelative(BlockFace.UP), 2)) {
                        continue;
                    }
                    if (!ready && (find(Material.OBSIDIAN) < 0 || !b.getType().isAir() || b.getRelative(BlockFace.DOWN).isPassable()
                            || !empty(b, 1) || !match.arena.insideBlock(b.getX(), b.getZ()))) {
                        continue;
                    }
                    double s = (ready ? 2 : 0) - top.distance(seen) + top.distance(me) * 0.4;
                    if (s > score) {
                        score = s;
                        best = b;
                    }
                }
            }
        }
        if (best == null) {
            return false;
        }
        Location top = best.getLocation().add(0.5, 1, 0.5);
        look(top.toVector().subtract(eye));
        swing();
        nextAct = ticks + level.act;
        if (best.getType().isAir()) {
            best.setType(Material.OBSIDIAN, false);
            duels.arenas.touch(best);
            take(find(Material.OBSIDIAN));
            w.playSound(top, Sound.BLOCK_STONE_PLACE, 1f, 0.8f);
        } else {
            w.spawn(top, EnderCrystal.class, c -> {
                c.setShowingBottom(false);
                c.setPersistent(false);
            });
            take(find(Material.END_CRYSTAL));
        }
        return true;
    }

    // ───────────────────────────── Toiles d'araignée ─────────────────────────────

    /** Pris dans une toile posée, il la coupe ; sinon il en pose une sous les pieds de l'adversaire. Vrai : il n'a rien fait d'autre. */
    private boolean webs(Player t, Vector seen, double dist, boolean sight) {
        if (!match.kit.build()) {
            return false;
        }
        Block feet = body.getLocation().getBlock();
        for (Block b : new Block[]{feet, feet.getRelative(BlockFace.UP)}) {
            if (b.getType() != Material.COBWEB || !duels.arenas.placed(b)) {
                continue;
            }
            if (!b.equals(mining)) {
                mining = b;
                mined = 0;
            }
            stopUse();
            hold(meleeSlot(false));
            look(b.getLocation().toVector().add(new Vector(0.5, 0.5, 0.5)).subtract(eye()));
            if (mined % 4 == 0) {
                swing();
            }
            // À l'épée, une toile tient environ 8 ticks
            if (++mined >= 8 + level.lazy) {
                b.getWorld().playSound(b.getLocation(), b.getBlockData().getSoundGroup().getBreakSound(), 1f, 1f);
                b.setType(Material.AIR);
                duels.arenas.touch(b);
                mining = null;
            }
            return true;
        }
        int web = find(Material.COBWEB);
        if (web < 0 || !level.atLeast(BotLevel.MEDIUM) || ticks < nextWeb || use != Use.NONE || !sight || dist < 1.6 || dist > 4) {
            return false;
        }
        Block at = seen.toLocation(body.getWorld()).getBlock();
        if (!at.getType().isAir() || at.getRelative(BlockFace.DOWN).isPassable() || !match.arena.insideBlock(at.getX(), at.getZ())
                || at.equals(feet) || at.getY() < Arena.SURFACE) {
            return false;
        }
        hold(web);
        look(at.getLocation().toVector().add(new Vector(0.5, 0.2, 0.5)).subtract(eye()));
        swing();
        at.setType(Material.COBWEB, false);
        duels.arenas.touch(at);
        at.getWorld().playSound(at.getLocation(), at.getBlockData().getSoundGroup().getPlaceSound(), 1f, 1f);
        take(web);
        nextWeb = ticks + 60 + level.act * 8 + r.nextInt(40);
        return true;
    }

    /** {@code height} blocs libres (ni bloc, ni entité) à partir de celui-ci. */
    private static boolean empty(Block b, int height) {
        for (int i = 0; i < height; i++) {
            if (!b.getRelative(0, i, 0).getType().isAir()) {
                return false;
            }
        }
        return b.getWorld().getNearbyEntities(new BoundingBox(b.getX(), b.getY(), b.getZ(), b.getX() + 1, b.getY() + height, b.getZ() + 1)).isEmpty();
    }

    // ───────────────────────────── Blocs posés devant lui ─────────────────────────────

    /** Casse les blocs posés par l'adversaire pour se cacher ou se percher (jamais le décor). */
    private boolean dig(Player t) {
        if (!match.kit.build()) {
            return false;
        }
        Block wall = null;
        World w = body.getWorld();
        Vector from = eye();
        for (double h : new double[]{1.1, 0.2, -0.5}) {
            Vector d = t.getLocation().toVector().add(new Vector(0, h, 0)).subtract(from);
            RayTraceResult hit = w.rayTraceBlocks(from.toLocation(w), d.clone().normalize(), Math.min(4.5, d.length()), FluidCollisionMode.NEVER, true);
            if (hit != null && hit.getHitBlock() != null && duels.arenas.placed(hit.getHitBlock())) {
                wall = hit.getHitBlock();
                break;
            }
        }
        if (wall == null) {
            mining = null;
            return false;
        }
        if (!wall.equals(mining)) {
            mining = wall;
            mined = 0;
        }
        look(wall.getLocation().toVector().add(new Vector(0.5, 0.5, 0.5)).subtract(from));
        Location middle = wall.getLocation().add(0.5, 0.5, 0.5);
        if (mined % 4 == 0) {
            swing();
            w.spawnParticle(Particle.BLOCK, middle, 4, 0.3, 0.3, 0.3, wall.getBlockData());
        }
        int need = (wall.getType() == Material.OBSIDIAN ? 35 : 10) + level.lazy;
        if (++mined >= need) {
            w.spawnParticle(Particle.BLOCK, middle, 25, 0.3, 0.3, 0.3, wall.getBlockData());
            w.playSound(middle, wall.getBlockData().getSoundGroup().getBreakSound(), 1f, 0.8f);
            wall.setType(Material.AIR);
            duels.arenas.touch(wall);
            mining = null;
        }
        return true;
    }

    // ───────────────────────────── Déplacements ─────────────────────────────

    /** Direction horizontale (longueur 1) de {@code a} vers {@code b}. */
    private static Vector flat(Vector a, Vector b) {
        Vector d = b.clone().subtract(a).setY(0);
        return d.lengthSquared() < 1.0e-6 ? new Vector(0, 0, 1) : d.normalize();
    }

    private Vector away(Vector me, Vector seen) {
        return flat(seen, me).add(side(flat(me, seen)).multiply(0.6));
    }

    /** Sur le côté ; il change de sens de temps en temps. */
    private Vector side(Vector f) {
        if (ticks >= strafeUntil) {
            strafeSide = r.nextBoolean() ? 1 : -1;
            strafeUntil = ticks + 8 + r.nextInt(30);
        }
        return new Vector(-f.getZ(), 0, f.getX()).multiply(strafeSide);
    }

    private boolean sprintWanted(double dist) {
        if (match.arena.sumo && level.atLeast(BotLevel.MEDIUM)) {
            return dist > 1; // au sumo, seul compte le recul d'un coup donné en courant
        }
        return use == Use.NONE && (level == BotLevel.EASY ? dist > 5 : dist > 2);
    }

    private Vector meleeMove(Vector me, Vector seen, double dist) {
        Vector f = flat(me, seen);
        Vector s = side(f).multiply(level.strafe);
        if (match.arena.sumo) {
            return sumoMove(me, seen, f, s, dist);
        }
        if (dist > 5) {
            if (level.atLeast(BotLevel.MEDIUM) && dist > 8 && body.isOnGround() && r.nextInt(8) == 0) {
                jump = true;
            }
            return f;
        }
        // Il recule d'un pas le temps de recharger son coup, puis revient frapper
        if (level.atLeast(BotLevel.HARD) && charge() < 0.55 && dist < 3.2 && !match.kit.noDamage()) {
            return f.multiply(-0.6).add(s);
        }
        if (spear(hand()) && level.atLeast(BotLevel.HARD)) {
            // La lance touche de plus loin : il garde l'autre au bout de la sienne
            return dist > reach() - 0.3 ? f.add(s.multiply(0.4)) : dist > 3 ? s : f.multiply(-1).add(s.multiply(0.5));
        }
        return dist > 2.3 ? f.add(s.multiply(0.6)) : dist > 1.3 ? f.multiply(0.35).add(s) : f.multiply(-0.4).add(s);
    }

    /** Sumo : garder le milieu, pour que l'adversaire soit toujours celui qui a le vide dans le dos. */
    private Vector sumoMove(Vector me, Vector seen, Vector f, Vector s, double dist) {
        Vector center = match.arena.center().toVector();
        Vector in = flat(me, center);
        double off = Math.hypot(me.getX() - center.getX(), me.getZ() - center.getZ());
        if (off > 4.5 && !body.isOnGround() && level.atLeast(BotLevel.MEDIUM)) {
            return in; // poussé vers le bord : il se rattrape en l'air
        }
        // L'adversaire est plus au bord que lui : il pousse. Sinon il repasse d'abord du côté du milieu
        double his = Math.hypot(seen.getX() - center.getX(), seen.getZ() - center.getZ());
        double pull = his > off ? 0 : Math.max(0, Math.min(1, (off - 1.5) / 3)) * level.strafe * 1.5;
        return f.multiply(dist > 1.2 ? 1 : 0.2).add(s.multiply(0.3)).add(in.multiply(pull));
    }

    private Vector rangedMove(Vector me, Vector seen, double dist) {
        Vector f = flat(me, seen);
        double back = dist < 8 && level.atLeast(BotLevel.MEDIUM) ? -0.8 : dist > 18 ? 0.8 : 0;
        return side(f).multiply(Math.max(0.3, level.strafe)).add(f.multiply(back));
    }

    /** Un pas dans cette direction, avec l'accélération d'un joueur (le moteur applique la friction). */
    private void walk(Vector dir, boolean sprint) {
        Vector v = body.getVelocity();
        boolean ground = body.isOnGround();
        boolean liquid = body.isInWater() || body.isInLava();
        sprinting = false;
        if (dir.lengthSquared() > 1.0e-4) {
            dir = steer(dir.clone().normalize());
            sprinting = sprint;
            double speed = sprint ? 0.13 : 0.1;
            PotionEffect fast = body.getPotionEffect(PotionEffectType.SPEED);
            if (fast != null) {
                speed *= 1 + 0.2 * (fast.getAmplifier() + 1);
            }
            if (use != Use.NONE) {
                speed *= 0.2; // il mange, tend son arc ou se protège
            }
            double accel = (liquid ? 0.02 : ground ? speed : sprint ? 0.026 : 0.02) * 0.98;
            v.add(dir.clone().multiply(accel));
        }
        if (liquid) {
            v.setY(Math.min(0.3, v.getY() + 0.06));
        } else if (jump && ground) {
            v.setY(0.42);
            if (sprinting) {
                v.add(dir.clone().multiply(0.2));
            }
        }
        body.setVelocity(v);
    }

    /** Saute une marche, contourne un mur ou la lave, et ne marche pas dans le vide. */
    private Vector steer(Vector dir) {
        Location l = body.getLocation();
        if (ticks < detourUntil) {
            dir = dir.clone().rotateAroundY(Math.toRadians(80 * detourSide));
        }
        if (ticks % 20 == 0) {
            Vector now = l.toVector();
            if (stuckAt != null && stuckAt.distanceSquared(now) < 0.04 && unreachable > 10) {
                detourSide = -detourSide;
                detourUntil = ticks + 15 + r.nextInt(15);
                jump = true;
            }
            stuckAt = now;
        }
        Block ahead = l.clone().add(dir.clone().multiply(0.8)).getBlock();
        boolean wall = !ahead.isPassable() && ahead.getBoundingBox().getMaxY() - l.getY() > 0.6;
        boolean above = !ahead.getRelative(BlockFace.UP).isPassable();
        boolean tooHigh = above || !l.getBlock().getRelative(0, 2, 0).isPassable();
        if (wall && !tooHigh) {
            jump = true;
        } else if ((wall || above || ahead.getType() == Material.LAVA) && ticks >= detourUntil) {
            detourSide = r.nextBoolean() ? 1 : -1;
            detourUntil = ticks + 12 + r.nextInt(12);
        }
        if (body.isOnGround() && !supported(l.clone().add(dir.clone().multiply(1.3)))) {
            sprintReady = Math.max(sprintReady, ticks + 2);
            jump = false;
            return flat(l.toVector(), match.arena.center().toVector()); // le bord : il revient vers le centre
        }
        return dir;
    }

    private static boolean supported(Location l) {
        Block b = l.getBlock();
        for (int i = 0; i < 4; i++) {
            Block under = b.getRelative(0, -i, 0);
            if (!under.isPassable() || under.isLiquid()) {
                return true;
            }
        }
        return false;
    }

    private void sound(Sound s, float volume, float tone) {
        body.getWorld().playSound(body.getLocation(), s, SoundCategory.PLAYERS, volume, tone);
    }
}
