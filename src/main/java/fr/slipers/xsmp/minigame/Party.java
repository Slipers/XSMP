package fr.slipers.xsmp.minigame;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Une salle d'attente : ceux qui vont jouer ensemble, et à quoi. Elle reste après la partie, pour en refaire une. */
public final class Party {

    final int id;
    UUID owner;
    Game game;
    /** Null : tirée au sort au départ. */
    Stage stage;
    int rounds;
    /** Tout le monde peut y entrer sans invitation. */
    boolean open;
    final boolean training;
    final Rival rival;
    final Map<UUID, String> members = new LinkedHashMap<>();
    MiniMatch match;
    Stage last;

    Party(int id, UUID owner, String name, Game game, Stage stage, int rounds, boolean open, boolean training, Rival rival) {
        this.id = id;
        this.owner = owner;
        this.game = game;
        this.stage = stage;
        this.rounds = rounds;
        this.open = open;
        this.training = training;
        this.rival = rival;
        members.put(owner, name);
    }

    public UUID owner() {
        return owner;
    }

    public String ownerName() {
        return members.getOrDefault(owner, "?");
    }

    public Game game() {
        return game;
    }

    public Stage stage() {
        return stage;
    }

    public int rounds() {
        return rounds;
    }

    public boolean open() {
        return open;
    }

    public boolean training() {
        return training;
    }

    public Rival rival() {
        return rival;
    }

    public List<UUID> members() {
        return List.copyOf(members.keySet());
    }

    public String name(UUID id) {
        return members.getOrDefault(id, "?");
    }

    /** La map se prépare ou la partie se joue. */
    public boolean started() {
        return match != null;
    }

    /** Préparation de la map, de 0 à 1 ; −1 : rien ne se prépare. */
    public double progress() {
        return match != null && match.state == MiniMatch.State.PREPARING ? match.ground.progress() : -1;
    }

    /** Le même, en pour cent du chargement complet : la suite, c'est son jeu qui reçoit la map. */
    public int percent() {
        return (int) Math.round(Math.max(0, progress()) * MiniMatch.PREPARED);
    }

    /** La map qui se prépare ou se joue. */
    public Stage playing() {
        return match == null ? null : match.stage;
    }
}
