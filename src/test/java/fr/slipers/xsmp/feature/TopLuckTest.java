package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.feature.TopLuck.Counts;
import fr.slipers.xsmp.feature.TopLuck.Find;
import fr.slipers.xsmp.feature.TopLuck.Ore;
import fr.slipers.xsmp.feature.TopLuck.Stats;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TopLuckTest {

    private static Stats stats(int overworld, int nether, int diamonds, int debris) {
        Map<Ore, Integer> ores = new EnumMap<>(Ore.class);
        ores.put(Ore.DIAMOND, diamonds);
        ores.put(Ore.DEBRIS, debris);
        return new Stats(UUID.randomUUID(), "Test", false, overworld, nether, diamonds * 4, ores);
    }

    @Test
    void percentUsesTheRightDimension() {
        Stats s = stats(1000, 200, 5, 4);
        assertEquals(0.5, s.percent(Ore.DIAMOND), 1e-9);
        assertEquals(2.0, s.percent(Ore.DEBRIS), 1e-9);
        assertEquals(0, s.percent(Ore.EMERALD), 1e-9);
        assertEquals(25.0, s.share(Ore.DIAMOND), 1e-9);
        assertEquals(0, s.share(Ore.DEBRIS), 1e-9);
        assertEquals(1200, s.total());
    }

    @Test
    void noBlocksMeansZeroPercent() {
        assertEquals(0, stats(0, 0, 3, 0).percent(Ore.DIAMOND), 1e-9);
    }

    /** Le cas qui posait problème : beaucoup de diamants trouvés dans les grottes, avec plein d'autres minerais. */
    @Test
    void caveMinerIsNotSuspect() {
        // 879 blocs, 77 diamants, ~300 minerais au total (fer, or, charbon... ramassés dans les grottes)
        double score = TopLuck.historyScore(77, 879, 300, 1.0, 30, 300);
        assertTrue(score < 25, "score " + score);
    }

    @Test
    void historyNeverGoesAboveWatchLevel() {
        // Que des diamants, énormément : l'historique seul reste "À surveiller"
        double score = TopLuck.historyScore(200, 3000, 210, 1.0, 30, 300);
        assertEquals(TopLuck.HISTORY_MAX, score, 1e-9);
        assertTrue(score < 50);
    }

    @Test
    void historyIgnoresNormalRates() {
        assertEquals(0, TopLuck.historyScore(6, 3000, 10, 1.0, 30, 300), 1e-9); // 0,2 % des blocs : normal
        assertEquals(0, TopLuck.historyScore(50, 200, 50, 1.0, 30, 300), 1e-9); // pas assez de blocs
        assertEquals(0, TopLuck.historyScore(2, 1000, 2, 1.0, 30, 300), 1e-9);  // trop peu de diamants
        assertEquals(0, TopLuck.historyScore(10, 1000, 10, 0, 0, 300), 1e-9);   // débris : pas d'historique
    }

    @Test
    void hiddenVeinsScore() {
        // Mineur normal : 2 filons cachés pour 2000 blocs → rien (moins de 4 filons)
        assertEquals(0, TopLuck.hiddenScore(2, 2000, 10), 1e-9);
        // Mineur chanceux : 5 filons cachés pour 3000 blocs → normal
        assertTrue(TopLuck.hiddenScore(5, 3000, 10) < 25);
        // X-ray : 15 filons cachés pour 400 blocs → très suspect
        assertEquals(100, TopLuck.hiddenScore(15, 400, 10), 1e-9);
        // Pile au seuil avec assez de filons : 12 filons pour 1200 blocs = 10 / 1000 → 50
        assertEquals(50, TopLuck.hiddenScore(12, 1200, 10), 1e-9);
        // Peu de filons : confiance réduite
        assertEquals(100 * 0.6, TopLuck.hiddenScore(4, 100, 10), 1e-9);
    }

    @Test
    void countsRoundTrip() {
        Counts c = new Counts();
        for (int i = 0; i < 1240; i++) {
            c.addBase(false);
        }
        c.addBase(true);
        c.vein(Ore.DIAMOND, true);
        c.vein(Ore.DIAMOND, true);
        c.vein(Ore.DIAMOND, false);
        c.vein(Ore.DEBRIS, true);
        c.reveal(Ore.DIAMOND);
        String line = c.serialize();
        assertEquals("1240;1;DIAMOND=1/2;DEBRIS=1/0", line);
        Counts back = Counts.parse(line);
        assertEquals(1240, back.overworld());
        assertEquals(1, back.nether());
        assertEquals(1, back.hidden(Ore.DIAMOND));
        assertEquals(2, back.visible(Ore.DIAMOND));
        assertEquals(1, back.hidden(Ore.DEBRIS));
        assertEquals(2, back.hiddenRare());
        assertTrue(Counts.parse("nimporte quoi").empty());
        assertTrue(Counts.parse(null).empty());
    }

    @Test
    void findsReadOldAndNewFormats() {
        Find old = Find.parse("DIAMOND;3;world;10;-50;20;1000");
        assertNotNull(old);
        assertNull(old.hidden());
        assertEquals("", old.exposureTag());
        Find fresh = Find.parse("EMERALD;1;world;1;2;3;2000;1500;H");
        assertNotNull(fresh);
        assertEquals(Boolean.TRUE, fresh.hidden());
        assertEquals("EMERALD;1;world;1;2;3;2000;1500;H", fresh.serialize());
        assertNull(Find.parse("abc"));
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
    void labels() {
        assertEquals("Normal", TopLuck.label(10));
        assertEquals("À surveiller", TopLuck.label(40));
        assertEquals("Suspect", TopLuck.label(60));
        assertEquals("Très suspect", TopLuck.label(80));
    }

    @Test
    void oreLookup() {
        assertEquals(Ore.DIAMOND, Ore.of(org.bukkit.Material.DEEPSLATE_DIAMOND_ORE));
        assertEquals(Ore.DEBRIS, Ore.of(org.bukkit.Material.ANCIENT_DEBRIS));
        assertEquals(null, Ore.of(org.bukkit.Material.STONE));
    }
}
