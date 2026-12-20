package fr.slipers.xsmp.restart;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.util.BossBars;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.discord.DiscordEvent;
import fr.slipers.xsmp.discord.DiscordNotifier;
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
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

/**
 * Redémarrage propre : compte à rebours adapté au délai, recherche de mise à jour, kick avec message,
 * sauvegarde des mondes, arrêt. Gère aussi le redémarrage automatique chaque nuit.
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
    private BukkitTask dailyTask;
    private LocalDate lastDaily;
    /** Le compte à rebours en cours est celui du redémarrage quotidien. */
    private boolean daily;
    private volatile boolean finishing;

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
        plugin.protection().shutdownCancelled();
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
        for (Player p : Text.audience()) {
            p.sendMessage(announce);
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1f);
        }
        plugin.getLogger().info("Redémarrage programmé dans " + Durations.formatLong(total) + " (par " + by.getName() + ").");
        plugin.discord().send(DiscordEvent.RESTART, "🔄 Redémarrage prévu",
                "Le serveur redémarre dans **" + Durations.formatLong(total) + "**" + (by instanceof Player ? " (par " + DiscordNotifier.escape(by.getName()) + ")" : "") + ".");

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
        plugin.protection().shutdownCancelled();
        Component message = Text.msg("restart-cancelled");
        for (Player p : Text.audience()) {
            p.sendMessage(message);
        }
        plugin.getLogger().info("Redémarrage annulé.");
        plugin.discord().send(DiscordEvent.RESTART, "Redémarrage annulé", "Le redémarrage prévu est annulé.");
        return true;
    }

    /** Arrêt silencieux (désactivation du plugin). */
    public void shutdown() {
        stop();
        if (dailyTask != null) {
            dailyTask.cancel();
            dailyTask = null;
        }
    }

    private void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (bar != null) {
            BossBars.hideEverywhere(bar);
            bar = null;
        }
        endAt = null;
        daily = false;
    }

    private Component bossBarName(long remaining) {
        return Text.msg("restart-bossbar", Text.ph("time", Durations.clock(remaining)));
    }

    private void tick() {
        if (daily && dailyOnlyWhenOpen() && !plugin.access().isOpen()) {
            cancel(); // le serveur a fermé pendant le compte à rebours
            return;
        }
        long remaining = remainingSeconds();
        // La boss bar n'apparaît que pour les dernières minutes : avant, uniquement des messages dans le chat
        long barFrom = Math.max(10, plugin.getConfig().getLong("restart.bossbar-from-seconds", 300));
        if (bar == null && remaining > 0 && remaining <= barFrom && plugin.getConfig().getBoolean("restart.bossbar", true)) {
            bar = BossBar.bossBar(bossBarName(remaining), 1f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
            for (Player p : Text.audience()) {
                BossBars.show(p, bar);
            }
        }
        if (bar != null) {
            bar.name(bossBarName(remaining));
            bar.progress(Math.max(0f, Math.min(1f, remaining / (float) Math.min(total, barFrom))));
            bar.color(remaining <= 10 ? BossBar.Color.RED : remaining <= 60 ? BossBar.Color.YELLOW : BossBar.Color.GREEN);
        }

        if (remaining <= plugin.protection().shutdownSeconds()) {
            // Dernières secondes : tout le monde devient invincible (lag, bug pendant l'arrêt...)
            plugin.protection().shutdownSoon();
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
        finishing = true;
        Component kick = Text.msg("kick-restart");
        List<Player> online = List.copyOf(Bukkit.getOnlinePlayers());
        // Avec un réseau : au lobby, et retour automatique dès que le SMP est de nouveau là
        boolean lobby = plugin.network() != null
                && plugin.network().toLobby(online, "Le SMP redémarre : tu y retourneras tout seul dès qu'il sera prêt.", true);
        if (!lobby) {
            for (Player p : online) {
                p.kick(kick);
            }
        }
        plugin.data().save();
        if (plugin.getConfig().getBoolean("backup.before-restart", true)) {
            // Sauvegarde des mondes avant d'éteindre (les connexions sont refusées pendant ce temps)
            plugin.backups().backup("redemarrage").whenComplete((path, error) -> Bukkit.getScheduler().runTask(plugin, this::shutdownServer));
        } else {
            Bukkit.getScheduler().runTaskLater(plugin, this::shutdownServer, 10L);
        }
    }

    private void shutdownServer() {
        String method = plugin.getConfig().getString("restart.method", "SHUTDOWN");
        plugin.getLogger().info("Redémarrage du serveur (" + method + ")...");
        if ("SCRIPT".equalsIgnoreCase(method)) {
            Bukkit.restart();
        } else {
            Bukkit.shutdown();
        }
    }

    // ───────────────────────── Redémarrage chaque nuit ─────────────────────────

    /** Vérifie chaque 20 s s'il est l'heure de lancer le redémarrage quotidien. */
    public void startDaily() {
        dailyTask = Bukkit.getScheduler().runTaskTimer(plugin, this::checkDaily, 200L, 400L);
    }

    /** Heure du redémarrage quotidien, ou null si désactivé / invalide. */
    public LocalTime dailyTime() {
        if (!plugin.getConfig().getBoolean("restart.daily.enabled", true)) {
            return null;
        }
        try {
            return LocalTime.parse(plugin.getConfig().getString("restart.daily.time", "05:00").trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** true : le redémarrage quotidien n'a pas lieu quand le serveur est fermé au public. */
    public boolean dailyOnlyWhenOpen() {
        return plugin.getConfig().getBoolean("restart.daily.only-when-open", true);
    }

    private long dailyWarningMinutes() {
        return Math.max(0, Math.min(60, plugin.getConfig().getLong("restart.daily.warning-minutes", 10)));
    }

    /** Le serveur est-il ouvert à cette heure-là, préavis compris ? (toujours vrai si l'option est coupée) */
    private boolean dailyAllowed(ZonedDateTime target) {
        return !dailyOnlyWhenOpen() || (plugin.access().shouldBeOpen(target.minusMinutes(dailyWarningMinutes()))
                && plugin.access().shouldBeOpen(target));
    }

    /** Prochain redémarrage de la nuit (null : désactivé, ou serveur toujours fermé à cette heure). */
    public ZonedDateTime nextDaily() {
        LocalTime time = dailyTime();
        return time == null ? null : nextDaily(plugin.access().now(), time, lastDaily, this::dailyAllowed);
    }

    /** Premier jour, sur une semaine, où le redémarrage peut avoir lieu ({@code done} : jour déjà traité). */
    static ZonedDateTime nextDaily(ZonedDateTime now, LocalTime time, LocalDate done, Predicate<ZonedDateTime> allowed) {
        ZonedDateTime today = now.with(time).withSecond(0).withNano(0);
        for (int days = 0; days <= 8; days++) {
            ZonedDateTime target = today.plusDays(days);
            if (target.isAfter(now) && !target.toLocalDate().equals(done) && allowed.test(target)) {
                return target;
            }
        }
        return null;
    }

    private void checkDaily() {
        LocalTime time = dailyTime();
        if (time == null || isScheduled() || finishing) {
            return;
        }
        // Juste après un démarrage, on ne relance pas (évite une boucle si le serveur redémarre vite)
        if (ManagementFactory.getRuntimeMXBean().getUptime() < 5 * 60_000L) {
            return;
        }
        long warning = dailyWarningMinutes();
        ZonedDateTime now = plugin.access().now();
        ZonedDateTime target = now.with(time).withSecond(0).withNano(0);
        if (target.isBefore(now.minusMinutes(1))) {
            target = target.plusDays(1);
        }
        long seconds = Duration.between(now, target).toSeconds();
        LocalDate day = target.toLocalDate();
        if (seconds <= warning * 60 && seconds >= -30 && !day.equals(lastDaily)) {
            lastDaily = day;
            if (!dailyAllowed(target) || (dailyOnlyWhenOpen() && !plugin.access().isOpen())) {
                plugin.getLogger().info("Redémarrage quotidien de " + time + " sauté : le serveur est fermé.");
                return;
            }
            plugin.getLogger().info("Redémarrage quotidien de " + time + ".");
            schedule(Math.max(10, seconds), Bukkit.getConsoleSender());
            daily = true;
        }
    }

    /** Refuse les connexions pendant la toute fin du redémarrage (sauvegarde en cours). */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (finishing) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, Text.msg("kick-restart"));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (bar != null) {
            BossBars.show(event.getPlayer(), bar);
        }
    }
}
