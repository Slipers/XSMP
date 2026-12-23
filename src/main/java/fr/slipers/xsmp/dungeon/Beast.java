package fr.slipers.xsmp.dungeon;

import org.bukkit.entity.Husk;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Wolf;

/**
 * Les créatures des donjons, trois par lieu. {@code cost} : ce qu'elle prend dans le budget d'une manche ; {@code damage} :
 * dégâts de son coup principal, en difficulté normale.
 */
public enum Beast {
    // La Carrière d'Améthyste
    ECLAT("eclat", "Éclat", Wolf.class, 1.25, 20, 0.33, 0, 0, 0.8f, 1, 5),
    GEODE("geode", "Géode", Husk.class, 1.0, 28, 0.22, 4, 0.4, 0.95f, 2, 4),
    TAILLEUR("tailleur", "Tailleur", Husk.class, 1.2, 60, 0.21, 8, 0.7, 0.98f, 3, 10),
    // La Crypte des Arpenteurs
    LIMIER("limier", "Limier", Wolf.class, 1.15, 17, 0.36, 0, 0, 0.9f, 1, 4),
    SCRIBE("scribe", "Scribe", Husk.class, 1.0, 25, 0.23, 0, 0.2, 0.95f, 2, 5),
    FOSSOYEUR("fossoyeur", "Fossoyeur", Husk.class, 1.05, 36, 0.25, 4, 0.3, 0.95f, 2, 7),
    // La Fonderie Ardente
    SCARABEE("scarabee", "Scarabée-bombe", Wolf.class, 1.05, 15, 0.31, 2, 0, 0.95f, 1, 11),
    VIGIE("vigie", "Vigie", Husk.class, 1.0, 25, 0.23, 2, 0.4, 0.95f, 2, 9),
    AUTOMATE("automate", "Automate", Husk.class, 1.2, 64, 0.22, 8, 0.7, 0.95f, 3, 9);

    public final String model;
    public final String label;
    final Class<? extends Mob> body;
    final double bodyScale;
    final double health;
    final double speed;
    final double armor;
    final double knockback;
    final float modelScale;
    final int cost;
    final double damage;

    Beast(String model, String label, Class<? extends Mob> body, double bodyScale, double health, double speed, double armor, double knockback,
          float modelScale, int cost, double damage) {
        this.model = model;
        this.label = label;
        this.body = body;
        this.bodyScale = bodyScale;
        this.health = health;
        this.speed = speed;
        this.armor = armor;
        this.knockback = knockback;
        this.modelScale = modelScale;
        this.cost = cost;
        this.damage = damage;
    }

    Lair lair() {
        return Lair.OPEN.get(ordinal() / 3);
    }
}
