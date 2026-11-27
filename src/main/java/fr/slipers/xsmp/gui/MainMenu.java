package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.access.AccessManager;
import fr.slipers.xsmp.command.PlayerCommands;
import fr.slipers.xsmp.data.Whitelist;
import fr.slipers.xsmp.feature.DeathTracker;
import fr.slipers.xsmp.schedule.AccessMode;
import fr.slipers.xsmp.schedule.OpenWindow;
import fr.slipers.xsmp.update.Updater;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * Panneau principal /xsmp.
 */
public final class MainMenu extends Menu {

    public MainMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected int rows() {
        return 5;
    }

    @Override
    protected String title() {
        return "<gradient:#ff9a3c:#ff5e62><bold>XSMP</bold></gradient> <dark_gray>• Administration";
    }

    @Override
    protected void build() {
        AccessManager access = plugin.access();
        boolean open = access.isOpen();

        // ── État ──
        List<String> statusLore = new ArrayList<>();
        statusLore.add("");
        statusLore.addAll(access.statusLines());
        statusLore.add("");
        statusLore.add("<dark_gray>Heure du serveur : " + Durations.formatAbsolute(access.now()));
        set(4, Items.glow(Items.item(open ? Material.LIME_CONCRETE : Material.RED_CONCRETE,
                open ? "<green><bold>● SERVEUR OUVERT" : "<red><bold>● SERVEUR FERMÉ", statusLore)));

        // ── Horaires ──
        List<String> scheduleLore = new ArrayList<>();
        scheduleLore.add("<gray>Créneaux où le serveur est ouvert à tous :");
        List<OpenWindow> windows = plugin.data().schedule().windows();
        if (windows.isEmpty()) {
            scheduleLore.add("<red>  Aucun créneau (fermé en permanence en mode planning)");
        }
        for (OpenWindow w : windows.subList(0, Math.min(6, windows.size()))) {
            scheduleLore.add("<dark_gray>  • <green>" + w.start().display() + "</green> <gray>→</gray> <red>" + w.end().display());
        }
        if (windows.size() > 6) {
            scheduleLore.add("<dark_gray>  ... et " + (windows.size() - 6) + " autre(s)");
        }
        scheduleLore.add("");
        scheduleLore.add("<yellow>▸ Clic pour modifier les horaires");
        set(19, Items.item(Material.CLOCK, "<gold><bold>Horaires d'ouverture", scheduleLore),
                click -> navigate(new ScheduleMenu(plugin, viewer)));

        // ── Mode ──
        AccessMode mode = access.mode();
        List<String> modeLore = new ArrayList<>();
        modeLore.add("<gray>Comment le serveur décide s'il est ouvert :");
        modeLore.add("");
        for (AccessMode m : AccessMode.values()) {
            boolean current = m == mode;
            modeLore.add((current ? "<white>▶ " : "<dark_gray>  ") + "<" + m.color() + ">" + m.label() + (current ? "</" + m.color() + "> <white>◀" : ""));
        }
        modeLore.add("");
        modeLore.add("<dark_gray>Planning : ouvert pendant les créneaux.");
        modeLore.add("<dark_gray>Toujours ouvert / Fermé : planning ignoré.");
        modeLore.add("");
        modeLore.add("<yellow>▸ Clic gauche : mode suivant");
        modeLore.add("<yellow>▸ Clic droit : mode précédent");
        Material modeIcon = switch (mode) {
            case AUTO -> Material.REPEATER;
            case OPEN -> Material.LIME_DYE;
            case CLOSED -> Material.RED_DYE;
        };
        set(21, Items.item(modeIcon, "<aqua><bold>Mode d'accès : <" + mode.color() + ">" + mode.label(), modeLore), click -> {
            AccessMode next = click.isRightClick() ? mode.previous() : mode.next();
            access.setMode(next);
            Text.send(viewer, "<prefix><gray>Mode d'accès : <" + next.color() + ">" + next.label() + "</" + next.color() + ">.");
            if (access.isUnplannedClosing()) {
                Text.send(viewer, "<prefix><yellow>Les joueurs hors whitelist seront déconnectés dans "
                        + plugin.getConfig().getLong("access.unplanned-close-delay", 15) + " secondes.");
            }
            refresh();
        });

        // ── Whitelist ──
        List<Whitelist.Entry> entries = plugin.data().whitelist().entries();
        List<String> wlLore = new ArrayList<>();
        wlLore.add("<gray>Joueurs autorisés quand le serveur est fermé.");
        wlLore.add("<gray>Total : <white>" + entries.size() + " joueur(s)");
        for (Whitelist.Entry e : entries.subList(0, Math.min(8, entries.size()))) {
            wlLore.add("<dark_gray>  • <white>" + Text.escape(e.name()));
        }
        if (entries.size() > 8) {
            wlLore.add("<dark_gray>  ... et " + (entries.size() - 8) + " autre(s)");
        }
        if (plugin.getConfig().getBoolean("access.ops-bypass", true)) {
            wlLore.add("<dark_gray>Les ops ont toujours accès.");
        }
        wlLore.add("");
        wlLore.add("<yellow>▸ Clic pour gérer la whitelist");
        set(23, Items.item(Material.NAME_TAG, "<green><bold>Whitelist", wlLore),
                click -> navigate(new WhitelistMenu(plugin, viewer, 0)));

        // ── Rappels ──
        List<String> remLore = new ArrayList<>();
        remLore.add("<gray>Messages envoyés avant la fermeture :");
        List<Integer> reminders = plugin.data().reminders();
        if (reminders.isEmpty()) {
            remLore.add("<red>  Aucun rappel");
        }
        for (int r : reminders) {
            remLore.add("<dark_gray>  • <white>" + Durations.formatLong(r) + " avant");
        }
        int countdown = plugin.data().countdown();
        remLore.add("<gray>Compte à rebours final : <white>" + (countdown > 0 ? countdown + " s" : "désactivé"));
        remLore.add("");
        remLore.add("<yellow>▸ Clic pour modifier les rappels");
        set(25, Items.item(Material.BELL, "<yellow><bold>Rappels de fermeture", remLore),
                click -> navigate(new RemindersMenu(plugin, viewer)));

        // ── Redémarrage ──
        List<String> restartLore = new ArrayList<>();
        if (plugin.restart().isScheduled()) {
            restartLore.add("<gold>Redémarrage prévu dans " + Durations.formatLong(plugin.restart().remainingSeconds()));
            restartLore.add("");
            restartLore.add("<red>▸ Clic : annuler le redémarrage");
        } else {
            restartLore.add("<gray>Redémarre proprement le serveur avec un");
            restartLore.add("<gray>compte à rebours (et installe les mises à jour).");
            java.time.LocalTime daily = plugin.restart().dailyTime();
            if (daily != null) {
                restartLore.add("<gray>Automatique chaque nuit à <white>" + daily + "</white> <dark_gray>(Réglages)");
            }
            restartLore.add("");
            restartLore.add("<yellow>▸ Clic gauche : dans 1 minute");
            restartLore.add("<yellow>▸ Clic droit : dans 5 minutes");
            restartLore.add("<yellow>▸ Shift + clic : dans 10 secondes");
            restartLore.add("<dark_gray>Ou : /xsmp restart \\<temps>");
        }
        set(28, Items.item(Material.RESPAWN_ANCHOR, "<gold><bold>Redémarrer le serveur", restartLore), click -> {
            if (plugin.restart().isScheduled()) {
                plugin.restart().cancel();
            } else {
                long seconds = click.isShiftClick() ? 10 : click.isRightClick() ? 300 : 60;
                plugin.restart().schedule(seconds, viewer);
            }
            closeLater();
        });

        // ── Mise à jour ──
        Updater updater = plugin.updater();
        List<String> updateLore = new ArrayList<>();
        updateLore.add("<gray>Version installée : <white>v" + updater.currentVersion());
        if (updater.pendingVersion() != null) {
            updateLore.add("<green>v" + updater.pendingVersion() + " téléchargée, installée au prochain redémarrage");
        }
        updateLore.add("");
        updateLore.add("<yellow>▸ Clic : chercher et télécharger une mise à jour");
        set(34, Items.item(Material.EXPERIENCE_BOTTLE, "<light_purple><bold>Mises à jour", updateLore), click -> {
            closeLater();
            Bukkit.getScheduler().runTask(plugin, () -> viewer.performCommand("xsmp reload"));
        });

        // ── Commandes joueurs ──
        List<String> cmdLore = new ArrayList<>();
        cmdLore.add("<gray>Active ou désactive les commandes des joueurs :");
        for (PlayerCommands.Entry e : plugin.commands().entries()) {
            boolean enabled = plugin.commands().isEnabled(e);
            cmdLore.add((enabled ? "<green>  ✔ " : "<red>  ✖ ") + "/" + e.id());
        }
        cmdLore.add("");
        cmdLore.add("<yellow>▸ Clic pour gérer les commandes");
        set(30, Items.item(Material.COMMAND_BLOCK, "<aqua><bold>Commandes", cmdLore),
                click -> navigate(new CommandsMenu(plugin, viewer)));

        // ── Morts & Minorant ──
        List<String> deathLore = new ArrayList<>();
        deathLore.add("<gray>Le joueur avec le plus de morts porte");
        deathLore.add("<gray>le badge <#b87dff>Minorant</#b87dff>.");
        deathLore.add("");
        List<DeathTracker.Row> top = plugin.deaths().leaderboard();
        if (top.isEmpty()) {
            deathLore.add("<dark_gray>  Aucune mort pour l'instant");
        }
        for (int i = 0; i < Math.min(5, top.size()); i++) {
            DeathTracker.Row row = top.get(i);
            deathLore.add((i == 0 ? "<#b87dff>  ☠ " : "<dark_gray>  • <white>") + Text.escape(row.name()) + " <gray>— " + DeathTracker.label(row.deaths()));
        }
        deathLore.add("");
        deathLore.add("<yellow>▸ Clic pour modifier les compteurs");
        set(32, Items.item(Material.WITHER_SKELETON_SKULL, "<#b87dff><bold>Morts & Minorant", deathLore),
                click -> navigate(new DeathsMenu(plugin, viewer, 0)));

        // ── Discord ──
        List<String> discordLore = new ArrayList<>();
        discordLore.add("<gray>Notifications envoyées sur ton salon Discord");
        discordLore.add("<gray>(connexions, morts, ouverture, redémarrages...).");
        discordLore.add("");
        discordLore.add(plugin.discord().isEnabled() ? "<green>● Activé"
                : plugin.discord().isConfigured() ? "<red>● Désactivé" : "<red>● Aucun lien de webhook");
        discordLore.add("");
        discordLore.add("<yellow>▸ Clic pour régler");
        set(38, Items.item(Material.GLOW_ITEM_FRAME, "<#5865F2><bold>Discord", discordLore),
                click -> navigate(new DiscordMenu(plugin, viewer)));

        set(40, Items.item(Material.BARRIER, "<red>Fermer"), click -> closeLater());

        // ── Réglages ──
        set(42, Items.item(Material.COMPARATOR, "<gray><bold>Réglages",
                        "<gray>Redémarrage chaque nuit, sauvegardes,", "<gray>monde figé, mentions, tab list...", "", "<yellow>▸ Clic pour ouvrir"),
                click -> navigate(new SettingsMenu(plugin, viewer)));
    }
}
