package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.home.HomeManager;
import fr.slipers.xsmp.home.HomeManager.Home;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Menu vanilla des homes d'un joueur (/homes, ou un admin qui gère ceux d'un autre depuis /xsmp homes) :
 * se téléporter, poser un nouveau home, déplacer, renommer, changer l'icône, supprimer.
 */
public final class HomesMenu extends Screen {

    static final String GOLD = "#ffd27f";

    private final UUID owner;

    public HomesMenu(XSMPPlugin plugin, Player viewer, UUID owner) {
        super(plugin, viewer);
        this.owner = owner;
    }

    private HomeManager homes() {
        return plugin.homes();
    }

    private boolean self() {
        return owner.equals(viewer.getUniqueId());
    }

    private boolean admin() {
        return viewer.hasPermission(Perms.ADMIN);
    }

    @Override
    protected String title() {
        return "<" + GOLD + "><bold>⌂ " + (self() ? "Mes homes" : "Homes de " + Text.escape(homes().ownerName(owner)));
    }

    @Override
    protected Screen back() {
        return admin() ? new HomesAdminMenu(plugin, viewer, 0) : null;
    }

    @Override
    protected void build() {
        HomeManager hm = homes();
        List<Home> list = hm.homes(owner);
        if (self()) {
            int limit = hm.limit(viewer);
            text("<gray>" + list.size() + " / " + (limit >= HomeManager.HARD_MAX ? "∞" : limit) + " homes <dark_gray>• <gray>clique sur un home pour y aller.",
                    "<dark_gray>Raccourcis : <gray>/home <nom> <dark_gray>• <gray>/sethome <nom> <dark_gray>• <gray>/delhome <nom>");
        } else {
            text("<gray>" + list.size() + " home" + Text.s(list.size()) + " de <white>" + Text.escape(hm.ownerName(owner)) + "</white>.",
                    "<dark_gray>Clic : y aller, le déplacer là où tu es, le renommer, le supprimer.");
        }
        if (list.isEmpty()) {
            text("", self() ? "<gray>Tu n'as pas encore de home : pose le premier ci-dessous." : "<gray>Ce joueur n'a plus de home.");
        }
        for (Home h : list) {
            List<String> tip = new ArrayList<>(details(h));
            tip.add("");
            tip.add("<yellow>▸ Clic : y aller, déplacer, renommer...");
            button(Icon.of(h.icon()), "<white>" + Text.escape(h.name()), tip, () -> new HomeScreen(h.id()).open());
        }
        if (self() && list.size() < hm.limit(viewer)) {
            button(Icon.of(Material.LIME_BED), "<" + GOLD + ">＋ Nouveau home ici", List.of(
                    "<gray>Pose un home là où tu es.", "<gray>L'objet que tu tiens en main devient", "<gray>son icône (sinon un lit)."),
                    () -> askText("Nouveau home", List.of("<gray>Nom du home posé là où tu es :"), hm.suggestName(owner), HomeManager.NAME_MAX, 1, input -> {
                        if (hm.find(owner, input) != null) {
                            return "Il y a déjà un home « " + input.strip() + " » : choisis un autre nom (ou ouvre-le puis « Déplacer ici »).";
                        }
                        String error = hm.set(viewer, input);
                        if (error != null) {
                            return error;
                        }
                        Home created = hm.find(owner, input);
                        Material held = viewer.getInventory().getItemInMainHand().getType();
                        if (created != null && !held.isAir()) {
                            hm.setIcon(owner, created, held);
                        }
                        new HomesMenu(plugin, viewer, owner).done("Home « " + Text.escape(created == null ? input.strip() : created.name()) + " » posé ici.");
                        return null;
                    }));
        }
        if (self() && admin()) {
            button(Icon.of(Material.PLAYER_HEAD), "<" + GOLD + ">Homes des joueurs ▸", List.of(
                    "<gray>Réglages et homes de tout le monde :", "<gray>y aller, déplacer, renommer, supprimer.",
                    "<dark_gray>" + homes().total() + " home" + Text.s(homes().total()) + " au total", "", "<yellow>▸ Clic pour ouvrir"),
                    () -> new HomesAdminMenu(plugin, viewer, 0).open());
        }
        if (!self() && admin() && !list.isEmpty()) {
            button(Icon.item("barrier"), "<red>Supprimer tous ses homes", List.of("<gray>Supprime " + (list.size() > 1 ? "les " + list.size() + " homes de" : "le home de"), "<gray>" + Text.escape(hm.ownerName(owner)) + "."),
                    () -> confirm("Supprimer tous les homes ?", List.of((list.size() > 1 ? "<gray>Les <white>" + list.size() + " homes</white> de <white>" : "<gray>Le <white>home</white> de <white>") + Text.escape(hm.ownerName(owner))
                            + "</white>", list.size() > 1 ? "<gray>seront <red>définitivement</red> supprimés." : "<gray>sera <red>définitivement</red> supprimé."), "<red>Tout supprimer", () -> {
                        String error = hm.deleteAll(owner);
                        HomesAdminMenu menu = new HomesAdminMenu(plugin, viewer, 0);
                        if (error != null) {
                            menu.fail(error);
                        } else {
                            menu.done("Homes de " + Text.escape(hm.ownerName(owner)) + " supprimés.");
                        }
                    }));
        }
    }

