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
    CHOUETTE("Chouette", 1000, 0.72f, "Elle vole près de ton épaule."),
    RENARD("Renard", 1200, 0.92f, "Il trotte à côté de toi."),
    GOLEM("Mini-golem", 1500, 0.72f, "Il te suit partout, à son rythme."),
    DRAGONNET("Dragonnet", 2500, 0.78f, "Il bat des ailes au-dessus de ton épaule."),
    /** Il ne s'achète pas : le vrai le laisse à ceux qui l'ont vaincu. */
    ARPENTEUR("Mini-Arpenteur", 0, 0.62f, "Bats l'Arpenteur Spectral, au rituel ou au bout d'un donjon."),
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
    /** Une phrase sur lui (compagnons), et sa taille en jeu. */
    public final String about;
    private final float size;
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
        this.about = null;
        this.size = 1;
    }

    /** Un compagnon 3D animé (son modèle : {@code pet_<nom>} ; sa case : {@code objet/compagnon_<nom>}). */
    Cosmetic(String label, int price, float size, String about) {
        this.label = label;
        this.slot = Slot.PET;
        this.price = price;
        this.model = "objet/compagnon_" + name().toLowerCase(Locale.ROOT) + "/root";
        this.icon = null;
        this.particle = null;
        this.about = about;
        this.size = size;
    }

    Cosmetic(String label, Slot slot, int price, Material icon, Particle particle) {
        this.label = label;
        this.slot = slot;
        this.price = price;
        this.model = null;
        this.icon = icon;
        this.particle = particle;
        this.about = null;
        this.size = 1;
    }

    /** Porté comme un chapeau (vu à la place du casque) plutôt qu'en objet qui suit le joueur. */
    public boolean worn() {
        return this == HAT || this == CROWN;
    }

    public boolean trail() {
        return slot == Slot.TRAIL;
    }

    /** Le modèle animé de ce compagnon, ou null (la lanterne n'est qu'un objet qui flotte). */
    public String rig() {
        return about == null ? null : "pet_" + name().toLowerCase(Locale.ROOT);
    }

    public float size() {
        return size;
    }

    /** Il se gagne en jeu, il ne s'achète pas. */
    public boolean earned() {
        return price == 0;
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
