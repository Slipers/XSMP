package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.access.AccessManager;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.apply.Faction;
import fr.slipers.xsmp.command.PlayerCommands;
import fr.slipers.xsmp.data.Whitelist;
import fr.slipers.xsmp.feature.DeathChests;
import fr.slipers.xsmp.feature.DeathTracker;
import fr.slipers.xsmp.feature.MobCaps;
import fr.slipers.xsmp.feature.Protection;
import fr.slipers.xsmp.feature.VocabQuiz;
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
 * Une grande catégorie du panneau /xsmp : ses boutons mènent aux sous-menus.
 */
public final class CategoryMenu extends Menu {

    public enum Category {
        SERVER("Serveur", Material.BEACON, "#ffb347"),
        APPLICATIONS("Candidatures & factions", Material.WRITABLE_BOOK, ApplicationManager.PINK),
        PLAYERS("Joueurs", Material.PLAYER_HEAD, "#7fe7ff"),
        WORLD("Monde", Material.GRASS_BLOCK, "#7bed9f"),
        GAMES("Mini-jeux", Material.EXPERIENCE_BOTTLE, "#b87dff"),
        SETTINGS("Réglages", Material.COMPARATOR, "#c8d6e5");

        final String label;
        final Material icon;
        final String color;

        Category(String label, Material icon, String color) {
            this.label = label;
            this.icon = icon;
            this.color = color;
        }

        public String label() {
            return label;
        }

        public Material icon() {
            return icon;
        }

        public String color() {
            return color;
        }
    }

    private final Category category;

    public CategoryMenu(XSMPPlugin plugin, Player viewer, Category category) {
        super(plugin, viewer);
        this.category = category;
    }

    @Override
    protected int rows() {
        return 5;
    }

    @Override
    protected String title() {
        return "<gradient:#ff9a3c:#ff5e62><bold>XSMP</bold></gradient> <dark_gray>• <" + category.color + ">" + category.label;
    }

    @Override
    protected Menu copy() {
        return new CategoryMenu(plugin, viewer, category);
    }

    @Override
    protected void build() {
        switch (category) {
            case SERVER -> buildServer();
            case APPLICATIONS -> buildApplications();
            case PLAYERS -> buildPlayers();
            case WORLD -> buildWorld();
            case GAMES -> buildGames();
            case SETTINGS -> buildSettings();
        }
        set(36, Items.item(Material.ARROW, "<gray>◀ Retour", "<dark_gray>Toutes les catégories"), click -> navigate(new MainMenu(plugin, viewer)));
        set(44, Items.item(Material.BARRIER, "<red>Fermer"), click -> closeLater());
    }

    private void header(String... lore) {
        String name = "<" + category.color + "><bold>" + category.label;
        set(4, Items.glow(category.icon == Material.PLAYER_HEAD
                ? Items.head(viewer.getUniqueId(), viewer.getName(), name, List.of(lore))
                : Items.item(category.icon, name, lore)));
    }

