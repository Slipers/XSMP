package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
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

/**
 * Connexion & arrêt :
 * <ul>
 *   <li>Juste avant l'arrêt du serveur (redémarrage XSMP, /stop, /restart), tout le monde devient invincible
 *   (Résistance V) : personne ne meurt à cause d'un lag ou d'un bug pendant l'arrêt.</li>
 *   <li>À chaque connexion, quelques secondes d'invincibilité (le temps que le monde charge).</li>
 *   <li>À la connexion, rappel (à lui seul) des coffres de mort qui attendent le joueur.</li>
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
        if (shuttingDown) {
            protect(player);
        } else {
            unprotect(player);
            if (joinEnabled()) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, joinSeconds() * 20, AMPLIFIER, false, false, true));
            }
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline() && !plugin.applications().isWaiting(player)) {
                remindDeathChests(player);
            }
        }, 20L);
    }

    /** Ses coffres de mort en attente : message privé, seulement s'il y en a. */
    private void remindDeathChests(Player player) {
        List<String> chests = plugin.deathChests().linesFor(player);
        if (!chests.isEmpty()) {
            Text.send(player, "<gray>" + (chests.size() > 1 ? "Tes coffres de mort t'attendent :" : "Ton coffre de mort t'attend :"));
            chests.forEach(line -> Text.send(player, line));
        }
    }
}
