package fr.slipers.xsmp.feature;

import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerformanceLimitsTest {

    @Test
    void limitBlocksNewMobsButNotPluginsRaidsOrExistingOnes() {
        for (SpawnReason r : new SpawnReason[]{SpawnReason.NATURAL, SpawnReason.SPAWNER, SpawnReason.BREEDING, SpawnReason.SPAWNER_EGG,
                SpawnReason.DISPENSE_EGG, SpawnReason.EGG, SpawnReason.VILLAGE_DEFENSE, SpawnReason.NETHER_PORTAL, SpawnReason.SLIME_SPLIT}) {
            assertTrue(ChunkLimit.limited(r), r.name());
        }
        for (SpawnReason r : new SpawnReason[]{SpawnReason.CUSTOM, SpawnReason.COMMAND, SpawnReason.RAID, SpawnReason.TRIAL_SPAWNER,
                SpawnReason.BEEHIVE, SpawnReason.BUCKET, SpawnReason.CURED, SpawnReason.SHOULDER_ENTITY, SpawnReason.BUILD_WITHER,
                SpawnReason.BUILD_IRONGOLEM, SpawnReason.METAMORPHOSIS}) {
            assertFalse(ChunkLimit.limited(r), r.name());
        }
    }

    @Test
    void tweakComparisons() {
        assertTrue(ServerTuning.satisfied(ServerTuning.Compare.AT_MOST, 8, 8));
        assertTrue(ServerTuning.satisfied(ServerTuning.Compare.AT_MOST, "6", 8));
        assertFalse(ServerTuning.satisfied(ServerTuning.Compare.AT_MOST, 10, 8));
        assertFalse(ServerTuning.satisfied(ServerTuning.Compare.AT_MOST, -1, 16), "-1 = sans limite");
        assertTrue(ServerTuning.satisfied(ServerTuning.Compare.AT_LEAST, 3.5, 2.5));
        assertFalse(ServerTuning.satisfied(ServerTuning.Compare.AT_LEAST, -1.0, 3.0));
        assertTrue(ServerTuning.satisfied(ServerTuning.Compare.EQUALS, "alternate_current", "ALTERNATE_CURRENT"));
        assertTrue(ServerTuning.satisfied(ServerTuning.Compare.EQUALS, false, false));
        assertFalse(ServerTuning.satisfied(ServerTuning.Compare.EQUALS, null, true));
    }

    @Test
    void serverPropertiesEditKeepsTheRest() {
        String text = "#Minecraft server properties\nmotd=Salut é\nsimulation-distance=10\nview-distance=10\n";
        assertEquals("10", ServerTuning.property(text, "simulation-distance"));
        assertNull(ServerTuning.property(text, "absent"));
        String edited = ServerTuning.withProperty(text, "simulation-distance", "8");
        assertEquals("#Minecraft server properties\nmotd=Salut é\nsimulation-distance=8\nview-distance=10\n", edited);
        assertEquals("a=1\nb=2\n", ServerTuning.withProperty("a=1", "b", "2"));
    }

    @Test
    void breedingXpIsScaled() {
        assertEquals(3, MobCaps.scaledXp(1, 300));
        assertEquals(21, MobCaps.scaledXp(7, 300));
        assertEquals(7, MobCaps.scaledXp(7, 100));
        assertEquals(0, MobCaps.scaledXp(5, 0));
        assertEquals(2, MobCaps.scaledXp(1, 150));
    }

    @Test
    void showValues() {
        assertEquals("2,5", ServerTuning.show(2.5));
        assertEquals("3", ServerTuning.show(3.0));
        assertEquals("oui", ServerTuning.show(true));
        assertEquals("?", ServerTuning.show(null));
    }
}
