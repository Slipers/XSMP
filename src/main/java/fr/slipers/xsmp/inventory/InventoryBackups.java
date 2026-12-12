package fr.slipers.xsmp.inventory;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Inventaires mis de côté avant d'être remplacés (copie de l'inventaire d'un autre) ou vidés, pour pouvoir
 * revenir en arrière même après un redémarrage. Une pile par joueur et par type : le dernier rangé ressort
 * en premier.
 */
public final class InventoryBackups {

    /** Ce qu'on peut regarder, copier, vider et rendre. */
    public enum Kind {
        INVENTORY("inventaire", "l'inventaire"),
        ENDER("coffre de l'Ender", "le coffre de l'Ender");

        private final String label;
        private final String withArticle;

        Kind(String label, String withArticle) {
            this.label = label;
            this.withArticle = withArticle;
        }

        public String label() {
            return label;
        }

        public String withArticle() {
            return withArticle;
        }

        String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** Un inventaire rangé. {@code profile} : profil actif du joueur à ce moment-là. */
    public record Entry(long date, String reason, String profile, String items) {
    }

    public static final int MAX = 10;

    private final File file;
    private final YamlConfiguration yaml;

    public InventoryBackups(File file) {
        this.file = file;
        this.yaml = YamlConfiguration.loadConfiguration(file);
    }

    public int size(UUID player, Kind kind) {
        return entries(player, kind).size();
    }

    /** Le dernier inventaire rangé (null si aucun). */
    public Entry last(UUID player, Kind kind) {
        List<Entry> all = entries(player, kind);
        return all.isEmpty() ? null : all.getLast();
    }

    /** Range un inventaire. Rien n'est gardé si le fichier n'a pas pu être écrit. */
    public void push(UUID player, Kind kind, Entry entry) throws IOException {
        List<Entry> all = entries(player, kind);
        all.add(entry);
        while (all.size() > MAX) {
            all.removeFirst();
        }
        store(player, kind, all);
    }

    /** Oublie le dernier inventaire rangé (il vient d'être rendu). */
    public void dropLast(UUID player, Kind kind) throws IOException {
        List<Entry> all = entries(player, kind);
        if (!all.isEmpty()) {
            all.removeLast();
            store(player, kind, all);
        }
    }

    private List<Entry> entries(UUID player, Kind kind) {
        List<Entry> out = new ArrayList<>();
        for (Map<?, ?> m : yaml.getMapList(path(player, kind))) {
            if (m.get("items") instanceof String items) {
                out.add(new Entry(m.get("date") instanceof Number n ? n.longValue() : 0, text(m.get("reason")), text(m.get("profile")), items));
            }
        }
        return out;
    }

    private void store(UUID player, Kind kind, List<Entry> entries) throws IOException {
        String path = path(player, kind);
        Object before = yaml.get(path);
        List<Map<String, Object>> list = new ArrayList<>();
        for (Entry e : entries) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", e.date());
            m.put("reason", e.reason());
            m.put("profile", e.profile());
            m.put("items", e.items());
            list.add(m);
        }
        yaml.set(path, list.isEmpty() ? null : list);
        try {
            File dir = file.getAbsoluteFile().getParentFile();
            Files.createDirectories(dir.toPath());
            File tmp = new File(dir, file.getName() + ".tmp");
            yaml.save(tmp);
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            yaml.set(path, before);
            throw e;
        }
    }

    private static String path(UUID player, Kind kind) {
        return player + "." + kind.key();
    }

    private static String text(Object o) {
        return o == null ? "" : o.toString();
    }
}
