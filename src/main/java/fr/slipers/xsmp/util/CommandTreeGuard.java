package fr.slipers.xsmp.util;

import com.destroystokyo.paper.event.brigadier.AsyncPlayerSendCommandsEvent;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Filet de sécurité depuis Minecraft 26.4.1 : le jeu n'envoie plus aux joueurs que des arguments de commande
 * « sérialisables ». Un autre plugin qui ajoute encore, au moment de l'envoi, des arguments Brigadier bruts (texte,
 * nombre... : LuckPerms le fait pour son autocomplétion) fait échouer tout l'envoi, et le joueur n'a plus aucune
 * commande ni autocomplétion (seulement ceux qui ont le droit de voir ces commandes : les admins).
 * <p>
 * Juste avant l'envoi, on convertit ces arguments comme Paper le fait pour les commandes de sa propre API ; ceux
 * qu'on ne sait pas convertir sont retirés de la liste envoyée (la commande marche toujours, sans autocomplétion).
 * Sur un serveur plus ancien (pas de conversion nécessaire), le filet ne fait rien.
 */
public final class CommandTreeGuard implements Listener {

    private final Logger logger;
    /** Commandes déjà signalées dans la console (une fois chacune). */
    private final Set<String> reported = ConcurrentHashMap.newKeySet();
    private volatile boolean disabled;
    private Class<?> serializable;
    private Method canConvert;
    private Method convert;
    private Field children;
    private Field arguments;

    public CommandTreeGuard(Logger logger) {
        this.logger = logger;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSend(AsyncPlayerSendCommandsEvent<?> event) {
        if (disabled) {
            return;
        }
        // Des nœuds peuvent être partagés entre joueurs (ajoutés tels quels par un plugin) : un envoi à la fois
        synchronized (this) {
            try {
                if (serializable == null && !init()) {
                    disabled = true;
                    return;
                }
                fix(event.getCommandNode(), "", Collections.newSetFromMap(new IdentityHashMap<>()));
            } catch (ReflectiveOperationException | RuntimeException e) {
                disabled = true;
                logger.warning("Réparation des commandes envoyées aux joueurs désactivée : " + e);
            }
        }
    }

    private boolean init() throws ReflectiveOperationException {
        try {
            serializable = Class.forName("net.minecraft.commands.arguments.SerializableArgument$BrigadierWrapper");
        } catch (ClassNotFoundException e) {
            return false; // avant la 26.4.1 : tous les arguments s'envoient
        }
        Class<?> mapper = Class.forName("io.papermc.paper.command.brigadier.argument.SerializableArgumentMapper");
        canConvert = mapper.getMethod("canMapToSerializable", com.mojang.brigadier.arguments.ArgumentType.class);
        convert = mapper.getMethod("serializableOrThrow", ArgumentCommandNode.class);
        children = CommandNode.class.getDeclaredField("children");
        children.setAccessible(true);
        arguments = CommandNode.class.getDeclaredField("arguments");
        arguments.setAccessible(true);
        return true;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void fix(CommandNode<?> node, String path, Set<CommandNode<?>> seen) throws ReflectiveOperationException {
        if (!seen.add(node)) {
            return;
        }
        for (CommandNode<?> child : new ArrayList<>(node.getChildren())) {
            CommandNode<?> next = child;
            String where = path + " " + child.getName();
            if (child instanceof ArgumentCommandNode<?, ?> argument && !serializable.isInstance(argument.getType())) {
                ((Map<?, ?>) children.get(node)).remove(child.getName());
                ((Map<?, ?>) arguments.get(node)).remove(child.getName());
                if ((boolean) canConvert.invoke(null, argument.getType())) {
                    next = (CommandNode<?>) convert.invoke(null, argument);
                    ((CommandNode) node).addChild(next);
                    report(where, "converti");
                } else {
                    next = null;
                    report(where, "retiré de l'autocomplétion (type inconnu : " + argument.getType() + ")");
                }
            }
            if (next != null) {
                fix(next, where, seen);
            }
        }
    }

    private void report(String where, String what) {
        String command = where.trim().split(" ")[0];
        if (reported.add(command)) {
            logger.info("Commande /" + command + " d'un autre plugin : argument « " + where.trim() + " » " + what
                    + " pour Minecraft 26.4.1 (sinon les joueurs qui la voient n'ont plus aucune commande).");
        }
    }
}
