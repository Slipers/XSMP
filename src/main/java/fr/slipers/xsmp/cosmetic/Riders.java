package fr.slipers.xsmp.cosmetic;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;

/**
 * Dit au jeu d'un joueur que des objets « montent » sur une entité, sans que ce soit vrai sur le serveur. Son jeu les
 * colle alors à elle, image par image, sans le moindre retard ; et pour le serveur, le joueur ne porte rien : ses
 * téléportations (Paper refuse d'emmener un joueur qui porte une entité vers un autre monde) ne sont pas touchées.
 */
final class Riders {

    private static boolean broken;
    private static Constructor<?> packet;
    private static Constructor<?> buffer;
    private static Method unpooled;
    private static Method writeVarInt;
    private static Method writeVarIntArray;
    private static Method handle;
    private static Field connection;
    private static Method send;

    private Riders() {
    }

    /** Ce que voit {@code viewer} : {@code riders} montés sur {@code vehicle} (liste vide : plus rien dessus). */
    static boolean send(Player viewer, Entity vehicle, Collection<? extends Entity> riders) {
        if (broken) {
            return false;
        }
        try {
            if (packet == null) {
                Class<?> friendly = Class.forName("net.minecraft.network.FriendlyByteBuf");
                Class<?> byteBuf = Class.forName("io.netty.buffer.ByteBuf");
                buffer = friendly.getConstructor(byteBuf);
                unpooled = Class.forName("io.netty.buffer.Unpooled").getMethod("buffer");
                writeVarInt = friendly.getMethod("writeVarInt", int.class);
                writeVarIntArray = friendly.getMethod("writeVarIntArray", int[].class);
                packet = Class.forName("net.minecraft.network.protocol.game.ClientboundSetPassengersPacket").getDeclaredConstructor(friendly);
                packet.setAccessible(true);
                handle = viewer.getClass().getMethod("getHandle");
                connection = handle.invoke(viewer).getClass().getField("connection");
                send = connection.getType().getMethod("send", Class.forName("net.minecraft.network.protocol.Packet"));
            }
            int[] ids = riders.stream().mapToInt(Entity::getEntityId).toArray();
            Object buf = buffer.newInstance(unpooled.invoke(null));
            writeVarInt.invoke(buf, vehicle.getEntityId());
            writeVarIntArray.invoke(buf, (Object) ids);
            Object conn = connection.get(handle.invoke(viewer));
            if (conn != null) {
                send.invoke(conn, packet.newInstance(buf));
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            org.bukkit.Bukkit.getLogger().warning("[XSMP] Cosmétiques : impossible de les accrocher aux joueurs (" + e + ").");
            return false;
        }
    }

    /** Où le jeu accroche ce qui monte sur ce mob, par rapport à ses pieds (le dos d'une vache, le dessus d'un slime...). */
    static org.bukkit.util.Vector seat(org.bukkit.entity.LivingEntity mob) {
        try {
            Object h = mob.getClass().getMethod("getHandle").invoke(mob);
            Class<?> entity = Class.forName("net.minecraft.world.entity.Entity");
            Object at = entity.getMethod("getPassengerRidingPosition", entity).invoke(h, h);
            Object feet = entity.getMethod("position").invoke(h);
            double[] d = new double[3];
            String[] axes = {"x", "y", "z"};
            for (int i = 0; i < 3; i++) {
                Field f = at.getClass().getField(axes[i]);
                d[i] = f.getDouble(at) - f.getDouble(feet);
            }
            return new org.bukkit.util.Vector(d[0], d[1], d[2]);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return new org.bukkit.util.Vector(0, mob.getHeight(), 0);
        }
    }

    static boolean works() {
        return !broken;
    }
}
