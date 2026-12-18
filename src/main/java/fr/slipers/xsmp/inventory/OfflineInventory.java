package fr.slipers.xsmp.inventory;

import fr.slipers.xsmp.util.Nbt;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Inventaire d'un joueur déconnecté, lu dans son fichier de sauvegarde ({@code players/data/<uuid>.dat}, ou
 * {@code playerdata/} sur les anciens mondes). Lecture seule.
 */
public final class OfflineInventory {

    /** Taille de {@code PlayerInventory#getContents()} : 36 cases, l'armure (pieds → tête), la main gauche. */
    public static final int SIZE = 41;

    private OfflineInventory() {
    }

    /** Fichier de sauvegarde du joueur, ou null s'il n'est jamais venu. */
    public static File file(UUID id) {
        World world = Bukkit.getWorlds().getFirst();
        for (String dir : new String[]{"players/data", "playerdata"}) {
            File f = new File(world.getWorldFolder(), dir + "/" + id + ".dat");
            if (f.isFile()) {
                return f;
            }
        }
        return null;
    }

    /** Ses objets, rangés comme {@code PlayerInventory#getContents()}, ou null s'il n'a pas de sauvegarde. */
    public static ItemStack[] load(UUID id) throws IOException {
        File f = file(id);
        if (f == null) {
            return null;
        }
        Map<String, Object> root;
        try (InputStream in = new FileInputStream(f)) {
            root = Nbt.readCompressed(in);
        }
        if (!(root.get("DataVersion") instanceof Integer version)) {
            return null;
        }
        ItemStack[] out = new ItemStack[SIZE];
        if (root.get("Inventory") instanceof Nbt.ListTag list) {
            for (Object o : list.items()) {
                if (o instanceof Map<?, ?> tag && tag.get("Slot") instanceof Byte slot) {
                    int index = index(slot);
                    if (index >= 0) {
                        out[index] = item(tag, version);
                    }
                }
            }
        }
        // Depuis 1.21.5, l'armure et la main gauche sont à part
        if (root.get("equipment") instanceof Map<?, ?> equipment) {
            String[] keys = {"feet", "legs", "chest", "head", "offhand"};
            for (int i = 0; i < keys.length; i++) {
                if (equipment.get(keys[i]) instanceof Map<?, ?> tag) {
                    out[36 + i] = item(tag, version);
                }
            }
        }
        return out;
    }

    /** Case du fichier → case de {@code getContents()} (-1 si inconnue). */
    static int index(byte slot) {
        if (slot >= 0 && slot < 36) {
            return slot;
        }
        if (slot >= 100 && slot <= 103) {
            return 36 + slot - 100;
        }
        return slot == (byte) 150 ? 40 : -1;
    }

    private static ItemStack item(Map<?, ?> tag, int version) {
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : tag.entrySet()) {
            if (!"Slot".equals(e.getKey())) {
                copy.put((String) e.getKey(), e.getValue());
            }
        }
        copy.put("DataVersion", version);
        try {
            ItemStack item = ItemStack.deserializeBytes(Nbt.writeCompressed(copy));
            return item.isEmpty() ? null : item;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
