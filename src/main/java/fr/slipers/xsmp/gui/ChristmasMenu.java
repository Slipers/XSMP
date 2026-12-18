package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.Christmas;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * Réglages du thème de Noël (menu vanilla) : interrupteurs et boutons de test.
 */
public final class ChristmasMenu extends Screen {

    public ChristmasMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return "<red><bold>★ Thème de Noël ★";
    }

    @Override
    protected Screen back() {
        return new SettingsMenu(plugin, viewer);
    }

    @Override
    protected void build() {
        Christmas christmas = plugin.christmas();
        text("<gray>Du <white>" + day(christmas.from()) + "</white> au <white>" + day(christmas.until())
                        + "</white> <dark_gray>(christmas.from / until dans config.yml)",
                christmas.active() ? "<green>● En place en ce moment</green> <gray>· " + christmas.countdown() : "<dark_gray>○ Pas en place en ce moment");

        configToggle(Icon.of(Material.SPRUCE_SAPLING), "<white>Thème de Noël", "christmas.enabled", true, List.of(
                "<gray>Préfixe et nom du serveur aux couleurs", "<gray>de Noël, MOTD, logo et tab list avec", "<gray>compte à rebours."),
                christmas::applyTheme);
        configToggle(Icon.of(Material.SNOWBALL), "<white>Neige", "christmas.snow", true, List.of(
                "<gray>Flocons autour des joueurs dehors,", "<gray>dans le monde normal. Chacun peut", "<gray>les couper dans /parametres."), null);
        configToggle(Icon.of(Material.CHEST), "<white>Cadeau du jour", "christmas.gifts", true, List.of(
                "<gray>À la première connexion de chaque jour :", "<gray>biscuits, tartes, bougies, fusées...",
                "<gray>Deux fois plus le 25 décembre."), null);
        configToggle(Icon.of(Material.FIREWORK_ROCKET), "<white>Nouvel An", "christmas.new-year", true, List.of(
                "<gray>Compte à rebours à 23:59:50 le 31,", "<gray>puis « Bonne année » et feu d'artifice", "<gray>(sans dégâts) autour des joueurs."), null);

        button(Icon.of(Material.CAKE), "<gold>Tester : un cadeau", List.of("<gray>Te donne un cadeau tout de suite", "<gray>(ne compte pas comme celui du jour)."), () -> {
            christmas.give(viewer, plugin.access().now().toLocalDate());
            close();
        });
        button(Icon.of(Material.FIREWORK_STAR), "<gold>Tester : feu d'artifice", List.of("<gray>Le feu d'artifice du Nouvel An,", "<gray>autour de toi seulement."), () -> {
            christmas.fireworks(viewer, 4);
            close();
        });
        button(Icon.of(Material.BELL), "<gold>Tester : la musique", List.of("<gray>« Vive le vent » sur des cloches."), () -> {
            christmas.jingle(viewer);
            refresh();
        });
        button(Icon.of(Material.SNOW_BLOCK), "<aqua>❄ Vacances : serveur ouvert ▸", List.of("<gray>Ouvert sans interruption jusqu'à une", "<gray>date, puis le planning reprend.",
                "<dark_gray>Dans Horaires d'ouverture."), () -> new ScheduleMenu(plugin, viewer).open());
    }

    private static String day(java.time.MonthDay md) {
        return md.getDayOfMonth() + (md.getDayOfMonth() == 1 ? "er" : "") + " " + Text.escape(md.getMonth().getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.FRANCE));
    }
}
