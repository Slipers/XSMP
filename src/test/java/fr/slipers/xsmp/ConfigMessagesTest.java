package fr.slipers.xsmp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Vérifie que chaque message de config.yml s'affiche sans balise restée en texte brut.
 */
class ConfigMessagesTest {

    @Test
    @SuppressWarnings("unchecked")
    void allMessagesRenderCleanly() throws Exception {
        Map<String, Object> root;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("config.yml")) {
            assertNotNull(in, "config.yml introuvable");
            root = new Yaml().load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        Map<String, Object> messages = (Map<String, Object>) root.get("messages");
        MiniMessage mm = MiniMessage.miniMessage();
        TagResolver resolvers = TagResolver.resolver(
                Placeholder.parsed("prefix", messages.get("prefix").toString()),
                Placeholder.parsed("server", root.get("server-name").toString()),
                Placeholder.unparsed("time", "15 minutes"),
                Placeholder.unparsed("reopen", "vendredi à 12:00"),
                Placeholder.unparsed("seconds", "5"),
                Placeholder.unparsed("date", "vendredi à 12:00"),
                Placeholder.unparsed("in", "4 jours"),
                Placeholder.unparsed("until", "jusqu'à lundi à 00:00"),
                Placeholder.unparsed("player", "Steve"),
                Placeholder.unparsed("author", "Slipers"),
                Placeholder.unparsed("deaths", "3 morts"),
                Placeholder.unparsed("previous", "Alex"),
                Placeholder.component("badge", Component.text("[Majorant]")),
                Placeholder.component("name", Component.text("Steve")),
                Placeholder.component("rank", Component.text("Majorant")),
                Placeholder.component("message", Component.text("Salut")),
                Placeholder.component("reopen_line", Component.text("Réouverture vendredi à 12:00")));

        assertTrue(messages.size() > 20);
        for (Map.Entry<String, Object> entry : messages.entrySet()) {
            String plain = PlainTextComponentSerializer.plainText().serialize(mm.deserialize(entry.getValue().toString(), resolvers));
            assertFalse(plain.contains("<") || plain.contains(">"), () -> "Balise non interprétée dans messages." + entry.getKey() + " : " + plain);
            assertFalse(plain.isBlank(), () -> "Message vide : messages." + entry.getKey());
        }
    }
}
