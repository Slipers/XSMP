package fr.slipers.xsmp.doom;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.boss.Creatures;
import fr.slipers.xsmp.boss.Fx;
import fr.slipers.xsmp.rig.Rig;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Les pouvoirs de l'armure de Doom, pour celui qui l'a éveillée et la porte en entier. Une réserve d'énergie alimente
 * l'éclair (main vide + F), le bouclier (accroupi + F), le grand bond (accroupi + saut), et en vol la poussée (saut
 * maintenu), l'arrêt sur place (accroupi) et le piqué (accroupi + saut). Au sol elle se remplit seule ; en l'air, seulement
 * avec le charbon de son sac, qui brûle quand elle est presque vide. Planer, ne craindre ni les chutes ni l'eau et frapper
 * à mains nues ne coûtent rien.
 */
public final class DoomPowers implements Listener {

    static final int GREEN = 0x3dff8e;
    private static final double MAX = 100;
    private static final double REGEN = 0.3;
    private static final double BOLT_COST = 30;
    private static final double SHIELD_COST = 45;
    private static final double LEAP_COST = 12;
    private static final double THRUST_COST = 0.2;
    private static final double HOVER_COST = 0.1;
    private static final double DIVE_COST = 20;
    /** Blocs par tick : une fusée d'élytres plafonne à 1,67. */
    private static final double SPEED = 2.2;
    private static final double DIVE_SPEED = 2.7;
    private static final double DIVE_RANGE = 5;
    /** En vol, le charbon s'allume sous ce niveau d'énergie ; il en brûle un tous les {@code BURN} ticks, jusqu'au plein. */
    private static final double LOW = 15;
    private static final int BURN = 8;
    private static final NamespacedKey FLOAT = new NamespacedKey("xsmp", "doom_vol");
    private static final double BOLT_RANGE = 24;
    private static final int SHIELD_TIME = 80;
    private static final double SHIELD_HOLDS = 30;
    private static final int SHIELD_REST = 200;

    private static final class Wearer {
        double energy = MAX;
        long bolt;
        long ward;
        int shield;
        double absorb;
        int held;
        long grounded = -100;
        long used = -100;
        long shown = -100;
        Rig dome;
        boolean crouched;
        /** Où il était au tick d'avant, et ce qu'il a parcouru depuis. */
        Location last;
        Vector moved = new Vector();
        /** Son allure, lissée : ses déplacements n'arrivent pas un par tick. */
        double pace;
        /** Vitesse et direction de la poussée (0 : coupée). */
        double speed;
        Vector aim;
        /** Depuis combien de ticks il est arrêté en l'air, ou en piqué (0 : non). */
        int hover;
        int dive;
        int stuck;
        /** Le plein en vol est en cours, et l'énergie déjà brûlée qui n'est pas encore passée dans la réserve. */
        boolean filling;
        double burnt;
        long burned = -100;
    }

    private final XSMPPlugin plugin;
    private final Doom doom;
    private final Map<UUID, Wearer> wearers = new HashMap<>();
    private BukkitTask task;
    private long ticks;
    /** Un pouvoir frappe en ce moment : le bonus des poings ne s'ajoute pas. */
    private boolean striking;

    DoomPowers(XSMPPlugin plugin, Doom doom) {
        this.plugin = plugin;
        this.doom = doom;
    }

