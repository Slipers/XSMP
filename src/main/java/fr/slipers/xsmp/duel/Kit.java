package fr.slipers.xsmp.duel;

import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionType;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Les kits des duels, en quatre groupes. Le contenu est rangé comme un inventaire de joueur : 0-8 la barre, 9-35 le
 * sac, 36-39 l'armure (bottes, jambières, plastron, casque), 40 la seconde main. Tout est incassable.
 */
public enum Kit {
    SWORD("epee", "Épée", Group.CLASSIC, Material.DIAMOND_SWORD, "Armure et épée en diamant, quelques pommes d'or."),
    AXE("hache", "Hache et bouclier", Group.CLASSIC, Material.DIAMOND_AXE, "Hache pour casser les boucliers, épée, bouclier."),
    BOW("arc", "Arc", Group.CLASSIC, Material.BOW, "Arc Puissance II à l'infini, armure en fer."),
    UHC("uhc", "UHC", Group.SURVIVAL, Material.GOLDEN_APPLE, "Pas de régénération naturelle : pommes d'or, seaux, blocs."),
    POTIONS("potions", "Netherite et potions", Group.SURVIVAL, Material.SPLASH_POTION, "Netherite enchantée, potions de soin à lancer."),
    CRYSTAL("crystal", "Crystal", Group.TECHNICAL, Material.END_CRYSTAL, "Obsidienne, cristaux de l'End et totems."),
    MACE("masse", "Masse et vent", Group.TECHNICAL, Material.MACE, "Masse Densité III et charges de vent."),
    SUMO("sumo", "Sumo", Group.FUN, Material.SLIME_BALL, "Pousse l'autre hors de la plateforme. Pas de dégâts."),
    BOXING("boxe", "Boxe", Group.FUN, Material.LEATHER, "Le premier à 100 coups gagne. Pas de dégâts."),
    RANDOM("hasard", "Stuff au hasard", Group.FUN, Material.ENDER_EYE, "Un stuff tiré au sort à chaque manche, le même pour tous."),
    SPEAR("lance", "Lance", Group.TECHNICAL, Material.DIAMOND_SPEAR, "Lance à ruée et bouclier : frappe de loin, fonce sur l'autre."),
    SOUP("soupe", "Soupe", Group.CLASSIC, Material.MUSHROOM_STEW, "Clic droit sur une soupe : 3,5 cœurs d'un coup. Pas de régénération."),
    WEB("toiles", "Toiles", Group.SURVIVAL, Material.COBWEB, "Toiles d'araignée, seau d'eau et perles : piège l'autre."),
    /** Le combat d'avant la 1.9 : pas de temps de recharge entre les coups, pas de bouclier. */
    RETRO("retro", "Rétro 1.8", Group.CLASSIC, Material.GOLDEN_SWORD, "Comme en 1.8 : pas de temps de recharge, clique vite. Canne à pêche, pas de bouclier."),
    /** Le kit qu'un joueur compose lui-même ({@link CustomKit}) : les deux adversaires se battent avec. */
    CUSTOM("perso", "Kit perso", Group.OWN, Material.SMITHING_TABLE, "Le kit que tu composes toi-même : ton adversaire se bat avec le même."),
    /** Duel à enjeu : chacun se bat avec une copie de son inventaire du SMP (jamais dans les listes de kits). */
    STAKE("stuff", "Stuff du SMP", Group.FUN, Material.NETHERITE_CHESTPLATE, "Ton inventaire du SMP (une copie) et une mise : le gagnant prend tout.");

    public enum Group {
        CLASSIC("Classiques"), SURVIVAL("Survie"), TECHNICAL("Techniques"), FUN("Fun"), OWN("À toi");

        public final String label;

        Group(String label) {
            this.label = label;
        }
    }

    public static final int SIZE = 41;
    /** Emplacements qu'on peut changer dans l'éditeur (pas l'armure). */
    public static final int OFFHAND = 40;

    public final String key;
    public final String label;
    public final Group group;
    public final Material icon;
    public final String description;

    Kit(String key, String label, Group group, Material icon, String description) {
        this.key = key;
        this.label = label;
        this.group = group;
        this.icon = icon;
        this.description = description;
    }

    /** Poser et casser des blocs (seulement ceux posés pendant le duel). */
    public boolean build() {
        return this == UHC || this == CRYSTAL || this == WEB || this == CUSTOM || this == STAKE;
    }

