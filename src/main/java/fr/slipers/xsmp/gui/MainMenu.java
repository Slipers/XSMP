package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.access.AccessManager;
import fr.slipers.xsmp.command.PlayerCommands;
import fr.slipers.xsmp.data.Whitelist;
import fr.slipers.xsmp.feature.DeathTracker;
import fr.slipers.xsmp.feature.MobCaps;
import fr.slipers.xsmp.feature.Protection;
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
 * Panneau principal /xsmp, sur deux pages :
 * 1. Serveur (ouverture, horaires, whitelist, rappels, redémarrage, mises à jour, réglages)
 * 2. Joueurs & monde (commandes, morts, TopLuck, Discord, connexion & arrêt, mobs, coffres, vocabulaire)
 */
public final class MainMenu extends Menu {

    public static final int PAGES = 2;
    /** Page « Joueurs & monde » (les sous-menus de cette page y reviennent). */
    public static final int PAGE_PLAYERS = 1;

    private final int page;

    public MainMenu(XSMPPlugin plugin, Player viewer) {
        this(plugin, viewer, 0);
    }

    public MainMenu(XSMPPlugin plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.page = Math.max(0, Math.min(PAGES - 1, page));
    }

    @Override
    protected int rows() {
        return 5;
    }

    @Override
    protected String title() {
        return "<gradient:#ff9a3c:#ff5e62><bold>XSMP</bold></gradient> <dark_gray>• "
                + (page == PAGE_PLAYERS ? "Joueurs & monde" : "Administration") + " (" + (page + 1) + "/" + PAGES + ")";
    }

    @Override
    protected void build() {
        if (page == PAGE_PLAYERS) {
            buildPlayers();
            set(36, Items.item(Material.ARROW, "<gray>◀ Page précédente", "<dark_gray>Serveur : ouverture, horaires,", "<dark_gray>whitelist, redémarrage, réglages..."),
                    click -> navigate(new MainMenu(plugin, viewer, 0)));
        } else {
            buildServer();
            set(44, Items.item(Material.ARROW, "<gray>Page suivante ▶", "<dark_gray>Joueurs & monde : commandes, morts,", "<dark_gray>TopLuck, Discord, connexion, mobs, coffres..."),
                    click -> navigate(new MainMenu(plugin, viewer, PAGE_PLAYERS)));
        }
        set(40, Items.item(Material.BARRIER, "<red>Fermer"), click -> closeLater());
    }

    // ───────────────────────────── Page 1 : serveur ─────────────────────────────

