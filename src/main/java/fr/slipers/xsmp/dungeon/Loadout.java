package fr.slipers.xsmp.dungeon;

import fr.slipers.xsmp.rig.Rig;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Avec quoi on entre : son propre équipement, ou une classe prêtée (l'inventaire du joueur est alors mis de côté et rendu
 * à la sortie). Une classe prêtée s'améliore à chaque salle franchie.
 */
public enum Loadout {
    PERSO("Mon équipement", "#ffd35c", Material.CHEST, "Tes armes, ton armure, tes potions"),
    CHEVALIER("Chevalier", "#ff9f6b", Material.IRON_SWORD, "Épée, bouclier et grosse armure"),
    RODEUR("Rôdeur", "#7bed9f", Material.BOW, "Arc à flèches infinies, très mobile"),
    MAGE("Mage", "#c79bff", Material.AMETHYST_SHARD, "Bâton à orbes, onde de choc, soin");

    public static final NamespacedKey LENT = new NamespacedKey("xsmp", "donjon_pret");
    static final NamespacedKey STAFF = new NamespacedKey("xsmp", "donjon_baton");
    static final NamespacedKey HEAL = new NamespacedKey("xsmp", "donjon_soin");

    public final String label;
    public final String color;
    public final Material icon;
    public final String description;

    Loadout(String label, String color, Material icon, String description) {
        this.label = label;
        this.color = color;
        this.icon = icon;
        this.description = description;
    }

    public boolean lent() {
        return this != PERSO;
    }

    public String colored() {
        return "<" + color + ">" + label + "</" + color + ">";
    }

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Loadout parse(String s) {
        for (Loadout l : values()) {
            if (l.name().equalsIgnoreCase(s)) {
                return l;
            }
        }
        return PERSO;
    }

    /** L'icône de la classe (le vrai bâton pour le Mage). */
    public ItemStack picture() {
        return this == MAGE ? Rig.item("objet/baton/root", null) : new ItemStack(icon);
    }

    /** Donne la classe prêtée à ce palier (0 à 3). Au-delà du premier, remplace armes et armure et garde le reste. */
    void give(Player p, int tier) {
        if (!lent()) {
            return;
        }
        PlayerInventory inv = p.getInventory();
        if (tier == 0) {
            inv.clear();
        }
        int t = Math.max(0, Math.min(3, tier));
        switch (this) {
            case CHEVALIER -> {
                ItemStack sword = lent(t < 2 ? Material.IRON_SWORD : Material.DIAMOND_SWORD, "Épée du Chevalier");
                sword.addUnsafeEnchantment(Enchantment.SHARPNESS, new int[]{1, 3, 2, 4}[t]);
                if (t > 0) {
                    sword.addUnsafeEnchantment(Enchantment.SWEEPING_EDGE, t);
                }
                inv.setItem(0, sword);
                if (tier == 0) {
                    inv.setItem(EquipmentSlot.OFF_HAND, lent(Material.SHIELD, "Bouclier du Chevalier"));
                }
                armor(inv, "Chevalier", t < 2 ? Material.IRON_HELMET : Material.DIAMOND_HELMET, t < 2 ? Material.IRON_CHESTPLATE : Material.DIAMOND_CHESTPLATE,
                        t < 2 ? Material.IRON_LEGGINGS : Material.DIAMOND_LEGGINGS, t < 2 ? Material.IRON_BOOTS : Material.DIAMOND_BOOTS, new int[]{1, 3, 2, 4}[t]);
                food(inv, tier, 2);
            }
            case RODEUR -> {
                ItemStack bow = lent(Material.BOW, "Arc du Rôdeur");
                bow.addUnsafeEnchantment(Enchantment.POWER, 2 + t);
                bow.addUnsafeEnchantment(Enchantment.INFINITY, 1);
                if (t > 0) {
                    bow.addUnsafeEnchantment(Enchantment.PUNCH, 1);
                }
                if (t > 2) {
                    bow.addUnsafeEnchantment(Enchantment.FLAME, 1);
                }
                inv.setItem(0, bow);
                ItemStack dagger = lent(t < 2 ? Material.STONE_SWORD : Material.IRON_SWORD, "Dague du Rôdeur");
                dagger.addUnsafeEnchantment(Enchantment.SHARPNESS, 1 + t);
                inv.setItem(1, dagger);
                if (tier == 0) {
                    inv.setItem(27, lent(Material.ARROW, "Flèche sans fin"));
                }
                ItemStack[] set = armor(inv, "Rôdeur", t < 2 ? Material.CHAINMAIL_HELMET : Material.IRON_HELMET, t < 2 ? Material.CHAINMAIL_CHESTPLATE : Material.IRON_CHESTPLATE,
                        t < 2 ? Material.CHAINMAIL_LEGGINGS : Material.IRON_LEGGINGS, t < 2 ? Material.CHAINMAIL_BOOTS : Material.IRON_BOOTS, new int[]{1, 3, 3, 4}[t]);
                ItemStack boots = set[3];
                ItemMeta m = boots.getItemMeta();
                m.addAttributeModifier(Attribute.MOVEMENT_SPEED, new AttributeModifier(new NamespacedKey("xsmp", "rodeur"), 0.14, AttributeModifier.Operation.MULTIPLY_SCALAR_1, EquipmentSlotGroup.FEET));
                boots.setItemMeta(m);
                inv.setBoots(boots);
                food(inv, tier, 2);
            }
            case MAGE -> {
                ItemStack staff = Rig.item("objet/baton/root", null);
                ItemMeta m = staff.getItemMeta();
                m.displayName(Text.noItalic(Text.mm("<#c79bff>Bâton du Mage")));
                m.lore(List.of(Text.noItalic(Text.mm("<gray>Clic droit : <white>orbe</white> (" + damage(t) + " dégâts)")),
                        Text.noItalic(Text.mm("<gray>Accroupi + clic droit : <white>onde de choc"))));
                m.getPersistentDataContainer().set(LENT, PersistentDataType.BYTE, (byte) 1);
                m.getPersistentDataContainer().set(STAFF, PersistentDataType.INTEGER, t);
                m.setMaxStackSize(1);
                staff.setItemMeta(m);
                inv.setItem(0, staff);
                if (tier == 0) {
                    ItemStack book = lent(Material.ENCHANTED_BOOK, "Livre de soin");
                    ItemMeta bm = book.getItemMeta();
                    bm.lore(List.of(Text.noItalic(Text.mm("<gray>Clic droit : <white>soigne ton équipe</white> autour de toi"))));
                    bm.getPersistentDataContainer().set(HEAL, PersistentDataType.BYTE, (byte) 1);
                    book.setItemMeta(bm);
                    inv.setItem(1, book);
                }
                armor(inv, "Mage", Material.GOLDEN_HELMET, t < 2 ? Material.GOLDEN_CHESTPLATE : Material.IRON_CHESTPLATE, t < 2 ? Material.GOLDEN_LEGGINGS : Material.IRON_LEGGINGS,
                        Material.GOLDEN_BOOTS, new int[]{2, 4, 4, 5}[t]);
                food(inv, tier, 2);
            }
            default -> {
            }
        }
        p.updateInventory();
    }

