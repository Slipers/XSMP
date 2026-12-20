package fr.slipers.xsmp.access;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.data.DataStore;
import fr.slipers.xsmp.discord.DiscordEvent;
import fr.slipers.xsmp.schedule.AccessMode;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Décide si le serveur est ouvert ou fermé, envoie les rappels, le compte à rebours, et déconnecte
 * les joueurs hors whitelist à la fermeture. Évalué chaque seconde.
 */
public final class AccessManager {

    /** Tolérance pour considérer qu'une fermeture "tombe pile" à l'heure prévue. */
    private static final int PLANNED_TOLERANCE_SECONDS = 2;
    /** Un rappel n'est envoyé que s'il est franchi depuis moins de ce délai (évite les rappels en retard). */
    private static final int REMINDER_LATENESS_SECONDS = 3;

    private final XSMPPlugin plugin;
    private volatile ZoneId zone = ZoneId.systemDefault();
    private volatile boolean effectiveOpen;
    private volatile Instant closingAt;
    private boolean unplanned;
    private final Set<Integer> fired = new HashSet<>();
    private long lastCountdown = -1;
    private BukkitTask task;
    private boolean frozenByUs;

    public AccessManager(XSMPPlugin plugin) {
        this.plugin = plugin;
        reload();
        this.effectiveOpen = shouldBeOpen(now());
    }

    public void reload() {
        String id = plugin.getConfig().getString("timezone", "Europe/Paris");
        try {
            zone = ZoneId.of(id);
        } catch (DateTimeException e) {
            zone = ZoneId.systemDefault();
            plugin.getLogger().warning("Fuseau horaire invalide '" + id + "' dans config.yml, utilisation de " + zone);
        }
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        // Pendant une installation à chaud, le monde reste figé : la nouvelle version le reprend en main
        if (frozenByUs && !plugin.isHotSwapping()) {
            Bukkit.getServerTickManager().setFrozen(false);
            frozenByUs = false;
        }
    }

    /** Installation à chaud : le monde a été figé par l'ancienne version, on le reprend sans message. */
    public void adoptFreeze() {
        if (Bukkit.getServerTickManager().isFrozen()) {
            frozenByUs = true;
        }
    }

    private DataStore data() {
        return plugin.data();
    }

    public ZoneId zone() {
        return zone;
    }

    public ZonedDateTime now() {
        return ZonedDateTime.now(zone);
    }

    /** État réellement appliqué (un décompte de fermeture peut être en cours). */
    public boolean isOpen() {
        return effectiveOpen;
    }

    public AccessMode mode() {
        return data().mode();
    }

    public void setMode(AccessMode mode) {
        data().setMode(mode);
        data().save();
        tick();
    }

    /** À appeler après une modification du planning pour réévaluer immédiatement. */
    public void scheduleChanged() {
        tick();
    }

    public boolean isUnplannedClosing() {
        return effectiveOpen && unplanned && closingAt != null;
    }

    // ───────────────────────── Calculs du planning ─────────────────────────

    public boolean shouldBeOpen(ZonedDateTime t) {
        return switch (data().mode()) {
            case OPEN -> true;
            case CLOSED -> false;
            case AUTO -> data().schedule().isOpenAt(minuteOfWeek(t));
            case HOLIDAYS -> inHolidays(t) || data().schedule().isOpenAt(minuteOfWeek(t));
        };
    }

    // ───────────────────────── Vacances ─────────────────────────

    /** Fin des vacances : la date choisie, sinon le prochain 4 janvier à 0 h. */
    public ZonedDateTime holidaysEnd() {
        java.time.LocalDateTime end = data().holidaysEnd();
        if (end == null) {
            end = fr.slipers.xsmp.schedule.Holidays.defaultEnd(now().toLocalDate());
        }
        return end.atZone(zone);
    }

    private boolean inHolidays(ZonedDateTime t) {
        return t.isBefore(holidaysEnd());
    }

    /** Passe en mode Vacances jusqu'à {@code end} (null : date déjà choisie ou par défaut). */
    public void startHolidays(java.time.LocalDateTime end) {
        if (end != null) {
            data().setHolidaysEnd(end);
        } else if (data().holidaysEnd() != null && !data().holidaysEnd().atZone(zone).isAfter(now())) {
            data().setHolidaysEnd(null); // date passée : on reprend la date par défaut
        }
        setMode(AccessMode.HOLIDAYS);
    }

