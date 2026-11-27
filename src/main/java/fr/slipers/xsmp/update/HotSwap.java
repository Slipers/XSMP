package fr.slipers.xsmp.update;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.PluginIdentifiableCommand;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Remplace XSMP par sa nouvelle version sans redémarrer le serveur.
 *
 * <p>Cette classe est chargée depuis le jar de la NOUVELLE version, dans un chargeur de classes à part
 * (l'ancienne version est déchargée pendant l'opération). Elle ne doit donc utiliser que l'API Bukkit/Paper
 * et le JDK, jamais une autre classe de XSMP.
 *
 * <p>Contrat utilisé par les anciennes versions (à ne pas changer) :
 * {@code public static String swap(Plugin old, File jar, File work)} sur le thread principal, qui renvoie
 * la version installée ou lève une exception (l'ancienne version est alors remise en place).
 */
public final class HotSwap {

    /** Propriétés système lues par la version qui démarre. */
    public static final String PROP_FROM = "xsmp.hotswap.from";
    public static final String PROP_TARGET = "xsmp.hotswap.target";
    public static final String PROP_PACK = "xsmp.hotswap.pack";
    public static final String PROP_FROZEN = "xsmp.hotswap.frozen";
    public static final String PROP_ERROR = "xsmp.hotswap.error";
    public static final String PROP_FAILED = "xsmp.hotswap.failed";

    private HotSwap() {
    }

    public static String swap(Plugin old, File jar, File work) throws Exception {
        Logger log = Bukkit.getLogger();
        PluginManager pm = Bukkit.getPluginManager();
        Path dir = work.toPath();
        Files.createDirectories(dir);
        Path previous = dir.resolve("previous.jar");
        Path incoming = dir.resolve("incoming.jar");
        Path updates = Bukkit.getUpdateFolderFile().toPath();
        Path update = updates.resolve(jar.getName());
        if (!Files.exists(update)) {
            update = updates.resolve("XSMP.jar");
        }
        // Paper copie la mise à jour sur le jar actuel puis lui donne le nom du fichier de mise à jour
        Path installed = jar.toPath().resolveSibling(update.getFileName());
        if (!Files.exists(update)) {
            throw new IllegalStateException("aucune mise à jour dans " + updates);
        }
        // Vérifie le nouveau jar AVANT de décharger quoi que ce soit (l'ancienne version reste en place si ça ne va pas)
        validate(update, old.getName());
        Files.copy(jar.toPath(), previous, StandardCopyOption.REPLACE_EXISTING);
        Files.copy(update, incoming, StandardCopyOption.REPLACE_EXISTING);

        unload(pm, old);
        Plugin fresh = null;
        try {
            // Paper installe tout seul plugins/update/<jar> au chargement
            fresh = load(pm, jar);
            if (!fresh.isEnabled()) {
                throw new IllegalStateException("la nouvelle version ne s'est pas activée (voir la console)");
            }
            return fresh.getPluginMeta().getVersion();
        } catch (Throwable t) {
            log.log(Level.SEVERE, "[XSMP] Échec de l'installation à chaud, retour à la version précédente", t);
            String reason = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
            if (reason.contains("plugin providers")) {
                reason = "la nouvelle version n'a pas pu être chargée, voir la console";
            }
            // Le chargement raté peut laisser le jar ouvert dans la liste de Paper
            forgetProviders(old.getName());
            System.setProperty(PROP_ERROR, reason);
            System.setProperty(PROP_FAILED, System.getProperty(PROP_TARGET, "?"));
            if (fresh != null) {
                try {
                    unload(pm, fresh);
                } catch (Throwable ignored) {
                    // on remet quand même l'ancienne version
                }
            }
            try {
                Files.deleteIfExists(update);
                if (!installed.equals(jar.toPath())) {
                    retry(() -> Files.deleteIfExists(installed));
                }
                // Après un échec de chargement, Paper peut garder le jar ouvert un instant (Windows le verrouille)
                retry(() -> Files.copy(previous, jar.toPath(), StandardCopyOption.REPLACE_EXISTING));
                Plugin restored = load(pm, jar);
                if (!restored.isEnabled()) {
                    log.severe("[XSMP] L'ancienne version ne s'est pas réactivée : redémarre le serveur.");
                }
            } catch (Throwable r) {
                log.log(Level.SEVERE, "[XSMP] Impossible de remettre l'ancienne version : redémarre le serveur.", r);
            }
            throw new Exception(reason, t);
        } finally {
            System.clearProperty(PROP_FROM);
            System.clearProperty(PROP_TARGET);
        }
    }

    /** Le jar doit être un plugin du même nom dont la classe principale existe. */
    private static void validate(Path file, String name) throws Exception {
        try (java.util.jar.JarFile zip = new java.util.jar.JarFile(file.toFile())) {
            java.util.zip.ZipEntry entry = zip.getEntry("plugin.yml");
            if (entry == null) {
                throw new IllegalStateException("plugin.yml absent du nouveau jar");
            }
            org.bukkit.plugin.PluginDescriptionFile description;
            try (java.io.InputStream in = zip.getInputStream(entry)) {
                description = new org.bukkit.plugin.PluginDescriptionFile(in);
            }
            if (!name.equals(description.getName())) {
                throw new IllegalStateException("le nouveau jar n'est pas " + name + " (" + description.getName() + ")");
            }
            String main = description.getMain().replace('.', '/') + ".class";
            if (zip.getEntry(main) == null) {
                throw new IllegalStateException("classe principale introuvable dans le nouveau jar (" + description.getMain() + ")");
            }
        }
    }

    private interface IoAction {
        void run() throws IOException;
    }

    /** Réessaie quelques fois une opération sur un fichier encore verrouillé (le GC libère les jars oubliés). */
    private static void retry(IoAction action) throws IOException {
        for (int attempt = 1; ; attempt++) {
            try {
                action.run();
                return;
            } catch (IOException e) {
                if (attempt >= 6) {
                    throw e;
                }
                System.gc();
                try {
                    Thread.sleep(150L * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    // ───────────────────────── Déchargement ─────────────────────────

    private static void unload(PluginManager pm, Plugin plugin) {
        ClassLoader loader = plugin.getClass().getClassLoader();
        if (plugin.isEnabled()) {
            // onDisable + écouteurs + tâches ; Paper ferme aussi le chargeur de classes du plugin
            pm.disablePlugin(plugin);
        }
        CommandMap map = Bukkit.getCommandMap();
        Map<String, Command> known = map.getKnownCommands();
        List<String> labels = new ArrayList<>();
        for (Map.Entry<String, Command> entry : known.entrySet()) {
            Command command = entry.getValue();
            boolean owned = command instanceof PluginIdentifiableCommand pic && pic.getPlugin() == plugin;
            if (owned || (command != null && command.getClass().getClassLoader() == loader)) {
                labels.add(entry.getKey());
            }
        }
        for (String label : labels) {
            Command command = known.remove(label);
            if (command != null) {
                command.unregister(map);
            }
        }
        forget(pm, plugin);
        if (loader instanceof Closeable closeable) {
            try {
                closeable.close();
            } catch (IOException ignored) {
                // déjà fermé
            }
        }
    }

    /** Retire le plugin des listes du gestionnaire de plugins de Paper (sinon impossible de le recharger). */
    private static void forget(PluginManager pm, Plugin plugin) {
        List<Object> holders = new ArrayList<>();
        holders.add(pm);
        Object paper = field(pm, "paperPluginManager");
        if (paper != null) {
            holders.add(paper);
        }
        Object instances = field(paper != null ? paper : pm, "instanceManager");
        if (instances != null) {
            holders.add(instances);
            Object tree = field(instances, "dependencyTree");
            if (tree != null) {
                try {
                    Method remove = tree.getClass().getMethod("remove", io.papermc.paper.plugin.configuration.PluginMeta.class);
                    remove.invoke(tree, plugin.getPluginMeta());
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // l'arbre accepte aussi un nouvel ajout du même nom
                }
            }
        }
        forgetProviders(plugin.getName());
        for (Object holder : holders) {
            for (Class<?> c = holder.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) {
                        continue;
                    }
                    Object value;
                    try {
                        f.setAccessible(true);
                        value = f.get(holder);
                    } catch (ReflectiveOperationException | RuntimeException e) {
                        continue;
                    }
                    if (value instanceof List<?> list) {
                        removeSame(list, plugin);
                    } else if (value instanceof Map<?, ?> m) {
                        removeSame(m.values(), plugin);
                    }
                }
            }
        }
    }

    /** Retire l'ancienne version de la liste des fichiers de plugin de Paper (celle affichée par /plugins). */
    private static void forgetProviders(String name) {
        try {
            Class<?> handler = Class.forName("io.papermc.paper.plugin.entrypoint.LaunchEntryPointHandler", false, Bukkit.class.getClassLoader());
            Object instance = handler.getField("INSTANCE").get(null);
            Object storage = handler.getMethod("getStorage").invoke(instance);
            if (!(storage instanceof Map<?, ?> map)) {
                return;
            }
            for (Object store : map.values()) {
                for (Class<?> c = store.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                    for (Field f : c.getDeclaredFields()) {
                        if (Modifier.isStatic(f.getModifiers()) || !List.class.isAssignableFrom(f.getType())) {
                            continue;
                        }
                        f.setAccessible(true);
                        if (f.get(store) instanceof List<?> providers) {
                            Iterator<?> it = providers.iterator();
                            while (it.hasNext()) {
                                Object provider = it.next();
                                if (provider != null && name.equalsIgnoreCase(providerName(provider))) {
                                    it.remove();
                                    closeJar(provider);
                                }
                            }
                        }
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // seulement l'affichage de /plugins
        }
    }

    /** Ferme le jar ouvert par un fournisseur de plugin (sinon Windows le garde verrouillé). */
    private static void closeJar(Object provider) {
        try {
            Method file = provider.getClass().getMethod("file");
            file.setAccessible(true);
            if (file.invoke(provider) instanceof Closeable jar) {
                jar.close();
            }
        } catch (ReflectiveOperationException | IOException | RuntimeException ignored) {
            // déjà fermé
        }
    }

    private static String providerName(Object provider) {
        try {
            Method getMeta = provider.getClass().getMethod("getMeta");
            getMeta.setAccessible(true);
            if (getMeta.invoke(provider) instanceof io.papermc.paper.plugin.configuration.PluginMeta meta) {
                return meta.getName();
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            // pas un fournisseur de plugin
        }
        return null;
    }

    private static void removeSame(Collection<?> values, Object target) {
        try {
            Iterator<?> it = values.iterator();
            while (it.hasNext()) {
                if (it.next() == target) {
                    it.remove();
                }
            }
        } catch (RuntimeException ignored) {
            // collection non modifiable : ce n'est pas une liste de plugins
        }
    }

    private static Object field(Object holder, String name) {
        for (Class<?> c = holder.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(holder);
            } catch (NoSuchFieldException e) {
                // classe parente
            } catch (ReflectiveOperationException | RuntimeException e) {
                return null;
            }
        }
        return null;
    }

    // ───────────────────────── Chargement ─────────────────────────

    private static Plugin load(PluginManager pm, File jar) throws Exception {
        Plugin fresh = pm.loadPlugin(jar);
        if (fresh == null) {
            throw new IllegalStateException("le jar n'a pas pu être chargé");
        }
        // Permissions de plugin.yml (au démarrage c'est le serveur qui s'en charge)
        for (Permission permission : fresh.getPluginMeta().getPermissions()) {
            Permission existing = pm.getPermission(permission.getName());
            if (existing != null) {
                pm.removePermission(existing);
            }
            pm.addPermission(permission);
        }
        pm.enablePlugin(fresh);
        syncCommands();
        return fresh;
    }

    private static void syncCommands() {
        try {
            Method sync = Bukkit.getServer().getClass().getMethod("syncCommands");
            sync.invoke(Bukkit.getServer());
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // on se contente de renvoyer la liste à chaque joueur
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.recalculatePermissions();
            player.updateCommands();
        }
    }
}
