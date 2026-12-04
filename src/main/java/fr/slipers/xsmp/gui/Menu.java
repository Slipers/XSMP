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

    // ───────────────────────────── Outils communs ─────────────────────────────

    /** Copie fraîche du menu, rouverte après une saisie dans le chat (null = on ne rouvre rien). */
    protected Menu copy() {
        return null;
    }

    private void reopen() {
        Menu next = copy();
        if (next != null) {
            next.open();
        }
    }

    /** Demande une saisie dans le chat puis rouvre le menu. */
    protected final void ask(String question, java.util.function.Consumer<String> onInput) {
        plugin.prompts().ask(viewer, question, input -> {
            onInput.accept(input);
            reopen();
        }, this::reopen);
    }

    private void saveConfig(String key, Object value) {
        plugin.getConfig().set(key, value);
        plugin.saveConfig();
    }

    /** Interrupteur lié à une option booléenne de config.yml. */
    protected final void configToggle(int slot, Material icon, String name, String key, boolean def, java.util.List<String> lore, Runnable after) {
        boolean on = plugin.getConfig().getBoolean(key, def);
        java.util.List<String> full = new java.util.ArrayList<>(lore);
        full.add("");
        full.add(on ? "<green><bold>✔ ACTIVÉ" : "<red><bold>✖ DÉSACTIVÉ");
        full.add("<yellow>▸ Clic pour " + (on ? "désactiver" : "activer"));
        ItemStack item = Items.item(on ? icon : Material.GRAY_DYE, (on ? "<green><bold>" : "<red><bold>") + name, full);
        set(slot, on ? Items.glow(item) : item, click -> {
            saveConfig(key, !on);
            if (after != null) {
                after.run();
            }
            refresh();
        });
    }

    /** Réglage chiffré de config.yml : clic gauche +step, clic droit -step, Maj + clic pour écrire la valeur. */
    protected final void configNumber(int slot, Material icon, String name, java.util.List<String> lore, String key, int def, int min, int max,
                                      int step, String unit, Runnable after) {
        int value = Math.max(min, Math.min(max, plugin.getConfig().getInt(key, def)));
        java.util.List<String> full = new java.util.ArrayList<>(lore);
        full.add("");
        full.add("<gray>Valeur : <white><bold>" + value + unit);
        full.add("<yellow>▸ Clic gauche : +" + step + " <dark_gray>• <yellow>Clic droit : -" + step);
        full.add("<yellow>▸ Maj + clic : écrire la valeur <dark_gray>(" + min + " à " + max + ")");
        set(slot, Items.amount(Items.item(icon, name, full), Math.max(1, Math.min(64, value))), click -> {
            if (click.isShiftClick()) {
                ask("<white>" + Text.plain(Text.mm(name)) + " : nouvelle valeur ? <gray>(" + min + " à " + max + ")", input -> {
                    try {
                        int v = Integer.parseInt(input.trim().replaceAll("[^0-9-]", ""));
                        if (v < min || v > max) {
                            throw new NumberFormatException();
                        }
                        saveConfig(key, v);
                        if (after != null) {
                            after.run();
                        }
                    } catch (NumberFormatException e) {
                        Text.send(viewer, "<prefix><red>Valeur invalide : <white>" + Text.escape(input) + "</white> (" + min + " à " + max + ").");
                    }
                });
                return;
            }
            int next = Math.max(min, Math.min(max, value + (click.isRightClick() ? -step : step)));
            if (next == value) {
                playError();
                return;
            }
            saveConfig(key, next);
            if (after != null) {
                after.run();
            }
            refresh();
        });
    }

    /** Texte de config.yml modifié par une saisie dans le chat (MiniMessage accepté). */
    protected final void configText(int slot, Material icon, String name, java.util.List<String> lore, String key, String current, String question) {
        java.util.List<String> full = new java.util.ArrayList<>(lore);
        full.add("");
        full.add("<gray>Actuel :");
        for (String line : current.split("\\R|\\\\n|<br>|<newline>")) {
            for (String part : fr.slipers.xsmp.apply.ApplicationManager.wrap(line, 42)) {
                full.add("<white>" + part);
            }
        }
        full.add("");
        full.add("<yellow>▸ Clic : modifier <dark_gray>(couleurs MiniMessage acceptées)");
        set(slot, Items.item(icon, name, full), click -> ask(question, input -> {
            saveConfig(key, input.trim());
            Text.send(viewer, "<prefix><green>Texte enregistré.");
        }));
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }
}
