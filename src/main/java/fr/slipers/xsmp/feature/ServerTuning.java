package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.XSMPPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Réglages optimisés du serveur : des options de server.properties, spigot.yml et config/paper-world-defaults.yml
 * qui allègent beaucoup le serveur, surtout quand il y a beaucoup de mobs. On les applique d'un clic depuis /xsmp.
 * <p>
 * Ils sont écrits dans les fichiers, et la valeur d'origine est gardée dans plugins/XSMP/tuning.yml pour pouvoir
 * revenir en arrière. Ils prennent effet au prochain redémarrage, sauf la distance de simulation, qui change
 * tout de suite.
 */
public final class ServerTuning {

    /** Fichier de réglages du serveur (chemin depuis le dossier du serveur). */
    public enum Source {
        PROPERTIES("server.properties"),
        SPIGOT("spigot.yml"),
        PAPER("config/paper-world-defaults.yml");

        private final String file;

        Source(String file) {
            this.file = file;
        }

        public String file() {
            return file;
        }
    }

    /** Comment savoir si la valeur actuelle est déjà assez optimisée. */
    enum Compare {
        /** Plus petit = plus léger ; une valeur négative veut dire « sans limite ». */
        AT_MOST,
        /** Plus grand = plus léger. */
        AT_LEAST,
        EQUALS
    }

    /** Un réglage optimisé : une ou plusieurs options d'un même fichier. */
    public record Tweak(String id, Source source, Map<String, Object> values, Compare compare, Material icon, String label,
                        boolean gameplay, List<String> why) {
    }

    public enum State {
        /** Écrit par XSMP (on peut revenir à la valeur d'origine). */
        APPLIED,
        /** Déjà réglé ainsi avant XSMP. */
        ALREADY,
        /** Pas encore appliqué. */
        TODO,
        /** Fichier ou option introuvable dans cette version du serveur. */
        MISSING
    }

    private static final String ACT = "world-settings.default.entity-activation-range.";
    private static final String SAVE = "chunks.entity-per-chunk-save-limit.";