    static List<String> details(Home h) {
        List<String> lines = new ArrayList<>();
        lines.add("<" + GOLD + "><bold>⌂ " + Text.escape(h.name()));
        lines.add("<dark_gray>• <gray>Position : <white>" + h.blockX() + " " + h.blockY() + " " + h.blockZ());
        lines.add("<dark_gray>• <gray>Monde : <white>" + Text.escape(HomeManager.worldLabel(h.world())));
        if (h.location() == null) {
            lines.add("<red>Ce monde n'est plus chargé !");
        }
        if (h.created() > 0) {
            lines.add("<dark_gray>Posé il y a " + Durations.formatLong(Math.max(1, (System.currentTimeMillis() - h.created()) / 1000)));
        }
        return lines;
    }

    // ───────────────────────────── Un home ─────────────────────────────

    private final class HomeScreen extends Screen {
        private final String id;

        HomeScreen(String id) {
            super(HomesMenu.this.plugin, HomesMenu.this.viewer);
            this.id = id;
        }

        private Home home() {
            return homes().find(owner, id);
        }

        @Override
        protected String title() {
            Home h = home();
            return "<" + GOLD + "><bold>⌂ " + (h == null ? "?" : Text.escape(h.name()));
        }

        @Override
        protected Screen back() {
            return new HomesMenu(plugin, viewer, owner);
        }

        @Override
        protected void build() {
            HomeManager hm = homes();
            Home h = home();
            if (h == null) {
                text("<red>Ce home n'existe plus.");
                return;
            }
            List<String> info = new ArrayList<>(details(h));
            if (!self()) {
                info.add("<dark_gray>Home de <gray>" + Text.escape(hm.ownerName(owner)));
            }
            text(info);
            int delay = admin() ? 0 : hm.delay();
            button(Icon.of(Material.ENDER_PEARL), "<" + GOLD + "><bold>Y aller", List.of(
                    delay > 0 ? "<gray>Ne bouge pas pendant " + delay + " s." : "<gray>Téléportation immédiate."), () -> {
                String error = hm.teleport(viewer, h);
                if (error != null) {
                    fail(error);
                } else {
                    close();
                }
            });
            button(Icon.of(Material.COMPASS), "<white>Déplacer ici", List.of("<gray>Remet ce home là où tu es."), () -> {
                Location here = viewer.getLocation();
                confirm("Déplacer « " + Text.escape(h.name()) + " » ?", List.of("<gray>Le home sera déplacé là où tu es :",
                        "<white>" + here.getBlockX() + " " + here.getBlockY() + " " + here.getBlockZ() + " <gray>(" + Text.escape(HomeManager.worldLabel(here.getWorld().getName())) + ")"),
                        "<green>Déplacer", () -> {
                            String error = hm.move(viewer, owner, h);
                            HomeScreen screen = new HomeScreen(id);
                            if (error != null) {
                                screen.fail(error);
                            } else {
                                screen.done("Home déplacé ici.");
                            }
                        });
            });
            button(Icon.of(Material.NAME_TAG), "<white>Renommer", () -> askText("Renommer le home",
                    List.of("<gray>Nouveau nom pour « " + Text.escape(h.name()) + " » :"), h.name(), HomeManager.NAME_MAX, 1, input -> {
                        String error = hm.rename(owner, h, input);
                        if (error != null) {
                            return error;
                        }
                        Home renamed = hm.find(owner, input);
                        new HomeScreen(renamed == null ? id : renamed.id()).done("Home renommé.");
                        return null;
                    }));
            Material held = viewer.getInventory().getItemInMainHand().getType();
            button(Icon.of(held.isAir() ? Material.ITEM_FRAME : held), "<white>Changer l'icône", List.of(
                    "<gray>Prends un objet en main : il devient", "<gray>l'icône du home.",
                    held.isAir() ? "<red>Tu n'as rien en main." : "<gray>En main : <white>" + held.getKey().getKey().replace('_', ' ').toLowerCase(Locale.ROOT)), () -> {
                String error = hm.setIcon(owner, h, viewer.getInventory().getItemInMainHand().getType());
                if (error != null) {
                    fail(error);
                } else {
                    done("Icône changée.");
                }
            });
            button(Icon.item("barrier"), "<red>Supprimer", () -> confirm("Supprimer « " + Text.escape(h.name()) + " » ?",
                    List.of("<gray>Le home <white>" + Text.escape(h.name()) + "</white> sera supprimé."), "<red>Supprimer", () -> {
                        String error = hm.delete(owner, h);
                        HomesMenu menu = new HomesMenu(plugin, viewer, owner);
                        if (error != null) {
                            menu.fail(error);
                        } else {
                            menu.done("Home « " + Text.escape(h.name()) + " » supprimé.");
                        }
                    }));
        }
    }
}
