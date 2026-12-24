package fr.slipers.xsmp.util;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Les mondes vides du lobby et des arènes. Après une mise à jour à chaud, les mondes de l'ancienne version sont encore
 * ouverts avec leur ancien générateur : il a pu y laisser du terrain naturel, où l'on se retrouverait enterré. On ne
 * reprend donc pas un monde déjà ouvert : on passe au numéro suivant, et l'ancien est fermé ensuite. Garde-fou en plus :
 * un tronçon neuf qui arrive quand même avec du terrain est vidé avant que quoi que ce soit y soit construit.
 */
public final class VoidWorlds implements Listener {

    private static final String[] OURS = {"xsmp_arenes", "xsmp_lobby", "xsmp_donjons", "xsmp_minijeux"};
    /** Ceux-là naissent avec leurs lieux déjà dessinés : on ne les vide pas. */
    private static final List<String> DRAWN = List.of("xsmp_minijeux", "xsmp_donjons");

    private final Plugin plugin;
    private boolean warned;

    public VoidWorlds(Plugin plugin) {
        this.plugin = plugin;
    }

    /** Le nom d'un monde dans cette série (« xsmp_arenes_2 »). La série 1, sans numéro, est celle d'avant la 2.1.2. */
    public static String name(String base, int series) {
        return series <= 1 ? base : base + "_" + series;
    }

    /** La première série (à partir de 2) dont aucun de ces mondes n'est déjà ouvert. */
    public static int freeSeries(List<String> bases) {
        int n = 2;
        while (anyOpen(bases, n)) {
            n++;
        }
        return n;
    }

    private static boolean anyOpen(List<String> bases, int series) {
        return bases.stream().anyMatch(b -> Bukkit.getWorld(name(b, series)) != null);
    }

    /** Ferme les mondes encore ouverts des autres séries, une fois leurs joueurs partis ; {@code closed} reçoit leur nom. */
    public static void retire(Plugin plugin, List<String> bases, int keep, Consumer<String> closed) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (World w : List.copyOf(Bukkit.getWorlds())) {
                String name = w.getName();
                boolean old = bases.stream().anyMatch(b -> !name.equals(name(b, keep)) && name.matches(java.util.regex.Pattern.quote(b) + "(_\\d+)?"));
                if (old && w.getPlayers().isEmpty() && Bukkit.unloadWorld(w, false)) {
                    plugin.getLogger().info("Ancien monde vide fermé : " + name + ".");
                    closed.accept(name);
                }
            }
        }, 200L);
    }

    /** Efface le dossier d'un monde fermé. */
    public static void erase(String name) {
        if (Bukkit.getWorld(name) != null || Bukkit.getWorlds().isEmpty()) {
            return;
        }
        List<File> dirs = new ArrayList<>();
        dirs.add(new File(Bukkit.getWorldContainer(), name));
        File main = Bukkit.getWorlds().getFirst().getWorldFolder();
        dirs.add(new File(main, "dimensions" + File.separator + "minecraft" + File.separator + name));
        if (main.getParentFile() != null && main.getParentFile().getName().equals("minecraft")) {
            dirs.add(new File(main.getParentFile(), name));
        }
        for (File dir : dirs) {
            if (!dir.isDirectory()) {
                continue;
            }
            try (Stream<Path> walk = Files.walk(dir.toPath())) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try {
                        Files.deleteIfExists(p);
                    } catch (IOException ignored) {
                        // fichier verrouillé : on fera avec
                    }
                });
            } catch (IOException ignored) {
                // rien à effacer
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChunk(ChunkLoadEvent event) {
        World w = event.getWorld();
        if (!event.isNewChunk() || !ours(w.getName()) || DRAWN.stream().anyMatch(w.getName()::startsWith)) {
            return;
        }
        Chunk chunk = event.getChunk();
        ChunkSnapshot snap = chunk.getChunkSnapshot(false, false, false);
        int min = w.getMinHeight();
        int removed = 0;
        for (int section = (w.getMaxHeight() - min >> 4) - 1; section >= 0; section--) {
            if (snap.isSectionEmpty(section)) {
                continue;
            }
            for (int y = min + section * 16 + 15; y >= min + section * 16; y--) {
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        if (!snap.getBlockType(x, y, z).isAir()) {
                            chunk.getBlock(x, y, z).setType(Material.AIR, false);
                            removed++;
                        }
                    }
                }
            }
        }
        if (removed > 0 && !warned) {
            warned = true;
            plugin.getLogger().warning("Du terrain naturel est apparu dans " + w.getName() + " : il est retiré au fur et à mesure.");
        }
    }

    /** Un monde vide de XSMP : ni maison, ni carte, ni sauvegarde, ni limite de mobs. */
    public static boolean ours(World w) {
        return w != null && ours(w.getName());
    }

    public static boolean ours(String name) {
        for (String s : OURS) {
            if (name.startsWith(s)) {
                return true;
            }
        }
        return false;
    }
}
