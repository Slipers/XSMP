package fr.slipers.xsmp.cosmetic;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Locale;

/** Les cosmétiques (modèles du pack, dossier {@code assets/xsmp/models/item}). Un seul par emplacement. */
public enum Cosmetic {
    HAT("Haut-de-forme", Slot.HEAD, 300, "chapeau_haut_de_forme"),
    CROWN("Couronne royale", Slot.HEAD, 900, "couronne_royale"),
    HALO("Auréole lumineuse", Slot.HEAD, 500, "aureole"),
    WINGS("Ailes de dragon", Slot.BACK, 1200, "aile_dragon_droite", "aile_dragon_gauche"),
    SWORDS("Épées croisées", Slot.BACK, 600, "epees_croisees"),
    LANTERN("Lanterne-luciole", Slot.PET, 800, "lanterne_luciole");

    public enum Slot {
        HEAD("tête"), BACK("dos"), PET("compagnon");

        public final String label;

        Slot(String label) {
            this.label = label;
        }
    }

    public final String label;
    public final Slot slot;
    public final int price;
    /** Modèle(s) du pack : les ailes en ont deux (droite, gauche). */
    public final String[] models;

    Cosmetic(String label, Slot slot, int price, String... models) {
        this.label = label;
        this.slot = slot;
        this.price = price;
        this.models = models;
    }

    /** Porté comme un chapeau (vu par les autres à la place du casque) plutôt qu'en objet qui suit le joueur. */
    public boolean worn() {
        return this == HAT || this == CROWN;
    }

    public ItemStack item() {
        return item(0);
    }

    public ItemStack item(int model) {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        meta.setItemModel(new NamespacedKey("xsmp", models[model]));
        meta.itemName(fr.slipers.xsmp.util.Text.mm("<white>" + label));
        meta.setMaxStackSize(1);
        stack.setItemMeta(meta);
        return stack;
    }

    public static Cosmetic parse(String s) {
        if (s == null) {
            return null;
        }
        try {
            return valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
