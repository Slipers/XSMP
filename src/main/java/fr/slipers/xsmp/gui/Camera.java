package fr.slipers.xsmp.gui;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

/**
 * Ce que voit le joueur pendant un menu plein écran, changé seulement chez lui (paquets envoyés à son client) :
 * <ul>
 *     <li>la caméra passe sur une autre entité (plus de barre d'objets ni de cœurs) ;</li>
 *     <li>ses mains sont vidées et son bras rendu invisible (sinon le jeu dessine quand même la main du joueur).</li>
 * </ul>
 * Le serveur, lui, ne change rien : mode de jeu, position, inventaire et visibilité restent les vrais.
 * Paper n'a pas d'API pour la caméra et l'invisibilité « pour soi seul » : on passe par les classes du serveur
 * (noms Mojang, stables depuis Paper 1.20.5).
 */
final class Camera {

    private static final byte INVISIBLE = 0x20;

    private static Method playerHandle;
    private static Field connection;
    private static Method send;
    private static Constructor<?> cameraPacket;
    private static boolean failed;

    private static Object flagsAccessor;
    private static Method entityData;
    private static Method dataGet;
    private static Method valueCreate;
    private static Constructor<?> dataPacket;
    private static boolean dataFailed;

    private Camera() {
    }

    private static void init(Player viewer) throws ReflectiveOperationException {
        if (send == null) {
            Class<?> packetType = Class.forName("net.minecraft.network.protocol.Packet");
            playerHandle = viewer.getClass().getMethod("getHandle");
            connection = playerHandle.invoke(viewer).getClass().getField("connection");
            send = connection.getType().getMethod("send", packetType);
        }
    }

    private static void sendPacket(Player viewer, Object packet) throws ReflectiveOperationException {
        send.invoke(connection.get(playerHandle.invoke(viewer)), packet);
    }

    /** Fait voir le joueur par cette entité ({@code target} = lui-même pour revenir à la normale). Renvoie false en cas d'échec. */
    static boolean set(Player viewer, Entity target) {
        if (failed) {
            return false;
        }
        try {
            init(viewer);
            if (cameraPacket == null) {
                Class<?> nmsEntity = Class.forName("net.minecraft.world.entity.Entity");
                cameraPacket = Class.forName("net.minecraft.network.protocol.game.ClientboundSetCameraPacket").getConstructor(nmsEntity);
            }
            sendPacket(viewer, cameraPacket.newInstance(target.getClass().getMethod("getHandle").invoke(target)));
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed = true;
            org.bukkit.Bukkit.getLogger().warning("[XSMP] Menu plein écran : impossible de changer la caméra (" + e + ").");
            return false;
        }
    }

    /** Cache (ou remontre) ses mains, chez lui seulement : objets tenus vidés, bras invisible. */
    static void hideHands(Player viewer, boolean hide) {
        if (hide) {
            ItemStack air = ItemStack.empty();
            viewer.sendEquipmentChange(viewer, Map.of(EquipmentSlot.HAND, air, EquipmentSlot.OFF_HAND, air));
        } else {
            viewer.updateInventory();
        }
        selfInvisible(viewer, hide);
    }

    /** Le joueur se voit invisible (ou de nouveau tel qu'il est) ; les autres le voient comme d'habitude. */
    private static void selfInvisible(Player viewer, boolean invisible) {
        if (dataFailed) {
            return;
        }
        try {
            init(viewer);
            if (dataPacket == null) {
                Class<?> nmsEntity = Class.forName("net.minecraft.world.entity.Entity");
                Field field = nmsEntity.getDeclaredField("DATA_SHARED_FLAGS_ID");
                field.setAccessible(true);
                flagsAccessor = field.get(null);
                Class<?> accessorType = Class.forName("net.minecraft.network.syncher.EntityDataAccessor");
                entityData = nmsEntity.getMethod("getEntityData");
                dataGet = entityData.getReturnType().getMethod("get", accessorType);
                valueCreate = Class.forName("net.minecraft.network.syncher.SynchedEntityData$DataValue").getMethod("create", accessorType, Object.class);
                dataPacket = Class.forName("net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket").getConstructor(int.class, List.class);
            }
            byte flags = (Byte) dataGet.invoke(entityData.invoke(playerHandle.invoke(viewer)), flagsAccessor);
            byte shown = invisible ? (byte) (flags | INVISIBLE) : flags;
            sendPacket(viewer, dataPacket.newInstance(viewer.getEntityId(), List.of(valueCreate.invoke(null, flagsAccessor, shown))));
        } catch (ReflectiveOperationException | RuntimeException e) {
            dataFailed = true;
            org.bukkit.Bukkit.getLogger().warning("[XSMP] Menu plein écran : impossible de cacher le bras du joueur (" + e + ").");
        }
    }
}
