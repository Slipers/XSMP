package fr.slipers.xsmp.inventory;

import fr.slipers.xsmp.inventory.InventoryBackups.Entry;
import fr.slipers.xsmp.inventory.InventoryBackups.Kind;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * L'écran ouvert par un admin sur l'inventaire d'un joueur.
 *
 * <pre>
 * casque plastron jambières bottes main-gauche curseur craft  .  infos
 * sac (3 lignes)
 * barre
 * boutons
 * </pre>
 * Pour le coffre de l'Ender : ses 3 lignes puis les boutons.
 */
final class InventoryScreen implements InventoryHolder {

    enum Button { COPY, MINE, SWITCH, TELEPORT, GIVE_BACK, CLEAR }

    /** Numéros des cases d'armure et de la main gauche dans un PlayerInventory. */
    static final int FEET = 36;
    static final int LEGS = 37;
    static final int CHEST = 38;
    static final int HEAD = 39;
    static final int OFFHAND = 40;

    private static final int CURSOR_RAW = 5;
    private static final int CRAFT_RAW = 6;
    private static final int EMPTY_RAW = 7;
    private static final int INFO_RAW = 8;
    private static final long CONFIRM_MS = 5000;

    private static final ItemStack FILLER = filler();
    private static final ItemStack[] HOLDERS = {
            holder("Casque"), holder("Plastron"), holder("Jambières"), holder("Bottes"), holder("Main gauche")};
    private static final ItemStack NO_CURSOR = icon(Material.LIGHT_GRAY_STAINED_GLASS_PANE, "<gray>Rien au curseur",
            "<dark_gray>L'objet tenu avec sa souris", "<dark_gray>s'affiche ici.");
    private static final ItemStack NO_CRAFT = icon(Material.LIGHT_GRAY_STAINED_GLASS_PANE, "<gray>Grille de craft vide",
            "<dark_gray>Les objets posés dans sa grille", "<dark_gray>de craft s'affichent ici.");

    final Player viewer;
    final UUID target;
    final String targetName;
    final Kind kind;
    final boolean edit;
    final boolean copy;

    private final Inventory inventory;
    private final int buttonRow;
    /** Contenu réel des cases au dernier affichage (null = vide). */
    private final ItemStack[] shown;
    private final ItemStack head;
    private Button armed;
    private long armedUntil;

    InventoryScreen(Player viewer, Player target, Kind kind, boolean edit, boolean copy) {
        this.viewer = viewer;
        this.target = target.getUniqueId();
        this.targetName = target.getName();
        this.kind = kind;
        this.edit = edit;
        this.copy = copy;
        int size = kind == Kind.ENDER ? 36 : 54;
        this.buttonRow = size - 9;
        this.shown = new ItemStack[size];
        this.head = head(target);
        this.inventory = Bukkit.createInventory(this, size, Text.mm("<dark_gray>" + (kind == Kind.ENDER ? "Ender de " : "Inventaire de ")
                + Text.escape(targetName) + (edit ? "" : " (lecture)")));
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }

    Inventory source(Player target) {
        return InventoryManager.source(target, kind);
    }

    // ───────────────────────────── Cases ─────────────────────────────

    /** Case du vrai inventaire affichée à cet endroit de l'écran (-1 = aucune). */
    int slot(int raw) {
        return slot(kind, raw);
    }

    static int slot(Kind kind, int raw) {
        if (kind == Kind.ENDER) {
            return raw >= 0 && raw < 27 ? raw : -1;
        }
        if (raw >= 0 && raw <= 3) {
            return HEAD - raw;
        }
        if (raw == 4) {
            return OFFHAND;
        }
        if (raw >= 9 && raw < 36) {
            return raw;
        }
        return raw >= 36 && raw < 45 ? raw - 36 : -1;
    }

    Button button(int raw) {
        return switch (raw - buttonRow) {
            case 0 -> copy ? Button.COPY : null;
            case 1 -> copy ? Button.MINE : null;
            case 3 -> Button.SWITCH;
            case 4 -> Button.TELEPORT;
            case 7 -> edit ? Button.GIVE_BACK : null;
            case 8 -> edit ? Button.CLEAR : null;
            default -> null;
        };
    }

