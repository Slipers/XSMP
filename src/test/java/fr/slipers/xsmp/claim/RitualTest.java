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
        RitualBook.Settings s = new RitualBook.Settings("Étoile du Nether", 32, 1, 3, true);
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
        // Plus de coordonnées : la boussole mène à l'autel intact ; les ruines acceptent les paliers
        assertFalse(all.contains("Autel :"));
        assertFalse(all.matches("(?s).*-?\\d+, -?\\d+, -?\\d+.*"));
        assertTrue(all.contains("autel intact"));
        assertTrue(all.contains("météorite"));
        assertTrue(all.contains("n'importe quel autel"));
        assertTrue(all.contains("tombe en ruines"));
        assertTrue(RitualBook.TITLE.length() <= 32);
        assertEquals("une Étoile du Nether", RitualBook.article("Étoile du Nether"));
        assertEquals("un Lingot de netherite", RitualBook.article("Lingot de netherite"));
        assertEquals("des Élytres", RitualBook.article("Élytres"));
    }

    @Test
    void tiersGoUpInIronThenStayAt32Diamonds() {
        assertEquals(List.of("IRON_INGOT:32", "IRON_INGOT:64", "IRON_INGOT:128", "IRON_INGOT:256", "IRON_INGOT:512", "IRON_INGOT:1024", "DIAMOND:32"),
                RitualTiers.DEFAULT);
        assertEquals(2, RitualTiers.CREDITS);
        List<RitualTiers.Offering> tiers = List.of(new RitualTiers.Offering(1, Material.IRON_INGOT, 1024, 2), new RitualTiers.Offering(2, Material.DIAMOND, 32, 2));
        assertTrue(RitualTiers.at(0, tiers, Material.NETHER_STAR, 32).star());
        assertEquals(1024, RitualTiers.at(1, tiers, Material.NETHER_STAR, 32).amount());
        for (int stage : new int[]{2, 3, 10, 500}) {
            assertEquals(new RitualTiers.Offering(stage, Material.DIAMOND, 32, 2), RitualTiers.at(stage, tiers, Material.NETHER_STAR, 32));
        }
    }

    @Test
    void ruinsStayInTheDiscKeepTheDaisAndNeverOverlap() {
        for (int wear = 1; wear <= AltarStructure.MAX_WEAR; wear++) {
            List<AltarStructure.RuinPiece> ruins = AltarStructure.worn(wear);
            Set<String> seen = new HashSet<>();
            java.util.Map<String, Material> ground = new java.util.HashMap<>();
            for (AltarStructure.RuinPiece p : ruins) {
                if (p.dy() == 0) {
                    ground.put(p.dx() + "," + p.dz(), p.material());
                }
            }
            boolean lodestone = false;
            for (AltarStructure.RuinPiece p : ruins) {
                assertTrue(AltarStructure.inDisc(p.dx(), p.dz()), "hors du disque : " + p);
                assertTrue(seen.add(p.dx() + "," + p.dy() + "," + p.dz()), "deux blocs au même endroit (usure " + wear + ") : " + p);
                boolean dais = Math.abs(p.dx()) <= 1 && Math.abs(p.dz()) <= 1;
                if (p.dy() == 1 && dais && p.material() != Material.AIR && wear < AltarStructure.MAX_WEAR) {
                    // Tant que l'autel vit, le socle reste libre (sauf la magnétite) : les offrandes doivent pouvoir s'y poser
                    assertEquals(0, p.dx(), "bloc sur le socle : " + p);
                    assertEquals(0, p.dz(), "bloc sur le socle : " + p);
                    assertEquals(Material.LODESTONE, p.material());
                    lodestone = true;
                }
                if (p.dy() == 1 && (p.material() == Material.SHORT_GRASS || p.material() == Material.FERN || p.material() == Material.WILDFLOWERS)) {
                    Material soil = ground.get(p.dx() + "," + p.dz());
                    assertTrue(soil == Material.MOSS_BLOCK || soil == Material.GRASS_BLOCK || soil == Material.COARSE_DIRT,
                            "plante sans terre (usure " + wear + ") : " + p + " sur " + soil);
                }
            }
            // La magnétite tient jusqu'à la mort de l'autel
            assertEquals(wear < AltarStructure.MAX_WEAR, lodestone, "magnétite à l'usure " + wear);
            // Chaque pilier a perdu son ampoule, qui gît au sol, oxydée ; les moignons ne repoussent jamais
            long bulbs = ruins.stream().filter(p -> p.material() == Material.WAXED_OXIDIZED_COPPER_BULB).count();
            assertEquals(AltarStructure.PILLARS.length, bulbs);
            for (int i = 0; i < AltarStructure.PILLARS.length; i++) {
                assertTrue(AltarStructure.stub(i, wear) <= AltarStructure.stub(i, Math.max(1, wear - 1)), "le pilier " + i + " repousse");
                assertEquals(AltarStructure.RUIN_HEIGHTS[i] - AltarStructure.stub(i, wear), AltarStructure.rubble(i, wear).size());
            }
            // Chaque cran se voit : au moins une douzaine de blocs changent par rapport au précédent
            if (wear > 1) {
                java.util.Map<String, Material> before = new java.util.HashMap<>();
                AltarStructure.worn(wear - 1).forEach(p -> before.put(p.dx() + "," + p.dy() + "," + p.dz(), p.material()));
                long changed = ruins.stream().filter(p -> before.get(p.dx() + "," + p.dy() + "," + p.dz()) != p.material()).count();
                assertTrue(changed >= 12, "usure " + wear + " trop discrète : " + changed + " blocs changent");
            }
        }
        for (int i = 0; i < AltarStructure.PILLARS.length; i++) {
            assertEquals(AltarStructure.BULB_HEIGHT - AltarStructure.RUIN_HEIGHTS[i], AltarStructure.fallenPieces(i).size());
        }
        assertEquals(AltarStructure.worn(1), AltarStructure.ruins());
        assertEquals(Material.WAXED_OXIDIZED_COPPER, AltarStructure.ruinFloor(0, -3));
        assertEquals(Material.AMETHYST_BLOCK, AltarStructure.ruinFloor(1, 1));
        assertEquals(Material.TUFF, AltarStructure.wornFloor(1, 1, 3));
        assertEquals(Material.AMETHYST_BLOCK, AltarStructure.wornFloor(0, 1, 4));
    }

    @Test
    void altarWearsOneStepAtATime() {
        assertEquals("intact", Altar.stateName(0));
        assertEquals("brisé", Altar.stateName(1));
        assertEquals("usé", Altar.stateName(2));
        assertEquals("épuisé", Altar.stateName(3));
        assertEquals(AltarStructure.MAX_WEAR, Altar.DEAD);
        // Un ancien autel brisé (avant l'usure par crans) reprend au premier cran ; un autel intact reste intact
        org.bukkit.configuration.file.YamlConfiguration old = new org.bukkit.configuration.file.YamlConfiguration();
        old.set("monde", "world");
        old.set("brise", true);
        Altar broken = Altar.read(3, old);
        assertEquals(1, broken.wear());
        assertTrue(broken.broken());
        assertTrue(broken.acceptsTiers());
        old.set("brise", false);
        assertEquals(0, Altar.read(4, old).wear());
        // L'usure est enregistrée et relue telle quelle
        org.bukkit.configuration.file.YamlConfiguration saved = new org.bukkit.configuration.file.YamlConfiguration();
        broken.wear = 3;
        broken.write(saved);
        Altar again = Altar.read(3, saved);
        assertEquals(3, again.wear());
        assertFalse(again.acceptsTiers());
        assertTrue(saved.getBoolean("brise"));
    }

    @Test
    void terrainPositionsSurviveTheRoundTrip() {
        int[][] points = {{0, 0, 0}, {-30_000_000 + 5, -64, 29_999_990}, {1234, 319, -5678}, {-1, -1, -1}, {16, 2031, -2048 + 1}};
        for (int[] p : points) {
            long packed = AltarSnapshot.pack(p[0], p[1], p[2]);
            assertEquals(p[0], AltarSnapshot.unpackX(packed));
            assertEquals(p[1], AltarSnapshot.unpackY(packed));
            assertEquals(p[2], AltarSnapshot.unpackZ(packed));
        }
        long chunk = AltarSnapshot.chunkKey(-3, 7);
        assertEquals(-3, AltarSnapshot.chunkX(chunk));
        assertEquals(7, AltarSnapshot.chunkZ(chunk));
    }

    @Test
    void sanctuaryBiomeIsInThePlugin() throws Exception {
        String biome = Files.readString(Path.of("src/main/resources/sanctuaire/biome.json"));
        assertTrue(biome.contains("\"minecraft:visual/sky_color\""));
        assertTrue(biome.contains("\"grass_color\""));
        assertTrue(biome.contains("\"minecraft:firefly\""));
        assertEquals("xsmp:sanctuaire", Sanctuary.KEY.toString());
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
