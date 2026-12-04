package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.Protection;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Connexion & arrêt : invincibilité avant l'arrêt du serveur et à la connexion, résumé de survie à la connexion.
 */
public final class ProtectionMenu extends Menu {

    public ProtectionMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected int rows() {
        return 4;
    }

    @Override
    protected String title() {
        return "<dark_gray>Connexion & arrêt";
    }

    private void save(String key, Object value) {
        plugin.getConfig().set(key, value);
        plugin.saveConfig();
    }

    private void toggle(int slot, Material icon, String name, String key, boolean value, List<String> lore) {
        List<String> full = new ArrayList<>(lore);
        full.add("");
        full.add(value ? "<green><bold>✔ ACTIVÉ" : "<red><bold>✖ DÉSACTIVÉ");
        full.add("<yellow>▸ Clic pour " + (value ? "désactiver" : "activer"));
        ItemStack item = Items.item(value ? icon : Material.GRAY_DYE, (value ? "<green><bold>" : "<red><bold>") + name, full);
        set(slot, value ? Items.glow(item) : item, click -> {
            save(key, !value);
            refresh();
        });
    }

    /** Réglage en secondes : clic gauche +1, clic droit -1, Maj ±5. */
    private void seconds(int slot, String name, String key, int value, List<String> lore) {
        List<String> full = new ArrayList<>(lore);
        full.add("");
        full.add("<yellow>▸ Clic gauche : +1 <dark_gray>• <yellow>Clic droit : -1");
        full.add("<yellow>▸ Maj + clic : ±5 <dark_gray>(1 à 30 s)");
        set(slot, Items.item(Material.CLOCK, name, full), click -> {
            int step = click.isShiftClick() ? 5 : 1;
            int next = Math.max(1, Math.min(30, value + (click.isRightClick() ? -step : step)));
            if (next == value) {
                playError();
                return;
            }
            save(key, next);
            refresh();
        });
    }

    @Override
    protected void build() {
        Protection protection = plugin.protection();
        int shutdown = protection.shutdownSeconds();
        int join = protection.joinSeconds();

        set(4, Items.item(Material.BOOK, "<gold><bold>Connexion & arrêt",
                "<gray>Pour que personne ne meure à cause", "<gray>d'un lag ou d'un bug quand le serveur", "<gray>s'éteint ou quand on se connecte.",
                "", "<gray>Invincible = <white>Résistance V</white> (aucun dégât,", "<gray>sauf le vide et /kill)."));

        // ── Arrêt du serveur ──
        toggle(10, Material.TOTEM_OF_UNDYING, "Invincible avant l'arrêt", "protection.shutdown.enabled", protection.shutdownEnabled(),
                List.of("<gray>Les <white>" + shutdown + " dernières secondes</white> avant que le", "<gray>serveur s'éteigne (redémarrage XSMP,",
                        "<gray>/stop, /restart), tout le monde est", "<gray>invincible. Retiré à la connexion suivante."));
        seconds(11, "<yellow><bold>Avant l'arrêt : " + shutdown + " s", "protection.shutdown.seconds", shutdown,
                List.of("<gray>Combien de secondes avant l'arrêt", "<gray>on devient invincible."));
        toggle(12, Material.COMMAND_BLOCK, "Retarder /stop et /restart", "protection.shutdown.delay-stop-command", protection.delayStopCommand(),
                List.of("<gray>/stop et /restart (console, panel, jeu)", "<gray>attendent <white>" + shutdown + " s</white> avec tout le monde", "<gray>invincible, puis éteignent.",
                        "<dark_gray>Retaper la commande éteint tout de suite.", "<dark_gray>Sans joueur connecté : arrêt immédiat."));

        // ── Connexion ──
        toggle(14, Material.SHIELD, "Invincible à la connexion", "protection.join.enabled", protection.joinEnabled(),
                List.of("<gray>À chaque connexion, <white>" + join + " s</white> d'invincibilité", "<gray>le temps que le monde charge."));
        seconds(15, "<yellow><bold>À la connexion : " + join + " s", "protection.join.seconds", join,
                List.of("<gray>Durée de l'invincibilité à chaque", "<gray>connexion."));

        // ── Résumé de survie ──
        boolean stats = protection.joinStatsEnabled();
        toggle(20, Material.WRITABLE_BOOK, "Résumé de survie à la connexion", "join-stats.enabled", stats,
                List.of("<gray>Quand un joueur se connecte, le chat", "<gray>affiche sa survie : jour sur le SMP, temps",
                        "<gray>de jeu, morts, kills, blocs minés, diamants,", "<gray>distance parcourue.",
                        "<dark_gray>Ses coffres de mort : à lui seulement.", "<dark_gray>Première connexion : un simple bienvenue."));
        boolean everyone = protection.joinStatsPublic();
        set(21, Items.item(everyone ? Material.PLAYER_HEAD : Material.ENDER_EYE, "<aqua><bold>Visible par : " + (everyone ? "tout le monde" : "le joueur seulement"),
                "<gray>Qui voit le résumé dans le chat :", "",
                (everyone ? "<white>▶ " : "<dark_gray>  ") + "Tout le monde" + (everyone ? " <white>◀" : ""),
                (everyone ? "<dark_gray>  " : "<white>▶ ") + "Le joueur seulement" + (everyone ? "" : " <white>◀"),
                "", "<dark_gray>Un joueur en vanish ne le montre jamais", "<dark_gray>aux autres.", "", "<yellow>▸ Clic pour changer"), click -> {
            save("join-stats.public", !everyone);
            refresh();
        });
        set(23, Items.item(Material.SPYGLASS, "<gold><bold>Aperçu", "<gray>T'envoie ton propre résumé", "<gray>dans le chat (à toi seulement).", "", "<yellow>▸ Clic"),
                click -> {
                    closeLater();
                    for (String line : Protection.lines(Text.escape(viewer.getName()), protection.survival(viewer))) {
                        Text.send(viewer, line);
                    }
                });

        set(27, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new CategoryMenu(plugin, viewer, CategoryMenu.Category.WORLD)));
        set(31, Items.item(Material.BARRIER, "<red>Fermer"), click -> closeLater());
    }
}