    /** Dégâts d'une orbe du bâton à ce palier. */
    static int damage(int tier) {
        return 7 + tier * 2;
    }

    private static void food(PlayerInventory inv, int tier, int slot) {
        ItemStack carrots = lent(Material.GOLDEN_CARROT, null);
        carrots.setAmount(16);
        ItemStack apples = lent(Material.GOLDEN_APPLE, null);
        apples.setAmount(2);
        if (tier == 0) {
            inv.setItem(slot, carrots);
            inv.setItem(slot + 1, apples);
        } else {
            inv.addItem(apples);
        }
    }

    private static ItemStack[] armor(PlayerInventory inv, String who, Material head, Material chest, Material legs, Material feet, int protection) {
        ItemStack[] set = {lent(head, "Casque du " + who), lent(chest, "Plastron du " + who), lent(legs, "Jambières du " + who), lent(feet, "Bottes du " + who)};
        for (ItemStack i : set) {
            i.addUnsafeEnchantment(Enchantment.PROTECTION, protection);
        }
        inv.setHelmet(set[0]);
        inv.setChestplate(set[1]);
        inv.setLeggings(set[2]);
        inv.setBoots(set[3]);
        return set;
    }

    private static ItemStack lent(Material type, String name) {
        ItemStack i = new ItemStack(type);
        ItemMeta m = i.getItemMeta();
        if (name != null) {
            m.displayName(Text.noItalic(Text.mm("<#e9d9ff>" + name)));
        }
        m.lore(new ArrayList<Component>(List.of(Text.noItalic(Text.mm("<dark_gray>Prêté le temps du donjon")))));
        m.getPersistentDataContainer().set(LENT, PersistentDataType.BYTE, (byte) 1);
        if (type.getMaxDurability() > 0) {
            m.setUnbreakable(true);
            m.addItemFlags(ItemFlag.HIDE_UNBREAKABLE);
        }
        i.setItemMeta(m);
        return i;
    }

    /** Un objet prêté, qui n'a rien à faire hors d'un donjon. */
    public static boolean isLent(ItemStack i) {
        return i != null && !i.isEmpty() && i.hasItemMeta() && i.getItemMeta().getPersistentDataContainer().has(LENT);
    }

    /** Les classes prêtées sont-elles proposées ? Non par défaut : on vient avec ses affaires, le butin se mérite. */
    public static boolean offered(org.bukkit.configuration.Configuration config) {
        return config.getBoolean("donjons.classes-pretees", false);
    }

    /** Ce que coûte la classe prêtée à cette difficulté, en diamants, pris à l'entrée (0 : son propre équipement, ou gratuit dans la config). */
    public int fee(Difficulty d, org.bukkit.configuration.Configuration config) {
        return lent() && config.getBoolean("donjons.classes-pretees-payantes", true) ? 2 << d.ordinal() : 0;
    }

    /** Un vrai diamant, sans rien de spécial dessus. */
    private static boolean diamond(ItemStack i) {
        return i != null && i.getType() == Material.DIAMOND && !i.hasItemMeta();
    }

    /** Ses diamants, dans son sac (pas dans son armure ni au curseur). */
    public static int diamonds(Player p) {
        int n = 0;
        for (ItemStack i : p.getInventory().getStorageContents()) {
            if (diamond(i)) {
                n += i.getAmount();
            }
        }
        return n;
    }

    /** Lui prend {@code n} diamants ; faux (et rien de pris) s'il n'en a pas assez. */
    public static boolean takeDiamonds(Player p, int n) {
        if (diamonds(p) < n) {
            return false;
        }
        ItemStack[] all = p.getInventory().getStorageContents();
        for (int i = 0; i < all.length && n > 0; i++) {
            if (diamond(all[i])) {
                int take = Math.min(n, all[i].getAmount());
                n -= take;
                all[i] = all[i].getAmount() == take ? null : all[i].asQuantity(all[i].getAmount() - take);
            }
        }
        p.getInventory().setStorageContents(all);
        return true;
    }
}
