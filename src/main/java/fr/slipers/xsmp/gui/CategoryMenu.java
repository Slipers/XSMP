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
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * Une grande catégorie du panneau /xsmp (menu vanilla) : ses boutons mènent aux sous-menus.
 */
public final class CategoryMenu extends Screen {

    public enum Category {
        SERVER("Serveur", Material.BEACON, "#ffb347"),
        APPLICATIONS("Candidatures & factions", Material.WRITABLE_BOOK, ApplicationManager.PINK),
        PLAYERS("Joueurs", Material.PLAYER_HEAD, "#7fe7ff"),
        WORLD("Monde", Material.GRASS_BLOCK, "#7bed9f"),
        GAMES("Mini-jeux", Material.EXPERIENCE_BOTTLE, "#b87dff"),
        SETTINGS("Réglages", Material.COMPARATOR, "#c8d6e5");

        final String label;
        final Material material;
        final String color;

        Category(String label, Material material, String color) {
            this.label = label;
            this.material = material;
            this.color = color;
        }

        public String label() {
            return label;
        }

        public Material material() {
            return material;
        }

        public Icon icon() {
            return Icon.of(material);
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
    protected String title() {
        return "<gradient:#ffb347:#ff5e62><bold>XSMP</bold></gradient> <dark_gray>• <" + category.color + ">" + category.label;
    }

    @Override
    protected Screen back() {
        return new MainMenu(plugin, viewer);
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
    }

    private void header(String... lines) {
        text(lines);
    }

    // ───────────────────────────── Serveur ─────────────────────────────

    private void buildServer() {
        AccessManager access = plugin.access();
        boolean open = access.isOpen();

        List<String> lines = access.statusLines();
        header((open ? "<green><bold>● Ouvert</bold>" : "<red><bold>● Fermé</bold>") + " <dark_gray>• " + (lines.size() > 1 ? lines.get(1) : lines.getFirst()));

        // ── Horaires ──
        List<String> scheduleTip = new ArrayList<>();
        scheduleTip.add("<gray>Créneaux où le serveur est ouvert à tous :");
        List<OpenWindow> windows = plugin.data().schedule().windows();
        if (windows.isEmpty()) {
            scheduleTip.add("<red>  Aucun créneau (fermé en permanence en mode planning)");
        }
        for (OpenWindow w : windows.subList(0, Math.min(6, windows.size()))) {
            scheduleTip.add("<dark_gray>  • <green>" + w.start().display() + "</green> <gray>→</gray> <red>" + w.end().display());
        }
        if (windows.size() > 6) {
            scheduleTip.add("<dark_gray>  ... et " + (windows.size() - 6) + " autre(s)");
        }
        scheduleTip.add("");
        scheduleTip.add("<yellow>▸ Clic pour modifier les horaires");
        button(Icon.of(Material.CLOCK), "<gold>Horaires d'ouverture", scheduleTip, () -> new ScheduleMenu(plugin, viewer).open());

        // ── Mode ──
        AccessMode mode = access.mode();
        List<String> modeTip = new ArrayList<>();
        modeTip.add("<gray>Comment le serveur décide s'il est ouvert :");
        modeTip.add("");
        for (AccessMode m : AccessMode.values()) {
            boolean current = m == mode;
            modeTip.add((current ? "<white>▶ " : "<dark_gray>  ") + "<" + m.color() + ">" + m.label() + (current ? "</" + m.color() + "> <white>◀" : ""));
        }
        modeTip.add("");
        modeTip.add("<dark_gray>Planning : ouvert pendant les créneaux.");
        modeTip.add("<dark_gray>Toujours ouvert / Fermé : planning ignoré.");
        modeTip.add("<dark_gray>Vacances : ouvert jusqu'à " + fr.slipers.xsmp.util.Durations.formatDate(access.holidaysEnd(), access.now()) + ",");
        modeTip.add("<dark_gray>puis planning (date : Horaires d'ouverture).");
        modeTip.add("");
        modeTip.add("<yellow>▸ Clic : mode suivant");
        Material modeIcon = switch (mode) {
            case AUTO -> Material.REPEATER;
            case OPEN -> Material.LIME_DYE;
            case CLOSED -> Material.RED_DYE;
            case HOLIDAYS -> Material.SNOW_BLOCK;
        };
        button(Icon.of(modeIcon), "<aqua>Mode : <" + mode.color() + ">" + mode.label(), modeTip, () -> {
            AccessMode next = mode.next();
            if (next == AccessMode.HOLIDAYS) {
                access.startHolidays(null);
            } else {
                access.setMode(next);
            }
            Text.send(viewer, "<prefix><gray>Mode d'accès : <" + next.color() + ">" + next.label() + "</" + next.color() + ">.");
            if (access.isUnplannedClosing()) {
                Text.send(viewer, "<prefix><yellow>Les joueurs hors whitelist seront déconnectés dans "
                        + plugin.getConfig().getLong("access.unplanned-close-delay", 15) + " secondes.");
            }
            refresh();
        });

        // ── Whitelist ──
        List<Whitelist.Entry> entries = plugin.data().whitelist().entries();
        List<String> wlTip = new ArrayList<>();
        wlTip.add("<gray>Joueurs autorisés quand le serveur est fermé.");
        wlTip.add("<gray>Total : <white>" + entries.size() + " joueur(s)");
        for (Whitelist.Entry e : entries.subList(0, Math.min(8, entries.size()))) {
            wlTip.add("<dark_gray>  • <white>" + Text.escape(e.name()));
        }
        if (entries.size() > 8) {
            wlTip.add("<dark_gray>  ... et " + (entries.size() - 8) + " autre(s)");
        }
        if (plugin.getConfig().getBoolean("access.ops-bypass", true)) {
            wlTip.add("<dark_gray>Les ops ont toujours accès.");
        }
        wlTip.add("");
        wlTip.add("<yellow>▸ Clic pour gérer la whitelist");
        button(Icon.of(Material.NAME_TAG), "<green>Whitelist des horaires", wlTip, () -> new WhitelistMenu(plugin, viewer, 0).open());

        // ── Rappels ──
        List<String> remTip = new ArrayList<>();
        remTip.add("<gray>Messages envoyés avant la fermeture :");
        List<Integer> reminders = plugin.data().reminders();
        if (reminders.isEmpty()) {
            remTip.add("<red>  Aucun rappel");
        }
        for (int r : reminders) {
            remTip.add("<dark_gray>  • <white>" + Durations.formatLong(r) + " avant");
        }
        int countdown = plugin.data().countdown();
        remTip.add("<gray>Compte à rebours final : <white>" + (countdown > 0 ? countdown + " s" : "désactivé"));
        remTip.add("");
        remTip.add("<yellow>▸ Clic pour modifier les rappels");
        button(Icon.of(Material.BELL), "<yellow>Rappels de fermeture", remTip, () -> new RemindersMenu(plugin, viewer).open());

        // ── Redémarrage ──
        if (plugin.restart().isScheduled()) {
            button(Icon.of(Material.RESPAWN_ANCHOR), "<red>Annuler le redémarrage", List.of(
                    "<gold>Redémarrage prévu dans " + Durations.formatLong(plugin.restart().remainingSeconds()),
                    "", "<red>▸ Clic : annuler"), () -> {
                plugin.restart().cancel();
                refresh();
            });
        } else {
            List<String> restartTip = new ArrayList<>();
            restartTip.add("<gray>Redémarre proprement le serveur avec un");
            restartTip.add("<gray>compte à rebours.");
            java.time.LocalTime daily = plugin.restart().dailyTime();
            if (daily != null) {
                restartTip.add("<gray>Automatique chaque nuit à <white>" + daily + "</white> <dark_gray>(Réglages)");
                if (plugin.restart().dailyOnlyWhenOpen()) {
                    restartTip.add("<dark_gray>Seulement si le serveur est ouvert.");
                }
            }
            restartTip.add("");
            restartTip.add("<yellow>▸ Clic : choisir le délai");
            restartTip.add("<dark_gray>Ou : /xsmp restart \\<temps>");
            button(Icon.of(Material.RESPAWN_ANCHOR), "<gold>Redémarrer", restartTip, () -> new RestartScreen().open());
        }

        // ── Mise à jour ──
        Updater updater = plugin.updater();
        boolean hot = updater.hotReloadEnabled();
        List<String> updateTip = new ArrayList<>();
        updateTip.add("<gray>Version installée : <white>v" + updater.currentVersion());
        if (updater.pendingVersion() != null) {
            updateTip.add("<green>v" + updater.pendingVersion() + " téléchargée"
                    + (hot ? ", installation sans redémarrage" : ", installée au prochain redémarrage"));
        }
        updateTip.add("<gray>Installation automatique à chaud : " + (hot ? "<green>activée" : "<red>désactivée") + " <dark_gray>(Réglages)");
        updateTip.add("");
        updateTip.add("<yellow>▸ Clic : chercher et installer une mise à jour");
        button(Icon.of(Material.EXPERIENCE_BOTTLE), "<light_purple>Mises à jour", updateTip, () -> {
            close();
            Bukkit.getScheduler().runTask(plugin, () -> viewer.performCommand("xsmp reload"));
        });

        // ── Performances ──
        button(Icon.of(Material.REDSTONE), "<#ff7a59>Performances & RAM", List.of(
                "<gray>Mémoire utilisée, distance de vue,", "<gray>nettoyage des objets au sol, mondes", "<gray>vides déchargés...",
                "", "<gray>RAM : " + plugin.performance().usageLabel(), "", "<yellow>▸ Clic pour ouvrir"),
                () -> new PerformanceMenu(plugin, viewer).open());
    }

    /** Choix du délai d'un redémarrage manuel. */
    private final class RestartScreen extends Screen {
        RestartScreen() {
            super(CategoryMenu.this.plugin, CategoryMenu.this.viewer);
        }

        @Override
        protected String title() {
            return "<gold><bold>Redémarrer le serveur";
        }

        @Override
        protected Screen back() {
            return new CategoryMenu(plugin, viewer, Category.SERVER);
        }

        @Override
        protected void build() {
            text("<gray>Un compte à rebours est annoncé aux joueurs,", "<gray>puis le serveur redémarre proprement.");
            for (long seconds : new long[]{10, 60, 300, 900}) {
                button(Icon.of(Material.CLOCK), "<white>Dans " + Durations.formatLong(seconds), () -> {
                    plugin.restart().schedule(seconds, viewer);
                    close();
                });
            }
        }
    }

    // ───────────────────────────── Candidatures & factions ─────────────────────────────

    private void buildApplications() {
        ApplicationManager apps = plugin.applications();
        int pending = apps.pending().size();
        boolean on = apps.enabled();
        header(on ? "<green>● Candidatures activées <dark_gray>• <gray>" + pending + " en attente"
                : "<red>● Désactivées <dark_gray>• <gray>" + (apps.ready() ? "active-les dans Réglages" : "crée d'abord le formulaire, puis active-les dans Réglages"));

        List<String> listTip = new ArrayList<>();
        listTip.add(pending == 0 ? "<gray>Aucune candidature en attente." : "<white>" + pending + " candidature" + (pending > 1 ? "s" : "") + " en attente !");
        for (var a : apps.pending().subList(0, Math.min(5, pending))) {
            listTip.add("<dark_gray>  • <white>" + Text.escape(a.name()) + " <dark_gray>#" + a.number() + " <" + a.stage().color() + ">" + a.stage().shortLabel());
        }
        listTip.add("");
        listTip.add("<gray>Lis les réponses, accepte (avec une faction)");
        listTip.add("<gray>ou refuse avec un motif.");
        listTip.add("");
        listTip.add("<yellow>▸ Clic pour ouvrir");
        button(Icon.of(pending > 0 ? Material.WRITABLE_BOOK : Material.BOOK),
                "<" + ApplicationManager.PINK + ">En attente" + (pending > 0 ? " <white>(" + pending + ")" : ""), listTip,
                () -> new ApplicationsMenu(plugin, viewer, ApplicationsMenu.Filter.PENDING, 0).open());

        int questions = apps.questions().size();
        button(Icon.of(Material.BOOK), "<" + ApplicationManager.BLUE + ">Formulaire", List.of(
                "<gray>Les questions posées aux candidats :", "<gray>réponse libre, oui/non, choix multiple,", "<gray>règlement à lire en livre.", "",
                questions == 0 ? "<gold>Vide : à créer avant d'activer" : "<gray>Questions : <white>" + questions, "",
                questions == 0 ? "<yellow>▸ Clic pour créer le formulaire" : "<yellow>▸ Clic pour modifier"),
                () -> new FormMenu(plugin, viewer).open());

        List<Faction> factions = apps.factions();
        List<String> factionTip = new ArrayList<>();
        factionTip.add("<gray>Tag coloré, point d'apparition, chat de faction.");
        factionTip.add("");
        if (factions.isEmpty()) {
            factionTip.add("<dark_gray>Aucune faction pour l'instant.");
        }
        for (Faction f : factions.subList(0, Math.min(6, factions.size()))) {
            factionTip.add("<dark_gray>  • " + f.tag() + " <gray>" + apps.members(f).size() + " membre(s)");
        }
        factionTip.add("");
        factionTip.add("<yellow>▸ Clic pour gérer les factions");
        button(Icon.of(factions.isEmpty() ? Material.WHITE_BANNER : factions.getFirst().banner()),
                "<" + ApplicationManager.GREEN + ">Factions", factionTip, () -> new FactionsMenu(plugin, viewer).open());

        var claims = plugin.claims();
        int claimRequests = claims.requests().size();
        button(Icon.of(claimRequests > 0 ? Material.NETHER_STAR : Material.GREEN_BANNER),
                "<#7bed9f>Claims" + (claimRequests > 0 ? " <white>(" + claimRequests + ")" : ""), List.of(
                "<gray>Territoires des factions : demandes", "<gray>à valider, crédits, chunks, réglages.", "",
                claims.enabled() ? "<green>● Activés" : "<red>● Désactivés",
                claimRequests == 0 ? "<gray>Aucune demande en attente." : "<white>" + claimRequests + " demande(s) en attente !",
                "<gray>Chunks claimés : <white>" + claims.totalChunks(), "", "<yellow>▸ Clic pour ouvrir"),
                () -> new ClaimsAdminMenu(plugin, viewer).open());

        button(Icon.of(Material.COMPARATOR), "<white>Réglages", List.of(
                "<gray>Activation, salle d'attente, messages,", "<gray>notifications, accueil, délais de refus.", "",
                on ? "<green>● Activées" : "<red>● Désactivées", "", "<yellow>▸ Clic pour régler"),
                () -> new ApplicationSettingsMenu(plugin, viewer).open());
        button(Icon.of(Material.BOOKSHELF), "<gold>Historique", List.of(
                "<gray>Toutes les candidatures : acceptées,", "<gray>refusées (avec motif et délai)...", "", "<yellow>▸ Clic pour ouvrir"),
                () -> new ApplicationsMenu(plugin, viewer, ApplicationsMenu.Filter.ALL, 0).open());
        button(Icon.of(Material.MAP), "<" + ApplicationManager.BLUE + ">Éditeur web", List.of(
                "<gray>Modifie le formulaire et les réglages", "<gray>des candidatures sur un site, avec un", "<gray>aperçu en direct.",
                "", "<yellow>▸ Clic : recevoir le lien dans le chat", "<dark_gray>Ou : /xsmp web"), () -> {
            close();
            plugin.webEditor().open(viewer);
        });
    }

    // ───────────────────────────── Joueurs ─────────────────────────────

    private void buildPlayers() {
        header("<gray>Commandes, morts et Minorant, anti x-ray.");

        List<String> cmdTip = new ArrayList<>();
        cmdTip.add("<gray>Active ou désactive les commandes des joueurs :");
        for (PlayerCommands.Entry e : plugin.commands().entries()) {
            boolean enabled = plugin.commands().isEnabled(e);
            cmdTip.add((enabled ? "<green>  ✔ " : "<red>  ✖ ") + "/" + e.id());
        }
        cmdTip.add("");
        cmdTip.add("<yellow>▸ Clic pour gérer les commandes");
        button(Icon.of(Material.COMMAND_BLOCK), "<aqua>Commandes", cmdTip, () -> new CommandsMenu(plugin, viewer).open());

        List<String> deathTip = new ArrayList<>();
        deathTip.add("<gray>Le joueur avec le plus de morts porte");
        deathTip.add("<gray>le badge <#b87dff>Minorant</#b87dff>.");
        deathTip.add("");
        List<DeathTracker.Row> top = plugin.deaths().leaderboard();
        if (top.isEmpty()) {
            deathTip.add("<dark_gray>  Aucune mort pour l'instant");
        }
        for (int i = 0; i < Math.min(5, top.size()); i++) {
            DeathTracker.Row row = top.get(i);
            deathTip.add((i == 0 ? "<#b87dff>  ☠ " : "<dark_gray>  • <white>") + Text.escape(row.name()) + " <gray>— " + DeathTracker.label(row.deaths()));
        }
        deathTip.add("");
        deathTip.add("<yellow>▸ Clic pour modifier les compteurs");
        button(Icon.of(Material.WITHER_SKELETON_SKULL), "<#b87dff>Morts & Minorant", deathTip, () -> new DeathsMenu(plugin, viewer, 0).open());

        button(Icon.of(Material.DIAMOND_ORE), "<#ff7a59>TopLuck", List.of(
                "<gray>Anti x-ray : repère les joueurs qui", "<gray>creusent droit vers les minerais cachés", "<gray>(miner dans les grottes ne compte pas).", "",
                "<yellow>▸ Clic pour ouvrir"), () -> new TopLuckMenu(plugin, viewer).open());

        button(Icon.of(Material.SPYGLASS), "<white>Joueurs connectés", List.of(
                "<gray>Liste des joueurs en ligne : position,", "<gray>vie, temps de jeu, inventaire...", "", "<yellow>▸ Clic pour ouvrir"),
                () -> new OnlinePlayersMenu(plugin, viewer).open());

        if (viewer.hasPermission("xsmp.invsee")) {
            button(Icon.of(Material.CHEST_MINECART), "<gold>Inventaires", List.of(
                    "<gray>L'inventaire complet d'un joueur connecté :", "<gray>voir, modifier, copier sur soi, vider.", "",
                    "<gray>Commande : <white>/inv", "", "<yellow>▸ Clic pour choisir un joueur"),
                    () -> new InventoriesMenu(plugin, viewer, this).open());
        }

        button(Icon.of(Material.ARMOR_STAND), "<#7bed9f>Paramètres des joueurs", List.of(
                "<gray>Ce que les joueurs peuvent régler eux-", "<gray>mêmes avec <white>/parametres</white>.", "", "<yellow>▸ Clic pour voir ton menu"),
                () -> new PlayerSettingsMenu(plugin, viewer, this).open());

        var homes = plugin.homes();
        button(Icon.of(Material.RED_BED), "<#ffd27f>Homes", List.of(
                "<gray>/home, /sethome, /delhome, /homes :", "<gray>réservés à la permission <white>xsmp.home</white>",
                "<gray>(les admins l'ont d'office).", "",
                "<gray>Homes posés : <white>" + homes.total() + " <dark_gray>(" + homes.owners().size() + " joueur(s))",
                "<gray>Par joueur : <white>" + homes.max() + " <dark_gray>• <gray>délai : <white>" + homes.delay() + " s",
                "", "<yellow>▸ Clic pour gérer les homes"), () -> new HomesAdminMenu(plugin, viewer, 0).open());
    }

    // ───────────────────────────── Monde ─────────────────────────────

    private void buildWorld() {
        header("<gray>Invincibilité, apparition des mobs, coffres de mort.");

        Protection protection = plugin.protection();
        button(Icon.of(Material.TOTEM_OF_UNDYING), "<#ffd23f>Connexion & arrêt", List.of(
                "<gray>Invincible avant l'arrêt du serveur", "<gray>et à chaque connexion.", "",
                "<gray>Avant l'arrêt : " + (protection.shutdownEnabled() ? "<green>" + protection.shutdownSeconds() + " s" : "<red>désactivé"),
                "<gray>À la connexion : " + (protection.joinEnabled() ? "<green>" + protection.joinSeconds() + " s" : "<red>désactivé"),
                "", "<yellow>▸ Clic pour régler"), () -> new ProtectionMenu(plugin, viewer).open());

        MobCaps mobs = plugin.mobs();
        button(Icon.of(Material.ZOMBIE_HEAD), "<green>Apparition des mobs", List.of(
                "<gray>Plus ou moins de mobs dans le monde,", "<gray>en % du nombre normal.", "",
                "<gray>Passifs : " + MobCaps.coloredPercent(mobs.percent(MobCaps.Kind.PASSIVE)),
                "<gray>Agressifs : " + MobCaps.coloredPercent(mobs.percent(MobCaps.Kind.HOSTILE)),
                "<gray>XP de l'élevage : <white>" + mobs.breedingXpPercent() + " %", "",
                "<yellow>▸ Clic pour régler"), () -> new MobsMenu(plugin, viewer).open());

        DeathChests deathChests = plugin.deathChests();
        int waiting = deathChests.all().size();
        button(Icon.of(Material.CHEST), "<gold>Coffres de mort", List.of(
                "<gray>À la mort, le stuff est rangé dans un", "<gray>coffre qui se vide si on tarde trop.", "",
                deathChests.enabled() ? "<green>● Activé" : "<red>● Désactivé",
                "<gray>Zone : <white>" + deathChests.radiusChunks() + " chunks</white> <dark_gray>• <gray>Délai : <white>" + deathChests.graceMinutes() + " min",
                "<gray>En attente : <white>" + waiting + " coffre" + (waiting > 1 ? "s" : ""),
                "<gray>Anti-déco combat : " + (plugin.combat().enabled() ? "<green>activé <dark_gray>(" + plugin.combat().seconds() + " s)" : "<red>désactivé"), "",
                "<yellow>▸ Clic pour régler"), () -> new DeathChestMenu(plugin, viewer, 0).open());
    }

    // ───────────────────────────── Mini-jeux ─────────────────────────────

    private void buildGames() {
        header("<gray>Les petits jeux qui animent le chat.");

        VocabQuiz vocab = plugin.vocab();
        String holder = vocab.tagHolderName();
        button(Icon.of(Material.WRITABLE_BOOK), "<#7fe7ff>Vocabulaire", List.of(
                "<gray>Toutes les X minutes, des mots français", "<gray>à traduire en anglais dans le chat :", "<gray>le plus rapide gagne.", "",
                vocab.enabled() ? "<green>● Activé" : "<red>● Désactivé",
                "<gray>Toutes les <white>" + vocab.intervalMinutes() + " min</white> <dark_gray>• <white>" + vocab.wordCount() + " mot" + (vocab.wordCount() > 1 ? "s" : ""),
                "<gray>Liste : <white>" + Text.escape(vocab.activeListName()),
                "<gray>Polyglotte (record) : <white>" + (holder == null ? "personne" : Text.escape(holder)), "",
                "<yellow>▸ Clic pour régler"), () -> new VocabMenu(plugin, viewer).open());
    }

    // ───────────────────────────── Réglages ─────────────────────────────

    private void buildSettings() {
        header("<gray>Discord, redémarrage de nuit, sauvegardes, chat...");

        List<String> discordTip = new ArrayList<>();
        discordTip.add("<gray>Notifications envoyées sur ton salon Discord");
        discordTip.add("<gray>(connexions, morts, ouverture, redémarrages...).");
        discordTip.add("");
        discordTip.add(plugin.discord().isEnabled() ? "<green>● Activé"
                : plugin.discord().isConfigured() ? "<red>● Désactivé" : "<red>● Aucun lien de webhook");
        discordTip.add("");
        discordTip.add("<yellow>▸ Clic pour régler");
        button(Icon.of(Material.GLOW_ITEM_FRAME), "<#5865F2>Discord", discordTip, () -> new DiscordMenu(plugin, viewer).open());

        button(Icon.of(Material.COMPARATOR), "<white>Réglages généraux", List.of(
                "<gray>Redémarrage chaque nuit, sauvegardes,", "<gray>monde figé, mentions, tab list, logo...", "", "<yellow>▸ Clic pour ouvrir"),
                () -> new SettingsMenu(plugin, viewer).open());

        button(Icon.of(Material.FILLED_MAP), "<#7fe7ff>Carte web", List.of(
                "<gray>Une carte façon Dynmap pour chaque", "<gray>joueur, avec seulement ce qu'il a exploré.",
                "", plugin.map().enabled() ? (plugin.map().running() ? "<green>● En ligne" : "<gold>● Erreur") : "<red>● Désactivée",
                "", "<yellow>▸ Clic pour régler"),
                () -> new MapMenu(plugin, viewer).open());
    }
}
