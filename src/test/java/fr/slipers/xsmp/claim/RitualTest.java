package fr.slipers.xsmp.claim;

import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RitualTest {

    private static Set<Long> chunks(int... xz) {
        Set<Long> set = new java.util.LinkedHashSet<>();
        for (int i = 0; i < xz.length; i += 2) {
            set.add(ClaimManager.key(xz[i], xz[i + 1]));
        }
        return set;
    }

    @Test
    void chunkKeysRoundTrip() {
        for (int[] c : new int[][]{{0, 0}, {-1, 5}, {123456, -98765}, {-30000, -30000}}) {
            long k = ClaimManager.key(c[0], c[1]);
            assertEquals(c[0], ClaimManager.chunkX(k));
            assertEquals(c[1], ClaimManager.chunkZ(k));
        }
    }

    @Test
    void selectionMustBeOneBlockTouchingTheTerritory() {
        // Sans territoire : un seul bloc
        assertTrue(ClaimManager.connected(chunks(0, 0, 1, 0, 1, 1), Set.of()));
        assertFalse(ClaimManager.connected(chunks(0, 0, 2, 0), Set.of()));
        // Avec territoire : collé à lui, par les côtés (pas en diagonale)
        Set<Long> land = chunks(0, 0);
        assertTrue(ClaimManager.connected(chunks(1, 0, 2, 0, 2, 1), land));
        assertFalse(ClaimManager.connected(chunks(2, 0), land));
        assertFalse(ClaimManager.connected(chunks(1, 1), land));
        // Deux morceaux qui touchent chacun le territoire : ok
        assertTrue(ClaimManager.connected(chunks(1, 0, -1, 0), land));
        assertTrue(ClaimManager.connected(Set.of(), land));
    }

    @Test
    void personalTerritoryIds() {
        java.util.UUID u = java.util.UUID.randomUUID();
        String id = ClaimManager.personalId(u);
        assertTrue(ClaimManager.isPersonal(id));
        assertEquals(u, ClaimManager.personalUuid(id));
        assertFalse(ClaimManager.isPersonal("les-matheux"));
        // Les ids de faction n'ont que [a-z0-9-] : jamais confondus avec « p:… »
        assertFalse("les-matheux".contains(":"));
    }

    @Test
    void altarHasLodestoneFourPillarsAndFitsItsDisc() {
        List<AltarStructure.Piece> pieces = AltarStructure.pieces();
        Set<String> seen = new HashSet<>();
        int bulbs = 0;
        int lodestones = 0;
        for (AltarStructure.Piece p : pieces) {
            assertTrue(seen.add(p.dx() + "," + p.dy() + "," + p.dz()), "bloc en double : " + p);
            assertTrue(AltarStructure.inDisc(p.dx(), p.dz()), "hors du disque : " + p);
            assertTrue(Math.abs(p.dx()) <= AltarStructure.RADIUS && Math.abs(p.dz()) <= AltarStructure.RADIUS);
            if (p.material() == Material.WAXED_COPPER_BULB) {
                bulbs++;
                assertEquals(AltarStructure.BULB_HEIGHT, p.dy());
            }
            if (p.material() == Material.LODESTONE) {
                lodestones++;
                assertEquals(0, p.dx());
                assertEquals(1, p.dy());
                assertEquals(0, p.dz());
            }
        }
        assertEquals(4, bulbs);
        assertEquals(1, lodestones);
        // Sol symétrique est/ouest, et le bras nord ressort
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                if (AltarStructure.inDisc(dx, dz)) {
                    assertEquals(AltarStructure.floor(dx, dz), AltarStructure.floor(-dx, dz));
                }
            }
        }
        assertEquals(Material.WAXED_COPPER_BLOCK, AltarStructure.floor(0, -3));
        assertEquals(Material.WAXED_CUT_COPPER, AltarStructure.floor(0, 3));
        assertEquals(Material.AMETHYST_BLOCK, AltarStructure.floor(1, 1));
    }

    @Test
    void bookPagesFitInABookPage() {
        RitualBook.Settings s = new RitualBook.Settings("Étoile du Nether", 32, 1, 3, true, "1234, 70, -5678 (world)");
        List<String> pages = RitualBook.pages(s);
        assertTrue(pages.size() >= 6);
        for (String page : pages) {
            String plain = Text.plain(Text.mm(page));
            assertTrue(plain.length() <= 240, "page trop longue (" + plain.length() + ") : " + plain);
            assertTrue(plain.split("\n", -1).length <= 14, "trop de lignes : " + plain);
        }
        String all = String.join("\n", pages);
        assertTrue(all.contains("32 crédits"));
        assertTrue(all.contains("2 autres membres"));
        assertTrue(all.contains("de nuit"));
        assertTrue(RitualBook.TITLE.length() <= 32);
        assertEquals("une Étoile du Nether", RitualBook.article("Étoile du Nether"));
        assertEquals("un Lingot de netherite", RitualBook.article("Lingot de netherite"));
        assertEquals("des Élytres", RitualBook.article("Élytres"));
    }

    @Test
    void compassModelIsInThePack() throws Exception {
        Path pack = Path.of("src/main/resources/pack/assets/xsmp");
        String item = Files.readString(pack.resolve("items/compas_geometre.json"));
        assertTrue(item.contains("\"xsmp:item/compas_geometre\""));
        String model = Files.readString(pack.resolve("models/item/compas_geometre.json"));
        assertTrue(model.contains("\"xsmp:item/compas_geometre\""));
        assertTrue(Files.isRegularFile(pack.resolve("textures/item/compas_geometre.png")));
        assertEquals("compas_geometre", GeometerCompass.MODEL.getKey());
    }

    @Test
    void requestOutline() {
        // Un seul chunk : 4 bords, 4 coins
        Set<Long> one = Set.of(ClaimManager.key(0, 0));
        assertEquals(4, ClaimManager.boundary(one).size());
        assertEquals(4, ClaimManager.corners(one).size());
        // Deux chunks côte à côte : 6 bords (le bord commun n'est pas tracé), 4 coins
        Set<Long> two = Set.of(ClaimManager.key(0, 0), ClaimManager.key(1, 0));
        assertEquals(6, ClaimManager.boundary(two).size());
        assertEquals(4, ClaimManager.corners(two).size());
        assertFalse(ClaimManager.boundary(two).contains(new ClaimManager.Edge(16, 0, false)));
        // En L (3 chunks) : 8 bords, 6 coins dont le coin rentrant
        Set<Long> l = Set.of(ClaimManager.key(0, 0), ClaimManager.key(1, 0), ClaimManager.key(0, 1));
        assertEquals(8, ClaimManager.boundary(l).size());
        List<long[]> corners = ClaimManager.corners(l);
        assertEquals(6, corners.size());
        assertTrue(corners.stream().anyMatch(c -> c[0] == 16 && c[1] == 16));
        // Deux chunks qui ne se touchent que par un coin : le point commun compte comme coin
        Set<Long> diagonal = Set.of(ClaimManager.key(0, 0), ClaimManager.key(1, 1));
        assertEquals(8, ClaimManager.boundary(diagonal).size());
        assertEquals(7, ClaimManager.corners(diagonal).size());
        // Le centre d'une ligne de 3 chunks est celui du milieu, même dans le désordre
        ClaimManager.Request r = new ClaimManager.Request("TEST", "x", java.util.UUID.randomUUID(), "x", "world",
                List.of(ClaimManager.key(4, 2), ClaimManager.key(2, 2), ClaimManager.key(3, 2)), 0, 0, List.of(), new ClaimManager.Review());
        assertEquals(ClaimManager.key(3, 2), r.center());
        assertEquals(0, r.review().unreadByPlayer());
        assertEquals(0, r.review().playerStreak());
    }
}