    /** Vacances finies : retour au planning (même comportement, le mode affiché redevient « Planning »). */
    private void endHolidaysIfOver(ZonedDateTime now) {
        if (data().mode() == AccessMode.HOLIDAYS && !now.isBefore(holidaysEnd())) {
            data().setMode(AccessMode.AUTO);
            data().setHolidaysEnd(null);
            data().save();
            plugin.getLogger().info("Fin des vacances : retour au planning automatique.");
        }
    }

    public static int minuteOfWeek(ZonedDateTime t) {
        return (t.getDayOfWeek().getValue() - 1) * 1440 + t.getHour() * 60 + t.getMinute();
    }

    /** Prochain passage du planning à l'état voulu (mode AUTO uniquement). */
    public Optional<ZonedDateTime> nextScheduledChange(ZonedDateTime from, boolean toOpen) {
        if (data().mode() == AccessMode.HOLIDAYS) {
            return nextHolidaysChange(from, toOpen);
        }
        if (data().mode() != AccessMode.AUTO) {
            return Optional.empty();
        }
        int k = data().schedule().minutesUntil(minuteOfWeek(from), toOpen);
        if (k < 0) {
            return Optional.empty();
        }
        LocalDateTime ldt = from.toLocalDateTime().truncatedTo(ChronoUnit.MINUTES).plusMinutes(k);
        return Optional.of(ZonedDateTime.of(ldt, zone));
    }

    /** Mode Vacances : on saute de frontière en frontière (créneau du planning, fin des vacances). */
    private Optional<ZonedDateTime> nextHolidaysChange(ZonedDateTime from, boolean toOpen) {
        ZonedDateTime t = ZonedDateTime.of(from.toLocalDateTime().truncatedTo(ChronoUnit.MINUTES), zone);
        ZonedDateTime end = holidaysEnd();
        for (int i = 0; i < 64; i++) {
            int minute = minuteOfWeek(t);
            int k = data().schedule().minutesUntil(minute, !data().schedule().isOpenAt(minute));
            ZonedDateTime next = k < 0 ? null : ZonedDateTime.of(t.toLocalDateTime().plusMinutes(k), zone);
            if (end.isAfter(t) && (next == null || end.isBefore(next))) {
                next = end;
            }
            if (next == null) {
                return Optional.empty();
            }
            if (shouldBeOpen(next) == toOpen) {
                return Optional.of(next);
            }
            t = next;
        }
        return Optional.empty();
    }

    /** Prochaine ouverture à tous (vide si inconnue, ex : mode Fermé). */
    public Optional<ZonedDateTime> nextOpening(ZonedDateTime from) {
        return switch (data().mode()) {
            case OPEN -> Optional.of(from);
            case CLOSED -> Optional.empty();
            case AUTO, HOLIDAYS -> shouldBeOpen(from) ? Optional.of(from) : nextScheduledChange(from, true);
        };
    }

    /** Heure de la prochaine fermeture (planifiée ou en cours de décompte). */
    public Optional<ZonedDateTime> nextClosing() {
        Instant c = closingAt;
        if (!effectiveOpen || c == null) {
            return Optional.empty();
        }
        return Optional.of(c.atZone(zone));
    }

    private Optional<ZonedDateTime> reopenAfter(Instant closeAt) {
        if (closeAt == null) {
            return Optional.empty();
        }
        return nextScheduledChange(closeAt.atZone(zone), true);
    }

    // ───────────────────────── Autorisations ─────────────────────────

    /** Utilisable hors du thread principal (pré-connexion). */
    public boolean isAllowed(UUID uuid, String name) {
        if (plugin.getConfig().getBoolean("access.ops-bypass", true) && Bukkit.getOfflinePlayer(uuid).isOp()) {
            return true;
        }
        return data().whitelist().contains(uuid, name);
    }

    public boolean isAllowed(Player player) {
        return player.hasPermission(Perms.BYPASS) || isAllowed(player.getUniqueId(), player.getName());
    }

    // ───────────────────────── Boucle principale ─────────────────────────

