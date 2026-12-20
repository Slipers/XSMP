package fr.slipers.xsmp.duel;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Le kit qu'un joueur compose lui-même (atelier du menu Jouer). Rangé comme les autres kits ({@link Kit}) : 0-8 la
 * barre, 9-35 le sac, 36-39 l'armure (bottes d'abord), 40 la seconde main. Il se garde en texte, avec seulement des
 * objets du catalogue, dans leurs limites : rien d'autre ne peut entrer dans un duel.
 */
public final class CustomKit {

    public enum Category {
        WEAPONS("Armes"), RANGED("Distance"), ARMOR("Armure"), HEAL("Soins"), POTIONS("Potions"), BLOCKS("Blocs");

        public final String label;

        Category(String label) {
            this.label = label;
        }
    }

    /**
     * Un objet du catalogue.
     *
     * @param key   matière, ou {@code potion/<type>} et {@code splash/<type>}
     * @param def   quantité posée d'un clic
     * @param max   quantité la plus grande dans une case
     * @param slot  case d'armure (36-39), ou -1
     * @param enchants enchantements possibles et niveau le plus haut
     */
    public record Thing(String key, String label, Category category, int def, int max, int slot, Map<String, Integer> enchants) {

        Material material() {
            int i = key.indexOf('/');
            return i < 0 ? Material.valueOf(key.toUpperCase(Locale.ROOT))
                    : key.startsWith("splash") ? Material.SPLASH_POTION : Material.POTION;
        }

        PotionType potion() {
            int i = key.indexOf('/');
            return i < 0 ? null : PotionType.valueOf(key.substring(i + 1).toUpperCase(Locale.ROOT));
        }

        /** L'objet, incassable, avec ces enchantements. */
        public ItemStack stack(int amount, Map<String, Integer> levels) {
            ItemStack it = new ItemStack(material(), amount);
            ItemMeta meta = it.getItemMeta();
            if (meta == null) {
                return it;
            }
            if (meta instanceof PotionMeta pm && potion() != null) {
                pm.setBasePotionType(potion());
            }
            levels.forEach((k, level) -> {
                Enchantment e = enchantment(k);
                if (e != null) {
                    meta.addEnchant(e, level, true);
                }
            });
            if (it.getType().getMaxDurability() > 0) {
                meta.setUnbreakable(true);
            }
            it.setItemMeta(meta);
            return it;
        }
    }

    /** Ce qu'il y a dans une case. */
    public static final class Piece {
        public final Thing thing;
        private int amount;
        private final Map<String, Integer> levels = new LinkedHashMap<>();

        Piece(Thing thing, int amount) {
            this.thing = thing;
            this.amount = clamp(amount, 1, thing.max());
        }

        public int amount() {
            return amount;
        }

        public int level(String enchant) {
            return levels.getOrDefault(enchant, 0);
        }

        public ItemStack stack() {
            return thing.stack(amount, levels);
        }

        Piece copy() {
            Piece p = new Piece(thing, amount);
            p.levels.putAll(levels);
            return p;
        }
    }

    private static final Map<String, Thing> CATALOGUE = new LinkedHashMap<>();
    private static final Map<String, String> ENCHANT_NAMES = new LinkedHashMap<>();
    /** Enchantements qui ne vont pas ensemble, comme dans le jeu. */
    private static final List<Set<String>> EXCLUSIVE = List.of(
            Set.of("protection", "blast_protection", "projectile_protection", "fire_protection"),
            Set.of("density", "breach"), Set.of("multishot", "piercing"));

