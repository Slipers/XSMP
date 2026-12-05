package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.map.ExploredMap;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.regex.Pattern;

/** Carte web personnelle (menu admin) : activation, port, adresse donnée aux joueurs. */
public final class MapMenu extends Screen {

    private static final Pattern URL = Pattern.compile("^https?://[A-Za-z0-9.\\-\\[\\]:]+(:\\d{1,5})?/?$");

    public MapMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return "<gradient:#7fe7ff:#7bed9f><bold>Carte web</bold></gradient>";
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.SETTINGS);
    }

    @Override
    protected void build() {
        ExploredMap map = plugin.map();
        boolean on = map.enabled();
        text(!on ? "<red>● Désactivée"
                : map.running() ? "<green>● En ligne <dark_gray>• <gray>port " + map.port() + " <dark_gray>• <gray>" + map.links() + " lien(s)"
                : "<gold>● Erreur : " + Text.escape(String.valueOf(map.error())));
        configToggle(Icon.of(Material.FILLED_MAP), "<white>Carte web", "map.enabled", false, List.of(
                "<gray>Chaque joueur a sa carte (/carte) avec", "<gray>seulement les chunks qu'il a chargés.",
                "<gray>Jamais la carte du serveur entier."), map::start);
        configNumber(Icon.of(Material.TRIPWIRE_HOOK), "<white>Port", List.of("<gray>Port du petit site de la carte.",
                "<gray>Sur un panel : ajoute un port au", "<gray>serveur et mets le même ici."), "map.port", 8100, 1024, 65535, 1, "", map::start);
        configTextUrl(map);
        configNumber(Icon.of(Material.CLOCK), "<white>Vitesse de dessin", List.of("<gray>Chunks dessinés par tick au maximum.",
                "<gray>Plus = carte à jour plus vite, un peu", "<gray>plus de travail pour le serveur."), "map.chunks-per-tick", 6, 1, 32, 1, " / tick", null);
        if (on) {
            button(Icon.of(Material.COMPASS), "<#7fe7ff>Ma carte", List.of("<gray>Le lien de ta carte dans le chat.",
                    "", "<gray>Chunks dessinés : <white>" + map.renderedChunks(), "<gray>En attente : <white>" + map.queueSize()), () -> {
                close();
                map.sendLink(viewer, false);
            });
        }
        button(Icon.gui("icon/info"), "<gray>Comment ça marche", List.of(
                "<gray>Le terrain est dessiné quand un joueur", "<gray>charge un chunk (1 pixel = 1 bloc).",
                "<gray>Chacun ne voit que ce qu'il a exploré,", "<gray>et seulement sa propre position.",
                "", "<gray>Les liens sont privés : <white>/carte nouveau", "<gray>en crée un autre si un lien a fuité."), this::refresh);
    }

    private void configTextUrl(ExploredMap map) {
        String current = plugin.getConfig().getString("map.url", "");
        button(Icon.of(Material.NAME_TAG), "<white>Adresse publique", List.of(
                "<gray>Adresse donnée aux joueurs, avec le port.", "<gray>Ex. : <white>http://mon-serveur.fr:8100",
                "", "<gray>Actuelle : <white>" + Text.escape(map.publicUrl()) + (map.urlConfigured() ? "" : " <gold>(devinée)"),
                "<yellow>▸ Clic pour modifier <dark_gray>(vide = devinée)"),
                () -> askText("Adresse publique", List.of("<gray>Adresse de la carte vue par les joueurs,", "<gray>ex. : http://mon-serveur.fr:8100",
                        "<dark_gray>Laisse vide pour la deviner."), current == null ? "" : current, 120, 1, input -> {
                    String value = input.strip();
                    if (!value.isEmpty() && !URL.matcher(value).matches()) {
                        return "Adresse invalide : http://adresse:port";
                    }
                    saveConfig("map.url", value);
                    return null;
                }));
    }
}
