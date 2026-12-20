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
    /** Posée par l'appelant (1.4.1+) : il garde lui-même la mise à jour pour le redémarrage en cas d'échec. */
    public static final String PROP_KEEP = "xsmp.hotswap.keep-update";
    /** Posée ici quand le nouveau jar est refusé (pas un plugin XSMP valide) : il ne faut pas l'installer. */
    public static final String PROP_REJECTED = "xsmp.hotswap.rejected";

    private HotSwap() {
    }

    public static String swap(Plugin old, File jar, File work) throws Exception {
        Logger log = Bukkit.getLogger();
        PluginManager pm = Bukkit.getPluginManager();
        System.clearProperty(PROP_REJECTED);
        Path update = null;
        Path installed;
        Path previous;
        try {
            Path dir = work.toPath();
            Files.createDirectories(dir);
            previous = dir.resolve("previous.jar");
            Path incoming = dir.resolve("incoming.jar");
            Path updates = Bukkit.getUpdateFolderFile().toPath();
            update = updates.resolve(jar.getName());
            if (!Files.exists(update)) {
                update = updates.resolve("XSMP.jar");
            }
            // Paper copie la mise à jour sur le jar actuel puis lui donne le nom du fichier de mise à jour
            installed = jar.toPath().resolveSibling(update.getFileName());
            if (!Files.exists(update)) {
                System.setProperty(PROP_REJECTED, "true");
                throw new IllegalStateException("aucune mise à jour dans " + updates);
            }
            // Vérifie le nouveau jar AVANT de décharger quoi que ce soit (l'ancienne version reste en place si ça ne va pas)
            try {
                validate(update, old.getName());
            } catch (Exception e) {
                System.setProperty(PROP_REJECTED, "true");
                throw e;
            }
            // Une version qui a déjà cassé XSMP en s'installant à chaud ici ne réessaie pas : elle attend le redémarrage
            if (Files.exists(dir.resolve(failedMarker()))) {
                throw new IllegalStateException("l'installation à chaud de cette version a déjà échoué sur ce serveur");
            }
            checkCanForget(pm, old);
            Files.copy(jar.toPath(), previous, StandardCopyOption.REPLACE_EXISTING);
            Files.copy(update, incoming, StandardCopyOption.REPLACE_EXISTING);
        } catch (Throwable t) {
            // Rien n'a encore été déchargé : l'ancienne version continue de tourner
            if (System.getProperty(PROP_REJECTED) != null) {
                log.warning("[XSMP] Mise à jour refusée : " + describe(t));
                throw new Exception(describe(t), t);
            }
            log.log(Level.SEVERE, "[XSMP] Installation à chaud impossible (rien n'a été déchargé, l'ancienne version reste en place)", t);
            String later = keepForRestart(update, log) ? " ; elle sera installée au prochain redémarrage" : "";
            throw new Exception(describe(t) + later, t);
        }

        unload(pm, old);
        Plugin fresh = null;
        try {
            // Paper n'installe pas toujours plugins/update/<jar> pendant que le serveur tourne : on le pose nous-mêmes
            if (Files.exists(update)) {
                Path from = update;
                retry(() -> Files.copy(from, jar.toPath(), StandardCopyOption.REPLACE_EXISTING));
                Files.deleteIfExists(update);
            }
            fresh = load(pm, jar);
            if (!fresh.isEnabled()) {
                throw new IllegalStateException("la nouvelle version ne s'est pas activée (voir la console)");
            }
            return fresh.getPluginMeta().getVersion();
        } catch (Throwable t) {
            log.log(Level.SEVERE, "[XSMP] Échec de l'installation à chaud, retour à la version précédente", t);
            String reason = describe(t);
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
                try {
                    Files.writeString(work.toPath().resolve(failedMarker()), "XSMP n'a pas pu être remis en place : " + describe(r) + System.lineSeparator());
                } catch (Throwable ignored) {
                    // tant pis
                }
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

    /**
     * Décharge complètement le plugin. Ne lève jamais d'exception : une étape qui échoue est notée dans la console
     * et on continue, pour ne jamais laisser le serveur à moitié déchargé.
     */
    private static void unload(PluginManager pm, Plugin plugin) {
        Logger log = Bukkit.getLogger();
        ClassLoader loader = plugin.getClass().getClassLoader();
        if (plugin.isEnabled()) {
            // onDisable + écouteurs + tâches ; Paper ferme aussi le chargeur de classes du plugin
            try {
                pm.disablePlugin(plugin);
            } catch (Throwable t) {
                log.log(Level.WARNING, "[XSMP] Erreur pendant la désactivation de " + plugin.getName() + " (on continue)", t);
            }
        }
        try {
            removeCommands(plugin, loader);
        } catch (Throwable t) {
            log.log(Level.WARNING, "[XSMP] Les commandes de l'ancienne version n'ont pas toutes été retirées (on continue)", t);
        }
        try {
            forget(pm, plugin);
        } catch (Throwable t) {
            log.log(Level.WARNING, "[XSMP] L'ancienne version n'a pas pu être retirée de toutes les listes de Paper (on continue)", t);
        }
        if (loader instanceof Closeable closeable) {
            try {
                closeable.close();
            } catch (Throwable ignored) {
                // déjà fermé
            }
        }
    }

    private static void removeCommands(Plugin plugin, ClassLoader loader) {
        CommandMap map = Bukkit.getCommandMap();
        Map<String, Command> known = map.getKnownCommands();
        // Copie d'abord la liste (un autre thread peut lire l'arbre des commandes en même temps)
        List<Map.Entry<String, Command>> entries = null;
        for (int attempt = 0; entries == null; attempt++) {
            try {
                entries = new ArrayList<>(known.entrySet());
            } catch (java.util.ConcurrentModificationException e) {
                if (attempt >= 4) {
                    throw e;
                }
            }
        }
        List<String> labels = new ArrayList<>();
        for (Map.Entry<String, Command> entry : entries) {
            Command command = entry.getValue();
            boolean owned = command instanceof PluginIdentifiableCommand pic && pic.getPlugin() == plugin;
            if (owned || (command != null && command.getClass().getClassLoader() == loader)) {
                labels.add(entry.getKey());
            }
        }
        for (String label : labels) {
            try {
                Command command = known.remove(label);
                if (command != null) {
                    command.unregister(map);
                }
            } catch (RuntimeException e) {
                Bukkit.getLogger().log(Level.WARNING, "[XSMP] Commande /" + label + " pas retirée", e);
            }
        }
    }

    /** Fichier qui interdit de réessayer à chaud la version visée après un échec grave. */
    private static String failedMarker() {
        return "failed-" + System.getProperty(PROP_TARGET, "inconnue") + ".txt";
    }

    /** Message lisible pour une erreur (jamais « null »). */
    static String describe(Throwable t) {
        String message = t.getMessage();
        String type = t.getClass().getSimpleName().isEmpty() ? t.getClass().getName() : t.getClass().getSimpleName();
        if (message == null || message.isBlank()) {
            return type;
        }
        return t instanceof IllegalStateException ? message : type + " : " + message;
    }

    /**
     * Garde une copie de la mise à jour sous un autre nom pour que Paper l'installe au prochain redémarrage
     * (Paper reconnaît le plugin à son nom dans plugin.yml, pas au nom du fichier). Les versions 1.3.x de XSMP
     * suppriment plugins/update/XSMP.jar après un échec : la copie, elle, reste.
     */
    private static boolean keepForRestart(Path update, Logger log) {
        if (update == null || !Files.exists(update)) {
            return false;
        }
        if (System.getProperty(PROP_KEEP) != null) {
            return true; // la version qui appelle s'en occupe
        }
        String version = System.getProperty(PROP_TARGET, "nouvelle");
        Path copy = update.resolveSibling("XSMP-" + version + ".jar");
        try {
            Files.copy(update, copy, StandardCopyOption.REPLACE_EXISTING);
        } catch (Throwable e) {
            log.log(Level.WARNING, "[XSMP] Impossible de garder la mise à jour pour le prochain redémarrage", e);
            return false;
        }
        log.warning("[XSMP] XSMP v" + version + " sera installée au prochain redémarrage du serveur.");
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.hasPermission("xsmp.admin")) {
                player.sendRichMessage("<gold>XSMP</gold> <dark_gray>»</dark_gray> <yellow>L'installation à chaud de XSMP v" + version
                        + " n'a pas marché (détails dans la console) : elle sera installée au prochain redémarrage.</yellow> "
                        + "<gray>(/xsmp restart 1m)");
            }
        }
        return true;
    }

    /** Le gestionnaire de plugins de Paper (celui qui sait quels plugins sont chargés), ou null. */
    private static Object instanceManager(PluginManager pm) {
        Object paper = field(pm, "paperPluginManager");
        if (paper == null) {
            try {
                Class<?> impl = Class.forName("io.papermc.paper.plugin.manager.PaperPluginManagerImpl", false, Bukkit.class.getClassLoader());
                paper = impl.getMethod("getInstance").invoke(null);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                return null;
            }
        }
        return paper == null ? null : field(paper, "instanceManager");
    }

    /**
     * Vérifie AVANT de décharger quoi que ce soit qu'on saura retirer le plugin des listes de Paper
     * (sinon Paper refusera de recharger un plugin du même nom et le serveur se retrouverait sans XSMP).
     */
    private static void checkCanForget(PluginManager pm, Plugin plugin) {
        Object instances = instanceManager(pm);
        if (instances == null) {
            throw new IllegalStateException("gestionnaire de plugins de Paper introuvable");
        }
        if (!(field(instances, "lookupNames") instanceof Map<?, ?> names) || !(field(instances, "plugins") instanceof List<?> list)) {
            throw new IllegalStateException("listes de plugins de Paper introuvables");
        }
        if (!names.containsValue(plugin) || !list.contains(plugin)) {
            throw new IllegalStateException("le plugin n'est pas dans les listes de Paper");
        }
        // Test réversible : les listes doivent pouvoir être modifiées
        @SuppressWarnings("unchecked")
        Map<Object, Object> map = (Map<Object, Object>) names;
        Object key = null;
        for (Map.Entry<Object, Object> e : map.entrySet()) {
            if (e.getValue() == plugin) {
                key = e.getKey();
                break;
            }
        }
        map.put(key, map.get(key));
    }

    /**
     * Retire le plugin des listes de Paper (sinon impossible de le recharger). Ne touche qu'aux listes de plugins
     * connues : d'autres plugins (LuckPerms...) remplacent certaines listes de Paper par des versions à eux.
     */
    private static void forget(PluginManager pm, Plugin plugin) {
        Logger log = Bukkit.getLogger();
        Object instances = instanceManager(pm);
        for (Object holder : new Object[]{instances, pm}) {
            if (holder == null) {
                continue;
            }
            for (String name : new String[]{"plugins", "lookupNames"}) {
                try {
                    Object value = field(holder, name);
                    if (value instanceof List<?> list) {
                        list.removeIf(p -> p == plugin);
                    } else if (value instanceof Map<?, ?> map) {
                        map.entrySet().removeIf(e -> e.getValue() == plugin);
                    }
                } catch (Throwable t) {
                    log.log(Level.WARNING, "[XSMP] Impossible de retirer " + plugin.getName() + " de " + holder.getClass().getSimpleName() + "." + name, t);
                }
            }
        }
        if (instances != null) {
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
        Plugin still = pm.getPlugin(plugin.getName());
        if (still != null) {
            log.severe("[XSMP] Paper connaît encore " + still.getName() + " v" + still.getPluginMeta().getVersion()
                    + " après le déchargement : le rechargement va échouer.");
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