    boolean accepts(int slot, ItemStack item) {
        if (kind == Kind.ENDER) {
            return true;
        }
        return switch (slot) {
            case CHEST -> item.getType().getEquipmentSlot() == EquipmentSlot.CHEST;
            case LEGS -> item.getType().getEquipmentSlot() == EquipmentSlot.LEGS;
            case FEET -> item.getType().getEquipmentSlot() == EquipmentSlot.FEET;
            default -> true; // n'importe quoi sur la tête
        };
    }

    int limit(int slot, ItemStack item) {
        return kind == Kind.INVENTORY && slot >= FEET && slot <= HEAD ? 1 : item.getMaxStackSize();
    }

    /** L'écran montre-t-il bien cet objet à cet endroit ? */
    boolean shows(int raw, ItemStack item) {
        return Objects.equals(shown[raw], item);
    }

    /** Premier clic : demande de confirmer. Deuxième clic dans les 5 secondes : confirmé. */
    boolean confirm(Button button) {
        long now = System.currentTimeMillis();
        boolean confirmed = armed == button && now < armedUntil;
        armed = confirmed ? null : button;
        armedUntil = now + CONFIRM_MS;
        return confirmed;
    }

    private boolean isArmed(Button button) {
        return armed == button && System.currentTimeMillis() < armedUntil;
    }

    // ───────────────────────────── Affichage ─────────────────────────────

    /** Remet l'écran à jour (seulement les cases qui ont changé). {@code full} : boutons et infos aussi. */
    void refresh(Player target, InventoryBackups backups, boolean full) {
        Inventory source = source(target);
        for (int raw = 0; raw < buttonRow; raw++) {
            int slot = slot(raw);
            if (slot >= 0) {
                ItemStack item = InventoryManager.clean(source.getItem(slot));
                shown[raw] = item;
                show(raw, item != null ? item : kind == Kind.INVENTORY && raw < HOLDERS.length ? HOLDERS[raw] : null);
            }
        }
        if (kind == Kind.INVENTORY) {
            ItemStack cursor = InventoryManager.clean(target.getItemOnCursor());
            show(CURSOR_RAW, cursor != null ? cursor : NO_CURSOR);
            show(CRAFT_RAW, craft(target));
            show(EMPTY_RAW, FILLER);
        }
        if (!full) {
            return;
        }
        if (kind == Kind.INVENTORY) {
            show(INFO_RAW, info(target));
        }
        for (int i = 0; i < 9; i++) {
            Button button = button(buttonRow + i);
            show(buttonRow + i, button == null ? FILLER : icon(button, backups));
        }
    }

    private void show(int raw, ItemStack item) {
        if (!Objects.equals(InventoryManager.clean(inventory.getItem(raw)), item)) {
            inventory.setItem(raw, item);
        }
    }

    private ItemStack icon(Button button, InventoryBackups backups) {
        String what = kind.label();
        return switch (button) {
            case COPY -> icon(Material.CHEST_MINECART, "<green><bold>Copier sur moi",
                    "<gray>Duplique son " + what + ",", "<gray>sans rien lui enlever.", "",
                    "<yellow>▸ Clic gauche : <white>remplace le mien", "<dark_gray>   (le mien est gardé de côté)",
                    "<yellow>▸ Clic droit : <white>ajoute aux miens", "",
                    "<dark_gray>Touche <white>F</white> sur un objet : copie juste celui-là.");
            case MINE -> {
                Entry mine = backups.last(viewer.getUniqueId(), kind);
                yield mine == null
                        ? icon(Material.GRAY_DYE, "<gray>Reprendre mon " + what, "<dark_gray>Rien de côté : il sera gardé ici", "<dark_gray>quand tu feras une copie.")
                        : icon(Material.LIME_DYE, "<yellow><bold>Reprendre mon " + what, "<gray>Remet le mien comme", "<gray>" + InventoryManager.describe(mine) + ".", "",
                        "<red>Remplace ce que j'ai maintenant.", "<dark_gray>De côté : " + backups.size(viewer.getUniqueId(), kind));
            }
            case SWITCH -> kind == Kind.ENDER
                    ? icon(Material.CHEST, "<gold>Son inventaire", "<yellow>▸ Clic pour voir")
                    : icon(Material.ENDER_CHEST, "<light_purple>Son coffre de l'Ender", "<yellow>▸ Clic pour voir");
            case TELEPORT -> icon(Material.ENDER_PEARL, "<aqua>Me téléporter à " + Text.escape(targetName), "<yellow>▸ Clic pour y aller");
            case GIVE_BACK -> {
                Entry his = backups.last(target, kind);
                if (his == null) {
                    yield icon(Material.GRAY_DYE, "<gray>Rendre son " + what, "<dark_gray>Rien de côté.");
                }
                yield isArmed(button)
                        ? icon(Material.LIME_CONCRETE, "<yellow><bold>Clique encore pour confirmer", "<red>Le contenu actuel sera remplacé.")
                        : icon(Material.SHULKER_BOX, "<yellow>Rendre son " + what, "<gray>Remet le sien comme", "<gray>" + InventoryManager.describe(his) + ".", "",
                        "<red>Remplace le contenu actuel.", "<dark_gray>De côté : " + backups.size(target, kind), "", "<yellow>▸ 2 clics pour rendre");
            }
            case CLEAR -> isArmed(button)
                    ? icon(Material.RED_CONCRETE, "<red><bold>Clique encore pour tout vider", "<gray>Tu pourras le rendre ensuite.")
                    : icon(Material.LAVA_BUCKET, "<red>Vider son " + what, "<gray>Les objets sont gardés de côté", "<gray>pour pouvoir les rendre.", "", "<yellow>▸ 2 clics pour vider");
        };
    }

