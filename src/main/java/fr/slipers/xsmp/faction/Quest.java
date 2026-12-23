package fr.slipers.xsmp.faction;

import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.entity.EntityType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.bukkit.Material.*;

/**
 * Une quête commune : tous les membres d'une faction avancent ensemble. {@code base} : ce qu'il faut pour un joueur seul ;
 * {@code what} : les objets, blocs, créatures ou actions qui comptent.
 */
public record Quest(String id, Kind kind, String label, int base, Material icon, Set<?> what) {

    /** Une quête de chaque sorte par semaine. */
    public enum Kind {
        LIVRAISON("Livraison", "i_sac", "#ffd35c", "À donner, depuis ce menu"),
        MINAGE("Minage", "i_pelle", "#9edcff", "À miner, sans Toucher de soie"),
        RECOLTE("Récolte", "i_feuille", "#7bed9f", "À récolter bien mûr"),
        CHASSE("Chasse", "i_epee", "#ff6b81", "À abattre (pas ceux d'un générateur)"),
        AVENTURE("Aventure", "i_carte", "#c79bff", "À vivre, seul ou ensemble"),
        METIER("Métiers", "i_enclume", "#ff9f5c", "À faire au fil des jours");

        public final String label;
        public final String icon;
        public final String color;
        public final String how;

        Kind(String label, String icon, String color, String how) {
            this.label = label;
            this.icon = icon;
            this.color = color;
            this.how = how;
        }
    }

    // Ce qui compte pour les quêtes sans bloc ni créature
    public static final String ROUND = "manche";
    public static final String DUNGEON = "donjon";
    public static final String BOSS = "arpenteur";
    public static final String VAULT = "coffre-fort";
    public static final String RAID = "raid";
    public static final String FISH = "peche";
    public static final String BREED = "elevage";
    public static final String TRADE = "commerce";
    public static final String ENCHANT = "enchantement";
    public static final String SMELT = "cuisson";

    private static Quest give(String id, String label, int base, Material... items) {
        return new Quest("livrer-" + id, Kind.LIVRAISON, label, base, items[0], Set.of(items));
    }

    private static Quest mine(String id, String label, int base, Material... blocks) {
        return new Quest("miner-" + id, Kind.MINAGE, label, base, blocks[0], Set.of(blocks));
    }

    private static Quest farm(String id, String label, int base, Material icon, Material... blocks) {
        return new Quest("recolter-" + id, Kind.RECOLTE, label, base, icon, Set.of(blocks));
    }

    private static Quest hunt(String id, String label, int base, Material icon, EntityType... types) {
        return new Quest("chasser-" + id, Kind.CHASSE, label, base, icon, Set.of(types));
    }

    private static Quest act(Kind kind, String what, String label, int base, Material icon) {
        return new Quest(what, kind, label, base, icon, Set.of(what));
    }

