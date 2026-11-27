package fr.slipers.xsmp.data;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.schedule.AccessMode;
import fr.slipers.xsmp.schedule.OpenWindow;
import fr.slipers.xsmp.schedule.Schedule;
import fr.slipers.xsmp.schedule.WeekTime;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/**
 * Données modifiées depuis le GUI : mode, créneaux, rappels, compte à rebours, whitelist (data.yml).
 */
public final class DataStore {

    public static final List<Integer> DEFAULT_REMINDERS = List.of(3600, 1800, 900, 300, 60, 30);
    public static final int DEFAULT_COUNTDOWN = 5;
    public static final int MAX_REMINDERS = 14;
    public static final int MAX_COUNTDOWN = 30;

    private final XSMPPlugin plugin;
    private final File file;
    private final Schedule schedule = new Schedule();
    private final Whitelist whitelist = new Whitelist();
    private volatile AccessMode mode = AccessMode.AUTO;
    private volatile List<Integer> reminders = DEFAULT_REMINDERS;
    private volatile int countdown = DEFAULT_COUNTDOWN;

    public DataStore(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data.yml");
    }

    public void load() {
        boolean fresh = !file.exists();
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);

        try {
            mode = AccessMode.valueOf(yaml.getString("mode", "AUTO").toUpperCase());
        } catch (IllegalArgumentException e) {
            mode = AccessMode.AUTO;
        }

        List<OpenWindow> windows = new ArrayList<>();
        if (fresh) {
            // Exemple par défaut : ouvert du vendredi 12:00 au lundi 00:00
            windows.add(new OpenWindow(WeekTime.of(DayOfWeek.FRIDAY, 12, 0), WeekTime.of(DayOfWeek.MONDAY, 0, 0)));
        } else {
            for (Map<?, ?> map : yaml.getMapList("windows")) {
                try {
                    windows.add(new OpenWindow(WeekTime.parse(String.valueOf(map.get("start"))), WeekTime.parse(String.valueOf(map.get("end")))));
                } catch (RuntimeException e) {
                    plugin.getLogger().warning("Créneau ignoré dans data.yml (" + map + ") : " + e.getMessage());
                }
            }
        }
        schedule.setAll(windows);

        reminders = yaml.contains("reminders") ? sanitize(yaml.getIntegerList("reminders")) : DEFAULT_REMINDERS;
        countdown = Math.max(0, Math.min(MAX_COUNTDOWN, yaml.getInt("countdown", DEFAULT_COUNTDOWN)));
        whitelist.load(yaml.getMapList("whitelist"));

        if (fresh) {
            save();
        }
    }

    public synchronized void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().setHeader(List.of(
                "Données XSMP gérées depuis le GUI (/xsmp).",
                "Évite de modifier ce fichier pendant que le serveur tourne (il serait écrasé)."));
        yaml.set("mode", mode.name());
        List<Map<String, Object>> windows = new ArrayList<>();
        for (OpenWindow w : schedule.windows()) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("start", w.start().serialize());
            map.put("end", w.end().serialize());
            windows.add(map);
        }
        yaml.set("windows", windows);
        yaml.set("reminders", reminders);
        yaml.set("countdown", countdown);
        yaml.set("whitelist", whitelist.serialize());
        try {
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Impossible d'enregistrer data.yml", e);
        }
    }

    private static List<Integer> sanitize(List<Integer> raw) {
        return raw.stream()
                .filter(v -> v != null && v > 0 && v <= 86400)
                .distinct()
                .sorted(Comparator.reverseOrder())
                .limit(MAX_REMINDERS)
                .toList();
    }

    public Schedule schedule() {
        return schedule;
    }

    public Whitelist whitelist() {
        return whitelist;
    }

    public AccessMode mode() {
        return mode;
    }

    public void setMode(AccessMode mode) {
        this.mode = mode;
    }

    /** Rappels en secondes, triés du plus grand au plus petit. */
    public List<Integer> reminders() {
        return reminders;
    }

    public void setReminders(List<Integer> values) {
        this.reminders = sanitize(values);
    }

    public int countdown() {
        return countdown;
    }

    public void setCountdown(int seconds) {
        this.countdown = Math.max(0, Math.min(MAX_COUNTDOWN, seconds));
    }
}
