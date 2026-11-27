package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.feature.TopLuck.Ore;
import fr.slipers.xsmp.feature.TopLuck.Stats;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TopLuckTest {

    private static Stats stats(int overworld, int nether, int diamonds, int debris) {
        Map<Ore, Integer> ores = new EnumMap<>(Ore.class);
        ores.put(Ore.DIAMOND, diamonds);
        ores.put(Ore.DEBRIS, debris);
        return new Stats(UUID.randomUUID(), "Test", false, overworld, nether, ores);
    }

    @Test
    void percentUsesTheRightDimension() {
        Stats s = stats(1000, 200, 5, 4);
        assertEquals(0.5, s.percent(Ore.DIAMOND), 1e-9);
        assertEquals(2.0, s.percent(Ore.DEBRIS), 1e-9);
        assertEquals(0, s.percent(Ore.EMERALD), 1e-9);
        assertEquals(1200, s.total());
    }

    @Test
    void noBlocksMeansZeroPercent() {
        assertEquals(0, stats(0, 0, 3, 0).percent(Ore.DIAMOND), 1e-9);
    }

    @Test
    void frenchFormatting() {
        assertEquals("0,42 %", TopLuck.percent(0.4234));
        assertEquals("12,5 %", TopLuck.percent(12.5));
        assertEquals(", ×2,0 la moyenne", TopLuck.times(1.0, 0.5));
        assertEquals("", TopLuck.times(1.0, 0.0));
        assertEquals("", TopLuck.times(1.0, null));
    }

    @Test
    void oreLookup() {
        assertEquals(Ore.DIAMOND, Ore.of(org.bukkit.Material.DEEPSLATE_DIAMOND_ORE));
        assertEquals(Ore.DEBRIS, Ore.of(org.bukkit.Material.ANCIENT_DEBRIS));
        assertEquals(null, Ore.of(org.bukkit.Material.STONE));
    }
}