    // ───────────────────────────── Serveur ─────────────────────────────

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
        set(20, Items.item(Material.CLOCK, "<gold><bold>Horaires d'ouverture", scheduleLore),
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
        set(22, Items.item(modeIcon, "<aqua><bold>Mode d'accès : <" + mode.color() + ">" + mode.label(), modeLore), click -> {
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
        set(24, Items.item(Material.NAME_TAG, "<green><bold>Whitelist des horaires", wlLore),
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
        set(29, Items.item(Material.BELL, "<yellow><bold>Rappels de fermeture", remLore),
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
        set(31, Items.item(Material.RESPAWN_ANCHOR, "<gold><bold>Redémarrer le serveur", restartLore), click -> {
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
        set(33, Items.item(Material.EXPERIENCE_BOTTLE, "<light_purple><bold>Mises à jour", updateLore), click -> {
            closeLater();
            Bukkit.getScheduler().runTask(plugin, () -> viewer.performCommand("xsmp reload"));
        });
    }

    // ───────────────────────────── Candidatures & factions ─────────────────────────────

    private void buildApplications() {
        ApplicationManager apps = plugin.applications();
        int pending = apps.pending().size();
        boolean on = apps.enabled();
        List<String> headerLore = new ArrayList<>(List.of("<gray>Whitelist sélective : les nouveaux joueurs", "<gray>répondent à un formulaire dans le chat,",
                "<gray>tu acceptes ou refuses leur candidature.", ""));
        if (on) {
            headerLore.add("<green>● Candidatures activées");
        } else {
            headerLore.add("<red>● Candidatures désactivées");
            headerLore.add("");
            headerLore.add("<gold>Pour les activer :");
            headerLore.add((apps.ready() ? "<dark_gray><st>" : "<white>") + "  1. Crée les questions du formulaire");
            headerLore.add("<white>  2. Active-les dans Réglages");
        }
        header(headerLore.toArray(String[]::new));

        List<String> listLore = new ArrayList<>();
        listLore.add(pending == 0 ? "<gray>Aucune candidature en attente." : "<white>" + pending + " candidature" + (pending > 1 ? "s" : "") + " en attente !");
        for (var a : apps.pending().subList(0, Math.min(5, pending))) {
            listLore.add("<dark_gray>  • <white>" + Text.escape(a.name()) + " <dark_gray>#" + a.number() + " <" + a.stage().color() + ">" + a.stage().shortLabel());
        }
        listLore.add("");
        listLore.add("<gray>Lis les réponses, accepte (avec une faction)");
        listLore.add("<gray>ou refuse avec un motif.");
        listLore.add("");
        listLore.add("<yellow>▸ Clic pour ouvrir");
        var list = Items.amount(Items.item(pending > 0 ? Material.WRITABLE_BOOK : Material.BOOK,
                "<" + ApplicationManager.PINK + "><bold>Candidatures en attente" + (pending > 0 ? " <white>(" + pending + ")" : ""), listLore), Math.max(1, pending));
        set(20, pending > 0 ? Items.glow(list) : list, click -> navigate(new ApplicationsMenu(plugin, viewer, ApplicationsMenu.Filter.PENDING, 0)));

        int questions = apps.questions().size();
        var form = Items.amount(Items.item(Material.BOOK, "<" + ApplicationManager.BLUE + "><bold>Formulaire",
                        "<gray>Les questions posées aux candidats :", "<gray>réponse libre, oui/non, choix multiple,", "<gray>règlement à lire en livre.", "",
                        questions == 0 ? "<gold>Vide : à créer avant d'activer" : "<gray>Questions : <white>" + questions, "",
                        questions == 0 ? "<yellow>▸ Clic pour créer le formulaire" : "<yellow>▸ Clic pour modifier"), Math.max(1, questions));
        set(22, form, click -> navigate(new FormMenu(plugin, viewer)));

        List<Faction> factions = apps.factions();
        List<String> factionLore = new ArrayList<>();
        factionLore.add("<gray>Tag coloré, point d'apparition, chat de faction.");
        factionLore.add("");
        if (factions.isEmpty()) {
            factionLore.add("<dark_gray>Aucune faction pour l'instant.");
        }
        for (Faction f : factions.subList(0, Math.min(6, factions.size()))) {
            factionLore.add("<dark_gray>  • " + f.tag() + " <gray>" + apps.members(f).size() + " membre(s)");
        }
        factionLore.add("");
        factionLore.add("<yellow>▸ Clic pour gérer les factions");
        set(24, Items.item(factions.isEmpty() ? Material.WHITE_BANNER : factions.getFirst().banner(), "<" + ApplicationManager.GREEN + "><bold>Factions", factionLore),
                click -> navigate(new FactionsMenu(plugin, viewer)));

        set(30, Items.item(Material.COMPARATOR, "<white><bold>Réglages des candidatures",
                        "<gray>Activation, salle d'attente, messages,", "<gray>notifications, accueil, délais de refus.", "",
                        on ? "<green>● Activées" : "<red>● Désactivées", "", "<yellow>▸ Clic pour régler"),
                click -> navigate(new ApplicationSettingsMenu(plugin, viewer)));
        set(32, Items.item(Material.BOOKSHELF, "<gold><bold>Historique",
                        "<gray>Toutes les candidatures : acceptées,", "<gray>refusées (avec motif et délai)...", "", "<yellow>▸ Clic pour ouvrir"),
                click -> navigate(new ApplicationsMenu(plugin, viewer, ApplicationsMenu.Filter.ALL, 0)));
        set(40, fr.slipers.xsmp.web.WebEditor.button(), click -> {
            closeLater();
            plugin.webEditor().open(viewer);
        });
    }

    // ───────────────────────────── Joueurs ─────────────────────────────

    private void buildPlayers() {
        header("<gray>Commandes des joueurs, morts et badge", "<gray>Minorant, anti x-ray.");

        List<String> cmdLore = new ArrayList<>();
        cmdLore.add("<gray>Active ou désactive les commandes des joueurs :");
        for (PlayerCommands.Entry e : plugin.commands().entries()) {
            boolean enabled = plugin.commands().isEnabled(e);
            cmdLore.add((enabled ? "<green>  ✔ " : "<red>  ✖ ") + "/" + e.id());
        }
        cmdLore.add("");
        cmdLore.add("<yellow>▸ Clic pour gérer les commandes");
        set(20, Items.item(Material.COMMAND_BLOCK, "<aqua><bold>Commandes", cmdLore),
                click -> navigate(new CommandsMenu(plugin, viewer)));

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
        set(22, Items.item(Material.WITHER_SKELETON_SKULL, "<#b87dff><bold>Morts & Minorant", deathLore),
                click -> navigate(new DeathsMenu(plugin, viewer, 0)));

        set(24, Items.item(Material.DIAMOND_ORE, "<#ff7a59><bold>TopLuck",
                        "<gray>Anti x-ray : repère les joueurs qui", "<gray>creusent droit vers les minerais cachés", "<gray>(miner dans les grottes ne compte pas).", "",
                        "<yellow>▸ Clic pour ouvrir"),
                click -> navigate(new TopLuckMenu(plugin, viewer)));
    }

    // ───────────────────────────── Monde ─────────────────────────────

    private void buildWorld() {
        header("<gray>Invincibilité à la connexion et à l'arrêt,", "<gray>apparition des mobs, coffres de mort.");

        Protection protection = plugin.protection();
        set(20, Items.item(Material.TOTEM_OF_UNDYING, "<#ffd23f><bold>Connexion & arrêt",
                        "<gray>Invincible avant l'arrêt du serveur", "<gray>et à chaque connexion, résumé de", "<gray>survie dans le chat.", "",
                        "<gray>Avant l'arrêt : " + (protection.shutdownEnabled() ? "<green>" + protection.shutdownSeconds() + " s" : "<red>désactivé"),
                        "<gray>À la connexion : " + (protection.joinEnabled() ? "<green>" + protection.joinSeconds() + " s" : "<red>désactivé"),
                        "<gray>Résumé de survie : " + (protection.joinStatsEnabled() ? "<green>" + (protection.joinStatsPublic() ? "pour tous" : "pour le joueur") : "<red>désactivé"),
                        "", "<yellow>▸ Clic pour régler"),
                click -> navigate(new ProtectionMenu(plugin, viewer)));

        MobCaps mobs = plugin.mobs();
        set(22, Items.item(Material.ZOMBIE_HEAD, "<green><bold>Apparition des mobs",
                        "<gray>Plus ou moins de mobs dans le monde,", "<gray>en % du nombre normal.", "",
                        "<gray>Passifs : " + MobCaps.coloredPercent(mobs.percent(MobCaps.Kind.PASSIVE)),
                        "<gray>Agressifs : " + MobCaps.coloredPercent(mobs.percent(MobCaps.Kind.HOSTILE)), "",
                        "<yellow>▸ Clic pour régler"),
                click -> navigate(new MobsMenu(plugin, viewer)));

        DeathChests deathChests = plugin.deathChests();
        int waiting = deathChests.all().size();
        set(24, Items.item(Material.CHEST, "<gold><bold>Coffres de mort",
                        "<gray>À la mort, le stuff est rangé dans un", "<gray>coffre qui se vide si on tarde trop.", "",
                        deathChests.enabled() ? "<green>● Activé" : "<red>● Désactivé",
                        "<gray>Zone : <white>" + deathChests.radiusChunks() + " chunks</white> <dark_gray>• <gray>Délai : <white>" + deathChests.graceMinutes() + " min",
                        "<gray>En attente : <white>" + waiting + " coffre" + (waiting > 1 ? "s" : ""), "",
                        "<yellow>▸ Clic pour régler"),
                click -> navigate(new DeathChestMenu(plugin, viewer, 0)));
    }

    // ───────────────────────────── Mini-jeux ─────────────────────────────

    private void buildGames() {
        header("<gray>Les petits jeux qui animent le chat.");

        VocabQuiz vocab = plugin.vocab();
        String holder = vocab.tagHolderName();
        set(22, Items.item(Material.WRITABLE_BOOK, "<#7fe7ff><bold>✎ Vocabulaire",
                        "<gray>Toutes les X minutes, des mots français", "<gray>à traduire en anglais dans le chat :", "<gray>le plus rapide gagne.", "",
                        vocab.enabled() ? "<green>● Activé" : "<red>● Désactivé",
                        "<gray>Toutes les <white>" + vocab.intervalMinutes() + " min</white> <dark_gray>• <white>" + vocab.wordCount() + " mot" + (vocab.wordCount() > 1 ? "s" : ""),
                        "<gray>Liste : <white>" + Text.escape(vocab.activeListName()),
                        "<gray>Polyglotte (record) : <white>" + (holder == null ? "personne" : Text.escape(holder)), "",
                        "<yellow>▸ Clic pour régler"),
                click -> navigate(new VocabMenu(plugin, viewer)));
    }

    // ───────────────────────────── Réglages ─────────────────────────────

    private void buildSettings() {
        header("<gray>Discord, redémarrage de nuit, sauvegardes,", "<gray>chat, tab list, logo du serveur...");

        List<String> discordLore = new ArrayList<>();
        discordLore.add("<gray>Notifications envoyées sur ton salon Discord");
        discordLore.add("<gray>(connexions, morts, ouverture, redémarrages...).");
        discordLore.add("");
        discordLore.add(plugin.discord().isEnabled() ? "<green>● Activé"
                : plugin.discord().isConfigured() ? "<red>● Désactivé" : "<red>● Aucun lien de webhook");
        discordLore.add("");
        discordLore.add("<yellow>▸ Clic pour régler");
        set(21, Items.item(Material.GLOW_ITEM_FRAME, "<#5865F2><bold>Discord", discordLore),
                click -> navigate(new DiscordMenu(plugin, viewer)));

        set(23, Items.item(Material.COMPARATOR, "<white><bold>Réglages généraux",
                        "<gray>Redémarrage chaque nuit, sauvegardes,", "<gray>monde figé, mentions, tab list, logo...", "", "<yellow>▸ Clic pour ouvrir"),
                click -> navigate(new SettingsMenu(plugin, viewer)));
    }
}
