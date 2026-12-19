package fr.slipers.xsmp.util;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Envoi d'un paquet du jeu à un seul joueur, pour ce que Paper n'expose pas (classes du serveur, noms Mojang).
 */
public final class Packets {

    private static Method handle;
    private static Field connection;
    private static Method send;
    private static boolean failed;

    private Packets() {
    }

    /** Envoie le paquet (objet du serveur) au joueur. Renvoie false si c'est impossible sur ce serveur. */
    public static boolean send(Player player, Object packet) {
        if (failed) {
            return false;
        }
        try {
            if (send == null) {
                handle = player.getClass().getMethod("getHandle");
                connection = handle.invoke(player).getClass().getField("connection");
                send = connection.getType().getMethod("send", Class.forName("net.minecraft.network.protocol.Packet"));
            }
            Object conn = connection.get(handle.invoke(player));
            if (conn != null) {
                send.invoke(conn, packet);
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed = true;
            Bukkit.getLogger().warning("[XSMP] Envoi de paquets impossible sur ce serveur (" + e + ").");
            return false;
        }
    }
}
