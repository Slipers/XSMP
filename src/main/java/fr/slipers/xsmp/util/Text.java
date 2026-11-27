package fr.slipers.xsmp.util;

import fr.slipers.xsmp.XSMPPlugin;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * Petit utilitaire autour de MiniMessage : messages de la config, balises <prefix> et <server>.
 */
public final class Text {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static XSMPPlugin plugin;
    private static volatile String prefix = "";
    private static volatile String server = "";

    private Text() {
    }

    public static void init(XSMPPlugin p) {
        plugin = p;
        prefix = p.getConfig().getString("messages.prefix", "<gold>XSMP</gold> <dark_gray>»</dark_gray> ");
        server = p.getConfig().getString("server-name", "<gold><bold>X SMP</bold></gold>");
    }

    private static TagResolver base() {
        return TagResolver.resolver(Placeholder.parsed("prefix", prefix), Placeholder.parsed("server", server));
    }

    /** Désérialise une chaîne MiniMessage (avec <prefix> et <server>). */
    public static Component mm(String input, TagResolver... resolvers) {
        return MM.deserialize(input, TagResolver.resolver(base(), TagResolver.resolver(resolvers)));
    }

    /** Message de la section "messages" de config.yml. */
    public static Component msg(String key, TagResolver... resolvers) {
        String raw = plugin.getConfig().getString("messages." + key);
        if (raw == null) {
            raw = "<red>[XSMP] Message manquant dans config.yml : messages." + key + "</red>";
        }
        return mm(raw, resolvers);
    }

    public static void send(Audience audience, String input, TagResolver... resolvers) {
        audience.sendMessage(mm(input, resolvers));
    }

    /** Placeholder texte brut (jamais interprété comme MiniMessage : sûr pour les pseudos). */
    public static TagResolver ph(String key, String value) {
        return Placeholder.unparsed(key, value == null ? "" : value);
    }

    /** Placeholder composant. */
    public static TagResolver phc(String key, ComponentLike component) {
        return Placeholder.component(key, component);
    }

    public static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    public static String escape(String input) {
        return MM.escapeTags(input);
    }

    /** Les noms/lores d'items sont en italique par défaut : on l'enlève. */
    public static Component noItalic(Component component) {
        return component.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }
}
