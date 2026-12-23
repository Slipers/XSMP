package fr.slipers.xsmp.minigame;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.duel.BotLevel;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Meilleurs temps, victoires et fantômes de chacun (minijeux.yml et le dossier minijeux). */
public final class Scores {

    /** {@code ticks} : le temps, en ticks. */
    public record Best(UUID id, String name, int ticks) {
    }

    private final XSMPPlugin plugin;
    private final File file;
    private final File folder;
    private YamlConfiguration y = new YamlConfiguration();
    private boolean dirty;
    /** Les temps à battre pour chaque médaille, calculés d'après le tracé de la map. */
    private final Map<Stage, Trace[]> levels = new ConcurrentHashMap<>();
    private final Map<Stage, List<Best>> tops = new EnumMap<>(Stage.class);

    Scores(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "minijeux.yml");
        this.folder = new File(plugin.getDataFolder(), "minijeux");
    }

    void load() {
        y = file.isFile() ? YamlConfiguration.loadConfiguration(file) : new YamlConfiguration();
        if (!folder.isDirectory() && !folder.mkdirs()) {
            plugin.getLogger().warning("Mini-jeux : le dossier " + folder.getName() + " ne se crée pas.");
        }
        // Hors du fil principal : le premier dessin d'une map prend un moment
        Thread t = new Thread(() -> {
            for (Stage s : Stage.values()) {
                if (!s.game.floor) {
                    levels(s);
                }
            }
        }, "XSMP-minijeux");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    void save() {
        if (!dirty) {
            return;
        }
        dirty = false;
        try {
            y.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("minijeux.yml : " + e.getMessage());
        }
    }

    // ───────────────────────────── Courses ─────────────────────────────

    /** Les courses types des quatre niveaux (dessine la map si besoin). */
    Trace[] levels(Stage s) {
        return levels.computeIfAbsent(s, k -> {
            Plan p = MiniWorld.sketch(k).plan();
            Trace[] all = new Trace[BotLevel.values().length];
            for (BotLevel l : BotLevel.values()) {
                all[l.ordinal()] = Trace.level(k, p, l);
            }
            return all;
        });
    }

    /** Le temps à battre pour cette médaille (0 : pas encore calculé). */
    public int target(Stage s, Medal m) {
        Trace[] all = levels.get(s);
        return all == null ? 0 : all[m.level.ordinal()].time;
    }

    /** La médaille que vaut ce temps (null : aucune). */
    public Medal medal(Stage s, int ticks) {
        Medal best = null;
        for (Medal m : Medal.values()) {
            int t = target(s, m);
            if (ticks > 0 && t > 0 && ticks <= t) {
                best = m;
            }
        }
        return best;
    }

    private static String key(Stage s, UUID id) {
        return "temps." + s.key + "." + id;
    }

    /** Son meilleur temps sur cette map (0 : aucun). */
    public int best(UUID id, Stage s) {
        return y.getInt(key(s, id) + ".ticks");
    }

    /** Les meilleurs temps de cette map. */
    public List<Best> top(Stage s) {
        return tops.computeIfAbsent(s, k -> {
            List<Best> all = new ArrayList<>();
            ConfigurationSection c = y.getConfigurationSection("temps." + k.key);
            if (c != null) {
                for (String id : c.getKeys(false)) {
                    try {
                        all.add(new Best(UUID.fromString(id), c.getString(id + ".nom", "?"), c.getInt(id + ".ticks")));
                    } catch (IllegalArgumentException ignored) {
                        // ligne abîmée
                    }
                }
            }
            all.removeIf(b -> b.ticks() <= 0);
            all.sort(Comparator.comparingInt(Best::ticks));
            return all;
        });
    }

    /** Le record du serveur sur cette map (null : personne ne l'a finie). */
    public Best record(Stage s) {
        List<Best> all = top(s);
        return all.isEmpty() ? null : all.getFirst();
    }

    /** Garde ce temps s'il bat son record. */
    boolean offer(UUID id, String name, Stage s, int ticks, Trace trace) {
        int before = best(id, s);
        if (before > 0 && ticks >= before) {
            return false;
        }
        String k = key(s, id);
        y.set(k + ".nom", name);
        y.set(k + ".ticks", ticks);
        y.set(k + ".date", LocalDate.now().toString());
        dirty = true;
        tops.remove(s);
        if (trace != null) {
            Runnable write = () -> {
                try {
                    trace.save(ghostFile(s, id), MiniWorld.DESIGN);
                } catch (IOException e) {
                    plugin.getLogger().warning("Fantôme de " + name + " : " + e.getMessage());
                }
            };
            if (plugin.isEnabled()) {
                plugin.getServer().getScheduler().runTaskAsynchronously(plugin, write);
            } else {
                write.run();
            }
        }
        return true;
    }

    private File ghostFile(Stage s, UUID id) {
        return new File(folder, s.key + "-" + id + ".bin");
    }

    /** La course de son record (null : aucune). Lit un fichier : à garder pour le départ. */
    Trace ghost(UUID id, Stage s) {
        return Trace.load(ghostFile(s, id), MiniWorld.DESIGN);
    }

    public boolean hasGhost(UUID id, Stage s) {
        return best(id, s) > 0 && ghostFile(s, id).isFile();
    }

    /** « 1:23.45 ». */
    public static String time(int ticks) {
        return Trace.clock(ticks);
    }

    /** « +1.35 », « −0.40 ». */
    public static String gap(int ticks) {
        return Trace.gap(ticks);
    }

    // ───────────────────────────── Compteurs ─────────────────────────────

    public int played(UUID id, Game g) {
        return y.getInt("joueurs." + id + "." + g.key + ".parties");
    }

    public int wins(UUID id, Game g) {
        return y.getInt("joueurs." + id + "." + g.key + ".victoires");
    }

    void count(UUID id, String name, Game g, boolean won) {
        String k = "joueurs." + id;
        y.set(k + ".nom", name);
        y.set(k + "." + g.key + ".parties", played(id, g) + 1);
        if (won) {
            y.set(k + "." + g.key + ".victoires", wins(id, g) + 1);
        }
        dirty = true;
    }

    /** Les bots de ce niveau qu'il a déjà battus, à ce jeu. */
    public boolean beaten(UUID id, Game g, BotLevel l) {
        return y.getBoolean("joueurs." + id + "." + g.key + ".bots." + l.key);
    }

    void beat(UUID id, String name, Game g, BotLevel l) {
        y.set("joueurs." + id + ".nom", name);
        y.set("joueurs." + id + "." + g.key + ".bots." + l.key, true);
        dirty = true;
    }
}
