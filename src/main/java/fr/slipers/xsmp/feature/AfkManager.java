package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Détection AFK : tag [AFK] dans la tab list, annonce, et les AFK ne bloquent pas la nuit.
 */
public final class AfkManager implements Listener {

    private final XSMPPlugin plugin;
    private final Map<UUID, Long> lastActivity = new ConcurrentHashMap<>();
    private final Set<UUID> afk = ConcurrentHashMap.newKeySet();
    private BukkitTask task;
    private volatile boolean enabled;
    private volatile long timeoutMillis;
    private volatile boolean ignoreSleep;
    private volatile boolean announce;

    public AfkManager(XSMPPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        enabled = plugin.getConfig().getBoolean("afk.enabled", true);
        timeoutMillis = Math.max(1, plugin.getConfig().getLong("afk.timeout-minutes", 5)) * 60_000L;
        ignoreSleep = plugin.getConfig().getBoolean("afk.ignore-sleep", true);
        announce = plugin.getConfig().getBoolean("afk.announce", true);
    }

    public void start() {
        long now = System.currentTimeMillis();
        Bukkit.getOnlinePlayers().forEach(p -> lastActivity.put(p.getUniqueId(), now));
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::check, 100L, 100L);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (afk.contains(p.getUniqueId())) {
                p.setSleepingIgnored(false);
            }
        }
        afk.clear();
    }

    public boolean isAfk(UUID uuid) {
        return afk.contains(uuid);
    }

    /** /afk : bascule manuelle. */
    public void toggle(Player player) {
        boolean value = !afk.contains(player.getUniqueId());
        if (!value) {
            lastActivity.put(player.getUniqueId(), System.currentTimeMillis());
        }
        setAfk(player, value);
    }

    private void check() {
        if (!enabled) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (afk.contains(p.getUniqueId())) {
                continue;
            }
            long last = lastActivity.computeIfAbsent(p.getUniqueId(), id -> now);
            if (now - last >= timeoutMillis) {
                setAfk(p, true);
            }
        }
    }

    private void setAfk(Player player, boolean value) {
        UUID id = player.getUniqueId();
        if (value ? !afk.add(id) : !afk.remove(id)) {
            return;
        }
        if (ignoreSleep) {
            player.setSleepingIgnored(value);
        }
        plugin.performance().afkChanged(player, value);
        // Le tag [AFK] est affiché par le système de rangs (suffixe de l'équipe : tab list + nametag)
        plugin.ranks().refresh(player);
        Component message = Text.msg(value ? "afk-on" : "afk-off", Text.ph("player", player.getName()));
        if (announce && !plugin.vanish().isVanished(player)) {
            Text.audience().forEach(p -> {
                if (p == player || plugin.settings().get(p, fr.slipers.xsmp.feature.PlayerSettings.Setting.AFK)) {
                    p.sendMessage(message);
                }
            });
        } else {
            player.sendMessage(message);
        }
    }

    private void activity(Player player) {
        lastActivity.put(player.getUniqueId(), System.currentTimeMillis());
        if (afk.contains(player.getUniqueId())) {
            if (Bukkit.isPrimaryThread()) {
                setAfk(player, false);
            } else {
                Bukkit.getScheduler().runTask(plugin, () -> setAfk(player, false));
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        lastActivity.put(event.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        lastActivity.remove(id);
        if (afk.remove(id)) {
            event.getPlayer().setSleepingIgnored(false);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player p = event.getPlayer();
        if (event.hasChangedOrientation()
                || (event.hasChangedPosition() && !p.isInsideVehicle() && !p.isInWater())) {
            activity(p);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChat(AsyncChatEvent event) {
        activity(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        String msg = event.getMessage().toLowerCase();
        if (!msg.equals("/afk") && !msg.startsWith("/afk ")) {
            activity(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent event) {
        activity(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventory(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player p) {
            activity(p);
        }
    }
}
