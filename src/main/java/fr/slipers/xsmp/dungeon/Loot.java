package fr.slipers.xsmp.dungeon;

import fr.slipers.xsmp.relic.Relics;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Le contenu du coffre de fin : tiré à part pour chaque joueur, selon la longueur du donjon et sa difficulté. */
final class Loot {

    private Loot() {
    }

    private record Entry(int weight, Material type, int min, int max) {
    }

    private static final List<Entry> COMMON = List.of(
            new Entry(10, Material.IRON_INGOT, 6, 16), new Entry(9, Material.GOLD_INGOT, 5, 12), new Entry(7, Material.EXPERIENCE_BOTTLE, 6, 14),
            new Entry(7, Material.GOLDEN_CARROT, 6, 14), new Entry(6, Material.AMETHYST_SHARD, 8, 24), new Entry(5, Material.LAPIS_LAZULI, 12, 32),
            new Entry(5, Material.REDSTONE, 16, 40), new Entry(5, Material.ARROW, 24, 64), new Entry(4, Material.COPPER_BLOCK, 4, 12), new Entry(4, Material.QUARTZ, 12, 32));
    private static final List<Entry> FINE = List.of(
            new Entry(10, Material.DIAMOND, 1, 4), new Entry(8, Material.EMERALD, 4, 12), new Entry(7, Material.GOLDEN_APPLE, 1, 3), new Entry(6, Material.ENDER_PEARL, 3, 8),
            new Entry(9, Material.ENCHANTED_BOOK, 1, 1), new Entry(3, Material.NAME_TAG, 1, 1), new Entry(3, Material.OBSIDIAN, 6, 16), new Entry(3, Material.BLAZE_ROD, 3, 8));
    private static final List<Entry> RARE = List.of(
            new Entry(10, Material.NETHERITE_SCRAP, 1, 1), new Entry(6, Material.TOTEM_OF_UNDYING, 1, 1), new Entry(4, Material.ENCHANTED_GOLDEN_APPLE, 1, 1),
            new Entry(6, Material.DIAMOND_BLOCK, 1, 1), new Entry(4, Material.TRIAL_KEY, 1, 2), new Entry(3, Material.HEAVY_CORE, 1, 1));

    /**
     * @param value ce que vaut ce donjon : ses manches × sa difficulté (réduit après les premières victoires du jour)
     * @param first première victoire de ce joueur : le trophée est assuré
     * @param hard  en Difficile ou plus : la Faux peut tomber
     */
    static List<ItemStack> roll(String name, double value, boolean first, boolean full, boolean hard) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        List<ItemStack> out = new ArrayList<>();
        // Des éclats au compte-gouttes : 3 au plus, il en faut 7 pour la Faux
        int shards = (int) Math.min(3, Math.floor(value / 8 + r.nextDouble()));
        if (shards > 0) {
            out.add(Relics.shards(shards));
        }
        int common = 2 + (int) Math.min(5, value / 5);
        int fine = 1 + (int) Math.min(5, value / 6 + r.nextDouble());
        for (int i = 0; i < common; i++) {
            out.add(pick(COMMON, 0));
        }
        for (int i = 0; i < fine; i++) {
            out.add(pick(FINE, value));
        }
        double rare = Math.min(0.5, value * 0.015);
        if (full && r.nextDouble() < rare) {
            out.add(pick(RARE, value));
        }
        if (first || full && r.nextDouble() < Math.min(0.2, value * 0.006)) {
            out.add(Relics.trophy(name));
        }
        if (full && hard && r.nextDouble() < Math.min(0.05, value * 0.0015)) {
            out.add(Relics.scythe());
        }
        return merge(out);
    }

    private static ItemStack pick(List<Entry> table, double value) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int n = r.nextInt(table.stream().mapToInt(Entry::weight).sum());
        for (Entry e : table) {
            if ((n -= e.weight()) < 0) {
                return e.type() == Material.ENCHANTED_BOOK ? book(value) : new ItemStack(e.type(), r.nextInt(e.min(), e.max() + 1));
            }
        }
        return new ItemStack(Material.IRON_INGOT);
    }

    private static final Enchantment[] BOOKS = {Enchantment.SHARPNESS, Enchantment.PROTECTION, Enchantment.EFFICIENCY, Enchantment.UNBREAKING, Enchantment.FORTUNE,
            Enchantment.LOOTING, Enchantment.POWER, Enchantment.FEATHER_FALLING, Enchantment.MENDING, Enchantment.SWEEPING_EDGE, Enchantment.RESPIRATION, Enchantment.SILK_TOUCH};

    private static ItemStack book(double value) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Enchantment e = BOOKS[r.nextInt(BOOKS.length)];
        int max = e.getMaxLevel();
        ItemStack i = new ItemStack(Material.ENCHANTED_BOOK);
        EnchantmentStorageMeta m = (EnchantmentStorageMeta) i.getItemMeta();
        m.addStoredEnchant(e, Math.max(1, Math.min(max, max - r.nextInt(value > 14 ? 2 : 3))), false);
        i.setItemMeta(m);
        return i;
    }

    /** Deux piles du même objet n'en font qu'une quand elles tiennent ensemble. */
    private static List<ItemStack> merge(List<ItemStack> in) {
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack i : in) {
            ItemStack same = out.stream().filter(o -> o.isSimilar(i) && o.getAmount() + i.getAmount() <= o.getMaxStackSize()).findFirst().orElse(null);
            if (same != null) {
                same.setAmount(same.getAmount() + i.getAmount());
            } else {
                out.add(i);
            }
        }
        return out;
    }
}
