package fr.slipers.xsmp;

import fr.slipers.xsmp.access.AccessListener;
import fr.slipers.xsmp.access.AccessManager;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.command.ApplicationCommand;
import fr.slipers.xsmp.access.ServerIcon;
import fr.slipers.xsmp.backup.BackupManager;
import fr.slipers.xsmp.chat.ChatListener;
import fr.slipers.xsmp.command.PlayerCommands;
import fr.slipers.xsmp.command.XsmpCommand;
import fr.slipers.xsmp.data.DataStore;
import fr.slipers.xsmp.discord.DiscordEvent;
import fr.slipers.xsmp.discord.DiscordEvent;
import fr.slipers.xsmp.discord.DiscordNotifier;
import fr.slipers.xsmp.feature.AdminPickup;
import fr.slipers.xsmp.feature.AfkManager;
import fr.slipers.xsmp.feature.DeathListener;
import fr.slipers.xsmp.feature.DeathTracker;
import fr.slipers.xsmp.feature.TabListManager;
import fr.slipers.xsmp.feature.DeathChests;
import fr.slipers.xsmp.feature.MobCaps;
import fr.slipers.xsmp.feature.CheatCheck;
import fr.slipers.xsmp.feature.Protection;
import fr.slipers.xsmp.feature.TopLuck;
import fr.slipers.xsmp.feature.VanishManager;
import fr.slipers.xsmp.feature.VocabQuiz;
import fr.slipers.xsmp.pack.ResourcePackManager;
import fr.slipers.xsmp.rank.RankManager;
import fr.slipers.xsmp.restart.RestartManager;
import fr.slipers.xsmp.update.HotSwap;
import fr.slipers.xsmp.update.Updater;
import fr.slipers.xsmp.util.Text;
import fr.slipers.xsmp.web.WebEditor;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.configuration.Configuration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;

/**
 * XSMP : horaires d'ouverture + whitelist, redémarrages propres, mises à jour GitHub, rangs, chat et petits outils SMP.
 */
public final class XSMPPlugin extends JavaPlugin {

