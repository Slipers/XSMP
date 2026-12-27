package fr.slipers.xsmp.data;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.schedule.AccessMode;
import fr.slipers.xsmp.schedule.OpenWindow;
import fr.slipers.xsmp.schedule.Schedule;
import fr.slipers.xsmp.schedule.WeekTime;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Données modifiées depuis le GUI : mode, créneaux, rappels, compte à rebours, whitelist, commandes, morts (data.yml).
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
    /** Fin du mode Vacances (null : date par défaut). */
    private volatile java.time.LocalDateTime holidaysEnd;
    private volatile List<Integer> reminders = DEFAULT_REMINDERS;
    private volatile int countdown = DEFAULT_COUNTDOWN;
    private final java.util.Set<String> disabledCommands = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Integer> deaths = new ConcurrentHashMap<>();
    private volatile UUID minorant;
    private volatile boolean deathsImported;
    /** Notifications Discord activées (null = réglages par défaut). */
    private volatile java.util.Set<String> discordEvents;
    private volatile boolean quietJoins;
    private volatile boolean cleanupEvery10;
    private volatile boolean duelMaps;
    private volatile boolean duelBot15;
    private volatile boolean ritualTiers;
    /** Joueurs en vanish (gardé à la déconnexion et au redémarrage). */
    private final java.util.Set<UUID> vanished = ConcurrentHashMap.newKeySet();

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
        try {
            String end = yaml.getString("holidays-end");
            holidaysEnd = end == null || end.isBlank() ? null : java.time.LocalDateTime.parse(end);
        } catch (java.time.format.DateTimeParseException e) {
            holidaysEnd = null;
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
        disabledCommands.clear();
        disabledCommands.addAll(yaml.getStringList("disabled-commands"));
        deaths.clear();
        ConfigurationSection counts = yaml.getConfigurationSection("deaths.counts");
        if (counts != null) {
            for (String key : counts.getKeys(false)) {
                UUID uuid = parseUuid(key);
                int value = counts.getInt(key);
                if (uuid != null && value > 0) {
                    deaths.put(uuid, value);
                }
            }
        }
        minorant = parseUuid(yaml.getString("deaths.minorant"));
        deathsImported = yaml.getBoolean("deaths.imported", false);
        vanished.clear();
        for (String s : yaml.getStringList("vanished")) {
            UUID uuid = parseUuid(s);
            if (uuid != null) {
                vanished.add(uuid);
            }
        }
        discordEvents = yaml.contains("discord-events") ? ConcurrentHashMap.newKeySet() : null;
        if (discordEvents != null) {
            discordEvents.addAll(yaml.getStringList("discord-events"));
        }

        quietJoins = yaml.getBoolean("migrations.quiet-joins", false);
        cleanupEvery10 = yaml.getBoolean("migrations.cleanup-10-min", false);
        duelMaps = yaml.getBoolean("migrations.duel-maps", false);
        duelBot15 = yaml.getBoolean("migrations.duel-bot-15-s", false);
        ritualTiers = yaml.getBoolean("migrations.paliers-fer", false);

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
        yaml.set("holidays-end", holidaysEnd == null ? null : holidaysEnd.toString());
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
        yaml.set("disabled-commands", disabledCommands.stream().sorted().toList());
        yaml.set("deaths.imported", deathsImported);
        yaml.set("deaths.minorant", minorant == null ? null : minorant.toString());
        Map<String, Object> counts = new LinkedHashMap<>();
        deaths.entrySet().stream()
                .sorted(Map.Entry.<UUID, Integer>comparingByValue().reversed())
                .forEach(e -> counts.put(e.getKey().toString(), e.getValue()));
        yaml.set("deaths.counts", counts);
        yaml.set("vanished", vanished.stream().map(UUID::toString).sorted().toList());
        if (discordEvents != null) {
            yaml.set("discord-events", discordEvents.stream().sorted().toList());
        }
        yaml.set("migrations.quiet-joins", quietJoins);
        yaml.set("migrations.cleanup-10-min", cleanupEvery10);
        yaml.set("migrations.duel-maps", duelMaps);
        yaml.set("migrations.duel-bot-15-s", duelBot15);
        yaml.set("migrations.paliers-fer", ritualTiers);
        try {
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Impossible d'enregistrer data.yml", e);
        }
    }

    private static UUID parseUuid(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException e) {
            return null;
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

    public java.time.LocalDateTime holidaysEnd() {
        return holidaysEnd;
    }

    public void setHolidaysEnd(java.time.LocalDateTime end) {
        this.holidaysEnd = end;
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

    /** Commandes désactivées depuis le GUI (identifiants : coords, afk...). */
    public java.util.Set<UUID> vanished() {
        return vanished;
    }

    public java.util.Set<String> disabledCommands() {
        return disabledCommands;
    }

    /** Nombre de morts par joueur (compteur du plugin, modifiable depuis le GUI). */
    public Map<UUID, Integer> deaths() {
        return deaths;
    }

    /** Joueur qui porte actuellement le tag Minorant (null si personne). */
    public UUID minorant() {
        return minorant;
    }

    public void setMinorant(UUID uuid) {
        this.minorant = uuid;
    }

    /** Vrai une fois les morts des statistiques Minecraft importées (premier lancement). */
    public boolean deathsImported() {
        return deathsImported;
    }

    public void setDeathsImported(boolean value) {
        this.deathsImported = value;
    }

    /** Les annonces de connexion ont déjà été coupées une fois (1.8.1) : ensuite, c'est l'admin qui décide. */
    public boolean quietJoins() {
        return quietJoins;
    }

    public void setQuietJoins() {
        quietJoins = true;
    }

    /** Le nettoyage du sol est déjà passé une fois à « toutes les 10 minutes » (1.9.0). */
    public boolean cleanupEvery10() {
        return cleanupEvery10;
    }

    public void setCleanupEvery10() {
        cleanupEvery10 = true;
    }

    /** Le Dojo, le Colisée et le Canyon ont déjà été ajoutés une fois aux arènes des duels. */
    public boolean duelMaps() {
        return duelMaps;
    }

    /** Le bot des 2 contre 2 après 15 s a-t-il déjà été appliqué une fois (2.1.11) ? */
    public boolean duelBot15() {
        return duelBot15;
    }

    /** Les paliers du rituel en fer ont-ils déjà été appliqués une fois (2.2.6) ? */
    public boolean ritualTiers() {
        return ritualTiers;
    }

    public void setRitualTiers() {
        ritualTiers = true;
    }

    public void setDuelBot15() {
        duelBot15 = true;
    }

    public void setDuelMaps() {
        duelMaps = true;
    }

    /** Notifications Discord activées depuis le GUI, ou null si jamais modifiées (réglages par défaut). */
    public java.util.Set<String> discordEvents() {
        return discordEvents;
    }

    public void setDiscordEvents(java.util.Set<String> events) {
        java.util.Set<String> copy = ConcurrentHashMap.newKeySet();
        copy.addAll(events);
        this.discordEvents = copy;
    }
}