    private ItemStack craft(Player target) {
        List<String> lore = new ArrayList<>();
        if (target.getOpenInventory().getTopInventory() instanceof CraftingInventory grid) {
            for (ItemStack item : grid.getMatrix()) {
                if (item != null && !item.isEmpty()) {
                    lore.add("<gray>• <white>" + item.getAmount() + " × " + Text.escape(Text.plain(item.effectiveName())));
                }
            }
        }
        return lore.isEmpty() ? NO_CRAFT : icon(Material.CRAFTING_TABLE, "<gold>Dans sa grille de craft", lore.toArray(String[]::new));
    }

    private ItemStack info(Player target) {
        AttributeInstance max = target.getAttribute(Attribute.MAX_HEALTH);
        Location l = target.getLocation();
        ItemStack item = head.clone();
        describe(item, "<white><bold>" + Text.escape(targetName),
                "<red>❤ <white>" + number(target.getHealth()) + "</white> / " + number(max == null ? 20 : max.getValue()),
                "<gold>Faim : <white>" + target.getFoodLevel() + "</white> / 20",
                "<green>XP : <white>niveau " + target.getLevel(),
                "<gray>Mode : <white>" + switch (target.getGameMode()) {
                    case SURVIVAL -> "survie";
                    case CREATIVE -> "créatif";
                    case ADVENTURE -> "aventure";
                    case SPECTATOR -> "spectateur";
                },
                "<gray>Position : <white>" + l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ(),
                "<gray>Monde : <white>" + Text.escape(l.getWorld().getName()));
        return item;
    }

    private static String number(double value) {
        return String.format(Locale.FRANCE, value == Math.rint(value) ? "%.0f" : "%.1f", value);
    }

    // ───────────────────────────── Icônes ─────────────────────────────

    private static ItemStack head(Player target) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        item.editMeta(SkullMeta.class, m -> m.setPlayerProfile(target.getPlayerProfile()));
        return item;
    }

    private static ItemStack filler() {
        ItemStack item = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        item.editMeta(m -> m.setHideTooltip(true));
        return item;
    }

    private static ItemStack holder(String name) {
        return icon(Material.LIGHT_GRAY_STAINED_GLASS_PANE, "<gray>" + name + " : <dark_gray>vide");
    }

    private static ItemStack icon(Material material, String name, String... lore) {
        ItemStack item = new ItemStack(material);
        describe(item, name, lore);
        return item;
    }

    private static void describe(ItemStack item, String name, String... lore) {
        List<Component> lines = new ArrayList<>();
        for (String line : lore) {
            lines.add(Text.noItalic(Text.mm(line)));
        }
        item.editMeta(m -> {
            m.displayName(Text.noItalic(Text.mm(name)));
            m.lore(lines);
        });
    }
}
