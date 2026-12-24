package fr.slipers.xsmp.backup;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.discord.DiscordEvent;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Sauvegarde des mondes en .zip (à la fermeture du serveur, avant un redémarrage, ou à la demande).
 * Les mondes sont enregistrés puis copiés sans bloquer le serveur ; les plus anciennes sauvegardes sont supprimées.
 */
public final class BackupManager {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
    private static final String PREFIX = "XSMP-";

    private final XSMPPlugin plugin;
    private volatile CompletableFuture<Path> running;

    public BackupManager(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isRunning() {
        CompletableFuture<Path> r = running;
        return r != null && !r.isDone();
    }

    public Path folder() {
        String name = plugin.getConfig().getString("backup.folder", "backups");
        return Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize().resolve(name).normalize();
    }

    /** Sauvegardes existantes, la plus récente en premier. */
    public List<Path> list() {
        Path dir = folder();
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(p -> p.getFileName().toString().startsWith(PREFIX) && p.getFileName().toString().endsWith(".zip"))
                    .sorted(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed())
                    .toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    /**
     * Lance une sauvegarde (thread principal). Si une sauvegarde est déjà en cours, renvoie celle-ci.
     *
     * @param reason court mot ajouté au nom du fichier (fermeture, redemarrage, manuelle)
     */
    public CompletableFuture<Path> backup(String reason) {
        CompletableFuture<Path> current = running;
        if (current != null && !current.isDone()) {
            return current;
        }
        // 1. Enregistre les mondes puis coupe l'enregistrement auto le temps de la copie
        Map<World, Boolean> autoSave = new LinkedHashMap<>();
        for (World world : Bukkit.getWorlds()) {
            world.save();
            autoSave.put(world, world.isAutoSave());
            world.setAutoSave(false);
        }
        Path root = Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize();
        List<Path> folders = worldFolders(autoSave.keySet());
        Path dir = folder();
        String name = PREFIX + ZonedDateTime.now(plugin.access().zone()).format(STAMP) + "-" + reason + ".zip";
        Path target = dir.resolve(name);
        long start = System.currentTimeMillis();
        plugin.getLogger().info("Sauvegarde des mondes en cours (" + name + ")...");

        // "future" = fin de la copie ; "done" = tout est terminé (enregistrement auto rétabli, anciennes supprimées)
        CompletableFuture<Path> future = new CompletableFuture<>();
        CompletableFuture<Path> done = new CompletableFuture<>();
        running = done;
        Thread thread = new Thread(() -> {
            try {
                zip(root, folders, target);
                future.complete(target);
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        }, "XSMP-Backup");
        thread.setDaemon(true);
        thread.start();

        future.whenComplete((path, error) -> {
            Runnable finish = () -> {
                autoSave.forEach((world, value) -> {
                    if (Bukkit.getWorld(world.getUID()) != null) {
                        world.setAutoSave(value);
                    }
                });
                if (error != null) {
                    plugin.getLogger().severe("Sauvegarde échouée : " + error.getMessage());
                    notifyAdmins("<prefix><red>La sauvegarde des mondes a échoué : " + Text.escape(String.valueOf(error.getMessage())));
                    done.completeExceptionally(error);
                    return;
                }
                long size = sizeOf(path);
                String seconds = String.valueOf(Math.max(1, (System.currentTimeMillis() - start) / 1000));
                int pruned = prune();
                plugin.getLogger().info("Sauvegarde terminée : " + path.getFileName() + " (" + human(size) + ", " + seconds + " s)"
                        + (pruned > 0 ? ", " + pruned + " ancienne(s) supprimée(s)" : "") + ".");
                notifyAdmins("<prefix><green>Sauvegarde des mondes terminée</green> <gray>(" + human(size) + ", " + seconds + " s).");
                plugin.discord().send(DiscordEvent.BACKUP, "💾 Sauvegarde des mondes",
                        "Fichier `" + path.getFileName() + "` (" + human(size) + ", " + seconds + " s)");
                done.complete(path);
            };
            if (plugin.isEnabled()) {
                Bukkit.getScheduler().runTask(plugin, finish);
            } else {
                finish.run();
            }
        });
        return done;
    }

    /** Dossiers des mondes, sans les sous-dossiers d'un autre monde (ex : dimensions rangées dans "world"). */
    private static List<Path> worldFolders(Iterable<World> worlds) {
        List<Path> all = new ArrayList<>();
        // Le dossier principal d'abord : les joueurs (inventaires, stats), level.dat et les datapacks n'y sont dans aucun monde
        all.add(fr.slipers.xsmp.util.LevelFolder.get().toPath().toAbsolutePath().normalize());
        for (World w : worlds) {
            Path p = w.getWorldFolder().toPath().toAbsolutePath().normalize();
            if (!all.contains(p)) {
                all.add(p);
            }
        }
        List<Path> result = new ArrayList<>();
        for (Path p : all) {
            boolean nested = all.stream().anyMatch(o -> !o.equals(p) && p.startsWith(o));
            if (!nested) {
                result.add(p);
            }
        }
        return result;
    }

    private void zip(Path root, List<Path> folders, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        Path part = target.resolveSibling(target.getFileName() + ".part");
        int skipped = 0;
        try (OutputStream out = Files.newOutputStream(part); ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.setLevel(Deflater.BEST_SPEED);
            for (Path folder : folders) {
                List<Path> files;
                try (Stream<Path> walk = Files.walk(folder)) {
                    files = walk.filter(Files::isRegularFile).sorted().toList();
                }
                for (Path file : files) {
                    String fileName = file.getFileName().toString();
                    if (fileName.equals("session.lock") || file.startsWith(target.getParent()) || disposable(file)) {
                        continue;
                    }
                    String entryName = (file.startsWith(root) ? root.relativize(file) : folder.getParent().relativize(file))
                            .toString().replace('\\', '/');
                    try {
                        byte[] data = Files.readAllBytes(file);
                        zip.putNextEntry(new ZipEntry(entryName));
                        zip.write(data);
                        zip.closeEntry();
                    } catch (IOException e) {
                        skipped++;
                    }
                }
            }
        } catch (IOException e) {
            Files.deleteIfExists(part);
            throw e;
        }
        Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
        if (skipped > 0) {
            plugin.getLogger().warning("Sauvegarde : " + skipped + " fichier(s) illisible(s) ignoré(s).");
        }
    }

    /** Les mondes vides de XSMP (donjons…) sont refaits à chaque démarrage : rien à garder. */
    private static boolean disposable(Path file) {
        for (Path part : file) {
            if (fr.slipers.xsmp.util.VoidWorlds.ours(part.toString())) {
                return true;
            }
        }
        return false;
    }

    /** Garde les "backup.keep" sauvegardes les plus récentes. */
    private int prune() {
        int keep = Math.max(1, plugin.getConfig().getInt("backup.keep", 5));
        List<Path> backups = list();
        int removed = 0;
        for (int i = keep; i < backups.size(); i++) {
            try {
                Files.deleteIfExists(backups.get(i));
                removed++;
            } catch (IOException e) {
                plugin.getLogger().warning("Impossible de supprimer l'ancienne sauvegarde " + backups.get(i).getFileName());
            }
        }
        return removed;
    }

    private static long sizeOf(Path path) {
        try {
            return Files.size(path);
        } catch (IOException e) {
            return 0;
        }
    }

    public static String human(long bytes) {
        if (bytes >= 1L << 30) {
            return String.format(java.util.Locale.FRANCE, "%.1f Go", bytes / (double) (1L << 30));
        }
        if (bytes >= 1L << 20) {
            return String.format(java.util.Locale.FRANCE, "%.1f Mo", bytes / (double) (1L << 20));
        }
        return Math.max(1, bytes / 1024) + " Ko";
    }

    private void notifyAdmins(String message) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission(Perms.ADMIN)) {
                Text.send(p, message);
            }
        }
    }
}
