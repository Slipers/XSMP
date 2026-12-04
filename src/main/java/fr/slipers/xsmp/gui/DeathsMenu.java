package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.DeathTracker;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Compteur de morts de chaque joueur (le plus mort porte le tag Minorant) : +1 / -1, valeur exacte, remise à zéro.
 */
public final class DeathsMenu extends Menu {

    private static final int PER_PAGE = 45;
    private static final String PURPLE = "<#b87dff>";

    private final int page;
    private boolean confirmReset;

    public DeathsMenu(XSMPPlugin plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.page = Math.max(0, page);
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected String title() {
        return "<dark_gray>Morts & Minorant";
    }

    @Override
    protected void build() {
        DeathTracker deaths = plugin.deaths();
        List<DeathTracker.Row> rows = deaths.everyone();
        int pages = Math.max(1, (rows.size() + PER_PAGE - 1) / PER_PAGE);
        int current = Math.min(page, pages - 1);
        UUID holder = deaths.minorant();

        for (int slot = 0; slot < PER_PAGE; slot++) {
            clear(slot);
        }
        for (int i = 0; i < PER_PAGE; i++) {
            int idx = current * PER_PAGE + i;
            if (idx >= rows.size()) {
                break;
            }
            DeathTracker.Row row = rows.get(idx);
            boolean isHolder = row.uuid().equals(holder);
            List<String> lore = new ArrayList<>();
            lore.add("<gray>Morts : <white><bold>" + row.deaths());
            if (isHolder) {
                lore.add(PURPLE + "☠ Minorant actuel");
            }
            lore.add(Bukkit.getPlayer(row.uuid()) != null ? "<green>● En ligne" : "<dark_gray>● Hors ligne");
            lore.add("");
            lore.add("<yellow>▸ Clic gauche : +1");
            lore.add("<yellow>▸ Clic droit : -1");
            lore.add("<yellow>▸ Shift + clic : choisir le nombre");
            String name = row.name();
            String title = isHolder ? PURPLE + "<bold>☠ " + Text.escape(name) : "<white><bold>" + Text.escape(name);
            set(i, Items.head(row.uuid(), name, title, lore), click -> {
                int now = deaths.deaths(row.uuid());
                if (click.isShiftClick()) {
                    plugin.prompts().ask(viewer,
                            "<white>Nombre de morts de <gold>" + Text.escape(name) + "</gold> ? <gray>(actuellement " + now + ")",
                            input -> {
                                try {
                                    int value = Integer.parseInt(input.trim());
                                    if (value < 0 || value > DeathTracker.MAX_DEATHS) {
                                        throw new NumberFormatException();
                                    }
                                    deaths.set(row.uuid(), value, viewer);
                                    Text.send(viewer, "<prefix><gray><white>" + Text.escape(name) + "</white> a maintenant <white>"
                                            + DeathTracker.label(value) + "</white>.");
                                } catch (NumberFormatException e) {
                                    Text.send(viewer, "<prefix><red>Nombre invalide : <white>" + Text.escape(input) + "</white> (0 à " + DeathTracker.MAX_DEATHS + ").");
                                }
                                new DeathsMenu(plugin, viewer, current).open();
                            },
                            () -> new DeathsMenu(plugin, viewer, current).open());
                    return;
                }
                if (click.isLeftClick()) {
                    deaths.set(row.uuid(), now + 1, viewer);
                } else if (click.isRightClick() && now > 0) {
                    deaths.set(row.uuid(), now - 1, viewer);
                }
                refresh();
            });
        }

        set(45, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new CategoryMenu(plugin, viewer, CategoryMenu.Category.PLAYERS)));
        if (current > 0) {
            set(47, Items.item(Material.SPECTRAL_ARROW, "<yellow>◀ Page précédente"), click -> navigate(new DeathsMenu(plugin, viewer, current - 1)));
        }

        List<String> info = new ArrayList<>();
        info.add("<gray>Le joueur qui a le <white>plus de morts</white> porte");
        info.add("<gray>le badge " + PURPLE + "Minorant</gray> à la place de son rang.");
        info.add("<gray>Il le garde jusqu'à ce que quelqu'un le dépasse.");
        info.add("");
        info.add("<gray>Minorant actuel : " + (holder == null ? "<dark_gray>personne"
                : PURPLE + Text.escape(DeathTracker.nameOf(holder)) + " <gray>(" + DeathTracker.label(deaths.deaths(holder)) + ")"));
        if (!deaths.isEnabled()) {
            info.add("<red>Désactivé dans config.yml (minorant.enabled)");
        }
        info.add("");
        info.add("<gray>Page <white>" + (current + 1) + "/" + pages);
        set(49, Items.item(Material.WITHER_SKELETON_SKULL, PURPLE + "<bold>Morts & Minorant", info));

        if (confirmReset) {
            set(51, Items.glow(Items.item(Material.TNT, "<red><bold>Confirmer la remise à zéro ?",
                    "<gray>Tous les compteurs repassent à 0", "<gray>et plus personne n'est Minorant.", "",
                    "<red>▸ Clic pour confirmer")), click -> {
                deaths.resetAll(viewer);
                Text.send(viewer, "<prefix><gray>Compteur de morts remis à zéro.");
                confirmReset = false;
                playSuccess();
                refresh();
            });
            set(50, Items.item(Material.LIME_DYE, "<green>Annuler"), click -> {
                confirmReset = false;
                refresh();
            });
        } else {
            set(51, Items.item(Material.TNT, "<red><bold>Tout remettre à zéro",
                    "<gray>Remet le compteur de morts de", "<gray>tout le monde à 0.", "", "<yellow>▸ Clic (confirmation ensuite)"), click -> {
                confirmReset = true;
                refresh();
            });
        }
        if (current < pages - 1) {
            set(53, Items.item(Material.SPECTRAL_ARROW, "<yellow>Page suivante ▶"), click -> navigate(new DeathsMenu(plugin, viewer, current + 1)));
        }
    }
}
