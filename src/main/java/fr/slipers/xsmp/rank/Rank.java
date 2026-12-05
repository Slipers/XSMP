package fr.slipers.xsmp.rank;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

import java.util.Locale;

/**
 * Rangs du serveur, du plus important au moins important. Un joueur a le rang le plus haut dont il possède la
 * permission (donnée par un groupe LuckPerms) ; les ops et les admins XSMP ont Admin ; sans rien, il est Prépa.
 * Automatiques : Minorant remplace le tag du joueur qui a le plus de morts, Void est celui des candidats en
 * salle d'attente. Tags dessinés avec tools.lamico.net/rank-gen (style « Rounded Tag ») puis retouchés.
 */
public enum Rank {

    ADMIN("admin", "Admin", '', NamedTextColor.RED, TextColor.color(0xff6b5e), 500, "admin"),
    MATHEUX("matheux", "Matheux", '', NamedTextColor.GOLD, TextColor.color(0xfdd835), 400, "matheux"),
    MODO("modo", "Modo", '', NamedTextColor.AQUA, TextColor.color(0x4fc8f7), 300, "modo"),
    PREPA("prepa", "Prépa", '', NamedTextColor.GRAY, TextColor.color(0xbdbdc6), 100, "default"),
    MINORANT("minorant", "Minorant", '', NamedTextColor.DARK_PURPLE, TextColor.color(0xb87dff), 10, null),
    VOID("void", "Void", '', NamedTextColor.DARK_GRAY, TextColor.color(0x8f8fb3), 0, null);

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

    /** Groupe LuckPerms (null pour Minorant et Void, attribués automatiquement). */
    public String luckPermsGroup() {
        return luckPermsGroup;
    }

    /** Rang donné par le plugin (Minorant, Void) et non par une permission. */
    public boolean automatic() {
        return luckPermsGroup == null;
    }

    /** Rang par défaut (groupe LuckPerms « default »). */
    public boolean isDefault() {
        return this == PREPA;
    }

    public static Rank byName(String input) {
        String s = input.toLowerCase(Locale.ROOT);
        for (Rank r : values()) {
            if (r.id.equals(s) || r.label.equalsIgnoreCase(input)) {
                return r;
            }
        }
        return switch (s) {
            case "prépa", "preparationnaire", "préparationnaire", "default", "joueur" -> PREPA;
            case "majorant", "math" -> MATHEUX;
            case "mod", "moderateur", "modérateur" -> MODO;
            default -> null;
        };
    }
}
