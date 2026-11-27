package fr.slipers.xsmp.util;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;

/**
 * Caractères de la police "xsmp:icons" du pack de ressources (badges, emojis, espaces).
 * Les codes doivent correspondre à tools/design/BadgeDesigner.java.
 */
public final class Glyphs {

    public static final Key FONT = Key.key("xsmp", "icons");
    /** Espace de 2 px (= 1 px d'interface) entre un badge et un pseudo. */
    public static final char SPACE = '';

    private Glyphs() {
    }

    /** Un glyphe du pack, en blanc (pas de teinte) et sans ombre portée. */
    public static Component glyph(char ch) {
        return Component.text(String.valueOf(ch))
                .font(FONT)
                .color(NamedTextColor.WHITE)
                .shadowColor(ShadowColor.none());
    }

    public static Component space() {
        return Component.text(String.valueOf(SPACE)).font(FONT);
    }
}
