package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.backup.BackupManager;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Réglages du serveur (menu vanilla) : redémarrage chaque nuit, sauvegardes, monde figé, mentions, tab list,
 * Minorant, coordonnées de mort, kills, mises à jour à chaud, alertes TopLuck, logo. Enregistré dans config.yml.
 */
public final class SettingsMenu extends Screen {

    public SettingsMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return "<gradient:#ffb347:#ff5e62><bold>Réglages du serveur</bold></gradient>";
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.SETTINGS);
    }

    @Override
    protected void build() {
        text("<gray>Tout est enregistré dans config.yml. Les textes (tab list,",
                "<gray>messages) se modifient directement dans ce fichier.");

        // ── Redémarrage chaque nuit ──
        String time = plugin.getConfig().getString("restart.daily.time", "05:00");
        long warning = plugin.getConfig().getLong("restart.daily.warning-minutes", 10);
        configToggle(Icon.of(Material.CLOCK), "<white>Redémarrage de nuit", "restart.daily.enabled", true, List.of(
                "<gray>Redémarre le serveur chaque nuit à <white>" + Text.escape(time),
                "<gray>(prévenu " + warning + " min avant, sauvegarde", "<gray>et mises à jour)."), null);
        List<String> openTip = new ArrayList<>(List.of("<gray>Serveur fermé à cette heure-là : pas de", "<gray>redémarrage, on attend une nuit où il", "<gray>est ouvert."));
        if (plugin.restart().dailyTime() != null && plugin.restart().nextDaily() == null) {
            openTip.add("<red>⚠ Avec tes horaires, il est toujours fermé");
            openTip.add("<red>à " + Text.escape(time) + " : il ne redémarrera jamais seul.");
        }
        configToggle(Icon.of(Material.OAK_DOOR), "<white>Seulement si ouvert", "restart.daily.only-when-open", true, openTip, null);
        button(Icon.of(Material.DAYLIGHT_DETECTOR), "<white>Heure : <aqua>" + Text.escape(time), List.of(
                "<gray>À quelle heure redémarrer chaque nuit.", "", "<yellow>▸ Clic pour changer"),
                () -> askText("Heure du redémarrage", List.of("<gray>À quelle heure redémarrer chaque nuit ?", "<dark_gray>Exemples : 05:00, 4h30, 6h"),
                        time, 5, 1, input -> {
                            LocalTime parsed = parseTime(input);
                            if (parsed == null) {
                                return "Heure invalide : écris par exemple 05:00 ou 4h30.";
                            }
                            String value = String.format("%02d:%02d", parsed.getHour(), parsed.getMinute());
                            saveConfig("restart.daily.time", value);
                            saveConfig("restart.daily.enabled", true);
                            new SettingsMenu(plugin, viewer).done("Le serveur redémarrera chaque nuit à <white>" + value + "</white>.");
                            return null;
                        }));

        // ── Sauvegardes ──
        configToggle(Icon.of(Material.CHEST), "<white>Sauvegarde à la fermeture", "backup.on-close", true,
                List.of("<gray>Sauvegarde les mondes (.zip) quand le", "<gray>serveur ferme au public."), null);
        configToggle(Icon.of(Material.ENDER_CHEST), "<white>Sauvegarde avant redémarrage", "backup.before-restart", true,
                List.of("<gray>Sauvegarde les mondes juste avant", "<gray>chaque redémarrage (dont celui de la nuit)."), null);
        BackupManager backups = plugin.backups();
        List<Path> existing = backups.list();
        List<String> backupTip = new ArrayList<>();
        backupTip.add("<gray>Dossier : <white>" + Text.escape(plugin.getConfig().getString("backup.folder", "backups")) + "/");
        backupTip.add("");
        if (existing.isEmpty()) {
            backupTip.add("<dark_gray>Aucune sauvegarde pour l'instant");
        }
        for (Path p : existing.subList(0, Math.min(4, existing.size()))) {
            long size;
            try {
                size = Files.size(p);
            } catch (java.io.IOException e) {
                size = 0;
            }
            backupTip.add("<dark_gray>• <gray>" + Text.escape(p.getFileName().toString()) + " <dark_gray>(" + BackupManager.human(size) + ")");
        }
        backupTip.add("");
        backupTip.add(backups.isRunning() ? "<gold>Sauvegarde en cours..." : "<yellow>▸ Clic : sauvegarder maintenant");
        button(Icon.of(Material.WRITABLE_BOOK), backups.isRunning() ? "<gold>Sauvegarde en cours..." : "<aqua>Sauvegarder maintenant", backupTip, () -> {
            if (backups.isRunning()) {
                fail("Une sauvegarde est déjà en cours.");
                return;
            }
            close();
            Text.send(viewer, "<prefix><gray>Sauvegarde des mondes lancée, tu seras prévenu à la fin.");
            backups.backup("manuelle");
        });
        configNumber(Icon.of(Material.BOOKSHELF), "<white>Sauvegardes gardées", List.of("<gray>Les plus anciennes sont supprimées."),
                "backup.keep", 5, 1, 50, 1, "", null);

        // ── Monde figé ──
        configToggle(Icon.of(Material.BLUE_ICE), "<white>Monde figé si fermé", "access.freeze-when-closed", true,
                List.of("<gray>Quand le planning ferme le serveur, le monde", "<gray>est figé : le temps ne passe plus et rien",
                        "<gray>ne pousse. On peut toujours se connecter", "<gray>(whitelist). Il repart à la réouverture."),
                () -> plugin.access().updateFreeze());

        // ── Chat / affichage ──
        configToggle(Icon.of(Material.LIME_DYE), "<white>Annoncer les connexions", "chat.join-quit-messages", false,
                List.of("<gray>Le chat dit qui arrive et qui part. Coupé :", "<gray>seule la première venue d'un nouveau", "<gray>joueur est annoncée.",
                        "<dark_gray>Sur Discord : Réglages -> Discord."), null);
        configToggle(Icon.of(Material.BELL), "<white>Mentions @pseudo", "chat.mentions", true,
                List.of("<gray>Écrire <white>@pseudo</white> dans le chat met le", "<gray>pseudo en valeur et fait sonner le joueur."), null);
        configToggle(Icon.of(Material.PAINTING), "<white>Tab list", "tablist.enabled", true,
                List.of("<gray>Textes en haut et en bas de la liste des", "<gray>joueurs (modifiables dans config.yml)."),
                () -> plugin.tablist().updateAll());
        configToggle(Icon.of(Material.WITHER_SKELETON_SKULL), "<white>Tag Minorant", "minorant.enabled", true,
                List.of("<gray>Le joueur avec le plus de morts porte", "<gray>le badge <#b87dff>Minorant</#b87dff>."),
                () -> plugin.ranks().refreshAll());

        // ── Morts / mises à jour / anti x-ray ──
        configToggle(Icon.of(Material.RECOVERY_COMPASS), "<white>Coordonnées de mort", "death-coords.enabled", true,
                List.of("<gray>Le joueur reçoit en privé les coordonnées", "<gray>de sa mort, et les retrouve avec /mort."), null);
        configToggle(Icon.of(Material.IRON_SWORD), "<white>Un kill rachète une mort", "minorant.kill-removes-death", true,
                List.of("<gray>Tuer un autre joueur retire 1 mort", "<gray>au tueur (jamais en dessous de 0)."), null);
        configToggle(Icon.of(Material.EXPERIENCE_BOTTLE), "<white>Mises à jour à chaud", "updater.hot-reload", true,
                List.of("<gray>Une nouvelle version de XSMP s'installe", "<gray>toute seule en 1 seconde, sans redémarrer",
                        "<gray>le serveur. Sinon : au prochain redémarrage."), null);
        configToggle(Icon.of(Material.DIAMOND_ORE), "<white>Alertes TopLuck", "topluck.alerts", true,
                List.of("<gray>Préviens les admins (et Discord) quand", "<gray>un joueur trouve beaucoup trop de", "<gray>minerais rares (anti x-ray)."), null);
        configToggle(Icon.of(Material.ITEM_FRAME), "<white>Logo du serveur", "access.motd.icon", true,
                List.of("<gray>Icône à côté du MOTD dans la liste", "<gray>des serveurs Minecraft.",
                        "<gray>Image : <white>" + Text.escape(plugin.serverIcon().source()),
                        "<dark_gray>Ta propre image : plugins/XSMP/server-icon.png", "<dark_gray>puis /xsmp reload."), null);
        button(Icon.of(Material.CHEST), "<gold>Coffres de mort ▸", List.of("<gray>Zone de sécurité, délai pour retrouver", "<gray>le coffre, pertes d'objets..."),
                () -> new DeathChestMenu(plugin, viewer, 0).open());
        button(Icon.of(Material.SPRUCE_SAPLING), (plugin.christmas().active() ? "<red>★ " : "<white>") + "Thème de Noël ▸", List.of(
                "<gray>Couleurs de Noël, neige, cadeau du jour,", "<gray>vœux du 25 décembre et du Nouvel An.",
                plugin.christmas().active() ? "<green>● En place en ce moment" : "<dark_gray>○ Pas en place en ce moment"),
                () -> new ChristmasMenu(plugin, viewer).open());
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
