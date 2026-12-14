package fr.slipers.xsmp.chat;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.rank.Rank;
import fr.slipers.xsmp.rank.RankManager;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Chat mis en forme selon le rang (badge + pseudo coloré), emojis, messages de connexion/déconnexion.
 */
public final class ChatListener implements Listener {

    private final XSMPPlugin plugin;

    public ChatListener(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean enabled() {
        return plugin.getConfig().getBoolean("chat.enabled", true);
    }

    private boolean emojis(Player player) {
        return plugin.getConfig().getBoolean("chat.emojis", true) && plugin.pack().isEnabled() && player.hasPermission("xsmp.chat.emoji");
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        if (!enabled()) {
            return;
        }
        Player player = event.getPlayer();
        RankManager ranks = plugin.ranks();
        Rank rank = ranks.cachedRank(player.getUniqueId());
        Component original = event.message();
        if (emojis(player)) {
            event.message(Emojis.apply(original));
        }
        if (plugin.getConfig().getBoolean("chat.mentions", true)) {
            event.message(Mentions.apply(plugin, player, event.message()));
        }
        Component badge = ranks.badge(rank);
        Component consoleBadge = RankManager.textBadge(rank);
        Component name = ranks.chatName(player, rank);
        event.renderer((source, displayName, message, viewer) -> {
            boolean console = viewer instanceof ConsoleCommandSender;
            return Text.msg("chat-format",
                    Text.phc("badge", console ? consoleBadge : badge),
                    Text.phc("name", name),
                    Text.phc("message", console ? original : message));
        });
    }

    /** Le chat annonce-t-il qui se connecte et se déconnecte ? (non par défaut) */
    public static boolean joinQuitMessages(XSMPPlugin plugin) {
        return plugin.getConfig().getBoolean("chat.join-quit-messages", false);
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (emojis(player)) {
            player.addCustomChatCompletions(Emojis.completions());
        }
        boolean first = !player.hasPlayedBefore(); // la bienvenue d'un nouveau joueur reste annoncée (une seule fois)
        if (!first && !joinQuitMessages(plugin)) {
            event.joinMessage(null);
            return;
        }
        if (!enabled()) {
            return;
        }
        Rank rank = plugin.ranks().displayRank(player);
        String key = first ? "first-join" : "join";
        event.joinMessage(Text.msg(key, Text.phc("badge", plugin.ranks().badge(rank)),
                Text.phc("name", plugin.ranks().chatName(player, rank))));
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onQuit(PlayerQuitEvent event) {
        if (!joinQuitMessages(plugin)) {
            event.quitMessage(null);
            return;
        }
        if (!enabled()) {
            return;
        }
        Player player = event.getPlayer();
        Rank rank = plugin.ranks().cachedRank(player.getUniqueId());
        event.quitMessage(Text.msg("quit", Text.phc("badge", plugin.ranks().badge(rank)),
                Text.phc("name", plugin.ranks().chatName(player, rank))));
    }
}
