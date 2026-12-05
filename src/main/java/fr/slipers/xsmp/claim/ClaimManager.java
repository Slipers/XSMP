package fr.slipers.xsmp.claim;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Application;
import fr.slipers.xsmp.apply.Faction;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Animals;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Villager;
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
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Claims de faction, par chunk (16×16, toute la hauteur). Un membre demande un chunk, un admin valide.
 * Le tout premier chunk d'une faction (sa fondation) coûte un objet rare (Étoile du Nether par défaut), les suivants
 * des crédits donnés par les admins. L'objet et les crédits sont mis de côté pendant la demande et rendus si elle est
 * refusée. La faction Wilderness (joueurs solo) ne peut pas claim. Dans un claim, seuls les membres de la faction (et
 * les admins) peuvent construire, ouvrir les coffres, toucher aux animaux...
 */
public final class ClaimManager implements Listener {

    /** Une demande de claim en attente de validation. */
    public record Request(String id, String faction, UUID by, String byName, String world, int x, int z, long at,
                          int itemAmount, String item, int credits) {
        public boolean founding() {
            return itemAmount > 0;
        }

        public String place() {
            return world + " " + (x * 16 + 8) + ", " + (z * 16 + 8);
        }
    }

    /** Ce que demande le prochain claim d'une faction. */
    public record Cost(boolean founding, Material item, int amount, int credits) {
    }

    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final XSMPPlugin plugin;
    private final File file;
    private final SecureRandom random = new SecureRandom();

    /** monde → chunk → id de la faction. */
    private final Map<String, Map<Long, String>> claims = new ConcurrentHashMap<>();
    private final Map<String, Integer> credits = new ConcurrentHashMap<>();
    private final Map<String, Boolean> founded = new ConcurrentHashMap<>();
    private final Map<String, Request> requests = new LinkedHashMap<>();
    /** Objets à rendre à des joueurs hors ligne (demande refusée pendant leur absence). */
    private final Map<UUID, Map<String, Integer>> refunds = new HashMap<>();
    private final Map<UUID, String> lastArea = new HashMap<>();
    private final Map<UUID, Long> lastWarn = new HashMap<>();
    private final Map<UUID, BukkitTask> borders = new HashMap<>();

