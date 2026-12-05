package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.DeathTracker;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Morts & Minorant (menu vanilla) : le compteur de morts de chaque joueur, modifiable. */
public final class DeathsMenu extends Screen {

    private static final int PER_PAGE = 20;
    private static final String PURPLE = "<#b87dff>";

    private final int page;

    public DeathsMenu(XSMPPlugin plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.page = Math.max(0, page);
    }

    @Override
    protected String title() {
        return PURPLE + "<bold>Morts & Minorant";
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.PLAYERS);
    }

    @Override
    protected void build() {
        DeathTracker deaths = plugin.deaths();
        List<DeathTracker.Row> rows = deaths.everyone();
        int pages = pages(rows.size(), PER_PAGE);
        int current = Math.min(page, pages - 1);
        UUID holder = deaths.minorant();
        text("<gray>Le joueur qui a le <white>plus de morts</white> porte le badge " + PURPLE + "Minorant</gray>",
                "<gray>jusqu'à ce que quelqu'un le dépasse. Minorant actuel : " + (holder == null ? "<dark_gray>personne"
                        : PURPLE + Text.escape(DeathTracker.nameOf(holder)) + " <gray>(" + DeathTracker.label(deaths.deaths(holder)) + ")"));
        if (!deaths.isEnabled()) {
            text("<red>Désactivé dans config.yml (minorant.enabled).");
        }
        if (pages > 1) {
            text("<dark_gray>Page " + (current + 1) + " / " + pages);
        }
        if (rows.isEmpty()) {
            text("<dark_gray>Aucune mort pour l'instant.");
        }
        for (DeathTracker.Row row : slice(rows, current, PER_PAGE)) {
            boolean isHolder = row.uuid().equals(holder);
            String name = row.name();
            List<String> tip = new ArrayList<>();
            tip.add("<gray>Morts : <white><bold>" + row.deaths());
            if (isHolder) {
                tip.add(PURPLE + "☠ Minorant actuel");
            }
            tip.add(Bukkit.getPlayer(row.uuid()) != null ? "<green>● En ligne" : "<dark_gray>● Hors ligne");
            tip.add("");
            tip.add("<yellow>▸ Clic : changer le nombre de morts");
            button(Icon.head(row.uuid()), (isHolder ? PURPLE + "☠ " : "<white>") + Text.escape(name) + " <gray>" + row.deaths(), tip,
                    () -> askNumber("Morts de " + Text.escape(name), List.of("<gray>Nombre de morts de <white>" + Text.escape(name) + "</white> :"),
                            0, DeathTracker.MAX_DEATHS, 1, deaths.deaths(row.uuid()), "", value -> {
                                deaths.set(row.uuid(), value, viewer);
                                flash("<gray>" + Text.escape(name) + " a maintenant <white>" + DeathTracker.label(value) + "</white>.");
                            }));
        }
        pager(current, pages, p -> new DeathsMenu(plugin, viewer, p).open());
        button(Icon.of(Material.TNT), "<red>Tout remettre à zéro", List.of("<gray>Remet le compteur de morts de", "<gray>tout le monde à 0."),
                () -> confirm("Tout remettre à zéro ?", List.of("<gray>Tous les compteurs repassent à 0", "<gray>et plus personne n'est Minorant."),
                        "<red>Remettre à zéro", () -> {
                            deaths.resetAll(viewer);
                            new DeathsMenu(plugin, viewer, 0).done("Compteur de morts remis à zéro.");
                        }));
    }
}
