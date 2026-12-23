package fr.slipers.xsmp.feature;

import com.destroystokyo.paper.event.entity.PreCreatureSpawnEvent;
import io.papermc.paper.entity.Bucketable;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Allay;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Boss;
import org.bukkit.entity.ElderGuardian;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Raider;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Warden;
import org.bukkit.entity.ZombieVillager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Limite de mobs par chunk, réglée par les admins. Quand un chunk l'atteint, plus rien n'y apparaît : apparitions
 * naturelles, spawners, élevage, œufs, golems des villages... Le surplus déjà là disparaît aussi (voir plus bas).
 * <p>
 * Ne sont jamais bloqués : un mob qui existe déjà (abeille qui sort de sa ruche, poisson d'un seau, perroquet de
 * l'épaule), une transformation (villageois zombifié, têtard → grenouille...), les mobs des plugins (rituel) et
 * des commandes, ceux des raids et des chambres des épreuves (le jeu attend qu'ils apparaissent), et les golems ou
 * le wither construits par un joueur (les blocs seraient perdus).
 * <p>
 * Le surplus déjà là disparaît aussi (réglable) : les joueurs autour sont prévenus, puis après un délai de grâce
 * les mobs en trop sont retirés, les plus nombreux et les plus récents d'abord. Les mobs nommés, apprivoisés, en
 * laisse, montés, d'aquarium, les villageois avec qui on a commercé, les boss, les raids, les gardiens du rituel
 * et les mobs qui portent un objet ramassé ne sont jamais retirés.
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
    /** Chunks au-dessus de la limite → fin de leur délai de grâce. */
    private final Map<ChunkKey, Long> deadlines = new HashMap<>();
    private final NamespacedKey guardianKey;
    private BukkitTask task;
    private long removed;
    private long lastRemovedAt;
    private String lastRemovedWhere;

    public ChunkLimit(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.guardianKey = new NamespacedKey(plugin, "gardien");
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
        deadlines.clear();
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

    // ───────────────────────────── Surplus déjà là ─────────────────────────────
    // Toutes les 10 s, un chunk au-dessus de la limite est repéré : les joueurs autour sont prévenus, puis après le
    // délai de grâce les mobs en trop disparaissent (les plus nombreux et les plus récents d'abord). Ce à quoi les
    // joueurs tiennent n'est jamais retiré (voir isProtected), mais compte quand même dans la limite.

    public boolean removeExcess() {
        return plugin.getConfig().getBoolean(KEY + "remove-excess", true);
    }

    public int graceSeconds() {
        return Math.max(0, Math.min(600, plugin.getConfig().getInt(KEY + "grace-seconds", 60)));
    }

    public long removed() {
        return removed;
    }

    public long lastRemovedAt() {
        return lastRemovedAt;
    }

    public String lastRemovedWhere() {
        return lastRemovedWhere;
    }

    /** Chunks au-dessus de la limite qui attendent la fin de leur délai de grâce. */
    public int waiting() {
        return deadlines.size();
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::scan, 200L, 200L);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        deadlines.clear();
    }

    /** Ce qu'on ne retire jamais : ce à quoi un joueur tient, ou ce qu'un combat attend. */
    public boolean isProtected(Mob m) {
        if (m.customName() != null) {
            return true; // nommé avec une étiquette
        }
        if (m instanceof Tameable t && t.isTamed()) {
            return true;
        }
        if (m.isLeashed() || m.isInsideVehicle() || !m.getPassengers().isEmpty()) {
            return true;
        }
        if (m instanceof Bucketable b && b.isFromBucket()) {
            return true; // poisson ou axolotl d'aquarium
        }
        if (m instanceof Villager v && (v.getVillagerExperience() > 0 || v.getVillagerLevel() > 1)) {
            return true; // on a déjà commercé avec lui
        }
        if (m instanceof ZombieVillager z && z.isConverting()) {
            return true;
        }
        if (m instanceof Raider r && r.getRaid() != null) {
            return true;
        }
        if (m instanceof Boss || m instanceof ElderGuardian || m instanceof Warden || m instanceof Allay) {
            return true;
        }
        if (m.getPersistentDataContainer().has(guardianKey, PersistentDataType.BYTE) || fr.slipers.xsmp.boss.Creatures.of(m) != null) {
            return true; // gardien d'un rituel en cours
        }
        EntityEquipment eq = m.getEquipment();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            try {
                ItemStack it = eq.getItem(slot);
                // un objet ramassé (ou une selle posée) tombe toujours : il appartient à un joueur
                if (!it.isEmpty() && eq.getDropChance(slot) >= 1f) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                // emplacement que ce mob n'a pas
            }
        }
        return false;
    }

    private void scan() {
        int limit = limit();
        if (limit <= 0 || !removeExcess()) {
            deadlines.clear();
            return;
        }
        long now = System.currentTimeMillis();
        Set<ChunkKey> over = new HashSet<>();
        for (World w : Bukkit.getWorlds()) {
            if (fr.slipers.xsmp.util.VoidWorlds.ours(w)) {
                continue; // donjons : les vagues sont comptées ailleurs
            }
            Map<Long, int[]> byChunk = new HashMap<>();
            for (Mob m : w.getEntitiesByClass(Mob.class)) {
                Location l = m.getLocation();
                byChunk.computeIfAbsent(((long) (l.getBlockX() >> 4) << 32) ^ ((l.getBlockZ() >> 4) & 0xffffffffL), k -> new int[1])[0]++;
            }
            for (Map.Entry<Long, int[]> e : byChunk.entrySet()) {
                if (e.getValue()[0] > limit) {
                    over.add(new ChunkKey(w.getUID(), (int) (e.getKey() >> 32), (int) (long) e.getKey()));
                }
            }
        }
        deadlines.keySet().retainAll(over);
        for (ChunkKey k : over) {
            World w = Bukkit.getWorld(k.world());
            if (w == null || !w.isChunkLoaded(k.x(), k.z())) {
                continue;
            }
            Long deadline = deadlines.get(k);
            if (deadline == null) {
                int going = toRemove(w.getChunkAt(k.x(), k.z()), limit).size();
                if (going == 0) {
                    continue; // tout le surplus est protégé : rien à annoncer
                }
                int grace = graceSeconds();
                if (grace == 0) {
                    trim(w.getChunkAt(k.x(), k.z()), limit);
                    continue;
                }
                deadlines.put(k, now + grace * 1000L);
                tellNear(w, k.x(), k.z(), "<prefix><gold>⚠ Trop de mobs dans ce chunk <dark_gray>(limite " + limit + ")</dark_gray> : <white>" + going
                        + "</white> disparaîtront dans <white>" + grace + " s</white>. <gray>Déplace ceux que tu veux garder, ou donne-leur un nom.");
            } else if (now >= deadline) {
                deadlines.remove(k);
                trim(w.getChunkAt(k.x(), k.z()), limit);
            }
        }
    }

    /** Les mobs du chunk qui partiraient : le surplus, pris parmi les non protégés, les plus nombreux et les plus récents d'abord. */
    private List<Mob> toRemove(Chunk chunk, int limit) {
        List<Mob> mobs = new ArrayList<>();
        for (Entity e : chunk.getEntities()) {
            if (e instanceof Mob m && !m.isDead()) {
                mobs.add(m);
            }
        }
        int excess = mobs.size() - limit;
        if (excess <= 0) {
            return List.of();
        }
        List<Mob> removable = new ArrayList<>();
        for (Mob m : mobs) {
            if (!isProtected(m)) {
                removable.add(m);
            }
        }
        Map<EntityType, Integer> perType = new EnumMap<>(EntityType.class);
        removable.forEach(m -> perType.merge(m.getType(), 1, Integer::sum));
        removable.sort(Comparator.comparingInt((Mob m) -> -perType.get(m.getType())).thenComparingInt(Mob::getTicksLived));
        return removable.subList(0, Math.min(excess, removable.size()));
    }

    /** Retire le surplus d'un chunk tout de suite. Rend le nombre de mobs retirés. */
    public int trim(Chunk chunk, int limit) {
        List<Mob> going = toRemove(chunk, limit);
        if (going.isEmpty()) {
            return 0;
        }
        Map<EntityType, Integer> perType = new EnumMap<>(EntityType.class);
        int shown = 0;
        for (Mob m : going) {
            perType.merge(m.getType(), 1, Integer::sum);
            if (shown++ < 40) {
                m.getWorld().spawnParticle(Particle.POOF, m.getLocation().add(0, 0.5, 0), 4, 0.25, 0.25, 0.25, 0.02);
            }
            m.remove();
        }
        int n = going.size();
        counts.clear();
        removed += n;
        lastRemovedAt = System.currentTimeMillis();
        World w = chunk.getWorld();
        lastRemovedWhere = "chunk " + chunk.getX() + ", " + chunk.getZ() + " (" + w.getName() + ")";
        String detail = perType.entrySet().stream().sorted(Map.Entry.<EntityType, Integer>comparingByValue().reversed())
                .map(e -> e.getValue() + " " + e.getKey().getKey().getKey()).collect(java.util.stream.Collectors.joining(", "));
        plugin.getLogger().info("Limite de mobs par chunk (" + limit + ") : " + n + " mob(s) en trop retiré(s) en " + lastRemovedWhere
                + " (blocs " + (chunk.getX() << 4) + " / " + (chunk.getZ() << 4) + ") : " + detail + ".");
        tellNear(w, chunk.getX(), chunk.getZ(), "<prefix><gray>🧹 <white>" + n + "</white> mob" + (n > 1 ? "s" : "") + " en trop " + (n > 1 ? "ont" : "a")
                + " disparu ici <dark_gray>(limite " + limit + " par chunk)</dark_gray>.");
        return n;
    }

    /** Retire tout de suite le surplus de tous les chunks chargés (sans délai de grâce). Rend le total retiré. */
    public int trimAll() {
        int limit = limit();
        if (limit <= 0) {
            return 0;
        }
        int total = 0;
        for (Crowded c : crowded(Integer.MAX_VALUE)) {
            if (c.mobs() <= limit) {
                break;
            }
            World w = c.sample().getWorld();
            if (w != null && w.isChunkLoaded(c.chunkX(), c.chunkZ())) {
                total += trim(w.getChunkAt(c.chunkX(), c.chunkZ()), limit);
            }
        }
        deadlines.clear();
        return total;
    }

    /** Message aux joueurs à moins de 64 blocs du centre du chunk. */
    private static void tellNear(World w, int cx, int cz, String message) {
        double x = (cx << 4) + 8;
        double z = (cz << 4) + 8;
        for (Player p : w.getPlayers()) {
            double dx = p.getLocation().getX() - x;
            double dz = p.getLocation().getZ() - z;
            if (dx * dx + dz * dz <= 64 * 64) {
                Text.send(p, message);
            }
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
            if (fr.slipers.xsmp.util.VoidWorlds.ours(w)) {
                continue;
            }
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
