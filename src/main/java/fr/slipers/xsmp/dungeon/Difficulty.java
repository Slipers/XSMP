package fr.slipers.xsmp.dungeon;

import org.bukkit.Material;

/**
 * {@code count}, {@code health}, {@code damage} : ce que valent les créatures ; {@code follow} : de combien leurs coups
 * montent à chaque palier d'un équipement prêté ; {@code reward} : ce que vaut le butin.
 */
public enum Difficulty {
    FACILE("Facile", "#7bed9f", Material.WOODEN_SWORD, 0.9, 0.85, 0.85, 0.3, 0.6),
    NORMAL("Normal", "#ffd35c", Material.IRON_SWORD, 1.1, 1.1, 1.25, 0.25, 1),
    DIFFICILE("Difficile", "#ff8a3c", Material.DIAMOND_SWORD, 1.3, 1.7, 1.6, 0.2, 1.7),
    CAUCHEMAR("Cauchemar", "#ff5e62", Material.NETHERITE_SWORD, 1.5, 2.5, 2.05, 0.15, 2.8);

    public final String label;
    public final String color;
    public final Material icon;
    final double count;
    final double health;
    final double damage;
    private final double follow;
    final double reward;

    Difficulty(String label, String color, Material icon, double count, double health, double damage, double follow, double reward) {
        this.label = label;
        this.color = color;
        this.icon = icon;
        this.count = count;
        this.health = health;
        this.damage = damage;
        this.follow = follow;
        this.reward = reward;
    }

    /** Ce que valent leurs coups face à un équipement prêté à ce palier : il s'améliore à chaque salle, elles aussi. */
    double damage(int tier) {
        return damage * (1 + follow * tier);
    }

    public String colored() {
        return "<" + color + ">" + label + "</" + color + ">";
    }

    /** Ce que vaut le butin par rapport au mode Normal. */
    public double loot() {
        return reward;
    }

    public String key() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    public static Difficulty parse(String s) {
        for (Difficulty d : values()) {
            if (d.name().equalsIgnoreCase(s)) {
                return d;
            }
        }
        return NORMAL;
    }
}
