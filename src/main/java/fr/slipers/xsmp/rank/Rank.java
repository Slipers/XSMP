package fr.slipers.xsmp.rank;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

import java.util.Locale;

/**
 * Rangs du serveur. Un joueur a le rang le plus haut dont il possède la permission
 * (donnée par un groupe LuckPerms) ; sans permission, il est Préparationnaire.
 * Minorant est automatique : il remplace le badge du joueur qui a le plus de morts.
 */
public enum Rank {

    MAJORANT("majorant", "Majorant", '', NamedTextColor.RED, TextColor.color(0xff5b50), 300, "majorant"),
    MAIRE("maire", "Maire", '', NamedTextColor.YELLOW, TextColor.color(0xffd23f), 200, "maire"),
    MVP("mvp", "MVP", (char) 0xE005, NamedTextColor.AQUA, TextColor.color(0x5ce9f5), 150, "mvp"),
    PREPARATIONNAIRE("preparationnaire", "Préparationnaire", '', NamedTextColor.GRAY, TextColor.color(0xbdbdc6), 100, "default"),
    MINORANT("minorant", "Minorant", '', NamedTextColor.DARK_PURPLE, TextColor.color(0xb87dff), 0, null);

    private final String id;
    private final String label;
    private final char glyph;
    private final NamedTextColor teamColor;
    private final TextColor nameColor;
    private final int listOrder;
    private final String luckPermsGroup;

    Rank(String id, String label, char glyph, NamedTextColor teamColor, TextColor nameColor, int listOrder, String luckPermsGroup) {
        this.id = id;
        this.label = label;
        this.glyph = glyph;
        this.teamColor = teamColor;
        this.nameColor = nameColor;
        this.listOrder = listOrder;
        this.luckPermsGroup = luckPermsGroup;
    }

    public String id() {
        return id;
    }

    public String label() {
        return label;
    }

    public char glyph() {
        return glyph;
    }

    /** Couleur du pseudo dans le nametag (les équipes n'acceptent que les 16 couleurs de base). */
    public NamedTextColor teamColor() {
        return teamColor;
    }

    /** Couleur exacte du pseudo dans le chat. */
    public TextColor nameColor() {
        return nameColor;
    }

    /** Ordre dans la tab list (plus grand = plus haut). */
    public int listOrder() {
        return listOrder;
    }

    public String permission() {
        return "xsmp.rank." + id;
    }

    /** Groupe LuckPerms (null pour Minorant, attribué automatiquement). */
    public String luckPermsGroup() {
        return luckPermsGroup;
    }

    /** Rang donné par le plugin (Minorant) et non par une permission. */
    public boolean automatic() {
        return luckPermsGroup == null;
    }

    public static Rank byName(String input) {
        String s = input.toLowerCase(Locale.ROOT);
        for (Rank r : values()) {
            if (r.id.equals(s) || r.label.equalsIgnoreCase(input)) {
                return r;
            }
        }
        return switch (s) {
            case "prepa", "prépa", "default", "joueur" -> PREPARATIONNAIRE;
            default -> null;
        };
    }
}