    void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 1L);
    }

    void shutdown() {
        if (task != null) {
            task.cancel();
        }
        wearers.forEach((id, w) -> stop(Bukkit.getPlayer(id), w));
        wearers.clear();
    }

    /** Ses pouvoirs répondent en ce moment. */
    public boolean active(Player p) {
        return wearers.containsKey(p.getUniqueId());
    }

    /** Sa jauge est affichée en ce moment : personne d'autre n'écrit à cet endroit. */
    public boolean gauge(Player p) {
        Wearer w = wearers.get(p.getUniqueId());
        return w != null && ticks - w.shown < 12;
    }

    public double energy(Player p) {
        Wearer w = wearers.get(p.getUniqueId());
        return w == null ? 0 : w.energy;
    }

    private static void stop(Player p, Wearer w) {
        w.hover = 0;
        if (p != null) {
            weight(p, true);
        }
        if (w.dome != null) {
            w.dome.remove();
            w.dome = null;
        }
    }

    // ───────────────────────────── Chaque tick ─────────────────────────────

    private void tick() {
        ticks++;
        if (ticks % 10 == 0) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                doom.refresh(p);
                boolean on = doom.awake(p.getUniqueId()) && !p.isDead() && p.getGameMode() != GameMode.SPECTATOR && Doom.wearsAll(p);
                if (on && !wearers.containsKey(p.getUniqueId())) {
                    wearers.put(p.getUniqueId(), new Wearer());
                    p.playSound(p, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.8f, 0.7f);
                } else if (!on && wearers.containsKey(p.getUniqueId())) {
                    stop(p, wearers.remove(p.getUniqueId()));
                }
            }
        }
        for (UUID id : List.copyOf(wearers.keySet())) {
            Player p = Bukkit.getPlayer(id);
            Wearer w = wearers.get(id);
            if (p == null) {
                stop(null, w);
                wearers.remove(id);
                continue;
            }
            step(p, w);
        }
    }

    private boolean grounded(Player p) {
        return plugin.combat() != null && plugin.combat().inCombat(p) && !plugin.getConfig().getBoolean("doom.vol-en-combat", false);
    }

    private void step(Player p, Wearer w) {
        boolean menu = plugin.worldMenus().isOpen(p);
        var in = p.getCurrentInput();
        boolean jump = in.isJump() && !menu;
        boolean sneak = in.isSneak() && !menu;
        boolean press = jump && w.held == 0;
        boolean crouch = sneak && !w.crouched;
        w.held = jump ? w.held + 1 : 0;
        w.crouched = sneak;
        Location at = p.getLocation();
        w.moved = w.last == null || w.last.getWorld() != at.getWorld() ? new Vector() : at.toVector().subtract(w.last.toVector());
        w.pace += (Math.min(3.4, w.moved.length()) - w.pace) * 0.35;
        w.last = at;
        boolean ground = ((Entity) p).isOnGround();
        if (ground) {
            w.grounded = ticks;
        }
        boolean carried = p.isInsideVehicle() || p.isInWater() || p.isInLava() || p.isClimbing();
        if (press && sneak && ticks - w.grounded <= 3 && !carried && !grounded(p) && spend(p, w, LEAP_COST)) {
            leap(p);
        }
        fly(p, w, press && sneak && ticks - w.grounded > 3, crouch, menu || ground || carried);
        if (flying(p, w)) {
            refuel(p, w);
        } else if (carried || ticks - w.grounded <= 12) {
            // Au sol (un saut ne compte pas pour du vol)
            w.filling = false;
            w.energy = Math.min(MAX, w.energy + REGEN);
        }
        if (w.shield > 0) {
            shield(p, w);
        }
        if (ticks % 20 == 0 && p.getRemainingAir() < p.getMaximumAir()) {
            p.setRemainingAir(p.getMaximumAir());
        }
        if (ticks % 4 == 0 && !menu && ticks > w.shown && (w.energy < MAX || flying(p, w) || ticks - w.used < 30)) {
            w.shown = ticks;
            p.sendActionBar(Text.mm(bar(p, w)));
        }
    }

    /** La réserve, et en vol le charbon qui lui reste. */
    private String bar(Player p, Wearer w) {
        int n = (int) Math.round(w.energy / MAX * 50);
        String full = ticks - w.burned < 12 ? "#ffb14d" : w.energy < 30 ? "#c9b45a" : "#3dff8e";
        int coal = flying(p, w) && p.getGameMode() != GameMode.CREATIVE ? coal(p) : -1;
        return "<" + full + ">⚡ " + "|".repeat(n) + "<#33453c>" + "|".repeat(50 - n) + (coal < 0 ? "" : " <white><sprite:items:item/coal></white> <" + (coal == 0 ? "#ff8a96" : "#c9d3e6") + ">" + coal)
                + (w.shield > 0 ? " <#b9ffd6>🛡 " + (int) Math.ceil(w.absorb) : "");
    }

    /** Un mot à la place de la jauge, un court instant. */
    private void tell(Player p, Wearer w, String mm) {
        if (w.shown > ticks + 20) {
            return;
        }
        if (w.shown <= ticks) {
            p.playSound(p, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, 0.6f, 1.6f);
        }
        p.sendActionBar(Text.mm(mm));
        w.shown = ticks + 30;
    }

    private boolean spend(Player p, Wearer w, double cost) {
        w.used = ticks;
        if (w.energy < cost) {
            if (flying(p, w) && coal(p) > 0) {
                w.filling = true; // en l'air, rien d'autre ne la remplira
            }
            p.playSound(p, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, 0.6f, 1.6f);
            return false;
        }
        w.energy -= cost;
        return true;
    }

    // ───────────────────────────── Charbon ─────────────────────────────

    private static boolean flying(Player p, Wearer w) {
        return p.isGliding() || w.hover > 0 || w.dive > 0;
    }

    /** Ce qu'un charbon rend d'énergie ; un bloc en vaut neuf. */
    private double worth() {
        return Math.max(1, plugin.getConfig().getDouble("doom.energie-par-charbon", 20));
    }

    private static int worth(Material m) {
        return m == Material.COAL || m == Material.CHARCOAL ? 1 : m == Material.COAL_BLOCK ? 9 : 0;
    }

    /** Son charbon, un bloc comptant pour neuf. */
    private static int coal(Player p) {
        int n = 0;
        for (ItemStack i : p.getInventory().getContents()) {
            if (i != null) {
                n += worth(i.getType()) * i.getAmount();
            }
        }
        return n;
    }

    /** Prend un charbon de son sac (un bloc s'il n'a plus que ça) : ce qu'il vaut, 0 s'il n'y en a plus. */
    private static int take(Player p) {
        if (p.getGameMode() == GameMode.CREATIVE) {
            return 1;
        }
        ItemStack[] all = p.getInventory().getContents();
        for (int want : new int[]{1, 9}) {
            for (int i = 0; i < all.length; i++) {
                if (all[i] != null && worth(all[i].getType()) == want) {
                    ItemStack left = all[i].clone();
                    left.setAmount(left.getAmount() - 1);
                    p.getInventory().setItem(i, left.getAmount() <= 0 ? null : left);
                    return want;
                }
            }
        }
        return 0;
    }

    /** Le plein en vol : du charbon brûle jusqu'à ce que la réserve soit pleine. Rien d'autre ne la remplit en l'air. */
    private void refuel(Player p, Wearer w) {
        if (w.energy <= LOW && (w.speed > 0 || w.hover > 0)) {
            w.filling = true;
        }
        if (w.filling && w.burnt <= 0 && ticks - w.burned >= BURN) {
            int n = w.energy > MAX - worth() ? 0 : take(p);
            if (n == 0) {
                w.filling = false;
            } else {
                w.burnt = n * worth();
                w.burned = ticks;
                Location l = p.getLocation().add(0, 0.9, 0);
                l.getWorld().playSound(l, Sound.ITEM_FIRECHARGE_USE, 0.35f, 1.5f);
                l.getWorld().spawnParticle(Particle.FLAME, l, 10, 0.2, 0.3, 0.2, 0.03);
            }
        }
        if (w.burnt > 0) {
            double n = Math.min(Math.min(w.burnt, MAX - w.energy), worth() / BURN);
            w.burnt -= n;
            w.energy += n;
        }
    }

    // ───────────────────────────── Vol ─────────────────────────────

    /** {@code dive} : il vient de demander un piqué ; {@code crouch} : de s'accroupir ; {@code landed} : posé, dans l'eau, au menu. */
    private void fly(Player p, Wearer w, boolean dive, boolean crouch, boolean landed) {
        if (w.dive > 0) {
            dive(p, w, landed);
            return;
        }
        if (w.hover > 0 && (landed || p.isGliding() || p.isFlying() || grounded(p))) {
            suspend(p, w, false); // reparti, posé ou pris dans un combat
        }
        if (landed || w.hover == 0 && !p.isGliding()) {
            w.speed = 0;
            return;
        }
        boolean wants = dive || crouch || w.hover == 0 && w.held >= 5;
        if (wants && grounded(p)) {
            w.speed = 0;
            tell(p, w, "<gray>Pas en plein combat contre un joueur");
            return;
        }
        if (dive) {
            if (spend(p, w, DIVE_COST)) {
                plunge(p, w);
            }
        } else if (w.hover > 0) {
            if (crouch || !engine(p, w, HOVER_COST)) {
                suspend(p, w, false);
                p.setGliding(true);
            } else {
                hover(p, w);
            }
        } else if (crouch) {
            if (plugin.dungeons() != null && plugin.dungeons().busy(p)) {
                tell(p, w, "<gray>Pas de vol sur place dans un donjon");
            } else if (engine(p, w, HOVER_COST)) {
                suspend(p, w, true);
            }
        } else if (w.held >= 5 && engine(p, w, THRUST_COST)) {
            thrust(p, w);
        } else {
            w.speed = 0;
        }
    }

    /** De quoi faire tourner le moteur un tick de plus ; sinon, lui dire pourquoi il s'arrête. */
    private boolean engine(Player p, Wearer w, double cost) {
        w.used = ticks;
        if (w.energy < cost) {
            w.speed = 0;
            tell(p, w, coal(p) > 0 || w.burnt > 0 ? "<#ffb14d>Le charbon s'allume…" : "<#ff8a96>Plus d'énergie ni de charbon <gray>· pose-toi pour recharger");
            w.filling = true;
            return false;
        }
        w.energy -= cost;
        return true;
    }

    /** Il ne pèse plus rien ({@code on} faux), ou retrouve son poids. Son jeu fait le reste : aucun à-coup. */
    private static void weight(Player p, boolean on) {
        AttributeInstance g = p.getAttribute(Attribute.GRAVITY);
        if (g != null) {
            g.removeModifier(FLOAT);
            if (!on) {
                g.addTransientModifier(new AttributeModifier(FLOAT, -1, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
            }
        }
    }

    /** Il s'arrête en plein ciel, ou en repart. */
    private void suspend(Player p, Wearer w, boolean on) {
        w.hover = on ? 1 : 0;
        w.speed = 0;
        weight(p, !on);
        Location l = p.getLocation();
        if (on) {
            p.setGliding(false);
            w.aim = (w.moved.lengthSquared() > 0.01 ? w.moved.clone().normalize() : l.getDirection()).multiply(w.pace);
            l.getWorld().playSound(l, Sound.BLOCK_BEACON_ACTIVATE, 0.5f, 1.8f);
            Fx.ring(l, 0.9, Fx.dust(GREEN, 1.1), 0.35);
        } else {
            l.getWorld().playSound(l, Sound.BLOCK_BEACON_DEACTIVATE, 0.4f, 1.9f);
        }
    }

    private void hover(Player p, Wearer w) {
        w.hover++;
        // Son élan s'éteint en quatre ticks ; ensuite il se déplace avec ses touches, et rien ne le fait monter ni descendre
        if (w.hover <= 5) {
            p.setVelocity(w.aim.clone().multiply(w.hover == 5 ? 0 : 0.5 / (1 << w.hover - 2)));
        } else if (Math.abs(w.moved.getY()) > 0.02) {
            p.setVelocity(new Vector(w.moved.getX() * 0.9, 0, w.moved.getZ() * 0.9));
        }
        if (ticks % 2 == 0) {
            jets(p, new Vector(0, -1, 0), 0.8);
        }
        if (ticks % 16 == 0) {
            p.getWorld().playSound(p.getLocation(), Sound.BLOCK_BEACON_AMBIENT, 0.5f, 1.9f);
        }
    }

    /** Un tiers plus vite qu'une fusée : une vitesse donnée à chaque tick, dans la direction où il regarde. */
    private void thrust(Player p, Wearer w) {
        Location l = p.getLocation();
        Vector look = l.getDirection();
        if (w.speed == 0) {
            w.speed = Math.max(0.8, w.pace);
            w.aim = w.moved.lengthSquared() > 0.04 ? w.moved.clone().normalize() : look.clone();
        }
        boolean slower = w.speed < SPEED;
        w.speed = slower ? Math.min(SPEED, w.speed + 0.09) : Math.max(SPEED, w.speed * 0.985);
        w.aim = w.aim.multiply(0.45).add(look.clone().multiply(0.55));
        w.aim = w.aim.lengthSquared() < 0.01 ? look.clone() : w.aim.normalize();
        p.setVelocity(w.aim.clone().multiply(w.speed));
        jets(p, look.clone().multiply(-1), 1.2);
        if (slower && w.speed >= SPEED) {
            Location b = l.clone().add(0, 0.6, 0);
            l.getWorld().playSound(l, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 0.7f, 0.6f);
            l.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, b, 26, 0.6, 0.6, 0.6, 0.35);
        }
        if (ticks % 7 == 0) {
            l.getWorld().playSound(l, Sound.ENTITY_BLAZE_SHOOT, 0.25f, 0.6f);
        }
    }

    /** Deux jets verts dans son dos (ou sous lui, à l'arrêt). */
    private static void jets(Player p, Vector back, double size) {
        Location l = p.getLocation();
        double yaw = Math.toRadians(l.getYaw());
        boolean still = back.getY() < -0.99;
        for (int s = -1; s <= 1; s += 2) {
            Location f = l.clone().add(0, still ? 0 : 0.3, 0).add(back.clone().multiply(still ? 0.1 : 1.1)).add(new Vector(-Math.cos(yaw), 0, -Math.sin(yaw)).multiply(0.16 * s));
            l.getWorld().spawnParticle(Particle.DUST, f, 3, 0.05, 0.05, 0.05, 0, Fx.dust(GREEN, size));
            l.getWorld().spawnParticle(Particle.SMALL_FLAME, f, 1, 0.03, 0.03, 0.03, 0.01);
        }
    }

    // ───────────────────────────── Piqué ─────────────────────────────

    /** Il plonge vers ce qu'il regarde (ou droit dessous) : l'impact frappe tout autour. */
    private void plunge(Player p, Wearer w) {
        if (w.hover > 0) {
            suspend(p, w, false);
        }
        p.setGliding(false);
        w.speed = 0;
        w.dive = 1;
        w.stuck = 0;
        Vector look = p.getLocation().getDirection();
        w.aim = look.getY() < -0.35 ? look : new Vector(look.getX() * 0.35, -1, look.getZ() * 0.35).normalize();
        Location l = p.getLocation();
        l.getWorld().playSound(l, Sound.ENTITY_BREEZE_JUMP, 1f, 0.5f);
        l.getWorld().playSound(l, Sound.ITEM_TRIDENT_RIPTIDE_3, 0.7f, 0.7f);
        Fx.ring(l, 1.1, Fx.dust(GREEN, 1.3), 0.35);
    }

    private void dive(Player p, Wearer w, boolean landed) {
        w.dive++;
        w.stuck = w.moved.lengthSquared() < 0.1 ? w.stuck + 1 : 0;
        boolean stuck = w.dive > 6 && w.stuck > 3; // arrêté par un mur
        if (landed || stuck) {
            w.dive = 0;
            if (((Entity) p).isOnGround() || stuck) {
                impact(p);
            }
            return;
        }
        if (w.dive > 90 || p.getY() < p.getWorld().getMinHeight() + 10 && p.getWorld().rayTraceBlocks(p.getLocation(), new Vector(0, -1, 0), 16) == null) { // rien en dessous : le vide
            w.dive = 0;
            p.setGliding(true);
            return;
        }
        p.setVelocity(w.aim.clone().multiply(DIVE_SPEED));
        jets(p, w.aim.clone().multiply(-1), 1.5);
    }

    private void impact(Player p) {
        Location l = p.getLocation();
        World world = l.getWorld();
        p.setVelocity(new Vector());
        world.playSound(l, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 1.2f, 0.8f);
        world.playSound(l, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.8f, 0.8f);
        var below = l.clone().subtract(0, 0.4, 0).getBlock().getBlockData();
        for (double r = 1.2; r <= DIVE_RANGE; r += 1.25) {
            Fx.ring(l, r, Fx.dust(GREEN, 1.5), 0.4);
            if (!below.getMaterial().isAir()) {
                Fx.wave(l, r, below);
            }
        }
        world.spawnParticle(Particle.ELECTRIC_SPARK, l, 40, 1.4, 0.3, 1.4, 0.3);
        for (LivingEntity e : around(l, DIVE_RANGE, p)) {
            double d = e.getLocation().distance(l);
            if (d > DIVE_RANGE + e.getWidth() / 2 || !threat(e, p)) {
                continue;
            }
            shock(p, e, 10 - 4 * Math.min(1, d / DIVE_RANGE));
            if (!e.isDead()) {
                e.setVelocity(Fx.flat(l, e.getLocation()).multiply(0.7).setY(0.45));
            }
        }
    }

    /** L'impact ne touche que ce qui se bat : ni bétail, ni villageois, ni animaux des autres. */
    private static boolean threat(LivingEntity e, Player p) {
        return e instanceof Enemy || e instanceof Player || Creatures.of(e) != null || e instanceof Mob m && p.equals(m.getTarget());
    }

    // ───────────────────────────── Bond ─────────────────────────────

    private void leap(Player p) {
        Location l = p.getLocation();
        Vector v = l.getDirection().setY(0);
        v = v.lengthSquared() < 0.01 ? new Vector() : v.normalize().multiply(0.75);
        p.setVelocity(v.setY(1.25));
        World w = l.getWorld();
        w.playSound(l, Sound.ENTITY_BREEZE_WIND_BURST, 0.8f, 0.6f);
        w.playSound(l, Sound.ENTITY_IRON_GOLEM_ATTACK, 0.6f, 0.6f);
        Fx.ring(l, 1.2, Fx.dust(GREEN, 1.3), 0.35);
        Fx.ring(l, 2.1, Fx.dust(0x1f7a4a, 1.1), 0.5);
        w.spawnParticle(Particle.CLOUD, l, 14, 0.5, 0.05, 0.5, 0.06);
    }

    // ───────────────────────────── Éclair ─────────────────────────────

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        Player p = event.getPlayer();
        Wearer w = wearers.get(p.getUniqueId());
        if (w == null || plugin.worldMenus().isOpen(p)) {
            return;
        }
        if (p.isSneaking()) {
            event.setCancelled(true);
            ward(p, w);
        } else if (p.getInventory().getItemInMainHand().isEmpty()) {
            event.setCancelled(true);
            bolt(p, w);
        }
    }

    private boolean target(Entity e, Player by) {
        if (!(e instanceof LivingEntity) || e == by || e.isDead() || e instanceof ArmorStand || !by.canSee(e)) {
            return false;
        }
        if (e instanceof Player v) {
            return Fx.vulnerable(v) && pvp();
        }
        return !(e instanceof Tameable t && t.isTamed() && by.getUniqueId().equals(t.getOwnerUniqueId()));
    }

    private boolean pvp() {
        return plugin.getConfig().getBoolean("doom.pvp", true);
    }

    private void bolt(Player p, Wearer w) {
        if (ticks < w.bolt || !spend(p, w, BOLT_COST)) {
            return;
        }
        w.bolt = ticks + 30;
        Location eye = p.getEyeLocation();
        World world = eye.getWorld();
        Vector dir = eye.getDirection();
        RayTraceResult hit = world.rayTrace(eye, dir, BOLT_RANGE, FluidCollisionMode.NEVER, true, 0.45, e -> target(e, p));
        Vector end = hit == null ? eye.toVector().add(dir.clone().multiply(BOLT_RANGE)) : hit.getHitPosition();
        Vector right = new Vector(-Math.cos(Math.toRadians(eye.getYaw())), 0, -Math.sin(Math.toRadians(eye.getYaw())));
        Vector hand = eye.toVector().add(dir.clone().multiply(0.7)).add(right.multiply(0.35)).add(new Vector(0, -0.35, 0));
        p.swingMainHand();
        zigzag(world, hand, end, 1);
        zigzag(world, hand, end, 0.6);
        Location at = end.toLocation(world);
        world.playSound(eye, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.9f, 1.5f);
        world.playSound(eye, Sound.ITEM_TRIDENT_THUNDER, 0.35f, 1.7f);
        world.spawnParticle(Particle.ELECTRIC_SPARK, at, 30, 0.4, 0.4, 0.4, 0.25);
        world.spawnParticle(Particle.DUST, at, 26, 0.6, 0.6, 0.6, 0, Fx.dust(GREEN, 1.6));
        if (hit == null) {
            return;
        }
        Set<Entity> done = new HashSet<>();
        List<LivingEntity> near = around(at, 6, p);
        for (LivingEntity e : near) {
            if (centre(e).distance(at) < 2.5 + e.getWidth() / 2) {
                done.add(e);
                shock(p, e, 10);
            }
        }
        int left = 2;
        for (LivingEntity e : near) {
            if (left > 0 && done.add(e) && !e.isDead()) {
                left--;
                zigzag(world, end, centre(e).toVector(), 0.7);
                shock(p, e, 6);
            }
        }
    }

    private static Location centre(LivingEntity e) {
        return e.getLocation().add(0, e.getHeight() / 2, 0);
    }

    private List<LivingEntity> around(Location at, double range, Player by) {
        List<LivingEntity> list = new ArrayList<>();
        for (Entity e : at.getWorld().getNearbyEntities(at, range, range, range, e -> target(e, by))) {
            list.add((LivingEntity) e);
        }
        list.sort(Comparator.comparingDouble(e -> centre(e).distanceSquared(at)));
        return list;
    }

    private void shock(Player by, LivingEntity e, double damage) {
        if (Creatures.of(e) != null) {
            e.setNoDamageTicks(0);
        }
        striking = true;
        try {
            e.damage(e instanceof Player ? Math.min(6, damage) : damage, by);
        } finally {
            striking = false;
        }
        e.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, centre(e), 14, 0.3, 0.5, 0.3, 0.15);
    }

    /** Un éclair brisé entre deux points. */
    private static void zigzag(World w, Vector from, Vector to, double width) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double len = from.distance(to);
        int n = (int) Math.max(2, len / 1.6);
        Vector last = from;
        for (int i = 1; i <= n; i++) {
            Vector next = from.clone().add(to.clone().subtract(from).multiply(i / (double) n));
            if (i < n) {
                next.add(new Vector(r.nextDouble(-0.5, 0.5), r.nextDouble(-0.5, 0.5), r.nextDouble(-0.5, 0.5)).multiply(width));
            }
            Fx.line(w, last, next, Fx.dust(GREEN, 1.1 * width), 0.2);
            Fx.line(w, last, next, Fx.dust(0xe8fff2, 0.5 * width), 0.3);
            last = next;
        }
    }

    /** À mains nues, il frappe comme avec une épée. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (striking || !(event.getDamager() instanceof Player p) || event.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK || !active(p)
                || !p.getInventory().getItemInMainHand().isEmpty()) {
            return;
        }
        event.setDamage(event.getDamage() + 4 * p.getAttackCooldown());
        event.getEntity().getWorld().spawnParticle(Particle.ELECTRIC_SPARK, event.getEntity().getLocation().add(0, 1, 0), 8, 0.3, 0.4, 0.3, 0.1);
    }

    // ───────────────────────────── Bouclier ─────────────────────────────

    private void ward(Player p, Wearer w) {
        if (w.shield > 0) {
            return;
        }
        if (ticks < w.ward) {
            w.used = ticks;
            tell(p, w, "<gray>Bouclier dans <white>" + (w.ward - ticks + 19) / 20 + " s");
            return;
        }
        if (!spend(p, w, SHIELD_COST)) {
            return;
        }
        if (w.hover > 0 && w.hover < 12) {
            // S'accroupir pour le bouclier vient de l'arrêter en plein vol : il repart comme il volait
            Vector v = w.aim.clone();
            suspend(p, w, false);
            p.setGliding(true);
            p.setVelocity(v);
        }
        w.shield = SHIELD_TIME;
        w.absorb = SHIELD_HOLDS;
        w.ward = ticks + SHIELD_TIME + SHIELD_REST;
        Location l = p.getLocation();
        w.dome = new Rig("dome_doom", l, 0, 0.2f, 2, null, d -> {
            d.setBrightness(new Display.Brightness(15, 15));
            d.setTeleportDuration(1);
            d.setViewRange(1);
        });
        l.getWorld().playSound(l, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.5f);
        l.getWorld().playSound(l, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 1f, 1.4f);
        for (Entity e : l.getWorld().getNearbyEntities(l, 3, 2, 3, e -> target(e, p))) {
            e.setVelocity(Fx.flat(l, e.getLocation()).multiply(0.7).setY(0.25));
        }
    }

    private void shield(Player p, Wearer w) {
        w.shield--;
        if (w.dome != null) {
            int age = SHIELD_TIME - w.shield;
            float size = Math.min(1f, 0.2f + age * 0.16f) * (w.shield < 5 ? w.shield / 5f : 1);
            w.dome.scale(Math.max(0.05f, size));
            w.dome.place(p.getLocation());
            w.dome.frame(age * 3f % 360, x -> {
            });
        }
        if (w.shield <= 0) {
            end(p, w);
        }
    }

    private void end(Player p, Wearer w) {
        w.shield = 0;
        w.absorb = 0;
        if (w.dome != null) {
            w.dome.remove();
            w.dome = null;
        }
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_BEACON_DEACTIVATE, 0.7f, 1.7f);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player p)) {
            return;
        }
        Wearer w = wearers.get(p.getUniqueId());
        if (w == null) {
            return;
        }
        switch (event.getCause()) {
            case FALL, FLY_INTO_WALL, DROWNING -> {
                event.setCancelled(true);
                return;
            }
            case VOID, KILL, WORLD_BORDER -> {
                return;
            }
            default -> {
            }
        }
        double hit = event.getFinalDamage();
        if (w.shield <= 0 || hit <= 0) {
            return;
        }
        Location l = p.getLocation().add(0, 1, 0);
        l.getWorld().playSound(l, Sound.ITEM_SHIELD_BLOCK, 0.8f, 1.5f);
        l.getWorld().playSound(l, Sound.BLOCK_AMETHYST_BLOCK_HIT, 1f, 0.7f);
        l.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, l, 16, 0.8, 0.8, 0.8, 0.1);
        if (hit <= w.absorb) {
            w.absorb -= hit;
            event.setCancelled(true);
            return;
        }
        event.setDamage(event.getDamage() * (hit - w.absorb) / hit);
        end(p, w);
        l.getWorld().playSound(l, Sound.BLOCK_GLASS_BREAK, 1f, 0.7f);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Wearer w = wearers.remove(event.getPlayer().getUniqueId());
        if (w != null) {
            stop(event.getPlayer(), w);
        }
    }

    // ───────────────────────────── Éveil ─────────────────────────────

    /** L'armure s'éveille : la foudre tombe autour de lui, des cercles verts s'ouvrent. */
    void awaken(Player p) {
        for (int i = 0; i < 6; i++) {
            int n = i;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline()) {
                    return;
                }
                Location l = p.getLocation();
                double a = Math.PI * 2 * n / 6;
                Vector top = l.toVector().add(new Vector(Math.cos(a) * 3, 9, Math.sin(a) * 3));
                zigzag(l.getWorld(), top, l.toVector().add(new Vector(Math.cos(a) * 1.6, 0.1, Math.sin(a) * 1.6)), 1.4);
                Fx.ring(l, 0.8 + n * 0.7, Fx.dust(GREEN, 1.6), 0.3);
                l.getWorld().playSound(l, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1f, 0.6f + n * 0.12f);
                l.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, l.clone().add(0, 1, 0), 30, 0.5, 0.9, 0.5, 0.3);
            }, n * 5L);
        }
    }
}
