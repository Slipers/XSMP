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
 * Choix de la faction d'un joueur, à l'acceptation ou ensuite.
 */
public final class FactionPickMenu extends Menu {

    public enum Mode {
        /** Accepter la candidature dans la faction choisie. */
        ACCEPT,
        /** Changer la faction d'un joueur déjà accepté. */
        CHANGE
    }

    private final Application app;
    private final Mode mode;

    public FactionPickMenu(XSMPPlugin plugin, Player viewer, Application app, Mode mode) {
        super(plugin, viewer);
        this.app = app;
        this.mode = mode;
    }

    @Override
    protected int rows() {
        return 4;
    }

    @Override
    protected String title() {
        return "<" + ApplicationManager.GREEN + "><bold>" + (mode == Mode.ACCEPT ? "Accepter" : "Faction") + "</bold></" + ApplicationManager.GREEN + "> <dark_gray>• "
                + Text.escape(app.name());
    }

    @Override
    protected void build() {
        ApplicationManager apps = plugin.applications();
        set(4, Items.head(app.uuid(), app.name(), "<white><bold>Dans quelle faction ?",
                List.of("<gray>" + (mode == Mode.ACCEPT ? "Choisis la faction de " : "Nouvelle faction de ") + "<white>" + Text.escape(app.name()),
                        "<gray>(ou sans faction).")));

        List<Faction> factions = apps.factions();
        Faction current = apps.faction(app.faction());
        int slot = 10;
        for (Faction f : factions.subList(0, Math.min(14, factions.size()))) {
            if (slot == 17) {
                slot = 19;
            }
            List<String> lore = new ArrayList<>();
            lore.add("<gray>Membres : <white>" + apps.members(f).size());
            lore.add("<gray>Tag : " + (f.tagVisible() ? f.tag() : "<dark_gray>masqué (étiquette admin)"));
            lore.add("<gray>Apparition : " + (f.spawnLabel() == null ? "<dark_gray>spawn du monde" : "<white>" + f.spawnLabel()));
            lore.add("");
            lore.add(f == current ? "<white>▶ Faction actuelle" : "<yellow>▸ Clic pour choisir");
            var item = Items.item(f.banner(), "<" + f.color() + "><bold>" + Text.escape(f.name()), lore);
            set(slot++, f == current ? Items.glow(item) : item, click -> pick(f));
        }
        set(31, Items.item(Material.WHITE_BANNER, "<white><bold>Sans faction", "<gray>Le joueur n'appartient à aucune faction.", "", "<yellow>▸ Clic"),
                click -> pick(null));
        set(27, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new ApplicationMenu(plugin, viewer, app)));
    }

    private void pick(Faction f) {
        ApplicationManager apps = plugin.applications();
        if (mode == Mode.ACCEPT) {
            apps.accept(app, f, viewer.getName());
            playSuccess();
            Text.send(viewer, "<prefix><" + ApplicationManager.GREEN + ">✔</" + ApplicationManager.GREEN + "> <white>" + Text.escape(app.name())
                    + "</white> <gray>est accepté" + (f == null ? "." : " dans la faction " + f.tag() + "<gray>."));
            navigate(new ApplicationsMenu(plugin, viewer, ApplicationsMenu.Filter.PENDING, 0));
        } else {
            apps.setFaction(app, f);
            Text.send(viewer, "<prefix><gray>Faction de <white>" + Text.escape(app.name()) + "</white> : " + (f == null ? "<white>aucune" : f.tag()));
            navigate(new ApplicationMenu(plugin, viewer, app));
        }
    }
}
