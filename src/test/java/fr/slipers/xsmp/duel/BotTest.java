package fr.slipers.xsmp.duel;

import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Bots d'entraînement : noms des difficultés et visée des projectiles. */
class BotTest {

    @Test
    void difficultes() {
        assertEquals(BotLevel.HARD, BotLevel.parse("Difficile"));
        assertEquals(BotLevel.EASY, BotLevel.parse("facile"));
        assertNull(BotLevel.parse("epee"));
        for (BotLevel l : BotLevel.values()) {
            assertNull(Kit.parse(l.key), "une difficulté ne doit pas être prise pour un kit : " + l.key);
        }
    }

    /** Vol d'une flèche ou d'une perle comme dans le jeu : elle doit passer tout près de la cible. */
    @Test
    void trajectoire() {
        double[][] shots = {{3, 0.05}, {1.5, 0.03}};
        for (double[] s : shots) {
            for (double far : new double[]{5, 15, 28}) {
                for (double up : new double[]{-4, 0, 5}) {
                    Vector target = new Vector(far * 0.6, up, far * 0.8);
                    Vector v = Bot.arc(new Vector(), target, s[0], s[1]);
                    assertEquals(s[0], v.length(), 1.0e-6);
                    Vector at = new Vector();
                    double best = Double.MAX_VALUE;
                    for (int t = 0; t < 80; t++) {
                        for (int k = 1; k <= 20; k++) {
                            best = Math.min(best, at.clone().add(v.clone().multiply(k / 20.0)).distance(target));
                        }
                        at.add(v);
                        v.multiply(0.99).setY(v.getY() - s[1]);
                    }
                    assertTrue(best < 0.45, "vitesse " + s[0] + ", distance " + far + ", hauteur " + up + " : raté de " + best);
                }
            }
        }
    }
}
