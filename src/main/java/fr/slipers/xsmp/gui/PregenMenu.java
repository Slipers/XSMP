package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.Pregenerator;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * Pré-génération des chunks (menu vanilla) : lancer un rayon, suivre l'avancement, pause, reprise, arrêt.
 */
public final class PregenMenu extends Screen {

    public PregenMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return "<#ff7a59><bold>Pré-génération des chunks";
    }

    @Override
    protected Screen back() {
        return new PerformanceMenu(plugin, viewer);
    }

    @Override
    protected void build() {
        Pregenerator pregen = plugin.pregen();
        text("<gray>Crée à l'avance le terrain autour du spawn : les joueurs",
                "<gray>n'attendent plus la génération (et ne font plus laguer)",
                "<gray>quand ils explorent. Marche aussi avec des joueurs connectés :",
                "<gray>le rythme ralentit tout seul si le serveur rame.");
        text(pregen.statusLines());

        if (!pregen.running()) {
            World world = viewer.getWorld();
            button(Icon.of(Material.GRASS_BLOCK), "<green>Lancer dans ce monde", List.of(
                    "<gray>Monde : <white>" + world.getName(), "<gray>Carré autour du spawn (ou de la bordure",
                    "<gray>du monde s'il y en a une).", "", "<yellow>▸ Clic : choisir le rayon"),
                    () -> askNumber("Rayon de la pré-génération", List.of("<gray>Jusqu'à combien de blocs du spawn ?",
                                    "<dark_gray>3 000 blocs ≈ 560 000 chunks : compte plusieurs Go de disque."),
                            500, Pregenerator.MAX_RADIUS, 500, 3000, " blocs", radius -> {
                                String error = pregen.begin(world, radius);
                                if (error != null) {
                                    new PregenMenu(plugin, viewer).fail(error);
                                } else {
                                    new PregenMenu(plugin, viewer).done("Pré-génération lancée : suis-la dans la barre en haut de l'écran.");
                                }
                            }));
            return;
        }
        if (pregen.paused()) {
            button(Icon.of(Material.LIME_DYE), "<green>Reprendre", List.of("<gray>Continue là où elle s'était arrêtée."), () -> {
                pregen.resume();
                refresh();
            });
        } else {
            button(Icon.of(Material.YELLOW_DYE), "<gold>Mettre en pause", List.of("<gray>La progression est gardée,", "<gray>même après un redémarrage."), () -> {
                pregen.pause();
                refresh();
            });
        }
        List<String> stopTip = new ArrayList<>(List.of("<gray>Abandonne la pré-génération.", "<dark_gray>Les chunks déjà créés restent."));
        button(Icon.of(Material.BARRIER), "<red>Arrêter", stopTip, () -> confirm("Arrêter la pré-génération ?",
                List.of("<gray>Les chunks déjà créés restent, la suite est abandonnée."), "<red>Arrêter", () -> {
                    pregen.cancel();
                    new PregenMenu(plugin, viewer).done("Pré-génération arrêtée.");
                }));
        button(Icon.of(Material.PAINTING), "<white>Barre en haut de l'écran", List.of("<gray>Cache ou réaffiche la barre", "<gray>d'avancement (pour toi seulement)."), () -> {
            boolean visible = pregen.toggleBar(viewer);
            done(visible ? "Barre affichée." : "Barre cachée.");
        });
        button(Icon.of(Material.CLOCK), "<gray>Actualiser", List.of("<gray>Met à jour les chiffres."), this::refresh);
    }
}
