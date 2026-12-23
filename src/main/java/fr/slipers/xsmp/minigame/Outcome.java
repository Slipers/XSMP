package fr.slipers.xsmp.minigame;

import java.util.List;
import java.util.UUID;

/** Le résultat d'une partie, pour l'écran de fin. */
public record Outcome(Game game, Stage stage, boolean training, Rival rival, int rounds, List<Row> rows, int place, Race race, int coins, String origin, long at) {

    /** Une ligne du classement ; {@code score} : points ou temps. */
    public record Row(UUID id, String name, String color, boolean bot, String score, int place) {
    }

    /** En course : son temps (0 : pas arrivé), son meilleur d'avant (0 : aucun), et ce qu'il a battu. Temps en ticks. */
    public record Race(int time, int before, boolean best, boolean server, Medal medal, int rival) {
    }

    public boolean won() {
        return place == 1;
    }
}
