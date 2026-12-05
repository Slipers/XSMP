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
        boolean github = map.onGitHub();
        if (!on) {
            text("<red>● Désactivée");
        } else if (github) {
            long last = map.githubLastSync();
            text(map.running() ? "<green>● Sur GitHub <dark_gray>• <gray>" + Text.escape(map.githubRepository()) + " <dark_gray>• <gray>" + map.links() + " lien(s)"
                            : "<gold>● " + Text.escape(String.valueOf(map.error())),
                    "<gray>Dernier envoi : <white>" + (last == 0 ? "pas encore" : ClaimMenu.ago(last) + "</white> <gray>(" + map.githubLastUploads() + " fichier(s))")
                            + (map.githubBacklog() > 0 ? " <dark_gray>• <gold>" + map.githubBacklog() + " en attente" : "")
                            + (map.githubSyncing() ? " <dark_gray>• <aqua>envoi en cours" : ""));
        } else {
            text(map.running() ? "<green>● En ligne <dark_gray>• <gray>port " + map.port() + " <dark_gray>• <gray>" + map.links() + " lien(s)"
                    : "<gold>● Erreur : " + Text.escape(String.valueOf(map.error())));
        }
        configToggle(Icon.of(Material.FILLED_MAP), "<white>Carte web", "map.enabled", false, List.of(
                "<gray>Chaque joueur a sa carte (/carte) avec", "<gray>seulement les chunks qu'il a chargés.",
                "<gray>Jamais la carte du serveur entier."), map::start);
        button(Icon.of(github ? Material.ENDER_CHEST : Material.REPEATER), "<white>Hébergement : " + (github ? "<#7fe7ff>GitHub" : "<gold>Serveur"), List.of(
                (github ? "<white>▶ " : "<dark_gray>  ") + "GitHub <gray>: chiffrée sur un dépôt public,", "<gray>    rien à ouvrir sur le panel (recommandé)",
                (github ? "<dark_gray>  " : "<white>▶ ") + "Serveur <gray>: petit site du plugin, en direct,", "<gray>    il faut un port ouvert sur le panel",
                "", "<yellow>▸ Clic pour changer"), () -> {
            saveConfig("map.hosting", github ? "SERVEUR" : "GITHUB");
            map.start();
            refresh();
        });
        if (github) {
            button(Icon.of(Material.NAME_TAG), "<white>Jeton GitHub : " + (map.githubConfigured() ? "<green>réglé" : "<red>manquant"), List.of(
                    "<gray>Dans config.yml : <white>map.github.token", "<gray>Jeton « Fine-grained » limité au dépôt",
                    "<white>" + Text.escape(map.githubRepository()) + "<gray>, permission", "<gray>« Contents : Read and write ».",
                    "", "<dark_gray>Il ne s'affiche jamais en jeu."), this::refresh);
            configNumber(Icon.of(Material.CLOCK), "<white>Envoi toutes les", List.of("<gray>Minutes entre deux envois.",
                    "<gray>GitHub garde de toute façon les", "<gray>fichiers 5 min en cache."), "map.github.interval", 5, 1, 60, 1, " min", null);
            if (on && map.running()) {
                button(Icon.of(Material.FIREWORK_ROCKET), "<#7fe7ff>Envoyer maintenant", List.of("<gray>Dans la minute, sans attendre", "<gray>le prochain envoi."), () -> {
                    map.githubSyncSoon();
                    done("Envoi demandé : les cartes partent dans la minute.");
                });
            }
        } else {
            configNumber(Icon.of(Material.TRIPWIRE_HOOK), "<white>Port", List.of("<gray>Port du petit site de la carte.",
                    "<gray>Sur un panel : ajoute un port au", "<gray>serveur et mets le même ici."), "map.port", 8100, 1024, 65535, 1, "", map::start);
            configTextUrl(map);
        }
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
                "", "<gray>Sur GitHub, chaque carte est chiffrée :", "<gray>la clé est dans le lien du joueur, jamais",
                "<gray>sur GitHub. Position mise à jour à chaque envoi.",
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
