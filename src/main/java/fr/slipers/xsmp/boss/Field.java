package fr.slipers.xsmp.boss;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.List;

/** Là où une créature se bat : le rituel, une salle de donjon. */
public interface Field {

    /** Le milieu du terrain, au sol. */
    Location center();

    /** Au-delà de cette distance du milieu, la créature est ramenée. */
    double radius();

    /** Les joueurs que la créature vise (vivants, dans le combat). */
    List<Player> fighters();

    /** Ceux qui voient les titres et les messages du combat. */
    Collection<? extends Player> viewers();

    /** Marque une entité comme faisant partie du combat (corps, objets, serviteurs). */
    void tag(Entity e);

    /** Vrai pour une créature du même camp (pas de coups entre elles). */
    boolean ally(Entity e);

    /** Un point libre au sol, entre ces deux distances du milieu. */
    Location spot(double min, double max);

    /** Des serviteurs apparaissent (boss à mi-vie). */
    default void minions(Location near, int perCall) {
    }
}
