package fr.slipers.xsmp.claim;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.gui.ClaimMenu;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemRarity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Le Compas du Géomètre, reçu à la fin du rituel : un objet décoratif (texture du pack) lié à son propriétaire, qui ne
 * sert qu'à borner son territoire. Clic droit : ajoute ou retire le chunk où l'on est ; accroupi + clic droit : la
 * sélection et l'envoi aux admins. En main, il montre les contours de la sélection (doré) et du territoire (vert).
 */
public final class GeometerCompass implements Listener {

    /** Modèle d'objet du pack : assets/xsmp/items/compas_geometre.json. */
    public static final NamespacedKey MODEL = new NamespacedKey("xsmp", "compas_geometre");

    private final XSMPPlugin plugin;
    private final NamespacedKey key;
    private final Map<UUID, Long> lastUse = new HashMap<>();
    private BukkitTask task;

    public GeometerCompass(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "compas");
    }

    public ItemStack create(Player owner) {
        ItemStack item = new ItemStack(Material.CLOCK);
        item.editMeta(meta -> {
            meta.displayName(Text.noItalic(Text.mm("<gradient:#ffe29a:#e0a96d>Compas du Géomètre</gradient>")));
            meta.lore(List.of(
                    lore("<gray>Lié à <white>" + Text.escape(owner.getName())),
                    lore(""),
                    lore("<#ffd27f>Clic droit</#ffd27f> <gray>: ajoute ou retire"),
                    lore("<gray>le chunk où tu te trouves."),
                    lore("<#ffd27f>Accroupi + clic droit</#ffd27f> <gray>: ta"),
                    lore("<gray>sélection et l'envoi aux admins."),
                    lore(""),
                    lore("<dark_gray><italic>« Que tes frontières soient droites. »")));
            meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, owner.getUniqueId().toString());
            meta.setEnchantmentGlintOverride(true);
            meta.setMaxStackSize(1);
            meta.setRarity(ItemRarity.EPIC);
            if (plugin.pack().isEnabled()) {
                meta.setItemModel(MODEL);
            }
        });
        return item;
    }

    private static net.kyori.adventure.text.Component lore(String mm) {
        return Text.noItalic(Text.mm(mm));
    }

    /** Propriétaire du compas, ou null si ce n'est pas un compas. */
    public UUID owner(ItemStack item) {
        if (item == null || item.getType() != Material.CLOCK || !item.hasItemMeta()) {
            return null;
        }
        String s = item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        try {
            return s == null ? null : UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public boolean is(ItemStack item) {
        return owner(item) != null;
    }

    /** Le joueur a-t-il déjà son compas sur lui ? */
    public boolean has(Player p) {
        for (ItemStack it : p.getInventory().getContents()) {
            if (p.getUniqueId().equals(owner(it))) {
                return true;
            }
        }
        return false;
    }

    public void start() {
        if (task == null) {
            task = Bukkit.getScheduler().runTaskTimer(plugin, this::draw, 20L, 10L);
        }
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    private void draw() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (is(p.getInventory().getItemInMainHand()) || is(p.getInventory().getItemInOffHand())) {
                plugin.claims().drawSelection(p);
            }
        }
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent event) {
        Action a = event.getAction();
        if (a != Action.RIGHT_CLICK_AIR && a != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        ItemStack item = event.getItem();
        UUID bound = owner(item);
        if (bound == null) {
            return;
        }
        Player p = event.getPlayer();
        Block b = event.getClickedBlock();
        if (b != null && (plugin.ritual().isLodestone(b) || (!p.isSneaking() && b.getType().isInteractable()))) {
            return; // l'autel, une porte, un coffre...
        }
        event.setCancelled(true);
        long now = System.currentTimeMillis();
        Long last = lastUse.get(p.getUniqueId());
        if (last != null && now - last < 300) {
            return;
        }
        lastUse.put(p.getUniqueId(), now);
        if (!p.getUniqueId().equals(bound)) {
            p.sendActionBar(Text.mm("<red>✖ Ce compas ne répond qu'à " + Text.escape(plugin.claims().playerName(bound)) + "."));
            return;
        }
        if (p.isSneaking()) {
            new ClaimMenu.SelectionScreen(plugin, p).open();
            return;
        }
        String message = plugin.claims().toggle(p);
        p.sendActionBar(Text.mm(message));
        boolean ok = !message.startsWith("<red>");
        p.playSound(p.getLocation(), ok ? Sound.UI_CARTOGRAPHY_TABLE_TAKE_RESULT : Sound.BLOCK_NOTE_BLOCK_BASS, 0.8f, ok ? 1.3f : 0.7f);
        if (ok) {
            plugin.claims().drawSelection(p);
        }
    }

    /** Le compas ne sert à rien d'autre : pas d'artisanat. */
    @EventHandler
    public void onCraft(PrepareItemCraftEvent event) {
        for (ItemStack it : event.getInventory().getMatrix()) {
            if (is(it)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastUse.remove(event.getPlayer().getUniqueId());
    }
}
