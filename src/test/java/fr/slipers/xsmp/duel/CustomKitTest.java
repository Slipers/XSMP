package fr.slipers.xsmp.duel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Le kit perso : il se garde en texte sans rien perdre, et ne laisse rien entrer hors du catalogue et de ses limites. */
class CustomKitTest {

    @Test
    void catalogue() {
        for (CustomKit.Category c : CustomKit.Category.values()) {
            assertTrue(CustomKit.things(c).size() <= 24, c + " : 4 lignes de 6 au plus dans le menu");
            for (CustomKit.Thing t : CustomKit.things(c)) {
                assertNotNull(t.material(), t.key());
                assertEquals(t.key().contains("/"), t.potion() != null, t.key());
                assertTrue(t.enchants().size() <= 6, t.key() + " : 6 réglages au plus dans le menu");
                t.enchants().keySet().forEach(e -> assertNotEquals(e, CustomKit.enchantName(e), "pas de nom français"));
            }
        }
    }

    @Test
    void poserRangerGarder() {
        CustomKit k = new CustomKit();
        assertTrue(k.isEmpty());
        assertEquals(0, k.put(0, CustomKit.thing("diamond_sword")));
        assertEquals(39, k.put(1, CustomKit.thing("iron_helmet")), "l'armure va à sa place");
        assertEquals(1, k.put(39, CustomKit.thing("golden_apple")), "pas de pomme sur la tête");
        assertEquals(Kit.OFFHAND, k.put(Kit.OFFHAND, CustomKit.thing("shield")));
        k.level(0, "sharpness", 9);
        k.level(0, "protection", 3);
        k.level(39, "protection", 4);
        k.level(39, "blast_protection", 2);
        k.amount(1, 999);
        assertEquals(5, k.get(0).level("sharpness"));
        assertEquals(0, k.get(0).level("protection"), "pas de protection sur une épée");
        assertEquals(0, k.get(39).level("protection"), "une seule protection à la fois");
        assertEquals(64, k.get(1).amount());
        assertFalse(k.swap(0, 39));
        assertTrue(k.swap(0, 5));
        assertNull(k.get(0));

        String text = k.toString();
        assertEquals(text, CustomKit.parse(text).toString());
        assertEquals("1=golden_apple*64|5=diamond_sword*1+sharpness:5|39=iron_helmet*1+blast_protection:2|40=shield*1", text);
    }

    @Test
    void fichierModifieALaMain() {
        assertTrue(CustomKit.parse(null).isEmpty());
        CustomKit k = CustomKit.parse("0=command_block*64|99=shield*1|abc|3=ender_pearl*500+sharpness:200|38=diamond_sword*1|4=diamond_sword*1+sharpness:255");
        assertEquals("3=ender_pearl*16|4=diamond_sword*1+sharpness:5", k.toString());
    }

    @Test
    void plein() {
        CustomKit k = new CustomKit();
        for (int i = 0; i < 36; i++) {
            assertEquals(i, k.put(k.nextFree(0), CustomKit.thing("cobblestone")));
        }
        assertEquals(-1, k.nextFree(0));
        assertEquals(-1, k.put(36, CustomKit.thing("cobblestone")));
        assertEquals(36, k.put(0, CustomKit.thing("leather_boots")));
    }
}
