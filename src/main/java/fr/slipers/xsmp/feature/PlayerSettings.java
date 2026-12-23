package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Paramètres de jeu de chaque joueur (/parametres) : ce qu'il voit et entend dans le chat, les notifications,
 * l'affichage des coordonnées et sa confidentialité. Seules les valeurs changées sont gardées (parametres.yml).
 */
public final class PlayerSettings implements Listener {

    public enum Setting {
        MENTION_SOUND("chat.mention-sound", true),
        JOIN_QUIT("chat.join-quit", true),
        DEATHS("chat.deaths", true),
        AFK("chat.afk", true),
        VOCAB("notifications.vocab", true),
        CLOSING_SOUNDS("notifications.closing-sounds", true),
        COORDS("display.coords", false),
        CLOCK("display.clock", false),
        SNOW("display.snow", true),
        MENU_INTRO("display.menu-intro", true),
        MENU_DESERT("display.menu-desert", false),
        SEEN("privacy.seen", true),
        PLAYTIME("privacy.playtime", true),
        /** Gardé avec le compte des cosmétiques (commun au lobby et au SMP), pas dans parametres.yml. */
        COSMETICS("privacy.cosmetics", true);

        private final String key;
        private final boolean def;

        Setting(String key, boolean def) {
            this.key = key;
            this.def = def;
        }

        public String key() {
            return key;
        }

        public boolean def() {
            return def;
        }
    }

    private static final String FILE = "parametres.yml";

    private final XSMPPlugin plugin;
    private final Map<UUID, EnumMap<Setting, Boolean>> values = new HashMap<>();
    private BukkitTask hud;
    private boolean dirty;

    public PlayerSettings(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        values.clear();
        File f = new File(plugin.getDataFolder(), FILE);
        if (!f.isFile()) {
            return;
        }
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(f);
        for (String id : yml.getKeys(false)) {
            ConfigurationSection s = yml.getConfigurationSection(id);
            UUID uuid;
            try {
                uuid = UUID.fromString(id);
            } catch (IllegalArgumentException e) {
                continue;
            }
            if (s == null) {
                continue;
            }
            EnumMap<Setting, Boolean> map = new EnumMap<>(Setting.class);
            for (Setting setting : Setting.values()) {
                if (s.isBoolean(setting.key) && s.getBoolean(setting.key) != setting.def) {
                    map.put(setting, s.getBoolean(setting.key));
                }
            }
            if (!map.isEmpty()) {
                values.put(uuid, map);
            }
        }
    }

