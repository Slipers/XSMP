package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.XSMPPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Vol rapide (élytres surtout) : avec une grande distance de vue, chaque tronçon franchi en demande des dizaines
 * d'autres, sur les côtés et au loin. Le serveur n'arrive plus à suivre et le joueur vole dans le vide.
 * <p>
 * Dès que le serveur prend du retard devant lui, sa distance de vue est donc réduite : tout ce que le serveur sait faire
 * va aux tronçons proches. Elle revient quelques secondes après qu'il a ralenti. Sans retard, rien ne change : les
 * tronçons lointains déjà prêts sont une avance qu'il ne faut pas jeter. Son jeu n'est pas prévenu du changement : prévenu, il
 * redessinerait tout son terrain d'un coup (l'image clignote).
 */
public final class FlightView {

    private static final int PERIOD = 10;
    /** En blocs par tick. Un sprint fait 0,28, un cheval 0,7 au plus ; les élytres, 1 à 2,5. */
    private static final double FAST = 0.8;
    /** Au-delà : une téléportation, pas un vol. */
    private static final double TELEPORT = 12;
    /** Rapide pendant 1 s, et en retard : vue réduite. Lent pendant 6 s : vue normale. */
    private static final int START = 20;
    private static final int STOP = 120;

    private final XSMPPlugin plugin;
    private final Map<UUID, Location> last = new HashMap<>();
    /** Depuis combien de ticks il va vite (positif) ou lentement (négatif). */
    private final Map<UUID, Integer> pace = new HashMap<>();
    private final Set<UUID> reduced = new HashSet<>();
    private BukkitTask task;

    public FlightView(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, PERIOD, PERIOD);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
        }
        for (UUID id : Set.copyOf(reduced)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                restore(p);
            }
        }
        reduced.clear();
    }

    /** Joueurs dont la vue est réduite en ce moment. */
    public int reducedPlayers() {
        return reduced.size();
    }

    private boolean enabled() {
        return plugin.getConfig().getBoolean("performance.flight-view.enabled", true);
    }

    private int distance() {
        return Math.clamp(plugin.getConfig().getInt("performance.flight-view.distance", 12), 4, 32);
    }

    private void tick() {
        boolean on = enabled();
        Set<UUID> online = new HashSet<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            online.add(id);
            Location at = p.getLocation();
            Location before = last.put(id, at);
            boolean fast = false;
            if (before != null && before.getWorld() == at.getWorld()) {
                double speed = Math.hypot(at.getX() - before.getX(), at.getZ() - before.getZ()) / PERIOD;
                fast = speed >= FAST && speed <= TELEPORT;
            }
            int was = pace.getOrDefault(id, 0);
            int now = fast ? Math.max(0, was) + PERIOD : Math.min(0, was) - PERIOD;
            pace.put(id, now);
            if (on && !Performance.unlimited(p) && (reduced.contains(id) ? now > -STOP : now >= START && behind(p, before, at))) {
                // Vérifié à chaque passage : l'AFK ou un changement de monde a pu remettre sa vue normale
                if (p.getViewDistance() > distance()) {
                    set(p, distance());
                    reduced.add(id);
                }
            } else if (reduced.contains(id)) {
                restore(p);
            }
        }
        last.keySet().retainAll(online);
        pace.keySet().retainAll(online);
        reduced.retainAll(online);
    }

    /** Un tronçon de sa route, dans la vue réduite, n'est pas encore arrivé chez lui. */
    private boolean behind(Player p, Location from, Location at) {
        double dx = at.getX() - from.getX();
        double dz = at.getZ() - from.getZ();
        double length = Math.hypot(dx, dz);
        int ahead = Math.min(distance(), p.getClientViewDistance()) - 2;
        for (int k = 1; k <= ahead; k++) {
            if (!p.isChunkSent(Chunk.getChunkKey((int) Math.floor(at.getX() / 16 + dx / length * k), (int) Math.floor(at.getZ() / 16 + dz / length * k)))) {
                return true;
            }
        }
        return false;
    }

    private void restore(Player p) {
        reduced.remove(p.getUniqueId());
        if (!plugin.performance().afkReduced(p)) {
            set(p, -1); // -1 : la distance de vue du monde
        }
    }

    private void set(Player p, int distance) {
        try {
            if (distance > 0) {
                quiet(p, distance);
            }
            p.setSendViewDistance(distance);
            p.setViewDistance(distance);
        } catch (RuntimeException e) {
            plugin.getLogger().fine("Vue en vol impossible pour " + p.getName() + " : " + e.getMessage());
        }
    }

    /**
     * Note cette distance comme déjà annoncée au jeu du joueur : le serveur ne l'enverra pas. Il garde la grande, qui
     * accepte aussi bien les tronçons proches. Si le serveur change un jour de fonctionnement, l'image clignote, c'est tout.
     */
    private static void quiet(Player p, int distance) {
        try {
            Object handle = p.getClass().getMethod("getHandle").invoke(p);
            Object loader = handle.getClass().getMethod("moonrise$getChunkLoader").invoke(handle);
            if (loader == null) {
                return;
            }
            Field told = loader.getClass().getDeclaredField("lastSentChunkRadius");
            told.setAccessible(true);
            // Une option du jeu plus petite que la distance demandée : rien ne change pour lui
            told.setInt(loader, Math.min(told.getInt(loader), distance));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // prévenu normalement
        }
    }
}