    public void tick() {
        ZonedDateTime now = now();
        endHolidaysIfOver(now);
        Instant nowInstant = now.toInstant();
        boolean target = shouldBeOpen(now);
        updateFreeze();

        if (!effectiveOpen) {
            if (target) {
                open();
            } else {
                enforce(now);
            }
            return;
        }

        if (target) {
            if (unplanned) {
                unplanned = false;
                broadcast(Text.msg("closing-cancelled"));
            }
            setClosingAt(nextScheduledChange(now, false).map(ZonedDateTime::toInstant).orElse(null), nowInstant);
        } else if (!unplanned && (closingAt == null || closingAt.isAfter(nowInstant.plusSeconds(PLANNED_TOLERANCE_SECONDS)))) {
            // Fermeture non prévue (mode Fermé, créneau modifié...) : on laisse un petit délai
            unplanned = true;
            long delay = Math.max(0, plugin.getConfig().getLong("access.unplanned-close-delay", 15));
            setClosingAt(nowInstant.plusSeconds(delay), nowInstant);
        }

        Instant c = closingAt;
        if (c == null) {
            return;
        }
        long remaining = secondsBetween(nowInstant, c);
        if (remaining <= 0) {
            close(now);
            return;
        }
        handleReminders(remaining);
        handleCountdown(remaining);
    }

    private static long secondsBetween(Instant from, Instant to) {
        long ms = Duration.between(from, to).toMillis();
        return ms <= 0 ? 0 : (ms + 999) / 1000;
    }

    // ───────────────────────── Monde figé ─────────────────────────

    /** Le monde est figé (/tick freeze) quand le serveur est fermé par le planning. */
    public boolean shouldFreeze() {
        return !effectiveOpen && data().mode().followsPlanning()
                && plugin.getConfig().getBoolean("access.freeze-when-closed", true);
    }

    public boolean isFrozenByPlugin() {
        return frozenByUs;
    }

    /** Fige ou relance le monde selon l'état du serveur. */
    public void updateFreeze() {
        boolean want = shouldFreeze();
        if (want == frozenByUs) {
            return;
        }
        frozenByUs = want;
        Bukkit.getServerTickManager().setFrozen(want);
        plugin.getLogger().info(want ? "Monde figé : le serveur est fermé (le temps ne passe plus)." : "Le monde reprend : temps et pousses relancés.");
        Component message = Text.msg(want ? "freeze-on" : "freeze-off");
        broadcast(message);
    }

    private void setClosingAt(Instant next, Instant now) {
        if (Objects.equals(next, closingAt)) {
            return;
        }
        closingAt = next;
        fired.clear();
        lastCountdown = -1;
        if (next == null) {
            return;
        }
        // Nouvelle fermeture proche (planning modifié, mode changé...) : on prévient tout de suite
        long remaining = secondsBetween(now, next);
        List<Integer> reminders = data().reminders();
        int max = reminders.stream().mapToInt(Integer::intValue).max().orElse(0);
        if (remaining > data().countdown() && (remaining <= max || unplanned)) {
            announce(remaining);
            for (int t : reminders) {
                if (t >= remaining - REMINDER_LATENESS_SECONDS) {
                    fired.add(t);
                }
            }
        }
    }

    private void handleReminders(long remaining) {
        Integer toAnnounce = null;
        for (int t : data().reminders()) {
            if (fired.contains(t) || remaining > t) {
                continue;
            }
            fired.add(t);
            if (t - remaining <= REMINDER_LATENESS_SECONDS && (toAnnounce == null || t < toAnnounce)) {
                toAnnounce = t;
            }
        }
        if (toAnnounce != null) {
            announce(toAnnounce);
        }
    }

