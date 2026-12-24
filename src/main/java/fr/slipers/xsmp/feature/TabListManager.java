package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.scheduler.BukkitTask;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * En-tête et pied de la tab list (configurables dans config.yml, rafraîchis toutes les 2 secondes).
 */
public final class TabListManager implements Listener {

    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");

    private final XSMPPlugin plugin;
    private BukkitTask task;
    private boolean shown;

    public TabListManager(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::updateAll, 20L, 40L);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        clearAll();
    }

    private boolean enabled() {
        return plugin.getConfig().getBoolean("tablist.enabled", true);
    }

    public void updateAll() {
        if (!enabled()) {
            if (shown) {
                clearAll();
            }
            return;
        }
        shown = true;
        TagResolver common = common();
        for (Player p : Bukkit.getOnlinePlayers()) {
            update(p, common);
        }
    }

    private void clearAll() {
        shown = false;
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendPlayerListHeaderAndFooter(Component.empty(), Component.empty());
        }
    }

    /** Valeurs identiques pour tous les joueurs. */
    private TagResolver common() {
        ZonedDateTime now = plugin.access().now();
        double tps = Math.min(20.0, Bukkit.getTPS()[0]);
        String tpsColor = tps >= 18 ? "green" : tps >= 15 ? "yellow" : "red";
        UUID minorant = plugin.deaths().isEnabled() ? plugin.deaths().minorant() : null;
        return TagResolver.resolver(
                Text.ph("online", String.valueOf(plugin.vanish().visibleCount())),
                Text.ph("max", String.valueOf(Bukkit.getMaxPlayers())),
                Text.phc("tps", Text.mm("<" + tpsColor + ">" + String.format(java.util.Locale.FRANCE, "%.1f", tps))),
                Text.ph("time", now.format(HOUR)),
                Text.ph("date", Durations.formatAbsolute(now)),
                Text.phc("status", status(now)),
                Text.ph("minorant", minorant == null ? "personne" : DeathTracker.nameOf(minorant)),
                Text.phc("noel", plugin.christmas().active() ? Text.mm(plugin.christmas().countdown()) : net.kyori.adventure.text.Component.empty()));
    }

    private Component status(ZonedDateTime now) {
        // Au lobby, l'état affiché est celui du SMP (ses horaires, son mode Noël...), pas celui du lobby lui-même
        fr.slipers.xsmp.net.Network net = plugin.network();
        if (plugin.isLobby() && net != null && net.active()) {
            var smp = net.servers().stream().filter(s -> !s.lobby() && s.status() != null).findFirst().orElse(null);
            if (smp != null) {
                if (smp.open()) {
                    long closes = smp.status().has("closesAt") ? smp.status().get("closesAt").getAsLong() : -1;
                    String until = closes > 0 ? "jusqu'à " + Durations.formatDate(at(closes, now), now) : "";
                    return Text.msg("tab-status-open", Text.ph("until", until));
                }
                String reopen = smp.opensAt() > 0 ? Durations.formatDate(at(smp.opensAt(), now), now) : "prochainement";
                return Text.msg("tab-status-closed", Text.ph("reopen", reopen));
            }
        }
        if (plugin.access().isOpen()) {
            String until = plugin.access().nextClosing().map(t -> "jusqu'à " + Durations.formatDate(t, now)).orElse("");
            return Text.msg("tab-status-open", Text.ph("until", until));
        }
        String reopen = plugin.access().nextOpening(now).map(t -> Durations.formatDate(t, now)).orElse("prochainement");
        return Text.msg("tab-status-closed", Text.ph("reopen", reopen));
    }

    private static ZonedDateTime at(long epochMillis, ZonedDateTime now) {
        return java.time.Instant.ofEpochMilli(epochMillis).atZone(now.getZone());
    }

    private void update(Player player, TagResolver common) {
        TagResolver resolver = TagResolver.resolver(common,
                Text.ph("player", player.getName()),
                Text.ph("ping", String.valueOf(player.getPing())));
        String header = plugin.getConfig().getString("tablist.header", "");
        if (plugin.christmas().active() && plugin.getConfig().isString("tablist.header-noel")) {
            header = plugin.getConfig().getString("tablist.header-noel", header);
        }
        String footer = plugin.getConfig().getString("tablist.footer", "");
        player.sendPlayerListHeaderAndFooter(Text.mm(header, resolver), Text.mm(footer, resolver));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (enabled()) {
            update(event.getPlayer(), common());
        }
    }
}
