package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.feature.TopLuck.Ore;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Détection des filons cachés / visibles, sur un faux monde (pierre partout sauf ce qu'on y met). */
class TopLuckVeinTest {

    private static final Set<Material> TRANSPARENT = Set.of(Material.AIR, Material.CAVE_AIR, Material.WATER, Material.LAVA);
    private static final UUID ALICE = UUID.randomUUID();
    private static final UUID BOB = UUID.randomUUID();
    private static final long T0 = 1_800_000_000_000L;

    private final Map<List<Integer>, Material> world = new HashMap<>();
    private final World fakeWorld = (World) Proxy.newProxyInstance(World.class.getClassLoader(), new Class<?>[]{World.class}, (p, m, a) -> switch (m.getName()) {
        case "getUID" -> new UUID(1, 1);
        case "getName" -> "world";
        case "hashCode" -> 1;
        case "equals" -> p == a[0];
        default -> null;
    });
    private final TopLuck luck = new TopLuck(null);

    private Material type(int x, int y, int z) {
        return world.getOrDefault(List.of(x, y, z), Material.STONE);
    }

    private Block block(int x, int y, int z) {
        return (Block) Proxy.newProxyInstance(Block.class.getClassLoader(), new Class<?>[]{Block.class}, (p, m, a) -> switch (m.getName()) {
            case "getX" -> x;
            case "getY" -> y;
            case "getZ" -> z;
            case "getType" -> type(x, y, z);
            case "getWorld" -> fakeWorld;
            case "getRelative" -> {
                BlockFace f = (BlockFace) a[0];
                yield block(x + f.getModX(), y + f.getModY(), z + f.getModZ());
            }
            case "getBlockData" -> Proxy.newProxyInstance(BlockData.class.getClassLoader(), new Class<?>[]{BlockData.class},
                    (p2, m2, a2) -> m2.getName().equals("isOccluding") ? !TRANSPARENT.contains(type(x, y, z)) : null);
            case "hashCode" -> List.of(x, y, z).hashCode();
            case "equals" -> p == a[0];
            case "toString" -> "Block(" + x + "," + y + "," + z + ")";
            default -> null;
        });
    }

    /** Le joueur casse le bloc (qui devient de l'air). */
    private void mine(UUID player, int x, int y, int z, long time) {
        luck.record(player, block(x, y, z), type(x, y, z), time);
        world.put(List.of(x, y, z), Material.AIR);
    }

    private void tunnel(UUID player, int length, long time) {
        for (int z = 0; z < length; z++) {
            mine(player, 0, 0, z, time + z * 1000L);
        }
    }

    @Test
    void xrayTunnelToBuriedDiamondsIsHidden() {
        world.put(List.of(0, 0, 11), Material.DEEPSLATE_DIAMOND_ORE);
        tunnel(ALICE, 11, T0);
        mine(ALICE, 0, 0, 11, T0 + 20_000);
        TopLuck.Tracking t = luck.tracking(ALICE);
        assertEquals(1, t.total().hidden(Ore.DIAMOND));
        assertEquals(0, t.total().visible(Ore.DIAMOND));
        assertEquals(12, t.total().overworld());
        assertEquals(Boolean.TRUE, luck.finds(ALICE).getFirst().hidden());
    }

    @Test
    void diamondsSeenInACaveAreVisible() {
        world.put(List.of(5, 0, 5), Material.CAVE_AIR);
        world.put(List.of(5, 0, 6), Material.DIAMOND_ORE);
        mine(ALICE, 5, 0, 6, T0);
        TopLuck.Tracking t = luck.tracking(ALICE);
        assertEquals(0, t.total().hidden(Ore.DIAMOND));
        assertEquals(1, t.total().visible(Ore.DIAMOND));
        // Lave et eau montrent aussi le minerai
        world.put(List.of(20, 0, 0), Material.LAVA);
        world.put(List.of(20, 1, 0), Material.DIAMOND_ORE);
        mine(ALICE, 20, 1, 0, T0 + 1000);
        assertEquals(2, luck.tracking(ALICE).total().visible(Ore.DIAMOND));
    }

    @Test
    void oneVeinCountsOnce() {
        world.put(List.of(0, 0, 11), Material.DIAMOND_ORE);
        world.put(List.of(0, 0, 12), Material.DIAMOND_ORE);
        world.put(List.of(1, 0, 12), Material.DIAMOND_ORE);
        world.put(List.of(1, 1, 12), Material.DIAMOND_ORE);
        tunnel(ALICE, 11, T0);
        mine(ALICE, 0, 0, 11, T0 + 20_000);
        mine(ALICE, 0, 0, 12, T0 + 21_000);
        mine(ALICE, 1, 0, 12, T0 + 22_000);
        mine(ALICE, 1, 1, 12, T0 + 23_000);
        assertEquals(1, luck.finds(ALICE).size());
        assertEquals(4, luck.finds(ALICE).getFirst().count());
        assertEquals(1, luck.tracking(ALICE).total().hidden(Ore.DIAMOND));
    }

    @Test
    void hiddenVeinTouchingACaveBecomesVisible() {
        world.put(List.of(0, 0, 11), Material.DIAMOND_ORE);
        world.put(List.of(0, 0, 12), Material.DIAMOND_ORE);
        world.put(List.of(0, 0, 13), Material.CAVE_AIR);
        tunnel(ALICE, 11, T0);
        mine(ALICE, 0, 0, 11, T0 + 20_000);
        assertEquals(1, luck.tracking(ALICE).total().hidden(Ore.DIAMOND));
        mine(ALICE, 0, 0, 12, T0 + 21_000);
        TopLuck.Tracking t = luck.tracking(ALICE);
        assertEquals(0, t.total().hidden(Ore.DIAMOND));
        assertEquals(1, t.total().visible(Ore.DIAMOND));
        assertFalse(luck.finds(ALICE).getFirst().hidden());
    }

    @Test
    void someoneElsesTunnelShowsTheOre() {
        world.put(List.of(0, 0, 11), Material.DIAMOND_ORE);
        tunnel(BOB, 11, T0);
        mine(ALICE, 0, 0, 11, T0 + 20_000);
        assertEquals(1, luck.tracking(ALICE).total().visible(Ore.DIAMOND));
        assertEquals(0, luck.tracking(ALICE).total().hidden(Ore.DIAMOND));
    }

    @Test
    void oldTunnelsCountAsVisible() {
        world.put(List.of(0, 0, 11), Material.DIAMOND_ORE);
        tunnel(ALICE, 11, T0);
        // Revenu 20 minutes plus tard : il a pu voir le diamant en passant
        mine(ALICE, 0, 0, 11, T0 + 20 * 60_000L);
        assertEquals(1, luck.tracking(ALICE).total().visible(Ore.DIAMOND));
    }

    @Test
    void separateVeinsAreCountedSeparately() {
        world.put(List.of(0, 0, 11), Material.DIAMOND_ORE);
        world.put(List.of(0, 0, 30), Material.DIAMOND_ORE);
        tunnel(ALICE, 30, T0);
        // le premier est sur le chemin, cassé pendant le tunnel
        mine(ALICE, 0, 0, 30, T0 + 40_000);
        assertEquals(2, luck.finds(ALICE).size());
        assertEquals(2, luck.tracking(ALICE).total().hidden(Ore.DIAMOND));
    }

    @Test
    void nothingTrackedForCommonBlocks() {
        world.put(List.of(0, 0, 0), Material.DIRT);
        mine(ALICE, 0, 0, 0, T0);
        assertNull(luck.tracking(ALICE));
        assertTrue(luck.finds(ALICE).isEmpty());
    }
}
