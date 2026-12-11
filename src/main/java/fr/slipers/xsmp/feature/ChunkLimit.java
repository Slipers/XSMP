package fr.slipers.xsmp.feature;

import com.destroystokyo.paper.event.entity.PreCreatureSpawnEvent;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Limite de mobs par chunk, réglée par les admins. Quand un chunk l'atteint, plus rien n'y apparaît : apparitions
 * naturelles, spawners, élevage, œufs, golems des villages... Les mobs déjà là restent (on ne tue jamais rien).
 * <p>
 * Ne sont jamais bloqués : un mob qui existe déjà (abeille qui sort de sa ruche, poisson d'un seau, perroquet de
 * l'épaule), une transformation (villageois zombifié, têtard → grenouille...), les mobs des plugins (rituel) et
 * des commandes, ceux des raids et des chambres des épreuves (le jeu attend qu'ils apparaissent), et les golems ou
 * le wither construits par un joueur (les blocs seraient perdus).
 */
public final class ChunkLimit implements Listener {

    public static final int MAX = 1000;
    private static final String KEY = "performance.chunk-limit.";

    private static final Set<String> EXEMPT = Set.of(
            "CUSTOM", "COMMAND", "DEFAULT",
            "SHOULDER_ENTITY", "BEEHIVE", "BUCKET",
            "LIGHTNING", "INFECTION", "CURED", "DROWNED", "PIGLIN_ZOMBIFIED", "FROZEN", "METAMORPHOSIS", "SHEARED",
            "REANIMATE", "REHYDRATION",
            "RAID", "TRIAL_SPAWNER", "OMINOUS_ITEM_SPAWNER",
            "BUILD_WITHER", "BUILD_SNOWMAN", "BUILD_IRONGOLEM", "BUILD_COPPERGOLEM");

    private record ChunkKey(UUID world, int x, int z) {
    }

    /** Un chunk très peuplé : où, combien, et le mob le plus nombreux. */
    public record Crowded(String world, int chunkX, int chunkZ, int mobs, EntityType main, int mainCount, Location sample) {
    }

    private final XSMPPlugin plugin;
    /** Comptes du tick en cours : une rafale de tentatives d'apparition ne recompte pas tout le chunk à chaque fois. */
    private final Map<ChunkKey, int[]> counts = new HashMap<>();
    private int countsTick = Integer.MIN_VALUE;
    private final Map<UUID, Long> lastWarned = new HashMap<>();
    private long blocked;
    private long lastBlockedAt;
    private String lastBlockedWhere;

    public ChunkLimit(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    // ───────────────────────────── Réglage ─────────────────────────────

    /** Mobs maximum par chunk (0 = pas de limite). */
    public int limit() {
        return Math.max(0, Math.min(MAX, plugin.getConfig().getInt(KEY + "max", 0)));
    }

    public boolean enabled() {
        return limit() > 0;
    }

    /** Change la limite (0 = pas de limite), l'enregistre et rend la valeur gardée. */
    public int setLimit(int value) {
        int v = Math.max(0, Math.min(MAX, value));
        plugin.getConfig().set(KEY + "max", v);
        plugin.saveConfig();
        counts.clear();
        plugin.getLogger().info(v == 0 ? "Limite de mobs par chunk désactivée." : "Limite de mobs par chunk : " + v + ".");
        return v;
    }

    /** Une apparition pour cette raison compte-t-elle dans la limite ? */
    static boolean limited(SpawnReason reason) {
        return !EXEMPT.contains(reason.name());
    }

    public long blocked() {
        return blocked;
    }

    public long lastBlockedAt() {
        return lastBlockedAt;
    }

    public String lastBlockedWhere() {
        return lastBlockedWhere;
    }

    // ───────────────────────────── Comptage ─────────────────────────────

    /** Mobs (animaux, monstres, villageois, golems, poissons...) dans ce chunk ; ni les joueurs ni les supports d'armure. */
    public static int countNow(Chunk chunk) {
        int n = 0;
        for (Entity e : chunk.getEntities()) {
            if (e instanceof Mob) {
                n++;
            }
        }
        return n;
    }

    private int[] cached(World w, int cx, int cz) {
        int tick = Bukkit.getCurrentTick();
        if (tick != countsTick) {
            counts.clear();
            countsTick = tick;
        }
        return counts.computeIfAbsent(new ChunkKey(w.getUID(), cx, cz), k -> new int[]{countNow(w.getChunkAt(cx, cz))});
    }

    /** Nombre de mobs du chunk de cet endroit (-1 si le chunk n'est pas chargé). */
    public int count(Location l) {
        World w = l.getWorld();
        int cx = l.getBlockX() >> 4;
        int cz = l.getBlockZ() >> 4;
        if (w == null || !w.isChunkLoaded(cx, cz)) {
            return -1;
        }
        return cached(w, cx, cz)[0];
    }

    /** Le chunk de cet endroit a-t-il atteint la limite ? */
    public boolean full(Location l) {
        int limit = limit();
        return limit > 0 && count(l) >= limit;
    }

    // ───────────────────────────── Apparitions ─────────────────────────────

    /** Apparitions naturelles et spawners : refusées avant même que le mob soit créé, et la tentative s'arrête là. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPreSpawn(PreCreatureSpawnEvent event) {
        if (!limited(event.getReason()) || !full(event.getSpawnLocation())) {
            return;
        }
        event.setShouldAbortSpawn(true);
        event.setCancelled(true);
        noteBlocked(event.getSpawnLocation());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent event) {
        if (!(event.getEntity() instanceof Mob) || !limited(event.getSpawnReason()) || !full(event.getLocation())) {
            return;
        }
        event.setCancelled(true);
        noteBlocked(event.getLocation());
        if (event.getSpawnReason() == SpawnReason.SPAWNER_EGG || event.getSpawnReason() == SpawnReason.EGG) {
            Player near = nearestPlayer(event.getLocation(), 8);
            if (near != null) {
                warn(near, event.getLocation());
            }
        }
    }

    /** Un mob vient d'apparaître : le compte du tick en cours suit. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawned(CreatureSpawnEvent event) {
        if (!(event.getEntity() instanceof Mob) || countsTick != Bukkit.getCurrentTick()) {
            return;
        }
        Location l = event.getLocation();
        int[] c = counts.get(new ChunkKey(l.getWorld().getUID(), l.getBlockX() >> 4, l.getBlockZ() >> 4));
        if (c != null) {
            c[0]++;
        }
    }

    // ───────────────────────────── Élevage ─────────────────────────────

    /** Nourrir un animal adulte pour le faire se reproduire : refusé dans un chunk plein, la nourriture n'est pas perdue. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFeed(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof Animals animal) || !animal.isAdult() || !animal.canBreed() || animal.isLoveMode()) {
            return;
        }
        ItemStack hand = event.getPlayer().getInventory().getItem(event.getHand());
        if (hand == null || hand.getType().isAir() || !animal.isBreedItem(hand)) {
            return;
        }
        // un animal blessé mange pour se soigner : on le laisse faire
        AttributeInstance max = animal.getAttribute(Attribute.MAX_HEALTH);
        if (max != null && animal.getHealth() < max.getValue()) {
            return;
        }
        if (!full(animal.getLocation())) {
            return;
        }
        event.setCancelled(true);
        warn(event.getPlayer(), animal.getLocation());
    }

    /** Filet de sécurité (amoureux d'avant la limite, villageois...) : pas de bébé, et les parents se calment. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreed(EntityBreedEvent event) {
        if (!full(event.getMother().getLocation())) {
            return;
        }
        event.setCancelled(true);
        if (event.getMother() instanceof Animals a) {
            a.setLoveModeTicks(0);
        }
        if (event.getFather() instanceof Animals a) {
            a.setLoveModeTicks(0);
        }
        noteBlocked(event.getMother().getLocation());
        if (event.getBreeder() instanceof Player p) {
            warn(p, event.getMother().getLocation());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastWarned.remove(event.getPlayer().getUniqueId());
    }

    private void warn(Player p, Location l) {
        long now = System.currentTimeMillis();
        Long last = lastWarned.get(p.getUniqueId());
        if (last != null && now - last < 5000) {
            return;
        }
        lastWarned.put(p.getUniqueId(), now);
        Text.send(p, "<prefix><gold>⚠ Trop de mobs dans ce chunk <dark_gray>(<white>" + Math.max(0, count(l)) + "</white>/" + limit()
                + ")</dark_gray> : <gray>plus rien ne peut y naître. Installe tes animaux un peu plus loin.");
    }

    private static Player nearestPlayer(Location l, double radius) {
        Player best = null;
        double bestD = radius * radius;
        for (Player p : l.getWorld().getPlayers()) {
            double d = p.getLocation().distanceSquared(l);
            if (d <= bestD) {
                best = p;
                bestD = d;
            }
        }
        return best;
    }

    private void noteBlocked(Location l) {
        blocked++;
        lastBlockedAt = System.currentTimeMillis();
        lastBlockedWhere = "chunk " + (l.getBlockX() >> 4) + ", " + (l.getBlockZ() >> 4) + " (" + l.getWorld().getName() + ")";
        if (blocked == 1 || blocked % 1000 == 0) {
            plugin.getLogger().info("Limite de mobs par chunk (" + limit() + ") : apparition refusée en " + lastBlockedWhere + ". "
                    + blocked + " refus depuis le démarrage.");
        }
    }

    // ───────────────────────────── Chunks les plus peuplés ─────────────────────────────

    private static final class Tally {
        int mobs;
        final Map<EntityType, Integer> types = new EnumMap<>(EntityType.class);
        Location sample;
    }

    /** Les chunks chargés qui ont le plus de mobs, du plus peuplé au moins peuplé. */
    public static List<Crowded> crowded(int max) {
        List<Crowded> all = new ArrayList<>();
        for (World w : Bukkit.getWorlds()) {
            Map<Long, Tally> byChunk = new HashMap<>();
            for (Mob m : w.getEntitiesByClass(Mob.class)) {
                Location l = m.getLocation();
                long key = ((long) (l.getBlockX() >> 4) << 32) ^ ((l.getBlockZ() >> 4) & 0xffffffffL);
                Tally t = byChunk.computeIfAbsent(key, k -> new Tally());
                t.mobs++;
                t.types.merge(m.getType(), 1, Integer::sum);
                if (t.sample == null) {
                    t.sample = l;
                }
            }
            for (Tally t : byChunk.values()) {
                Map.Entry<EntityType, Integer> main = t.types.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow();
                all.add(new Crowded(w.getName(), t.sample.getBlockX() >> 4, t.sample.getBlockZ() >> 4, t.mobs, main.getKey(), main.getValue(), t.sample));
            }
        }
        all.sort((a, b) -> Integer.compare(b.mobs(), a.mobs()));
        return all.subList(0, Math.min(max, all.size()));
    }
}
