package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Locations;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.Chest;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Coffres de mort : à la mort, le stuff du joueur est rangé dans un coffre protégé, avec un hologramme.
 * <ul>
 *     <li>Personne dans la zone (rayon en chunks) : le coffre est en sécurité, rien ne bouge.</li>
 *     <li>Quelqu'un dans la zone : compte à rebours (5 min) pour retrouver le coffre.</li>
 *     <li>Délai écoulé : un objet au hasard est perdu à chaque minute passée dans la zone sans l'avoir ouvert.</li>
 * </ul>
 * Seul le mort (et les admins) peut l'ouvrir ; ses objets reviennent à leur place dans l'inventaire.
 * Les coffres sont enregistrés dans deathchests.yml et survivent aux redémarrages et aux mises à jour à chaud.
 */
public final class DeathChests implements Listener {

    public static final String TAG = "xsmp_deathchest";
    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};
    private static final int[][] AROUND = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    /** Actions autorisées en cliquant dans le coffre : on peut prendre, jamais déposer. */
    private static final Set<InventoryAction> TAKE_ACTIONS = EnumSet.of(InventoryAction.NOTHING, InventoryAction.PICKUP_ALL,
            InventoryAction.PICKUP_SOME, InventoryAction.PICKUP_HALF, InventoryAction.PICKUP_ONE, InventoryAction.DROP_ALL_SLOT,
            InventoryAction.DROP_ONE_SLOT, InventoryAction.MOVE_TO_OTHER_INVENTORY, InventoryAction.CLONE_STACK,
            InventoryAction.COLLECT_TO_CURSOR, InventoryAction.PICKUP_FROM_BUNDLE, InventoryAction.PICKUP_ALL_INTO_BUNDLE,
            InventoryAction.PICKUP_SOME_INTO_BUNDLE, InventoryAction.DROP_ALL_CURSOR, InventoryAction.DROP_ONE_CURSOR);

    private final XSMPPlugin plugin;
    private final File file;
    private final Map<DeathChest.Pos, DeathChest> chests = new LinkedHashMap<>();
    private final Map<UUID, DeathChest> justDied = new HashMap<>();
    private final Random random = new Random();
    private BukkitTask task;
    private boolean dirty;
    private int saveIn;

    public DeathChests(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "deathchests.yml");
    }

    // ───────────────────────────── Réglages ─────────────────────────────

    private FileConfiguration cfg() {
        return plugin.getConfig();
    }

    public boolean enabled() {
        return cfg().getBoolean("death-chest.enabled", true);
    }

    public int radiusChunks() {
        return Math.max(1, Math.min(32, cfg().getInt("death-chest.radius-chunks", 10)));
    }

    public int graceMinutes() {
        return Math.max(1, Math.min(60, cfg().getInt("death-chest.grace-minutes", 5)));
    }

    public int lossIntervalMinutes() {
        return Math.max(1, Math.min(30, cfg().getInt("death-chest.loss-interval-minutes", 1)));
    }

    /** true : n'importe quel joueur dans la zone lance le compte à rebours ; false : seulement le mort. */
    public boolean anyoneTriggers() {
        return "anyone".equalsIgnoreCase(cfg().getString("death-chest.trigger", "owner"));
    }

    public boolean storeXp() {
        return cfg().getBoolean("death-chest.store-xp", true);
    }

    /** true : n'importe qui peut ouvrir (et se servir) ou casser le coffre ; false : seulement le mort (et les admins). */
    public boolean isPublic() {
        return cfg().getBoolean("death-chest.public", true);
    }

    private boolean showCoords() {
        return cfg().getBoolean("death-coords.enabled", true);
    }

    // ───────────────────────────── Cycle de vie ─────────────────────────────

    public void start() {
        load();
        removeStrayDisplays();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
        }
        for (DeathChest chest : chests.values()) {
            if (chest.view != null) {
                for (HumanEntity viewer : new ArrayList<>(chest.view.inventory.getViewers())) {
                    viewer.closeInventory();
                }
                syncView(chest);
            }
            if (chest.display != null) {
                chest.display.remove();
                chest.display = null;
            }
        }
        save();
    }

    public List<DeathChest> all() {
        return new ArrayList<>(chests.values());
    }

    public List<DeathChest> of(UUID owner) {
        return chests.values().stream().filter(c -> c.owner.equals(owner)).toList();
    }

    public DeathChest at(Block block) {
        return chests.isEmpty() ? null : chests.get(DeathChest.Pos.of(block));
    }

    private boolean isChest(Block block) {
        return at(block) != null;
    }

    // ───────────────────────────── Mort ─────────────────────────────

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        if (!enabled() || event.getKeepInventory()) {
            return;
        }
        Player player = event.getPlayer();
        List<ItemStack> drops = new ArrayList<>();
        for (ItemStack item : event.getDrops()) {
            if (item != null && !item.getType().isAir() && item.getAmount() > 0) {
                drops.add(item.clone());
            }
        }
        if (drops.isEmpty()) {
            return;
        }
        int xp = storeXp() && event.shouldDropExperience() ? Math.max(0, event.getDroppedExp()) : 0;
        DeathChest chest = createChest(player.getUniqueId(), player.getName(), player.getLocation(),
                player.getFacing().getOppositeFace(), drops, player.getInventory().getContents(), xp);
        if (chest == null) {
            plugin.getLogger().warning("Coffre de mort impossible pour " + player.getName() + " en " + Locations.coords(player.getLocation())
                    + " (pas de place) : le stuff tombe au sol.");
            return;
        }
        event.getDrops().clear();
        if (xp > 0) {
            event.setDroppedExp(0);
        }
        justDied.put(player.getUniqueId(), chest);
    }

    /**
     * Crée un coffre de mort près de {@code death} avec ces objets ({@code contents} : l'inventaire au moment de la
     * mort, pour remettre chaque objet à sa place). Renvoie null s'il n'y a pas de place.
     */
    public DeathChest createChest(UUID owner, String name, Location death, BlockFace facing, List<ItemStack> drops,
                                  ItemStack[] contents, int xp) {
        Block spot = findSpot(death);
        if (spot == null) {
            return null;
        }
        BlockFace face = facing == null || !List.of(SIDES).contains(facing) ? BlockFace.NORTH : facing;
        DeathChest chest = new DeathChest(owner, name, DeathChest.Pos.of(spot), face, System.currentTimeMillis(), graceMinutes() * 60);
        int[] slots = DeathChest.matchSlots(drops, contents == null ? new ItemStack[0] : contents,
                (inv, drop) -> inv.getAmount() == drop.getAmount() && inv.isSimilar(drop));
        for (int i = 0; i < drops.size(); i++) {
            chest.items.add(new DeathChest.Entry(drops.get(i), slots[i]));
        }
        chest.xp = xp;
        chests.put(chest.pos, chest);
        placeChest(spot, face);
        markDirty(true);
        plugin.getLogger().info("Coffre de mort de " + name + " en " + Locations.coords(spot.getLocation()) + " ("
                + Locations.dimension(spot.getWorld()) + ", " + drops.size() + " objet(s)).");
        return chest;
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        DeathChest chest = justDied.remove(event.getPlayer().getUniqueId());
        if (chest == null || !chests.containsKey(chest.pos)) {
            return;
        }
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            String where = "";
            World world = Bukkit.getWorld(chest.pos.world());
            if (showCoords() && world != null) {
                String coords = chest.pos.x() + " " + chest.pos.y() + " " + chest.pos.z();
                String dimColor = Locations.dimensionColor(world);
                where = " en <gold>" + coords + "</gold> <" + dimColor + ">(" + Locations.dimension(world) + ")</" + dimColor + "> "
                        + Locations.copyButton(coords);
            }
            Text.send(player, "<prefix><gold>☠ Ton stuff est rangé dans un coffre</gold> <gray>là où tu es mort" + where + "<gray>.");
            Text.send(player, "<dark_gray>  » <gray>Il est en sécurité tant que " + (anyoneTriggers() ? "personne n'est" : "tu n'es pas")
                    + " à moins de <white>" + radiusChunks() + " chunks</white>. Ensuite, tu as <white>" + graceMinutes()
                    + " min</white> pour l'ouvrir, puis il perd <red>1 objet toutes les " + plural(lossIntervalMinutes(), "minute") + "</red>.");
        }, 10L);
    }

    // ───────────────────────────── Chaque seconde ─────────────────────────────

    private void tick() {
        boolean frozen = Bukkit.getServerTickManager().isFrozen();
        int radius = radiusChunks();
        int interval = lossIntervalMinutes() * 60;
        boolean anyone = anyoneTriggers();
        Map<UUID, DeathChest> urgent = new HashMap<>();
        for (DeathChest chest : new ArrayList<>(chests.values())) {
            World world = Bukkit.getWorld(chest.pos.world());
            if (world == null) {
                continue;
            }
            Player owner = Bukkit.getPlayer(chest.owner);
            if (!chest.found && chest.view == null) {
                boolean occupied = !frozen && occupied(chest, world, radius, owner, anyone);
                DeathChest.Tick tick = chest.tick(occupied, interval);
                switch (tick) {
                    case STARTED -> {
                        markDirty(false);
                        if (owner != null) {
                            Text.send(owner, "<prefix><yellow>⌛ " + (anyone && !inZone(owner, chest, world, radius) ? "Quelqu'un est près de ton coffre de mort"
                                    : "Tu es près de ton coffre de mort") + " : tu as <white>" + Durations.formatLong(chest.graceLeft)
                                    + "</white> pour l'ouvrir, sinon il perdra un objet toutes les " + plural(lossIntervalMinutes(), "minute") + ".");
                            owner.playSound(owner.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.8f, 0.7f);
                        }
                    }
                    case RESUMED, PAUSED -> markDirty(false);
                    case LOSS -> loseItem(chest, world, owner);
                    default -> {
                    }
                }
                if (chest.running && owner != null && chests.containsKey(chest.pos) && owner.getWorld().equals(world)
                        && inZone(owner, chest, world, radius)) {
                    DeathChest best = urgent.get(owner.getUniqueId());
                    if (best == null || chest.secondsLeft() < best.secondsLeft()) {
                        urgent.put(owner.getUniqueId(), chest);
                    }
                }
            }
            if (chests.containsKey(chest.pos) && world.isChunkLoaded(chest.pos.chunkX(), chest.pos.chunkZ())) {
                ensureBlock(chest, world);
                updateDisplay(chest, world);
            } else if (chest.display != null && !chest.display.isValid()) {
                chest.display = null;
            }
        }
        urgent.forEach((uuid, chest) -> {
            Player owner = Bukkit.getPlayer(uuid);
            if (owner != null) {
                sendActionBar(owner, chest);
            }
        });
        if (dirty && --saveIn <= 0) {
            save();
        }
    }

    private boolean occupied(DeathChest chest, World world, int radius, Player owner, boolean anyone) {
        if (!anyone) {
            return owner != null && owner.getWorld().equals(world) && counts(owner) && inZone(owner, chest, world, radius);
        }
        for (Player p : world.getPlayers()) {
            if (counts(p) && inZone(p, chest, world, radius)) {
                return true;
            }
        }
        return false;
    }

    /** Joueur qui compte pour la zone : vivant, pas spectateur, pas en vanish. */
    private boolean counts(Player p) {
        return !p.isDead() && p.getGameMode() != GameMode.SPECTATOR && (plugin.vanish() == null || !plugin.vanish().isVanished(p));
    }

    private static boolean inZone(Player p, DeathChest chest, World world, int radius) {
        if (!p.getWorld().equals(world)) {
            return false;
        }
        Location l = p.getLocation();
        return Math.abs((l.getBlockX() >> 4) - chest.pos.chunkX()) <= radius && Math.abs((l.getBlockZ() >> 4) - chest.pos.chunkZ()) <= radius;
    }

    private void sendActionBar(Player owner, DeathChest chest) {
        String time = Durations.clock(chest.secondsLeft());
        String text = chest.graceLeft > 0
                ? (chest.graceLeft <= 60 ? "<red>" : "<yellow>") + "☠ Coffre de mort : ⌛ " + time + " pour l'ouvrir"
                : "<red>☠ Coffre de mort : un objet perdu dans " + time;
        if (showCoords()) {
            World world = owner.getWorld();
            Location target = chest.location(world).add(0.5, 0.5, 0.5);
            long far = Math.round(owner.getLocation().distance(target));
            text += " <dark_gray>• <gray>" + far + " bloc" + Text.s(far) + " <gold>" + Locations.arrow(owner, target);
        }
        owner.sendActionBar(Text.mm(text));
    }

    private void loseItem(DeathChest chest, World world, Player owner) {
        markDirty(true);
        if (chest.items.isEmpty()) {
            return;
        }
        DeathChest.Entry entry = chest.items.remove(random.nextInt(chest.items.size()));
        String name = describe(entry.item);
        chest.recordLoss(name);
        plugin.getLogger().info("Coffre de mort de " + chest.ownerName + " : objet perdu (" + entry.item.getType().getKey().getKey() + " x" + entry.item.getAmount() + "), "
                + chest.items.size() + " restant(s).");
        if (world.isChunkLoaded(chest.pos.chunkX(), chest.pos.chunkZ())) {
            world.playSound(chest.location(world).add(0.5, 0.5, 0.5), Sound.ENTITY_ITEM_BREAK, 1f, 0.7f);
        }
        if (chest.items.isEmpty()) {
            remove(chest, false);
            if (owner != null) {
                Text.send(owner, "<prefix><red>✖ Ton coffre de mort a perdu son dernier objet (" + name + "<red>) : tout ton stuff est perdu.");
            }
            return;
        }
        if (owner != null) {
            Text.send(owner, "<prefix><red>✖ Ton coffre de mort a perdu :</red> <white>" + name + "</white> <dark_gray>("
                    + plural(chest.lost, "objet") + " perdu" + (chest.lost > 1 ? "s" : "") + ", " + plural(chest.items.size(), "objet")
                    + " restant" + (chest.items.size() > 1 ? "s" : "") + ")");
            owner.playSound(owner.getLocation(), Sound.ENTITY_ITEM_BREAK, 0.8f, 0.7f);
        }
    }

    /** "Pain x12" en MiniMessage (le nom de l'objet est traduit par le jeu). */
    static String describe(ItemStack item) {
        String name = MM.serialize(item.effectiveName());
        return item.getAmount() > 1 ? name + " x" + item.getAmount() : name;
    }

    private static String plural(int n, String word) {
        return n + " " + word + (n > 1 ? "s" : "");
    }

    // ───────────────────────────── Bloc et hologramme ─────────────────────────────

    /** Un endroit libre pour le coffre : là où le joueur est mort, sinon juste à côté ou au-dessus. */
    private Block findSpot(Location death) {
        World world = death.getWorld();
        if (world == null) {
            return null;
        }
        int min = world.getMinHeight();
        int max = world.getMaxHeight() - 1;
        int x = death.getBlockX();
        int z = death.getBlockZ();
        int y = death.getBlockY();
        if (y < min) {
            // mort dans le vide : sur le bloc le plus haut de la colonne, sinon au point d'apparition du monde
            int top = world.getHighestBlockYAt(x, z);
            if (top < min || world.getBlockAt(x, top, z).getType().isAir()) {
                Location spawn = world.getSpawnLocation();
                x = spawn.getBlockX();
                z = spawn.getBlockZ();
                top = world.getHighestBlockYAt(x, z);
            }
            y = top + 1;
        }
        y = Math.max(min, Math.min(max, y));
        Block base = world.getBlockAt(x, y, z);
        for (boolean allowLiquid : new boolean[]{false, true}) {
            for (int dy = 0; dy <= 6; dy++) {
                for (int[] d : AROUND) {
                    Block b = base.getRelative(d[0], dy, d[1]);
                    if (b.getY() <= max && free(b, allowLiquid)) {
                        return b;
                    }
                }
            }
        }
        return null;
    }

    private boolean free(Block b, boolean allowLiquid) {
        if (isChest(b)) {
            return false;
        }
        if (b.getType().isAir()) {
            return true;
        }
        return b.isReplaceable() && (allowLiquid || !b.isLiquid());
    }

    private static void placeChest(Block block, BlockFace facing) {
        block.setType(Material.CHEST, false);
        if (block.getBlockData() instanceof Chest data) {
            data.setFacing(facing);
            data.setType(Chest.Type.SINGLE);
            data.setWaterlogged(false);
            block.setBlockData(data, false);
        }
    }

    /** Remet le coffre s'il a disparu (et que la place est libre). */
    private void ensureBlock(DeathChest chest, World world) {
        Block block = world.getBlockAt(chest.pos.x(), chest.pos.y(), chest.pos.z());
        if (block.getType() != Material.CHEST && (block.getType().isAir() || block.isReplaceable())) {
            placeChest(block, chest.facing);
        }
    }

    private void updateDisplay(DeathChest chest, World world) {
        String text = hologram(chest);
        if (chest.display == null || !chest.display.isValid()) {
            Location loc = chest.location(world).add(0.5, 1.05, 0.5);
            Component component = Text.mm(text);
            chest.display = world.spawn(loc, TextDisplay.class, d -> {
                d.setPersistent(false);
                d.addScoreboardTag(TAG);
                d.setBillboard(Display.Billboard.CENTER);
                d.setAlignment(TextDisplay.TextAlignment.CENTER);
                d.setShadowed(true);
                d.setDefaultBackground(false);
                d.setBackgroundColor(Color.fromARGB(110, 0, 0, 0));
                d.setBrightness(new Display.Brightness(15, 15));
                d.setLineWidth(260);
                d.text(component);
            });
            chest.shownText = text;
            return;
        }
        if (!text.equals(chest.shownText)) {
            chest.display.text(Text.mm(text));
            chest.shownText = text;
        }
    }

    /** Texte de l'hologramme : à qui est le coffre, le temps, les objets perdus. */
    private String hologram(DeathChest chest) {
        List<String> lines = new ArrayList<>();
        lines.add("<gray>☠ Coffre de <white>" + Text.escape(chest.ownerName));
        lines.add(state(chest));
        lines.add("<gray>" + plural(chest.itemCount(), "objet") + (chest.xp > 0 ? " <dark_gray>+ " + chest.xp + " XP" : ""));
        if (chest.lost > 0) {
            lines.add("<red>✖ " + plural(chest.lost, "objet") + " perdu" + (chest.lost > 1 ? "s" : ""));
            for (String name : chest.lostNames) {
                lines.add("<dark_gray>- <gray>" + name);
            }
            if (chest.lost > chest.lostNames.size()) {
                lines.add("<dark_gray>...");
            }
        }
        return String.join("<newline>", lines);
    }

    /** État du compte à rebours, en une ligne MiniMessage. */
    public String state(DeathChest chest) {
        if (chest.found) {
            return "<green>✔ Retrouvé par " + Text.escape(chest.ownerName);
        }
        if (chest.view != null) {
            return "<aqua>✎ Ouvert par un admin";
        }
        String who = anyoneTriggers() ? "quelqu'un" : Text.escape(chest.ownerName);
        if (chest.graceLeft > 0) {
            if (!chest.started) {
                return "<green>✔ En sécurité <dark_gray>(⌛ " + Durations.clock(chest.graceLeft) + " dès que " + who + " approche)";
            }
            if (chest.running) {
                return (chest.graceLeft <= 60 ? "<red>" : "<yellow>") + "⌛ " + Durations.clock(chest.graceLeft) + " <gray>pour l'ouvrir";
            }
            return "<green>✔ En sécurité <dark_gray>(⌛ " + Durations.clock(chest.graceLeft) + ", en pause)";
        }
        if (chest.running) {
            return "<red>⚠ Un objet perdu dans " + Durations.clock(chest.lossLeft);
        }
        return "<green>✔ En sécurité <dark_gray>(pertes en pause)";
    }

    /** Lignes pour /mort : les coffres de mort du joueur (sans coordonnées si elles sont désactivées). */
    public List<String> linesFor(Player player) {
        List<String> lines = new ArrayList<>();
        for (DeathChest chest : of(player.getUniqueId())) {
            World world = Bukkit.getWorld(chest.pos.world());
            String where = "";
            if (showCoords() && world != null) {
                String coords = chest.pos.x() + " " + chest.pos.y() + " " + chest.pos.z();
                String dimColor = Locations.dimensionColor(world);
                where = " <gray>en <gold>" + coords + "</gold> <" + dimColor + ">(" + Locations.dimension(world) + ")</" + dimColor + ">";
            }
            lines.add("<dark_gray>  » <gold>☠ Coffre de mort</gold>" + where + " <dark_gray>—</dark_gray> " + state(chest)
                    + " <dark_gray>(" + plural(chest.itemCount(), "objet") + (chest.lost > 0 ? ", " + chest.lost + " perdu" + (chest.lost > 1 ? "s" : "") : "") + ")");
        }
        return lines;
    }

    private void removeStrayDisplays() {
        for (World world : Bukkit.getWorlds()) {
            for (TextDisplay display : world.getEntitiesByClass(TextDisplay.class)) {
                if (display.getScoreboardTags().contains(TAG)) {
                    display.remove();
                }
            }
        }
    }

    // ───────────────────────────── Ouverture ─────────────────────────────

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) {
            return;
        }
        DeathChest chest = at(event.getClickedBlock());
        if (chest == null) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND) {
            open(event.getPlayer(), chest);
        }
    }

    /** Le propriétaire récupère son stuff ; les autres voient le contenu (coffre public ou admin), sinon refusé. */
    public void open(Player player, DeathChest chest) {
        boolean owner = player.getUniqueId().equals(chest.owner);
        if (!owner && !isPublic() && !player.hasPermission(Perms.ADMIN)) {
            Text.send(player, "<prefix><gray>☠ C'est le coffre de mort de <white>" + Text.escape(chest.ownerName)
                    + "</white> : seul son propriétaire peut l'ouvrir.");
            player.playSound(player.getLocation(), Sound.BLOCK_CHEST_LOCKED, 0.8f, 1f);
            return;
        }
        if (chest.view != null) {
            player.openInventory(chest.view.inventory);
            return;
        }
        if (owner) {
            boolean first = !chest.found;
            chest.found = true;
            chest.running = false;
            restore(player, chest);
            if (chest.xp > 0) {
                player.giveExp(chest.xp);
                chest.xp = 0;
            }
            markDirty(true);
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.2f);
            if (first) {
                Text.send(player, "<prefix><green>✔ Coffre retrouvé !</green> <gray>Ton stuff est revenu dans ton inventaire"
                        + (chest.lost > 0 ? " <red>(" + plural(chest.lost, "objet") + " perdu" + (chest.lost > 1 ? "s" : "") + " en route)</red>" : "") + ".");
            }
            if (chest.items.isEmpty()) {
                remove(chest, false);
                return;
            }
            Text.send(player, "<prefix><yellow>Inventaire plein : il reste " + plural(chest.items.size(), "objet") + " dans le coffre.");
        } else if (!player.hasPermission(Perms.ADMIN)) {
            notifyOwner(chest, "<prefix><gray>☠ <white>" + Text.escape(player.getName()) + "</white> a ouvert ton coffre de mort.");
        }
        openView(player, chest);
    }

    /** Remet chaque objet à son emplacement d'origine s'il est libre, sinon où il y a de la place. */
    private static void restore(Player player, DeathChest chest) {
        PlayerInventory inv = player.getInventory();
        Iterator<DeathChest.Entry> it = chest.items.iterator();
        while (it.hasNext()) {
            DeathChest.Entry e = it.next();
            if (e.slot >= 0 && e.slot < inv.getSize()) {
                ItemStack current = inv.getItem(e.slot);
                if (current == null || current.getType().isAir()) {
                    inv.setItem(e.slot, e.item);
                    it.remove();
                }
            }
        }
        it = chest.items.iterator();
        while (it.hasNext()) {
            DeathChest.Entry e = it.next();
            Map<Integer, ItemStack> left = inv.addItem(e.item);
            if (left.isEmpty()) {
                it.remove();
            } else {
                e.item = left.values().iterator().next();
            }
        }
    }

    private void openView(Player player, DeathChest chest) {
        DeathChest.View view = new DeathChest.View(chest);
        view.inventory = Bukkit.createInventory(view, 54, Text.mm("<dark_gray>☠ Coffre de " + Text.escape(chest.ownerName)));
        int slot = 0;
        for (DeathChest.Entry e : chest.items) {
            if (slot < 54) {
                view.inventory.setItem(slot++, e.item);
            } else {
                view.hidden.add(e);
            }
        }
        chest.items.clear();
        chest.view = view;
        player.openInventory(view.inventory);
    }

    /** Range dans le coffre ce qui reste dans l'inventaire affiché. */
    private void syncView(DeathChest chest) {
        DeathChest.View view = chest.view;
        if (view == null) {
            return;
        }
        chest.items.clear();
        for (ItemStack item : view.inventory.getContents()) {
            if (item != null && !item.getType().isAir()) {
                chest.items.add(new DeathChest.Entry(item.clone(), -1));
            }
        }
        chest.items.addAll(view.hidden);
        view.inventory.clear();
        chest.view = null;
        markDirty(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder(false) instanceof DeathChest.View)) {
            return;
        }
        boolean inTop = event.getClickedInventory() == top;
        InventoryAction action = event.getAction();
        if (inTop) {
            if (action == InventoryAction.HOTBAR_SWAP) {
                ItemStack swapped = event.getClick() == ClickType.SWAP_OFFHAND
                        ? event.getWhoClicked().getInventory().getItemInOffHand()
                        : event.getHotbarButton() >= 0 ? event.getWhoClicked().getInventory().getItem(event.getHotbarButton()) : null;
                if (swapped != null && !swapped.getType().isAir()) {
                    event.setCancelled(true);
                }
            } else if (!TAKE_ACTIONS.contains(action)) {
                event.setCancelled(true);
            }
        } else if (action == InventoryAction.MOVE_TO_OTHER_INVENTORY) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (top.getHolder(false) instanceof DeathChest.View && event.getRawSlots().stream().anyMatch(s -> s < top.getSize())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder(false) instanceof DeathChest.View view)) {
            return;
        }
        if (event.getInventory().getViewers().size() > 1) {
            return; // quelqu'un d'autre le regarde encore
        }
        DeathChest chest = view.chest;
        if (!plugin.isEnabled()) {
            return; // arrêt du plugin : shutdown() range le contenu
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (chest.view != view || !view.inventory.getViewers().isEmpty()) {
                return;
            }
            syncView(chest);
            if (chest.items.isEmpty() && chests.containsKey(chest.pos)) {
                remove(chest, false);
                if (event.getPlayer() instanceof Player player && player.getUniqueId().equals(chest.owner)) {
                    Text.send(player, "<prefix><gray>Coffre de mort vidé.");
                }
            }
        });
    }

    // ───────────────────────────── Protection ─────────────────────────────

    @EventHandler(priority = EventPriority.LOW)
    public void onBreak(BlockBreakEvent event) {
        DeathChest chest = at(event.getBlock());
        if (chest == null) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (player.getUniqueId().equals(chest.owner)) {
            open(player, chest);
        } else if (isPublic() ? !player.hasPermission(Perms.ADMIN) || player.isSneaking() : player.hasPermission(Perms.ADMIN) && player.isSneaking()) {
            remove(chest, true);
            Text.send(player, "<prefix><gray>Coffre de mort de <white>" + Text.escape(chest.ownerName) + "</white> cassé : son contenu est tombé au sol.");
            notifyOwner(chest, "<prefix><red>☠ <white>" + Text.escape(player.getName()) + "</white> a cassé ton coffre de mort : ton stuff est par terre !");
        } else {
            Text.send(player, "<prefix><gray>☠ Coffre de mort de <white>" + Text.escape(chest.ownerName) + "</white> : il est protégé."
                    + (player.hasPermission(Perms.ADMIN) ? " <dark_gray>(admin : Maj + casser pour le supprimer)" : ""));
        }
    }

    private static void notifyOwner(DeathChest chest, String message) {
        Player owner = Bukkit.getPlayer(chest.owner);
        if (owner != null) {
            Text.send(owner, message);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        if (!chests.isEmpty()) {
            event.blockList().removeIf(this::isChest);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        if (!chests.isEmpty()) {
            event.blockList().removeIf(this::isChest);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        if (isChest(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (isChest(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    /** Pas de coffre collé à un coffre de mort (il deviendrait un double coffre). */
    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Material type = event.getBlockPlaced().getType();
        if (chests.isEmpty() || (type != Material.CHEST && type != Material.TRAPPED_CHEST)) {
            return;
        }
        for (BlockFace face : SIDES) {
            if (isChest(event.getBlockPlaced().getRelative(face))) {
                event.setCancelled(true);
                Text.send(event.getPlayer(), "<prefix><gray>Impossible de coller un coffre à un coffre de mort.");
                return;
            }
        }
    }

    /** Les entonnoirs ne remplissent ni ne vident un coffre de mort. */
    @EventHandler(ignoreCancelled = true)
    public void onHopper(InventoryMoveItemEvent event) {
        if (chests.isEmpty()) {
            return;
        }
        if (isChestInventory(event.getDestination()) || isChestInventory(event.getSource())) {
            event.setCancelled(true);
        }
    }

    private boolean isChestInventory(Inventory inventory) {
        if (!(inventory.getHolder(false) instanceof org.bukkit.block.Chest)) {
            return false;
        }
        Location loc = inventory.getLocation();
        return loc != null && loc.getWorld() != null && isChest(loc.getBlock());
    }

    // ───────────────────────────── Suppression ─────────────────────────────

    /** Enlève le coffre (bloc + hologramme) ; {@code drop} : son contenu tombe au sol. */
    public void remove(DeathChest chest, boolean drop) {
        if (chest.view != null) {
            for (HumanEntity viewer : new ArrayList<>(chest.view.inventory.getViewers())) {
                viewer.closeInventory();
            }
            syncView(chest);
        }
        chests.remove(chest.pos);
        markDirty(true);
        if (chest.display != null) {
            chest.display.remove();
            chest.display = null;
        }
        World world = Bukkit.getWorld(chest.pos.world());
        if (world == null) {
            return;
        }
        List<ItemStack> content = drop ? chest.items.stream().map(DeathChest.Entry::item).toList() : List.of();
        int xp = drop ? chest.xp : 0;
        world.getChunkAtAsync(chest.pos.chunkX(), chest.pos.chunkZ()).thenAccept(chunk -> {
            Block block = world.getBlockAt(chest.pos.x(), chest.pos.y(), chest.pos.z());
            if (block.getState() instanceof org.bukkit.block.Chest state) {
                state.getBlockInventory().clear();
            }
            if (block.getType() == Material.CHEST && !chests.containsKey(chest.pos)) {
                block.setType(Material.AIR);
            }
            Location loc = block.getLocation().add(0.5, 0.5, 0.5);
            for (ItemStack item : content) {
                world.dropItemNaturally(loc, item);
            }
            if (xp > 0) {
                world.spawn(loc, org.bukkit.entity.ExperienceOrb.class, orb -> orb.setExperience(xp));
            }
        });
    }

    // ───────────────────────────── Sauvegarde ─────────────────────────────

    private void markDirty(boolean soon) {
        if (!dirty || soon) {
            saveIn = soon ? 1 : 10;
        }
        dirty = true;
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        int i = 0;
        for (DeathChest chest : chests.values()) {
            ConfigurationSection s = yaml.createSection("chests." + i++);
            s.set("owner", chest.owner.toString());
            s.set("name", chest.ownerName);
            s.set("world", chest.pos.world().toString());
            s.set("x", chest.pos.x());
            s.set("y", chest.pos.y());
            s.set("z", chest.pos.z());
            s.set("facing", chest.facing.name());
            s.set("created", chest.created);
            s.set("xp", chest.xp);
            s.set("grace-left", chest.graceLeft);
            s.set("loss-left", chest.lossLeft);
            s.set("started", chest.started);
            s.set("found", chest.found);
            s.set("lost", chest.lost);
            s.set("lost-names", chest.lostNames);
            List<String> items = new ArrayList<>();
            Collection<DeathChest.Entry> entries = new ArrayList<>(chest.items);
            if (chest.view != null) {
                for (ItemStack item : chest.view.inventory.getContents()) {
                    if (item != null && !item.getType().isAir()) {
                        entries.add(new DeathChest.Entry(item, -1));
                    }
                }
                entries.addAll(chest.view.hidden);
            }
            for (DeathChest.Entry e : entries) {
                items.add(e.slot + ":" + Base64.getEncoder().encodeToString(e.item.serializeAsBytes()));
            }
            s.set("items", items);
        }
        try {
            if (!plugin.getDataFolder().exists()) {
                plugin.getDataFolder().mkdirs();
            }
            yaml.save(file);
            dirty = false;
        } catch (IOException e) {
            plugin.getLogger().warning("Impossible d'enregistrer deathchests.yml : " + e.getMessage());
        }
    }

    private void load() {
        chests.clear();
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yaml.getConfigurationSection("chests");
        if (root == null) {
            return;
        }
        for (String key : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(key);
            if (s == null) {
                continue;
            }
            try {
                DeathChest.Pos pos = new DeathChest.Pos(UUID.fromString(s.getString("world", "")), s.getInt("x"), s.getInt("y"), s.getInt("z"));
                BlockFace facing = BlockFace.valueOf(s.getString("facing", "NORTH"));
                DeathChest chest = new DeathChest(UUID.fromString(s.getString("owner", "")), s.getString("name", "?"), pos, facing,
                        s.getLong("created"), s.getInt("grace-left"));
                chest.xp = s.getInt("xp");
                chest.lossLeft = s.getInt("loss-left");
                chest.started = s.getBoolean("started");
                chest.found = s.getBoolean("found");
                chest.lost = s.getInt("lost");
                chest.lostNames.addAll(s.getStringList("lost-names"));
                for (String raw : s.getStringList("items")) {
                    int colon = raw.indexOf(':');
                    int slot = Integer.parseInt(raw.substring(0, colon));
                    ItemStack item = ItemStack.deserializeBytes(Base64.getDecoder().decode(raw.substring(colon + 1)));
                    chest.items.add(new DeathChest.Entry(item, slot));
                }
                if (chest.items.isEmpty()) {
                    continue;
                }
                chests.put(pos, chest);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Coffre de mort illisible dans deathchests.yml (" + key + ") : " + e.getMessage());
            }
        }
        if (!chests.isEmpty()) {
            plugin.getLogger().info(chests.size() + " coffre(s) de mort en attente.");
        }
    }
}
