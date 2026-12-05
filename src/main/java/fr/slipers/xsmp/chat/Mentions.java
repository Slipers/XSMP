package fr.slipers.xsmp.chat;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Mentions dans le chat : "@pseudo" est mis en valeur et le joueur mentionné entend un son.
 * "@tous" / "@everyone" (admins) mentionne tout le monde.
 */
public final class Mentions {

    private static final Pattern MENTION = Pattern.compile("@([A-Za-z0-9_]{2,16})");
    public static final String EVERYONE_PERMISSION = "xsmp.chat.mention.everyone";

    private Mentions() {
    }

    /** Remplace les mentions (appelé depuis le chat asynchrone) et programme les sons. */
    public static Component apply(XSMPPlugin plugin, Player sender, Component message) {
        Set<Player> mentioned = new LinkedHashSet<>();
        boolean[] everyone = {false};
        Component result = message.replaceText(TextReplacementConfig.builder()
                .match(MENTION)
                .replacement((match, builder) -> {
                    String name = match.group(1);
                    String lower = name.toLowerCase(Locale.ROOT);
                    if ((lower.equals("tous") || lower.equals("everyone") || lower.equals("all")) && sender.hasPermission(EVERYONE_PERMISSION)) {
                        everyone[0] = true;
                        mentioned.addAll(Text.audience());
                        return Text.msg("mention-everyone");
                    }
                    Player target = Bukkit.getPlayerExact(name);
                    if (target == null) {
                        return builder;
                    }
                    mentioned.add(target);
                    return Text.msg("mention", Text.ph("player", target.getName()))
                            .hoverEvent(HoverEvent.showText(Text.mm("<gray>Mention de " + Text.escape(target.getName()))));
                })
                .build());
        if (mentioned.isEmpty()) {
            return message;
        }
        mentioned.remove(sender);
        String from = sender.getName();
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (Player target : mentioned) {
                if (!target.isOnline()) {
                    continue;
                }
                if (plugin.settings().get(target, fr.slipers.xsmp.feature.PlayerSettings.Setting.MENTION_SOUND)) {
                    target.playSound(target.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.6f);
                target.playSound(target.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.7f, 1.8f);
                }
                target.sendActionBar(Text.msg("mention-actionbar", Text.ph("player", from)));
                if (!everyone[0] && plugin.afk().isAfk(target.getUniqueId()) && sender.isOnline()) {
                    Text.send(sender, "<prefix><gray><white>" + Text.escape(target.getName()) + "</white> est AFK, il ne répondra peut-être pas tout de suite.");
                }
            }
        });
        return result;
    }
}
