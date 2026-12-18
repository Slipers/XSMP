package fr.slipers.xsmp.discord;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.advancement.AdvancementDisplay;
import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.text.PaperComponents;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Envoie des notifications sur un webhook Discord (une file, un envoi à la fois, limites de Discord respectées).
 */
public final class DiscordNotifier implements Listener {

    /** Format d'un lien de webhook Discord. */
    public static final Pattern WEBHOOK = Pattern.compile("^https://(?:ptb\\.|canary\\.)?discord(?:app)?\\.com/api/webhooks/(\\d+)/[A-Za-z0-9_-]+$");

    private final XSMPPlugin plugin;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private ExecutorService executor;
    private volatile long lastErrorLog;

    public DiscordNotifier(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "XSMP-Discord");
            t.setDaemon(true);
            return t;
        });
    }

    /** Laisse quelques secondes aux derniers messages (arrêt du serveur) pour partir. */
    public void shutdown() {
        if (executor == null) {
            return;
        }
        executor.shutdown();
        try {
            executor.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        executor = null;
    }

    // ───────────────────────── Réglages ─────────────────────────

    public String webhookUrl() {
        return plugin.getConfig().getString("discord.webhook-url", "").trim();
    }

    public boolean isConfigured() {
        return WEBHOOK.matcher(webhookUrl()).matches();
    }

    public boolean isEnabled() {
        return plugin.getConfig().getBoolean("discord.enabled", true) && isConfigured();
    }

    /** Lien masqué pour l'affichage (le jeton du webhook est un secret). */
    public String maskedUrl() {
        Matcher m = WEBHOOK.matcher(webhookUrl());
        return m.matches() ? "webhook n°…" + m.group(1).substring(Math.max(0, m.group(1).length() - 4)) : "aucun";
    }

    public Set<DiscordEvent> activeEvents() {
        Set<String> stored = plugin.data().discordEvents();
        if (stored == null) {
            Set<DiscordEvent> defaults = EnumSet.noneOf(DiscordEvent.class);
            for (DiscordEvent e : DiscordEvent.values()) {
                if (e.defaultOn()) {
                    defaults.add(e);
                }
            }
            return defaults;
        }
        Set<DiscordEvent> set = EnumSet.noneOf(DiscordEvent.class);
        for (DiscordEvent e : DiscordEvent.values()) {
            if (stored.contains(e.name())) {
                set.add(e);
            }
        }
        return set;
    }

    public boolean isOn(DiscordEvent event) {
        return activeEvents().contains(event);
    }

    public void setOn(DiscordEvent event, boolean on) {
        Set<DiscordEvent> set = activeEvents();
        if (on) {
            set.add(event);
        } else {
            set.remove(event);
        }
        plugin.data().setDiscordEvents(set.stream().map(Enum::name).collect(Collectors.toSet()));
        plugin.data().save();
    }

    // ───────────────────────── Envoi ─────────────────────────

    /** Notification simple (titre en gras + texte). */
    public void send(DiscordEvent event, String title, String description) {
        send(event, title, description, null, null);
    }

    /**
     * @param player     joueur concerné (tête affichée), ou null
     * @param playerName pseudo affiché à côté de la tête
     */
    public void send(DiscordEvent event, String title, String description, UUID player, String playerName) {
        if (!isEnabled() || !isOn(event)) {
            return;
        }
        String json = payload(username(), event.color(), title, description, player, playerName);
        ExecutorService ex = executor;
        if (ex == null || ex.isShutdown()) {
            return;
        }
        String url = webhookUrl();
        try {
            ex.execute(() -> post(url, json, true));
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // arrêt en cours
        }
    }

    /** Message de test (GUI) : renvoie null si c'est parti, sinon l'erreur. */
    public String test(String by) {
        if (!isConfigured()) {
            return "aucun lien de webhook valide";
        }
        return post(webhookUrl(), payload(username(), 0x5865F2, "Test des notifications XSMP",
                "Si tu lis ce message, le webhook fonctionne. (envoyé par " + escape(by) + ")", null, null), false);
    }

    private String username() {
        return plugin.getConfig().getString("discord.username", "XSMP");
    }

    /** Corps JSON envoyé à Discord (un embed, aucune mention @everyone possible). */
    static String payload(String username, int color, String title, String description, UUID player, String playerName) {
        StringBuilder embed = new StringBuilder("{");
        embed.append("\"color\":").append(color);
        if (title != null && !title.isEmpty()) {
            embed.append(",\"title\":").append(json(truncate(title, 250)));
        }
        if (description != null && !description.isEmpty()) {
            embed.append(",\"description\":").append(json(truncate(description, 3900)));
        }
        if (player != null) {
            embed.append(",\"author\":{\"name\":").append(json(playerName == null ? "?" : playerName))
                    .append(",\"icon_url\":").append(json("https://mc-heads.net/avatar/" + player + "/64")).append('}');
        }
        embed.append(",\"timestamp\":").append(json(Instant.now().toString()));
        embed.append('}');
        return "{\"username\":" + json(truncate(username, 80)) + ",\"embeds\":[" + embed + "],\"allowed_mentions\":{\"parse\":[]}}";
    }

    /** Envoie (sur le thread appelant) ; réessaie une fois si Discord demande d'attendre. */
    private String post(String url, String json, boolean retry) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "XSMP-Plugin")
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            int code = response.statusCode();
            if (code == 429 && retry) {
                long waitMs = retryAfterMillis(response);
                Thread.sleep(Math.min(waitMs, 15_000));
                return post(url, json, false);
            }
            if (code >= 300) {
                return logError("HTTP " + code + (code == 401 || code == 404 ? " (lien du webhook invalide ou supprimé)" : ""));
            }
            // Pas plus de 5 messages / 2 s par webhook
            Thread.sleep(400);
            return null;
        } catch (IOException | IllegalArgumentException e) {
            return logError(e.getClass().getSimpleName() + (e.getMessage() == null ? "" : " : " + e.getMessage()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "interrompu";
        }
    }

    private static long retryAfterMillis(HttpResponse<String> response) {
        Matcher m = Pattern.compile("\"retry_after\"\\s*:\\s*([0-9.]+)").matcher(response.body());
        if (m.find()) {
            return (long) (Double.parseDouble(m.group(1)) * 1000) + 100;
        }
        return response.headers().firstValue("Retry-After").map(v -> (long) (Double.parseDouble(v) * 1000) + 100).orElse(2000L);
    }

    private String logError(String error) {
        long now = System.currentTimeMillis();
        if (now - lastErrorLog > 60_000) {
            lastErrorLog = now;
            plugin.getLogger().warning("Notification Discord impossible : " + error);
        }
        return error;
    }

    static String json(String value) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    /** Échappe le markdown Discord (pseudos avec _, messages avec *...). */
    public static String escape(String text) {
        // [ ] : pas de lien masqué [texte](adresse) écrit par un joueur
        String escaped = text.replaceAll("([\\\\*_~`|>\\[\\]])", "\\\\$1");
        // # et - ne font des titres / listes qu'en début de ligne
        return escaped.replaceAll("(?m)^([#-])", "\\\\$1");
    }

    /** Texte d'un composant Minecraft, messages vanilla traduits (morts, progrès). */
    public static String plain(Component component) {
        return component == null ? "" : Plain.SERIALIZER.serialize(component);
    }

    /** Créé au premier usage : la traduction des messages vanilla a besoin du serveur. */
    private static final class Plain {
        static final PlainTextComponentSerializer SERIALIZER = PlainTextComponentSerializer.builder()
                .flattener(PaperComponents.flattener()).build();
    }

    // ───────────────────────── Événements du jeu ─────────────────────────

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (plugin.vanish().isVanished(p) || plugin.applications().isWaiting(p) || !plugin.access().isOpen()) {
            // serveur fermé : les joueurs whitelistés entrent et sortent sans annonce sur Discord
            return;
        }
        int online = plugin.vanish().visibleCount();
        if (!p.hasPlayedBefore()) {
            send(DiscordEvent.FIRST_JOIN, null, "**" + escape(p.getName()) + "** rejoint le serveur pour la première fois, bienvenue ! 🎉",
                    p.getUniqueId(), p.getName());
        } else {
            send(DiscordEvent.JOIN, null, "**" + escape(p.getName()) + "** s'est connecté (" + online + " en ligne)", p.getUniqueId(), p.getName());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player p = event.getPlayer();
        if (plugin.vanish().isVanished(p) || plugin.applications().isWaiting(p) || !plugin.access().isOpen()) {
            // serveur fermé : les joueurs whitelistés entrent et sortent sans annonce sur Discord
            return;
        }
        int online = Math.max(0, plugin.vanish().visibleCount() - 1);
        send(DiscordEvent.QUIT, null, "**" + escape(p.getName()) + "** s'est déconnecté (" + online + " en ligne)", p.getUniqueId(), p.getName());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player p = event.getPlayer();
        String message = plain(event.deathMessage());
        if (message.isBlank()) {
            message = p.getName() + " est mort";
        }
        int deaths = plugin.deaths().deaths(p.getUniqueId());
        send(DiscordEvent.DEATH, null, "☠️ " + escape(message) + " *(" + deaths + (deaths > 1 ? " morts)*" : " mort)*"),
                p.getUniqueId(), p.getName());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onAdvancement(PlayerAdvancementDoneEvent event) {
        AdvancementDisplay display = event.getAdvancement().getDisplay();
        if (display == null || !display.doesAnnounceToChat() || event.getAdvancement().getKey().getKey().startsWith("recipes/")) {
            return;
        }
        Player p = event.getPlayer();
        String title = plain(display.title());
        String kind = switch (display.frame()) {
            case CHALLENGE -> "a relevé le défi";
            case GOAL -> "a atteint l'objectif";
            default -> "a obtenu le progrès";
        };
        send(DiscordEvent.ADVANCEMENT, null, "🏆 **" + escape(p.getName()) + "** " + kind + " **" + escape(title) + "**",
                p.getUniqueId(), p.getName());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        if (!isEnabled() || !isOn(DiscordEvent.CHAT)) {
            return;
        }
        Player p = event.getPlayer();
        send(DiscordEvent.CHAT, null, escape(Text.plain(event.originalMessage())), p.getUniqueId(), p.getName());
    }
}
