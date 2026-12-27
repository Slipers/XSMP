package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Économies de RAM : distance de vue réduite pour les joueurs AFK, distance de vue des mondes baissée quand la
 * mémoire sature (puis remise), et nettoyage des objets au sol annoncé par un compte à rebours.
 */
public final class Performance implements Listener {

    private static final String KEY = "performance.";

    private final XSMPPlugin plugin;
    /** Distance de vue d'origine de chaque monde (avant les baisses dues à la RAM). */
    private final Map<UUID, Integer> baseView = new HashMap<>();
    /** Joueurs AFK dont la distance de vue a été baissée. */
    private final Set<UUID> reduced = new HashSet<>();
    /** Admins dont la vue est gardée à celle d'origine pendant que la RAM fait baisser celle de leur monde. */
    private final Set<UUID> fullView = new HashSet<>();
    private BukkitTask task;
    private int highChecks;
    private int lowChecks;
    /** Nombre de crans (de 2 chunks) retirés aux mondes à cause de la RAM. */
    private int pressureSteps;
    private long nextCleanupCheck;
    private int countdown = -1;
    private long lastCleanupAt;
    private int lastCleanupCount = -1;
    private long blockedLoaders;
    private long lastBlockedAt;
    private String lastBlockedWhere;

    public Performance(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        for (World w : Bukkit.getWorlds()) {
            baseView.put(w.getUID(), w.getViewDistance());
        }
        nextCleanupCheck = System.currentTimeMillis() + cleanupCheckMinutes() * 60_000L;
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        restoreWorlds();
        for (UUID id : new HashSet<>(reduced)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                restoreView(p);
            }
        }
        reduced.clear();
        for (UUID id : new HashSet<>(fullView)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                worldView(p);
            }
        }
        fullView.clear();
    }

    // ───────────────────────────── Réglages ─────────────────────────────

    private boolean bool(String key, boolean def) {
        return plugin.getConfig().getBoolean(KEY + key, def);
    }

    private int integer(String key, int def, int min, int max) {
        return Math.max(min, Math.min(max, plugin.getConfig().getInt(KEY + key, def)));
    }

    public boolean afkEnabled() {
        return bool("afk-view.enabled", true);
    }

    public int afkDistance() {
        return integer("afk-view.distance", 4, 2, 16);
    }

    /** Ne descend pas sous la distance de simulation : les fermes AFK continuent de tourner. */
    public boolean keepFarms() {
        return bool("afk-view.keep-farms", true);
    }

    public boolean adaptiveEnabled() {
        return bool("adaptive-view.enabled", true);
    }

    public int adaptiveHigh() {
        return integer("adaptive-view.high-percent", 85, 50, 98);
    }

    public int adaptiveLow() {
        return integer("adaptive-view.low-percent", 65, 20, 95);
    }

    public int adaptiveMin() {
        return integer("adaptive-view.min-distance", 6, 2, 32);
    }

    public boolean cleanupEnabled() {
        return bool("cleanup.enabled", true);
    }

    public int cleanupCheckMinutes() {
        return integer("cleanup.check-minutes", 10, 1, 120);
    }

    public int cleanupThreshold() {
        return integer("cleanup.threshold", 0, 0, 100_000);
    }

    public int cleanupWarning() {
        return integer("cleanup.warning-seconds", 30, 5, 300);
    }

    public int cleanupSpare() {
        return integer("cleanup.spare-seconds", 60, 0, 600);
    }

    public boolean unloadWaitingRoom() {
        return bool("unload-waiting-room", true);
    }

    // ───────────────────────────── Mémoire ─────────────────────────────

    public static long usedBytes() {
        Runtime rt = Runtime.getRuntime();
        return rt.totalMemory() - rt.freeMemory();
    }

    public static long allocatedBytes() {
        return Runtime.getRuntime().totalMemory();
    }

    public static long maxBytes() {
        return Runtime.getRuntime().maxMemory();
    }

    /**
     * Pression mémoire (0 à 1) : la RAM occupée par les données qui survivent (tout sauf la zone des objets
     * jetables « Eden », vidée en permanence). C'est elle qui compte pour savoir si le serveur manque de RAM.
     */
    public static double pressure() {
        long used = 0;
        boolean found = false;
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() != MemoryType.HEAP || pool.getName().toLowerCase(Locale.ROOT).contains("eden")) {
                continue;
            }
            used += pool.getUsage().getUsed();
            found = true;
        }
        if (!found) {
            used = usedBytes();
        }
        return Math.min(1.0, used / (double) Math.max(1, maxBytes()));
    }

    public static String gigabytes(long bytes) {
        double gb = bytes / 1024.0 / 1024.0 / 1024.0;
        return gb >= 10 ? String.format(Locale.FRANCE, "%.0f Go", gb) : String.format(Locale.FRANCE, "%.1f Go", gb);
    }

    /** « 2,1 Go / 8 Go » coloré selon la pression. */
    public String usageLabel() {
        int percent = (int) Math.round(pressure() * 100);
        String color = percent >= adaptiveHigh() ? "<red>" : percent >= adaptiveLow() ? "<gold>" : "<green>";
        return color + gigabytes(usedBytes()) + " <dark_gray>/ <white>" + gigabytes(maxBytes()) + " <dark_gray>(" + color + percent + " %<dark_gray>)";
    }

    public int pressureSteps() {
        return pressureSteps;
    }

    public int reducedPlayers() {
        return reduced.size();
    }

    public boolean cleanupRunning() {
        return countdown >= 0;
    }

    public long lastCleanupAt() {
        return lastCleanupAt;
    }

    public int lastCleanupCount() {
        return lastCleanupCount;
    }

    /** Objets et orbes d'XP au sol, tous mondes confondus. */
    public static int groundEntities() {
        int n = 0;
        for (World w : Bukkit.getWorlds()) {
            n += w.getEntitiesByClasses(Item.class, ExperienceOrb.class).size();
        }
        return n;
    }

    // ───────────────────────────── Boucle (chaque seconde) ─────────────────────────────

    private int seconds;

    private void tick() {
        seconds++;
        if (countdown >= 0) {
            countdownTick();
        }
        if (seconds % 20 == 0) {
            adaptiveCheck();
        }
        keepAdminsView();
        if (cleanupEnabled() && countdown < 0 && System.currentTimeMillis() >= nextCleanupCheck) {
            nextCleanupCheck = System.currentTimeMillis() + cleanupCheckMinutes() * 60_000L;
            if (groundEntities() >= Math.max(1, cleanupThreshold())) { // 0 : à chaque fois, s'il y a quelque chose au sol
                startCleanup();
            }
        }
    }

    // ───────────────────────────── Vue adaptée à la RAM ─────────────────────────────

    private void adaptiveCheck() {
        if (!adaptiveEnabled()) {
            if (pressureSteps > 0) {
                restoreWorlds();
            }
            return;
        }
        double p = pressure() * 100;
        if (p >= adaptiveHigh()) {
            highChecks++;
            lowChecks = 0;
        } else if (p <= adaptiveLow()) {
            lowChecks++;
            highChecks = 0;
        } else {
            highChecks = 0;
            lowChecks = 0;
        }
        // RAM saturée 40 s de suite : -2 chunks de vue ; redevenue calme 2 min : +2 chunks
        if (highChecks >= 2) {
            highChecks = 0;
            if (stepWorlds(-2)) {
                pressureSteps++;
                plugin.getLogger().warning("RAM saturée (" + Math.round(p) + " %) : distance de vue des mondes baissée de 2 chunks.");
                notifyAdmins("<gold>⚠ RAM saturée (" + Math.round(p) + " %) : <gray>distance de vue baissée de 2 chunks.");
            }
        } else if (lowChecks >= 6 && pressureSteps > 0) {
            lowChecks = 0;
            stepWorlds(2);
            pressureSteps--;
            plugin.getLogger().info("RAM redevenue normale : distance de vue des mondes remontée de 2 chunks.");
        }
    }

    /** Change la vue de tous les mondes de {@code delta} chunks (entre le minimum et leur valeur d'origine). */
    private boolean stepWorlds(int delta) {
        boolean changed = false;
        for (World w : Bukkit.getWorlds()) {
            int base = baseView.computeIfAbsent(w.getUID(), k -> w.getViewDistance());
            int current = w.getViewDistance();
            int target = Math.max(Math.min(adaptiveMin(), base), Math.min(base, current + delta));
            if (target != current) {
                try {
                    w.setViewDistance(target);
                    changed = true;
                } catch (RuntimeException e) {
                    plugin.getLogger().warning("Distance de vue de " + w.getName() + " non modifiable : " + e.getMessage());
                }
            }
        }
        return changed;
    }

    private void restoreWorlds() {
        for (World w : Bukkit.getWorlds()) {
            Integer base = baseView.get(w.getUID());
            if (base != null && w.getViewDistance() != base) {
                try {
                    w.setViewDistance(base);
                } catch (RuntimeException ignored) {
                    // monde en cours de déchargement
                }
            }
        }
        pressureSteps = 0;
    }

    // ───────────────────────────── Joueurs AFK ─────────────────────────────

    /** Admins : aucune limite de chunks, ni par la RAM, ni à l'AFK, ni en vol. */
    public static boolean unlimited(Player p) {
        return p.hasPermission(Perms.ADMIN);
    }

    /** Un monde a perdu des chunks de vue à cause de la RAM : les admins qui y sont gardent la vue d'origine. */
    private void keepAdminsView() {
        Set<UUID> online = new HashSet<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            online.add(id);
            Integer base = baseView.get(p.getWorld().getUID());
            if (unlimited(p) && base != null && p.getWorld().getViewDistance() < base) {
                if (p.getViewDistance() < base) {
                    try {
                        p.setViewDistance(base);
                        p.setSendViewDistance(base);
                    } catch (RuntimeException e) {
                        plugin.getLogger().fine("Vue admin impossible pour " + p.getName() + " : " + e.getMessage());
                    }
                }
                fullView.add(id);
            } else if (fullView.remove(id)) {
                worldView(p);
            }
        }
        fullView.retainAll(online);
    }

    /** Rend au joueur la distance de vue de son monde. */
    private void worldView(Player p) {
        try {
            p.setViewDistance(-1);
            p.setSendViewDistance(-1);
        } catch (RuntimeException e) {
            plugin.getLogger().fine("Vue normale impossible pour " + p.getName() + " : " + e.getMessage());
        }
    }

    /** Appelé par l'AFK : vue réduite tant que le joueur ne bouge pas. */
    public void afkChanged(Player p, boolean afk) {
        if (afk && unlimited(p)) {
            return;
        }
        if (afk && afkEnabled()) {
            int target = afkDistance();
            if (keepFarms()) {
                target = Math.max(target, p.getWorld().getSimulationDistance());
            }
            if (target >= p.getViewDistance()) {
                return;
            }
            try {
                p.setSendViewDistance(target);
                p.setViewDistance(target);
                reduced.add(p.getUniqueId());
            } catch (RuntimeException e) {
                plugin.getLogger().fine("Vue AFK impossible pour " + p.getName() + " : " + e.getMessage());
            }
        } else if (!afk && reduced.contains(p.getUniqueId())) {
            restoreView(p);
        }
    }

    /** Sa vue est réduite parce qu'il est AFK. */
    public boolean afkReduced(Player p) {
        return reduced.contains(p.getUniqueId());
    }

    private void restoreView(Player p) {
        reduced.remove(p.getUniqueId());
        int world = p.getWorld().getViewDistance();
        try {
            p.setViewDistance(world);
            p.setSendViewDistance(world);
        } catch (RuntimeException e) {
            plugin.getLogger().fine("Vue normale impossible pour " + p.getName() + " : " + e.getMessage());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        reduced.remove(event.getPlayer().getUniqueId());
        fullView.remove(event.getPlayer().getUniqueId());
    }

    // ───────────────────────────── Pas de fermes pour les absents ─────────────────────────────
    // Sans joueur autour, le jeu décharge déjà les chunks quelques secondes après une déconnexion. Les fermes
    // ne tournent alors plus que grâce aux « chunk loaders » (un objet ou un mob qui passe un portail recharge
    // les chunks à chaque passage) et aux chunks forcés par /forceload : on bloque les premiers, on montre
    // (et on peut libérer) les seconds.

    public boolean pauseEmptyAreas() {
        return bool("pause-empty-areas", true);
    }

    public long blockedLoaders() {
        return blockedLoaders;
    }

    public long lastBlockedAt() {
        return lastBlockedAt;
    }

    public String lastBlockedWhere() {
        return lastBlockedWhere;
    }

    /** Un objet, un mob ou un wagonnet passe un portail : refusé si aucun joueur n'est près du départ ni de l'arrivée. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPortal(EntityPortalEvent event) {
        if (!pauseEmptyAreas()) {
            return;
        }
        Entity e = event.getEntity();
        if (e instanceof Player) {
            return;
        }
        for (Entity passenger : e.getPassengers()) {
            if (passenger instanceof Player) {
                return;
            }
        }
        if (playerNear(e.getLocation()) || (event.getTo() != null && playerNear(event.getTo()))) {
            return;
        }
        event.setCancelled(true);
        blockedLoaders++;
        lastBlockedAt = System.currentTimeMillis();
        Location l = e.getLocation();
        lastBlockedWhere = l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ() + " (" + l.getWorld().getName() + ")";
        if (blockedLoaders == 1 || blockedLoaders % 500 == 0) {
            plugin.getLogger().info("Fermes des absents : passage de portail refusé (" + e.getType().getKey().getKey() + " en " + lastBlockedWhere
                    + ", aucun joueur autour). " + blockedLoaders + " refus depuis le démarrage.");
        }
    }

    /** Un joueur est-il à distance de simulation de cet endroit (la zone est alors « habitée ») ? */
    private static boolean playerNear(Location l) {
        World w = l.getWorld();
        if (w == null) {
            return false;
        }
        double r = (Math.max(2, w.getSimulationDistance()) + 1) * 16.0;
        for (Player p : w.getPlayers()) {
            Location pl = p.getLocation();
            double dx = pl.getX() - l.getX();
            double dz = pl.getZ() - l.getZ();
            if (dx * dx + dz * dz <= r * r) {
                return true;
            }
        }
        return false;
    }

    /** Chunks gardés chargés en permanence par /forceload (tous mondes). */
    public int forcedChunks() {
        int n = 0;
        for (World w : Bukkit.getWorlds()) {
            n += w.getForceLoadedChunks().size();
        }
        return n;
    }

    /** Libère tous les chunks forcés : ils se déchargent quand personne n'y est. Rend leur nombre. */
    public int clearForcedChunks() {
        int n = 0;
        for (World w : Bukkit.getWorlds()) {
            for (Chunk c : java.util.List.copyOf(w.getForceLoadedChunks())) {
                c.setForceLoaded(false);
                n++;
            }
        }
        if (n > 0) {
            plugin.getLogger().info("Fermes des absents : " + n + " chunk(s) forcé(s) par /forceload libéré(s).");
        }
        return n;
    }

    // ───────────────────────────── Nettoyage du sol ─────────────────────────────

    /** Lance le compte à rebours du nettoyage (false s'il tourne déjà). */
    public boolean startCleanup() {
        if (countdown >= 0) {
            return false;
        }
        countdown = cleanupWarning();
        announce(countdown);
        return true;
    }

    private void countdownTick() {
        countdown--;
        if (countdown <= 0) {
            countdown = -1;
            sweep();
            return;
        }
        if (countdown == 10 || countdown <= 3) {
            announce(countdown);
        }
    }

    private void announce(int secondsLeft) {
        String line = "<prefix><gold>⚠ Les objets au sol seront supprimés dans <white>" + secondsLeft + " s</white>.";
        for (Player p : Text.audience()) {
            if (secondsLeft <= 3) {
                p.sendActionBar(Text.mm("<gold>🧹 Nettoyage du sol dans <white>" + secondsLeft + " s"));
            } else {
                Text.send(p, line);
            }
        }
    }

    /** Supprime les objets et orbes d'XP au sol (sauf ceux tout juste lâchés, renommés, ou posés en offrande sur un autel). */
    public int sweep() {
        long spareTicks = cleanupSpare() * 20L;
        int items = 0;
        int orbs = 0;
        for (World w : Bukkit.getWorlds()) {
            for (Item item : w.getEntitiesByClass(Item.class)) {
                if (item.getTicksLived() < spareTicks || item.getItemStack().hasData(io.papermc.paper.datacomponent.DataComponentTypes.CUSTOM_NAME)
                        || plugin.ritual() != null && plugin.ritual().onAltar(item)) {
                    continue;
                }
                item.remove();
                items++;
            }
            for (ExperienceOrb orb : w.getEntitiesByClass(ExperienceOrb.class)) {
                if (orb.getTicksLived() < spareTicks) {
                    continue;
                }
                orb.remove();
                orbs++;
            }
        }
        lastCleanupAt = System.currentTimeMillis();
        lastCleanupCount = items + orbs;
        String summary = "<prefix><gray>🧹 Sol nettoyé : <white>" + items + "</white> objet" + (items > 1 ? "s" : "")
                + " et <white>" + orbs + "</white> orbe" + (orbs > 1 ? "s" : "") + " d'XP supprimés.";
        Text.audience().forEach(p -> Text.send(p, summary));
        plugin.getLogger().info("Nettoyage du sol : " + items + " objets, " + orbs + " orbes d'XP supprimés.");
        return items + orbs;
    }

    private void notifyAdmins(String line) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission(fr.slipers.xsmp.Perms.ADMIN)) {
                Text.send(p, "<prefix>" + line);
            }
        }
    }
}
