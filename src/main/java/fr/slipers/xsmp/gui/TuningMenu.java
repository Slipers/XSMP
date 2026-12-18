package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.ServerTuning;
import fr.slipers.xsmp.feature.ServerTuning.State;
import fr.slipers.xsmp.feature.ServerTuning.Tweak;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Réglages optimisés du serveur (menu vanilla) : chaque option de server.properties, spigot.yml ou paper qui
 * allège le serveur, avec sa valeur actuelle. Un clic l'applique ou la retire ; effet au prochain redémarrage.
 */
public final class TuningMenu extends Screen {

    public TuningMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return "<#ff7a59><bold>Réglages optimisés";
    }

    @Override
    protected Screen back() {
        return new PerformanceMenu(plugin, viewer);
    }

    @Override
    protected void build() {
        ServerTuning tuning = plugin.tuning();
        int total = ServerTuning.TWEAKS.size();
        int on = tuning.appliedCount();
        text("<gray>Des options du serveur qui l'allègent beaucoup, surtout avec",
                "<gray>beaucoup de mobs. En place : <white>" + on + " / " + total + "</white>. Un clic applique ou retire.",
                "<dark_gray>Écrites dans les fichiers du serveur, elles prennent effet au",
                "<dark_gray>prochain redémarrage (la simulation, tout de suite).");
        if (tuning.anyPending()) {
            text("<gold>⏳ Des changements attendent un redémarrage.");
        }

        var pregen = plugin.pregen();
        List<String> pregenTip = new ArrayList<>(List.of("<gray>Crée le terrain à l'avance autour du", "<gray>spawn, même avec des joueurs connectés.", ""));
        pregenTip.addAll(pregen.statusLines());
        pregenTip.add("");
        pregenTip.add("<yellow>▸ Clic pour ouvrir");
        button(Icon.of(Material.GRASS_BLOCK), pregen.running() ? (pregen.paused() ? "<gold>Pré-génération ⏸ " : "<green>Pré-génération ") + pregen.percent() + " % ▸"
                : "<#ff7a59>Pré-génération des chunks ▸", pregenTip, () -> new PregenMenu(plugin, viewer).open());

        for (Tweak t : ServerTuning.TWEAKS) {
            State state = tuning.state(t);
            Map<String, Object> current = tuning.current(t);
            List<String> tip = new ArrayList<>(t.why());
            tip.add("");
            for (Map.Entry<String, Object> e : t.values().entrySet()) {
                String key = e.getKey().substring(e.getKey().lastIndexOf('.') + 1);
                tip.add("<dark_gray>" + Text.escape(key) + " : <white>" + Text.escape(ServerTuning.show(current.get(e.getKey())))
                        + " <dark_gray>→ conseillé " + Text.escape(ServerTuning.show(e.getValue())));
            }
            tip.add("<dark_gray>Fichier : " + ServerTuning.shortFile(t.source()));
            tip.add(t.gameplay() ? "<gold>Change un peu le jeu" : "<green>Sans effet sur le jeu");
            if (tuning.pendingRestart(t)) {
                tip.add("<gold>⏳ Au prochain redémarrage");
            }
            tip.add("");
            String name;
            Runnable action;
            switch (state) {
                case APPLIED -> {
                    name = "<green>✔ " + t.label();
                    tip.add("<yellow>▸ Clic pour revenir à l'ancienne valeur");
                    action = () -> {
                        String error = tuning.revert(t);
                        if (error != null) {
                            fail(error);
                        } else {
                            done("Retiré : " + Text.escape(t.label()) + (t.source() == ServerTuning.Source.PROPERTIES ? "." : " (au prochain redémarrage)."));
                        }
                    };
                }
                case ALREADY -> {
                    name = "<green>✔ " + t.label();
                    tip.add("<dark_gray>Déjà réglé ainsi sur ton serveur.");
                    action = this::refresh;
                }
                case MISSING -> {
                    name = "<dark_gray>✖ " + t.label();
                    tip.add("<dark_gray>Option introuvable dans " + ServerTuning.shortFile(t.source()));
                    action = this::refresh;
                }
                default -> {
                    name = "<white>" + t.label();
                    tip.add("<yellow>▸ Clic pour appliquer");
                    action = () -> {
                        String error = tuning.apply(t);
                        if (error != null) {
                            fail(error);
                        } else {
                            done("Appliqué : " + Text.escape(t.label()) + (t.source() == ServerTuning.Source.PROPERTIES ? "." : " (au prochain redémarrage)."));
                        }
                    };
                }
            }
            button(Icon.of(t.icon()), name, tip, action);
        }

        if (on < total) {
            button(Icon.of(Material.NETHER_STAR), "<#ff7a59>Tout appliquer", List.of(
                    "<gray>Applique les " + (total - on) + " réglages qui manquent.", "<dark_gray>Tu pourras revenir en arrière un par un."), () -> {
                List<String> errors = tuning.applyAll();
                if (errors.isEmpty()) {
                    done("Réglages optimisés appliqués. Ils prennent effet au prochain redémarrage.");
                } else {
                    fail(String.join(" ; ", errors));
                }
            });
        }
        if (tuning.anyPending()) {
            button(Icon.of(Material.CLOCK), "<gold>Redémarrer dans 5 min", List.of(
                    "<gray>Prévient les joueurs, sauvegarde, puis", "<gray>redémarre pour appliquer les réglages."),
                    () -> confirm("Redémarrer dans 5 minutes ?", List.of("<gray>Les joueurs sont prévenus avant."), "<gold>Redémarrer", () -> {
                        plugin.restart().schedule(300, viewer);
                        new TuningMenu(plugin, viewer).done("Redémarrage prévu dans 5 minutes.");
                    }));
        }
    }
}
