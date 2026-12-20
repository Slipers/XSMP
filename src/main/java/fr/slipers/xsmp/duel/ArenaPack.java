package fr.slipers.xsmp.duel;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Biome;
import org.bukkit.plugin.Plugin;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Maps ajoutées par un fichier à part, sans rien régler : un {@code .zip} posé à côté de XSMP.jar (dossier
 * {@code plugins}) ou dans {@code plugins/XSMP}, quel que soit son nom. Il est reconnu au fichier {@code xsmp-arenes.txt}
 * qu'il contient ; chaque autre {@code .txt} est une arène, dont la première ligne donne les réglages :
 * <pre>#! cle=palais;nom=Palais;icone=CUT_SANDSTONE;biome=desert;heure=6000;depart=13;largeur=10;longueur=17;decor=37;camera=0.7</pre>
 * Ces maps ne sont pas dans le plugin : leur licence ne permet pas forcément de les publier avec lui.
 */
final class ArenaPack {

    private static final String MARK = "xsmp-arenes.txt";
    private static final long MAX_FILE = 32L << 20;

    private ArenaPack() {
    }

    /** Cherche les fichiers de maps et ajoute leurs arènes (avant la création des mondes : elles y ont leur biome). */
    static void load(Plugin plugin) {
        ArenaTheme.clearExtra();
        File data = plugin.getDataFolder().getAbsoluteFile();
        for (File dir : new File[]{data.getParentFile(), data}) {
            File[] zips = dir == null ? null : dir.listFiles(f -> f.isFile() && f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".zip"));
            if (zips == null) {
                continue;
            }
            java.util.Arrays.sort(zips);
            for (File zip : zips) {
                read(plugin, zip);
            }
        }
    }

    private static void read(Plugin plugin, File file) {
        List<String> added = new ArrayList<>();
        try (ZipFile zip = new ZipFile(file, StandardCharsets.UTF_8)) {
            List<ZipEntry> maps = new ArrayList<>();
            boolean ours = false;
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                ZipEntry one = e.nextElement();
                String name = one.getName().substring(one.getName().lastIndexOf('/') + 1);
                if (name.equals(MARK)) {
                    ours = true;
                } else if (!one.isDirectory() && name.endsWith(".txt")) {
                    maps.add(one);
                }
            }
            if (!ours) {
                return; // un autre .zip, rien à voir avec nous
            }
            maps.sort(java.util.Comparator.comparing(ZipEntry::getName));
            for (ZipEntry one : maps) {
                try {
                    ArenaTheme t = one.getSize() > MAX_FILE ? null : theme(zip, one, file);
                    if (t == null) {
                        plugin.getLogger().warning("Arènes : " + one.getName() + " ignoré (" + file.getName() + ") : réglages absents ou nom déjà pris.");
                    } else {
                        added.add(t.label);
                    }
                } catch (IOException | RuntimeException e) {
                    plugin.getLogger().warning("Arènes : " + one.getName() + " illisible (" + file.getName() + ") : " + e.getMessage());
                }
            }
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().warning("Arènes : impossible de lire " + file.getName() + " (" + e.getMessage() + ").");
            return;
        }
        plugin.getLogger().info("Arènes : " + added.size() + " map(s) ajoutée(s) par " + file.getName() + " : " + String.join(", ", added) + ".");
    }

    private static ArenaTheme theme(ZipFile zip, ZipEntry entry, File file) throws IOException {
        String head;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8))) {
            head = in.readLine();
        }
        if (head == null || !head.startsWith("#!")) {
            return null;
        }
        Map<String, String> m = new HashMap<>();
        for (String kv : head.substring(2).trim().split(";")) {
            int eq = kv.indexOf('=');
            if (eq > 0) {
                m.put(kv.substring(0, eq).trim(), kv.substring(eq + 1).trim());
            }
        }
        String key = m.getOrDefault("cle", "").toLowerCase(java.util.Locale.ROOT);
        if (!key.matches("[a-z0-9-]{2,32}") || ArenaTheme.parse(key) != null || MapPick.parse(key) != null) {
            return null;
        }
        Material icon = Material.matchMaterial(m.getOrDefault("icone", ""));
        Biome biome = RegistryAccess.registryAccess().getRegistry(RegistryKey.BIOME).get(NamespacedKey.minecraft(m.getOrDefault("biome", "plains")));
        ArenaTheme.Model model = new ArenaTheme.Model(entry.getName(), false, Integer.parseInt(m.get("depart")), Integer.parseInt(m.get("largeur")),
                Integer.parseInt(m.get("longueur")), Math.min(96, Integer.parseInt(m.get("decor"))), true,
                Math.max(0.1, Math.min(1, Double.parseDouble(m.getOrDefault("camera", "1")))), file);
        return ArenaTheme.add(key, m.getOrDefault("nom", key), icon == null || !icon.isItem() ? Material.MAP : icon,
                Long.parseLong(m.getOrDefault("heure", "6000")), biome == null ? Biome.PLAINS : biome, model);
    }
}
