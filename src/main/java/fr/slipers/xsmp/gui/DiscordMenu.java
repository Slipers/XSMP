package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.discord.DiscordEvent;
import fr.slipers.xsmp.discord.DiscordNotifier;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Webhook Discord : lien, test, et choix des notifications envoyées.
 */
public final class DiscordMenu extends Menu {

    private static final int[] SLOTS = {19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};

    public DiscordMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected String title() {
        return "<dark_gray>Notifications Discord";
    }

    @Override
    protected void build() {
        DiscordNotifier discord = plugin.discord();
        boolean configured = discord.isConfigured();
        boolean enabled = plugin.getConfig().getBoolean("discord.enabled", true);

        // ── Lien du webhook ──
        List<String> linkLore = new ArrayList<>();
        linkLore.add("<gray>Lien actuel : <white>" + (configured ? discord.maskedUrl() : "<red>aucun"));
        linkLore.add("");
        linkLore.add("<dark_gray>Discord : paramètres du salon → Intégrations");
        linkLore.add("<dark_gray>→ Webhooks → Nouveau webhook → Copier l'URL");
        linkLore.add("");
        linkLore.add("<yellow>▸ Clic gauche : coller un lien");
        if (configured) {
            linkLore.add("<red>▸ Clic droit : supprimer le lien");
        }
        set(2, Items.item(Material.NAME_TAG, "<aqua><bold>Lien du webhook", linkLore), click -> {
            if (click.isRightClick() && configured) {
                saveUrl("");
                Text.send(viewer, "<prefix><gray>Lien du webhook supprimé.");
                refresh();
                return;
            }
            plugin.prompts().ask(viewer, "<white>Colle le <aqua>lien du webhook Discord</aqua> <gray>(https://discord.com/api/webhooks/...)",
                    input -> {
                        String url = input.trim();
                        if (!DiscordNotifier.WEBHOOK.matcher(url).matches()) {
                            Text.send(viewer, "<prefix><red>Ce n'est pas un lien de webhook Discord valide.");
                        } else {
                            saveUrl(url);
                            Text.send(viewer, "<prefix><green>Webhook enregistré.</green> <gray>Clique sur « Tester » pour vérifier.");
                        }
                        new DiscordMenu(plugin, viewer).open();
                    },
                    () -> new DiscordMenu(plugin, viewer).open());
        });

        // ── Activation globale ──
        set(4, Items.glow(Items.item(enabled && configured ? Material.LIME_CONCRETE : Material.RED_CONCRETE,
                        enabled && configured ? "<green><bold>● Notifications activées" : "<red><bold>● Notifications désactivées",
                        configured ? "" : "<red>Aucun lien de webhook configuré.",
                        "<gray>Active ou coupe toutes les notifications", "<gray>sans perdre tes réglages.", "",
                        "<yellow>▸ Clic pour " + (enabled ? "désactiver" : "activer"))),
                click -> {
                    plugin.getConfig().set("discord.enabled", !enabled);
                    plugin.saveConfig();
                    refresh();
                });

        // ── Test ──
        set(6, Items.item(Material.BELL, "<gold><bold>Envoyer un message de test",
                "<gray>Envoie un message sur le salon Discord", "<gray>pour vérifier que tout marche.", "",
                configured ? "<yellow>▸ Clic pour tester" : "<red>Configure d'abord le lien"), click -> {
            if (!configured) {
                playError();
                return;
            }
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
        DiscordEvent[] events = DiscordEvent.values();
        for (int i = 0; i < events.length && i < SLOTS.length; i++) {
            DiscordEvent e = events[i];
            boolean on = active.contains(e);
            var item = Items.item(on ? e.icon() : Material.GRAY_DYE, (on ? "<green><bold>" : "<red><bold><st>") + e.label(),
                    on ? "<green>✔ Envoyée sur Discord" : "<red>✖ Pas envoyée", "", "<yellow>▸ Clic pour " + (on ? "désactiver" : "activer"));
            set(SLOTS[i], on ? Items.glow(item) : item, click -> {
                discord.setOn(e, !on);
                refresh();
            });
        }

        set(45, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new CategoryMenu(plugin, viewer, CategoryMenu.Category.SETTINGS)));
        set(49, Items.item(Material.BOOK, "<yellow><bold>Notifications Discord",
                "<gray>Choisis ci-dessus ce qui est envoyé", "<gray>sur ton salon Discord.", "",
                "<dark_gray>Le lien du webhook est un secret :", "<dark_gray>ne le partage pas."));
    }

    private void saveUrl(String url) {
        plugin.getConfig().set("discord.webhook-url", url);
        plugin.saveConfig();
    }
}