    /** Le kit des duels à enjeu (le stuff du SMP). */
    public boolean stake() {
        return this == STAKE;
    }

    /** Le kit composé par le joueur. */
    public boolean custom() {
        return this == CUSTOM;
    }

    /** Les kits de la file d'attente et du classement : les mêmes pour tout le monde. */
    public static java.util.List<Kit> ranked() {
        java.util.List<Kit> list = playable();
        list.remove(CUSTOM);
        return list;
    }

    /** Les kits qu'on choisit (menus, défis, bots) : tous sauf celui des duels à enjeu. */
    public static java.util.List<Kit> playable() {
        java.util.List<Kit> list = new java.util.ArrayList<>(java.util.List.of(values()));
        list.remove(STAKE);
        return list;
    }

    /** Régénération naturelle de la vie. */
    public boolean regen() {
        return this != UHC && this != SOUP;
    }

    /** Pas de dégâts, seulement le recul (sumo, boxe). */
    public boolean noDamage() {
        return this == SUMO || this == BOXING;
    }

    /** Possible en 2 contre 2. */
    public boolean teams() {
        return this != SUMO && this != BOXING && this != CUSTOM && this != STAKE;
    }

    /** Rangement modifiable dans l'éditeur de kit. */
    public boolean editable() {
        return this != SUMO && this != BOXING && this != RANDOM && this != CUSTOM && this != STAKE;
    }

    public static Kit parse(String s) {
        if (s == null) {
            return null;
        }
        String n = simplify(s);
        for (Kit k : values()) {
            if (k.key.equals(n) || simplify(k.label).equals(n) || k.name().toLowerCase(Locale.ROOT).equals(n)) {
                return k;
            }
        }
        return switch (n) {
            case "sword", "epees" -> SWORD;
            case "smp", "survie", "monstuff" -> STAKE;
            case "axe", "bouclier" -> AXE;
            case "bow", "arcs" -> BOW;
            case "potion", "nodebuff", "netherite" -> POTIONS;
            case "cristal", "crystals" -> CRYSTAL;
            case "mace", "vent" -> MACE;
            case "boxing" -> BOXING;
            case "random", "aleatoire" -> RANDOM;
            case "spear", "lances" -> SPEAR;
            case "soup", "soupes" -> SOUP;
            case "web", "cobweb", "toile" -> WEB;
            case "custom", "personnalise", "monkit" -> CUSTOM;
            case "18", "1.8", "oldpvp", "old", "classique18" -> RETRO;
            default -> null;
        };
    }

