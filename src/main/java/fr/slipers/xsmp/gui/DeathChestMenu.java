package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.DeathChest;
import fr.slipers.xsmp.feature.DeathChests;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Locations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * Coffres de mort (menu vanilla) : réglages (zone, délai, pertes...) et coffres en attente (TP, contenu, suppression).
 */
public final class DeathChestMenu extends Screen {

    private static final int PER_PAGE = 12;

    private final int page;

    public DeathChestMenu(XSMPPlugin plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.page = Math.max(0, page);
    }

    @Override
    protected String title() {
        return "<gold><bold>☠ Coffres de mort";
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.WORLD);
    }

    @Override
    protected void build() {
        DeathChests chests = plugin.deathChests();
        int radius = chests.radiusChunks();
        int grace = chests.graceMinutes();
        int interval = chests.lossIntervalMinutes();
        boolean anyone = chests.anyoneTriggers();
        boolean open = chests.isPublic();
        text("<gray>À sa mort, le stuff du joueur est rangé dans un coffre protégé.",
                "<gray>Personne dans la zone : il est en sécurité. Quelqu'un dans la zone :",
                "<white>" + grace + " min</white> <gray>pour l'ouvrir, puis <red>1 objet perdu toutes les " + interval + " min</red><gray>.");

        // ── Réglages ──
        configToggle(Icon.of(Material.CHEST), "<white>Coffres de mort", "death-chest.enabled", true,
                List.of("<gray>Range le stuff dans un coffre à la mort.", "<gray>Désactivé : le stuff tombe au sol (vanilla)."), null);
        configNumber(Icon.of(Material.COMPASS), "<white>Zone", List.of("<gray>Rayon autour du coffre, en chunks", "<gray>(1 chunk = 16 blocs). Personne dans la", "<gray>zone = coffre en sécurité."),
                "death-chest.radius-chunks", radius, 1, 32, 1, " chunk(s)", null);
        configNumber(Icon.of(Material.CLOCK), "<white>Délai", List.of("<gray>Temps pour retrouver le coffre une fois", "<gray>que quelqu'un est dans la zone", "<gray>(en pause quand la zone est vide)."),
                "death-chest.grace-minutes", grace, 1, 60, 1, " min", null);
        configNumber(Icon.of(Material.FLINT_AND_STEEL), "<white>Perte : 1 objet /", List.of("<gray>Après le délai, un objet au hasard", "<gray>disparaît à chaque intervalle passé", "<gray>dans la zone sans avoir ouvert le coffre."),
                "death-chest.loss-interval-minutes", interval, 1, 30, 1, " min", null);
        button(Icon.of(anyone ? Material.PLAYER_HEAD : Material.SKELETON_SKULL), "<white>Déclenché par : <gold>" + (anyone ? "tout le monde" : "le mort"), List.of(
                "<gray>Qui lance le compte à rebours en entrant", "<gray>dans la zone :", "",
                (anyone ? "<dark_gray>  " : "<white>▶ ") + "Le mort seulement",
                (anyone ? "<white>▶ " : "<dark_gray>  ") + "N'importe quel joueur",
                "", "<dark_gray>Spectateurs et joueurs en vanish", "<dark_gray>ne comptent jamais.", "", "<yellow>▸ Clic pour changer"), () -> {
            saveConfig("death-chest.trigger", anyone ? "owner" : "anyone");
            refresh();
        });
        button(Icon.of(open ? Material.OAK_DOOR : Material.IRON_DOOR), "<white>Accès : <gold>" + (open ? "tout le monde" : "le mort"), List.of(
                "<gray>Qui peut ouvrir et casser le coffre :", "",
                (open ? "<white>▶ " : "<dark_gray>  ") + "Tout le monde <dark_gray>(casser = stuff au sol)",
                (open ? "<dark_gray>  " : "<white>▶ ") + "Le mort seulement",
                "", "<dark_gray>Le mort est prévenu si quelqu'un l'ouvre", "<dark_gray>ou le casse. Explosions et entonnoirs :", "<dark_gray>toujours protégé.", "", "<yellow>▸ Clic pour changer"), () -> {
            saveConfig("death-chest.public", !open);
            refresh();
        });
        configToggle(Icon.of(Material.EXPERIENCE_BOTTLE), "<white>XP dans le coffre", "death-chest.store-xp", true,
                List.of("<gray>L'XP lâchée à la mort est gardée dans", "<gray>le coffre et rendue à l'ouverture."), null);
        configToggle(Icon.of(Material.RECOVERY_COMPASS), "<white>Coordonnées du coffre", "death-coords.enabled", true,
                List.of("<gray>Le joueur reçoit les coordonnées de sa", "<gray>mort et de son coffre (et la distance).", "<gray>Désactivé : il doit le retrouver tout seul."), null);
        configToggle(Icon.of(Material.IRON_SWORD), "<white>Anti-déco combat", "combat-log.enabled", true,
                List.of("<gray>Se déconnecter en plein combat contre", "<gray>un joueur = mort : le stuff part dans", "<gray>le coffre de mort. En combat : pas de",
                        "<gray>/home, de /lobby, de menu ni de duel."), null);
        configNumber(Icon.of(Material.CLOCK), "<white>Durée du combat", List.of("<gray>Temps après le dernier coup donné", "<gray>ou reçu d'un joueur."),
                "combat-log.seconds", plugin.combat().seconds(), 5, 60, 5, " s", null);

        // ── Coffres en attente ──
        List<DeathChest> all = new ArrayList<>(chests.all());
        all.sort((a, b) -> Long.compare(b.created(), a.created()));
        int pages = pages(all.size(), PER_PAGE);
        int current = Math.min(page, pages - 1);
        text("<gold>Coffres en attente : <white>" + all.size() + (pages > 1 ? " <dark_gray>• page " + (current + 1) + "/" + pages : ""));
        long now = System.currentTimeMillis();
        for (DeathChest chest : slice(all, current, PER_PAGE)) {
            World world = Bukkit.getWorld(chest.pos().world());
            List<String> tip = new ArrayList<>();
            tip.add("<gray>" + Locations.dimension(world) + " : <white>" + chest.pos().x() + " " + chest.pos().y() + " " + chest.pos().z());
            tip.add(chests.state(chest));
            tip.add("<gray>Contenu : <white>" + chest.itemCount() + " objet" + (chest.itemCount() > 1 ? "s" : "")
                    + (chest.xp() > 0 ? " <gray>+ <white>" + chest.xp() + " XP" : ""));
            if (chest.lost() > 0) {
                tip.add("<red>Perdus : " + chest.lost());
                for (String name : chest.lostNames()) {
                    tip.add("<dark_gray>  - <gray>" + name);
                }
            }
            tip.add("<dark_gray>Mort il y a " + Durations.friendly(Math.max(0, (now - chest.created()) / 1000)));
            tip.add("");
            tip.add("<yellow>▸ Clic : se téléporter, voir, supprimer...");
            button(Icon.head(chest.owner()), "<gold>Coffre de <white>" + Text.escape(chest.ownerName()), tip, () -> new ChestScreen(chest).open());
        }
        pager(current, pages, p -> new DeathChestMenu(plugin, viewer, p).open());
    }

    // ───────────────────────────── Un coffre ─────────────────────────────

    private final class ChestScreen extends Screen {
        private final DeathChest chest;

        ChestScreen(DeathChest chest) {
            super(DeathChestMenu.this.plugin, DeathChestMenu.this.viewer);
            this.chest = chest;
        }

        @Override
        protected String title() {
            return "<gold><bold>Coffre de " + Text.escape(chest.ownerName());
        }

        @Override
        protected Screen back() {
            return new DeathChestMenu(plugin, viewer, page);
        }

        @Override
        protected void build() {
            DeathChests chests = plugin.deathChests();
            World world = Bukkit.getWorld(chest.pos().world());
            if (!chests.all().contains(chest) || world == null) {
                text("<red>Ce coffre n'existe plus (vidé ou supprimé).");
                return;
            }
            text("<gray>" + Locations.dimension(world) + " : <white>" + chest.pos().x() + " " + chest.pos().y() + " " + chest.pos().z(),
                    chests.state(chest),
                    "<gray>Contenu : <white>" + chest.itemCount() + " objet" + (chest.itemCount() > 1 ? "s" : "")
                            + (chest.xp() > 0 ? " <gray>+ <white>" + chest.xp() + " XP" : ""));
            button(Icon.of(Material.ENDER_PEARL), "<white>Se téléporter", () -> {
                Location target = chest.location(world).add(0.5, 1, 0.5);
                target.setYaw(viewer.getLocation().getYaw());
                target.setPitch(30);
                close();
                viewer.teleportAsync(target);
                Text.send(viewer, "<prefix><gray>Téléporté au coffre de mort de <white>" + Text.escape(chest.ownerName()) + "</white>.");
            });
            button(Icon.of(Material.CHEST), "<white>Voir le contenu", () -> {
                detach();
                chests.open(viewer, chest);
            });
            button(Icon.item("barrier"), "<red>Supprimer", List.of("<gray>Le coffre disparaît et son", "<gray>contenu tombe au sol."),
                    () -> confirm("Supprimer ce coffre ?", List.of("<gray>Le coffre de <white>" + Text.escape(chest.ownerName()) + "</white> disparaît,",
                            "<gray>son contenu tombe au sol à sa place."), "<red>Supprimer", () -> {
                        if (chests.all().contains(chest)) {
                            chests.remove(chest, true);
                        }
                        new DeathChestMenu(plugin, viewer, page).done("Coffre de <white>" + Text.escape(chest.ownerName()) + "</white> supprimé, contenu au sol.");
                    }));
        }
    }
}
