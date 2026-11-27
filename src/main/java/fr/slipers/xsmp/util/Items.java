package fr.slipers.xsmp.util;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Création rapide d'items de GUI (nom + lore en MiniMessage, sans italique).
 */
public final class Items {

    private Items() {
    }

    public static ItemStack item(Material material, String name, String... lore) {
        return item(material, name, Arrays.asList(lore));
    }

    public static ItemStack item(Material material, String name, List<String> lore) {
        ItemStack item = ItemStack.of(material);
        item.editMeta(meta -> {
            meta.displayName(Text.noItalic(Text.mm(name)));
            if (!lore.isEmpty()) {
                meta.lore(lore.stream().map(line -> Text.noItalic(Text.mm(line))).toList());
            }
        });
        return item;
    }

    public static ItemStack head(UUID uuid, String playerName, String name, List<String> lore) {
        ItemStack item = item(Material.PLAYER_HEAD, name, lore);
        if (uuid != null || playerName != null) {
            item.editMeta(SkullMeta.class, meta -> meta.setPlayerProfile(Bukkit.createProfile(uuid, playerName)));
        }
        return item;
    }

    public static ItemStack glow(ItemStack item) {
        item.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
        return item;
    }

    public static ItemStack amount(ItemStack item, int amount) {
        item.setAmount(Math.max(1, Math.min(99, amount)));
        return item;
    }

    public static ItemStack filler(Material material) {
        ItemStack item = ItemStack.of(material);
        item.editMeta(meta -> {
            meta.displayName(Text.noItalic(Text.mm(" ")));
            meta.setHideTooltip(true);
        });
        return item;
    }
}