    static final List<Quest> ALL = List.of(
            give("fer", "Lingots de fer", 160, IRON_INGOT),
            give("ble", "Blé", 320, WHEAT),
            give("or", "Lingots d'or", 64, GOLD_INGOT),
            give("bois", "Bûches", 256, Tag.LOGS.getValues().stream().sorted((a, b) -> a == OAK_LOG ? -1 : b == OAK_LOG ? 1 : a.compareTo(b)).toArray(Material[]::new)),
            give("diamant", "Diamants", 20, DIAMOND),
            give("cuir", "Cuir", 64, LEATHER),
            give("redstone", "Redstone", 256, REDSTONE),
            give("perle", "Perles de l'Ender", 32, ENDER_PEARL),
            give("charbon", "Charbon", 256, COAL),
            give("quartz", "Quartz", 192, QUARTZ),
            give("poisson", "Poissons cuits", 48, COOKED_COD, COOKED_SALMON),
            give("lapis", "Lapis-lazuli", 160, LAPIS_LAZULI),

            mine("fer", "Minerai de fer", 100, IRON_ORE, DEEPSLATE_IRON_ORE),
            mine("diamant", "Minerai de diamant", 16, DIAMOND_ORE, DEEPSLATE_DIAMOND_ORE),
            mine("charbon", "Minerai de charbon", 160, COAL_ORE, DEEPSLATE_COAL_ORE),
            mine("obsidienne", "Obsidienne", 64, OBSIDIAN),
            mine("redstone", "Minerai de redstone", 64, REDSTONE_ORE, DEEPSLATE_REDSTONE_ORE),
            mine("or", "Minerai d'or", 48, GOLD_ORE, DEEPSLATE_GOLD_ORE, NETHER_GOLD_ORE),
            mine("debris", "Débris antiques", 6, ANCIENT_DEBRIS),
            mine("cuivre", "Minerai de cuivre", 128, COPPER_ORE, DEEPSLATE_COPPER_ORE),
            mine("lapis", "Minerai de lapis", 40, LAPIS_ORE, DEEPSLATE_LAPIS_ORE),
            mine("quartz", "Minerai de quartz", 160, NETHER_QUARTZ_ORE),

            farm("ble", "Champs de blé", 384, WHEAT, WHEAT),
            farm("carotte", "Carottes", 256, CARROT, CARROTS),
            farm("courge", "Citrouilles et pastèques", 160, PUMPKIN, PUMPKIN, MELON),
            farm("patate", "Pommes de terre", 256, POTATO, POTATOES),
            farm("verrue", "Verrues du Nether", 224, NETHER_WART, Material.NETHER_WART),
            farm("cacao", "Fèves de cacao", 128, COCOA_BEANS, COCOA),
            farm("betterave", "Betteraves", 192, BEETROOT, BEETROOTS),

            hunt("zombie", "Zombies", 80, ZOMBIE_HEAD, EntityType.ZOMBIE, EntityType.HUSK, EntityType.DROWNED, EntityType.ZOMBIE_VILLAGER),
            hunt("squelette", "Squelettes", 80, SKELETON_SKULL, EntityType.SKELETON, EntityType.STRAY, EntityType.BOGGED),
            hunt("enderman", "Endermen", 40, ENDER_EYE, EntityType.ENDERMAN),
            hunt("creeper", "Creepers", 40, CREEPER_HEAD, EntityType.CREEPER),
            hunt("blaze", "Blazes", 40, BLAZE_ROD, EntityType.BLAZE),
            hunt("araignee", "Araignées", 64, SPIDER_EYE, EntityType.SPIDER, EntityType.CAVE_SPIDER),
            hunt("wither", "Wither squelettes", 30, WITHER_SKELETON_SKULL, EntityType.WITHER_SKELETON),
            hunt("pillard", "Pillards", 24, CROSSBOW, EntityType.PILLAGER, EntityType.VINDICATOR, EntityType.EVOKER, EntityType.RAVAGER, EntityType.WITCH),
            hunt("gardien", "Gardiens", 30, PRISMARINE_SHARD, EntityType.GUARDIAN, EntityType.ELDER_GUARDIAN),

            act(Kind.AVENTURE, ROUND, "Manches de donjon", 10, NETHERITE_SWORD),
            act(Kind.AVENTURE, VAULT, "Coffres-forts des épreuves", 4, TRIAL_KEY),
            act(Kind.AVENTURE, DUNGEON, "Donjons terminés", 2, CHEST),
            act(Kind.AVENTURE, BOSS, "Arpenteurs vaincus", 2, RECOVERY_COMPASS),
            act(Kind.AVENTURE, RAID, "Raids repoussés", 1, TOTEM_OF_UNDYING),

            act(Kind.METIER, FISH, "Poissons pêchés", 40, FISHING_ROD),
            act(Kind.METIER, BREED, "Animaux élevés", 40, WHEAT_SEEDS),
            act(Kind.METIER, TRADE, "Échanges avec des villageois", 48, EMERALD),
            act(Kind.METIER, SMELT, "Objets sortis du four", 320, FURNACE),
            act(Kind.METIER, ENCHANT, "Objets enchantés", 10, ENCHANTING_TABLE));

    /**
     * Les six quêtes de cette semaine, les mêmes pour tout le serveur. Chaque sorte passe toutes ses quêtes dans un ordre
     * tiré au sort avant d'en refaire une.
     */
    static List<Quest> of(long week, boolean dungeons) {
        List<Quest> list = new ArrayList<>();
        for (Kind k : Kind.values()) {
            List<Quest> pool = new ArrayList<>(ALL.stream().filter(q -> q.kind == k && (dungeons || k != Kind.AVENTURE || q.what.contains(VAULT) || q.what.contains(RAID))).toList());
            Collections.shuffle(pool, new Random(Math.floorDiv(week, pool.size()) * 31L + k.ordinal()));
            list.add(pool.get((int) Math.floorMod(week, (long) pool.size())));
        }
        return list;
    }

    /** Ce qu'il faut à une faction de {@code members} joueurs actifs. */
    int target(int members) {
        double v = base * (1 + 0.6 * (Math.clamp(members, 1, 12) - 1));
        int step = v < 20 ? 1 : v < 60 ? 5 : v < 200 ? 10 : v < 1000 ? 20 : 50;
        return (int) Math.max(1, Math.round(v / step) * step);
    }
}