    public static final List<Tweak> TWEAKS = List.of(
            new Tweak("simulation", Source.PROPERTIES, values("simulation-distance", 8), Compare.AT_MOST, Material.CLOCK,
                    "Distance de simulation : 8 chunks", true, List.of(
                    "<gray>Les chunks où le jeu tourne autour de", "<gray>chaque joueur (mobs, cultures, redstone).",
                    "<gray>10 → 8 : un tiers de chunks en moins.", "<gray>La vue (ce qu'on voit) ne change pas.",
                    "<dark_gray>Les fermes doivent être à moins de", "<dark_gray>128 blocs du joueur. Effet immédiat.")),
            new Tweak("collisions", Source.PAPER, values("collisions.max-entity-collisions", 2), Compare.AT_MOST, Material.SLIME_BALL,
                    "Collisions des mobs entassés", false, List.of(
                    "<gray>Chaque mob ne pousse plus que 2 voisins", "<gray>par tick au lieu de 8. Le plus gros gain",
                    "<gray>pour un enclos plein d'animaux.", "<dark_gray>Rien ne change à l'œil.")),
            new Tweak("activation", Source.SPIGOT, values(ACT + "animals", 16, ACT + "monsters", 24, ACT + "raiders", 48,
                    ACT + "misc", 8, ACT + "water", 8), Compare.AT_MOST, Material.SPYGLASS,
                    "Mobs lointains au ralenti", true, List.of(
                    "<gray>Loin des joueurs, les mobs ne bougent", "<gray>plus qu'à intervalles : animaux au-delà",
                    "<gray>de 16 blocs (32 avant), monstres au-delà", "<gray>de 24 (32 avant).",
                    "<dark_gray>Les villageois ne sont pas touchés.")),
            new Tweak("pathfinding", Source.PAPER, values("misc.update-pathfinding-on-block-update", false), Compare.EQUALS, Material.LEAD,
                    "Chemins des mobs moins recalculés", true, List.of(
                    "<gray>Les mobs ne recalculent plus leur chemin", "<gray>à chaque bloc posé ou cassé à côté.",
                    "<dark_gray>Ils réagissent un peu plus tard.")),
            new Tweak("redstone", Source.PAPER, values("misc.redstone-implementation", "ALTERNATE_CURRENT"), Compare.EQUALS, Material.REDSTONE,
                    "Redstone optimisée", true, List.of(
                    "<gray>Moteur de redstone bien plus léger", "<gray>(Alternate Current), mêmes circuits.",
                    "<dark_gray>Rarissime : un circuit très pointu peut", "<dark_gray>se comporter un peu autrement.")),
            new Tweak("explosions", Source.PAPER, values("environment.optimize-explosions", true), Compare.EQUALS, Material.TNT,
                    "Explosions optimisées", false, List.of(
                    "<gray>Les explosions (TNT, creepers) sont", "<gray>calculées plus vite.", "<dark_gray>Même résultat qu'avant.")),
            new Tweak("save-limits", Source.PAPER, values(SAVE + "arrow", 16, SAVE + "ender_pearl", 8, SAVE + "experience_orb", 16,
                    SAVE + "fireball", 8, SAVE + "small_fireball", 8, SAVE + "snowball", 8), Compare.AT_MOST, Material.ARROW,
                    "Projectiles limités par chunk", false, List.of(
                    "<gray>Un chunk n'enregistre plus des centaines", "<gray>de flèches, boules de neige ou orbes",
                    "<gray>d'XP (16 au plus) : il se charge vite.")),
            new Tweak("merge", Source.SPIGOT, values("world-settings.default.merge-radius.item", 2.5, "world-settings.default.merge-radius.exp", 3.0),
                    Compare.AT_LEAST, Material.HOPPER,
                    "Objets au sol regroupés", false, List.of(
                    "<gray>Les objets et orbes d'XP identiques au sol", "<gray>se regroupent de plus loin : moins",
                    "<gray>d'entités à faire tourner.")),
            new Tweak("villagers", Source.PAPER, values("tick-rates.behavior.villager.validatenearbypoi", 60,
                    "tick-rates.sensor.villager.secondarypoisensor", 80), Compare.AT_LEAST, Material.EMERALD,
                    "Villageois plus légers", true, List.of(
                    "<gray>Les villageois vérifient leur lit et leur", "<gray>métier moins souvent (halls de commerce).",
                    "<dark_gray>Ils retrouvent un nouveau bloc de métier", "<dark_gray>quelques secondes plus tard.")),
            new Tweak("grass", Source.PAPER, values("tick-rates.grass-spread", 4), Compare.AT_LEAST, Material.GRASS_BLOCK,
                    "Herbe moins calculée", true, List.of(
                    "<gray>L'herbe et le mycélium se propagent", "<gray>4 fois moins souvent.")),
            new Tweak("unloaded", Source.PAPER, values("chunks.prevent-moving-into-unloaded-chunks", true), Compare.EQUALS, Material.ELYTRA,
                    "Pas de vol dans le vide", true, List.of(
                    "<gray>Un joueur trop rapide (élytres) attend", "<gray>que les chunks soient chargés au lieu", "<gray>de les forcer tous d'un coup.")));

