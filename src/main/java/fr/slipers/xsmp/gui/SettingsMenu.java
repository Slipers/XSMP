package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.backup.BackupManager;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Réglages du serveur : redémarrage chaque nuit, sauvegardes, monde figé, mentions, tab list, Minorant,
 * coordonnées de mort, kills, mises à jour à chaud, alertes TopLuck.
 * Les valeurs sont enregistrées dans config.yml.
 */
public final class SettingsMenu extends Menu {

    public SettingsMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected int rows() {
        return 5;
    }

    @Override
    protected String title() {
        return "<dark_gray>Réglages du serveur";
    }

    private boolean bool(String key, boolean def) {
        return plugin.getConfig().getBoolean(key, def);
    }

    private void save(String key, Object value) {
        plugin.getConfig().set(key, value);
        plugin.saveConfig();
    }

    /** Interrupteur lié à une option booléenne de config.yml. */
    private void toggle(int slot, Material icon, String name, String key, boolean def, List<String> description, Runnable after) {
        boolean on = bool(key, def);
        List<String> lore = new ArrayList<>(description);
        lore.add("");
        lore.add(on ? "<green><bold>✔ ACTIVÉ" : "<red><bold>✖ DÉSACTIVÉ");
        lore.add("<yellow>▸ Clic pour " + (on ? "désactiver" : "activer"));
        ItemStack item = Items.item(on ? icon : Material.GRAY_DYE, (on ? "<green><bold>" : "<red><bold>") + name, lore);
        set(slot, on ? Items.glow(item) : item, click -> {
            save(key, !on);
            if (after != null) {
                after.run();
            }
            refresh();
        });
    }

