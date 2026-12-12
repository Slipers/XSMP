package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.inventory.InventoryBackups.Kind;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** /inv sans nom : choisir le joueur dont on veut voir l'inventaire. */
public final class InventoriesMenu extends Screen {

    private final Screen back;

    public InventoriesMenu(XSMPPlugin plugin, Player viewer, Screen back) {
        super(plugin, viewer);
        this.back = back;
    }

    @Override
    protected String title() {
        return "<gold><bold>Inventaires des joueurs";
    }

    @Override
    protected Screen back() {
        return back;
    }

    @Override
    protected void build() {
        List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
        players.remove(viewer);
        players.sort(Comparator.comparing(p -> p.getName().toLowerCase(Locale.ROOT)));
        if (players.isEmpty()) {
            text("<gray>Personne d'autre n'est connecté.");
            return;
        }
        text("<gray>Voir, modifier, copier ou vider l'inventaire", "<gray>complet d'un joueur connecté.");
        for (Player p : players) {
            button(Icon.head(p.getUniqueId()), "<white>" + p.getName(), List.of("<yellow>▸ Clic pour ouvrir"), () -> {
                if (!p.isOnline()) {
                    flash("<red>" + p.getName() + " vient de se déconnecter.");
                    refresh();
                    return;
                }
                detach();
                plugin.inventories().open(viewer, p, Kind.INVENTORY);
            });
        }
    }
}
