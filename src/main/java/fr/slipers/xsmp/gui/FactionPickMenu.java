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

/** Choix de la faction d'un joueur (menu vanilla), à l'acceptation ou ensuite. */
public final class FactionPickMenu extends Screen {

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
    protected String title() {
        return "<" + ApplicationManager.GREEN + "><bold>" + (mode == Mode.ACCEPT ? "Accepter" : "Faction") + "</bold> <dark_gray>• <white>" + Text.escape(app.name());
    }

    @Override
    protected Screen back() {
        return new ApplicationMenu(plugin, viewer, app);
    }

    @Override
    protected void build() {
        ApplicationManager apps = plugin.applications();
        text("<white>Dans quelle faction ? <gray>" + (mode == Mode.ACCEPT ? "Choisis la faction de " : "Nouvelle faction de ")
                + "<white>" + Text.escape(app.name()) + "</white> <gray>(ou sans faction).");
        Faction current = apps.faction(app.faction());
        for (Faction f : apps.factions()) {
            List<String> tip = new ArrayList<>();
            tip.add("<gray>Membres : <white>" + apps.members(f).size());
            tip.add("<gray>Tag : " + (f.tagVisible() ? f.tag() : "<dark_gray>masqué (étiquette admin)"));
            tip.add("<gray>Apparition : " + (f.spawnLabel() == null ? "<dark_gray>spawn du monde" : "<white>" + f.spawnLabel()));
            button(Icon.of(f.banner()), "<" + f.color() + ">" + Text.escape(f.name()) + (f == current ? " <white>◀" : ""), tip, () -> pick(f));
        }
        button(Icon.of(Material.WHITE_BANNER), "<white>Sans faction", List.of("<gray>Le joueur n'appartient à aucune faction."), () -> pick(null));
    }

    private void pick(Faction f) {
        ApplicationManager apps = plugin.applications();
        if (mode == Mode.ACCEPT) {
            apps.accept(app, f, viewer.getName());
            new ApplicationsMenu(plugin, viewer, ApplicationsMenu.Filter.PENDING, 0).done("<white>" + Text.escape(app.name()) + "</white> est accepté"
                    + (f == null ? "." : " dans la faction " + f.tag() + "<green>."));
        } else {
            apps.setFaction(app, f);
            new ApplicationMenu(plugin, viewer, app).done("Faction de <white>" + Text.escape(app.name()) + "</white> : " + (f == null ? "<white>aucune" : f.tag()));
        }
    }
}
