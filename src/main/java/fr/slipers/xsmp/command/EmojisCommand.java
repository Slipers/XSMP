package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.chat.Emojis;
import fr.slipers.xsmp.util.Glyphs;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * /emojis : liste des emojis, clic pour l'insérer dans le chat.
 */
public final class EmojisCommand implements TabExecutor {

    private static final int PER_LINE = 4;

    private final XSMPPlugin plugin;

    public EmojisCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!plugin.pack().isEnabled() || !plugin.getConfig().getBoolean("chat.emojis", true)) {
            Text.send(sender, "<prefix><gray>Les emojis sont désactivés sur ce serveur.");
            return true;
        }
        Text.send(sender, "<newline><prefix><gold><bold>Emojis</bold></gold> <gray>— écris <white>:nom:</white> dans le chat, ou clique pour l'insérer :");
        List<String> names = Emojis.NAMES;
        for (int i = 0; i < names.size(); i += PER_LINE) {
            TextComponent.Builder line = Component.text().content("  ");
            for (int j = i; j < Math.min(i + PER_LINE, names.size()); j++) {
                String name = names.get(j);
                String aliases = Emojis.aliasesOf(name);
                Component hover = Component.text(":" + name + ":", NamedTextColor.WHITE)
                        .append(aliases.isEmpty() ? Component.empty() : Component.newline().append(Component.text("Aussi : " + aliases, NamedTextColor.GRAY)))
                        .append(Component.newline()).append(Component.text("Clique pour l'écrire", NamedTextColor.YELLOW));
                line.append(Component.text()
                        .append(Glyphs.glyph(Emojis.glyphOf(name)))
                        .append(Component.text(" :" + name + ":", NamedTextColor.GRAY))
                        .hoverEvent(HoverEvent.showText(hover))
                        .clickEvent(ClickEvent.suggestCommand(":" + name + ":")));
                line.append(Component.text("   "));
            }
            sender.sendMessage(line.build());
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        return List.of();
    }
}
