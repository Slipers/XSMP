package fr.slipers.xsmp.inventory;

import fr.slipers.xsmp.inventory.InventoryBackups.Entry;
import fr.slipers.xsmp.inventory.InventoryBackups.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class InventoryBackupsTest {

    private static final UUID PLAYER = new UUID(1, 2);

    @TempDir
    Path dir;

    private static Entry entry(int i) {
        return new Entry(1000 + i, "avant la copie de Joueur" + i, "principal", "objets" + i);
    }

    @Test
    void lastInIsFirstOutEvenAfterARestart() throws IOException {
        File file = dir.resolve("XSMP/inventaires.yml").toFile();
        InventoryBackups backups = new InventoryBackups(file);
        assertNull(backups.last(PLAYER, Kind.INVENTORY));
        backups.push(PLAYER, Kind.INVENTORY, entry(1));
        backups.push(PLAYER, Kind.INVENTORY, entry(2));

        InventoryBackups reloaded = new InventoryBackups(file);
        assertEquals(entry(2), reloaded.last(PLAYER, Kind.INVENTORY));
        reloaded.dropLast(PLAYER, Kind.INVENTORY);
        assertEquals(entry(1), new InventoryBackups(file).last(PLAYER, Kind.INVENTORY));
        reloaded.dropLast(PLAYER, Kind.INVENTORY);
        assertEquals(0, new InventoryBackups(file).size(PLAYER, Kind.INVENTORY));
    }

    @Test
    void inventoryAndEnderChestAreSeparate() throws IOException {
        InventoryBackups backups = new InventoryBackups(dir.resolve("inventaires.yml").toFile());
        backups.push(PLAYER, Kind.ENDER, entry(1));
        assertNull(backups.last(PLAYER, Kind.INVENTORY));
        assertNull(backups.last(new UUID(3, 4), Kind.ENDER));
        assertEquals(1, backups.size(PLAYER, Kind.ENDER));
    }

    @Test
    void onlyTheMostRecentAreKept() throws IOException {
        InventoryBackups backups = new InventoryBackups(dir.resolve("inventaires.yml").toFile());
        for (int i = 1; i <= InventoryBackups.MAX + 3; i++) {
            backups.push(PLAYER, Kind.INVENTORY, entry(i));
        }
        assertEquals(InventoryBackups.MAX, backups.size(PLAYER, Kind.INVENTORY));
        assertEquals(entry(InventoryBackups.MAX + 3), backups.last(PLAYER, Kind.INVENTORY));
    }

    /** Sans écriture possible, l'action est refusée : la sauvegarde ne doit pas faire semblant d'exister. */
    @Test
    void nothingIsKeptWhenTheFileCannotBeWritten() throws IOException {
        Path blocked = dir.resolve("bloque");
        Files.writeString(blocked, "un fichier à la place du dossier");
        InventoryBackups backups = new InventoryBackups(blocked.resolve("inventaires.yml").toFile());
        assertThrows(IOException.class, () -> backups.push(PLAYER, Kind.INVENTORY, entry(1)));
        assertNull(backups.last(PLAYER, Kind.INVENTORY));
    }
}
