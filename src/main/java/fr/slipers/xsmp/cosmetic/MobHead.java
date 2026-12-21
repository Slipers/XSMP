package fr.slipers.xsmp.cosmetic;

import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.LivingEntity;

import java.util.HashMap;
import java.util.Map;

/**
 * Où est la tête d'un mob, pour y poser un chapeau (déguisements) : le dessus du crâne, sa largeur, et le cou autour
 * duquel elle bascule quand il regarde en bas ou en haut. En blocs, à taille 1 ; « avant » : vers où il regarde.
 *
 * @param top     hauteur du dessus de la tête
 * @param forward avancée du milieu de la tête
 * @param width   largeur de la tête
 * @param pivotY  hauteur du cou
 * @param pivotF  avancée du cou
 * @param nods    la tête suit le regard (faux : le mob est d'un bloc, comme un slime)
 * @param height  taille du mob
 * @param body    largeur du mob
 */
public record MobHead(double top, double forward, double width, double pivotY, double pivotF, boolean nods, double height, double body) {

    /** Mesures prises dans les modèles du jeu (26.4.1) : type, dessus, avancée, largeur, cou (hauteur, avancée). */
    private static final Map<String, double[]> HEADS = new HashMap<>();

    static {
        for (String line : """
            allay 0.59 0 0.31 0.28 0
            armadillo 0.4 0.47 0.25 0.31 0.44
            axolotl 0.47 0.41 0.5 0.28 0.25
            bat 0.63 0 0.25 0.44 0
            blaze 1.75 0 0.5 1.5 0
            bogged 2 0 0.5 1.5 0
            breeze 1.75 0 0.5 1.25 0
            camel 1.88 0.97 0.44 1.44 0.63
            cat 0.55 0.48 0.25 0.45 0.45
            cave_spider 0.57 0.31 0.35 0.39 0.13
            chicken 0.94 0.28 0.25 0.56 0.25
            cod 0.25 0.09 0.13 0.13 0
            copper_golem 1 0 0.5 0.69 0
            cow 1.5 0.69 0.5 1.25 0.5
            creaking 2.5 0 0.38 1.88 0
            creeper 1.63 0 0.5 1.13 0
            dolphin 0.56 0.5 0.5 0.38 0.5
            donkey 1.74 0.81 0.33 1.09 0.65
            drowned 2 0 0.5 1.5 0
            enderman 2.81 0 0.5 2.31 0
            evoker 1.99 0 0.47 1.41 0
            fox 0.59 0.31 0.5 0.47 0.19
            frog 0.38 -0.03 0.44 0.25 -0.19
            frostbite 2 0 0.5 1.5 0
            giant 12.01 0 3 9.01 0
            goat 1.31 0.59 0.31 0.63 0
            hoglin 1.5 1.13 0.87 1.38 0.75
            horse 2.2 1.03 0.41 1.38 0.83
            husk 2.13 0 0.53 1.59 0
            illusioner 1.99 0 0.47 1.41 0
            iron_golem 2.69 0.22 0.5 1.94 0.13
            llama 2.06 0.56 0.5 1.06 0.38
            mooshroom 1.5 0.69 0.5 1.25 0.5
            mule 1.84 0.86 0.34 1.15 0.69
            ocelot 0.69 0.59 0.31 0.56 0.56
            panda 1.09 1.03 0.81 0.78 1.06
            parched 2 0 0.5 1.5 0
            parrot 0.61 0.17 0.13 0.52 0.17
            phantom 1.61 0.6 0.44 1.48 0.44
            pig 1 0.63 0.5 0.75 0.38
            piglin 2 0 0.63 1.5 0
            piglin_brute 2 0 0.63 1.5 0
            pillager 1.99 0 0.47 1.41 0
            polar_bear 1.28 1.16 0.53 1.05 1.2
            rabbit 0.75 0.19 0.31 0.56 0.09
            ravager 2.19 1.09 1 0.94 0.72
            salmon 0.38 0.54 0.13 0.25 0.45
            sheep 1.38 0.63 0.38 1.13 0.5
            shulker 0.75 0 0.38 0.75 0
            skeleton 2 0 0.5 1.5 0
            skeleton_horse 2 0.93 0.37 1.25 0.75
            sniffer 1.25 1.59 0.81 0.78 1.22
            snow_golem 1.75 0 0.5 1.25 0
            spider 0.81 0.44 0.5 0.56 0.19
            stray 2 0 0.5 1.5 0
            trader_llama 2.06 0.56 0.5 1.06 0.38
            turtle 0.38 0.63 0.38 0.31 0.63
            vex 0.72 0 0.31 0.41 0
            villager 1.99 0 0.47 1.41 0
            vindicator 1.99 0 0.47 1.41 0
            wandering_trader 1.99 0 0.47 1.41 0
            warden 3.13 0 1 2.13 0
            witch 1.99 0 0.47 1.41 0
            wither_skeleton 2.4 0 0.6 1.8 0
            wolf 0.84 0.44 0.38 0.66 0.44
            zoglin 1.5 1.13 0.87 1.38 0.75
            zombie 2 0 0.5 1.5 0
            zombie_horse 2 0.93 0.37 1.25 0.75
            zombie_villager 2.13 0 0.5 1.5 0
            zombified_piglin 2 0 0.63 1.5 0
                """.split("\n")) {
            String[] s = line.trim().split(" ");
            if (s.length == 6) {
                double[] v = new double[5];
                for (int i = 0; i < 5; i++) {
                    v[i] = Double.parseDouble(s[i + 1]);
                }
                HEADS.put(s[0], v);
            }
        }
    }

    /** La tête de ce mob ; sans mesure (slime, ghast, poisson...) : le dessus de son corps entier. */
    public static MobHead of(LivingEntity mob) {
        double scale = scale(mob);
        double height = mob.getHeight() / scale;
        double body = mob.getWidth() / scale;
        double[] v = HEADS.get(mob.getType().getKey().getKey());
        return v == null ? new MobHead(height, 0, body, 0, 0, false, height, body)
                : new MobHead(v[0], v[1], v[2], v[3], v[4], true, height, body);
    }

    public static double scale(LivingEntity mob) {
        AttributeInstance a = mob.getAttribute(Attribute.SCALE);
        return a == null ? 1 : a.getValue();
    }

    /** Taille du modèle de chapeau sur cette tête (sur un joueur, il déborde du même tiers). */
    double hatScale() {
        return 1.4 * Math.max(0.2, width);
    }

    /** Ce que ce cosmétique ajoute au-dessus de la tête. */
    public double extra(Cosmetic head) {
        return head == null ? 0 : switch (head) {
            case HAT -> 0.69 * hatScale();
            case CROWN -> 0.47 * hatScale();
            case HALO -> 0.6 * Math.max(0.2, width);
            default -> 0;
        };
    }
}
