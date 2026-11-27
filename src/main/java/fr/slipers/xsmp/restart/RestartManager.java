package fr.slipers.xsmp.restart;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.update.Updater;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Redémarrage propre : compte à rebours adapté au délai, recherche de mise à jour, kick avec message, arrêt.
 */
public final class RestartManager implements Listener {

    /** Moments où l'on annonce le redémarrage dans le chat (en secondes restantes). */
    private static final long[] ANNOUNCES = {3600, 1800, 900, 600, 300, 120, 60, 30, 15, 10};
    private static final int TITLE_SECONDS = 5;
    private static final int MAX_UPDATE_WAIT_SECONDS = 30;

    private final XSMPPlugin plugin;
    private BukkitTask task;
    private Instant endAt;
    private long total;
    private BossBar bar;
    private final Set<Long> announced = new HashSet<>();
    private long lastTitle = -1;
    private int waitedForUpdate;
    private CompletableFuture<Updater.Result> updateFuture;

    public RestartManager(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isScheduled() {
        return task != null;
    }

    public long remainingSeconds() {
        if (endAt == null) {
            return 0;
        }
        return Math.max(0, (Duration.between(Instant.now(), endAt).toMillis() + 999) / 1000);
    }

    public void schedule(long seconds, CommandSender by) {
        stop();
        total = Math.max(1, seconds);
        endAt = Instant.now().plusSeconds(total);
        announced.clear();
        lastTitle = -1;
        waitedForUpdate = 0;
        for (long point : ANNOUNCES) {
            if (point >= total) {
                announced.add(point);
            }
        }

        Component announce = Text.msg("restart-announce", Text.ph("time", Durations.formatLong(total)));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(announce);
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1f);
        }
        plugin.getLogger().info("Redémarrage programmé dans " + Durations.formatLong(total) + " (par " + by.getName() + ").");

        if (plugin.getConfig().getBoolean("restart.bossbar", true)) {
            bar = BossBar.bossBar(bossBarName(total), 1f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.showBossBar(bar);
            }
        }

        if (plugin.getConfig().getBoolean("restart.check-update", true)) {
            updateFuture = plugin.updater().checkAndDownload();
            updateFuture.thenAccept(result -> Bukkit.getScheduler().runTask(plugin, () -> reportUpdate(result, by)));
        } else {
            updateFuture = null;
        }

        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    private void reportUpdate(Updater.Result result, CommandSender by) {
        String message = switch (result.status()) {
            case DOWNLOADED, ALREADY_DOWNLOADED -> "<prefix><green>Mise à jour <white>v" + result.latest()
                    + "</white> téléchargée : elle sera installée au redémarrage.</green>";
            case UP_TO_DATE -> "<prefix><gray>Aucune mise à jour du plugin (v" + plugin.updater().currentVersion() + " est la dernière).</gray>";
            case ERROR -> "<prefix><red>Vérification de mise à jour impossible : " + Text.escape(result.message()) + "</red>";
            default -> null;
        };
        if (message == null) {
            return;
        }
        if (by instanceof Player player && player.isOnline()) {
            Text.send(player, message);
        } else if (!(by instanceof Player)) {
            Text.send(by, message);
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p != by && p.hasPermission(Perms.ADMIN)) {
                Text.send(p, message);
            }
        }
    }

    public boolean cancel() {
        if (!isScheduled()) {
            return false;
        }
        stop();
        Component message = Text.msg("restart-cancelled");
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(message);
        }
        plugin.getLogger().info("Redémarrage annulé.");
        return true;
    }

    /** Arrêt silencieux (désactivation du plugin). */
    public void shutdown() {
        stop();
    }

    private void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (bar != null) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.hideBossBar(bar);
            }
            bar = null;
        }
        endAt = null;
    }

    private Component bossBarName(long remaining) {
        return Text.msg("restart-bossbar", Text.ph("time", Durations.clock(remaining)));
    }

    private void tick() {
        long remaining = remainingSeconds();
        if (bar != null) {
            bar.name(bossBarName(remaining));
            bar.progress(Math.max(0f, Math.min(1f, remaining / (float) total)));
            bar.color(remaining <= 10 ? BossBar.Color.RED : remaining <= 60 ? BossBar.Color.YELLOW : BossBar.Color.GREEN);
        }

        if (remaining > 0) {
            Long toAnnounce = null;
            for (long point : ANNOUNCES) {
                if (!announced.contains(point) && remaining <= point) {
                    announced.add(point);
                    if (point - remaining <= 3 && (toAnnounce == null || point < toAnnounce)) {
                        toAnnounce = point;
                    }
                }
            }
            if (toAnnounce != null && toAnnounce > TITLE_SECONDS) {
                Component announce = Text.msg("restart-announce", Text.ph("time", Durations.formatLong(toAnnounce)));
                for (Player p : Bukkit.getOnlinePlayers()) {
                    p.sendMessage(announce);
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f, 1f);
                }
            }
            if (remaining <= TITLE_SECONDS && remaining != lastTitle) {
                lastTitle = remaining;
                String seconds = String.valueOf(remaining);
                Title title = Title.title(
                        Text.msg("restart-title", Text.ph("seconds", seconds)),
                        Text.msg("restart-subtitle", Text.ph("seconds", seconds)),
                        Title.Times.times(Duration.ZERO, Duration.ofMillis(1100), Duration.ofMillis(150)));
                for (Player p : Bukkit.getOnlinePlayers()) {
                    p.showTitle(title);
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 0.8f + 0.2f * (TITLE_SECONDS - remaining));
                }
            }
            return;
        }

        // Temps écoulé : on attend éventuellement la fin du téléchargement de la mise à jour
        if (updateFuture != null && !updateFuture.isDone() && waitedForUpdate < MAX_UPDATE_WAIT_SECONDS) {
            waitedForUpdate++;
            if (bar != null) {
                bar.name(Text.msg("restart-waiting-update"));
            }
            return;
        }
        restartNow();
    }

    private void restartNow() {
        stop();
        Component kick = Text.msg("kick-restart");
        for (Player p : List.copyOf(Bukkit.getOnlinePlayers())) {
            p.kick(kick);
        }
        plugin.data().save();
        String method = plugin.getConfig().getString("restart.method", "SHUTDOWN");
        plugin.getLogger().info("Redémarrage du serveur (" + method + ")...");
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if ("SCRIPT".equalsIgnoreCase(method)) {
                Bukkit.restart();
            } else {
                Bukkit.shutdown();
            }
        }, 10L);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (bar != null) {
            event.getPlayer().showBossBar(bar);
        }
    }
}