    private void buildServer() {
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
            restartLore.add("<gray>compte à rebours.");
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
        set(29, Items.item(Material.RESPAWN_ANCHOR, "<gold><bold>Redémarrer le serveur", restartLore), click -> {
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
        boolean hot = updater.hotReloadEnabled();
        List<String> updateLore = new ArrayList<>();
        updateLore.add("<gray>Version installée : <white>v" + updater.currentVersion());
        if (updater.pendingVersion() != null) {
            updateLore.add("<green>v" + updater.pendingVersion() + " téléchargée"
                    + (hot ? ", installation sans redémarrage" : ", installée au prochain redémarrage"));
        }
        updateLore.add("<gray>Installation automatique à chaud : " + (hot ? "<green>activée" : "<red>désactivée") + " <dark_gray>(Réglages)");
        updateLore.add("");
        updateLore.add("<yellow>▸ Clic : chercher et installer une mise à jour");
        set(31, Items.item(Material.EXPERIENCE_BOTTLE, "<light_purple><bold>Mises à jour", updateLore), click -> {
            closeLater();
            Bukkit.getScheduler().runTask(plugin, () -> viewer.performCommand("xsmp reload"));
        });

        // ── Réglages ──
        set(33, Items.item(Material.COMPARATOR, "<gray><bold>Réglages",
                        "<gray>Redémarrage chaque nuit, sauvegardes,", "<gray>monde figé, mentions, tab list...", "", "<yellow>▸ Clic pour ouvrir"),
                click -> navigate(new SettingsMenu(plugin, viewer)));
    }

    // ───────────────────────────── Page 2 : joueurs & monde ─────────────────────────────

    private void buildPlayers() {
        set(4, Items.item(Material.PLAYER_HEAD, "<gold><bold>Joueurs & monde",
                "<gray>Commandes, morts, anti x-ray, Discord,", "<gray>connexion & arrêt, mobs, coffres de mort,", "<gray>jeu de vocabulaire."));

        // ── Commandes joueurs ──
        List<String> cmdLore = new ArrayList<>();
        cmdLore.add("<gray>Active ou désactive les commandes des joueurs :");
        for (PlayerCommands.Entry e : plugin.commands().entries()) {
            boolean enabled = plugin.commands().isEnabled(e);
            cmdLore.add((enabled ? "<green>  ✔ " : "<red>  ✖ ") + "/" + e.id());
        }
        cmdLore.add("");
        cmdLore.add("<yellow>▸ Clic pour gérer les commandes");
        set(19, Items.item(Material.COMMAND_BLOCK, "<aqua><bold>Commandes", cmdLore),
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
        set(21, Items.item(Material.WITHER_SKELETON_SKULL, "<#b87dff><bold>Morts & Minorant", deathLore),
                click -> navigate(new DeathsMenu(plugin, viewer, 0)));

        // ── TopLuck (anti x-ray) ──
        set(23, Items.item(Material.DIAMOND_ORE, "<#ff7a59><bold>TopLuck",
                        "<gray>Anti x-ray : repère les joueurs qui", "<gray>creusent droit vers les minerais cachés", "<gray>(miner dans les grottes ne compte pas).", "",
                        "<yellow>▸ Clic pour ouvrir"),
                click -> navigate(new TopLuckMenu(plugin, viewer)));

        // ── Discord ──
        List<String> discordLore = new ArrayList<>();
        discordLore.add("<gray>Notifications envoyées sur ton salon Discord");
        discordLore.add("<gray>(connexions, morts, ouverture, redémarrages...).");
        discordLore.add("");
        discordLore.add(plugin.discord().isEnabled() ? "<green>● Activé"
                : plugin.discord().isConfigured() ? "<red>● Désactivé" : "<red>● Aucun lien de webhook");
        discordLore.add("");
        discordLore.add("<yellow>▸ Clic pour régler");
        set(25, Items.item(Material.GLOW_ITEM_FRAME, "<#5865F2><bold>Discord", discordLore),
                click -> navigate(new DiscordMenu(plugin, viewer)));

        // ── Connexion & arrêt ──
        Protection protection = plugin.protection();
        set(28, Items.item(Material.TOTEM_OF_UNDYING, "<#ffd23f><bold>Connexion & arrêt",
                        "<gray>Invincible avant l'arrêt du serveur", "<gray>et à chaque connexion, résumé de", "<gray>survie dans le chat.", "",
                        "<gray>Avant l'arrêt : " + (protection.shutdownEnabled() ? "<green>" + protection.shutdownSeconds() + " s" : "<red>désactivé"),
                        "<gray>À la connexion : " + (protection.joinEnabled() ? "<green>" + protection.joinSeconds() + " s" : "<red>désactivé"),
                        "<gray>Résumé de survie : " + (protection.joinStatsEnabled() ? "<green>" + (protection.joinStatsPublic() ? "pour tous" : "pour le joueur") : "<red>désactivé"),
                        "", "<yellow>▸ Clic pour régler"),
                click -> navigate(new ProtectionMenu(plugin, viewer)));

        // ── Mobs ──
        MobCaps mobs = plugin.mobs();
        int passive = mobs.percent(MobCaps.Kind.PASSIVE);
        int hostile = mobs.percent(MobCaps.Kind.HOSTILE);
        set(30, Items.item(Material.ZOMBIE_HEAD, "<green><bold>Apparition des mobs",
                        "<gray>Plus ou moins de mobs dans le monde,", "<gray>en % du nombre normal.", "",
                        "<gray>Passifs : " + MobCaps.coloredPercent(passive),
                        "<gray>Agressifs : " + MobCaps.coloredPercent(hostile), "",
                        "<yellow>▸ Clic pour régler"),
                click -> navigate(new MobsMenu(plugin, viewer)));

        // ── Coffres de mort ──
        fr.slipers.xsmp.feature.DeathChests deathChests = plugin.deathChests();
        int waiting = deathChests.all().size();
        set(32, Items.item(Material.CHEST, "<gold><bold>Coffres de mort",
                        "<gray>À la mort, le stuff est rangé dans un", "<gray>coffre qui se vide si on tarde trop.", "",
                        deathChests.enabled() ? "<green>● Activé" : "<red>● Désactivé",
                        "<gray>Zone : <white>" + deathChests.radiusChunks() + " chunks</white> <dark_gray>• <gray>Délai : <white>" + deathChests.graceMinutes() + " min",
                        "<gray>En attente : <white>" + waiting + " coffre" + (waiting > 1 ? "s" : ""), "",
                        "<yellow>▸ Clic pour régler"),
                click -> navigate(new DeathChestMenu(plugin, viewer, 0)));

        // ── Jeu de vocabulaire ──
        fr.slipers.xsmp.feature.VocabQuiz vocab = plugin.vocab();
        String holder = vocab.tagHolderName();
        set(34, Items.item(Material.WRITABLE_BOOK, "<#7fe7ff><bold>✎ Vocabulaire",
                        "<gray>Toutes les X minutes, des mots français", "<gray>à traduire en anglais dans le chat :", "<gray>le plus rapide gagne.", "",
                        vocab.enabled() ? "<green>● Activé" : "<red>● Désactivé",
                        "<gray>Toutes les <white>" + vocab.intervalMinutes() + " min</white> <dark_gray>• <white>" + vocab.wordCount() + " mot" + (vocab.wordCount() > 1 ? "s" : ""),
                        "<gray>Liste : <white>" + Text.escape(vocab.activeListName()),
                        "<gray>Polyglotte : <white>" + (holder == null ? "personne" : Text.escape(holder)), "",
                        "<yellow>▸ Clic pour régler"),
                click -> navigate(new VocabMenu(plugin, viewer)));
    }
}
