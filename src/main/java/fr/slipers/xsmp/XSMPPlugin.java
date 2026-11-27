package fr.slipers.xsmp;

import fr.slipers.xsmp.access.AccessListener;
import fr.slipers.xsmp.access.AccessManager;
import fr.slipers.xsmp.backup.BackupManager;
import fr.slipers.xsmp.chat.ChatListener;
import fr.slipers.xsmp.command.PlayerCommands;
import fr.slipers.xsmp.command.XsmpCommand;
import fr.slipers.xsmp.data.DataStore;
import fr.slipers.xsmp.discord.DiscordEvent;
import fr.slipers.xsmp.discord.DiscordNotifier;
import fr.slipers.xsmp.feature.AfkManager;
import fr.slipers.xsmp.feature.DeathListener;
import fr.slipers.xsmp.feature.DeathTracker;
import fr.slipers.xsmp.feature.TabListManager;
import fr.slipers.xsmp.gui.ChatPrompt;
import fr.slipers.xsmp.gui.MenuListener;
import fr.slipers.xsmp.pack.ResourcePackManager;
import fr.slipers.xsmp.rank.RankManager;
import fr.slipers.xsmp.restart.RestartManager;
import fr.slipers.xsmp.update.Updater;
import fr.slipers.xsmp.util.Text;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.Configuration;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * XSMP : horaires d'ouverture + whitelist, redémarrages propres, mises à jour GitHub, rangs, chat et petits outils SMP.
 */
public final class XSMPPlugin extends JavaPlugin {

    private DataStore data;
    private AccessManager access;
    private RestartManager restart;
    private Updater updater;
    private ChatPrompt prompts;
    private ResourcePackManager pack;
    private DeathTracker deaths;
    private RankManager ranks;
    private AfkManager afk;
    private PlayerCommands commands;
    private DiscordNotifier discord;
    private BackupManager backups;
    private TabListManager tablist;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        addMissingConfigKeys();
        Text.init(this);

        data = new DataStore(this);
        data.load();
        discord = new DiscordNotifier(this);
        discord.start();
        backups = new BackupManager(this);
        access = new AccessManager(this);
        updater = new Updater(this);
        restart = new RestartManager(this);
        prompts = new ChatPrompt(this);
        pack = new ResourcePackManager(this);
        deaths = new DeathTracker(this);
        ranks = new RankManager(this);
        afk = new AfkManager(this);
        commands = new PlayerCommands(this);
        tablist = new TabListManager(this);

        PluginManager pm = getServer().getPluginManager();
        pm.registerEvents(new AccessListener(this), this);
        pm.registerEvents(new MenuListener(), this);
        pm.registerEvents(prompts, this);
        pm.registerEvents(pack, this);
        pm.registerEvents(deaths, this);
        pm.registerEvents(ranks, this);
        pm.registerEvents(new ChatListener(this), this);
        pm.registerEvents(afk, this);
        pm.registerEvents(restart, this);
        pm.registerEvents(new DeathListener(this), this);
        pm.registerEvents(commands, this);
        pm.registerEvents(discord, this);
        pm.registerEvents(tablist, this);

        PluginCommand xsmp = getCommand("xsmp");
        if (xsmp != null) {
            XsmpCommand executor = new XsmpCommand(this);
            xsmp.setExecutor(executor);
            xsmp.setTabCompleter(executor);
        }
        commands.registerShortcuts();

        access.start();
        pack.start();
        deaths.start();
        ranks.start();
        afk.start();
        tablist.start();
        restart.startDaily();

        getLogger().info("XSMP v" + updater.currentVersion() + " activé : serveur " + (access.isOpen() ? "OUVERT" : "FERMÉ")
                + " (mode " + access.mode().label() + ", " + data.schedule().size() + " créneau(x), "
                + data.whitelist().size() + " joueur(s) en whitelist).");

        if (getConfig().getBoolean("updater.check-on-startup", true)) {
            updater.startupCheck();
        }
        discord.send(DiscordEvent.SERVER_START, "🟢 Serveur démarré",
                "XSMP v" + updater.currentVersion() + " · serveur " + (access.isOpen() ? "**ouvert**" : "**fermé** au public") + ".");
    }

    @Override
    public void onDisable() {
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
        if (prompts != null) {
            prompts.shutdown();
        }
        if (data != null) {
            data.save();
        }
        if (updater != null) {
            updater.shutdown();
        }
        if (discord != null) {
            discord.send(DiscordEvent.SERVER_STOP, "🔴 Serveur arrêté", "Le serveur s'est arrêté.");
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

    public ChatPrompt prompts() {
        return prompts;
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
}
