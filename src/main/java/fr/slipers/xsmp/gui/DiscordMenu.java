package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.discord.DiscordEvent;
import fr.slipers.xsmp.discord.DiscordNotifier;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Notifications Discord (menu vanilla) : lien du webhook, test, et choix de ce qui est envoyé. */
public final class DiscordMenu extends Screen {

    public DiscordMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return "<#5865f2><bold>Notifications Discord";
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.SETTINGS);
    }

    @Override
    protected void build() {
        DiscordNotifier discord = plugin.discord();
        boolean configured = discord.isConfigured();
        boolean enabled = plugin.getConfig().getBoolean("discord.enabled", true);
        text("<gray>Lien : " + (configured ? "<white>" + Text.escape(discord.maskedUrl()) : "<red>aucun webhook"),
                "<dark_gray>Le lien du webhook est un secret : ne le partage pas.");

        // ── Lien du webhook ──
        button(Icon.of(Material.NAME_TAG), "<aqua>" + (configured ? "Changer le lien" : "Coller un lien"), List.of(
                "<dark_gray>Discord : paramètres du salon → Intégrations", "<dark_gray>→ Webhooks → Nouveau webhook → Copier l'URL"),
                () -> askText("Lien du webhook", List.of("<gray>Colle le <aqua>lien du webhook Discord</aqua> :",
                        "<dark_gray>https://discord.com/api/webhooks/..."), "", 256, 1, input -> {
                    String url = input.strip();
                    if (!DiscordNotifier.WEBHOOK.matcher(url).matches()) {
                        return "Ce n'est pas un lien de webhook Discord valide.";
                    }
                    saveConfig("discord.webhook-url", url);
                    new DiscordMenu(plugin, viewer).done("Webhook enregistré. <gray>Clique sur « Tester » pour vérifier.");
                    return null;
                }));
        if (configured) {
            button(Icon.item("barrier"), "<red>Supprimer le lien", () -> confirm("Supprimer le webhook ?",
                    List.of("<gray>Plus rien ne sera envoyé sur Discord", "<gray>jusqu'à ce que tu colles un nouveau lien."), "<red>Supprimer", () -> {
                        saveConfig("discord.webhook-url", "");
                        new DiscordMenu(plugin, viewer).done("Lien du webhook supprimé.");
                    }));
        }
        toggle(Icon.of(enabled && configured ? Material.LIME_CONCRETE : Material.RED_CONCRETE), "<white>Notifications", enabled, List.of(
                configured ? "<gray>Active ou coupe toutes les notifications" : "<red>Aucun lien de webhook configuré.",
                "<gray>sans perdre tes réglages."), value -> saveConfig("discord.enabled", value));
        button(Icon.of(Material.BELL), "<gold>Envoyer un test", List.of("<gray>Envoie un message sur le salon Discord", "<gray>pour vérifier que tout marche."), () -> {
            if (!configured) {
                fail("Configure d'abord le lien du webhook.");
                return;
            }
            close();
            Text.send(viewer, "<prefix><gray>Envoi du message de test...");
            String by = viewer.getName();
            CompletableFuture.supplyAsync(() -> discord.test(by)).thenAccept(error -> Bukkit.getScheduler().runTask(plugin, () -> {
                if (error == null) {
                    Text.send(viewer, "<prefix><green>Message de test envoyé : regarde ton salon Discord !");
                } else {
                    Text.send(viewer, "<prefix><red>Échec de l'envoi : " + Text.escape(error));
                }
            }));
        });

        // ── Choix des notifications ──
        Set<DiscordEvent> active = discord.activeEvents();
        for (DiscordEvent e : DiscordEvent.values()) {
            boolean on = active.contains(e);
            List<String> tip = new ArrayList<>();
            tip.add(on ? "<green>Envoyée sur Discord" : "<red>Pas envoyée");
            toggle(Icon.of(e.icon()), "<white>" + e.label(), on, tip, value -> discord.setOn(e, value));
        }
    }
}
