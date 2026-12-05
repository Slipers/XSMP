package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.home.HomeManager;
import fr.slipers.xsmp.home.HomeManager.Home;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Gestion admin des homes (/xsmp homes) : réglages, tes homes, ceux de chaque joueur. */
public final class HomesAdminMenu extends Screen {

    private static final int PER_PAGE = 18;
    private static final String GOLD = HomesMenu.GOLD;

    private final int page;

    public HomesAdminMenu(XSMPPlugin plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.page = page;
    }

    @Override
    protected String title() {
        return "<" + GOLD + "><bold>⌂ Homes";
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.PLAYERS);
    }

    @Override
    protected void build() {
        HomeManager hm = plugin.homes();
        List<UUID> owners = hm.owners();
        text("<gray>" + hm.total() + " home(s) chez " + owners.size() + " joueur(s).",
                "<dark_gray>Réservés à la permission <gray>xsmp.home</gray> (les admins l'ont d'office).",
                "<dark_gray>Joueurs : <gray>/home <nom>, /sethome <nom>, /delhome <nom>, /homes");

        button(Icon.of(Material.RED_BED), "<" + GOLD + ">Mes homes <gray>(" + hm.count(viewer.getUniqueId()) + ")", List.of(
                "<gray>Tes homes : y aller, en poser,", "<gray>les renommer, les supprimer.", "", "<yellow>▸ Clic pour ouvrir"),
                () -> new HomesMenu(plugin, viewer, viewer.getUniqueId()).open());
        configNumber(Icon.of(Material.WHITE_BED), "<white>Homes par joueur", List.of("<gray>Combien de homes chaque joueur", "<gray>peut poser (les admins : sans limite)."),
                "homes.max", 3, 1, HomeManager.HARD_MAX, 1, "", null);
        configNumber(Icon.of(Material.CLOCK), "<white>Délai avant téléportation", List.of("<gray>Secondes sans bouger ni prendre de", "<gray>dégâts avant de partir (0 = tout de",
                "<gray>suite). Les admins partent tout de suite."), "homes.delay", 3, 0, 30, 1, " s", null);
        configToggle(Icon.of(Material.GREEN_BANNER), "<white>Protéger les territoires", "homes.claims", true, List.of(
                "<gray>Interdit de poser un home dans le", "<gray>territoire d'une autre faction.", "<dark_gray>Les admins peuvent toujours."), null);

        if (owners.isEmpty()) {
            text("", "<gray>Personne n'a encore posé de home.");
            return;
        }
        int pages = pages(owners.size(), PER_PAGE);
        int current = Math.max(0, Math.min(page, pages - 1));
        for (UUID id : slice(owners, current, PER_PAGE)) {
            List<Home> homes = hm.homes(id);
            List<String> tip = new ArrayList<>();
            for (Home h : homes.subList(0, Math.min(8, homes.size()))) {
                tip.add("<dark_gray>• <white>" + Text.escape(h.name()) + " <gray>" + h.blockX() + " " + h.blockY() + " " + h.blockZ()
                        + " <dark_gray>(" + Text.escape(HomeManager.worldLabel(h.world())) + ")");
            }
            if (homes.size() > 8) {
                tip.add("<dark_gray>... et " + (homes.size() - 8) + " autre(s)");
            }
            tip.add("");
            tip.add("<yellow>▸ Clic pour gérer ses homes");
            button(Icon.head(id), "<white>" + Text.escape(hm.ownerName(id)) + " <gray>(" + homes.size() + ")", tip,
                    () -> new HomesMenu(plugin, viewer, id).open());
        }
        pager(current, pages, p -> new HomesAdminMenu(plugin, viewer, p).open());
    }
}
