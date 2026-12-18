package fr.slipers.xsmp.discord;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiscordNotifierTest {

    @Test
    void payloadIsValidJsonWithoutPings() {
        UUID id = UUID.fromString("11111111-1111-4111-8111-111111111111");
        String json = DiscordNotifier.payload("XSMP \"test\"", 0xED4245, "Titre", "Ligne 1\nLigne \"2\" \\ @everyone", id, "Kiwi_");
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        assertEquals("XSMP \"test\"", root.get("username").getAsString());
        JsonObject embed = root.getAsJsonArray("embeds").get(0).getAsJsonObject();
        assertEquals("Ligne 1\nLigne \"2\" \\ @everyone", embed.get("description").getAsString());
        assertEquals(0xED4245, embed.get("color").getAsInt());
        assertEquals("Kiwi_", embed.getAsJsonObject("author").get("name").getAsString());
        assertTrue(embed.getAsJsonObject("author").get("icon_url").getAsString().contains(id.toString()));
        // Aucune mention ne doit pouvoir sonner sur Discord
        assertTrue(root.getAsJsonObject("allowed_mentions").getAsJsonArray("parse").isEmpty());
    }

    @Test
    void escapesDiscordMarkdown() {
        assertEquals("Kiwi\\_\\_", DiscordNotifier.escape("Kiwi__"));
        assertEquals("\\*gras\\*", DiscordNotifier.escape("*gras*"));
        assertEquals("\\# pas un titre", DiscordNotifier.escape("# pas un titre"));
        assertEquals("a-b", DiscordNotifier.escape("a-b"));
        assertEquals("\\[clic\\](https://x.y)", DiscordNotifier.escape("[clic](https://x.y)"));
    }

    @Test
    void webhookPattern() {
        assertTrue(DiscordNotifier.WEBHOOK.matcher("https://discord.com/api/webhooks/123456/abc_DEF-ghi").matches());
        assertTrue(DiscordNotifier.WEBHOOK.matcher("https://canary.discord.com/api/webhooks/1/x").matches());
        assertFalse(DiscordNotifier.WEBHOOK.matcher("https://evil.com/api/webhooks/1/x").matches());
        assertFalse(DiscordNotifier.WEBHOOK.matcher("http://discord.com/api/webhooks/1/x").matches());
    }
}
