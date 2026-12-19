package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.BossBars;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * /sus : test de suspicion de triche. Observe un joueur pendant un moment (sans qu'il le sache) et fait un rapport :
 * vitesse, vol / flottement, portée et angle des coups, coups par seconde, vitesse de minage, blocs cassés de trop
 * loin, filons cachés (x-ray). Ce sont des indices (le lag peut fausser), pas une preuve.
 */
public final class CheatCheck implements Listener {

    /** Vitesse horizontale maximale normale (blocs/s) : sprint + saut ≈ 7,1. Un peu de marge pour le lag. */
    static final double SPEED_LIMIT = 8.6;
    /** En l'air sans redescendre plus longtemps que ça (ms) = flottement. */
    static final long HOVER_MS = 2500;
    /** Marge de portée (blocs) au-delà de la portée du joueur, pour le ping et le déplacement de la cible. */
    static final double REACH_MARGIN = 1.0;
    static final double BLOCK_REACH_MARGIN = 1.5;
    /** Angle (degrés) au-delà duquel le joueur ne regardait pas ce qu'il a frappé. */
    static final double ANGLE_LIMIT = 90;
    static final int CPS_LIMIT = 9;
    static final int BREAKS_LIMIT = 21;
    private static final long EXEMPT_MS = 2500;
    private static final Set<Material> ICE = Set.of(Material.ICE, Material.PACKED_ICE, Material.BLUE_ICE, Material.FROSTED_ICE);
    private static final Set<Material> STICKY = Set.of(Material.COBWEB, Material.POWDER_SNOW, Material.SCAFFOLDING,
            Material.SWEET_BERRY_BUSH, Material.BUBBLE_COLUMN, Material.HONEY_BLOCK, Material.SLIME_BLOCK);

    /** Ce qu'on a relevé pendant un test. */
    public static final class Session {
        final UUID target;
        final String name;
        final UUID by;
        final long start;
        final long end;
        final int seconds;
        final int hiddenStart;
        final BossBar bar;
        BukkitTask task;

        Location last;
        long exemptUntil;
        long lastGround;
        final Deque<Double> heights = new ArrayDeque<>();
        boolean moved;

        double maxSpeed;
        int speedFlags;
        long maxAir;
        int hoverFlags;

        int hits;
        double maxReach;
        int reachFlags;
        int angleFlags;
        final Deque<Long> hitTimes = new ArrayDeque<>();
        int maxCps;
        int cpsFlags;

        int blocks;
        final Deque<Long> breakTimes = new ArrayDeque<>();
        int maxBreaks;
        int breakFlags;
        int farBreaks;
        double maxBlockReach;
        boolean cpsFlagged;
        boolean breakFlagged;

        Session(UUID target, String name, UUID by, int seconds, int hiddenStart, BossBar bar) {
            this.target = target;
            this.name = name;
            this.by = by;
            this.seconds = seconds;
            this.start = System.currentTimeMillis();
            this.end = start + seconds * 1000L;
            this.hiddenStart = hiddenStart;
            this.bar = bar;
            this.lastGround = start;
        }

        public String name() {
            return name;
        }

        public long remainingSeconds() {
            return Math.max(0, (end - System.currentTimeMillis() + 999) / 1000);
        }
    }

    private final XSMPPlugin plugin;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    public CheatCheck(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public int defaultSeconds() {
        return Math.max(10, Math.min(600, plugin.getConfig().getInt("sus.default-seconds", 60)));
    }

    public Collection<Session> running() {
        return sessions.values();
    }

    // ───────────────────────── Lancer / arrêter ─────────────────────────

    public void start(Player target, CommandSender by, int seconds) {
        Session old = sessions.remove(target.getUniqueId());
        if (old != null) {
            finish(old, "remplacé par un nouveau test");
        }
        UUID byId = by instanceof Player p ? p.getUniqueId() : null;
        BossBar bar = BossBar.bossBar(Text.mm("<#ff7a59>🔎 Test de " + Text.escape(target.getName())), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
        Session s = new Session(target.getUniqueId(), target.getName(), byId, seconds, plugin.topLuck().hiddenVeins(target.getUniqueId()), bar);
        s.last = target.getLocation();
        sessions.put(target.getUniqueId(), s);
        if (by instanceof Player p) {
            BossBars.show(p, bar);
        }
        s.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> tick(s), 20L, 20L);
        Text.send(by, "<prefix><gray>Test de <white>" + Text.escape(target.getName()) + "</white> lancé pour <white>" + Durations.formatLong(seconds)
                + "</white>. Il n'est pas prévenu. <dark_gray>Astuce : /vanish pour l'observer sans être vu.");
        plugin.getLogger().info("/sus : test de " + target.getName() + " lancé par " + by.getName() + " (" + seconds + " s).");
    }

    public boolean stop(UUID target) {
        Session s = sessions.remove(target);
        if (s == null) {
            return false;
        }
        finish(s, "arrêté avant la fin");
        return true;
    }

    public void shutdown() {
        for (Session s : List.copyOf(sessions.values())) {
            sessions.remove(s.target);
            hideBar(s);
            if (s.task != null) {
                s.task.cancel();
            }
        }
    }

    private void hideBar(Session s) {
        Player by = s.by == null ? null : Bukkit.getPlayer(s.by);
        if (by != null) {
            BossBars.hide(by, s.bar);
        }
    }

    // ───────────────────────── Relevés ─────────────────────────

    private Session session(Player player) {
        return sessions.isEmpty() ? null : sessions.get(player.getUniqueId());
    }

    private void tick(Session s) {
        Player p = Bukkit.getPlayer(s.target);
        if (p == null) {
            sessions.remove(s.target);
            finish(s, "il s'est déconnecté avant la fin");
            return;
        }
        long now = System.currentTimeMillis();
        Location here = p.getLocation();
        boolean exempt = now < s.exemptUntil || movementExempt(p);

        // Vitesse : déplacement horizontal depuis la dernière seconde
        if (s.last != null && s.last.getWorld() == here.getWorld()) {
            double dx = here.getX() - s.last.getX();
            double dz = here.getZ() - s.last.getZ();
            double speed = Math.sqrt(dx * dx + dz * dz);
            if (speed > 0.3) {
                s.moved = true;
            }
            if (!exempt && !onIce(p)) {
                s.maxSpeed = Math.max(s.maxSpeed, speed);
                if (speed > speedLimit(p)) {
                    s.speedFlags++;
                }
            }
        }
        s.last = here;

        // Flottement : en l'air depuis longtemps sans redescendre
        s.heights.addLast(here.getY());
        while (s.heights.size() > 3) {
            s.heights.pollFirst();
        }
        if (supported(p)) {
            s.lastGround = now;
        }
        if (exempt || p.hasPotionEffect(PotionEffectType.LEVITATION) || p.hasPotionEffect(PotionEffectType.SLOW_FALLING)) {
            s.lastGround = now;
        } else {
            long air = now - s.lastGround;
            s.maxAir = Math.max(s.maxAir, air);
            if (air >= HOVER_MS && s.heights.size() >= 3 && here.getY() >= s.heights.peekFirst() - 0.5) {
                s.hoverFlags++;
            }
        }

        // Coups et blocs par seconde
        trim(s.hitTimes, now);
        trim(s.breakTimes, now);
        s.cpsFlagged = false;
        s.breakFlagged = false;

        long left = s.remainingSeconds();
        s.bar.name(Text.mm("<#ff7a59>🔎 Test de " + Text.escape(s.name) + " <gray>· " + Durations.clock(left)));
        s.bar.progress(Math.max(0f, Math.min(1f, left / (float) s.seconds)));
        if (left <= 0) {
            sessions.remove(s.target);
            finish(s, null);
        }
    }

    private static void trim(Deque<Long> times, long now) {
        while (!times.isEmpty() && now - times.peekFirst() > 1000) {
            times.pollFirst();
        }
    }

    /** Situations où vitesse et vol sont normaux : élytres, vol autorisé, véhicule, trident, créatif... */
    private static boolean movementExempt(Player p) {
        return p.isGliding() || p.isFlying() || p.getAllowFlight() || p.isInsideVehicle() || p.isRiptiding()
                || p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR || p.isDead();
    }

    private static boolean onIce(Player p) {
        Block below = p.getLocation().subtract(0, 0.6, 0).getBlock();
        return ICE.contains(below.getType()) || ICE.contains(below.getRelative(0, -1, 0).getType());
    }

    private static double speedLimit(Player p) {
        double limit = SPEED_LIMIT;
        PotionEffect speed = p.getPotionEffect(PotionEffectType.SPEED);
        if (speed != null) {
            limit *= 1 + 0.2 * (speed.getAmplifier() + 1);
        }
        ItemStack boots = p.getInventory().getBoots();
        if (boots != null && boots.getEnchantmentLevel(Enchantment.SOUL_SPEED) > 0) {
            limit *= 1.6;
        }
        if (p.isInWater() || p.hasPotionEffect(PotionEffectType.DOLPHINS_GRACE)) {
            limit *= 1.5;
        }
        return limit;
    }

    /** Le joueur touche-t-il quelque chose (sol, eau, échelle, toile...) ? Calculé par le serveur, pas par le client. */
    private static boolean supported(Player p) {
        Location loc = p.getLocation();
        Block feet = loc.getBlock();
        if (feet.isLiquid() || feet.getRelative(0, 1, 0).isLiquid() || Tag.CLIMBABLE.isTagged(feet.getType())
                || STICKY.contains(feet.getType()) || (feet.getBlockData() instanceof Waterlogged w && w.isWaterlogged())) {
            return true;
        }
        for (double dx : new double[]{-0.3, 0.3}) {
            for (double dz : new double[]{-0.3, 0.3}) {
                Block below = loc.clone().add(dx, -0.2, dz).getBlock();
                if (!below.isPassable() || below.isLiquid() || STICKY.contains(below.getType())) {
                    return true;
                }
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Session s = session(event.getPlayer());
        if (s != null && supported(event.getPlayer())) {
            s.lastGround = System.currentTimeMillis();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onTeleport(PlayerTeleportEvent event) {
        exempt(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        exempt(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onVelocity(PlayerVelocityEvent event) {
        exempt(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDamaged(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player p) {
            exempt(p);
        }
    }

    private void exempt(Player player) {
        Session s = session(player);
        if (s != null) {
            s.exemptUntil = System.currentTimeMillis() + EXEMPT_MS;
            s.lastGround = s.exemptUntil;
            s.last = null;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onHit(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player p) || event.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) {
            return;
        }
        Session s = session(p);
        if (s == null) {
            return;
        }
        long now = System.currentTimeMillis();
        s.hits++;
        Entity victim = event.getEntity();
        Location eye = p.getEyeLocation();
        double reach = distanceToBox(eye.toVector(), victim.getBoundingBox());
        s.maxReach = Math.max(s.maxReach, reach);
        if (reach > range(p, Attribute.ENTITY_INTERACTION_RANGE, 3.0) + REACH_MARGIN) {
            s.reachFlags++;
        }
        if (angle(eye.getDirection(), victim.getBoundingBox().getCenter().subtract(eye.toVector())) > ANGLE_LIMIT && reach > 0.5) {
            s.angleFlags++;
        }
        trim(s.hitTimes, now);
        s.hitTimes.addLast(now);
        s.maxCps = Math.max(s.maxCps, s.hitTimes.size());
        if (s.hitTimes.size() > CPS_LIMIT && !s.cpsFlagged) {
            s.cpsFlags++;
            s.cpsFlagged = true;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Session s = session(event.getPlayer());
        if (s == null) {
            return;
        }
        Player p = event.getPlayer();
        long now = System.currentTimeMillis();
        s.blocks++;
        double reach = p.getEyeLocation().toVector().distance(event.getBlock().getLocation().add(0.5, 0.5, 0.5).toVector());
        s.maxBlockReach = Math.max(s.maxBlockReach, reach);
        if (reach > range(p, Attribute.BLOCK_INTERACTION_RANGE, 4.5) + BLOCK_REACH_MARGIN) {
            s.farBreaks++;
        }
        trim(s.breakTimes, now);
        s.breakTimes.addLast(now);
        s.maxBreaks = Math.max(s.maxBreaks, s.breakTimes.size());
        if (s.breakTimes.size() > BREAKS_LIMIT && !s.breakFlagged) {
            s.breakFlags++;
            s.breakFlagged = true;
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Session s = sessions.remove(event.getPlayer().getUniqueId());
        if (s != null) {
            finish(s, "il s'est déconnecté avant la fin");
        }
        // L'admin qui a lancé un test part : le rapport ira dans la console
    }

    private static double range(Player p, Attribute attribute, double fallback) {
        try {
            AttributeInstance a = p.getAttribute(attribute);
            return a == null ? fallback : a.getValue();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /** Distance d'un point à une boîte (0 si dedans). */
    static double distanceToBox(Vector point, BoundingBox box) {
        double dx = Math.max(Math.max(box.getMinX() - point.getX(), 0), point.getX() - box.getMaxX());
        double dy = Math.max(Math.max(box.getMinY() - point.getY(), 0), point.getY() - box.getMaxY());
        double dz = Math.max(Math.max(box.getMinZ() - point.getZ(), 0), point.getZ() - box.getMaxZ());
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Angle en degrés entre deux directions. */
    static double angle(Vector a, Vector b) {
        if (a.lengthSquared() == 0 || b.lengthSquared() == 0) {
            return 0;
        }
        return Math.toDegrees(a.angle(b));
    }

    // ───────────────────────── Rapport ─────────────────────────

    /** Points de suspicion (chaque test plafonné pour qu'un seul ne fasse pas tout). */
    static int points(int speed, int hover, int reach, int angle, int cps, int breaks, int far, int hidden) {
        int points = Math.min(6, speed * 2) + Math.min(6, hover * 2) + Math.min(6, reach * 2) + Math.min(6, angle * 2)
                + Math.min(6, cps * 2) + Math.min(6, breaks * 3) + Math.min(6, far * 2);
        if (hidden >= 2) {
            points += Math.min(8, hidden * 2);
        }
        return points;
    }

    static String verdict(int points) {
        if (points == 0) {
            return "<#5fe07a><bold>Rien de suspect";
        }
        if (points <= 3) {
            return "<#ffd23f><bold>Quelques anomalies</bold> <gray>(sûrement du lag)";
        }
        if (points <= 7) {
            return "<#ff7a59><bold>Suspect</bold> <gray>(à surveiller de près)";
        }
        return "<#ff3b3b><bold>Très suspect";
    }

    private static String check(boolean bad, String label, String detail) {
        return "  " + (bad ? "<#ff7a59>⚠ " : "<#5fe07a>✔ ") + "<white>" + label + "</white> <gray>" + detail;
    }

    private static String num(double value) {
        return String.format(Locale.FRANCE, "%.1f", value);
    }

    /** Fin du test : rapport à celui qui l'a lancé (et dans la console). */
    private void finish(Session s, String early) {
        if (s.task != null) {
            s.task.cancel();
        }
        hideBar(s);
        Player target = Bukkit.getPlayer(s.target);
        int hidden = Math.max(0, plugin.topLuck().hiddenVeins(s.target) - s.hiddenStart);
        int points = points(s.speedFlags, s.hoverFlags, s.reachFlags, s.angleFlags, s.cpsFlags, s.breakFlags, s.farBreaks, hidden);
        long took = Math.max(1, (System.currentTimeMillis() - s.start) / 1000);

        List<String> lines = new ArrayList<>();
        lines.add("<newline><prefix><#ff7a59><bold>🔎 Test de suspicion : " + Text.escape(s.name) + "</bold></#ff7a59> <dark_gray>("
                + Durations.formatLong(took) + (early != null ? ", " + early : "") + ")");
        if (target != null) {
            String brand = target.getClientBrandName();
            lines.add("  <dark_gray>Client : <white>" + Text.escape(brand == null ? "inconnu" : brand) + "</white> · ping <white>" + target.getPing()
                    + " ms</white> · " + target.getGameMode().name().toLowerCase(Locale.ROOT));
        }
        lines.add(check(s.speedFlags > 0, "Vitesse", "max " + num(s.maxSpeed) + " blocs/s"
                + (s.speedFlags > 0 ? " · <#ff7a59>" + s.speedFlags + " s trop rapide" : "") + (!s.moved ? " <dark_gray>(il a très peu bougé)" : "")));
        lines.add(check(s.hoverFlags > 0, "Vol / flottement", "en l'air " + num(s.maxAir / 1000.0) + " s au plus"
                + (s.hoverFlags > 0 ? " · <#ff7a59>" + s.hoverFlags + " s à flotter sans retomber" : "")));
        lines.add(check(s.reachFlags + s.angleFlags + s.cpsFlags > 0, "Combat", s.hits == 0 ? "<dark_gray>aucun coup donné"
                : s.hits + " coup" + (s.hits > 1 ? "s" : "") + " · portée max " + num(s.maxReach) + " · " + s.maxCps + " coups/s max"
                + (s.reachFlags > 0 ? " · <#ff7a59>" + s.reachFlags + " de trop loin</#ff7a59>" : "")
                + (s.angleFlags > 0 ? " · <#ff7a59>" + s.angleFlags + " sans regarder la cible</#ff7a59>" : "")
                + (s.cpsFlags > 0 ? " · <#ff7a59>clics trop rapides</#ff7a59>" : "")));
        lines.add(check(s.breakFlags + s.farBreaks > 0, "Minage", s.blocks == 0 ? "<dark_gray>aucun bloc cassé"
                : s.blocks + " bloc" + (s.blocks > 1 ? "s" : "") + " · " + s.maxBreaks + " blocs/s max · portée max " + num(s.maxBlockReach)
                + (s.breakFlags > 0 ? " · <#ff7a59>trop rapide</#ff7a59>" : "")
                + (s.farBreaks > 0 ? " · <#ff7a59>" + s.farBreaks + " cassés de trop loin</#ff7a59>" : "")));
        TopLuck.Stats stats = target != null ? plugin.topLuck().of(target) : null;
        double luck = stats != null ? plugin.topLuck().score(stats) : 0;
        lines.add(check(hidden >= 2 || luck >= 50, "X-ray", hidden + " filon" + (hidden > 1 ? "s" : "") + " caché" + (hidden > 1 ? "s" : "")
                + " pendant le test" + (stats != null ? " · TopLuck <" + TopLuck.scoreColor(luck) + ">" + Math.round(luck) + "/100 " + TopLuck.label(luck)
                + "</" + TopLuck.scoreColor(luck) + ">" : "")));
        double tps = Bukkit.getTPS()[0];
        if (tps < 18) {
            lines.add("  <yellow>⚠ Le serveur laguait (" + num(tps) + " TPS) : résultats moins fiables.");
        }
        lines.add("  <gray>Verdict : " + verdict(points) + (points > 0 ? " <dark_gray>(" + points + " point" + (points > 1 ? "s" : "") + ")" : ""));
        if (points == 0 && !s.moved && s.hits == 0 && s.blocks == 0) {
            lines.add("  <dark_gray>Il n'a presque rien fait : relance le test quand il joue.");
        }
        lines.add("  <dark_gray>Ce sont des indices (le lag peut fausser), pas une preuve.");
        if (target != null) {
            String n = s.name;
            lines.add("  <click:run_command:'/xsmp topluck " + n + " tp'><hover:show_text:'<gray>Se téléporter à " + n + "'><aqua>[TP]</aqua></hover></click> "
                    + "<click:run_command:'/invsee " + n + "'><hover:show_text:'<gray>Voir son inventaire'><gold>[Inventaire]</gold></hover></click> "
                    + "<click:run_command:'/xsmp topluck " + n + "'><hover:show_text:'<gray>Détail TopLuck'><#ff7a59>[TopLuck]</#ff7a59></hover></click> "
                    + "<click:run_command:'/sus " + n + "'><hover:show_text:'<gray>Refaire un test'><yellow>[Relancer]</yellow></hover></click>");
        }

        Player by = s.by == null ? null : Bukkit.getPlayer(s.by);
        CommandSender to = by != null ? by : Bukkit.getConsoleSender();
        for (String line : lines) {
            Text.send(to, line);
        }
        plugin.getLogger().info("/sus : test de " + s.name + " terminé, " + points + " point(s) (vitesse " + s.speedFlags + ", vol " + s.hoverFlags
                + ", portée " + s.reachFlags + ", angle " + s.angleFlags + ", clics " + s.cpsFlags + ", minage " + s.breakFlags + "/" + s.farBreaks
                + ", filons cachés " + hidden + ").");
    }
}