    private void handleCountdown(long remaining) {
        int countdown = data().countdown();
        if (countdown <= 0 || remaining > countdown || remaining == lastCountdown) {
            return;
        }
        lastCountdown = remaining;
        String seconds = String.valueOf(remaining);
        Title title = Title.title(
                Text.msg("closing-countdown-title", Text.ph("seconds", seconds)),
                Text.msg("closing-countdown-subtitle", Text.ph("seconds", seconds)),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(1100), Duration.ofMillis(150)));
        Component actionBar = Text.msg("closing-countdown-actionbar", Text.ph("seconds", seconds));
        float pitch = 0.6f + 0.15f * Math.max(0, countdown - remaining);
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (isAllowed(p)) {
                p.sendActionBar(actionBar);
            } else {
                p.showTitle(title);
                if (plugin.settings().get(p, fr.slipers.xsmp.feature.PlayerSettings.Setting.CLOSING_SOUNDS)) {
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, Math.min(2f, pitch));
                }
            }
        }
    }

    private void announce(long seconds) {
        String time = Durations.friendly(seconds);
        String reopen = reopenAfter(closingAt).map(t -> Durations.formatDate(t, now())).orElse("prochainement");
        Component reminder = Text.msg("closing-reminder", Text.ph("time", time), Text.ph("reopen", reopen));
        Component whitelisted = Text.msg("closing-reminder-whitelisted");
        Component actionBar = Text.msg("closing-actionbar", Text.ph("time", time));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(reminder);
            if (isAllowed(p)) {
                p.sendMessage(whitelisted);
            }
            p.sendActionBar(actionBar);
            if (plugin.settings().get(p, fr.slipers.xsmp.feature.PlayerSettings.Setting.CLOSING_SOUNDS)) {
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.8f, 1.2f);
            }
        }
        plugin.getLogger().info("Rappel envoyé : fermeture dans " + time + ".");
    }

    private void close(ZonedDateTime now) {
        effectiveOpen = false;
        closingAt = null;
        unplanned = false;
        fired.clear();
        lastCountdown = -1;
        Component kick = kickMessage("kick-closed", now);
        Component staying = Text.msg("closed-staying");
        int kicked = 0;
        List<Player> leaving = new java.util.ArrayList<>();
        for (Player p : List.copyOf(Bukkit.getOnlinePlayers())) {
            if (isAllowed(p)) {
                p.sendMessage(staying);
                p.playSound(p.getLocation(), Sound.BLOCK_BEACON_DEACTIVATE, 0.7f, 1f);
            } else {
                leaving.add(p);
                kicked++;
            }
        }
        sendAway(leaving, kick);
        if (plugin.network() != null) {
            plugin.network().sendStatus();
        }
        plugin.getLogger().info("Serveur FERMÉ au public (" + kicked + " joueur(s) déconnecté(s)).");
        plugin.discord().send(DiscordEvent.CLOSE, "🔒 Serveur fermé au public",
                "Réouverture : " + nextOpening(now).map(t -> Durations.formatDate(t, now)).orElse("prochainement") + ".");
        updateFreeze();
        if (plugin.getConfig().getBoolean("backup.on-close", true)) {
            plugin.backups().backup("fermeture");
        }
    }

    private void open() {
        effectiveOpen = true;
        closingAt = null;
        unplanned = false;
        fired.clear();
        lastCountdown = -1;
        Component message = Text.msg("opened-broadcast");
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(message);
            p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.7f, 1f);
        }
        plugin.getLogger().info("Serveur OUVERT à tous.");
        if (plugin.network() != null) {
            plugin.network().sendStatus(); // le proxy ramène ceux que la fermeture avait mis au lobby
        }
        updateFreeze();
        String until = nextScheduledChange(now(), false).map(t -> " jusqu'à " + Durations.formatDate(t, now())).orElse("");
        plugin.discord().send(DiscordEvent.OPEN, "🔓 Serveur ouvert à tous", "Le serveur est ouvert" + until + ", bon jeu !");
    }

    /** Serveur fermé : déconnecte ceux qui ne sont (plus) autorisés, ex : retirés de la whitelist. */
    private void enforce(ZonedDateTime now) {
        List<Player> leaving = new java.util.ArrayList<>();
        for (Player p : List.copyOf(Bukkit.getOnlinePlayers())) {
            if (!isAllowed(p)) {
                leaving.add(p);
                plugin.getLogger().info(p.getName() + " déconnecté : serveur fermé et joueur hors whitelist.");
            }
        }
        if (!leaving.isEmpty()) {
            sendAway(leaving, kickMessage("kick-closed", now));
        }
    }

    /**
     * Fait partir ces joueurs : au lobby s'il y a un réseau (le proxy les ramène à la réouverture), sinon déconnectés
     * avec ce message comme avant.
     */
    private void sendAway(List<Player> players, Component message) {
        if (players.isEmpty()) {
            return;
        }
        String reason = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(message).replace('\n', ' ');
        if (plugin.network() != null && plugin.network().toLobby(players, reason, true)) {
            // Au cas où le proxy n'y arriverait pas, on les déconnecte quand même un peu plus tard
            Bukkit.getScheduler().runTaskLater(plugin, () -> players.stream().filter(Player::isOnline).filter(p -> !isAllowed(p)).forEach(p -> p.kick(message)), 100L);
            return;
        }
        players.forEach(p -> p.kick(message));
    }

    private static void broadcast(Component message) {
        for (Player p : Text.audience()) {
            p.sendMessage(message);
        }
    }

    // ───────────────────────── Messages ─────────────────────────

    public Component kickMessage(String key, ZonedDateTime now) {
        return Text.msg(key, Text.phc("reopen_line", reopenLine(now)));
    }

    public Component reopenLine(ZonedDateTime now) {
        Optional<ZonedDateTime> next = nextOpening(now);
        if (next.isEmpty()) {
            return Text.msg("reopen-line-unknown");
        }
        long seconds = Duration.between(now, next.get()).toSeconds();
        return Text.msg("reopen-line",
                Text.ph("date", Durations.formatDate(next.get(), now)),
                Text.ph("in", Durations.until(seconds)));
    }

    public Component motd() {
        ZonedDateTime now = now();
        if (effectiveOpen) {
            String until = nextClosing().map(t -> "jusqu'à " + Durations.formatDate(t, now)).orElse("");
            return Text.msg(plugin.christmas().key("motd-open"), Text.ph("until", until));
        }
        String reopen = nextOpening(now).map(t -> Durations.formatDate(t, now)).orElse("prochainement");
        return Text.msg(plugin.christmas().key("motd-closed"), Text.ph("reopen", reopen));
    }

    /** Message personnel à la connexion (fermeture proche, ou serveur fermé au public). */
    public void sendJoinInfo(Player player) {
        ZonedDateTime now = now();
        if (!effectiveOpen) {
            player.sendMessage(Text.msg("closed-join-info", Text.phc("reopen_line", reopenLine(now))));
            if (frozenByUs) {
                player.sendMessage(Text.msg("freeze-join"));
            }
            return;
        }
        Instant c = closingAt;
        if (c == null) {
            return;
        }
        long remaining = secondsBetween(now.toInstant(), c);
        int max = data().reminders().stream().mapToInt(Integer::intValue).max().orElse(0);
        if (remaining > 0 && remaining <= Math.max(max, 60)) {
            String reopen = reopenAfter(c).map(t -> Durations.formatDate(t, now)).orElse("prochainement");
            player.sendMessage(Text.msg("closing-reminder", Text.ph("time", Durations.friendly(remaining)), Text.ph("reopen", reopen)));
            if (isAllowed(player)) {
                player.sendMessage(Text.msg("closing-reminder-whitelisted"));
            }
        }
    }

    /** Résumé lisible pour le GUI et /xsmp status. */
    public List<String> statusLines() {
        ZonedDateTime now = now();
        AccessMode mode = mode();
        List<String> lines = new java.util.ArrayList<>();
        lines.add("<gray>Mode : <" + mode.color() + ">" + mode.label() + "</" + mode.color() + ">");
        if (mode == AccessMode.HOLIDAYS) {
            lines.add("<gray>Vacances : <aqua>ouvert sans interruption jusqu'à " + Durations.formatDate(holidaysEnd(), now) + "</aqua><gray>, puis planning");
        }
        if (effectiveOpen) {
            nextClosing().ifPresentOrElse(
                    t -> lines.add("<gray>Fermeture : <gold>" + Durations.formatDate(t, now) + "</gold> <dark_gray>(dans "
                            + Durations.until(Duration.between(now, t).toSeconds()) + ")"),
                    () -> lines.add("<gray>Fermeture : <green>aucune de prévue</green>"));
        } else {
            nextOpening(now).ifPresentOrElse(
                    t -> lines.add("<gray>Réouverture : <gold>" + Durations.formatDate(t, now) + "</gold> <dark_gray>(dans "
                            + Durations.until(Duration.between(now, t).toSeconds()) + ")"),
                    () -> lines.add("<gray>Réouverture : <red>manuelle</red> <dark_gray>(mode Fermé)"));
        }
        lines.add("<gray>Whitelist : <white>" + data().whitelist().size() + " joueur(s)");
        return lines;
    }
}
