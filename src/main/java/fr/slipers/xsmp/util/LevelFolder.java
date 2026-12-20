package fr.slipers.xsmp.util;

import org.bukkit.Bukkit;

import java.io.File;

/**
 * Le dossier du monde principal : celui qui contient {@code level.dat}, {@code players/} et {@code datapacks/}. Depuis
 * Paper 26, {@code World#getWorldFolder()} donne {@code world/dimensions/minecraft/overworld}, trois niveaux plus bas.
 */
public final class LevelFolder {

    private LevelFolder() {
    }

    /** Null si {@code level.dat} est introuvable. */
    public static File find() {
        return above(Bukkit.getWorlds().getFirst().getWorldFolder());
    }

    /** Le dossier du monde principal, ou à défaut celui que donne le jeu. */
    public static File get() {
        File f = find();
        return f != null ? f : Bukkit.getWorlds().getFirst().getWorldFolder();
    }

    /** Remonte depuis ce dossier jusqu'à celui de {@code level.dat} (null : introuvable). */
    static File above(File folder) {
        File f = folder.getAbsoluteFile();
        for (int i = 0; i < 6 && f != null; i++, f = f.getParentFile()) {
            if (new File(f, "level.dat").isFile()) {
                return f;
            }
        }
        return null;
    }
}
