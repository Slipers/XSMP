package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.chat.Emojis;
import fr.slipers.xsmp.discord.DiscordEvent;
import fr.slipers.xsmp.discord.DiscordNotifier;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.List;

/**
 * /annonce <message> (alias /announcement) : grosse annonce dans le chat + titre à l'écran + son.
 * Le message accepte les couleurs MiniMessage et les emojis.
 */
public final class AnnounceCommand implements TabExecutor {

    private static final int TITLE_MAX_LENGTH = 48;

    private final XSMPPlugin plugin;

    public AnnounceCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) {
            Text.send(sender, "<prefix><red>Usage : /" + label + " " + Text.escape("<message>")
                    + " <gray>(couleurs MiniMessage et emojis :fire: acceptés)");
            return true;
        }
        String raw = String.join(" ", args);
        Component content = MiniMessage.miniMessage().deserialize(raw);
        if (plugin.pack().isEnabled()) {
            content = Emojis.apply(content);
        }
        String plain = Text.plain(content);

        Component box = Text.msg("announce", Text.phc("message", content), Text.ph("author", sender.getName()));
        boolean title = plugin.getConfig().getBoolean("chat.announce-title", true);
        Title screen = Title.title(
                Text.msg("announce-title"),
                plain.length() <= TITLE_MAX_LENGTH ? content : Text.msg("announce-subtitle-long"),
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(4), Duration.ofMillis(800)));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(box);
            if (title) {
                p.showTitle(screen);
            }
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1.2f);
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.5f, 1.4f);
        }
        plugin.getLogger().info("[Annonce de " + sender.getName() + "] " + plain);
        plugin.discord().send(DiscordEvent.ANNOUNCE, "📢 Annonce",
                DiscordNotifier.escape(plain) + "\n\n*— " + DiscordNotifier.escape(sender.getName()) + "*");
        if (!(sender instanceof Player)) {
            Text.send(sender, "<prefix><green>Annonce envoyée.");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        String last = args.length == 0 ? "" : args[args.length - 1];
        if (last.startsWith(":") && plugin.pack().isEnabled()) {
            return XsmpCommand.filter(Emojis.completions(), last);
        }
        return List.of();
    }
}
