package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.Statistic;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Connexion & arrêt :
 * <ul>
 *   <li>Juste avant l'arrêt du serveur (redémarrage XSMP, /stop, /restart), tout le monde devient invincible
 *   (Résistance V) : personne ne meurt à cause d'un lag ou d'un bug pendant l'arrêt.</li>
 *   <li>À chaque connexion, quelques secondes d'invincibilité (le temps que le monde charge).</li>
 *   <li>À chaque connexion, le résumé de la survie du joueur dans le chat.</li>
 * </ul>
 */
public final class Protection implements Listener {

    /** Résistance V : annule tous les dégâts (sauf le vide et /kill). */
    private static final int AMPLIFIER = 4;
    /** Marge de l'effet d'arrêt (le serveur peut attendre la fin d'un téléchargement), retiré à la connexion suivante. */
    private static final int SHUTDOWN_MARGIN_SECONDS = 60;
    private static final Set<String> STOP_COMMANDS = Set.of("stop", "minecraft:stop", "restart", "bukkit:restart", "spigot:restart", "paper:restart");

    private final XSMPPlugin plugin;
    private final NamespacedKey key;
    private boolean shuttingDown;
    private BukkitTask delayedStop;
    private boolean bypass;

    public Protection(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "shutdown_protection");
    }

    // ───────────────────────── Réglages ─────────────────────────

    public boolean shutdownEnabled() {
        return plugin.getConfig().getBoolean("protection.shutdown.enabled", true);
    }

    public int shutdownSeconds() {
        return Math.max(1, Math.min(30, plugin.getConfig().getInt("protection.shutdown.seconds", 5)));
    }

    /** /stop et /restart attendent ces secondes (avec la protection) avant d'éteindre. */
    public boolean delayStopCommand() {
        return plugin.getConfig().getBoolean("protection.shutdown.delay-stop-command", true);
    }

    public boolean joinEnabled() {
        return plugin.getConfig().getBoolean("protection.join.enabled", true);
    }

    public int joinSeconds() {
        return Math.max(1, Math.min(30, plugin.getConfig().getInt("protection.join.seconds", 3)));
    }

    public boolean joinStatsEnabled() {
        return plugin.getConfig().getBoolean("join-stats.enabled", true);
    }

    /** true : tout le monde voit le résumé ; false : seulement le joueur qui se connecte. */
    public boolean joinStatsPublic() {
        return plugin.getConfig().getBoolean("join-stats.public", true);
    }

    // ───────────────────────── Arrêt du serveur ─────────────────────────

    /** Le serveur s'éteint dans quelques secondes : tout le monde devient invincible. */
    public void shutdownSoon() {
        if (shuttingDown || !shutdownEnabled()) {
            return;
        }
        shuttingDown = true;
        for (Player p : Bukkit.getOnlinePlayers()) {
            protect(p);
        }
        if (!Bukkit.getOnlinePlayers().isEmpty()) {
            plugin.getLogger().info("Arrêt imminent : les joueurs connectés sont invincibles jusqu'à l'arrêt.");
        }
    }

    /** L'arrêt est annulé : on retire l'invincibilité. */
    public void shutdownCancelled() {
        if (!shuttingDown) {
            return;
        }
        shuttingDown = false;
        for (Player p : Bukkit.getOnlinePlayers()) {
            unprotect(p);
        }
    }

    public boolean isShuttingDown() {
        return shuttingDown;
    }

    private void protect(Player player) {
        int ticks = (shutdownSeconds() + SHUTDOWN_MARGIN_SECONDS) * 20;
        player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, ticks, AMPLIFIER, false, false, true));
        player.setFireTicks(0);
        player.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
    }

    /** Retire l'invincibilité d'arrêt (gardée dans les données du joueur s'il a été déconnecté avec). */
    private void unprotect(Player player) {
        if (!player.getPersistentDataContainer().has(key)) {
            return;
        }
        player.getPersistentDataContainer().remove(key);
        PotionEffect effect = player.getPotionEffect(PotionEffectType.RESISTANCE);
        if (effect != null && effect.getAmplifier() >= AMPLIFIER) {
            player.removePotionEffect(PotionEffectType.RESISTANCE);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onConsoleCommand(ServerCommandEvent event) {
        if (delayStop(event.getSender(), event.getCommand())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        if (delayStop(event.getPlayer(), event.getMessage())) {
            event.setCancelled(true);
        }
    }

    /**
     * /stop ou /restart avec des joueurs connectés : on les protège et on éteint quelques secondes plus tard.
     * Retaper la commande pendant l'attente éteint tout de suite.
     */
    private boolean delayStop(CommandSender sender, String input) {
        if (bypass || !shutdownEnabled() || !delayStopCommand()) {
            return false;
        }
        String command = input.trim();
        if (command.startsWith("/")) {
            command = command.substring(1);
        }
        String label = command.split(" ", 2)[0].toLowerCase(Locale.ROOT);
        if (!STOP_COMMANDS.contains(label) || Bukkit.getOnlinePlayers().isEmpty()) {
            return false;
        }
        Command target = Bukkit.getCommandMap().getCommand(label);
        if (target == null || !target.testPermissionSilent(sender)) {
            return false;
        }
        if (delayedStop != null) {
            // Deuxième fois : on laisse passer, arrêt immédiat
            delayedStop.cancel();
            delayedStop = null;
            return false;
        }
        int seconds = shutdownSeconds();
        shutdownSoon();
        Title title = Title.title(Text.mm("<red><bold>Arrêt du serveur"),
                Text.mm("<gray>dans <white>" + seconds + " s</white> · tu es invincible"),
                Title.Times.times(Duration.ZERO, Duration.ofSeconds(seconds), Duration.ofMillis(300)));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.showTitle(title);
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 0.7f);
        }
        Text.send(sender, "<prefix><gray>Arrêt dans <white>" + seconds + " s</white> : les joueurs sont invincibles d'ici là. "
                + "<dark_gray>(retape <white>/" + label + "</white> pour éteindre tout de suite)");
        plugin.getLogger().info("/" + label + " par " + sender.getName() + " : arrêt dans " + seconds + " s (joueurs protégés).");
        String original = command;
        delayedStop = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            delayedStop = null;
            bypass = true;
            try {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), original);
            } finally {
                bypass = false;
            }
        }, seconds * 20L);
        return true;
    }

    // ───────────────────────── Connexion ─────────────────────────

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        boolean firstJoin = !player.hasPlayedBefore();
        if (shuttingDown) {
            protect(player);
        } else {
            unprotect(player);
            if (joinEnabled()) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, joinSeconds() * 20, AMPLIFIER, false, false, true));
            }
        }
        if (joinStatsEnabled()) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline() && !plugin.applications().isWaiting(player)) {
                    sendStats(player, firstJoin);
                }
            }, 20L);
        }
    }

    // ───────────────────────── Résumé de survie ─────────────────────────

    /** Les chiffres de la survie d'un joueur. */
    public record Survival(long playSeconds, long day, int deaths, int deathRank, int playerKills, int mobKills,
                           long mined, int diamonds, double kilometers) {
    }

    public Survival survival(Player player) {
        UUID uuid = player.getUniqueId();
        long play = stat(player, Statistic.PLAY_ONE_MINUTE) / 20L;
        long first = player.getFirstPlayed();
        long day = first <= 0 ? 1 : Math.max(0, (System.currentTimeMillis() - first) / 86_400_000L) + 1;
        int deaths = plugin.deaths().deaths(uuid);
        int rank = 0;
        if (deaths > 0) {
            List<DeathTracker.Row> board = plugin.deaths().leaderboard();
            for (int i = 0; i < board.size(); i++) {
                if (board.get(i).uuid().equals(uuid)) {
                    rank = i + 1;
                    break;
                }
            }
        }
        long mined = 0;
        for (Material m : Material.values()) {
            if (m.isBlock() && !m.isAir() && !m.name().startsWith("LEGACY_")) {
                mined += stat(player, Statistic.MINE_BLOCK, m);
            }
        }
        long centimeters = 0;
        for (Statistic s : Statistic.values()) {
            if (s.name().endsWith("_ONE_CM") && s != Statistic.FLY_ONE_CM && s != Statistic.FALL_ONE_CM) {
                centimeters += stat(player, s);
            }
        }
        int diamonds = plugin.topLuck().of(player).count(TopLuck.Ore.DIAMOND);
        return new Survival(play, day, deaths, rank, (int) stat(player, Statistic.PLAYER_KILLS), (int) stat(player, Statistic.MOB_KILLS),
                mined, diamonds, centimeters / 100_000.0);
    }

    private static long stat(Player player, Statistic statistic) {
        try {
            return player.getStatistic(statistic);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static long stat(Player player, Statistic statistic, Material material) {
        try {
            return player.getStatistic(statistic, material);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** Les 3 lignes du résumé (MiniMessage). */
    public static List<String> lines(String name, Survival s) {
        String sep = " <dark_gray>·</dark_gray> ";
        String bar = "<#ffb347>▍</#ffb347> ";
        String line1 = bar + "<white><bold>" + name + "</bold></white>" + sep + "<gray>" + ordinal(s.day()) + " jour sur le SMP" + sep
                + "<gold>⌚ " + Durations.playtime(s.playSeconds()) + "</gold> <gray>de jeu";
        String line2 = bar + "<#b87dff>☠ " + DeathTracker.label(s.deaths()) + "</#b87dff>"
                + (s.deathRank() > 0 ? " <dark_gray>(" + ordinal(s.deathRank()) + " du classement)</dark_gray>" : "")
                + sep + "<#ff5e62>⚔ " + thousands(s.playerKills()) + " joueur" + (s.playerKills() > 1 ? "s" : "")
                + "</#ff5e62> <gray>et</gray> <#ff5e62>" + thousands(s.mobKills()) + " monstre" + (s.mobKills() > 1 ? "s" : "") + "</#ff5e62> <gray>tués";
        String line3 = bar + "<gray>⛏ <white>" + thousands(s.mined()) + "</white> bloc" + (s.mined() > 1 ? "s minés" : " miné") + sep
                + "<#5ce9f5>♦ " + thousands(s.diamonds()) + " diamant" + (s.diamonds() > 1 ? "s" : "") + "</#5ce9f5>" + sep
                + "<#5fe07a>✈ " + String.format(Locale.FRANCE, s.kilometers() >= 100 ? "%.0f" : "%.1f", s.kilometers()) + " km</#5fe07a>";
        return List.of(line1, line2, line3);
    }

    private void sendStats(Player player, boolean firstJoin) {
        if (firstJoin) {
            Text.send(player, "<prefix><gray>Bienvenue sur le SMP ! À chaque connexion, tu verras ici le résumé de ta survie.");
            return;
        }
        List<String> lines = lines(Text.escape(player.getName()), survival(player));
        boolean everyone = joinStatsPublic() && !plugin.vanish().isVanished(player);
        for (Player p : everyone ? List.copyOf(Bukkit.getOnlinePlayers()) : List.of(player)) {
            if (!plugin.settings().get(p, fr.slipers.xsmp.feature.PlayerSettings.Setting.SUMMARY)) {
                continue;
            }
            for (String line : lines) {
                Text.send(p, line);
            }
        }
        List<String> chests = plugin.deathChests().linesFor(player);
        if (!chests.isEmpty()) {
            Text.send(player, "<gray>" + (chests.size() > 1 ? "Tes coffres de mort t'attendent :" : "Ton coffre de mort t'attend :"));
            chests.forEach(line -> Text.send(player, line));
        }
    }

    /** "1er", "2e", "14e". */
    static String ordinal(long n) {
        return n == 1 ? "1er" : n + "e";
    }

    /** "12 340" (espace normale : les espaces fines ne s'affichent pas toujours en jeu). */
    static String thousands(long n) {
        String digits = Long.toString(Math.abs(n));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < digits.length(); i++) {
            if (i > 0 && (digits.length() - i) % 3 == 0) {
                sb.append(' ');
            }
            sb.append(digits.charAt(i));
        }
        return (n < 0 ? "-" : "") + sb;
    }
}