    private DataStore data;
    private AccessManager access;
    private RestartManager restart;
    private Updater updater;
    private ResourcePackManager pack;
    private DeathTracker deaths;
    private RankManager ranks;
    private AfkManager afk;
    private PlayerCommands commands;
    private DiscordNotifier discord;
    private BackupManager backups;
    private TabListManager tablist;
    private TopLuck topLuck;
    private MobCaps mobs;
    private DeathChests deathChests;
    private fr.slipers.xsmp.feature.CombatTag combat;
    private VanishManager vanish;
    private fr.slipers.xsmp.feature.Disguises disguises;
    private Protection protection;
    private CheatCheck cheatCheck;
    private ServerIcon serverIcon;
    private VocabQuiz vocab;
    private ApplicationManager applications;
    private fr.slipers.xsmp.apply.RulesConsent rules;
    private AdminPickup pickup;
    private WebEditor webEditor;
    private fr.slipers.xsmp.feature.PlayerSettings settings;
    private fr.slipers.xsmp.gui.WorldMenus worldMenus;
    private fr.slipers.xsmp.social.Friends friends;
    private fr.slipers.xsmp.social.PrivateMessages messages;
    private fr.slipers.xsmp.profile.ProfileManager profiles;
    private fr.slipers.xsmp.inventory.InventoryManager inventories;
    private fr.slipers.xsmp.home.HomeManager homes;
    private fr.slipers.xsmp.feature.Performance performance;
    private fr.slipers.xsmp.feature.FlightView flightView;
    private fr.slipers.xsmp.feature.ChunkLimit chunkLimit;
    private fr.slipers.xsmp.feature.Christmas christmas;
    private fr.slipers.xsmp.map.ExploredMap map;
    private fr.slipers.xsmp.claim.ClaimManager claims;
    private fr.slipers.xsmp.claim.GeometerCompass compass;
    private fr.slipers.xsmp.claim.Ritual ritual;
    private boolean hotSwapping;
    private fr.slipers.xsmp.net.Network.Mode mode;
    private fr.slipers.xsmp.net.Network network;
    private fr.slipers.xsmp.lobby.Lobby lobby;
    private fr.slipers.xsmp.duel.Duels duels;
    private fr.slipers.xsmp.minigame.MiniGames miniGames;
    private fr.slipers.xsmp.duel.Stakes stakes;
    private fr.slipers.xsmp.cosmetic.Cosmetics cosmetics;
    private fr.slipers.xsmp.relic.Relics relics;
    private fr.slipers.xsmp.dungeon.Dungeons dungeons;
    private fr.slipers.xsmp.doom.Doom doom;
    private fr.slipers.xsmp.museum.Museum museum;
    private fr.slipers.xsmp.cosmetic.Emotes emotes;
    private fr.slipers.xsmp.faction.Factions factions;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        addMissingConfigKeys();
        Text.init(this);
        mode = resolveMode();
        if (mode == null) {
            waitForMode(); // premier lancement : lobby ou survie ?
            return;
        }
        enableAll();
    }

    private void enableAll() {
        boolean smp = mode == fr.slipers.xsmp.net.Network.Mode.SURVIVAL;
        // Installation à chaud : état laissé par l'ancienne version (voir HotSwap)
        String hotFrom = System.getProperty(HotSwap.PROP_FROM);
        String hotError = System.getProperty(HotSwap.PROP_ERROR);
        String hotPack = System.getProperty(HotSwap.PROP_PACK);
        boolean hotFrozen = Boolean.parseBoolean(System.getProperty(HotSwap.PROP_FROZEN));
        System.clearProperty(HotSwap.PROP_ERROR);
        System.clearProperty(HotSwap.PROP_PACK);
        System.clearProperty(HotSwap.PROP_FROZEN);

        data = new DataStore(this);
        data.load();
        network = new fr.slipers.xsmp.net.Network(this, mode);
        network.start();
        discord = new DiscordNotifier(this);
        quietJoinsOnce();
        cleanupEvery10Once();
        duelMapsOnce();
        duelBot15Once();
        ritualTiersOnce();
        discord.start();
        backups = new BackupManager(this);
        access = new AccessManager(this);
        updater = new Updater(this);
        restart = new RestartManager(this);
        pack = new ResourcePackManager(this);
        deaths = new DeathTracker(this);
        ranks = new RankManager(this);
        afk = new AfkManager(this);
        friends = new fr.slipers.xsmp.social.Friends(this);
        friends.load();
        messages = new fr.slipers.xsmp.social.PrivateMessages(this);
        duels = new fr.slipers.xsmp.duel.Duels(this);
        miniGames = new fr.slipers.xsmp.minigame.MiniGames(this);
        // Au SMP : les mises ; au lobby : la fenêtre de mise du kit « SMP » (sur des copies)
        stakes = new fr.slipers.xsmp.duel.Stakes(this);
        cosmetics = new fr.slipers.xsmp.cosmetic.Cosmetics(this);
        commands = new PlayerCommands(this);
        tablist = new TabListManager(this);
        vanish = new VanishManager(this);
        disguises = new fr.slipers.xsmp.feature.Disguises(this);
        protection = new Protection(this);
        cheatCheck = new CheatCheck(this);
        christmas = new fr.slipers.xsmp.feature.Christmas(this);
        serverIcon = new ServerIcon(this);
        serverIcon.load();
        topLuck = new TopLuck(this);
        topLuck.load();
        mobs = new MobCaps(this);
        deathChests = new DeathChests(this);
        combat = new fr.slipers.xsmp.feature.CombatTag(this);
        vocab = new VocabQuiz(this);
        vocab.load();
        applications = new ApplicationManager(this);
        applications.load();
        rules = new fr.slipers.xsmp.apply.RulesConsent(this);
        rules.load();
        pickup = new AdminPickup(this);
        webEditor = new WebEditor(this);
        settings = new fr.slipers.xsmp.feature.PlayerSettings(this);
        worldMenus = new fr.slipers.xsmp.gui.WorldMenus(this);
        settings.load();
        profiles = new fr.slipers.xsmp.profile.ProfileManager(this);
        inventories = new fr.slipers.xsmp.inventory.InventoryManager(this);
        performance = new fr.slipers.xsmp.feature.Performance(this);
        flightView = new fr.slipers.xsmp.feature.FlightView(this);
        chunkLimit = new fr.slipers.xsmp.feature.ChunkLimit(this);
        map = new fr.slipers.xsmp.map.ExploredMap(this);
        claims = new fr.slipers.xsmp.claim.ClaimManager(this);
        compass = new fr.slipers.xsmp.claim.GeometerCompass(this);
        ritual = new fr.slipers.xsmp.claim.Ritual(this, compass);
        claims.load();
        ritual.load();
        homes = new fr.slipers.xsmp.home.HomeManager(this);
        homes.load();
        if (smp) {
            relics = new fr.slipers.xsmp.relic.Relics(this);
            doom = new fr.slipers.xsmp.doom.Doom(this);
            museum = new fr.slipers.xsmp.museum.Museum(this);
            emotes = new fr.slipers.xsmp.cosmetic.Emotes(this);
            factions = new fr.slipers.xsmp.faction.Factions(this);
            dungeons = new fr.slipers.xsmp.dungeon.Dungeons(this);
        }

        PluginManager pm = getServer().getPluginManager();
        // Partout (lobby et SMP)
        pm.registerEvents(new fr.slipers.xsmp.util.CommandTreeGuard(getLogger()), this);
        pm.registerEvents(new fr.slipers.xsmp.gui.ScreenListener(this), this);
        pm.registerEvents(pack, this);
        pm.registerEvents(ranks, this);
        pm.registerEvents(new ChatListener(this), this);
        pm.registerEvents(worldMenus, this);
        pm.registerEvents(friends, this);
        pm.registerEvents(messages, this);
        pm.registerEvents(duels, this);
        pm.registerEvents(miniGames, this);
        pm.registerEvents(cosmetics, this);
        if (stakes != null) {
            pm.registerEvents(stakes, this);
        }
        pm.registerEvents(commands, this);
        pm.registerEvents(tablist, this);
        pm.registerEvents(vanish, this);
        pm.registerEvents(settings, this);
        if (!smp) {
            pm.registerEvents(new fr.slipers.xsmp.util.VoidWorlds(this), this);
            lobby = new fr.slipers.xsmp.lobby.Lobby(this);
            pm.registerEvents(lobby, this);
            pm.registerEvents(applications, this); // le formulaire du SMP se remplit ici
        } else {
        // SMP seulement
        pm.registerEvents(new AccessListener(this), this);
        pm.registerEvents(deaths, this);
        pm.registerEvents(afk, this);
        pm.registerEvents(restart, this);
        pm.registerEvents(christmas, this);
        pm.registerEvents(new DeathListener(this), this);
        pm.registerEvents(discord, this);
        pm.registerEvents(topLuck, this);
        pm.registerEvents(mobs, this);
        pm.registerEvents(deathChests, this);
        pm.registerEvents(combat, this);
        pm.registerEvents(disguises, this);
        pm.registerEvents(protection, this);
        pm.registerEvents(cheatCheck, this);
        pm.registerEvents(vocab, this);
        pm.registerEvents(applications, this);
        pm.registerEvents(rules, this);
        pm.registerEvents(pickup, this);
        pm.registerEvents(profiles, this);
        pm.registerEvents(inventories, this);
        pm.registerEvents(new fr.slipers.xsmp.feature.BigKnockback(), this);
        pm.registerEvents(homes, this);
        pm.registerEvents(performance, this);
        pm.registerEvents(chunkLimit, this);
        pm.registerEvents(map, this);
        pm.registerEvents(claims, this);
        pm.registerEvents(compass, this);
        pm.registerEvents(ritual, this);
        pm.registerEvents(new fr.slipers.xsmp.boss.Creatures(), this);
        pm.registerEvents(new fr.slipers.xsmp.util.VoidWorlds(this), this);
        pm.registerEvents(relics, this);
        pm.registerEvents(emotes, this);
        pm.registerEvents(factions, this);
        pm.registerEvents(doom, this);
        pm.registerEvents(doom.powers(), this);
        pm.registerEvents(dungeons, this);
        }

        PluginCommand xsmp = getCommand("xsmp");
        if (xsmp != null) {
            XsmpCommand executor = new XsmpCommand(this);
            // « xsmp mode » et « xsmp proxy » d'abord (réglage du réseau), le reste comme avant
            xsmp.setExecutor((sender, command, label, args) -> setupCommand(sender, args) || executor.onCommand(sender, command, label, args));
            xsmp.setTabCompleter(executor);
        }
        PluginCommand candidature = getCommand("candidature");
        if (candidature != null) {
            ApplicationCommand executor = new ApplicationCommand(this);
            candidature.setExecutor(executor);
            candidature.setTabCompleter(executor);
        }
        commands.registerShortcuts();

        pack.start();
        if (hotFrom != null) {
            pack.resendIfChanged(hotPack);
        }
        ranks.start();
        tablist.start();
        vanish.start();
        settings.start();
        worldMenus.start();
        friends.start();
        duels.start();
        miniGames.start();
        cosmetics.start();
        if (stakes != null) {
            stakes.start();
        }
        if (!smp) {
            lobby.start();
            applications.start(); // écoute le SMP : le formulaire, et qui est accepté
        } else {
            if (hotFrom != null && hotFrozen) {
                access.adoptFreeze();
            }
            access.start();
            deaths.start();
            afk.start();
            disguises.start();
            mobs.start();
            deathChests.start();
            combat.start();
            topLuck.start();
            vocab.start();
            applications.start();
            performance.start();
            flightView.start();
            chunkLimit.start();
            map.start();
            ritual.start();
            compass.start();
            relics.start();
            doom.start();
            museum.start();
            emotes.start();
            factions.start();
            dungeons.start();
            restart.startDaily();
            new fr.slipers.xsmp.feature.ServerTuning(this).retire();
            // Ancienne pré-génération (retirée) : on oublie le travail en cours
            new java.io.File(getDataFolder(), "pregeneration.yml").delete();
            christmas.start();
        }
        updater.cleanup();
        updater.start();

        if (!smp) {
            getLogger().info("XSMP v" + updater.currentVersion() + " activé en mode LOBBY.");
            if (hotFrom != null) {
                announceHotSwap(hotFrom, hotError);
            } else if (getConfig().getBoolean("updater.check-on-startup", true)) {
                updater.startupCheck();
            }
            return;
        }
        getLogger().info("XSMP v" + updater.currentVersion() + " activé : serveur " + (access.isOpen() ? "OUVERT" : "FERMÉ")
                + " (mode " + access.mode().label() + ", " + data.schedule().size() + " créneau(x), "
                + data.whitelist().size() + " joueur(s) en whitelist).");

        if (hotFrom != null) {
            announceHotSwap(hotFrom, hotError);
            return;
        }
        if (getConfig().getBoolean("updater.check-on-startup", true)) {
            updater.startupCheck();
        }
        discord.send(DiscordEvent.SERVER_START, "🟢 Serveur démarré",
                "XSMP v" + updater.currentVersion() + " · serveur " + (access.isOpen() ? "**ouvert**" : "**fermé** au public") + ".");
    }

    /** Message de fin d'installation à chaud (version arrivée ou ancienne version remise après un échec). */
    private void announceHotSwap(String from, String error) {
        String now = updater.currentVersion();
        String message;
        if (error == null) {
            getLogger().info("Mise à jour installée à chaud : v" + from + " → v" + now + " (sans redémarrage).");
            message = "<prefix><green>✔ XSMP mis à jour : <white>v" + from + " → v" + now + "</white></green> <gray>(sans redémarrage)";
            discord.send(DiscordEvent.UPDATE, "⬆️ XSMP mis à jour (v" + now + ")",
                    "Installée à chaud : v" + from + " → v" + now + ", sans redémarrer le serveur.");
        } else {
            getLogger().warning("L'installation à chaud a échoué (" + error + ") : v" + now + " remise en place. Cette mise à jour ne sera pas réessayée avant une version corrigée (ou un redémarrage).");
            message = "<prefix><red>La mise à jour de XSMP a échoué</red> <gray>(" + Text.escape(error) + "). La v" + now + " a été remise en place, tout fonctionne comme avant.</gray>";
        }
        for (Player p : getServer().getOnlinePlayers()) {
            if (p.hasPermission(Perms.ADMIN)) {
                Text.send(p, message);
            }
        }
    }

    @Override
    public void onDisable() {
        // D'abord ceux qui sont dans un monde à part : chacun retrouve sa place et ses affaires
        stop(dungeons, x -> x.shutdown());
        stop(doom, x -> x.shutdown());
        stop(museum, x -> x.shutdown());
        stop(relics, x -> x.shutdown());
        stop(factions, x -> x.shutdown());
        stop(stakes, x -> x.shutdown());
        stop(miniGames, x -> x.shutdown());
        stop(duels, x -> x.shutdown());
        stop(emotes, x -> x.shutdown());
        stop(cosmetics, x -> x.shutdown());
        stop(lobby, x -> x.shutdown());
        stop(network, x -> x.shutdown());
        stop(ritual, x -> x.shutdown());
        stop(compass, x -> x.shutdown());
        // Ferme les menus XSMP ouverts (leurs clics ne seraient plus gérés)
        stop(friends, x -> x.shutdown());
        stop(worldMenus, x -> x.shutdown());
        fr.slipers.xsmp.gui.Screen.closeAll();
        stop(disguises, x -> x.shutdown());
        stop(inventories, x -> x.shutdown());
        stop(map, x -> x.stop());
        stop(performance, x -> x.shutdown());
        stop(flightView, x -> x.shutdown());
        stop(christmas, x -> x.shutdown());
        stop(chunkLimit, x -> x.shutdown());
        stop(settings, x -> x.shutdown());
        stop(profiles, x -> x.shutdown());
        stop(homes, x -> x.shutdown());
        stop(vanish, x -> x.shutdown());
        stop(cheatCheck, x -> x.shutdown());
        stop(vocab, x -> x.shutdown());
        stop(mobs, x -> x.shutdown());
        stop(deathChests, x -> x.shutdown());
        stop(combat, x -> x.shutdown());
        stop(tablist, x -> x.shutdown());
        stop(afk, x -> x.shutdown());
        stop(ranks, x -> x.shutdown());
        stop(pack, x -> x.shutdown());
        stop(restart, x -> x.shutdown());
        stop(access, x -> x.shutdown());
        stop(applications, x -> x.shutdown());
        stop(data, x -> x.save());
        stop(topLuck, x -> x.save());
        stop(updater, x -> x.shutdown());
        if (discord != null) {
            if (!hotSwapping) {
                discord.send(DiscordEvent.SERVER_STOP, "🔴 Serveur arrêté", "Le serveur s'est arrêté.");
            }
            discord.shutdown();
        }
    }

    /** Arrête cette partie du plugin : une erreur dans l'une n'empêche pas les suivantes de tout ranger. */
    private <T> void stop(T part, java.util.function.Consumer<T> how) {
        if (part == null) {
            return;
        }
        try {
            how.accept(part);
        } catch (RuntimeException | LinkageError e) {
            getLogger().log(java.util.logging.Level.WARNING, "Arrêt de " + part.getClass().getSimpleName() + " : une erreur", e);
        }
    }

    /** Recharge config.yml et data.yml (utilisé par /xsmp reload). */
    public void reloadAll() {
        reloadConfig();
        addMissingConfigKeys();
        Text.init(this);
        data.load();
        access.reload();
        access.scheduleChanged();
        afk.reload();
        pack.reload();
        christmas.applyTheme();
        mobs.applyAll();
        vocab.load();
        applications.load();
        rules.load();
        map.start();
        claims.load();
        ritual.load();
        ranks.refreshAll();
        getServer().getOnlinePlayers().forEach(p -> p.updateCommands());
    }

    /** Après une mise à jour, ajoute les nouvelles options sans toucher à celles déjà modifiées. */
    private void addMissingConfigKeys() {
        Configuration defaults = getConfig().getDefaults();
        if (defaults == null) {
            return;
        }
        boolean missing = defaults.getKeys(true).stream().anyMatch(key -> !getConfig().isSet(key));
        if (missing) {
            getConfig().options().copyDefaults(true);
            saveConfig();
            getLogger().info("Nouvelles options ajoutées à config.yml.");
        }
    }

    /**
     * Passage à la 1.8.1 : les annonces de connexion (chat et Discord), actives jusque-là, sont coupées une seule
     * fois. Un admin qui les rallume ensuite les garde. Retire aussi les réglages du résumé de connexion (/stats).
     */
    private void quietJoinsOnce() {
        if (data.quietJoins()) {
            return;
        }
        getConfig().set("chat.join-quit-messages", false);
        getConfig().set("join-stats", null);
        saveConfig();
        data.setQuietJoins();
        if (data.discordEvents() != null) {
            discord.setOn(DiscordEvent.JOIN, false);
            discord.setOn(DiscordEvent.QUIT, false);
        }
        data.save();
        getLogger().info("Annonces de connexion et de déconnexion coupées (chat et Discord). À rallumer dans /xsmp -> Réglages.");
    }

    /**
     * Passage à la 1.9.0 : le nettoyage du sol se fait toutes les 10 minutes. Un serveur resté sur les anciens réglages
     * par défaut (vérification toutes les 5 min, seuil de 600) passe une seule fois aux nouveaux ; des réglages
     * modifiés par un admin restent tels quels.
     */
    private void cleanupEvery10Once() {
        if (data.cleanupEvery10()) {
            return;
        }
        if (getConfig().getInt("performance.cleanup.check-minutes", 5) == 5 && getConfig().getInt("performance.cleanup.threshold", 600) == 600) {
            getConfig().set("performance.cleanup.check-minutes", 10);
            getConfig().set("performance.cleanup.threshold", 0);
            saveConfig();
            getLogger().info("Nettoyage du sol : désormais toutes les 10 minutes (/xsmp -> Serveur -> Performances & RAM).");
        }
        data.setCleanupEvery10();
        data.save();
    }

    /**
     * Passage à la 2.1.1 : le Dojo, le Colisée et le Canyon rejoignent les maps des duels, une seule fois, et seulement si
     * la liste est restée celle d'origine (plaine et oasis).
     */
    private void duelMapsOnce() {
        if (data.duelMaps()) {
            return;
        }
        if (getConfig().getStringList("duels.arenes").equals(java.util.List.of("plaine", "oasis"))) {
            getConfig().set("duels.arenes", java.util.List.of("plaine", "oasis", "dojo", "colisee", "canyon"));
            saveConfig();
            getLogger().info("Duels : trois nouvelles maps (Dojo, Colisée, Canyon). Liste dans config.yml, duels.arenes.");
        }
        data.setDuelMaps();
        data.save();
    }

    /** Passage à la 2.1.11 : un bot complète un 2 contre 2 après 15 s au lieu de 30, une seule fois, si le délai était celui d'origine. */
    private void duelBot15Once() {
        if (data.duelBot15()) {
            return;
        }
        if (getConfig().getInt("duels.bot-2v2-secondes", 30) == 30) {
            getConfig().set("duels.bot-2v2-secondes", 15);
            saveConfig();
        }
        data.setDuelBot15();
        data.save();
    }

    /**
     * Passage à la 2.2.6 : les paliers du rituel vont de 32 à 1024 lingots de fer, puis 32 diamants, et donnent 2 crédits.
     * Une seule fois, et seulement pour les réglages restés ceux d'origine.
     */
    private void ritualTiersOnce() {
        if (data.ritualTiers()) {
            return;
        }
        boolean changed = false;
        if (getConfig().getStringList("claims.ritual.tiers").equals(fr.slipers.xsmp.claim.RitualTiers.OLD_DEFAULT)) {
            getConfig().set("claims.ritual.tiers", fr.slipers.xsmp.claim.RitualTiers.DEFAULT);
            getConfig().setComments("claims.ritual.tiers", java.util.List.of(
                    "Après l'Étoile, chaque nouveau rituel demande le palier suivant (MATIÈRE:quantité), dans l'ordre.",
                    "Après le dernier, il est redemandé tel quel. Les membres présents peuvent additionner leurs objets.",
                    "Suivi : /claim -> Paliers du rituel ; un admin peut remettre un territoire à l'Étoile (/xsmp -> Claims -> faction)."));
            changed = true;
        }
        if (getConfig().getInt("claims.ritual.credits-per-tier", 1) == 1) {
            getConfig().set("claims.ritual.credits-per-tier", fr.slipers.xsmp.claim.RitualTiers.CREDITS);
            changed = true;
        }
        if (changed) {
            saveConfig();
            getLogger().info("Rituel : nouveaux paliers (32 à 1024 lingots de fer, puis 32 diamants), 2 crédits chacun.");
        }
        data.setRitualTiers();
        data.save();
    }

    // ───────────────────────────── Réseau : lobby ou survie ─────────────────────────────

    /** Rôle de ce serveur ; null au tout premier lancement, tant qu'un admin n'a pas choisi. */
    private fr.slipers.xsmp.net.Network.Mode resolveMode() {
        fr.slipers.xsmp.net.Network.Mode m = fr.slipers.xsmp.net.Network.Mode.parse(getConfig().getString("network.mode"));
        if (m != null) {
            return m;
        }
        // Un SMP qui avait déjà XSMP (avant le réseau) reste un SMP, sans rien demander
        if (new File(getDataFolder(), "data.yml").isFile()) {
            getConfig().set("network.mode", fr.slipers.xsmp.net.Network.Mode.SURVIVAL.key);
            saveConfig();
            return fr.slipers.xsmp.net.Network.Mode.SURVIVAL;
        }
        return null;
    }

    /** Premier lancement : rien ne tourne encore ; un admin choisit (console ou fenêtre à sa connexion). */
    private void waitForMode() {
        getLogger().warning("════════════════════════════════════════════════════════════════════");
        getLogger().warning(" XSMP : premier lancement. Ce serveur est-il le LOBBY ou la SURVIE ?");
        getLogger().warning(" Tape dans la console :  xsmp mode lobby   ou   xsmp mode survie");
        getLogger().warning(" (ou connecte-toi en op : une fenêtre te le demande)");
        getLogger().warning("════════════════════════════════════════════════════════════════════");
        PluginCommand xsmp = getCommand("xsmp");
        if (xsmp != null) {
            xsmp.setExecutor((sender, command, label, args) -> {
                if (!setupCommand(sender, args)) {
                    sender.sendMessage("XSMP attend son mode : /xsmp mode lobby ou /xsmp mode survie");
                }
                return true;
            });
            xsmp.setTabCompleter((sender, command, label, args) -> args.length == 1 ? java.util.List.of("mode", "proxy")
                    : args.length == 2 && args[0].equalsIgnoreCase("mode") ? java.util.List.of("lobby", "survie") : java.util.List.of());
        }
        PluginManager pm = getServer().getPluginManager();
        pm.registerEvents(new fr.slipers.xsmp.gui.ScreenListener(this), this);
        pm.registerEvents(new org.bukkit.event.Listener() {
            @org.bukkit.event.EventHandler
            public void onJoin(org.bukkit.event.player.PlayerJoinEvent event) {
                Player p = event.getPlayer();
                if (p.isOp()) {
                    getServer().getScheduler().runTaskLater(XSMPPlugin.this, () -> {
                        if (p.isOnline() && mode == null) {
                            new fr.slipers.xsmp.net.ModeScreen(XSMPPlugin.this, p).open();
                        }
                    }, 40L);
                }
            }
        }, this);
        for (Player p : getServer().getOnlinePlayers()) {
            if (p.isOp()) {
                new fr.slipers.xsmp.net.ModeScreen(this, p).open();
            }
        }
    }

    /**
     * Choix du mode (premier lancement ou changement) : enregistré ; au premier lancement, XSMP démarre aussitôt
     * dans ce mode (les joueurs connectés se reconnectent) ; sinon, il faut redémarrer.
     */
    public String chooseMode(fr.slipers.xsmp.net.Network.Mode chosen) {
        getConfig().set("network.mode", chosen.key);
        saveConfig();
        if (mode != null) {
            return mode == chosen ? "Ce serveur est déjà en mode " + chosen.key + "."
                    : "Mode " + chosen.key + " enregistré : redémarre le serveur pour l'appliquer.";
        }
        mode = chosen;
        getServer().getScheduler().runTask(this, () -> {
            org.bukkit.event.HandlerList.unregisterAll(this);
            fr.slipers.xsmp.gui.Screen.closeAll();
            for (Player p : java.util.List.copyOf(getServer().getOnlinePlayers())) {
                p.kick(Text.mm("<green>XSMP démarre en mode " + chosen.key + " : reconnecte-toi !"));
            }
            enableAll();
        });
        return null;
    }

    /** {@code xsmp mode lobby|survie} et {@code xsmp proxy <clé>} (console ou admin). Vrai si traité. */
    private boolean setupCommand(org.bukkit.command.CommandSender sender, String[] args) {
        if (args.length == 0 || !(args[0].equalsIgnoreCase("mode") || args[0].equalsIgnoreCase("proxy"))) {
            return false;
        }
        if (sender instanceof Player p && !p.isOp() && !p.hasPermission(Perms.ADMIN)) {
            return false;
        }
        if (args[0].equalsIgnoreCase("mode")) {
            fr.slipers.xsmp.net.Network.Mode chosen = args.length > 1 ? fr.slipers.xsmp.net.Network.Mode.parse(args[1]) : null;
            if (chosen == null) {
                sender.sendMessage("Mode actuel : " + (mode == null ? "pas encore choisi" : mode.key) + ". Usage : xsmp mode lobby|survie");
                return true;
            }
            String error = chooseMode(chosen);
            sender.sendMessage(error == null ? "Mode " + chosen.key + " choisi : XSMP démarre." : error);
            return true;
        }
        if (args.length < 2 || args[1].length() < 8) {
            sender.sendMessage("Usage : xsmp proxy <clé> (la clé que la console du proxy affiche, fichier forwarding.secret de Velocity)");
            return true;
        }
        String error = fr.slipers.xsmp.net.Network.configureBackend(args[1]);
        sender.sendMessage(error == null
                ? "Serveur réglé pour le proxy Velocity (clé enregistrée, online-mode=false). Redémarre-le pour l'appliquer ; ensuite, on n'y entre plus que par le proxy."
                : "Réglage impossible : " + error);
        return true;
    }

    public fr.slipers.xsmp.net.Network.Mode mode() {
        return mode;
    }

    public boolean isLobby() {
        return mode == fr.slipers.xsmp.net.Network.Mode.LOBBY;
    }

    public fr.slipers.xsmp.net.Network network() {
        return network;
    }

    public fr.slipers.xsmp.lobby.Lobby lobby() {
        return lobby;
    }

    /** Duels à enjeu (fenêtre de mise, mises gardées) : sur le SMP seulement. */
    public fr.slipers.xsmp.duel.Stakes stakes() {
        return stakes;
    }

    public fr.slipers.xsmp.cosmetic.Cosmetics cosmetics() {
        return cosmetics;
    }

    /** Mini-jeux (ils se jouent au lobby ; au SMP, la commande y emmène). */
    public fr.slipers.xsmp.minigame.MiniGames miniGames() {
        return miniGames;
    }

    /** Donjons (au SMP seulement : null au lobby). */
    public fr.slipers.xsmp.dungeon.Dungeons dungeons() {
        return dungeons;
    }

    /**
     * Donne ces objets à ce joueur ; ce qui ne rentre pas tombe à ses pieds. S'il joue un donjon avec un équipement prêté, ils
     * l'attendent à la sortie.
     */
    public void give(Player p, ItemStack... all) {
        // En piles normales : un tas de 1024 lingots au sol ne pourrait pas être enregistré avec le monde
        java.util.List<ItemStack> piles = new java.util.ArrayList<>();
        for (ItemStack item : all) {
            int max = item == null ? 0 : item.getMaxStackSize();
            for (int left = item == null ? 0 : item.getAmount(); left > 0; left -= max) {
                piles.add(left <= max && left == item.getAmount() ? item : item.asQuantity(Math.min(max, left)));
            }
        }
        ItemStack[] items = piles.toArray(ItemStack[]::new);
        if (dungeons != null && dungeons.hold(p, 0, items)) {
            return;
        }
        for (ItemStack left : p.getInventory().addItem(items).values()) {
            p.getWorld().dropItem(p.getLocation(), left);
        }
    }

    public fr.slipers.xsmp.relic.Relics relics() {
        return relics;
    }

    /** L'histoire et l'armure de Doom (au SMP seulement : null au lobby). */
    public fr.slipers.xsmp.doom.Doom doom() {
        return doom;
    }

    /** Le musée des premières découvertes (au SMP seulement : null au lobby). */
    /** Les émotes (SMP seulement, null au lobby). */
    public fr.slipers.xsmp.cosmetic.Emotes emotes() {
        return emotes;
    }

    /** Les factions : quêtes communes, niveaux, coffre (SMP seulement, sinon null). */
    public fr.slipers.xsmp.faction.Factions factions() {
        return factions;
    }

    public fr.slipers.xsmp.museum.Museum museum() {
        return museum;
    }

    /** Ce joueur vient de participer à la mort de l'Arpenteur Spectral : la première fois, un mini-Arpenteur le suit. */
    public void bossBeaten(Player p) {
        if (factions != null) {
            factions.adventure(p, fr.slipers.xsmp.faction.Quest.BOSS, 1);
        }
        var c = fr.slipers.xsmp.cosmetic.Cosmetic.ARPENTEUR;
        if (cosmetics != null && cosmetics.grant(p, c)) {
            fr.slipers.xsmp.util.Text.send(p, "<prefix><#7fe9ff>Nouveau compagnon</#7fe9ff> <gray>: le <white>" + c.label + "</white> te suit. <dark_gray>Il se change au lobby, onglet Cosmétiques.");
            p.playSound(p, org.bukkit.Sound.ENTITY_VEX_CHARGE, 0.8f, 0.7f);
        }
    }

    public fr.slipers.xsmp.duel.Duels duels() {
        return duels;
    }

    /** Fichier jar du plugin (pour l'installation à chaud). */
    public File jarFile() {
        return getFile();
    }

    public boolean isHotSwapping() {
        return hotSwapping;
    }

    public void setHotSwapping(boolean hotSwapping) {
        this.hotSwapping = hotSwapping;
    }

    public DataStore data() {
        return data;
    }

    public AccessManager access() {
        return access;
    }

    public RestartManager restart() {
        return restart;
    }

    public Updater updater() {
        return updater;
    }

    public ResourcePackManager pack() {
        return pack;
    }

    public DeathTracker deaths() {
        return deaths;
    }

    public RankManager ranks() {
        return ranks;
    }

    public AfkManager afk() {
        return afk;
    }

    public PlayerCommands commands() {
        return commands;
    }

    public DiscordNotifier discord() {
        return discord;
    }

    public BackupManager backups() {
        return backups;
    }

    public TabListManager tablist() {
        return tablist;
    }

    public TopLuck topLuck() {
        return topLuck;
    }

    public VanishManager vanish() {
        return vanish;
    }

    public fr.slipers.xsmp.feature.Disguises disguises() {
        return disguises;
    }

    public Protection protection() {
        return protection;
    }

    public CheatCheck cheatCheck() {
        return cheatCheck;
    }

    public ServerIcon serverIcon() {
        return serverIcon;
    }

    public VocabQuiz vocab() {
        return vocab;
    }

    public ApplicationManager applications() {
        return applications;
    }

    /** Le règlement à (re)faire accepter quand il change. */
    public fr.slipers.xsmp.apply.RulesConsent rules() {
        return rules;
    }

    public WebEditor webEditor() {
        return webEditor;
    }

    public AdminPickup pickup() {
        return pickup;
    }

    public fr.slipers.xsmp.gui.WorldMenus worldMenus() {
        return worldMenus;
    }

    public fr.slipers.xsmp.social.Friends friends() {
        return friends;
    }

    public fr.slipers.xsmp.social.PrivateMessages messages() {
        return messages;
    }

    public fr.slipers.xsmp.feature.PlayerSettings settings() {
        return settings;
    }

    public fr.slipers.xsmp.profile.ProfileManager profiles() {
        return profiles;
    }

    public fr.slipers.xsmp.inventory.InventoryManager inventories() {
        return inventories;
    }

    public fr.slipers.xsmp.home.HomeManager homes() {
        return homes;
    }

    public fr.slipers.xsmp.feature.ChunkLimit chunkLimit() {
        return chunkLimit;
    }

    public fr.slipers.xsmp.feature.Christmas christmas() {
        return christmas;
    }

    public fr.slipers.xsmp.feature.FlightView flightView() {
        return flightView;
    }

    public fr.slipers.xsmp.feature.Performance performance() {
        return performance;
    }

    public fr.slipers.xsmp.map.ExploredMap map() {
        return map;
    }

    public fr.slipers.xsmp.claim.ClaimManager claims() {
        return claims;
    }

    public fr.slipers.xsmp.claim.Ritual ritual() {
        return ritual;
    }

    public fr.slipers.xsmp.claim.GeometerCompass compass() {
        return compass;
    }

    public MobCaps mobs() {
        return mobs;
    }

    public DeathChests deathChests() {
        return deathChests;
    }

    /** Anti-déco combat (actif au SMP seulement). */
    public fr.slipers.xsmp.feature.CombatTag combat() {
        return combat;
    }
}
