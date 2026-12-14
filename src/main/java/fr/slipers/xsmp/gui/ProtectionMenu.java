package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.Protection;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * Connexion & arrêt (menu vanilla) : invincibilité avant l'arrêt du serveur et à la connexion.
 */
public final class ProtectionMenu extends Screen {

    public ProtectionMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return "<gold><bold>Connexion & arrêt";
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.WORLD);
    }

    @Override
    protected void build() {
        Protection protection = plugin.protection();
        int shutdown = protection.shutdownSeconds();
        int join = protection.joinSeconds();
        text("<gray>Pour que personne ne meure à cause d'un lag ou d'un bug quand",
                "<gray>le serveur s'éteint ou quand on se connecte. Invincible =",
                "<white>Résistance V</white> <gray>(aucun dégât, sauf le vide et /kill).");

        // ── Arrêt du serveur ──
        configToggle(Icon.of(Material.TOTEM_OF_UNDYING), "<white>Invincible avant l'arrêt", "protection.shutdown.enabled", true, List.of(
                "<gray>Les <white>" + shutdown + " dernières secondes</white> avant que le", "<gray>serveur s'éteigne (redémarrage XSMP,",
                "<gray>/stop, /restart), tout le monde est", "<gray>invincible. Retiré à la connexion suivante."), null);
        configNumber(Icon.of(Material.CLOCK), "<white>Avant l'arrêt", List.of("<gray>Combien de secondes avant l'arrêt", "<gray>on devient invincible."),
                "protection.shutdown.seconds", shutdown, 1, 30, 1, " s", null);
        configToggle(Icon.of(Material.COMMAND_BLOCK), "<white>Retarder /stop", "protection.shutdown.delay-stop-command", true, List.of(
                "<gray>/stop et /restart (console, panel, jeu)", "<gray>attendent <white>" + shutdown + " s</white> avec tout le monde", "<gray>invincible, puis éteignent.",
                "<dark_gray>Retaper la commande éteint tout de suite.", "<dark_gray>Sans joueur connecté : arrêt immédiat."), null);

        // ── Connexion ──
        configToggle(Icon.of(Material.SHIELD), "<white>Invincible à la connexion", "protection.join.enabled", true, List.of(
                "<gray>À chaque connexion, <white>" + join + " s</white> d'invincibilité", "<gray>le temps que le monde charge."), null);
        configNumber(Icon.of(Material.CLOCK), "<white>À la connexion", List.of("<gray>Durée de l'invincibilité à chaque", "<gray>connexion."),
                "protection.join.seconds", join, 1, 30, 1, " s", null);
    }
}
