package fr.slipers.xsmp.minigame;

import fr.slipers.xsmp.duel.BotLevel;

import java.util.UUID;

/**
 * Contre qui l'on s'entraîne : un niveau (trois bots, ou le fantôme de ce niveau en course), ou le record de quelqu'un.
 */
public record Rival(BotLevel level, UUID ghost, String name) {

    public static Rival of(BotLevel level) {
        return new Rival(level, null, null);
    }

    public static Rival record(UUID who, String name) {
        return new Rival(null, who, name);
    }
}
