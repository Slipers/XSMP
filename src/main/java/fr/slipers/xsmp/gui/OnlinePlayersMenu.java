package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.data.Whitelist;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Joueurs connectés : clic pour ajouter / retirer de la whitelist.
 */
public final class OnlinePlayersMenu extends Menu {

    public OnlinePlayersMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected String title() {
        return "<dark_gray>Joueurs connectés";
    }

    @Override
    protected void build() {
        Whitelist whitelist = plugin.data().whitelist();
        List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
        players.sort(Comparator.comparing(p -> p.getName().toLowerCase()));

        for (int slot = 0; slot < 45; slot++) {
            clear(slot);
        }
        for (int i = 0; i < players.size() && i < 45; i++) {
            Player p = players.get(i);
            boolean listed = whitelist.contains(p.getUniqueId(), p.getName());
            List<String> lore = new ArrayList<>();
            lore.add(listed ? "<green>✔ Dans la whitelist" : "<gray>✘ Pas dans la whitelist");
            if (p.isOp()) {
                lore.add("<aqua>Opérateur");
            }
            lore.add("");
            lore.add(listed ? "<red>▸ Clic : retirer" : "<green>▸ Clic : ajouter");
            var head = Items.head(p.getUniqueId(), p.getName(), (listed ? "<green><bold>" : "<white><bold>") + p.getName(), lore);
            set(i, listed ? Items.glow(head) : head, click -> {
                if (whitelist.contains(p.getUniqueId(), p.getName())) {
                    whitelist.remove(p.getName());
                    Text.send(viewer, "<prefix><gray><white>" + p.getName() + "</white> a été retiré de la whitelist.");
                } else {
                    whitelist.add(p.getName(), p.getUniqueId(), viewer.getName());
                    Text.send(viewer, "<prefix><green><white>" + p.getName() + "</white> ajouté à la whitelist.");
                }
                plugin.data().save();
                refresh();
            });
        }
        if (players.isEmpty()) {
            set(22, Items.item(Material.STRUCTURE_VOID, "<gray>Personne n'est connecté"));
        }

        set(45, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new WhitelistMenu(plugin, viewer, 0)));
        set(49, Items.item(Material.LIME_DYE, "<green><bold>Ajouter tous les joueurs connectés",
                "<gray>Ajoute d'un coup tous les joueurs en ligne.", "", "<yellow>▸ Clic pour tout ajouter"), click -> {
            int added = 0;
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (whitelist.add(p.getName(), p.getUniqueId(), viewer.getName())) {
                    added++;
                }
            }
            plugin.data().save();
            Text.send(viewer, "<prefix><green>" + added + " joueur(s) ajouté(s) à la whitelist.");
            refresh();
        });
        set(53, Items.item(Material.SUNFLOWER, "<yellow>Actualiser"), click -> refresh());
    }
}
