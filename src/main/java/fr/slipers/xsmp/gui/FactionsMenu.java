package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Application;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.apply.Faction;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** Liste des factions (menu vanilla) : on en crée, on les ouvre pour les régler. */
public final class FactionsMenu extends Screen {

    private static final int MAX = 21;
    private static final String GREEN = "<" + ApplicationManager.GREEN + ">";

    public FactionsMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return GREEN + "<bold>⚑ Factions</bold> <dark_gray>(" + plugin.applications().factions().size() + ")";
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.APPLICATIONS);
    }

    @Override
    protected void build() {
        ApplicationManager apps = plugin.applications();
        text("<gray>Tu choisis la faction d'un joueur quand tu acceptes sa candidature.",
                "<gray>Par faction : tag coloré après le pseudo (ou étiquette admin seule),",
                "<gray>point d'apparition et chat de faction (message commençant par <white>" + Text.escape(apps.factionChatPrefix()) + "</white>).");
        List<Faction> factions = apps.factions();
        for (Faction f : factions) {
            List<Application> members = apps.members(f);
            List<String> tip = new ArrayList<>();
            tip.add("<gray>Membres : <white>" + members.size());
            for (Application m : members.subList(0, Math.min(5, members.size()))) {
                tip.add("<dark_gray>  • <white>" + Text.escape(m.name()));
            }
            if (members.size() > 5) {
                tip.add("<dark_gray>  ... et " + (members.size() - 5) + " autre(s)");
            }
            tip.add("");
            tip.add("<gray>Tag : " + (f.tagVisible() ? f.tag() : "<dark_gray>étiquette admin seule"));
            tip.add("<gray>Chat de faction : " + (f.chat() ? "<green>activé" : "<red>désactivé"));
            tip.add("<gray>Apparition : " + (f.spawnLabel() == null ? "<dark_gray>spawn du monde" : "<white>" + f.spawnLabel()));
            tip.add("");
            tip.add("<yellow>▸ Clic pour régler");
            button(Icon.of(f.banner()), "<" + f.color() + ">" + Text.escape(f.name()) + " <dark_gray>" + members.size(), tip,
                    () -> new FactionMenu(plugin, viewer, f).open());
        }
        if (factions.size() < MAX) {
            button(Icon.of(Material.LIME_DYE), "<green>＋ Créer une faction", () -> askText("Nouvelle faction",
                    List.of("<gray>Nom de la nouvelle faction :"), "", 24, 1, input -> {
                        String name = input.strip();
                        if (name.isEmpty()) {
                            return "Le nom ne peut pas être vide.";
                        }
                        Faction f = apps.createFaction(name);
                        new FactionMenu(plugin, viewer, f).done("Faction " + f.tag() + " <green>créée.");
                        return null;
                    }));
        }
    }
}
