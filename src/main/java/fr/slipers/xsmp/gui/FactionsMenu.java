package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Application;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.apply.Faction;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * Liste des factions : on en crée, on les ouvre pour les régler.
 */
public final class FactionsMenu extends Menu {

    private static final int MAX = 21;

    public FactionsMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected int rows() {
        return 5;
    }

    @Override
    protected String title() {
        return "<" + ApplicationManager.GREEN + "><bold>Factions</bold></" + ApplicationManager.GREEN + "> <dark_gray>(" + plugin.applications().factions().size() + ")";
    }

    @Override
    protected Menu copy() {
        return new FactionsMenu(plugin, viewer);
    }

    @Override
    protected void build() {
        ApplicationManager apps = plugin.applications();
        String chatPrefix = apps.factionChatPrefix();
        set(4, Items.glow(Items.item(Material.WHITE_BANNER, "<gradient:#ffb347:#ff5e62><bold>⚑ Factions</bold></gradient>",
                "<gray>Tu choisis la faction d'un joueur quand", "<gray>tu acceptes sa candidature.", "",
                "<gray>Par faction : tag coloré après le pseudo", "<gray>(ou étiquette visible des admins seulement),",
                "<gray>point d'apparition et chat de faction", "<gray>(message commençant par <white>" + Text.escape(chatPrefix) + "</white>).")));

        List<Faction> factions = apps.factions();
        int[] slots = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};
        for (int i = 0; i < Math.min(MAX, factions.size()); i++) {
            Faction f = factions.get(i);
            List<Application> members = apps.members(f);
            List<String> lore = new ArrayList<>();
            lore.add("<gray>Membres : <white>" + members.size());
            for (Application m : members.subList(0, Math.min(5, members.size()))) {
                lore.add("<dark_gray>  • <white>" + Text.escape(m.name()));
            }
            if (members.size() > 5) {
                lore.add("<dark_gray>  ... et " + (members.size() - 5) + " autre(s)");
            }
            lore.add("");
            lore.add("<gray>Tag : " + (f.tagVisible() ? f.tag() : "<dark_gray>étiquette admin seule"));
            lore.add("<gray>Chat de faction : " + (f.chat() ? "<green>activé" : "<red>désactivé"));
            lore.add("<gray>Apparition : " + (f.spawnLabel() == null ? "<dark_gray>spawn du monde" : "<white>" + f.spawnLabel()));
            lore.add("");
            lore.add("<yellow>▸ Clic pour régler");
            set(slots[i], Items.amount(Items.item(f.banner(), "<" + f.color() + "><bold>" + Text.escape(f.name()), lore), Math.max(1, members.size())),
                    click -> navigate(new FactionMenu(plugin, viewer, f)));
        }

        set(36, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new CategoryMenu(plugin, viewer, CategoryMenu.Category.APPLICATIONS)));
        if (factions.size() < MAX) {
            set(40, Items.item(Material.LIME_DYE, "<green><bold>+ Créer une faction", "<gray>Tu écris son nom dans le chat.", "", "<yellow>▸ Clic"),
                    click -> plugin.prompts().ask(viewer, "<white>Nom de la nouvelle faction ? <gray>(24 caractères max)", input -> {
                        String name = input.trim();
                        if (name.isEmpty() || name.length() > 24) {
                            Text.send(viewer, "<prefix><red>Nom invalide (1 à 24 caractères).");
                            copy().open();
                            return;
                        }
                        Faction f = apps.createFaction(name);
                        Text.send(viewer, "<prefix><green>Faction " + f.tag() + " <green>créée.");
                        new FactionMenu(plugin, viewer, f).open();
                    }, () -> copy().open()));
        } else {
            set(40, Items.item(Material.GRAY_DYE, "<gray>Nombre maximum de factions atteint"));
        }
        set(44, Items.item(Material.BARRIER, "<red>Fermer"), click -> closeLater());
    }
}