    public void start() {
        hud = Bukkit.getScheduler().runTaskTimer(plugin, this::tickHud, 40L, 10L);
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (dirty) {
                save();
            }
        }, 200L, 200L);
    }

    public void shutdown() {
        if (hud != null) {
            hud.cancel();
        }
        if (dirty) {
            save();
        }
    }

    public boolean get(UUID uuid, Setting setting) {
        if (setting == Setting.COSMETICS) {
            return plugin.cosmetics().visible(uuid);
        }
        EnumMap<Setting, Boolean> map = values.get(uuid);
        Boolean v = map == null ? null : map.get(setting);
        return v != null ? v : setting.def;
    }

    public boolean get(Player p, Setting setting) {
        return get(p.getUniqueId(), setting);
    }

    public void set(UUID uuid, Setting setting, boolean value) {
        if (setting == Setting.COSMETICS) {
            plugin.cosmetics().setVisible(uuid, value);
            return;
        }
        EnumMap<Setting, Boolean> map = values.computeIfAbsent(uuid, k -> new EnumMap<>(Setting.class));
        if (value == setting.def) {
            map.remove(setting);
            if (map.isEmpty()) {
                values.remove(uuid);
            }
        } else {
            map.put(setting, value);
        }
        dirty = true;
    }

    /** Joueurs connectés qui veulent recevoir ce type de message. */
    public Predicate<Player> wants(Setting setting) {
        return p -> get(p, setting);
    }

    /** Envoie un message aux joueurs qui ont le paramètre activé (et à la console). */
    public void broadcast(Component message, Setting setting) {
        for (Player p : Text.audience()) {
            if (get(p, setting)) {
                p.sendMessage(message);
            }
        }
        Bukkit.getConsoleSender().sendMessage(message);
    }

    private void save() {
        dirty = false;
        YamlConfiguration yml = new YamlConfiguration();
        yml.options().setHeader(java.util.List.of("Paramètres des joueurs (/parametres) : seules les valeurs changées sont gardées."));
        for (Map.Entry<UUID, EnumMap<Setting, Boolean>> e : values.entrySet()) {
            for (Map.Entry<Setting, Boolean> v : e.getValue().entrySet()) {
                yml.set(e.getKey() + "." + v.getKey().key, v.getValue());
            }
        }
        String text = yml.saveToString();
        File f = new File(plugin.getDataFolder(), FILE);
        Runnable write = () -> {
            try {
                Files.writeString(f.toPath(), text, StandardCharsets.UTF_8);
            } catch (IOException ex) {
                plugin.getLogger().warning("Impossible d'enregistrer " + FILE + " : " + ex.getMessage());
            }
        };
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, write);
        } else {
            write.run();
        }
    }

    // ───────────────────────────── Messages filtrés ─────────────────────────────

    /** Après les autres plugins (vanish, candidatures...) : on n'envoie le message qu'à ceux qui le veulent. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoin(PlayerJoinEvent event) {
        Component message = event.joinMessage();
        if (message != null && someoneOptsOut(Setting.JOIN_QUIT)) {
            event.joinMessage(null);
            broadcast(message, Setting.JOIN_QUIT);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onQuit(PlayerQuitEvent event) {
        Component message = event.quitMessage();
        if (message != null && someoneOptsOut(Setting.JOIN_QUIT)) {
            event.quitMessage(null);
            broadcast(message, Setting.JOIN_QUIT);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Component message = event.deathMessage();
        if (message != null && someoneOptsOut(Setting.DEATHS)) {
            event.deathMessage(null);
            broadcast(message, Setting.DEATHS);
        }
    }

    private boolean someoneOptsOut(Setting setting) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (Text.isolated(p) || !get(p, setting)) {
                return true;
            }
        }
        return false;
    }

    // ───────────────────────────── Coordonnées à l'écran ─────────────────────────────

    private void tickHud() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean coords = get(p, Setting.COORDS);
            boolean clock = get(p, Setting.CLOCK);
            // En combat, le bas de l'écran montre le compte à rebours
            if ((!coords && !clock) || plugin.applications().isWaiting(p) || plugin.combat() != null && plugin.combat().inCombat(p)
                    || plugin.doom() != null && plugin.doom().powers().gauge(p)) {
                continue;
            }
            p.sendActionBar(Text.mm(hudLine(p, coords, clock)));
        }
    }

    static String hudLine(Player p, boolean coords, boolean clock) {
        StringBuilder sb = new StringBuilder();
        Location l = p.getLocation();
        if (coords) {
            sb.append("<gray>X <white>").append(l.getBlockX())
                    .append(" <gray>Y <white>").append(l.getBlockY())
                    .append(" <gray>Z <white>").append(l.getBlockZ())
                    .append(" <dark_gray>• <#7fe7ff>").append(direction(l.getYaw()));
        }
        if (clock) {
            World w = l.getWorld();
            if (sb.length() > 0) {
                sb.append(" <dark_gray>• ");
            }
            if (w.getEnvironment() == World.Environment.NORMAL) {
                long time = w.getTime();
                long day = w.getFullTime() / 24000 + 1;
                int hours = (int) ((time / 1000 + 6) % 24);
                int minutes = (int) (time % 1000 * 60 / 1000);
                sb.append("<#ffb347>").append(String.format("%02d:%02d", hours, minutes))
                        .append(" <gray>jour <white>").append(day);
            } else {
                sb.append("<gray>").append(w.getEnvironment() == World.Environment.NETHER ? "Nether" : "End");
            }
        }
        return sb.toString();
    }

    static String direction(float yaw) {
        float y = ((yaw % 360) + 360) % 360;
        String[] names = {"Sud", "Sud-Ouest", "Ouest", "Nord-Ouest", "Nord", "Nord-Est", "Est", "Sud-Est"};
        return names[Math.round(y / 45f) % 8];
    }
}