    @Override
    protected void build() {
        // ── Redémarrage chaque nuit ──
        boolean daily = bool("restart.daily.enabled", true);
        String time = plugin.getConfig().getString("restart.daily.time", "05:00");
        long warning = plugin.getConfig().getLong("restart.daily.warning-minutes", 10);
        List<String> dailyLore = new ArrayList<>();
        dailyLore.add("<gray>Redémarre le serveur chaque nuit à <white>" + Text.escape(time));
        dailyLore.add("<gray>(prévenu " + warning + " min avant, sauvegarde et mises à jour).");
        dailyLore.add("");
        dailyLore.add(daily ? "<green><bold>✔ ACTIVÉ" : "<red><bold>✖ DÉSACTIVÉ");
        dailyLore.add("<yellow>▸ Clic gauche : " + (daily ? "désactiver" : "activer"));
        dailyLore.add("<yellow>▸ Clic droit : changer l'heure");
        ItemStack dailyItem = Items.item(daily ? Material.CLOCK : Material.GRAY_DYE, (daily ? "<green><bold>" : "<red><bold>") + "Redémarrage chaque nuit", dailyLore);
        set(10, daily ? Items.glow(dailyItem) : dailyItem, click -> {
            if (!click.isRightClick()) {
                save("restart.daily.enabled", !daily);
                refresh();
                return;
            }
            plugin.prompts().ask(viewer, "<white>À quelle heure redémarrer chaque nuit ? <gray>(ex : 05:00, 4h30)", input -> {
                LocalTime parsed = parseTime(input);
                if (parsed == null) {
                    Text.send(viewer, "<prefix><red>Heure invalide : <white>" + Text.escape(input));
                } else {
                    String value = String.format("%02d:%02d", parsed.getHour(), parsed.getMinute());
                    save("restart.daily.time", value);
                    save("restart.daily.enabled", true);
                    Text.send(viewer, "<prefix><gray>Le serveur redémarrera chaque nuit à <white>" + value + "</white>.");
                }
                new SettingsMenu(plugin, viewer).open();
            }, () -> new SettingsMenu(plugin, viewer).open());
        });

        // ── Sauvegardes ──
        toggle(12, Material.CHEST, "Sauvegarde à la fermeture", "backup.on-close", true,
                List.of("<gray>Sauvegarde les mondes (.zip) quand le", "<gray>serveur ferme au public."), null);
        toggle(13, Material.ENDER_CHEST, "Sauvegarde avant redémarrage", "backup.before-restart", true,
                List.of("<gray>Sauvegarde les mondes juste avant", "<gray>chaque redémarrage (dont celui de la nuit)."), null);

        BackupManager backups = plugin.backups();
        List<Path> existing = backups.list();
        int keep = plugin.getConfig().getInt("backup.keep", 5);
        List<String> backupLore = new ArrayList<>();
        backupLore.add("<gray>Dossier : <white>" + Text.escape(plugin.getConfig().getString("backup.folder", "backups")) + "/");
        backupLore.add("<gray>Gardées : <white>" + keep + "</white> <dark_gray>(les plus anciennes sont supprimées)");
        backupLore.add("");
        if (existing.isEmpty()) {
            backupLore.add("<dark_gray>Aucune sauvegarde pour l'instant");
        }
        for (Path p : existing.subList(0, Math.min(4, existing.size()))) {
            long size;
            try {
                size = Files.size(p);
            } catch (java.io.IOException e) {
                size = 0;
            }
            backupLore.add("<dark_gray>• <gray>" + Text.escape(p.getFileName().toString()) + " <dark_gray>(" + BackupManager.human(size) + ")");
        }
        backupLore.add("");
        backupLore.add(backups.isRunning() ? "<gold>Sauvegarde en cours..." : "<yellow>▸ Clic gauche : sauvegarder maintenant");
        backupLore.add("<yellow>▸ Clic droit : nombre de sauvegardes gardées");
        set(14, Items.item(Material.WRITABLE_BOOK, "<aqua><bold>Sauvegardes", backupLore), click -> {
            if (click.isRightClick()) {
                plugin.prompts().ask(viewer, "<white>Combien de sauvegardes garder ? <gray>(1 à 50)", input -> {
                    try {
                        int value = Integer.parseInt(input.trim());
                        if (value < 1 || value > 50) {
                            throw new NumberFormatException();
                        }
                        save("backup.keep", value);
                        Text.send(viewer, "<prefix><gray>Les <white>" + value + "</white> dernières sauvegardes seront gardées.");
                    } catch (NumberFormatException e) {
                        Text.send(viewer, "<prefix><red>Nombre invalide : <white>" + Text.escape(input));
                    }
                    new SettingsMenu(plugin, viewer).open();
                }, () -> new SettingsMenu(plugin, viewer).open());
                return;
            }
            if (backups.isRunning()) {
                playError();
                return;
            }
            Text.send(viewer, "<prefix><gray>Sauvegarde des mondes lancée, tu seras prévenu à la fin.");
            backups.backup("manuelle");
            closeLater();
        });

        // ── Monde figé ──
        toggle(16, Material.BLUE_ICE, "Monde figé quand c'est fermé", "access.freeze-when-closed", true,
                List.of("<gray>Quand le planning ferme le serveur, le monde", "<gray>est figé : le temps ne passe plus et rien",
                        "<gray>ne pousse. On peut toujours se connecter", "<gray>(whitelist). Il repart à la réouverture."),
                () -> plugin.access().updateFreeze());

        // ── Chat / affichage ──
        toggle(20, Material.BELL, "Mentions @pseudo", "chat.mentions", true,
                List.of("<gray>Écrire <white>@pseudo</white> dans le chat met le", "<gray>pseudo en valeur et fait sonner le joueur."), null);
        toggle(22, Material.PAINTING, "En-tête et pied de tab list", "tablist.enabled", true,
                List.of("<gray>Textes en haut et en bas de la liste des", "<gray>joueurs (modifiables dans config.yml)."),
                () -> plugin.tablist().updateAll());
        toggle(24, Material.WITHER_SKELETON_SKULL, "Tag Minorant", "minorant.enabled", true,
                List.of("<gray>Le joueur avec le plus de morts porte", "<gray>le badge <#b87dff>Minorant</#b87dff>."),
                () -> plugin.ranks().refreshAll());

        // ── Morts / mises à jour / anti x-ray ──
        toggle(28, Material.RECOVERY_COMPASS, "Coordonnées de mort", "death-coords.enabled", true,
                List.of("<gray>Le joueur reçoit en privé les coordonnées", "<gray>de sa mort, et les retrouve avec /mort.",
                        "<gray>Désactivé : plus aucune coordonnée de mort."), null);
        toggle(30, Material.IRON_SWORD, "Un kill rachète une mort", "minorant.kill-removes-death", true,
                List.of("<gray>Tuer un autre joueur retire 1 mort", "<gray>au tueur (jamais en dessous de 0)."), null);
        toggle(32, Material.EXPERIENCE_BOTTLE, "Mises à jour sans redémarrage", "updater.hot-reload", true,
                List.of("<gray>Une nouvelle version de XSMP s'installe", "<gray>toute seule en 1 seconde, sans redémarrer",
                        "<gray>le serveur. Sinon : au prochain redémarrage."), null);
        toggle(34, Material.DIAMOND_ORE, "Alertes TopLuck (x-ray)", "topluck.alerts", true,
                List.of("<gray>Préviens les admins (et Discord) quand", "<gray>un joueur trouve beaucoup trop de", "<gray>minerais rares (/xsmp topluck)."), null);

        set(38, Items.item(Material.CHEST, "<gold><bold>Coffres de mort ▸",
                        "<gray>Zone de sécurité, délai pour retrouver", "<gray>le coffre, pertes d'objets...", "", "<yellow>▸ Clic pour ouvrir"),
                click -> navigate(new DeathChestMenu(plugin, viewer, 0)));
        toggle(42, Material.PAINTING, "Logo dans la liste des serveurs", "access.motd.icon", true,
                List.of("<gray>Icône du serveur à côté du MOTD dans", "<gray>la liste des serveurs Minecraft.",
                        "<gray>Image : <white>" + plugin.serverIcon().source(),
                        "<dark_gray>Ta propre image : plugins/XSMP/server-icon.png", "<dark_gray>puis /xsmp reload."), null);

        set(36, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new CategoryMenu(plugin, viewer, CategoryMenu.Category.SETTINGS)));
        set(40, Items.item(Material.BOOK, "<yellow><bold>Réglages",
                "<gray>Tout est enregistré dans config.yml.", "<gray>Les textes (tab list, messages) se", "<gray>modifient directement dans ce fichier."));
    }

    /** "05:00", "5:00", "5h", "4h30", "4" → heure. */
    static LocalTime parseTime(String input) {
        String s = input.trim().toLowerCase().replace('h', ':');
        if (s.endsWith(":")) {
            s = s + "00";
        }
        if (!s.contains(":")) {
            s = s + ":00";
        }
        String[] parts = s.split(":");
        try {
            return LocalTime.of(Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim()));
        } catch (RuntimeException e) {
            return null;
        }
    }
}
