package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Demande une saisie au joueur dans le chat (pseudo, durée...). Le message n'est pas envoyé aux autres.
 */
public final class ChatPrompt implements Listener {

    private static final long TIMEOUT_TICKS = 20L * 60;

    private record Pending(Consumer<String> onInput, Runnable onCancel, BukkitTask timeout) {
    }

    private final XSMPPlugin plugin;
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();

    public ChatPrompt(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * @param question  question au format MiniMessage
     * @param onInput   appelé sur le thread principal avec le texte tapé
     * @param onCancel  appelé si le joueur tape "annuler" (peut être null)
     */
    public void ask(Player player, String question, Consumer<String> onInput, Runnable onCancel) {
        UUID id = player.getUniqueId();
        Pending previous = pending.remove(id);
        if (previous != null) {
            previous.timeout().cancel();
        }
        // Fermeture au tick suivant : on est souvent appelé depuis un clic d'inventaire
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu) {
                player.closeInventory();
            }
        });
        Text.send(player, "<newline><prefix>" + question);
        Text.send(player, "<prefix><gray>Écris ta réponse dans le chat, ou <red>annuler</red>. <dark_gray>(60 s)</dark_gray><newline>");
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1.4f);
        BukkitTask timeout = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (pending.remove(id) != null && player.isOnline()) {
                Text.send(player, "<prefix><red>Temps écoulé, saisie annulée.</red>");
            }
        }, TIMEOUT_TICKS);
        pending.put(id, new Pending(onInput, onCancel, timeout));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        Pending prompt = pending.remove(player.getUniqueId());
        if (prompt == null) {
            return;
        }
        event.setCancelled(true);
        String input = Text.plain(event.message()).trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            prompt.timeout().cancel();
            if (!player.isOnline()) {
                return;
            }
            if (input.equalsIgnoreCase("annuler") || input.equalsIgnoreCase("cancel")) {
                Text.send(player, "<prefix><gray>Saisie annulée.</gray>");
                if (prompt.onCancel() != null) {
                    prompt.onCancel().run();
                }
                return;
            }
            prompt.onInput().accept(input);
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Pending prompt = pending.remove(event.getPlayer().getUniqueId());
        if (prompt != null) {
            prompt.timeout().cancel();
        }
    }

    public void shutdown() {
        pending.values().forEach(p -> p.timeout().cancel());
        pending.clear();
    }
}
