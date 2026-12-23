package fr.slipers.xsmp.dungeon;

import org.bukkit.Color;

/** Ce qui distingue une élite : sa couleur et son avantage. */
enum Affix {
    BLINDE("Blindé", "#b8c9dd", 0xb8c9dd),
    RAPIDE("Rapide", "#8fe8ff", 0x9ff0ff),
    EXPLOSIF("Explosif", "#ffa05c", 0xffb27a),
    VAMPIRE("Vampire", "#ff7a9a", 0xff9ab2);

    final String label;
    final String color;
    final Color tint;

    Affix(String label, String color, int tint) {
        this.label = label;
        this.color = color;
        this.tint = Color.fromRGB(tint);
    }
}
