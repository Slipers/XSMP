package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.DeathChest;
import fr.slipers.xsmp.feature.DeathChests;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Locations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Coffres de mort : réglages (zone, délai, pertes...) et liste des coffres en attente (TP, contenu, suppression).
 */
public final class DeathChestMenu extends Menu {

    private static final int PER_PAGE = 18;
    private static final int FIRST_SLOT = 27;

    private final int page;

    public DeathChestMenu(XSMPPlugin plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.page = Math.max(0, page);
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected String title() {
        return "<dark_gray>☠ Coffres de mort";
    }

    private void save(String key, Object value) {
        plugin.getConfig().set(key, value);
        plugin.saveConfig();
    }

    /** Réglage numérique : clic gauche +1, clic droit -1, Maj ±5. */
    private void number(int slot, Material icon, String name, String key, int value, int min, int max, List<String> lore) {
        List<String> full = new ArrayList<>(lore);
        full.add("");
        full.add("<yellow>▸ Clic gauche : +1 <dark_gray>• <yellow>Clic droit : -1");
        full.add("<yellow>▸ Maj + clic : ±5 <dark_gray>(" + min + " à " + max + ")");
        set(slot, Items.item(icon, name, full), click -> {
            int step = click.isShiftClick() ? 5 : 1;
            int next = Math.max(min, Math.min(max, value + (click.isRightClick() ? -step : step)));
            if (next == value) {
                playError();
                return;
            }
            save(key, next);
            refresh();
        });
    }

    @Override
    protected void build() {
        DeathChests chests = plugin.deathChests();
        boolean enabled = chests.enabled();
        int radius = chests.radiusChunks();
        int grace = chests.graceMinutes();
        int interval = chests.lossIntervalMinutes();
        boolean anyone = chests.anyoneTriggers();

        set(4, Items.item(Material.BOOK, "<gold><bold>Coffres de mort",
                "<gray>À sa mort, le stuff du joueur est rangé", "<gray>dans un coffre protégé, avec un hologramme.",
                "", "<gray>Personne dans la zone : il est en sécurité.",
                "<gray>Quelqu'un dans la zone : <white>" + grace + " min</white> pour l'ouvrir,",
                "<gray>puis <red>1 objet perdu toutes les " + interval + " min</red>",
                "<gray>tant qu'il y a quelqu'un dans la zone.",
                "", chests.isPublic() ? "<dark_gray>Tout le monde peut l'ouvrir ou le casser." : "<dark_gray>Seul le mort (et les admins) peut l'ouvrir.",
                "<dark_gray>Ses objets reviennent à leur place."));

        // ── Réglages ──
        ItemStack toggle = Items.item(enabled ? Material.CHEST : Material.GRAY_DYE,
                (enabled ? "<green><bold>" : "<red><bold>") + "Coffres de mort",
                "<gray>Range le stuff dans un coffre à la mort.", "<gray>Désactivé : le stuff tombe au sol (vanilla).",
                "", enabled ? "<green><bold>✔ ACTIVÉ" : "<red><bold>✖ DÉSACTIVÉ", "<yellow>▸ Clic pour " + (enabled ? "désactiver" : "activer"));
        set(10, enabled ? Items.glow(toggle) : toggle, click -> {
            save("death-chest.enabled", !enabled);
            refresh();
        });

        number(11, Material.COMPASS, "<aqua><bold>Zone : " + radius + " chunk" + (radius > 1 ? "s" : ""), "death-chest.radius-chunks", radius, 1, 32,
                List.of("<gray>Rayon autour du coffre (" + radius * 16 + " blocs).", "<gray>Personne dans la zone = coffre en sécurité."));
        number(12, Material.CLOCK, "<yellow><bold>Délai : " + grace + " min", "death-chest.grace-minutes", grace, 1, 60,
                List.of("<gray>Temps pour retrouver le coffre une fois", "<gray>que quelqu'un est dans la zone", "<gray>(en pause quand la zone est vide)."));
        number(13, Material.FLINT_AND_STEEL, "<red><bold>Perte : 1 objet / " + interval + " min", "death-chest.loss-interval-minutes", interval, 1, 30,
                List.of("<gray>Après le délai, un objet au hasard", "<gray>disparaît à chaque intervalle passé", "<gray>dans la zone sans avoir ouvert le coffre."));

        set(14, Items.item(anyone ? Material.PLAYER_HEAD : Material.SKELETON_SKULL,
                "<gold><bold>Déclenché par : " + (anyone ? "n'importe qui" : "le mort seulement"),
                "<gray>Qui lance le compte à rebours en entrant", "<gray>dans la zone :", "",
                (anyone ? "<dark_gray>  " : "<white>▶ ") + "Le mort seulement" + (anyone ? "" : " <white>◀"),
                (anyone ? "<white>▶ " : "<dark_gray>  ") + "N'importe quel joueur" + (anyone ? " <white>◀" : ""),
                "", "<dark_gray>Les spectateurs et joueurs en vanish", "<dark_gray>ne comptent jamais.", "", "<yellow>▸ Clic pour changer"),
                click -> {
                    save("death-chest.trigger", anyone ? "owner" : "anyone");
                    refresh();
                });

        boolean xp = chests.storeXp();
        ItemStack xpItem = Items.item(xp ? Material.EXPERIENCE_BOTTLE : Material.GRAY_DYE, (xp ? "<green><bold>" : "<red><bold>") + "XP dans le coffre",
                "<gray>L'XP lâchée à la mort est gardée dans", "<gray>le coffre et rendue à l'ouverture.",
                "", xp ? "<green><bold>✔ ACTIVÉ" : "<red><bold>✖ DÉSACTIVÉ", "<yellow>▸ Clic pour " + (xp ? "désactiver" : "activer"));
        set(15, xp ? Items.glow(xpItem) : xpItem, click -> {
            save("death-chest.store-xp", !xp);
            refresh();
        });

        boolean coords = plugin.getConfig().getBoolean("death-coords.enabled", true);
        ItemStack coordsItem = Items.item(coords ? Material.RECOVERY_COMPASS : Material.GRAY_DYE, (coords ? "<green><bold>" : "<red><bold>") + "Coordonnées du coffre",
                "<gray>Le joueur reçoit les coordonnées de sa", "<gray>mort et de son coffre (et la distance).",
                "<gray>Désactivé : il doit le retrouver tout seul.",
                "", coords ? "<green><bold>✔ ACTIVÉ" : "<red><bold>✖ DÉSACTIVÉ", "<yellow>▸ Clic pour " + (coords ? "désactiver" : "activer"));
        set(16, coords ? Items.glow(coordsItem) : coordsItem, click -> {
            save("death-coords.enabled", !coords);
            refresh();
        });

        boolean open = chests.isPublic();
        set(20, Items.item(open ? Material.OAK_DOOR : Material.IRON_DOOR, "<gold><bold>Accès : " + (open ? "tout le monde" : "le mort seulement"),
                        "<gray>Qui peut ouvrir et casser le coffre :", "",
                        (open ? "<white>▶ " : "<dark_gray>  ") + "Tout le monde" + (open ? " <white>◀" : ""),
                        "<dark_gray>    ouvrir pour se servir, casser = stuff au sol",
                        (open ? "<dark_gray>  " : "<white>▶ ") + "Le mort seulement" + (open ? "" : " <white>◀"),
                        "<dark_gray>    les autres ne peuvent ni l'ouvrir ni le casser",
                        "", "<dark_gray>Le mort est prévenu si quelqu'un l'ouvre", "<dark_gray>ou le casse. Explosions et entonnoirs :", "<dark_gray>toujours protégé.", "", "<yellow>▸ Clic pour changer"),
                click -> {
                    save("death-chest.public", !open);
                    refresh();
                });

        // ── Coffres en attente ──
        List<DeathChest> all = chests.all();
        all.sort((a, b) -> Long.compare(b.created(), a.created()));
        int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
        int current = Math.min(page, pages - 1);
        set(22, Items.item(Material.ENDER_EYE, "<gold><bold>Coffres en attente : " + all.size(),
                all.isEmpty() ? List.of("<dark_gray>Aucun coffre de mort pour l'instant.")
                        : List.of("<gray>Les coffres pas encore vidés, du plus", "<gray>récent au plus ancien.")));
        long now = System.currentTimeMillis();
        for (int i = 0; i < PER_PAGE; i++) {
            int index = current * PER_PAGE + i;
            if (index >= all.size()) {
                break;
            }
            DeathChest chest = all.get(index);
            World world = Bukkit.getWorld(chest.pos().world());
            List<String> lore = new ArrayList<>();
            String position = chest.pos().x() + " " + chest.pos().y() + " " + chest.pos().z();
            lore.add("<gray>" + Locations.dimension(world) + " : <white>" + position);
            lore.add(chests.state(chest));
            lore.add("<gray>Contenu : <white>" + chest.itemCount() + " objet" + (chest.itemCount() > 1 ? "s" : "")
                    + (chest.xp() > 0 ? " <gray>+ <white>" + chest.xp() + " XP" : ""));
            if (chest.lost() > 0) {
                lore.add("<red>Perdus : " + chest.lost());
                for (String name : chest.lostNames()) {
                    lore.add("<dark_gray>  - <gray>" + name);
                }
            }
            lore.add("<dark_gray>Mort il y a " + Durations.friendly(Math.max(0, (now - chest.created()) / 1000)));
            lore.add("");
            lore.add("<yellow>▸ Clic gauche : se téléporter");
            lore.add("<yellow>▸ Clic droit : voir le contenu");
            lore.add("<red>▸ Touche Q : supprimer (le contenu tombe au sol)");
            set(FIRST_SLOT + i, Items.head(chest.owner(), chest.ownerName(), "<gold>Coffre de <white>" + Text.escape(chest.ownerName()), lore),
                    click -> chestClick(chest, world, click));
        }

        set(45, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new CategoryMenu(plugin, viewer, CategoryMenu.Category.WORLD)));
        if (current > 0) {
            set(47, Items.item(Material.ARROW, "<gray>◀ Page précédente"), click -> navigate(new DeathChestMenu(plugin, viewer, current - 1)));
        }
        set(49, Items.item(Material.BARRIER, "<red>Fermer"), click -> closeLater());
        if (current < pages - 1) {
            set(51, Items.item(Material.ARROW, "<gray>Page suivante ▶"), click -> navigate(new DeathChestMenu(plugin, viewer, current + 1)));
        }
    }

    private void chestClick(DeathChest chest, World world, ClickType click) {
        DeathChests chests = plugin.deathChests();
        if (!chests.all().contains(chest) || world == null) {
            playError();
            refresh();
            return;
        }
        if (click == ClickType.DROP || click == ClickType.CONTROL_DROP) {
            chests.remove(chest, true);
            Text.send(viewer, "<prefix><gray>Coffre de mort de <white>" + Text.escape(chest.ownerName()) + "</white> supprimé, son contenu est tombé au sol.");
            refresh();
            return;
        }
        if (click.isRightClick()) {
            Bukkit.getScheduler().runTask(plugin, () -> chests.open(viewer, chest));
            return;
        }
        Location target = chest.location(world).add(0.5, 1, 0.5);
        target.setYaw(viewer.getLocation().getYaw());
        target.setPitch(30);
        closeLater();
        viewer.teleportAsync(target);
        Text.send(viewer, "<prefix><gray>Téléporté au coffre de mort de <white>" + Text.escape(chest.ownerName()) + "</white>.");
    }
}