    public ClaimManager(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "claims.yml");
    }

    // ───────────────────────────── Réglages ─────────────────────────────

    private FileConfiguration cfg() {
        return plugin.getConfig();
    }

    public boolean enabled() {
        return cfg().getBoolean("claims.enabled", true);
    }

    /** L'objet rare de la fondation (Étoile du Nether par défaut). */
    public Material foundingItem() {
        Material m = Material.matchMaterial(cfg().getString("claims.first-item", "NETHER_STAR"));
        return m == null || !m.isItem() || m.isAir() ? Material.NETHER_STAR : m;
    }

    public int foundingAmount() {
        return Math.max(1, Math.min(64, cfg().getInt("claims.first-item-amount", 1)));
    }

    public int chunkCost() {
        return Math.max(0, cfg().getInt("claims.chunk-cost", 1));
    }

    /** Chunks max par faction (0 = illimité). */
    public int maxChunks() {
        return Math.max(0, cfg().getInt("claims.max-chunks", 64));
    }

    public int maxPending() {
        return Math.max(1, cfg().getInt("claims.max-pending", 3));
    }

    public boolean adjacent() {
        return cfg().getBoolean("claims.adjacent", true);
    }

    public boolean protects(String what) {
        return cfg().getBoolean("claims.protect." + what, true);
    }

    private boolean worldAllowed(World w) {
        if (w == null || w.getName().equalsIgnoreCase(plugin.applications().worldName())) {
            return false;
        }
        List<String> list = cfg().getStringList("claims.worlds");
        return list.isEmpty() || list.stream().anyMatch(n -> n.equalsIgnoreCase(w.getName()));
    }

    /** Nom lisible d'un objet (« Étoile du Nether »...). */
    public static String itemName(Material m) {
        return switch (m) {
            case NETHER_STAR -> "Étoile du Nether";
            case HEART_OF_THE_SEA -> "Cœur de la mer";
            case NETHERITE_INGOT -> "Lingot de netherite";
            case TOTEM_OF_UNDYING -> "Totem d'immortalité";
            case DRAGON_EGG -> "Œuf de dragon";
            case ELYTRA -> "Élytres";
            case BEACON -> "Balise";
            default -> {
                String s = m.name().toLowerCase(Locale.ROOT).replace('_', ' ');
                yield Character.toUpperCase(s.charAt(0)) + s.substring(1);
            }
        };
    }

    // ───────────────────────────── Fichier ─────────────────────────────

    public void load() {
        claims.clear();
        credits.clear();
        founded.clear();
        requests.clear();
        refunds.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection fs = y.getConfigurationSection("factions");
        if (fs != null) {
            for (String id : fs.getKeys(false)) {
                credits.put(id, Math.max(0, fs.getInt(id + ".credits")));
                if (fs.getBoolean(id + ".founded")) {
                    founded.put(id, true);
                }
                for (String c : fs.getStringList(id + ".chunks")) {
                    String[] p = c.split(";");
                    if (p.length == 3) {
                        try {
                            claims.computeIfAbsent(p[0], k -> new ConcurrentHashMap<>()).put(key(Integer.parseInt(p[1]), Integer.parseInt(p[2])), id);
                        } catch (NumberFormatException ignored) {
                            // ligne invalide
                        }
                    }
                }
            }
        }
        ConfigurationSection rs = y.getConfigurationSection("requests");
        if (rs != null) {
            for (String id : rs.getKeys(false)) {
                ConfigurationSection s = rs.getConfigurationSection(id);
                if (s == null) {
                    continue;
                }
                try {
                    requests.put(id, new Request(id, s.getString("faction"), UUID.fromString(s.getString("by", "")), s.getString("by-name", "?"),
                            s.getString("world"), s.getInt("x"), s.getInt("z"), s.getLong("at"), s.getInt("item-amount"),
                            s.getString("item", "NETHER_STAR"), s.getInt("credits")));
                } catch (IllegalArgumentException ignored) {
                    // demande invalide
                }
            }
        }
        ConfigurationSection back = y.getConfigurationSection("refunds");
        if (back != null) {
            for (String id : back.getKeys(false)) {
                try {
                    Map<String, Integer> items = new HashMap<>();
                    ConfigurationSection s = back.getConfigurationSection(id);
                    if (s != null) {
                        for (String m : s.getKeys(false)) {
                            items.put(m, s.getInt(m));
                        }
                    }
                    refunds.put(UUID.fromString(id), items);
                } catch (IllegalArgumentException ignored) {
                    // ligne invalide
                }
            }
        }
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Claims de faction XSMP (géré en jeu : /xsmp -> Candidatures & factions -> Claims)."));
        Map<String, List<String>> chunks = new LinkedHashMap<>();
        for (Map.Entry<String, Map<Long, String>> w : claims.entrySet()) {
            for (Map.Entry<Long, String> c : w.getValue().entrySet()) {
                chunks.computeIfAbsent(c.getValue(), k -> new ArrayList<>()).add(w.getKey() + ";" + chunkX(c.getKey()) + ";" + chunkZ(c.getKey()));
            }
        }
        java.util.Set<String> ids = new java.util.LinkedHashSet<>(credits.keySet());
        ids.addAll(founded.keySet());
        ids.addAll(chunks.keySet());
        for (String id : ids) {
            y.set("factions." + id + ".credits", credits.getOrDefault(id, 0));
            y.set("factions." + id + ".founded", founded.getOrDefault(id, false));
            y.set("factions." + id + ".chunks", chunks.getOrDefault(id, List.of()));
        }
        for (Request r : requests.values()) {
            String p = "requests." + r.id() + ".";
            y.set(p + "faction", r.faction());
            y.set(p + "by", r.by().toString());
            y.set(p + "by-name", r.byName());
            y.set(p + "world", r.world());
            y.set(p + "x", r.x());
            y.set(p + "z", r.z());
            y.set(p + "at", r.at());
            y.set(p + "item", r.item());
            y.set(p + "item-amount", r.itemAmount());
            y.set(p + "credits", r.credits());
        }
        for (Map.Entry<UUID, Map<String, Integer>> e : refunds.entrySet()) {
            for (Map.Entry<String, Integer> i : e.getValue().entrySet()) {
                y.set("refunds." + e.getKey() + "." + i.getKey(), i.getValue());
            }
        }
        try {
            y.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Claims : impossible d'enregistrer claims.yml (" + e.getMessage() + ")");
        }
    }

    // ───────────────────────────── Chunks ─────────────────────────────

    static long key(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xffffffffL);
    }

    static int chunkX(long key) {
        return (int) (key >> 32);
    }

    static int chunkZ(long key) {
        return (int) key;
    }

    /** Id de la faction propriétaire du chunk (null = zone libre). */
    public String ownerId(String world, int cx, int cz) {
        Map<Long, String> w = claims.get(world);
        return w == null ? null : w.get(key(cx, cz));
    }

    public Faction owner(Location l) {
        return l == null || l.getWorld() == null ? null : owner(l.getWorld().getName(), l.getBlockX() >> 4, l.getBlockZ() >> 4);
    }

    public Faction owner(String world, int cx, int cz) {
        String id = ownerId(world, cx, cz);
        return id == null ? null : plugin.applications().faction(id);
    }

    private String ownerId(Block b) {
        return ownerId(b.getWorld().getName(), b.getX() >> 4, b.getZ() >> 4);
    }

    /** Chunks d'une faction : [monde, x, z]. */
    public List<Object[]> chunksOf(String faction) {
        List<Object[]> list = new ArrayList<>();
        for (Map.Entry<String, Map<Long, String>> w : claims.entrySet()) {
            for (Map.Entry<Long, String> c : w.getValue().entrySet()) {
                if (c.getValue().equals(faction)) {
                    list.add(new Object[]{w.getKey(), chunkX(c.getKey()), chunkZ(c.getKey())});
                }
            }
        }
        list.sort(Comparator.comparing((Object[] o) -> (String) o[0]).thenComparingInt(o -> (int) o[1]).thenComparingInt(o -> (int) o[2]));
        return list;
    }

    public int size(String faction) {
        int n = 0;
        for (Map<Long, String> w : claims.values()) {
            for (String id : w.values()) {
                if (id.equals(faction)) {
                    n++;
                }
            }
        }
        return n;
    }

    public int totalChunks() {
        int n = 0;
        for (Map<Long, String> w : claims.values()) {
            n += w.size();
        }
        return n;
    }

    /** Claim direct (admin, ou demande acceptée). */
    public void claim(String world, int cx, int cz, String faction) {
        claims.computeIfAbsent(world, k -> new ConcurrentHashMap<>()).put(key(cx, cz), faction);
        founded.putIfAbsent(faction, true);
        save();
    }

    public boolean unclaim(String world, int cx, int cz) {
        Map<Long, String> w = claims.get(world);
        boolean removed = w != null && w.remove(key(cx, cz)) != null;
        if (removed) {
            save();
        }
        return removed;
    }

    public int unclaimAll(String faction) {
        int n = 0;
        for (Map<Long, String> w : claims.values()) {
            int before = w.size();
            w.values().removeIf(faction::equals);
            n += before - w.size();
        }
        save();
        return n;
    }

    // ───────────────────────────── Crédits & fondation ─────────────────────────────

    public int credits(String faction) {
        return credits.getOrDefault(faction, 0);
    }

    public void setCredits(String faction, int value) {
        credits.put(faction, Math.max(0, Math.min(1_000_000, value)));
        save();
    }

    public boolean founded(String faction) {
        return founded.getOrDefault(faction, false);
    }

    public void setFounded(String faction, boolean value) {
        founded.put(faction, value);
        save();
    }

    /** Coût du prochain chunk d'une faction. */
    public Cost nextCost(String faction) {
        boolean founding = !founded(faction) && size(faction) == 0;
        return founding ? new Cost(true, foundingItem(), foundingAmount(), 0) : new Cost(false, null, 0, chunkCost());
    }

    /** Une faction supprimée : ses claims, crédits et demandes disparaissent (objets et crédits rendus). */
    public void factionDeleted(String faction) {
        for (Request r : List.copyOf(requests.values())) {
            if (r.faction().equals(faction)) {
                refund(r);
                requests.remove(r.id());
            }
        }
        for (Map<Long, String> w : claims.values()) {
            w.values().removeIf(faction::equals);
        }
        credits.remove(faction);
        founded.remove(faction);
        save();
    }

    // ───────────────────────────── Demandes ─────────────────────────────

    public List<Request> requests() {
        return List.copyOf(requests.values());
    }

    public Request request(String id) {
        return id == null ? null : requests.get(id.toUpperCase(Locale.ROOT));
    }

    public List<Request> requestsOf(String faction) {
        return requests.values().stream().filter(r -> r.faction().equals(faction)).toList();
    }

    private Request requestAt(String world, int cx, int cz) {
        for (Request r : requests.values()) {
            if (r.world().equals(world) && r.x() == cx && r.z() == cz) {
                return r;
            }
        }
        return null;
    }

    /** La faction du joueur qui peut claim (null si aucune ou Wilderness). */
    public Faction claimingFaction(Player p) {
        Application app = plugin.applications().application(p.getUniqueId());
        if (app == null || app.status() != Application.Status.ACCEPTED) {
            return null;
        }
        Faction f = plugin.applications().factionOf(p.getUniqueId());
        return f == null || f.isWilderness() ? null : f;
    }

    /** Pourquoi le joueur ne peut pas demander le chunk où il est (null = il peut). */
    public String check(Player p) {
        if (!enabled()) {
            return "Les claims sont désactivés sur ce serveur.";
        }
        Faction mine = plugin.applications().factionOf(p.getUniqueId());
        if (mine != null && mine.isWilderness()) {
            return "Les joueurs solo (Wilderness) ne peuvent pas claim.";
        }
        Faction f = claimingFaction(p);
        if (f == null) {
            return "Il faut faire partie d'une faction pour claim.";
        }
        World w = p.getWorld();
        if (!worldAllowed(w)) {
            return "On ne peut pas claim dans ce monde.";
        }
        int cx = p.getLocation().getBlockX() >> 4;
        int cz = p.getLocation().getBlockZ() >> 4;
        Faction owner = owner(w.getName(), cx, cz);
        if (owner != null) {
            return owner.id().equals(f.id()) ? "Ce chunk est déjà à ta faction." : "Ce chunk appartient déjà à " + Text.plain(Text.mm(owner.tag())) + ".";
        }
        if (requestAt(w.getName(), cx, cz) != null) {
            return "Une demande est déjà en cours pour ce chunk.";
        }
        List<Request> mineReq = requestsOf(f.id());
        if (mineReq.size() >= maxPending()) {
            return "Ta faction a déjà " + mineReq.size() + " demande(s) en attente : attends la réponse des admins.";
        }
        if (mineReq.stream().anyMatch(Request::founding)) {
            return "La fondation de ton territoire attend encore la validation d'un admin.";
        }
        int max = maxChunks();
        if (max > 0 && size(f.id()) + mineReq.size() >= max) {
            return "Ta faction a atteint la limite de " + max + " chunks.";
        }
        Cost cost = nextCost(f.id());
        if (!cost.founding() && adjacent() && size(f.id()) > 0 && !touches(w.getName(), cx, cz, f.id())) {
            return "Ce chunk doit toucher le territoire de ta faction (ou une de ses demandes).";
        }
        if (cost.founding()) {
            if (!p.getInventory().containsAtLeast(new ItemStack(cost.item()), cost.amount())) {
                return "La fondation du territoire demande " + cost.amount() + " × " + itemName(cost.item()) + " dans ton inventaire.";
            }
        } else if (credits(f.id()) < cost.credits()) {
            return "Il faut " + cost.credits() + " crédit(s) de claim, ta faction en a " + credits(f.id()) + ". Les crédits sont donnés par les admins.";
        }
        return null;
    }

    private boolean touches(String world, int cx, int cz, String faction) {
        int[][] around = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : around) {
            if (faction.equals(ownerId(world, cx + d[0], cz + d[1]))) {
                return true;
            }
            Request r = requestAt(world, cx + d[0], cz + d[1]);
            if (r != null && r.faction().equals(faction)) {
                return true;
            }
        }
        return false;
    }

    /** Fait la demande pour le chunk où est le joueur ; rend l'erreur, ou null si la demande est envoyée. */
    public String submit(Player p) {
        String error = check(p);
        if (error != null) {
            return error;
        }
        Faction f = claimingFaction(p);
        Cost cost = nextCost(f.id());
        if (cost.founding()) {
            ItemStack item = new ItemStack(cost.item(), cost.amount());
            if (!p.getInventory().removeItem(item).isEmpty()) {
                return "Impossible de prendre " + itemName(cost.item()) + " dans ton inventaire.";
            }
        } else {
            credits.put(f.id(), credits(f.id()) - cost.credits());
        }
        String id;
        do {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
            }
            id = sb.toString();
        } while (requests.containsKey(id));
        Location l = p.getLocation();
        Request r = new Request(id, f.id(), p.getUniqueId(), p.getName(), l.getWorld().getName(), l.getBlockX() >> 4, l.getBlockZ() >> 4,
                System.currentTimeMillis(), cost.founding() ? cost.amount() : 0, cost.founding() ? cost.item().name() : "", cost.credits());
        requests.put(id, r);
        save();
        plugin.getLogger().info("Demande de claim " + id + " de " + p.getName() + " (" + f.name() + ") : " + r.place());
        notifyAdmins(r, f);
        return null;
    }

    private void notifyAdmins(Request r, Faction f) {
        for (Player admin : Bukkit.getOnlinePlayers()) {
            if (!admin.hasPermission(Perms.ADMIN)) {
                continue;
            }
            Text.send(admin, "<prefix><#7bed9f>⚑ Demande de claim</#7bed9f> " + f.tag() + " <gray>par <white>" + Text.escape(r.byName())
                    + "</white> <dark_gray>(" + Text.escape(r.place()) + ")</dark_gray> <click:run_command:'/xsmp claims voir " + r.id() + "'>"
                    + "<hover:show_text:'<gray>Ouvrir la demande'><#7bed9f><bold>[Voir]</bold></hover></click>");
            admin.playSound(admin.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.7f);
        }
    }

    /** Accepte une demande : le chunk est à la faction. Rend une erreur ou null. */
    public String accept(Request r, String by) {
        if (requests.remove(r.id()) == null) {
            return "Cette demande n'existe plus.";
        }
        Faction f = plugin.applications().faction(r.faction());
        Faction owner = owner(r.world(), r.x(), r.z());
        if (f == null || owner != null) {
            refund(r);
            save();
            return f == null ? "La faction n'existe plus : demande annulée (remboursée)." : "Ce chunk a été pris entre-temps : demande annulée (remboursée).";
        }
        if (r.founding()) {
            founded.put(f.id(), true);
        }
        claim(r.world(), r.x(), r.z(), f.id());
        plugin.getLogger().info("Claim " + r.id() + " accepté par " + by + " : " + f.name() + " " + r.place());
        tellFaction(f, "<prefix><#7bed9f>⚑ Nouveau chunk pour " + f.tag() + "<#7bed9f> !</#7bed9f> <gray>" + Text.escape(r.place())
                + " <dark_gray>(validé par " + Text.escape(by) + ")");
        return null;
    }

    /** Refuse (ou annule) une demande : l'objet et les crédits sont rendus. */
    public void refuse(Request r, String by, String reason) {
        if (requests.remove(r.id()) == null) {
            return;
        }
        refund(r);
        save();
        Player p = Bukkit.getPlayer(r.by());
        if (p != null && by != null) {
            Text.send(p, "<prefix><red>Ta demande de claim <white>" + Text.escape(r.place()) + "</white> a été refusée"
                    + (reason == null || reason.isBlank() ? "." : " : <white>" + Text.escape(reason)) + " <gray>(" + (r.founding()
                    ? r.itemAmount() + " × " + itemName(material(r.item())) + " rendu" : r.credits() + " crédit(s) rendu(s)") + ")");
        }
    }

    private static Material material(String name) {
        Material m = Material.matchMaterial(name == null ? "" : name);
        return m == null ? Material.NETHER_STAR : m;
    }

    private void refund(Request r) {
        if (r.founding()) {
            give(r.by(), material(r.item()), r.itemAmount());
        } else if (r.credits() > 0 && plugin.applications().faction(r.faction()) != null) {
            credits.put(r.faction(), credits(r.faction()) + r.credits());
        }
    }

    private void give(UUID id, Material m, int amount) {
        Player p = Bukkit.getPlayer(id);
        if (p == null) {
            refunds.computeIfAbsent(id, k -> new HashMap<>()).merge(m.name(), amount, Integer::sum);
            return;
        }
        for (ItemStack rest : p.getInventory().addItem(new ItemStack(m, amount)).values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), rest);
        }
    }

    private void tellFaction(Faction f, String mm) {
        for (Application a : plugin.applications().members(f)) {
            Player m = Bukkit.getPlayer(a.uuid());
            if (m != null) {
                Text.send(m, mm);
                m.playSound(m.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.4f);
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        Map<String, Integer> owed = refunds.remove(p.getUniqueId());
        if (owed != null) {
            for (Map.Entry<String, Integer> e : owed.entrySet()) {
                give(p.getUniqueId(), material(e.getKey()), e.getValue());
                Text.send(p, "<prefix><gray>Demande de claim refusée pendant ton absence : <white>" + e.getValue() + " × "
                        + itemName(material(e.getKey())) + "</white> rendu.");
            }
            save();
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        lastArea.remove(id);
        lastWarn.remove(id);
        BukkitTask t = borders.remove(id);
        if (t != null) {
            t.cancel();
        }
    }

    // ───────────────────────────── Bordures ─────────────────────────────

    /** Montre les bords du chunk où est le joueur pendant 10 s (vert : sa faction, rouge : une autre, blanc : libre). */
    public void showBorders(Player p) {
        BukkitTask old = borders.remove(p.getUniqueId());
        if (old != null) {
            old.cancel();
        }
        Chunk c = p.getLocation().getChunk();
        Faction owner = owner(p.getLocation());
        Faction mine = plugin.applications().factionOf(p.getUniqueId());
        Color color = owner == null ? Color.WHITE : mine != null && owner.id().equals(mine.id()) ? Color.fromRGB(0x7bed9f) : Color.fromRGB(0xff5e62);
        Particle.DustOptions dust = new Particle.DustOptions(color, 1.4f);
        int bx = c.getX() * 16;
        int bz = c.getZ() * 16;
        World w = c.getWorld();
        int[] runs = {0};
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!p.isOnline() || runs[0]++ >= 20) {
                BukkitTask t = borders.remove(p.getUniqueId());
                if (t != null) {
                    t.cancel();
                }
                return;
            }
            double y = p.getLocation().getY() + 0.3;
            for (int i = 0; i <= 16; i++) {
                for (double dy = 0; dy <= 2; dy += 1) {
                    p.spawnParticle(Particle.DUST, new Location(w, bx + i, y + dy, bz), 1, 0, 0, 0, 0, dust);
                    p.spawnParticle(Particle.DUST, new Location(w, bx + i, y + dy, bz + 16), 1, 0, 0, 0, 0, dust);
                    p.spawnParticle(Particle.DUST, new Location(w, bx, y + dy, bz + i), 1, 0, 0, 0, 0, dust);
                    p.spawnParticle(Particle.DUST, new Location(w, bx + 16, y + dy, bz + i), 1, 0, 0, 0, 0, dust);
                }
            }
        }, 0L, 10L);
        borders.put(p.getUniqueId(), task);
    }

    // ───────────────────────────── Protection ─────────────────────────────

    /** Le joueur peut-il agir dans ce chunk ? (sa faction, une zone libre, ou admin) */
    public boolean canAct(Player p, Block b) {
        if (!enabled() || p.hasPermission(Perms.ADMIN)) {
            return true;
        }
        String owner = ownerId(b);
        if (owner == null) {
            return true;
        }
        Faction mine = plugin.applications().factionOf(p.getUniqueId());
        return mine != null && mine.id().equals(owner);
    }

    private void deny(Player p, Block b) {
        long now = System.currentTimeMillis();
        Long last = lastWarn.get(p.getUniqueId());
        if (last != null && now - last < 1500) {
            return;
        }
        lastWarn.put(p.getUniqueId(), now);
        Faction f = owner(b.getLocation());
        p.sendActionBar(Text.mm("<red>✖ Territoire de " + (f == null ? "une faction" : f.tag()) + " <red>: tu ne peux pas faire ça ici."));
    }

    private boolean blocked(Player p, Block b, String what) {
        if (b == null || !protects(what) || canAct(p, b)) {
            return false;
        }
        deny(p, b);
        return true;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (blocked(event.getPlayer(), event.getBlock(), "build")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (blocked(event.getPlayer(), event.getBlock(), "build")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent event) {
        if (blocked(event.getPlayer(), event.getBlock(), "build")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        if (blocked(event.getPlayer(), event.getBlock(), "build")) {
            event.setCancelled(true);
        }
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        Block b = event.getClickedBlock();
        if (b == null) {
            return;
        }
        if (event.getAction() == Action.PHYSICAL) {
            // Plaques de pression, fil, terre labourée piétinée
            if (blocked(event.getPlayer(), b, "interact")) {
                event.setCancelled(true);
            }
            return;
        }
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Material m = b.getType();
        if (m == Material.ENDER_CHEST || m == Material.CRAFTING_TABLE) {
            return;
        }
        if (m.isInteractable() && blocked(event.getPlayer(), b, "interact")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Entity e = event.getRightClicked();
        if ((e instanceof Hanging || e instanceof Animals || e instanceof Villager) && blocked(event.getPlayer(), e.getLocation().getBlock(), "interact")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) {
        if (blocked(event.getPlayer(), event.getRightClicked().getLocation().getBlock(), "interact")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakByEntityEvent event) {
        Player p = player(event.getRemover());
        if (p != null && blocked(p, event.getEntity().getLocation().getBlock(), "build")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamageEntity(EntityDamageByEntityEvent event) {
        Entity target = event.getEntity();
        if (target instanceof Player || target instanceof Monster) {
            return;
        }
        if (!(target instanceof Animals || target instanceof Villager || target instanceof ArmorStand || target instanceof Hanging)) {
            return;
        }
        Player p = player(event.getDamager());
        if (p != null && blocked(p, target.getLocation().getBlock(), "animals")) {
            event.setCancelled(true);
        }
    }

    private static Player player(Entity e) {
        if (e instanceof Player p) {
            return p;
        }
        if (e instanceof Projectile pr && pr.getShooter() instanceof Player p) {
            return p;
        }
        return null;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        if (enabled() && protects("explosions")) {
            event.blockList().removeIf(b -> ownerId(b) != null);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        if (enabled() && protects("explosions")) {
            event.blockList().removeIf(b -> ownerId(b) != null);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (enabled() && protects("fire") && ownerId(event.getBlock()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent event) {
        if (!enabled() || ownerId(event.getBlock()) == null) {
            return;
        }
        if (event.getPlayer() != null) {
            if (blocked(event.getPlayer(), event.getBlock(), "build")) {
                event.setCancelled(true);
            }
        } else if (protects("fire") && (event.getCause() == BlockIgniteEvent.IgniteCause.SPREAD || event.getCause() == BlockIgniteEvent.IgniteCause.LAVA)) {
            event.setCancelled(true);
        }
    }

    /** L'eau et la lave ne coulent pas d'une zone vers le territoire d'une autre faction. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        if (!enabled() || !protects("build")) {
            return;
        }
        Block from = event.getBlock();
        Block to = event.getToBlock();
        if ((from.getX() >> 4) == (to.getX() >> 4) && (from.getZ() >> 4) == (to.getZ() >> 4)) {
            return;
        }
        String target = ownerId(to);
        if (target != null && !target.equals(ownerId(from))) {
            event.setCancelled(true);
        }
    }

    /** Un piston ne pousse ni ne tire de blocs dans le territoire d'une autre faction. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        if (!enabled() || !protects("build")) {
            return;
        }
        String source = ownerId(event.getBlock());
        List<Block> moved = new ArrayList<>(event.getBlocks());
        moved.add(event.getBlock());
        for (Block b : moved) {
            String target = ownerId(b.getRelative(event.getDirection()));
            if (target != null && !target.equals(source)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        if (!enabled() || !protects("build")) {
            return;
        }
        String source = ownerId(event.getBlock());
        for (Block b : event.getBlocks()) {
            String owner = ownerId(b);
            if (owner != null && !owner.equals(source)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    // ───────────────────────────── Entrée / sortie de territoire ─────────────────────────────

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if ((from.getBlockX() >> 4) == (to.getBlockX() >> 4) && (from.getBlockZ() >> 4) == (to.getBlockZ() >> 4)
                && from.getWorld() == to.getWorld()) {
            return;
        }
        if (!enabled() || plugin.applications().isWaiting(event.getPlayer())) {
            return;
        }
        Player p = event.getPlayer();
        String owner = ownerId(to.getWorld().getName(), to.getBlockX() >> 4, to.getBlockZ() >> 4);
        String area = owner == null ? "" : owner;
        String before = lastArea.put(p.getUniqueId(), area);
        if (before == null || before.equals(area)) {
            return;
        }
        Faction f = owner == null ? null : plugin.applications().faction(owner);
        p.sendActionBar(Text.mm(f == null ? "<gray>⚐ Zone libre" : "<white>⚑ Territoire de " + f.tag()));
    }
}