    private static Map<String, Object> values(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((String) pairs[i], pairs[i + 1]);
        }
        return map;
    }

    private final XSMPPlugin plugin;
    private final Path root;
    private final File store;

    public ServerTuning(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.root = Path.of("").toAbsolutePath();
        this.store = new File(plugin.getDataFolder(), "tuning.yml");
    }

    public static Tweak byId(String id) {
        for (Tweak t : TWEAKS) {
            if (t.id().equalsIgnoreCase(id)) {
                return t;
            }
        }
        return null;
    }

    // ───────────────────────────── Lecture ─────────────────────────────

    private Path file(Source s) {
        return root.resolve(s.file());
    }

    /** Valeurs actuelles des options du réglage (null pour une option absente). */
    public Map<String, Object> current(Tweak t) {
        Map<String, Object> out = new LinkedHashMap<>();
        Path f = file(t.source());
        if (!Files.isRegularFile(f)) {
            return out;
        }
        if (t.source() == Source.PROPERTIES) {
            String text = read(f);
            for (String key : t.values().keySet()) {
                out.put(key, property(text, key));
            }
        } else {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(f.toFile());
            for (String key : t.values().keySet()) {
                out.put(key, yaml.get(key));
            }
        }
        return out;
    }

    public State state(Tweak t) {
        Map<String, Object> cur = current(t);
        if (cur.isEmpty() || cur.containsValue(null)) {
            return State.MISSING;
        }
        boolean ok = true;
        for (Map.Entry<String, Object> e : t.values().entrySet()) {
            ok &= satisfied(t.compare(), cur.get(e.getKey()), e.getValue());
        }
        if (!ok) {
            return State.TODO;
        }
        return stored().getConfigurationSection("originals/" + t.id()) != null ? State.APPLIED : State.ALREADY;
    }

    /** Le réglage écrit attend-il un redémarrage pour prendre effet ? */
    public boolean pendingRestart(Tweak t) {
        if (t.source() == Source.PROPERTIES) {
            return false;
        }
        long at = stored().getLong("changed/" + t.id(), 0);
        return at > ManagementFactory.getRuntimeMXBean().getStartTime();
    }

    public boolean anyPending() {
        for (Tweak t : TWEAKS) {
            if (pendingRestart(t)) {
                return true;
            }
        }
        return false;
    }

    static boolean satisfied(Compare compare, Object current, Object wanted) {
        if (current == null) {
            return false;
        }
        if (compare == Compare.EQUALS) {
            return String.valueOf(current).equalsIgnoreCase(String.valueOf(wanted));
        }
        Double c = number(current);
        Double w = number(wanted);
        if (c == null || w == null) {
            return false;
        }
        return compare == Compare.AT_MOST ? c >= 0 && c <= w : c >= w;
    }

    private static Double number(Object o) {
        if (o instanceof Number n) {
            return n.doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(o).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** « 8 », « 2,5 », « oui », « ALTERNATE_CURRENT ». */
    public static String show(Object value) {
        if (value == null) {
            return "?";
        }
        if (value instanceof Boolean b) {
            return b ? "oui" : "non";
        }
        if (value instanceof Double d) {
            return d == Math.rint(d) ? String.valueOf(d.longValue()) : String.valueOf(d).replace('.', ',');
        }
        return String.valueOf(value);
    }

    // ───────────────────────────── Écriture ─────────────────────────────

    /** Applique le réglage (garde les valeurs d'origine). Rend un message d'erreur, ou null si tout va bien. */
    public String apply(Tweak t) {
        State s = state(t);
        if (s == State.MISSING) {
            return "option introuvable dans " + t.source().file();
        }
        if (s != State.TODO) {
            return null;
        }
        Map<String, Object> cur = current(t);
        YamlConfiguration data = stored();
        Map<String, Object> changes = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : t.values().entrySet()) {
            Object now = cur.get(e.getKey());
            if (!satisfied(t.compare(), now, e.getValue())) {
                changes.put(e.getKey(), e.getValue());
                String at = "originals/" + t.id() + "/" + e.getKey();
                if (!data.contains(at)) {
                    data.set(at, now);
                }
            }
        }
        String error = write(t.source(), changes);
        if (error != null) {
            return error;
        }
        data.set("changed/" + t.id(), System.currentTimeMillis());
        save(data);
        live(t);
        plugin.getLogger().info("Réglage optimisé appliqué : " + t.label() + " " + changes + " (" + t.source().file() + ").");
        return null;
    }

    /** Remet les valeurs d'origine d'un réglage appliqué par XSMP. Rend un message d'erreur, ou null. */
    public String revert(Tweak t) {
        YamlConfiguration data = stored();
        var section = data.getConfigurationSection("originals/" + t.id());
        if (section == null) {
            return "ce réglage n'a pas été changé par XSMP";
        }
        Map<String, Object> changes = new LinkedHashMap<>();
        for (String key : t.values().keySet()) {
            String at = "originals/" + t.id() + "/" + key;
            if (data.contains(at)) {
                changes.put(key, data.get(at));
            }
        }
        String error = write(t.source(), changes);
        if (error != null) {
            return error;
        }
        data.set("originals/" + t.id(), null);
        data.set("changed/" + t.id(), System.currentTimeMillis());
        save(data);
        live(t);
        plugin.getLogger().info("Réglage optimisé retiré : " + t.label() + " " + changes + " (" + t.source().file() + ").");
        return null;
    }

    /** Ce qui peut changer sans redémarrer : la distance de simulation. */
    private void live(Tweak t) {
        if (!t.id().equals("simulation")) {
            return;
        }
        Object v = current(t).get("simulation-distance");
        Double d = number(v);
        if (d == null) {
            return;
        }
        int distance = Math.max(2, Math.min(32, d.intValue()));
        for (World w : Bukkit.getWorlds()) {
            try {
                w.setSimulationDistance(distance);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Distance de simulation de " + w.getName() + " non modifiable : " + e.getMessage());
            }
        }
    }

    private String write(Source source, Map<String, Object> changes) {
        Path f = file(source);
        try {
            if (source == Source.PROPERTIES) {
                String text = read(f);
                for (Map.Entry<String, Object> e : changes.entrySet()) {
                    text = withProperty(text, e.getKey(), show(e.getValue()).replace(',', '.'));
                }
                Files.writeString(f, text, StandardCharsets.ISO_8859_1);
            } else {
                YamlConfiguration yaml = YamlConfiguration.loadConfiguration(f.toFile());
                for (Map.Entry<String, Object> e : changes.entrySet()) {
                    yaml.set(e.getKey(), e.getValue());
                }
                yaml.save(f.toFile());
            }
            return null;
        } catch (IOException e) {
            plugin.getLogger().warning("Impossible d'écrire " + source.file() + " : " + e.getMessage());
            return "impossible d'écrire " + source.file();
        }
    }

    private YamlConfiguration stored() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().pathSeparator('/');
        if (store.isFile()) {
            try {
                yaml.load(store);
            } catch (Exception e) {
                plugin.getLogger().warning("tuning.yml illisible : " + e.getMessage());
            }
        }
        return yaml;
    }

    private void save(YamlConfiguration yaml) {
        try {
            yaml.save(store);
        } catch (IOException e) {
            plugin.getLogger().warning("Impossible d'enregistrer tuning.yml : " + e.getMessage());
        }
    }

    // ───────────────────────────── server.properties ─────────────────────────────

    private static String read(Path f) {
        try {
            return Files.readString(f, StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            return "";
        }
    }

    static String property(String text, String key) {
        Matcher m = Pattern.compile("(?m)^" + Pattern.quote(key) + "\\s*=\\s*(.*?)\\s*$").matcher(text);
        return m.find() ? m.group(1) : null;
    }

    static String withProperty(String text, String key, String value) {
        Matcher m = Pattern.compile("(?m)^" + Pattern.quote(key) + "\\s*=.*$").matcher(text);
        if (m.find()) {
            return text.substring(0, m.start()) + key + "=" + value + text.substring(m.end());
        }
        return text + (text.isEmpty() || text.endsWith("\n") ? "" : "\n") + key + "=" + value + "\n";
    }

    /** Résumé « 5 / 11 » des réglages en place (appliqués par XSMP ou déjà réglés). */
    public int appliedCount() {
        int n = 0;
        for (Tweak t : TWEAKS) {
            State s = state(t);
            if (s == State.APPLIED || s == State.ALREADY) {
                n++;
            }
        }
        return n;
    }

    /** Applique tous les réglages pas encore en place. Rend les erreurs (vide si tout va bien). */
    public List<String> applyAll() {
        List<String> errors = new ArrayList<>();
        for (Tweak t : TWEAKS) {
            if (state(t) == State.TODO) {
                String error = apply(t);
                if (error != null) {
                    errors.add(t.label() + " : " + error);
                }
            }
        }
        return errors;
    }

    /** Retire tous les réglages appliqués par XSMP. */
    public List<String> revertAll() {
        List<String> errors = new ArrayList<>();
        for (Tweak t : TWEAKS) {
            if (state(t) == State.APPLIED) {
                String error = revert(t);
                if (error != null) {
                    errors.add(t.label() + " : " + error);
                }
            }
        }
        return errors;
    }

    /** « config/paper-world-defaults.yml » → « paper-world-defaults.yml ». */
    public static String shortFile(Source s) {
        String f = s.file();
        return f.substring(f.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
    }
}