    static {
        String[][] names = {{"sharpness", "Tranchant"}, {"fire_aspect", "Aura de feu"}, {"knockback", "Recul"}, {"sweeping_edge", "Affilage"},
                {"density", "Densité"}, {"breach", "Brèche"}, {"wind_burst", "Rafale de vent"}, {"loyalty", "Loyauté"}, {"lunge", "Ruée"},
                {"power", "Puissance"}, {"punch", "Frappe"}, {"flame", "Flamme"}, {"infinity", "Infinité"}, {"quick_charge", "Charge rapide"},
                {"multishot", "Tir multiple"}, {"piercing", "Perforation"}, {"protection", "Protection"}, {"blast_protection", "Anti-explosion"},
                {"projectile_protection", "Anti-projectiles"}, {"fire_protection", "Anti-feu"}, {"thorns", "Épines"},
                {"feather_falling", "Chute amortie"}, {"efficiency", "Efficacité"}};
        for (String[] n : names) {
            ENCHANT_NAMES.put(n[0], n[1]);
        }
        String sword = "sharpness:5,fire_aspect:2,knockback:2,sweeping_edge:3";
        String spear = "sharpness:5,lunge:3,fire_aspect:2,knockback:2";
        add(Category.WEAPONS, "netherite_sword", "Épée en netherite", 1, 1, sword);
        add(Category.WEAPONS, "diamond_sword", "Épée en diamant", 1, 1, sword);
        add(Category.WEAPONS, "iron_sword", "Épée en fer", 1, 1, sword);
        add(Category.WEAPONS, "stone_sword", "Épée en pierre", 1, 1, sword);
        add(Category.WEAPONS, "wooden_sword", "Épée en bois", 1, 1, sword);
        add(Category.WEAPONS, "mace", "Masse", 1, 1, "density:5,breach:4,wind_burst:3,fire_aspect:2");
        add(Category.WEAPONS, "netherite_axe", "Hache en netherite", 1, 1, "sharpness:5");
        add(Category.WEAPONS, "diamond_axe", "Hache en diamant", 1, 1, "sharpness:5");
        add(Category.WEAPONS, "iron_axe", "Hache en fer", 1, 1, "sharpness:5");
        add(Category.WEAPONS, "netherite_spear", "Lance en netherite", 1, 1, spear);
        add(Category.WEAPONS, "diamond_spear", "Lance en diamant", 1, 1, spear);
        add(Category.WEAPONS, "iron_spear", "Lance en fer", 1, 1, spear);
        add(Category.WEAPONS, "trident", "Trident", 1, 1, "loyalty:3");
        add(Category.WEAPONS, "shield", "Bouclier", 1, 1, "");

        add(Category.RANGED, "bow", "Arc", 1, 1, "power:5,punch:2,flame:1,infinity:1");
        add(Category.RANGED, "crossbow", "Arbalète", 1, 1, "quick_charge:3,multishot:1,piercing:4");
        add(Category.RANGED, "arrow", "Flèches", 32, 64, "");
        add(Category.RANGED, "spectral_arrow", "Flèches spectrales", 16, 64, "");
        add(Category.RANGED, "ender_pearl", "Perles de l'Ender", 8, 16, "");
        add(Category.RANGED, "wind_charge", "Charges de vent", 32, 64, "");
        add(Category.RANGED, "snowball", "Boules de neige", 16, 16, "");
        add(Category.RANGED, "fishing_rod", "Canne à pêche", 1, 1, "");

        String[][] tiers = {{"netherite", "en netherite"}, {"diamond", "en diamant"}, {"iron", "en fer"}, {"golden", "en or"},
                {"chainmail", "en mailles"}, {"leather", "en cuir"}};
        String[][] parts = {{"helmet", "Casque", "39"}, {"chestplate", "Plastron", "38"}, {"leggings", "Jambières", "37"}, {"boots", "Bottes", "36"}};
        for (String[] p : parts) {
            for (String[] t : tiers) {
                add(new Thing(t[0] + "_" + p[0], p[1] + " " + t[1], Category.ARMOR, 1, 1, Integer.parseInt(p[2]),
                        spec("protection:4,blast_protection:4,projectile_protection:4,fire_protection:4,thorns:3"
                                + (p[0].equals("boots") ? ",feather_falling:4" : ""))));
            }
        }

        add(Category.HEAL, "golden_apple", "Pommes dorées", 8, 64, "");
        add(Category.HEAL, "enchanted_golden_apple", "Pommes dorées enchantées", 1, 8, "");
        add(Category.HEAL, "totem_of_undying", "Totem d'immortalité", 1, 1, "");
        add(Category.HEAL, "mushroom_stew", "Soupe (3,5 cœurs d'un clic)", 1, 1, "");
        add(Category.HEAL, "splash/strong_healing", "Soin II à lancer", 1, 1, "");
        add(Category.HEAL, "splash/strong_regeneration", "Régénération II à lancer", 1, 1, "");
        add(Category.HEAL, "potion/strong_healing", "Soin II à boire", 1, 1, "");
        add(Category.HEAL, "potion/strong_regeneration", "Régénération II à boire", 1, 1, "");

        add(Category.POTIONS, "potion/strong_swiftness", "Rapidité II", 1, 1, "");
        add(Category.POTIONS, "potion/strong_strength", "Force II", 1, 1, "");
        add(Category.POTIONS, "potion/long_fire_resistance", "Résistance au feu", 1, 1, "");
        add(Category.POTIONS, "potion/strong_leaping", "Saut II", 1, 1, "");
        add(Category.POTIONS, "potion/long_slow_falling", "Chute lente", 1, 1, "");
        add(Category.POTIONS, "potion/strong_turtle_master", "Maître tortue II", 1, 1, "");
        add(Category.POTIONS, "splash/strong_swiftness", "Rapidité II à lancer", 1, 1, "");
        add(Category.POTIONS, "splash/strong_strength", "Force II à lancer", 1, 1, "");
        add(Category.POTIONS, "splash/strong_harming", "Dégâts II à lancer", 1, 1, "");
        add(Category.POTIONS, "splash/strong_poison", "Poison II à lancer", 1, 1, "");
        add(Category.POTIONS, "splash/long_weakness", "Faiblesse à lancer", 1, 1, "");
        add(Category.POTIONS, "splash/strong_slowness", "Lenteur IV à lancer", 1, 1, "");
        add(Category.POTIONS, "milk_bucket", "Seau de lait", 1, 1, "");

        add(Category.BLOCKS, "cobblestone", "Pierres", 64, 64, "");
        add(Category.BLOCKS, "oak_planks", "Planches", 64, 64, "");
        add(Category.BLOCKS, "obsidian", "Obsidienne", 64, 64, "");
        add(Category.BLOCKS, "end_crystal", "Cristaux de l'End", 64, 64, "");
        add(Category.BLOCKS, "cobweb", "Toiles d'araignée", 16, 64, "");
        add(Category.BLOCKS, "water_bucket", "Seau d'eau", 1, 1, "");
        add(Category.BLOCKS, "lava_bucket", "Seau de lave", 1, 1, "");
        add(Category.BLOCKS, "netherite_pickaxe", "Pioche en netherite", 1, 1, "efficiency:5");
        add(Category.BLOCKS, "diamond_pickaxe", "Pioche en diamant", 1, 1, "efficiency:5");
    }