    private static String simplify(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    // ───────────────────────────── Contenu ─────────────────────────────

    /** Contenu par défaut ({@code seed} : tirage du kit au hasard, le même pour tous les joueurs d'une manche). */
    public ItemStack[] contents(long seed) {
        ItemStack[] c = new ItemStack[SIZE];
        switch (this) {
            case SWORD -> {
                armor(c, "DIAMOND", ench(Enchantment.PROTECTION, 1));
                c[0] = item(Material.DIAMOND_SWORD, 1, ench(Enchantment.SHARPNESS, 1));
                c[1] = item(Material.GOLDEN_APPLE, 4);
            }
            case RETRO -> {
                armor(c, "DIAMOND", ench(Enchantment.PROTECTION, 1));
                c[0] = item(Material.DIAMOND_SWORD, 1, ench(Enchantment.SHARPNESS, 1));
                c[1] = item(Material.FISHING_ROD, 1);
                c[2] = item(Material.BOW, 1, ench(Enchantment.POWER, 1));
                c[3] = item(Material.GOLDEN_APPLE, 6);
                c[9] = item(Material.ARROW, 16);
            }
            case AXE -> {
                armor(c, "DIAMOND", ench(Enchantment.PROTECTION, 1));
                c[0] = item(Material.DIAMOND_AXE, 1, ench(Enchantment.SHARPNESS, 1));
                c[1] = item(Material.DIAMOND_SWORD, 1, ench(Enchantment.SHARPNESS, 1));
                c[2] = item(Material.GOLDEN_APPLE, 4);
                c[OFFHAND] = item(Material.SHIELD, 1);
            }
            case BOW -> {
                armor(c, "IRON", ench(Enchantment.PROJECTILE_PROTECTION, 1));
                c[0] = item(Material.BOW, 1, ench(Enchantment.POWER, 2), ench(Enchantment.PUNCH, 1), ench(Enchantment.INFINITY, 1));
                c[1] = item(Material.WOODEN_SWORD, 1);
                c[2] = item(Material.GOLDEN_APPLE, 3);
                c[9] = item(Material.ARROW, 1);
            }
            case UHC -> {
                armor(c, "DIAMOND", ench(Enchantment.PROTECTION, 2));
                c[0] = item(Material.DIAMOND_SWORD, 1, ench(Enchantment.SHARPNESS, 2));
                c[1] = item(Material.FISHING_ROD, 1);
                c[2] = item(Material.BOW, 1, ench(Enchantment.POWER, 1));
                c[3] = item(Material.GOLDEN_APPLE, 6);
                c[4] = item(Material.WATER_BUCKET, 1);
                c[5] = item(Material.LAVA_BUCKET, 1);
                c[6] = item(Material.COBBLESTONE, 64);
                c[7] = item(Material.OAK_PLANKS, 64);
                c[8] = item(Material.DIAMOND_AXE, 1);
                c[9] = item(Material.ARROW, 32);
                c[10] = item(Material.WATER_BUCKET, 1);
                c[11] = item(Material.LAVA_BUCKET, 1);
                c[12] = item(Material.DIAMOND_PICKAXE, 1, ench(Enchantment.EFFICIENCY, 3));
                c[13] = item(Material.COBBLESTONE, 64);
            }
            case POTIONS -> {
                armor(c, "NETHERITE", ench(Enchantment.PROTECTION, 4));
                c[0] = item(Material.NETHERITE_SWORD, 1, ench(Enchantment.SHARPNESS, 5), ench(Enchantment.FIRE_ASPECT, 2));
                c[1] = item(Material.ENDER_PEARL, 16);
                c[2] = potion(Material.POTION, PotionType.STRONG_SWIFTNESS);
                c[3] = potion(Material.POTION, PotionType.LONG_FIRE_RESISTANCE);
                c[17] = potion(Material.POTION, PotionType.STRONG_SWIFTNESS);
                c[26] = potion(Material.POTION, PotionType.STRONG_SWIFTNESS);
                for (int i = 4; i <= 35; i++) {
                    if (c[i] == null) {
                        c[i] = potion(Material.SPLASH_POTION, PotionType.STRONG_HEALING);
                    }
                }
            }
            case CRYSTAL -> {
                armor(c, "NETHERITE", ench(Enchantment.PROTECTION, 4));
                c[37] = item(Material.NETHERITE_LEGGINGS, 1, ench(Enchantment.BLAST_PROTECTION, 4));
                c[0] = item(Material.NETHERITE_SWORD, 1, ench(Enchantment.SHARPNESS, 5));
                c[1] = item(Material.END_CRYSTAL, 64);
                c[2] = item(Material.OBSIDIAN, 64);
                c[3] = item(Material.GOLDEN_APPLE, 32);
                c[4] = item(Material.ENDER_PEARL, 16);
                c[5] = item(Material.NETHERITE_PICKAXE, 1, ench(Enchantment.EFFICIENCY, 5));
                c[8] = item(Material.TOTEM_OF_UNDYING, 1);
                c[9] = item(Material.TOTEM_OF_UNDYING, 1);
                c[10] = item(Material.TOTEM_OF_UNDYING, 1);
                c[11] = item(Material.END_CRYSTAL, 64);
                c[12] = item(Material.OBSIDIAN, 64);
                c[OFFHAND] = item(Material.TOTEM_OF_UNDYING, 1);
            }
            case MACE -> {
                armor(c, "DIAMOND", ench(Enchantment.PROTECTION, 3));
                c[36] = item(Material.DIAMOND_BOOTS, 1, ench(Enchantment.PROTECTION, 3), ench(Enchantment.FEATHER_FALLING, 4));
                c[0] = item(Material.MACE, 1, ench(Enchantment.DENSITY, 3), ench(Enchantment.WIND_BURST, 1));
                c[1] = item(Material.DIAMOND_SWORD, 1, ench(Enchantment.SHARPNESS, 3));
                c[2] = item(Material.WIND_CHARGE, 64);
                c[3] = item(Material.GOLDEN_APPLE, 8);
                c[4] = item(Material.ENDER_PEARL, 8);
            }
            case SUMO -> {
                // Rien : à mains nues
            }
            case BOXING -> c[0] = item(Material.DIAMOND_SWORD, 1);
            case SPEAR -> {
                armor(c, "DIAMOND", ench(Enchantment.PROTECTION, 1));
                c[0] = item(Material.DIAMOND_SPEAR, 1, ench(Enchantment.SHARPNESS, 2), ench(Enchantment.LUNGE, 2));
                c[1] = item(Material.GOLDEN_APPLE, 5);
                c[2] = item(Material.WIND_CHARGE, 8);
                c[OFFHAND] = item(Material.SHIELD, 1);
            }
            case SOUP -> {
                armor(c, "IRON");
                c[0] = item(Material.DIAMOND_SWORD, 1, ench(Enchantment.SHARPNESS, 1));
                for (int i = 1; i <= 26; i++) {
                    c[i] = item(Material.MUSHROOM_STEW, 1);
                }
            }
            case WEB -> {
                armor(c, "DIAMOND", ench(Enchantment.PROTECTION, 2));
                c[0] = item(Material.DIAMOND_SWORD, 1, ench(Enchantment.SHARPNESS, 2));
                c[1] = item(Material.COBWEB, 24);
                c[2] = item(Material.GOLDEN_APPLE, 6);
                c[3] = item(Material.ENDER_PEARL, 4);
                c[4] = item(Material.WATER_BUCKET, 1);
                c[9] = item(Material.WATER_BUCKET, 1);
            }
            case RANDOM -> randomKit(c, new Random(seed));
            case CUSTOM, STAKE -> {
                // Propre à chaque joueur : voir Match
            }
        }
        return c;
    }

    private static void randomKit(ItemStack[] c, Random r) {
        String[] tiers = {"IRON", "DIAMOND", "NETHERITE"};
        String[] pieces = {"BOOTS", "LEGGINGS", "CHESTPLATE", "HELMET"};
        for (int i = 0; i < 4; i++) {
            String tier = tiers[r.nextInt(tiers.length)];
            int prot = r.nextInt(4);
            c[36 + i] = prot == 0 ? item(Material.valueOf(tier + "_" + pieces[i]), 1)
                    : item(Material.valueOf(tier + "_" + pieces[i]), 1, ench(Enchantment.PROTECTION, prot));
        }
        Material[] weapons = {Material.IRON_SWORD, Material.DIAMOND_SWORD, Material.NETHERITE_SWORD, Material.DIAMOND_AXE, Material.MACE, Material.TRIDENT};
        Material w = weapons[r.nextInt(weapons.length)];
        int sharp = r.nextInt(4);
        c[0] = w == Material.MACE ? item(w, 1, ench(Enchantment.DENSITY, 1 + r.nextInt(3)))
                : w == Material.TRIDENT ? item(w, 1, ench(Enchantment.LOYALTY, 3))
                : sharp == 0 ? item(w, 1) : item(w, 1, ench(Enchantment.SHARPNESS, sharp));
        int slot = 1;
        List<Integer> extras = new ArrayList<>(List.of(0, 1, 2, 3, 4, 5, 6));
        java.util.Collections.shuffle(extras, r);
        int count = 2 + r.nextInt(3);
        for (int i = 0; i < count; i++) {
            switch (extras.get(i)) {
                case 0 -> {
                    c[slot++] = item(Material.BOW, 1, ench(Enchantment.POWER, 1 + r.nextInt(2)));
                    c[9] = item(Material.ARROW, 16);
                }
                case 1 -> c[slot++] = item(Material.ENDER_PEARL, 2 + r.nextInt(5));
                case 2 -> c[slot++] = item(Material.GOLDEN_APPLE, 2 + r.nextInt(6));
                case 3 -> {
                    for (int k = 0; k < 4 && slot < 9; k++) {
                        c[slot++] = potion(Material.SPLASH_POTION, PotionType.STRONG_HEALING);
                    }
                }
                case 4 -> c[OFFHAND] = item(Material.SHIELD, 1);
                case 5 -> c[slot++] = item(Material.FISHING_ROD, 1);
                case 6 -> c[slot++] = item(Material.WIND_CHARGE, 8 + r.nextInt(17));
                default -> {
                }
            }
            if (slot >= 9) {
                break;
            }
        }
        if (c[1] == null) {
            c[1] = item(Material.GOLDEN_APPLE, 3);
        }
    }

    /**
     * Contenu rangé selon le joueur : {@code layout} donne, pour un emplacement par défaut, l'emplacement choisi dans
     * l'éditeur. Un objet sans place (rangement d'une ancienne version du kit) va dans la première place libre.
     */
    public ItemStack[] arranged(Map<Integer, Integer> layout, long seed) {
        return arrange(contents(seed), layout);
    }

    private ItemStack[] arrange(ItemStack[] def, Map<Integer, Integer> layout) {
        if (layout == null || layout.isEmpty() || !editable()) {
            return def;
        }
        ItemStack[] out = new ItemStack[SIZE];
        for (int i = 36; i < 40; i++) {
            out[i] = def[i];
        }
        Set<Integer> used = new HashSet<>();
        List<Integer> homeless = new ArrayList<>();
        for (int d = 0; d < SIZE; d++) {
            if (d >= 36 && d < 40 || def[d] == null) {
                continue;
            }
            Integer to = layout.get(d);
            if (to != null && movable(to) && used.add(to)) {
                out[to] = def[d];
            } else {
                homeless.add(d);
            }
        }
        for (int d : homeless) {
            for (int s = 0; s < SIZE; s++) {
                if (movable(s) && !used.contains(s) && out[s] == null) {
                    out[s] = def[d];
                    used.add(s);
                    break;
                }
            }
        }
        return out;
    }

    public static boolean movable(int slot) {
        return slot >= 0 && slot < 36 || slot == OFFHAND;
    }

    /** Kit marqué pour l'éditeur : chaque objet garde son emplacement par défaut. */
    public ItemStack[] forEditor(Map<Integer, Integer> layout, NamespacedKey tag) {
        ItemStack[] def = contents(0);
        for (int d = 0; d < SIZE; d++) {
            if (def[d] == null || d >= 36 && d < 40) {
                continue;
            }
            ItemMeta meta = def[d].getItemMeta();
            meta.getPersistentDataContainer().set(tag, PersistentDataType.INTEGER, d);
            def[d].setItemMeta(meta);
        }
        return arrange(def, layout);
    }

    // ───────────────────────────── Objets ─────────────────────────────

    private record Ench(Enchantment type, int level) {
    }

    private static Ench ench(Enchantment type, int level) {
        return new Ench(type, level);
    }

    private static ItemStack item(Material m, int amount, Ench... enchants) {
        ItemStack it = new ItemStack(m, amount);
        ItemMeta meta = it.getItemMeta();
        if (meta != null) {
            for (Ench e : enchants) {
                meta.addEnchant(e.type(), e.level(), true);
            }
            if (m.getMaxDurability() > 0) {
                meta.setUnbreakable(true);
            }
            it.setItemMeta(meta);
        }
        return it;
    }

    private static ItemStack potion(Material m, PotionType type) {
        ItemStack it = new ItemStack(m);
        if (it.getItemMeta() instanceof PotionMeta meta) {
            meta.setBasePotionType(type);
            it.setItemMeta(meta);
        }
        return it;
    }

    private static void armor(ItemStack[] c, String tier, Ench... enchants) {
        c[36] = item(Material.valueOf(tier + "_BOOTS"), 1, enchants);
        c[37] = item(Material.valueOf(tier + "_LEGGINGS"), 1, enchants);
        c[38] = item(Material.valueOf(tier + "_CHESTPLATE"), 1, enchants);
        c[39] = item(Material.valueOf(tier + "_HELMET"), 1, enchants);
    }

    /** La couleur de son groupe (celle du stuff du SMP : or). */
    public String color() {
        return this == STAKE ? "#ffb84d" : switch (group) {
            case CLASSIC -> "#9edcff";
            case SURVIVAL -> "#ffcf5c";
            case TECHNICAL -> "#ff5c9e";
            case FUN -> "#7ee07e";
            case OWN -> "#c79bff";
        };
    }

    /** Nom du kit en couleur pour le chat. */
    public String colored() {
        String color = color();
        return "<" + color + ">" + Text.escape(label) + "</" + color + ">";
    }
}
