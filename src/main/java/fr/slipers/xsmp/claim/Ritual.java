package fr.slipers.xsmp.claim;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.type.CopperBulb;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Le rituel de l'Étoile : un admin bâtit l'autel (l'Observatoire du Géomètre) avec /xsmp rituel placer. De nuit, un joueur
 * y jette une Étoile du Nether (avec un autre membre de sa faction) : l'étoile s'élève, les piliers s'éveillent, la foudre
 * tombe, le territoire reçoit des crédits et le joueur le Compas du Géomètre. L'autel est protégé, les boussoles pointent
 * vers lui, et le « Traité de l'Arpenteur » est donné aux joueurs (à leur acceptation, ou à leur prochaine connexion).
 */
public final class Ritual implements Listener {

    /** Demi-largeur de la zone protégée autour du centre. */
    private static final int ZONE = AltarStructure.RADIUS + 1;
    private static final double PRESENCE_RADIUS = 12;
    private static final double TRACK_RADIUS = 24;
    private static final int DURATION = 160;
    private static final Color COPPER = Color.fromRGB(0xe0a96d);

    private final XSMPPlugin plugin;
    private final GeometerCompass compass;
    private final File file;

    private boolean placed;
    private String world;
    private int x;
    private int y;
    private int z;
    private final Set<UUID> bookGiven = ConcurrentHashMap.newKeySet();
    private final Set<UUID> owedCompass = ConcurrentHashMap.newKeySet();

    /** Étoiles jetées près de l'autel : entité → lanceur. */
    private final Map<UUID, UUID> tracked = new HashMap<>();
    private final Map<UUID, Long> trackedSince = new HashMap<>();
    private final Map<UUID, Long> lastMessage = new HashMap<>();
    private BukkitTask watchTask;
    private BukkitTask ambientTask;
    private Performance current;

    public Ritual(XSMPPlugin plugin, GeometerCompass compass) {
        this.plugin = plugin;
        this.compass = compass;
        this.file = new File(plugin.getDataFolder(), "ritual.yml");
    }

    // ───────────────────────────── Réglages ─────────────────────────────

    private FileConfiguration cfg() {
        return plugin.getConfig();
    }

    /** L'objet à offrir à l'autel (Étoile du Nether par défaut). */
    public Material item() {
        return ClaimManager.material(cfg().getString("claims.ritual.item", "NETHER_STAR"));
    }

    public int creditsPerItem() {
        return Math.max(1, Math.min(10_000, cfg().getInt("claims.ritual.credits-per-item", 32)));
    }

    public boolean nightOnly() {
        return cfg().getBoolean("claims.ritual.night-only", true);
    }

    /** Membres de la faction près de l'autel (limité à la taille de la faction, 1 pour un joueur solo). */
    public int minMembers() {
        return Math.max(1, Math.min(10, cfg().getInt("claims.ritual.min-members", 2)));
    }

    public boolean announce() {
        return cfg().getBoolean("claims.ritual.announce", true);
    }

    public boolean lightning() {
        return cfg().getBoolean("claims.ritual.lightning", true);
    }

    public boolean compasses() {
        return cfg().getBoolean("claims.ritual.compasses", true);
    }

    public boolean bookEnabled() {
        return cfg().getBoolean("claims.ritual.book", true);
    }

    // ───────────────────────────── Fichier ─────────────────────────────

    public void load() {
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        placed = yml.isSet("altar.world");
        world = yml.getString("altar.world");
        x = yml.getInt("altar.x");
        y = yml.getInt("altar.y");
        z = yml.getInt("altar.z");
        bookGiven.clear();
        owedCompass.clear();
        readUuids(yml.getStringList("book-given"), bookGiven);
        readUuids(yml.getStringList("owed-compass"), owedCompass);
    }

    private static void readUuids(List<String> lines, Set<UUID> into) {
        for (String s : lines) {
            try {
                into.add(UUID.fromString(s));
            } catch (IllegalArgumentException ignored) {
                // ligne invalide
            }
        }
    }

    public void save() {
        YamlConfiguration yml = new YamlConfiguration();
        yml.options().setHeader(List.of("Autel du rituel des claims (/xsmp rituel) et livres déjà donnés."));
        if (placed) {
            yml.set("altar.world", world);
            yml.set("altar.x", x);
            yml.set("altar.y", y);
            yml.set("altar.z", z);
        }
        yml.set("book-given", bookGiven.stream().map(UUID::toString).toList());
        yml.set("owed-compass", owedCompass.stream().map(UUID::toString).toList());
        try {
            yml.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Rituel : impossible d'enregistrer ritual.yml (" + e.getMessage() + ")");
        }
    }

    public void start() {
        if (ambientTask == null) {
            ambientTask = Bukkit.getScheduler().runTaskTimer(plugin, this::ambient, 40L, 20L);
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            applyCompass(p);
        }
    }

    /** Arrêt du serveur : un rituel en cours est accompli tout de suite (l'étoile n'est jamais perdue). */
    public void shutdown() {
        if (current != null) {
            complete(current, false);
        }
        if (watchTask != null) {
            watchTask.cancel();
            watchTask = null;
        }
        if (ambientTask != null) {
            ambientTask.cancel();
            ambientTask = null;
        }
        tracked.clear();
        trackedSince.clear();
    }

    // ───────────────────────────── L'autel ─────────────────────────────

    public boolean placed() {
        return placed && Bukkit.getWorld(world) != null;
    }

    /** « x, y, z (monde) » de la magnétite, ou null sans autel. */
    public String altarLabel() {
        return placed ? x + ", " + (y + 1) + ", " + z + " (" + world + ")" : null;
    }

    /** Au-dessus de la magnétite. */
    public Location altarLocation() {
        World w = placed ? Bukkit.getWorld(world) : null;
        return w == null ? null : new Location(w, x + 0.5, y + 2, z + 0.5);
    }

    /**
     * Bâtit l'autel sous les pieds de l'admin (son sol devient celui de l'autel). Rend une erreur ou null.
     * L'ancien autel (s'il y en avait un) reste en place mais n'est plus protégé.
     */
    public String place(Player admin) {
        Location l = admin.getLocation();
        String error = place(l.getWorld(), l.getBlockX(), l.getBlockY() - 1, l.getBlockZ(), admin.getName());
        if (error == null) {
            admin.teleport(new Location(l.getWorld(), x + 0.5, y + 1, z + 3.5, 180f, 20f));
        }
        return error;
    }

    /** Bâtit l'autel avec son sol à cette hauteur (console : /xsmp rituel placer x y z). Rend une erreur ou null. */
    public String place(World w, int bx, int by, int bz, String author) {
        if (w.getName().equalsIgnoreCase(plugin.applications().worldName())) {
            return "Pas dans la salle d'attente des candidats.";
        }
        if (by <= w.getMinHeight() || by + AltarStructure.CLEAR_HEIGHT + 2 >= w.getMaxHeight()) {
            return "Trop près du fond ou du plafond du monde.";
        }
        if (current != null) {
            return "Un rituel est en cours : attends qu'il se termine.";
        }
        for (int dx = -AltarStructure.RADIUS; dx <= AltarStructure.RADIUS; dx++) {
            for (int dz = -AltarStructure.RADIUS; dz <= AltarStructure.RADIUS; dz++) {
                if (!AltarStructure.inDisc(dx, dz)) {
                    continue;
                }
                for (int d = 1; d <= AltarStructure.FOUNDATION_DEPTH && by - d >= w.getMinHeight(); d++) {
                    Block b = w.getBlockAt(bx + dx, by - d, bz + dz);
                    if (b.getType().isSolid()) {
                        break;
                    }
                    b.setType(Material.STONE_BRICKS, false);
                }
                for (int dy = 1; dy <= AltarStructure.CLEAR_HEIGHT; dy++) {
                    w.getBlockAt(bx + dx, by + dy, bz + dz).setType(Material.AIR, false);
                }
            }
        }
        for (AltarStructure.Piece piece : AltarStructure.pieces()) {
            w.getBlockAt(bx + piece.dx(), by + piece.dy(), bz + piece.dz()).setType(piece.material(), false);
        }
        placed = true;
        world = w.getName();
        x = bx;
        y = by;
        z = bz;
        save();
        w.playSound(new Location(w, bx + 0.5, by + 2, bz + 0.5), Sound.BLOCK_BEACON_POWER_SELECT, 1.2f, 0.8f);
        plugin.getLogger().info("Autel du rituel bâti par " + author + " en " + altarLabel() + ".");
        for (Player p : Bukkit.getOnlinePlayers()) {
            applyCompass(p);
            offerBook(p);
        }
        return null;
    }

    /** L'autel n'est plus protégé ni utilisable (les blocs restent : les admins peuvent les casser). */
    public void remove() {
        placed = false;
        save();
        for (Player p : Bukkit.getOnlinePlayers()) {
            resetCompass(p);
        }
    }

    /** Ce bloc fait-il partie de la zone protégée de l'autel ? */
    public boolean inZone(Block b) {
        return placed && b.getWorld().getName().equals(world) && Math.abs(b.getX() - x) <= ZONE && Math.abs(b.getZ() - z) <= ZONE
                && b.getY() >= y - AltarStructure.FOUNDATION_DEPTH - 1 && b.getY() <= y + AltarStructure.CLEAR_HEIGHT + 2;
    }

    /** Ce chunk touche-t-il l'autel ? (personne ne peut le claim) */
    public boolean altarChunk(String w, int cx, int cz) {
        return placed && w.equals(world) && cx >= (x - ZONE) >> 4 && cx <= (x + ZONE) >> 4 && cz >= (z - ZONE) >> 4 && cz <= (z + ZONE) >> 4;
    }

    public boolean isLodestone(Block b) {
        return placed && b.getWorld().getName().equals(world) && b.getX() == x && b.getY() == y + 1 && b.getZ() == z;
    }

    public static boolean isNight(World w) {
        long t = w.getTime() % 24000;
        return t >= 12542 && t <= 23459;
    }

    private void setBulbs(boolean lit) {
        World w = placed ? Bukkit.getWorld(world) : null;
        if (w == null || !w.isChunkLoaded(x >> 4, z >> 4)) {
            return;
        }
        for (int i = 0; i < AltarStructure.PILLARS.length; i++) {
            setBulb(w, i, lit);
        }
    }

    private void setBulb(World w, int pillar, boolean lit) {
        int[] p = AltarStructure.PILLARS[pillar];
        Block b = w.getBlockAt(x + p[0], y + AltarStructure.BULB_HEIGHT, z + p[1]);
        if (b.getBlockData() instanceof CopperBulb bulb && bulb.isLit() != lit) {
            bulb.setLit(lit);
            b.setBlockData(bulb, false);
        }
    }

    /** L'autel « respire » la nuit quand quelqu'un est près de lui. */
    private void ambient() {
        World w = placed ? Bukkit.getWorld(world) : null;
        if (w == null || current != null || !w.isChunkLoaded(x >> 4, z >> 4) || (nightOnly() && !isNight(w))) {
            return;
        }
        Location c = new Location(w, x + 0.5, y + 2.1, z + 0.5);
        boolean someone = false;
        for (Player p : w.getPlayers()) {
            if (p.getLocation().distanceSquared(c) < 32 * 32) {
                someone = true;
                break;
            }
        }
        if (someone) {
            w.spawnParticle(Particle.ENCHANT, c, 10, 0.5, 0.4, 0.5, 0.6);
            w.spawnParticle(Particle.END_ROD, c.clone().add(0, 0.2, 0), 1, 0.25, 0.1, 0.25, 0.01);
        }
    }

    // ───────────────────────────── Boussoles, livre, compas ─────────────────────────────

    /** Les boussoles du joueur pointent vers l'autel (le spawn du monde ne change pas). */
    public void applyCompass(Player p) {
        Location l = altarLocation();
        if (l != null && compasses()) {
            p.setCompassTarget(l);
        }
    }

    public void resetCompass(Player p) {
        p.setCompassTarget(Bukkit.getWorlds().getFirst().getSpawnLocation());
    }

    /** Les boussoles de tout le monde (après un changement de réglage). */
    public void refreshCompasses() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (placed() && compasses()) {
                applyCompass(p);
            } else {
                resetCompass(p);
            }
        }
    }

    public ItemStack book() {
        ClaimManager claims = plugin.claims();
        return RitualBook.create(new RitualBook.Settings(ClaimManager.itemName(item()), creditsPerItem(), Math.max(1, claims.chunkCost()),
                minMembers(), nightOnly(), altarLabel()));
    }

    /** Donne le livre une seule fois (nouveau joueur accepté, ou ancien joueur à sa connexion). */
    public void offerBook(Player p) {
        if (!placed() || !bookEnabled() || !plugin.claims().enabled() || bookGiven.contains(p.getUniqueId())
                || plugin.applications().isWaiting(p)) {
            return;
        }
        bookGiven.add(p.getUniqueId());
        save();
        giveBook(p);
    }

    public void giveBook(Player p) {
        give(p, book());
        Text.send(p, "<prefix><#ffd27f>📖 Tu as reçu le <white>Traité de l'Arpenteur</white> : il raconte le rituel de l'Étoile, qui donne "
                + "un territoire. <dark_gray>(/claim livre pour en ravoir un)");
        p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 1f);
    }

    /** Juste après la sortie de la salle d'attente (candidature acceptée). */
    public void afterRelease(Player p) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) {
                offerBook(p);
                applyCompass(p);
            }
        }, 80L);
    }

    /** Donne un compas (admin) : le joueur peut borner le territoire de sa faction, ou le sien. */
    public void grantCompass(Player p) {
        plugin.claims().addSurveyor(p.getUniqueId());
        give(p, compass.create(p));
        Text.send(p, "<prefix><#ffd27f>✦ Un admin t'a confié le Compas du Géomètre</#ffd27f> <gray>: clic droit pour ajouter le chunk où tu es, "
                + "accroupi + clic droit pour envoyer ta demande.");
    }

    private static void give(Player p, ItemStack item) {
        for (ItemStack rest : p.getInventory().addItem(item).values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), rest);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) {
                return;
            }
            applyCompass(p);
            if (plugin.applications().isWaiting(p)) {
                return;
            }
            if (owedCompass.remove(p.getUniqueId())) {
                save();
                if (!compass.has(p)) {
                    give(p, compass.create(p));
                    Text.send(p, "<prefix><#ffd27f>✦ Le rituel s'est achevé pendant ton absence</#ffd27f> <gray>: voici ton Compas du Géomètre.");
                }
            }
            offerBook(p);
        }, 40L);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) {
                applyCompass(p);
            }
        }, 2L);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player p = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) {
                applyCompass(p);
            }
        }, 2L);
    }

    /** Clic droit sur la magnétite : un nouveau compas pour qui a fait le rituel, sinon un indice. */
    @EventHandler(priority = EventPriority.LOW)
    public void onLodestone(PlayerInteractEvent event) {
        Block b = event.getClickedBlock();
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK || b == null || !isLodestone(b)) {
            return;
        }
        ItemStack hand = event.getItem();
        if (hand != null && hand.getType() == Material.COMPASS) {
            return; // boussole de magnétite : laissée au jeu
        }
        event.setCancelled(true);
        Player p = event.getPlayer();
        if (!cooldown(p, 1000)) {
            return;
        }
        ClaimManager claims = plugin.claims();
        if (claims.isSurveyor(p.getUniqueId(), claims.ownerOf(p))) {
            if (compass.has(p)) {
                Text.send(p, "<prefix><gray>La magnétite vibre doucement : ton compas est déjà avec toi.");
            } else {
                give(p, compass.create(p));
                Text.send(p, "<prefix><#ffd27f>✦ L'autel te confie un nouveau Compas du Géomètre.");
                p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
            }
        } else {
            Text.send(p, "<prefix><gray>La magnétite est froide. Jette " + Text.escape(RitualBook.article(ClaimManager.itemName(item())))
                    + " sur l'autel" + (nightOnly() ? ", de nuit," : "") + " pour sceller un pacte. <dark_gray>(Traité de l'Arpenteur : /claim livre)");
        }
    }

    private boolean cooldown(Player p, long millis) {
        long now = System.currentTimeMillis();
        Long last = lastMessage.get(p.getUniqueId());
        if (last != null && now - last < millis) {
            return false;
        }
        lastMessage.put(p.getUniqueId(), now);
        return true;
    }

    // ───────────────────────────── Le rituel ─────────────────────────────

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        Item item = event.getItemDrop();
        Location c = altarLocation();
        if (c == null || item.getItemStack().getType() != item() || !plugin.claims().enabled()) {
            return;
        }
        Location l = event.getPlayer().getLocation();
        if (l.getWorld() != c.getWorld() || l.distanceSquared(c) > TRACK_RADIUS * TRACK_RADIUS) {
            return;
        }
        tracked.put(item.getUniqueId(), event.getPlayer().getUniqueId());
        trackedSince.put(item.getUniqueId(), System.currentTimeMillis());
        if (watchTask == null) {
            watchTask = Bukkit.getScheduler().runTaskTimer(plugin, this::watch, 2L, 2L);
        }
    }

    private void watch() {
        Iterator<Map.Entry<UUID, UUID>> it = tracked.entrySet().iterator();
        long now = System.currentTimeMillis();
        while (it.hasNext()) {
            Map.Entry<UUID, UUID> e = it.next();
            Entity ent = Bukkit.getEntity(e.getKey());
            Long since = trackedSince.get(e.getKey());
            if (!(ent instanceof Item item) || !item.isValid() || since == null || now - since > 15_000) {
                it.remove();
                trackedSince.remove(e.getKey());
                continue;
            }
            if (!onDais(item.getLocation())) {
                continue;
            }
            it.remove();
            trackedSince.remove(e.getKey());
            arrive(item, e.getValue());
        }
        if (tracked.isEmpty() && watchTask != null) {
            watchTask.cancel();
            watchTask = null;
        }
    }

    /** Sur la magnétite ou le socle d'améthyste autour. */
    private boolean onDais(Location l) {
        return placed && l.getWorld().getName().equals(world) && Math.abs(l.getX() - (x + 0.5)) <= 1.6 && Math.abs(l.getZ() - (z + 0.5)) <= 1.6
                && l.getY() >= y + 0.9 && l.getY() <= y + 3.2;
    }

    private void arrive(Item item, UUID thrower) {
        Player p = Bukkit.getPlayer(thrower);
        if (p == null) {
            return;
        }
        String error = conditions(p);
        if (error != null) {
            reject(item, p, error);
            return;
        }
        begin(item, p);
    }

    /** Pourquoi l'autel refuse le rituel de ce joueur maintenant (null = il l'accepte). */
    public String conditions(Player p) {
        ClaimManager claims = plugin.claims();
        if (!claims.enabled()) {
            return "les territoires sont désactivés sur ce serveur.";
        }
        if (current != null) {
            return "un rituel est déjà en cours, attends qu'il s'achève.";
        }
        if (plugin.applications().isWaiting(p)) {
            return "ta candidature n'est pas encore acceptée.";
        }
        World w = Bukkit.getWorld(world);
        if (w == null) {
            return "l'autel est introuvable.";
        }
        if (nightOnly() && !isNight(w)) {
            return "il dort. Reviens à la nuit tombée.";
        }
        String owner = claims.ownerOf(p);
        int need = needed(owner);
        int here = present(owner);
        if (here < need) {
            return "il faut " + need + " membres de " + Text.plain(Text.mm(claims.ownerTag(owner))) + " près de lui (" + here + " ici).";
        }
        return null;
    }

    private int needed(String owner) {
        if (ClaimManager.isPersonal(owner)) {
            return 1;
        }
        return Math.max(1, Math.min(minMembers(), plugin.claims().members(owner).size()));
    }

    private int present(String owner) {
        Location c = altarLocation();
        if (c == null) {
            return 0;
        }
        int n = 0;
        for (Player p : c.getWorld().getPlayers()) {
            if (p.getGameMode() != GameMode.SPECTATOR && !p.isDead() && p.getLocation().distanceSquared(c) <= PRESENCE_RADIUS * PRESENCE_RADIUS
                    && plugin.claims().isMember(p.getUniqueId(), owner)) {
                n++;
            }
        }
        return n;
    }

    private void reject(Item item, Player p, String why) {
        Location l = item.getLocation();
        Vector back = p.getLocation().toVector().subtract(l.toVector());
        if (back.lengthSquared() > 0.01) {
            back.normalize().multiply(0.45);
        }
        item.setVelocity(back.setY(0.35));
        l.getWorld().spawnParticle(Particle.SMOKE, l, 12, 0.2, 0.2, 0.2, 0.02);
        l.getWorld().playSound(l, Sound.BLOCK_BEACON_DEACTIVATE, 0.8f, 1.4f);
        if (cooldown(p, 1500)) {
            Text.send(p, "<prefix><gray>✦ L'autel repousse ton offrande : <white>" + Text.escape(why));
        }
    }

    /** Un rituel en cours. */
    private final class Performance {
        final UUID thrower;
        final String name;
        final String owner;
        final int amount;
        final ItemDisplay star;
        BukkitTask task;
        int tick;

        Performance(UUID thrower, String name, String owner, int amount, ItemDisplay star) {
            this.thrower = thrower;
            this.name = name;
            this.owner = owner;
            this.amount = amount;
            this.star = star;
        }
    }

    private void begin(Item item, Player p) {
        int amount = item.getItemStack().getAmount();
        Material offered = item.getItemStack().getType();
        item.remove();
        World w = Bukkit.getWorld(world);
        Location c = new Location(w, x + 0.5, y + 2.3, z + 0.5);
        ItemDisplay star = w.spawn(c, ItemDisplay.class, d -> {
            d.setItemStack(new ItemStack(offered));
            d.setPersistent(false);
            d.setBillboard(Display.Billboard.FIXED);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setGlowing(true);
            d.setGlowColorOverride(ClaimManager.GOLD);
            d.setTeleportDuration(2);
            d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(0.9f, 0.9f, 0.9f), new AxisAngle4f()));
        });
        current = new Performance(p.getUniqueId(), p.getName(), plugin.claims().ownerOf(p), amount, star);
        setBulbs(false);
        w.playSound(c, Sound.BLOCK_BEACON_ACTIVATE, 1.5f, 0.8f);
        w.playSound(c, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1.2f, 0.7f);
        p.sendActionBar(Text.mm("<#ffd27f>✦ L'autel accepte ton offrande..."));
        Performance r = current;
        r.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> step(r), 1L, 1L);
    }

    private void step(Performance r) {
        if (current != r) {
            r.task.cancel();
            return;
        }
        int t = ++r.tick;
        World w = Bukkit.getWorld(world);
        if (w == null) {
            complete(r, false);
            return;
        }
        double rise = Math.min(1.0, t / 140.0);
        double ease = rise * rise * (3 - 2 * rise);
        Location s = new Location(w, x + 0.5, y + 2.3 + ease * 2.2, z + 0.5);
        if (t % 2 == 0 && r.star.isValid()) {
            s.setYaw((t * 9) % 360);
            r.star.teleport(s);
        }
        if (t % 2 == 0) {
            for (int i = 0; i < 2; i++) {
                double a = t * 0.22 + i * Math.PI;
                w.spawnParticle(Particle.END_ROD, s.getX() + Math.cos(a) * 0.9, s.getY() - 0.2, s.getZ() + Math.sin(a) * 0.9, 1, 0, 0, 0, 0);
            }
        }
        if (t % 4 == 0) {
            w.spawnParticle(Particle.ENCHANT, x + 0.5, y + 2.2, z + 0.5, 14, 0.7, 0.3, 0.7, 1.0);
        }
        for (int i = 0; i < AltarStructure.PILLARS.length; i++) {
            int at = 20 + i * 28;
            if (t == at) {
                awaken(w, i);
            } else if (t > at && t < DURATION - 5 && t % 3 == 0) {
                beam(w, pillarTop(w, i), s);
            }
        }
        if (t == 130) {
            w.playSound(s, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 1.5f, 0.7f);
            w.playSound(s, Sound.BLOCK_CONDUIT_ACTIVATE, 1.5f, 1.0f);
            w.spawnParticle(Particle.REVERSE_PORTAL, s, 80, 0.6, 0.6, 0.6, 0.05);
        }
        if (t >= DURATION) {
            if (lightning()) {
                w.strikeLightningEffect(new Location(w, x + 0.5, y + 2, z + 0.5));
            }
            w.spawnParticle(Particle.TOTEM_OF_UNDYING, s, 140, 0.4, 0.6, 0.4, 0.5);
            w.spawnParticle(Particle.END_ROD, s, 40, 0.3, 0.3, 0.3, 0.15);
            w.playSound(s, Sound.ENTITY_PLAYER_LEVELUP, 1.2f, 0.6f);
            complete(r, true);
        }
    }

    private Location pillarTop(World w, int i) {
        int[] p = AltarStructure.PILLARS[i];
        return new Location(w, x + p[0] + 0.5, y + AltarStructure.BULB_HEIGHT + 0.5, z + p[1] + 0.5);
    }

    private void awaken(World w, int i) {
        Location top = pillarTop(w, i);
        setBulb(w, i, true);
        w.spawnParticle(Particle.SOUL_FIRE_FLAME, top.clone().add(0, -2, 0), 24, 0.15, 1.3, 0.15, 0.01);
        w.spawnParticle(Particle.WAX_OFF, top, 12, 0.3, 0.3, 0.3, 0.5);
        w.playSound(top, Sound.BLOCK_END_PORTAL_FRAME_FILL, 1.4f, 0.7f + i * 0.15f);
        w.playSound(top, Sound.BLOCK_COPPER_BULB_TURN_ON, 1f, 1f);
    }

    private static void beam(World w, Location from, Location to) {
        Particle.DustOptions dust = new Particle.DustOptions(COPPER, 0.8f);
        Vector step = to.toVector().subtract(from.toVector()).multiply(1.0 / 12);
        Location at = from.clone();
        for (int i = 0; i <= 12; i++) {
            w.spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, dust);
            at.add(step);
        }
    }

    /** Fin du rituel : crédits, pacte, compas, annonces. {@code effects} = faux à l'arrêt du serveur. */
    private void complete(Performance r, boolean effects) {
        if (r.task != null) {
            r.task.cancel();
        }
        if (r.star.isValid()) {
            r.star.remove();
        }
        current = null;
        ClaimManager claims = plugin.claims();
        int credits = r.amount * creditsPerItem();
        claims.addPact(r.owner, new ClaimManager.Pact(r.thrower, r.name, item().name(), r.amount, credits, System.currentTimeMillis()));
        plugin.getLogger().info("Rituel accompli par " + r.name + " pour " + claims.ownerName(r.owner) + " : " + r.amount + " × " + item().name()
                + " = " + credits + " crédits.");
        String tag = claims.ownerTag(r.owner);
        boolean personal = ClaimManager.isPersonal(r.owner);
        Player p = Bukkit.getPlayer(r.thrower);
        if (p == null) {
            owedCompass.add(r.thrower);
            save();
        } else {
            if (!compass.has(p)) {
                give(p, compass.create(p));
            }
            p.showTitle(Title.title(Text.mm("<#ffd27f>✦ Le pacte est scellé ✦"),
                    Text.mm("<gray>+<white>" + credits + "</white> crédits de territoire" + (personal ? "" : " pour " + tag)),
                    Title.Times.times(Duration.ofMillis(400), Duration.ofSeconds(4), Duration.ofSeconds(1))));
            Text.send(p, "<prefix><#ffd27f>✦ Le pacte est scellé.</#ffd27f> <gray>Les quatre piliers t'ont reconnu, <white>" + Text.escape(r.name)
                    + "</white>. " + (personal ? "Tu reçois" : tag + " <gray>reçoit") + " <white>" + credits + "</white> crédits de territoire.");
            Text.send(p, "<prefix><gray>Le <#ffd27f>Compas du Géomètre</#ffd27f> est lié à toi : <white>clic droit</white> pour ajouter le chunk où tu es, "
                    + "<white>accroupi + clic droit</white> pour envoyer ta demande aux admins. Suivi : <white>/claim");
        }
        if (effects) {
            Location c = altarLocation();
            for (UUID u : claims.members(r.owner)) {
                Player m = Bukkit.getPlayer(u);
                if (m != null && m != p && c != null && m.getWorld() == c.getWorld() && m.getLocation().distanceSquared(c) < 40 * 40) {
                    m.showTitle(Title.title(Text.mm("<#ffd27f>✦ Le pacte est scellé ✦"), Text.mm("<gray>" + Text.escape(r.name) + " a offert une étoile à l'autel"),
                            Title.Times.times(Duration.ofMillis(400), Duration.ofSeconds(3), Duration.ofSeconds(1))));
                }
            }
            if (announce()) {
                for (Player o : Text.audience()) {
                    Text.send(o, "<prefix><#ffd27f>✦</#ffd27f> <white>" + Text.escape(r.name) + "</white> <gray>a accompli le rituel de l'Étoile"
                            + (personal ? "" : " pour " + tag) + "<gray> !");
                }
            }
            for (Player admin : Bukkit.getOnlinePlayers()) {
                if (admin.hasPermission(Perms.ADMIN) && !announce()) {
                    Text.send(admin, "<prefix><dark_gray>Rituel accompli par " + Text.escape(r.name) + " (" + credits + " crédits).");
                }
            }
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (current == null) {
                    setBulbs(false);
                }
            }, 100L);
        } else {
            setBulbs(false);
        }
    }

    // ───────────────────────────── Protection de l'autel ─────────────────────────────

    private void protectedMessage(Player p) {
        if (cooldown(p, 1500)) {
            p.sendActionBar(Text.mm("<#ffd27f>✦ L'autel du rituel est protégé." + (p.hasPermission(Perms.ADMIN) ? " <dark_gray>(/xsmp rituel retirer)" : "")));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (inZone(event.getBlock())) {
            event.setCancelled(true);
            protectedMessage(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (inZone(event.getBlock())) {
            event.setCancelled(true);
            protectedMessage(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent event) {
        if (inZone(event.getBlock())) {
            event.setCancelled(true);
            protectedMessage(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        if (inZone(event.getBlock())) {
            event.setCancelled(true);
            protectedMessage(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(this::inZone);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(this::inZone);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (inZone(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent event) {
        if (inZone(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        if (inZone(event.getToBlock()) && !inZone(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        for (Block b : event.getBlocks()) {
            if (inZone(b) || inZone(b.getRelative(event.getDirection()))) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        for (Block b : event.getBlocks()) {
            if (inZone(b)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onEntityChange(EntityChangeBlockEvent event) {
        if (inZone(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onGrow(StructureGrowEvent event) {
        event.getBlocks().removeIf((BlockState s) -> inZone(s.getBlock()));
    }
}