    private static void add(Category c, String key, String label, int def, int max, String enchants) {
        add(new Thing(key, label, c, def, max, -1, spec(enchants)));
    }

    private static void add(Thing t) {
        CATALOGUE.put(t.key(), t);
    }

    private static Map<String, Integer> spec(String s) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (String one : s.split(",")) {
            String[] kv = one.split(":");
            if (kv.length == 2) {
                m.put(kv[0], Integer.parseInt(kv[1]));
            }
        }
        return java.util.Collections.unmodifiableMap(m);
    }

    public static List<Thing> things(Category c) {
        return CATALOGUE.values().stream().filter(t -> t.category() == c).toList();
    }

    public static Thing thing(String key) {
        return CATALOGUE.get(key);
    }

    public static String enchantName(String key) {
        return ENCHANT_NAMES.getOrDefault(key, key);
    }

    private static Enchantment enchantment(String key) {
        return RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT).get(NamespacedKey.minecraft(key));
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    // ───────────────────────────── Contenu ─────────────────────────────

    private final Piece[] slots = new Piece[Kit.SIZE];

    public Piece get(int slot) {
        return slots[slot];
    }

    public boolean isEmpty() {
        for (Piece p : slots) {
            if (p != null) {
                return false;
            }
        }
        return true;
    }

    /** Cet objet peut-il aller dans cette case ? L'armure à sa place, et rien d'autre sur soi. */
    public static boolean fits(Thing t, int slot) {
        return slot >= 0 && slot < Kit.SIZE && (slot >= 36 && slot < 40 ? t.slot() == slot : t.slot() < 0);
    }

    /**
     * Pose un objet dans cette case ; une pièce d'armure va d'elle-même à sa place, le reste dans la première case libre
     * si celle-ci est une case d'armure. Renvoie la case remplie, ou -1 s'il n'y a plus de place.
     */
    public int put(int slot, Thing t) {
        int to = t.slot() >= 0 ? t.slot() : fits(t, slot) ? slot : nextFree(0);
        if (to >= 0) {
            slots[to] = new Piece(t, t.def());
        }
        return to;
    }

    /** Première case libre de la barre puis du sac, à partir de celle-ci (en revenant au début) ; -1 : plein. */
    public int nextFree(int from) {
        int start = from < 0 || from >= 36 ? 0 : from;
        for (int i = 0; i < 36; i++) {
            int s = (start + i) % 36;
            if (slots[s] == null) {
                return s;
            }
        }
        return -1;
    }

    public void clear(int slot) {
        slots[slot] = null;
    }

    public void clear() {
        java.util.Arrays.fill(slots, null);
    }

    /** Échange deux cases. Faux si l'un des objets ne peut pas aller dans l'autre case. */
    public boolean swap(int a, int b) {
        if (slots[a] != null && !fits(slots[a].thing, b) || slots[b] != null && !fits(slots[b].thing, a)) {
            return false;
        }
        Piece p = slots[a];
        slots[a] = slots[b];
        slots[b] = p;
        return true;
    }

    public void amount(int slot, int amount) {
        Piece p = slots[slot];
        if (p != null) {
            p.amount = clamp(amount, 1, p.thing.max());
        }
    }

    /** Niveau d'un enchantement (0 : aucun) ; ceux qui ne vont pas avec lui sont retirés. */
    public void level(int slot, String enchant, int level) {
        Piece p = slots[slot];
        Integer max = p == null ? null : p.thing.enchants().get(enchant);
        if (max == null) {
            return;
        }
        int l = clamp(level, 0, max);
        if (l == 0) {
            p.levels.remove(enchant);
            return;
        }
        for (Set<String> group : EXCLUSIVE) {
            if (group.contains(enchant)) {
                p.levels.keySet().removeIf(k -> !k.equals(enchant) && group.contains(k));
            }
        }
        p.levels.put(enchant, l);
    }

    public CustomKit copy() {
        CustomKit c = new CustomKit();
        c.copyFrom(this);
        return c;
    }

    /** Devient une copie de celui-là. */
    public void copyFrom(CustomKit other) {
        for (int i = 0; i < slots.length; i++) {
            slots[i] = other.slots[i] == null ? null : other.slots[i].copy();
        }
    }

    /** Les objets, neufs, pour une manche. */
    public ItemStack[] items() {
        ItemStack[] out = new ItemStack[Kit.SIZE];
        for (int i = 0; i < slots.length; i++) {
            out[i] = slots[i] == null ? null : slots[i].stack();
        }
        return out;
    }

    /** Un kit existant, pour partir de lui. */
    public static CustomKit from(ItemStack[] items) {
        CustomKit c = new CustomKit();
        for (int i = 0; i < Math.min(items.length, Kit.SIZE); i++) {
            ItemStack it = items[i];
            if (it == null || it.isEmpty()) {
                continue;
            }
            String key = it.getType().name().toLowerCase(Locale.ROOT);
            if (it.getItemMeta() instanceof PotionMeta pm && pm.getBasePotionType() != null) {
                key = (it.getType() == Material.SPLASH_POTION ? "splash/" : "potion/") + pm.getBasePotionType().name().toLowerCase(Locale.ROOT);
            }
            Thing t = thing(key);
            if (t == null || !fits(t, i)) {
                continue;
            }
            c.slots[i] = new Piece(t, it.getAmount());
            for (Map.Entry<Enchantment, Integer> e : it.getEnchantments().entrySet()) {
                c.level(i, e.getKey().getKey().getKey(), e.getValue());
            }
        }
        return c;
    }

    // ───────────────────────────── Texte ─────────────────────────────

    /** « case=objet*quantité+enchantement:niveau,… », une case par « | ». */
    @Override
    public String toString() {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < slots.length; i++) {
            Piece p = slots[i];
            if (p == null) {
                continue;
            }
            StringBuilder b = new StringBuilder().append(i).append('=').append(p.thing.key()).append('*').append(p.amount);
            String sep = "+";
            for (Map.Entry<String, Integer> e : p.levels.entrySet()) {
                b.append(sep).append(e.getKey()).append(':').append(e.getValue());
                sep = ",";
            }
            out.add(b.toString());
        }
        return String.join("|", out);
    }

    /** L'inverse de {@link #toString()} ; ce qui n'est pas dans le catalogue, ou à une mauvaise place, est laissé de côté. */
    public static CustomKit parse(String s) {
        CustomKit c = new CustomKit();
        if (s == null || s.isBlank()) {
            return c;
        }
        for (String one : s.split("\\|")) {
            try {
                int eq = one.indexOf('=');
                int star = one.indexOf('*');
                int plus = one.indexOf('+');
                int slot = Integer.parseInt(one.substring(0, eq).trim());
                Thing t = thing(one.substring(eq + 1, star));
                if (t == null || !fits(t, slot)) {
                    continue;
                }
                c.slots[slot] = new Piece(t, Integer.parseInt(plus < 0 ? one.substring(star + 1) : one.substring(star + 1, plus)));
                if (plus >= 0) {
                    spec(one.substring(plus + 1)).forEach((k, v) -> c.level(slot, k, v));
                }
            } catch (RuntimeException ignored) {
                // case illisible (fichier modifié à la main) : vide
            }
        }
        return c;
    }
}
