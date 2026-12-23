package fr.slipers.xsmp.doom;

import fr.slipers.xsmp.dungeon.Lair;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/** Où en est un joueur dans l'histoire de Doom. */
public final class Story {

    /** Les cinq chapitres, dans l'ordre. */
    public static final String[] CHAPTERS = {"Le masque brisé", "Trois mondes", "La forge", "L'épreuve", "Doom"};

    final UUID id;
    String name;
    /** Tous les fragments trouvés depuis le début. */
    int found;
    final Set<Lair> relics = EnumSet.noneOf(Lair.class);
    final Set<DoomPiece> forged = EnumSet.noneOf(DoomPiece.class);
    /** Le jour du premier fragment, puis celui de l'éveil (null : pas encore). */
    String begun;
    String awake;

    Story(UUID id, String name) {
        this.id = id;
        this.name = name;
    }

    public int found() {
        return found;
    }

    public boolean has(Lair l) {
        return relics.contains(l);
    }

    public boolean has(DoomPiece p) {
        return forged.contains(p);
    }

    public boolean begun() {
        return begun != null;
    }

    public boolean awake() {
        return awake != null;
    }

    public String awakeDate() {
        return awake;
    }

    /** Le chapitre en cours, de 1 à 5 (5 : l'histoire est finie). */
    public int chapter() {
        return awake != null ? 5 : forged.size() == DoomPiece.values().length ? 4 : relics.containsAll(Lair.OPEN) ? 3 : begun != null ? 2 : 1;
    }
}
