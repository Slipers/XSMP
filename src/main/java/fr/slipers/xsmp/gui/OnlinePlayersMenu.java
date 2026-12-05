package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.data.Whitelist;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Joueurs connectés (menu vanilla) : clic pour les ajouter à la whitelist des horaires ou les en retirer. */
public final class OnlinePlayersMenu extends Screen {

    public OnlinePlayersMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return "<green><bold>Joueurs connectés";
    }

    @Override
    protected Screen back() {
        return new WhitelistMenu(plugin, viewer, 0);
    }

    @Override
    protected void build() {
        Whitelist whitelist = plugin.data().whitelist();
        List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
        players.sort(Comparator.comparing(p -> p.getName().toLowerCase(Locale.ROOT)));
        text("<gray>Clique sur un joueur pour l'ajouter à la whitelist", "<gray>des horaires (ou l'en retirer). <green>✔</green> = déjà dedans.");
        for (Player p : players) {
            boolean listed = whitelist.contains(p.getUniqueId(), p.getName());
            List<String> tip = new ArrayList<>();
            tip.add(listed ? "<green>✔ Dans la whitelist" : "<gray>✘ Pas dans la whitelist");
            if (p.isOp()) {
                tip.add("<aqua>Opérateur");
            }
            tip.add("");
            tip.add(listed ? "<red>▸ Clic : retirer" : "<green>▸ Clic : ajouter");
            button(Icon.head(p.getUniqueId()), (listed ? "<green>" : "<white>") + p.getName() + (listed ? " ✔" : ""), tip, () -> {
                if (whitelist.contains(p.getUniqueId(), p.getName())) {
                    whitelist.remove(p.getName());
                    flash("<gray>" + p.getName() + " a été retiré de la whitelist.");
                } else {
                    whitelist.add(p.getName(), p.getUniqueId(), viewer.getName());
                    flash("<green>✔ " + p.getName() + " ajouté à la whitelist.");
                }
                plugin.data().save();
                refresh();
            });
        }
        button(Icon.of(Material.LIME_DYE), "<green>Ajouter tout le monde", List.of("<gray>Ajoute d'un coup tous les joueurs en ligne."), () -> {
            int added = 0;
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (whitelist.add(p.getName(), p.getUniqueId(), viewer.getName())) {
                    added++;
                }
            }
            plugin.data().save();
            done(added + " joueur(s) ajouté(s) à la whitelist.");
        });
    }
}
