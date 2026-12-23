package fr.slipers.xsmp.minigame;

import fr.slipers.xsmp.duel.BotLevel;

/** Les médailles des courses : battre le temps du fantôme de ce niveau. */
public enum Medal {
    BRONZE("bronze", "Bronze", "#e08a4f", BotLevel.EASY),
    SILVER("argent", "Argent", "#cfd9e6", BotLevel.MEDIUM),
    GOLD("or", "Or", "#ffcf4d", BotLevel.HARD),
    DIAMOND("diamant", "Diamant", "#6ff2ff", BotLevel.EXPERT);

    public final String key;
    public final String label;
    public final String color;
    public final BotLevel level;

    Medal(String key, String label, String color, BotLevel level) {
        this.key = key;
        this.label = label;
        this.color = color;
        this.level = level;
    }

    public String colored() {
        return "<" + color + ">" + label + "</" + color + ">";
    }
}
