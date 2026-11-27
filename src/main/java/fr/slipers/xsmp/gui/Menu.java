package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Map;

/**
 * Base des menus : un inventaire de coffre dont chaque slot peut avoir une action au clic.
 */
public abstract class Menu implements InventoryHolder {

    @FunctionalInterface
    public interface ClickAction {
        void run(ClickType click);
    }

    protected final XSMPPlugin plugin;
    protected final Player viewer;
    private final Map<Integer, ClickAction> actions = new HashMap<>();
    private Inventory inventory;

    protected Menu(XSMPPlugin plugin, Player viewer) {
        this.plugin = plugin;
        this.viewer = viewer;
    }

    protected abstract int rows();

    /** Titre au format MiniMessage. */
    protected abstract String title();

    protected abstract void build();

    public final void open() {
        inventory = Bukkit.createInventory(this, rows() * 9, Text.mm(title()));
        draw();
        viewer.openInventory(inventory);
    }

    /** Redessine le menu sans le fermer. */
    public final void refresh() {
        if (inventory == null) {
            open();
            return;
        }
        draw();
    }

    private void draw() {
        inventory.clear();
        actions.clear();
        ItemStack filler = Items.filler(Material.GRAY_STAINED_GLASS_PANE);
        for (int i = 0; i < inventory.getSize(); i++) {
            inventory.setItem(i, filler);
        }
        build();
    }

    protected final void set(int slot, ItemStack item) {
        inventory.setItem(slot, item);
        actions.remove(slot);
    }

    protected final void set(int slot, ItemStack item, ClickAction action) {
        inventory.setItem(slot, item);
        actions.put(slot, action);
    }

    protected final void clear(int slot) {
        inventory.setItem(slot, null);
        actions.remove(slot);
    }

    /** Ouvre un autre menu au tick suivant (recommandé depuis un clic d'inventaire). */
    protected final void navigate(Menu next) {
        Bukkit.getScheduler().runTask(plugin, next::open);
    }

    protected final void closeLater() {
        Bukkit.getScheduler().runTask(plugin, () -> viewer.closeInventory());
    }

    protected final void playError() {
        viewer.playSound(viewer.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
    }

    protected final void playSuccess() {
        viewer.playSound(viewer.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.2f);
    }

    final void handleClick(int slot, ClickType click) {
        ClickAction action = actions.get(slot);
        if (action != null) {
            viewer.playSound(viewer.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1f);
            action.run(click);
        }
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }
}
