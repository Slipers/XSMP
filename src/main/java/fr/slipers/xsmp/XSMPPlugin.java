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
    private fr.slipers.xsmp.feature.ChunkLimit chunkLimit;
    private fr.slipers.xsmp.feature.Christmas christmas;
    private fr.slipers.xsmp.map.ExploredMap map;
    private fr.slipers.xsmp.claim.ClaimManager claims;
    private fr.slipers.xsmp.claim.GeometerCompass compass;
    private fr.slipers.xsmp.claim.Ritual ritual;
    private boolean hotSwapping;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        addMissingConfigKeys();
        Text.init(this);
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
        discord = new DiscordNotifier(this);
        quietJoinsOnce();
        cleanupEvery10Once();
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
        chunkLimit = new fr.slipers.xsmp.feature.ChunkLimit(this);
        map = new fr.slipers.xsmp.map.ExploredMap(this);
        claims = new fr.slipers.xsmp.claim.ClaimManager(this);
        compass = new fr.slipers.xsmp.claim.GeometerCompass(this);
        ritual = new fr.slipers.xsmp.claim.Ritual(this, compass);
        claims.load();
        ritual.load();
        homes = new fr.slipers.xsmp.home.HomeManager(this);
        homes.load();

        PluginManager pm = getServer().getPluginManager();
        pm.registerEvents(new AccessListener(this), this);
        pm.registerEvents(new fr.slipers.xsmp.util.CommandTreeGuard(getLogger()), this);
        pm.registerEvents(new fr.slipers.xsmp.gui.ScreenListener(this), this);
        pm.registerEvents(pack, this);
        pm.registerEvents(deaths, this);
        pm.registerEvents(ranks, this);
        pm.registerEvents(new ChatListener(this), this);
        pm.registerEvents(afk, this);
        pm.registerEvents(restart, this);
        pm.registerEvents(christmas, this);
        pm.registerEvents(worldMenus, this);
        pm.registerEvents(friends, this);
        pm.registerEvents(messages, this);
        pm.registerEvents(new DeathListener(this), this);
        pm.registerEvents(commands, this);
        pm.registerEvents(discord, this);
        pm.registerEvents(tablist, this);
        pm.registerEvents(topLuck, this);
        pm.registerEvents(mobs, this);
        pm.registerEvents(deathChests, this);
        pm.registerEvents(vanish, this);
        pm.registerEvents(disguises, this);
        pm.registerEvents(protection, this);
        pm.registerEvents(cheatCheck, this);
        pm.registerEvents(vocab, this);
        pm.registerEvents(applications, this);
        pm.registerEvents(rules, this);
        pm.registerEvents(pickup, this);
        pm.registerEvents(settings, this);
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

        PluginCommand xsmp = getCommand("xsmp");
        if (xsmp != null) {
            XsmpCommand executor = new XsmpCommand(this);
            xsmp.setExecutor(executor);
            xsmp.setTabCompleter(executor);
        }
        PluginCommand candidature = getCommand("candidature");
        if (candidature != null) {
            ApplicationCommand executor = new ApplicationCommand(this);
            candidature.setExecutor(executor);
            candidature.setTabCompleter(executor);
        }
        commands.registerShortcuts();

        if (hotFrom != null && hotFrozen) {
            access.adoptFreeze();
        }
        access.start();
        pack.start();
        if (hotFrom != null) {
            pack.resendIfChanged(hotPack);
        }
        deaths.start();
        ranks.start();
        afk.start();
        tablist.start();
        vanish.start();
        disguises.start();
        mobs.start();
        deathChests.start();
        topLuck.start();
        vocab.start();
        applications.start();
        settings.start();
        worldMenus.start();
        friends.start();
        performance.start();
        chunkLimit.start();
        map.start();
        ritual.start();
        compass.start();
        restart.startDaily();
        new fr.slipers.xsmp.feature.ServerTuning(this).retire();
        // Ancienne pré-génération (retirée) : on oublie le travail en cours
        new java.io.File(getDataFolder(), "pregeneration.yml").delete();
        christmas.start();
        updater.cleanup();
        updater.start();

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
        if (ritual != null) {
            ritual.shutdown();
        }
        if (compass != null) {
            compass.shutdown();
        }
        // Ferme les menus XSMP ouverts (leurs clics ne seraient plus gérés)
        if (friends != null) {
            friends.shutdown();
        }
        if (worldMenus != null) {
            worldMenus.shutdown();
        }
        fr.slipers.xsmp.gui.Screen.closeAll();
        if (disguises != null) {
            disguises.shutdown();
        }
        if (inventories != null) {
            inventories.shutdown();
        }
        if (map != null) {
            map.stop();
        }
        if (performance != null) {
            performance.shutdown();
        }
        if (christmas != null) {
            christmas.shutdown();
        }
        if (chunkLimit != null) {
            chunkLimit.shutdown();
        }
        if (settings != null) {
            settings.shutdown();
        }
        if (profiles != null) {
            profiles.shutdown();
        }
        if (homes != null) {
            homes.shutdown();
        }
        if (vanish != null) {
            vanish.shutdown();
        }
        if (cheatCheck != null) {
            cheatCheck.shutdown();
        }
        if (vocab != null) {
            vocab.shutdown();
        }
        if (mobs != null) {
            mobs.shutdown();
        }
        if (deathChests != null) {
            deathChests.shutdown();
        }
        if (tablist != null) {
            tablist.shutdown();
        }
        if (afk != null) {
            afk.shutdown();
        }
        if (ranks != null) {
            ranks.shutdown();
        }
        if (pack != null) {
            pack.shutdown();
        }
        if (restart != null) {
            restart.shutdown();
        }
        if (access != null) {
            access.shutdown();
        }
        if (applications != null) {
            applications.shutdown();
        }
        if (data != null) {
            data.save();
        }
        if (topLuck != null) {
            topLuck.save();
        }
        if (updater != null) {
            updater.shutdown();
        }
        if (discord != null) {
            if (!hotSwapping) {
                discord.send(DiscordEvent.SERVER_STOP, "🔴 Serveur arrêté", "Le serveur s'est arrêté.");
            }
            discord.shutdown();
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
}
