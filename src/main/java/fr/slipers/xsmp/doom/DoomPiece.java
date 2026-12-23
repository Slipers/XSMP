package fr.slipers.xsmp.doom;

import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.EquippableComponent;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Les quatre pièces de l'armure de Doom. Chacune se forge sur une pièce en netherite (ses enchantements restent) avec
 * {@code cost} fragments. Endormie ou incomplète, elle ne fait que protéger, comme la netherite ; éveillée et portée en
 * entier, elle la dépasse, donne ses pouvoirs et ne s'use plus.
 */
public enum DoomPiece {
    MASQUE("Masque", "casque", Material.NETHERITE_HELMET, EquipmentSlot.HEAD, EquipmentSlotGroup.HEAD, 8, 3, 4),
    PLASTRON("Plastron", "plastron", Material.NETHERITE_CHESTPLATE, EquipmentSlot.CHEST, EquipmentSlotGroup.CHEST, 14, 8, 9),
    JAMBIERES("Jambières", "jambières", Material.NETHERITE_LEGGINGS, EquipmentSlot.LEGS, EquipmentSlotGroup.LEGS, 10, 6, 7),
    BOTTES("Bottes", "bottes", Material.NETHERITE_BOOTS, EquipmentSlot.FEET, EquipmentSlotGroup.FEET, 8, 3, 4);

    static final NamespacedKey KIND = new NamespacedKey("xsmp", "doom");
    private static final NamespacedKey AWAKE = new NamespacedKey("xsmp", "doom_eveil");

    public final String label;
    /** La pièce en netherite qu'il faut (« casque »). */
    public final String wants;
    public final Material base;
    public final EquipmentSlot slot;
    private final EquipmentSlotGroup group;
    public final int cost;
    private final int armor;
    private final int awakeArmor;

    DoomPiece(String label, String wants, Material base, EquipmentSlot slot, EquipmentSlotGroup group, int cost, int armor, int awakeArmor) {
        this.label = label;
        this.wants = wants;
        this.base = base;
        this.slot = slot;
        this.group = group;
        this.cost = cost;
        this.armor = armor;
        this.awakeArmor = awakeArmor;
    }

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Son modèle 3D dans le pack. */
    public String model(boolean awake) {
        return "objet/doom_" + key() + (this == MASQUE && !awake ? "_inerte" : "") + "/root";
    }

    /** Tout le coût de l'armure, en fragments. */
    public static int total() {
        int n = 0;
        for (DoomPiece p : values()) {
            n += p.cost;
        }
        return n;
    }

    /** La pièce de Doom qu'est cet objet (null : ce n'en est pas une). */
    public static DoomPiece of(ItemStack i) {
        if (i == null || i.isEmpty() || !i.hasItemMeta()) {
            return null;
        }
        String s = i.getItemMeta().getPersistentDataContainer().get(KIND, PersistentDataType.STRING);
        if (s != null) {
            for (DoomPiece p : values()) {
                if (p.key().equals(s)) {
                    return p;
                }
            }
        }
        return null;
    }

    static boolean lit(ItemStack i) {
        return i.getItemMeta().getPersistentDataContainer().has(AWAKE);
    }

    /** Une pièce neuve, pour l'affichage et les essais. */
    public ItemStack make(boolean awake) {
        ItemStack i = new ItemStack(base);
        dress(i, awake);
        return i;
    }

    /** Fait de cet objet cette pièce, endormie ou éveillée. Ses enchantements, son usure et son nom d'enclume restent. */
    void dress(ItemStack i, boolean awake) {
        ItemMeta m = i.getItemMeta();
        m.itemName(Text.mm(awake ? "<gradient:#3dff8e:#e2c46a>" + label + " de Doom</gradient>" : "<#93a89d>" + label + " de Doom"));
        m.setItemModel(new NamespacedKey("xsmp", model(awake)));
        EquippableComponent e = m.getEquippable();
        e.setSlot(slot);
        e.setEquipSound(awake ? Sound.BLOCK_RESPAWN_ANCHOR_SET_SPAWN : Sound.ITEM_ARMOR_EQUIP_NETHERITE);
        // Le masque est un modèle 3D posé sur la tête ; le reste se dessine sur le corps
        e.setModel(this == MASQUE ? null : new NamespacedKey("xsmp", awake ? "doom" : "doom_inerte"));
        m.setEquippable(e);
        m.setAttributeModifiers(null);
        add(m, Attribute.ARMOR, "armure", awake ? awakeArmor : armor);
        add(m, Attribute.ARMOR_TOUGHNESS, "robustesse", awake ? 4 : 3);
        add(m, Attribute.KNOCKBACK_RESISTANCE, "recul", awake ? 0.15 : 0.1);
        if (awake) {
            add(m, Attribute.MAX_HEALTH, "vie", 2);
            if (this == PLASTRON) {
                add(m, Attribute.ATTACK_DAMAGE, "force", 2);
            }
        }
        m.setUnbreakable(awake);
        m.setGlider(awake && this == PLASTRON);
        m.lore(lore(awake));
        var data = m.getPersistentDataContainer();
        data.set(KIND, PersistentDataType.STRING, key());
        if (awake) {
            data.set(AWAKE, PersistentDataType.BYTE, (byte) 1);
        } else {
            data.remove(AWAKE);
        }
        i.setItemMeta(m);
    }

    private void add(ItemMeta m, Attribute a, String name, double value) {
        m.addAttributeModifier(a, new AttributeModifier(new NamespacedKey("xsmp", "doom_" + key() + "_" + name), value, AttributeModifier.Operation.ADD_NUMBER, group));
    }

    private static List<Component> lore(boolean awake) {
        List<Component> l = new ArrayList<>();
        for (String s : awake ? List.of("<#3dff8e>Armure complète :", "<gray>Main vide + <white><key:key.swapOffhand></white> : éclair", "<gray>Accroupi + <white><key:key.swapOffhand></white> : bouclier",
                "<gray>Accroupi + saut : grand bond", "<gray>Saut en l'air : voler <dark_gray>(maintiens pour foncer)", "<gray>En vol, accroupi : arrêt sur place", "<gray>En vol, accroupi + saut : piqué",
                "<dark_gray>L'énergie revient au sol. En vol,", "<dark_gray>il faut du charbon sur toi.") : List.of("<gray>Seule, elle ne fait que protéger.", "<dark_gray>Ses pouvoirs : les quatre pièces", "<dark_gray>portées, et l'épreuve de la Citadelle.")) {
            l.add(Text.noItalic(Text.mm(s)));
        }
        return l;
    }
}
