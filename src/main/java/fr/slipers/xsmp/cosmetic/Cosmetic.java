package fr.slipers.xsmp.cosmetic;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.Locale;

/**
 * Les cosmétiques. Les tenues sont des modèles du pack (dossier {@code assets/xsmp/models/item}) ; les traînées, des
 * particules derrière le joueur quand il court. Un seul par emplacement.
 */
public enum Cosmetic {
    HAT("Haut-de-forme", Slot.HEAD, 300, "chapeau_haut_de_forme"),
    CROWN("Couronne royale", Slot.HEAD, 900, "couronne_royale"),
    HALO("Auréole lumineuse", Slot.HEAD, 500, "aureole"),
    LANTERN("Lanterne-luciole", Slot.PET, 800, "lanterne_luciole"),
    PETALS("Pétales de cerisier", Slot.TRAIL, 400, Material.PINK_PETALS, Particle.CHERRY_LEAVES),
    SNOW("Flocons de neige", Slot.TRAIL, 400, Material.SNOWBALL, Particle.SNOWFLAKE),
    SPARKS("Étincelles", Slot.TRAIL, 600, Material.FIREWORK_STAR, Particle.FIREWORK),
    SOUL("Flammes d'âme", Slot.TRAIL, 700, Material.SOUL_TORCH, Particle.SOUL_FIRE_FLAME);

    public enum Slot {
        HEAD("tête"), PET("compagnon"), TRAIL("traînée");

        public final String label;

        Slot(String label) {
            this.label = label;
        }
    }

    /** Les cosmétiques retirés du jeu, avec leur prix : remboursés à ceux qui les avaient achetés. */
    public static final java.util.Map<String, Integer> REMOVED = java.util.Map.of("WINGS", 1200, "SWORDS", 600);

    /** Marque des objets de la tenue montrés à la place de l'armure (jamais de vrais objets). */
    public static final NamespacedKey FAKE = new NamespacedKey("xsmp", "cosmetique");

    public final String label;
    public final Slot slot;
    public final int price;
    /** Modèle du pack (tenues), ou icône du jeu et particule (traînées). */
    private final String model;
    private final Material icon;
    public final Particle particle;

    Cosmetic(String label, Slot slot, int price, String model) {
        this.label = label;
        this.slot = slot;
        this.price = price;
        this.model = model;
        this.icon = null;
        this.particle = null;
    }

    Cosmetic(String label, Slot slot, int price, Material icon, Particle particle) {
        this.label = label;
        this.slot = slot;
        this.price = price;
        this.model = null;
        this.icon = icon;
        this.particle = particle;
    }

    /** Porté comme un chapeau (vu à la place du casque) plutôt qu'en objet qui suit le joueur. */
    public boolean worn() {
        return this == HAT || this == CROWN;
    }

    public boolean trail() {
        return slot == Slot.TRAIL;
    }

    /** Son objet : le modèle du pack, ou l'icône d'une traînée. Marqué : jamais un vrai objet (voir {@link #FAKE}). */
    public ItemStack item() {
        ItemStack stack = new ItemStack(icon != null ? icon : Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        if (model != null) {
            meta.setItemModel(new NamespacedKey("xsmp", model));
        }
        meta.itemName(fr.slipers.xsmp.util.Text.mm("<white>" + label));
        meta.setMaxStackSize(1);
        meta.getPersistentDataContainer().set(FAKE, PersistentDataType.BYTE, (byte) 1);
        stack.setItemMeta(meta);
        return stack;
    }

    public static boolean fake(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.hasItemMeta()
                && stack.getItemMeta().getPersistentDataContainer().has(FAKE, PersistentDataType.BYTE);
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
