package fr.slipers.xsmp;

import fr.slipers.xsmp.access.AccessListener;
import fr.slipers.xsmp.access.AccessManager;
import fr.slipers.xsmp.command.AfkCommand;
import fr.slipers.xsmp.command.CoordsCommand;
import fr.slipers.xsmp.command.DeathCommand;
import fr.slipers.xsmp.command.PlaytimeCommand;
import fr.slipers.xsmp.command.SeenCommand;
import fr.slipers.xsmp.command.XsmpCommand;
import fr.slipers.xsmp.data.DataStore;
import fr.slipers.xsmp.feature.AfkManager;
import fr.slipers.xsmp.feature.DeathListener;
import fr.slipers.xsmp.gui.ChatPrompt;
import fr.slipers.xsmp.gui.MenuListener;
import fr.slipers.xsmp.restart.RestartManager;
import fr.slipers.xsmp.update.Updater;
import fr.slipers.xsmp.util.Text;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.Configuration;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * XSMP : horaires d'ouverture + whitelist, redémarrages propres, mises à jour GitHub et petits outils SMP.
 */
public final class XSMPPlugin extends JavaPlugin {

    private DataStore data;
    private AccessManager access;
    private RestartManager restart;
    private Updater updater;
    private ChatPrompt prompts;
    private AfkManager afk;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        addMissingConfigKeys();
        Text.init(this);

        data = new DataStore(this);
        data.load();
        access = new AccessManager(this);
        updater = new Updater(this);
        restart = new RestartManager(this);
        prompts = new ChatPrompt(this);
        afk = new AfkManager(this);

        PluginManager pm = getServer().getPluginManager();
        pm.registerEvents(new AccessListener(this), this);
        pm.registerEvents(new MenuListener(), this);
        pm.registerEvents(prompts, this);
        pm.registerEvents(afk, this);
        pm.registerEvents(restart, this);
        pm.registerEvents(new DeathListener(this), this);

        register("xsmp", new XsmpCommand(this));
        register("coords", new CoordsCommand());
        register("playtime", new PlaytimeCommand(this));
        register("seen", new SeenCommand(this));
        register("afk", new AfkCommand(this));
        register("mort", new DeathCommand());

        access.start();
        afk.start();

        getLogger().info("XSMP v" + updater.currentVersion() + " activé : serveur " + (access.isOpen() ? "OUVERT" : "FERMÉ")
                + " (mode " + access.mode().label() + ", " + data.schedule().size() + " créneau(x), "
                + data.whitelist().size() + " joueur(s) en whitelist).");

        if (getConfig().getBoolean("updater.check-on-startup", true)) {
            updater.startupCheck();
        }
    }

    @Override
    public void onDisable() {
        if (afk != null) {
            afk.shutdown();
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

    private void register(String name, TabExecutor executor) {
        PluginCommand command = getCommand(name);
        if (command == null) {
            getLogger().severe("Commande absente de plugin.yml : " + name);
            return;
        }
        command.setExecutor(executor);
        command.setTabCompleter(executor);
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

    public AfkManager afk() {
        return afk;
    }
}
