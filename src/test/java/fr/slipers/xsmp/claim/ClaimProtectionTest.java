package fr.slipers.xsmp.claim;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClaimProtectionTest {

    @Test
    void toolsThatChangeBlocks() {
        assertTrue(ClaimManager.changesBlock(Material.DIAMOND_AXE));
        assertTrue(ClaimManager.changesBlock(Material.WOODEN_HOE));
        assertTrue(ClaimManager.changesBlock(Material.NETHERITE_SHOVEL));
        assertTrue(ClaimManager.changesBlock(Material.HONEYCOMB));
        assertTrue(ClaimManager.changesBlock(Material.BONE_MEAL));
        assertTrue(ClaimManager.changesBlock(Material.PIG_SPAWN_EGG));
        assertFalse(ClaimManager.changesBlock(Material.DIAMOND_PICKAXE));
        assertFalse(ClaimManager.changesBlock(Material.BREAD));
        assertFalse(ClaimManager.changesBlock(Material.DIAMOND_SWORD));
    }
}
