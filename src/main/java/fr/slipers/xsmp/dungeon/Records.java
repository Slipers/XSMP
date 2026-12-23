package fr.slipers.xsmp.dungeon;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

/** Meilleurs temps, manches atteintes et compteurs de chacun (donjons.yml). */
public final class Records {

    /** {@code value} : des secondes, ou la manche atteinte pour un donjon sans fin. */
    public record Best(int value, String names) {
    }

    public record Row(String name, int wins, int runs, int kills) {
    }

    private final File file;
    private final Logger log;
    private YamlConfiguration y = new YamlConfiguration();

    Records(File file, Logger log) {
        this.file = file;
        this.log = log;
    }

    void load() {
        y = file.isFile() ? YamlConfiguration.loadConfiguration(file) : new YamlConfiguration();
    }

    void save() {
        try {
            y.save(file);
        } catch (IOException e) {
            log.warning("donjons.yml : " + e.getMessage());
        }
    }

    private static String key(DungeonRun.Settings s) {
        return "records." + s.lair().key() + "." + s.difficulty().key() + "." + (s.endless() ? "sans-fin" : s.rounds());
    }

    public Best best(DungeonRun.Settings s) {
        String k = key(s);
        return y.isSet(k + ".valeur") ? new Best(y.getInt(k + ".valeur"), y.getString(k + ".joueurs", "?")) : null;
    }

    /** Vrai si c'est un nouveau record. */
    boolean offer(DungeonRun.Settings s, int value, String names) {
        Best b = best(s);
        if (b != null && (s.endless() ? value <= b.value() : value >= b.value())) {
            return false;
        }
        String k = key(s);
        y.set(k + ".valeur", value);
        y.set(k + ".joueurs", names);
        y.set(k + ".date", LocalDate.now().toString());
        return true;
    }

    int count(UUID id, String what) {
        return y.getInt("joueurs." + id + "." + what);
    }

    void add(UUID id, String name, String what, int n) {
        String k = "joueurs." + id;
        y.set(k + ".nom", name);
        y.set(k + "." + what, y.getInt(k + "." + what) + n);
    }

    /** Victoires d'aujourd'hui, celle-ci comprise. */
    int winToday(UUID id) {
        String k = "joueurs." + id + ".jour";
        String today = LocalDate.now().toString();
        int n = today.equals(y.getString(k + ".date")) ? y.getInt(k + ".victoires") + 1 : 1;
        y.set(k + ".date", today);
        y.set(k + ".victoires", n);
        return n;
    }

    int winsToday(UUID id) {
        String k = "joueurs." + id + ".jour";
        return LocalDate.now().toString().equals(y.getString(k + ".date")) ? y.getInt(k + ".victoires") : 0;
    }

    /** Les joueurs, des plus victorieux aux autres. */
    public List<Row> top() {
        List<Row> list = new ArrayList<>();
        var s = y.getConfigurationSection("joueurs");
        if (s != null) {
            for (String id : s.getKeys(false)) {
                list.add(new Row(s.getString(id + ".nom", "?"), s.getInt(id + ".victoires"), s.getInt(id + ".donjons"), s.getInt(id + ".creatures")));
            }
        }
        list.sort(Comparator.comparingInt(Row::wins).thenComparingInt(Row::kills).reversed());
        return list;
    }

    public static String time(int seconds) {
        return seconds / 60 + " min " + String.format("%02d", seconds % 60) + " s";
    }
}
