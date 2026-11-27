package fr.slipers.xsmp.feature;

import org.bukkit.block.BlockFace;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeathChestTest {

    private static final int GRACE = 5 * 60;
    private static final int INTERVAL = 60;

    private static DeathChest chest() {
        return new DeathChest(UUID.randomUUID(), "Kiwi_", new DeathChest.Pos(UUID.randomUUID(), 10, 64, -20),
                BlockFace.NORTH, 0L, GRACE);
    }

    /** Fait passer n secondes et compte les pertes. */
    private static int run(DeathChest chest, int seconds, boolean occupied) {
        int losses = 0;
        for (int i = 0; i < seconds; i++) {
            if (chest.tick(occupied, INTERVAL) == DeathChest.Tick.LOSS) {
                losses++;
            }
        }
        return losses;
    }

    @Test
    void safeWhileNobodyIsAround() {
        DeathChest chest = chest();
        assertEquals(0, run(chest, 3600, false));
        assertEquals(GRACE, chest.graceLeft());
        assertFalse(chest.started());
    }

    @Test
    void countdownStartsWhenSomeoneArrives() {
        DeathChest chest = chest();
        assertEquals(DeathChest.Tick.STARTED, chest.tick(true, INTERVAL));
        assertEquals(GRACE - 1, chest.graceLeft());
        assertTrue(chest.started());
    }

    @Test
    void firstLossAtTheEndOfTheGraceThenOnePerMinute() {
        DeathChest chest = chest();
        assertEquals(0, run(chest, GRACE - 1, true));
        assertEquals(1, run(chest, 1, true)); // 5:00 : premier objet perdu
        assertEquals(0, run(chest, INTERVAL - 1, true));
        assertEquals(1, run(chest, 1, true)); // 6:00
        assertEquals(3, run(chest, 3 * INTERVAL, true)); // 7:00, 8:00, 9:00
    }

    @Test
    void pausesWhenTheZoneIsEmptyAndResumesWhereItStopped() {
        DeathChest chest = chest();
        run(chest, 100, true);
        assertEquals(DeathChest.Tick.PAUSED, chest.tick(false, INTERVAL));
        run(chest, 10_000, false);
        assertEquals(GRACE - 100, chest.graceLeft());
        assertEquals(DeathChest.Tick.RESUMED, chest.tick(true, INTERVAL));
        assertEquals(GRACE - 101, chest.graceLeft());
        // pertes en pause aussi
        run(chest, GRACE, true);
        int left = chest.lossLeft();
        run(chest, 500, false);
        assertEquals(left, chest.lossLeft());
    }

    @Test
    void nothingHappensOnceFound() {
        DeathChest chest = chest();
        chest.found = true;
        assertEquals(0, run(chest, 3600, true));
        assertFalse(chest.running());
    }

    @Test
    void remembersTheLastLostItems() {
        DeathChest chest = chest();
        for (int i = 1; i <= 6; i++) {
            chest.recordLoss("objet " + i);
        }
        assertEquals(6, chest.lost());
        assertEquals(List.of("objet 6", "objet 5", "objet 4", "objet 3"), chest.lostNames());
    }

    @Test
    void matchesDropsToInventorySlots() {
        String[] inventory = {"épée", null, "pain", "pain", null, "casque"};
        List<String> drops = List.of("pain", "casque", "pain", "tête de joueur", "épée");
        assertArrayEquals(new int[]{2, 5, 3, -1, 0}, DeathChest.matchSlots(drops, inventory, String::equals));
    }
}
