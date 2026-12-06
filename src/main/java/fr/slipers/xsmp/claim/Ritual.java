package fr.slipers.xsmp.claim;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Difficulty;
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
import java.util.ArrayList;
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
    /** Durée de l'élévation de l'offrande, puis du final (en ticks). */
    private static final int ASCEND = 110;
    private static final int FINALE = 50;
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
    private RitualBattle battle;
    private CompassPassage passage;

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

    /** Crédits donnés par chaque palier après l'Étoile. */
    public int creditsPerTier() {
        return Math.max(0, Math.min(10_000, cfg().getInt("claims.ritual.credits-per-tier", 1)));
    }

    /** Les paliers après l'Étoile (claims.ritual.tiers ; au-delà du dernier, sa quantité double à chaque fois). */
    public List<RitualTiers.Offering> tiers() {
        return RitualTiers.parse(cfg().getStringList("claims.ritual.tiers"), creditsPerTier());
    }

    /** Ce que l'autel demande maintenant à ce territoire. */
    public RitualTiers.Offering offering(String owner) {
        return RitualTiers.at(plugin.claims().stage(owner), tiers(), item(), creditsPerItem());
    }

    /** Ce que l'autel demande à un stade donné (menus). */
    public RitualTiers.Offering offeringAt(int stage) {
        return RitualTiers.at(stage, tiers(), item(), creditsPerItem());
    }

    /** Les gardiens de l'autel (3 vagues) défendent-ils chaque offrande ? */
    public boolean battle() {
        return cfg().getBoolean("claims.ritual.battle", true);
    }

    /** Taille des vagues de gardiens, en % (100 = normal). */
    public int battleSize() {
        return Math.max(25, Math.min(400, cfg().getInt("claims.ritual.battle-size", 100)));
    }

    /** Heures entre deux Passages du Compas d'un même territoire (0 = sans attente). */
    public int passageCooldownHours() {
        return Math.max(0, Math.min(720, cfg().getInt("claims.ritual.passage-cooldown-hours", 24)));
    }

    /** Le Passage du Compas (null avant le démarrage). */
    public CompassPassage passage() {
        return passage;
    }

    GeometerCompass compass() {
        return compass;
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
        if (battle == null) {
            battle = new RitualBattle(plugin);
            Bukkit.getPluginManager().registerEvents(battle, plugin);
        }
        if (passage == null) {
            passage = new CompassPassage(plugin, this, compass);
            Bukkit.getPluginManager().registerEvents(passage, plugin);
        }
        if (ambientTask == null) {
            ambientTask = Bukkit.getScheduler().runTaskTimer(plugin, this::ambient, 40L, 20L);
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            applyCompass(p);
        }
    }

    /**
     * Arrêt du serveur : un rituel dont les gardiens sont vaincus est accompli tout de suite ; sinon il est interrompu
     * et l'offrande rendue. Un Passage du Compas en cours est annulé (le compas reste à son arpenteur).
     */
    public void shutdown() {
        if (current != null) {
            if (current.phase == Phase.FINALE) {
                complete(current, false);
            } else {
                abort(current, "redémarrage du serveur");
            }
        }
        if (passage != null) {
            passage.shutdown();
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

    /** Ce joueur est-il près de l'autel (même monde, à moins de {@code radius} blocs) ? */
    public boolean nearAltar(Player p, double radius) {
        Location c = altarLocation();
        return c != null && p.getWorld() == c.getWorld() && p.getLocation().distanceSquared(c) <= radius * radius;
    }

    /** Un compas à rendre à ce joueur à sa prochaine connexion. */
    void oweCompass(UUID player) {
        owedCompass.add(player);
        save();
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
        if (passage != null && passage.busy()) {
            return "Un Passage du Compas est en cours : attends qu'il se termine.";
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

    void setBulbs(boolean lit) {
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
                minMembers(), nightOnly(), altarLabel(), tiers().stream().map(RitualTiers.Offering::label).toList(), creditsPerTier(), battle(),
                passageCooldownHours()));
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

    static void give(Player p, ItemStack item) {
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
            if (p.getUniqueId().equals(compass.owner(hand)) && passage != null) {
                passage.open(p); // Passage du Compas : choisir l'héritier
            } else if (compass.has(p)) {
                Text.send(p, "<prefix><gray>La magnétite vibre doucement : ton compas est déjà avec toi. <dark_gray>(tiens-le en main et clique "
                        + "la magnétite pour le transmettre à un autre membre : le Passage du Compas)");
            } else {
                give(p, compass.create(p));
                Text.send(p, "<prefix><#ffd27f>✦ L'autel te confie un nouveau Compas du Géomètre.");
                p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
            }
        } else {
            RitualTiers.Offering o = offering(claims.ownerOf(p));
            String what = o.star() ? RitualBook.article(ClaimManager.itemName(o.item())) : o.label();
            Text.send(p, "<prefix><gray>La magnétite est froide. Jette " + Text.escape(what) + " sur l'autel" + (nightOnly() ? ", de nuit," : "")
                    + " pour sceller un pacte" + (o.star() ? "" : " (" + stageLabel(o) + ")") + ". <dark_gray>(Traité de l'Arpenteur : /claim livre)");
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
        if (c == null || !plugin.claims().enabled() || !offeringMaterial(item.getItemStack().getType())) {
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

    /** L'Étoile ou l'objet d'un palier (les autres objets jetés près de l'autel sont ignorés). */
    private boolean offeringMaterial(Material m) {
        if (m == item()) {
            return true;
        }
        for (RitualTiers.Offering o : tiers()) {
            if (o.item() == m) {
                return true;
            }
        }
        return false;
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

    /**
     * Un objet arrive sur l'autel. Il doit être celui que le territoire doit offrir maintenant (l'Étoile, puis les paliers) ;
     * les objets jetés par les membres s'additionnent jusqu'à la quantité demandée.
     */
    private void arrive(Item item, UUID thrower) {
        Player p = Bukkit.getPlayer(thrower);
        if (p == null || !item.isValid()) {
            return;
        }
        String error = conditions(p);
        if (error != null) {
            reject(item, p, error);
            return;
        }
        String owner = plugin.claims().ownerOf(p);
        RitualTiers.Offering o = offering(owner);
        if (item.getItemStack().getType() != o.item()) {
            reject(item, p, "il attend " + o.label() + " (" + stageLabel(o) + ").");
            return;
        }
        List<Item> pool = pool(owner, o.item());
        int sum = 0;
        for (Item i : pool) {
            sum += i.getItemStack().getAmount();
        }
        if (sum < o.amount()) {
            Location l = item.getLocation();
            l.getWorld().spawnParticle(Particle.ENCHANT, l, 12, 0.3, 0.3, 0.3, 0.5);
            l.getWorld().playSound(l, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 0.6f + 0.8f * sum / o.amount());
            String msg = "<#ffd27f>✦ L'autel attend <white>" + sum + " / " + o.amount() + "</white> × " + Text.escape(ClaimManager.itemName(o.item()))
                    + " <dark_gray>(" + stageLabel(o) + ")";
            for (Player m : nearMembers(owner)) {
                m.sendActionBar(Text.mm(msg));
            }
            return;
        }
        consume(pool, o.amount());
        begin(p, owner, o);
    }

    /** « l'Étoile » ou « palier 3 » */
    public static String stageLabel(RitualTiers.Offering o) {
        return o.star() ? "pacte de l'Étoile" : "palier " + o.stage();
    }

    /** Les objets de ce type posés sur l'autel par les membres du territoire. */
    private List<Item> pool(String owner, Material m) {
        List<Item> list = new ArrayList<>();
        World w = Bukkit.getWorld(world);
        if (w == null) {
            return list;
        }
        for (Entity e : w.getNearbyEntities(new Location(w, x + 0.5, y + 2, z + 0.5), 2.5, 2.5, 2.5)) {
            if (e instanceof Item i && i.isValid() && i.getItemStack().getType() == m && onDais(i.getLocation())) {
                UUID by = i.getThrower();
                if (by != null && plugin.claims().isMember(by, owner)) {
                    list.add(i);
                }
            }
        }
        return list;
    }

    /** Prend {@code amount} objets dans le tas ; le surplus est repoussé vers son lanceur. */
    private void consume(List<Item> pool, int amount) {
        int need = amount;
        for (Item i : pool) {
            ItemStack s = i.getItemStack();
            int take = Math.min(need, s.getAmount());
            need -= take;
            if (take >= s.getAmount()) {
                i.remove();
                continue;
            }
            s.setAmount(s.getAmount() - take);
            i.setItemStack(s);
            push(i, i.getThrower() == null ? null : Bukkit.getPlayer(i.getThrower()));
        }
    }

    private void push(Item item, Player toward) {
        Location l = item.getLocation();
        Vector back = toward != null && toward.getWorld() == l.getWorld()
                ? toward.getLocation().toVector().subtract(l.toVector())
                : new Vector(l.getX() - (x + 0.5), 0, l.getZ() - (z + 0.5));
        back.setY(0);
        if (back.lengthSquared() < 0.01) {
            back = new Vector(1, 0, 0);
        }
        item.setVelocity(back.normalize().multiply(0.45).setY(0.35));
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
        if (passage != null && passage.busy()) {
            return "un Passage du Compas est en cours, attends qu'il s'achève.";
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
        if (battle() && w.getDifficulty() == Difficulty.PEACEFUL) {
            return "le monde est en Paisible : les gardiens de l'autel ne peuvent pas s'éveiller.";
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
        return nearMembers(owner).size();
    }

    /** Les membres du territoire près de l'autel (vivants, pas spectateurs). */
    List<Player> nearMembers(String owner) {
        List<Player> list = new ArrayList<>();
        Location c = altarLocation();
        if (c == null) {
            return list;
        }
        for (Player p : c.getWorld().getPlayers()) {
            if (p.getGameMode() != GameMode.SPECTATOR && !p.isDead() && p.getLocation().distanceSquared(c) <= PRESENCE_RADIUS * PRESENCE_RADIUS
                    && plugin.claims().isMember(p.getUniqueId(), owner)) {
                list.add(p);
            }
        }
        return list;
    }

    private void reject(Item item, Player p, String why) {
        Location l = item.getLocation();
        push(item, p);
        l.getWorld().spawnParticle(Particle.SMOKE, l, 12, 0.2, 0.2, 0.2, 0.02);
        l.getWorld().playSound(l, Sound.BLOCK_BEACON_DEACTIVATE, 0.8f, 1.4f);
        if (cooldown(p, 1500)) {
            Text.send(p, "<prefix><gray>✦ L'autel repousse ton offrande : <white>" + Text.escape(why));
        }
    }

    private enum Phase { ASCENSION, BATTLE, FINALE }

    /** Un rituel en cours : l'offrande s'élève, les gardiens la défendent, puis le pacte est scellé. */
    private final class Performance {
        final UUID thrower;
        final String name;
        final String owner;
        final RitualTiers.Offering offering;
        final ItemDisplay star;
        BukkitTask task;
        Phase phase = Phase.ASCENSION;
        int phaseTick;
        RitualBattle.Fight fight;

        Performance(UUID thrower, String name, String owner, RitualTiers.Offering offering, ItemDisplay star) {
            this.thrower = thrower;
            this.name = name;
            this.owner = owner;
            this.offering = offering;
            this.star = star;
        }
    }

    /** Un rituel est-il en cours ? */
    public boolean performing() {
        return current != null;
    }

    private void begin(Player p, String owner, RitualTiers.Offering o) {
        World w = Bukkit.getWorld(world);
        Location c = new Location(w, x + 0.5, y + 2.3, z + 0.5);
        ItemDisplay star = w.spawn(c, ItemDisplay.class, d -> {
            d.setItemStack(new ItemStack(o.item()));
            d.setPersistent(false);
            d.setBillboard(Display.Billboard.FIXED);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setGlowing(true);
            d.setGlowColorOverride(ClaimManager.GOLD);
            d.setTeleportDuration(2);
            d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(0.9f, 0.9f, 0.9f), new AxisAngle4f()));
        });
        current = new Performance(p.getUniqueId(), p.getName(), owner, o, star);
        setBulbs(false);
        w.playSound(c, Sound.BLOCK_BEACON_ACTIVATE, 1.5f, 0.8f);
        w.playSound(c, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1.2f, 0.7f);
        p.sendActionBar(Text.mm("<#ffd27f>✦ L'autel accepte ton offrande..."));
        if (battle()) {
            for (Player m : nearMembers(owner)) {
                Text.send(m, "<prefix><#ffd27f>✦ L'autel accepte l'offrande de " + Text.escape(p.getName()) + "</#ffd27f> <gray>(" + Text.escape(o.label())
                        + ") : ses gardiens vont s'éveiller. <white>Restez près de lui et défendez-la</white> — trois vagues, la dernière est terrible. "
                        + "Si vous tombez tous, l'offrande est perdue.");
            }
        }
        Performance r = current;
        r.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> step(r), 1L, 1L);
    }

    private void step(Performance r) {
        if (current != r) {
            r.task.cancel();
            return;
        }
        World w = Bukkit.getWorld(world);
        if (w == null) {
            abort(r, "l'autel est introuvable");
            return;
        }
        r.phaseTick++;
        switch (r.phase) {
            case ASCENSION -> ascend(r, w);
            case BATTLE -> defend(r, w);
            case FINALE -> finale(r, w);
        }
    }

    /** L'offrande s'élève et les piliers s'éveillent un à un. */
    private void ascend(Performance r, World w) {
        int t = r.phaseTick;
        double rise = Math.min(1.0, t / 100.0);
        double ease = rise * rise * (3 - 2 * rise);
        Location s = new Location(w, x + 0.5, y + 2.3 + ease * 2.2, z + 0.5);
        spin(r, s, t, 9);
        orbit(w, s, t);
        for (int i = 0; i < AltarStructure.PILLARS.length; i++) {
            int at = 15 + i * 20;
            if (t == at) {
                awaken(w, i);
            } else if (t > at && t % 3 == 0) {
                beam(w, pillarTop(w, i), s);
            }
        }
        if (t == 90) {
            if (battle()) {
                w.playSound(s, Sound.ENTITY_WARDEN_HEARTBEAT, 2f, 0.6f);
                w.playSound(s, Sound.BLOCK_BELL_RESONATE, 1.5f, 0.6f);
            } else {
                w.playSound(s, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 1.5f, 0.7f);
                w.playSound(s, Sound.BLOCK_CONDUIT_ACTIVATE, 1.5f, 1.0f);
            }
            w.spawnParticle(Particle.REVERSE_PORTAL, s, 80, 0.6, 0.6, 0.6, 0.05);
        }
        if (t < ASCEND) {
            return;
        }
        r.phaseTick = 0;
        if (battle()) {
            r.phase = Phase.BATTLE;
            if (r.star.isValid()) {
                r.star.setGlowColorOverride(Color.fromRGB(0xc792ff));
            }
            r.fight = battle.start(r.owner, new Location(w, x + 0.5, y + 1, z + 0.5));
        } else {
            r.phase = Phase.FINALE;
        }
    }

    /** Les gardiens attaquent : l'offrande flotte au-dessus de l'autel tant qu'ils ne sont pas vaincus. */
    private void defend(Performance r, World w) {
        int t = r.phaseTick;
        Location s = top(w).add(0, Math.sin(t / 15.0) * 0.15, 0);
        spin(r, s, t, 4);
        if (t % 8 == 0) {
            for (int i = 0; i < AltarStructure.PILLARS.length; i++) {
                beam(w, pillarTop(w, i), s);
            }
        }
        if (t % 10 == 0) {
            w.spawnParticle(Particle.ENCHANT, x + 0.5, y + 2.2, z + 0.5, 8, 0.7, 0.3, 0.7, 1.0);
        }
        RitualBattle.State state = r.fight.tick();
        if (state == RitualBattle.State.WON) {
            r.fight.end();
            r.fight = null;
            r.phase = Phase.FINALE;
            r.phaseTick = 0;
            if (r.star.isValid()) {
                r.star.setGlowColorOverride(ClaimManager.GOLD);
            }
            Title title = Title.title(Text.mm("<#ffd27f>✦ Les gardiens sont vaincus ✦"), Text.mm("<gray>L'autel reconnaît votre offrande"),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(2), Duration.ofMillis(500)));
            for (Player m : w.getPlayers()) {
                if (m.getLocation().distanceSquared(s) < 48 * 48) {
                    m.showTitle(title);
                }
            }
        } else if (state == RitualBattle.State.LOST) {
            fail(r, r.fight.failure());
        }
    }

    /** Le pacte est scellé : foudre, totems. */
    private void finale(Performance r, World w) {
        int t = r.phaseTick;
        Location s = top(w);
        spin(r, s, t, 15);
        orbit(w, s, t);
        if (t % 3 == 0) {
            for (int i = 0; i < AltarStructure.PILLARS.length; i++) {
                beam(w, pillarTop(w, i), s);
            }
        }
        if (t == 20) {
            w.playSound(s, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 1.5f, 0.7f);
            w.playSound(s, Sound.BLOCK_CONDUIT_ACTIVATE, 1.5f, 1.0f);
            w.spawnParticle(Particle.REVERSE_PORTAL, s, 80, 0.6, 0.6, 0.6, 0.05);
        }
        if (t >= FINALE) {
            if (lightning()) {
                w.strikeLightningEffect(new Location(w, x + 0.5, y + 2, z + 0.5));
            }
            w.spawnParticle(Particle.TOTEM_OF_UNDYING, s, 140, 0.4, 0.6, 0.4, 0.5);
            w.spawnParticle(Particle.END_ROD, s, 40, 0.3, 0.3, 0.3, 0.15);
            w.playSound(s, Sound.ENTITY_PLAYER_LEVELUP, 1.2f, 0.6f);
            complete(r, true);
        }
    }

    private Location top(World w) {
        return new Location(w, x + 0.5, y + 4.5, z + 0.5);
    }

    private static void spin(Performance r, Location s, int t, int speed) {
        if (t % 2 == 0 && r.star.isValid()) {
            s.setYaw((t * speed) % 360);
            r.star.teleport(s);
        }
    }

    private void orbit(World w, Location s, int t) {
        if (t % 2 == 0) {
            for (int i = 0; i < 2; i++) {
                double a = t * 0.22 + i * Math.PI;
                w.spawnParticle(Particle.END_ROD, s.getX() + Math.cos(a) * 0.9, s.getY() - 0.2, s.getZ() + Math.sin(a) * 0.9, 1, 0, 0, 0, 0);
            }
        }
        if (t % 4 == 0) {
            w.spawnParticle(Particle.ENCHANT, x + 0.5, y + 2.2, z + 0.5, 14, 0.7, 0.3, 0.7, 1.0);
        }
    }

    Location pillarTop(World w, int i) {
        int[] p = AltarStructure.PILLARS[i];
        return new Location(w, x + p[0] + 0.5, y + AltarStructure.BULB_HEIGHT + 0.5, z + p[1] + 0.5);
    }

    void awaken(World w, int i) {
        Location top = pillarTop(w, i);
        setBulb(w, i, true);
        w.spawnParticle(Particle.SOUL_FIRE_FLAME, top.clone().add(0, -2, 0), 24, 0.15, 1.3, 0.15, 0.01);
        w.spawnParticle(Particle.WAX_OFF, top, 12, 0.3, 0.3, 0.3, 0.5);
        w.playSound(top, Sound.BLOCK_END_PORTAL_FRAME_FILL, 1.4f, 0.7f + i * 0.15f);
        w.playSound(top, Sound.BLOCK_COPPER_BULB_TURN_ON, 1f, 1f);
    }

    static void beam(World w, Location from, Location to) {
        Particle.DustOptions dust = new Particle.DustOptions(COPPER, 0.8f);
        Vector step = to.toVector().subtract(from.toVector()).multiply(1.0 / 12);
        Location at = from.clone();
        for (int i = 0; i <= 12; i++) {
            w.spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, dust);
            at.add(step);
        }
    }

    /** Les gardiens ont gagné : l'offrande vole en éclats, elle est perdue. */
    private void fail(Performance r, String why) {
        if (r.task != null) {
            r.task.cancel();
        }
        if (r.fight != null) {
            r.fight.end();
        }
        current = null;
        World w = Bukkit.getWorld(world);
        Location s = r.star.isValid() ? r.star.getLocation() : altarLocation();
        if (r.star.isValid()) {
            r.star.remove();
        }
        if (w != null && s != null) {
            w.spawnParticle(Particle.ITEM, s, 40, 0.2, 0.2, 0.2, 0.15, new ItemStack(r.offering.item()));
            w.spawnParticle(Particle.LARGE_SMOKE, s, 30, 0.4, 0.4, 0.4, 0.03);
            w.playSound(s, Sound.BLOCK_GLASS_BREAK, 1.5f, 0.5f);
            w.playSound(s, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 1.5f, 0.6f);
            w.playSound(s, Sound.BLOCK_BEACON_DEACTIVATE, 1.5f, 0.6f);
        }
        setBulbs(false);
        ClaimManager claims = plugin.claims();
        String reason = why == null ? "les gardiens l'ont emporté." : why;
        plugin.getLogger().info("Rituel échoué (" + r.name + " pour " + claims.ownerName(r.owner) + ", " + stageLabel(r.offering) + ") : " + reason
                + " Offrande perdue : " + r.offering.amount() + " × " + r.offering.item().name() + ".");
        String text = "<prefix><#ff5e5e>✖ Le rituel a échoué</#ff5e5e> <gray>: " + Text.escape(reason) + " L'offrande (<white>"
                + Text.escape(r.offering.label()) + "</white>) est perdue.";
        Title title = Title.title(Text.mm("<#ff5e5e>✖ Le rituel a échoué"), Text.mm("<gray>L'offrande est perdue"),
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofSeconds(1)));
        for (UUID u : claims.members(r.owner)) {
            Player m = Bukkit.getPlayer(u);
            if (m != null) {
                Text.send(m, text);
                if (s != null && m.getWorld() == s.getWorld() && m.getLocation().distanceSquared(s) < 64 * 64) {
                    m.showTitle(title);
                }
            }
        }
    }

    /** Interrompu sans faute des joueurs (arrêt du serveur, monde introuvable) : l'offrande est rendue. */
    private void abort(Performance r, String why) {
        if (r.task != null) {
            r.task.cancel();
        }
        if (r.fight != null) {
            r.fight.end();
        }
        if (r.star.isValid()) {
            r.star.remove();
        }
        current = null;
        setBulbs(false);
        plugin.claims().returnItems(r.thrower, r.offering.item(), r.offering.amount());
        plugin.getLogger().info("Rituel interrompu (" + why + ") : " + r.offering.amount() + " × " + r.offering.item().name() + " rendu(s) à " + r.name + ".");
        Player p = Bukkit.getPlayer(r.thrower);
        if (p != null) {
            Text.send(p, "<prefix><gray>✦ Le rituel a été interrompu (" + Text.escape(why) + ") : ton offrande t'est rendue.");
        }
    }

    /** Fin du rituel : crédits, pacte, palier suivant, compas, annonces. {@code effects} = faux à l'arrêt du serveur. */
    private void complete(Performance r, boolean effects) {
        if (r.task != null) {
            r.task.cancel();
        }
        if (r.fight != null) {
            r.fight.end();
        }
        if (r.star.isValid()) {
            r.star.remove();
        }
        current = null;
        ClaimManager claims = plugin.claims();
        RitualTiers.Offering o = r.offering;
        int credits = o.credits();
        claims.addPact(r.owner, new ClaimManager.Pact(r.thrower, r.name, o.item().name(), o.amount(), credits, System.currentTimeMillis()));
        claims.advanceStage(r.owner);
        RitualTiers.Offering next = offering(r.owner);
        plugin.getLogger().info("Rituel accompli (" + stageLabel(o) + ") par " + r.name + " pour " + claims.ownerName(r.owner) + " : " + o.amount()
                + " × " + o.item().name() + " = " + credits + " crédit(s).");
        String tag = claims.ownerTag(r.owner);
        boolean personal = ClaimManager.isPersonal(r.owner);
        String head = o.star() ? "✦ Le pacte est scellé ✦" : "✦ Palier " + o.stage() + " franchi ✦";
        String gain = "<white>" + credits + "</white> crédit" + (credits > 1 ? "s" : "") + " de territoire";
        Player p = Bukkit.getPlayer(r.thrower);
        if (p == null) {
            owedCompass.add(r.thrower);
            save();
        } else {
            if (!compass.has(p)) {
                give(p, compass.create(p));
            }
            p.showTitle(Title.title(Text.mm("<#ffd27f>" + head), Text.mm("<gray>+" + gain + (personal ? "" : " pour " + tag)),
                    Title.Times.times(Duration.ofMillis(400), Duration.ofSeconds(4), Duration.ofSeconds(1))));
            Text.send(p, "<prefix><#ffd27f>" + (o.star() ? "✦ Le pacte est scellé." : "✦ Palier " + o.stage() + " franchi.")
                    + "</#ffd27f> <gray>Les quatre piliers t'ont reconnu, <white>" + Text.escape(r.name) + "</white>. "
                    + (personal ? "Tu reçois" : tag + " <gray>reçoit") + " " + gain + ".");
            Text.send(p, "<prefix><gray>Le <#ffd27f>Compas du Géomètre</#ffd27f> est lié à toi : <white>clic droit</white> pour ajouter le chunk où tu es, "
                    + "<white>accroupi + clic droit</white> pour envoyer ta demande aux admins. Suivi : <white>/claim");
            Text.send(p, "<prefix><dark_gray>Prochaine offrande à l'autel : <gray>" + Text.escape(next.label()) + " <dark_gray>(" + stageLabel(next)
                    + ", +" + next.credits() + " crédit" + (next.credits() > 1 ? "s" : "") + ")");
        }
        if (effects) {
            Location c = altarLocation();
            String what = o.star() ? "une étoile" : Text.escape(o.label());
            for (UUID u : claims.members(r.owner)) {
                Player m = Bukkit.getPlayer(u);
                if (m != null && m != p && c != null && m.getWorld() == c.getWorld() && m.getLocation().distanceSquared(c) < 48 * 48) {
                    m.showTitle(Title.title(Text.mm("<#ffd27f>" + head), Text.mm("<gray>" + Text.escape(r.name) + " a offert " + what + " à l'autel"),
                            Title.Times.times(Duration.ofMillis(400), Duration.ofSeconds(3), Duration.ofSeconds(1))));
                }
            }
            if (announce()) {
                String done = o.star() ? "a accompli le rituel de l'Étoile" : "a franchi le palier " + o.stage() + " du rituel";
                for (Player other : Text.audience()) {
                    Text.send(other, "<prefix><#ffd27f>✦</#ffd27f> <white>" + Text.escape(r.name) + "</white> <gray>" + done
                            + (personal ? "" : " pour " + tag) + "<gray> !");
                }
            }
            for (Player admin : Bukkit.getOnlinePlayers()) {
                if (admin.hasPermission(Perms.ADMIN) && !announce()) {
                    Text.send(admin, "<prefix><dark_gray>Rituel accompli par " + Text.escape(r.name) + " (" + stageLabel(o) + ", " + credits + " crédit(s)).");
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
