package fr.slipers.xsmp.feature;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.chat.ChatListener;
import fr.slipers.xsmp.discord.DiscordEvent;
import fr.slipers.xsmp.discord.DiscordNotifier;
import fr.slipers.xsmp.rank.Rank;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * /vanish : un admin devient invisible pour les joueurs (et disparaît de la tab list, du compteur de joueurs
 * et de Discord). Les admins ({@code xsmp.vanish.see}) continuent de le voir. L'état est gardé à la déconnexion.
 */
public final class VanishManager implements Listener {

    public static final String SEE = "xsmp.vanish.see";

    private final XSMPPlugin plugin;
    private BukkitTask task;

    public VanishManager(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            applyFor(p);
        }
        // Rappel permanent dans la barre d'action
        task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (isVanished(p)) {
                    p.sendActionBar(Text.msg("vanish-actionbar"));
                }
            }
        }, 40L, 40L);
    }

    /** Montre tout le monde (les masquages sont liés à cette instance du plugin ; la suivante les refait). */
    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (viewer != other && isVanished(other)) {
                    viewer.showPlayer(plugin, other);
                }
            }
        }
    }

    public boolean isVanished(UUID uuid) {
        return plugin.data().vanished().contains(uuid);
    }

    public boolean isVanished(Player player) {
        return isVanished(player.getUniqueId());
    }

    public List<Player> vanishedOnline() {
        return Bukkit.getOnlinePlayers().stream().filter(this::isVanished).map(p -> (Player) p).toList();
    }

    /** Joueurs en ligne visibles par tout le monde (pour les compteurs). */
    public int visibleCount() {
        int n = 0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!isVanished(p)) {
                n++;
            }
        }
        return n;
    }

    public boolean canSee(Player viewer, Player target) {
        return viewer == target || !isVanished(target) || viewer.hasPermission(SEE);
    }

    /** Passe un joueur en vanish (ou l'en sort). */
    public void set(Player target, boolean vanish, CommandSender by) {
        if (vanish == isVanished(target)) {
            return;
        }
        if (vanish) {
            plugin.data().vanished().add(target.getUniqueId());
        } else {
            plugin.data().vanished().remove(target.getUniqueId());
        }
        plugin.data().save();
        apply(target);
        plugin.ranks().refresh(target);

        // Les autres croient à une déconnexion / connexion (rien si le chat ne les annonce pas)
        Component fake = ChatListener.joinQuitMessages(plugin) ? joinQuit(target, !vanish) : null;
        Component notice = Text.msg(vanish ? "vanish-admin-on" : "vanish-admin-off", Text.ph("player", target.getName()));
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p == target) {
                continue;
            }
            if (p.hasPermission(SEE)) {
                p.sendMessage(notice);
            } else if (fake != null) {
                p.sendMessage(fake);
            }
        }
        target.sendMessage(Text.msg(vanish ? "vanish-on" : "vanish-off"));
        if (!vanish) {
            target.sendActionBar(Component.empty());
        }
        if (by != target) {
            Text.send(by, "<prefix><gray>" + target.getName() + " est maintenant " + (vanish ? "<aqua>invisible" : "<green>visible") + "<gray>.");
        }
        if (plugin.access().isOpen()) { // serveur fermé : pas de fausse connexion annoncée sur Discord
            int online = visibleCount();
            plugin.discord().send(vanish ? DiscordEvent.QUIT : DiscordEvent.JOIN, null,
                    "**" + DiscordNotifier.escape(target.getName()) + "** " + (vanish ? "s'est déconnecté" : "s'est connecté") + " (" + online + " en ligne)",
                    target.getUniqueId(), target.getName());
        }
        plugin.tablist().updateAll();
        plugin.getLogger().info(target.getName() + (vanish ? " passe en vanish." : " sort du vanish.") + (by != target ? " (par " + by.getName() + ")" : ""));
    }

    public void toggle(Player target, CommandSender by) {
        set(target, !isVanished(target), by);
    }

    /** Après un « montrer à tous » (fin de duel...) : recache les joueurs en vanish à ce joueur, et lui s'il l'est. */
    public void refreshFor(Player viewer) {
        applyFor(viewer);
    }

    /** Met à jour qui voit {@code target}. */
    private void apply(Player target) {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (viewer == target) {
                continue;
            }
            if (canSee(viewer, target)) {
                viewer.showPlayer(plugin, target);
            } else {
                viewer.hidePlayer(plugin, target);
            }
        }
    }

    /** Met à jour ce que voit {@code viewer} (et qui le voit, s'il est lui-même en vanish). */
    private void applyFor(Player viewer) {
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other == viewer) {
                continue;
            }
            if (isVanished(other)) {
                if (canSee(viewer, other)) {
                    viewer.showPlayer(plugin, other);
                } else {
                    viewer.hidePlayer(plugin, other);
                }
            }
        }
        if (isVanished(viewer)) {
            apply(viewer);
        }
    }

    private Component joinQuit(Player player, boolean join) {
        if (plugin.getConfig().getBoolean("chat.enabled", true)) {
            Rank rank = plugin.ranks().displayRank(player);
            return Text.msg(join ? "join" : "quit", Text.phc("badge", plugin.ranks().badge(rank)),
                    Text.phc("name", plugin.ranks().chatName(player, rank)));
        }
        return Component.translatable(join ? "multiplayer.player.joined" : "multiplayer.player.left", NamedTextColor.YELLOW, player.displayName());
    }

    // ───────────────────────── Événements ─────────────────────────

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoinEarly(PlayerJoinEvent event) {
        applyFor(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!isVanished(player)) {
            return;
        }
        event.joinMessage(null);
        player.sendMessage(Text.msg("vanish-still"));
        Component notice = Text.msg("vanish-admin-join", Text.ph("player", player.getName()));
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p != player && p.hasPermission(Perms.ADMIN)) {
                p.sendMessage(notice);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onQuit(PlayerQuitEvent event) {
        if (isVanished(event.getPlayer())) {
            event.quitMessage(null);
        }
    }

    /** Le joueur en vanish n'est pas compté dans la liste des serveurs. */
    @EventHandler
    public void onPing(PaperServerListPingEvent event) {
        List<Player> hidden = vanishedOnline();
        if (hidden.isEmpty()) {
            return;
        }
        Set<UUID> ids = new HashSet<>();
        hidden.forEach(p -> ids.add(p.getUniqueId()));
        event.getListedPlayers().removeIf(info -> ids.contains(info.id()));
        event.setNumPlayers(Math.max(0, event.getNumPlayers() - hidden.size()));
    }

    /** Les monstres ignorent un joueur en vanish. */
    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        if (event.getTarget() instanceof Player p && isVanished(p)) {
            event.setCancelled(true);
        }
    }

    /** Il ne ramasse pas les objets (sinon les autres les voient disparaître). */
    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player p && isVanished(p) && plugin.getConfig().getBoolean("vanish.no-pickup", true)) {
            event.setCancelled(true);
        }
    }
}
