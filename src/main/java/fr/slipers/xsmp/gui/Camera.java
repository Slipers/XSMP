package fr.slipers.xsmp.gui;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Ce que voit le joueur pendant un menu plein écran, changé seulement chez lui (paquets envoyés à son client) :
 * <ul>
 *     <li>la caméra passe sur une autre entité (plus de barre d'objets ni de cœurs) ;</li>
 *     <li>ses mains sont vidées et son bras rendu invisible (sinon le jeu dessine quand même la main du joueur) ;</li>
 *     <li>son jeu le croit spectateur (plus de viseur ni de barre d'XP) et ses clics gauches sont captés à l'arrivée.</li>
 * </ul>
 * Le serveur, lui, ne change rien : mode de jeu, position, inventaire et visibilité restent les vrais.
 * Paper n'a pas d'API pour la caméra et l'invisibilité « pour soi seul » : on passe par les classes du serveur
 * (noms Mojang, stables depuis Paper 1.20.5).
 */
public final class Camera {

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

    private static Object delimiter;
    private static boolean bundleFailed;

    private static final String CLICKS = "xsmp_menu_clicks";
    private static Constructor<?> gameEventPacket;
    private static Object changeGameMode;
    private static boolean modeFailed;
    private static boolean clicksFailed;
    /** Méthodes « fire... » du contexte Netty, par nom de méthode du gestionnaire (appelées à chaque paquet reçu). */
    private static final Map<String, Method> forwards = new java.util.concurrent.ConcurrentHashMap<>();
    /** Joueurs dont les paquets sont groupés jusqu'à la fin du tick (délimiteur d'ouverture déjà envoyé). */
    private static final Set<Player> bundling = new HashSet<>();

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
    public static boolean set(Player viewer, Entity target) {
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

    /**
     * Groupe tout ce qui part vers lui jusqu'à la fin du tick (voir {@link #endBundles()}) : le client l'applique
     * d'un coup, dans la même image, au lieu de l'étaler sur deux (un menu à moitié changé, le temps d'une image).
     */
    static void bundleTick(Player viewer) {
        if (bundleFailed || bundling.contains(viewer)) {
            return;
        }
        try {
            init(viewer);
            sendPacket(viewer, delimiter(viewer));
            bundling.add(viewer);
        } catch (ReflectiveOperationException | RuntimeException e) {
            bundleFailed = true;
            org.bukkit.Bukkit.getLogger().warning("[XSMP] Menu plein écran : impossible de grouper les changements (" + e + ").");
        }
    }

    /**
     * Le délimiteur de groupe du jeu : il n'accepte que le sien (une seule instance), qu'on récupère en faisant
     * « dégrouper » un groupe vide par le serveur.
     */
    private static Object delimiter(Player viewer) throws ReflectiveOperationException {
        if (delimiter != null) {
            return delimiter;
        }
        Object pipeline = pipeline(viewer);
        Map<?, ?> handlers = (Map<?, ?>) pipeline.getClass().getMethod("toMap").invoke(pipeline);
        Class<?> unpacker = Class.forName("net.minecraft.network.PacketBundleUnpacker");
        Class<?> infoType = Class.forName("net.minecraft.network.protocol.BundlerInfo");
        Class<?> packetType = Class.forName("net.minecraft.network.protocol.Packet");
        Class<?> delimiterType = Class.forName("net.minecraft.network.protocol.BundleDelimiterPacket");
        Object empty = Class.forName("net.minecraft.network.protocol.game.ClientboundBundlePacket")
                .getConstructor(Iterable.class).newInstance(List.of());
        for (Object handler : handlers.values()) {
            if (!unpacker.isInstance(handler)) {
                continue;
            }
            Field field = unpacker.getDeclaredField("bundlerInfo");
            field.setAccessible(true);
            Object[] found = new Object[1];
            Consumer<Object> grab = packet -> {
                if (found[0] == null && delimiterType.isInstance(packet)) {
                    found[0] = packet;
                }
            };
            infoType.getMethod("unbundlePacket", packetType, Consumer.class).invoke(field.get(handler), empty, grab);
            if (found[0] != null) {
                delimiter = found[0];
                return delimiter;
            }
        }
        throw new IllegalStateException("délimiteur de groupe introuvable");
    }

    /**
     * Mode de jeu affiché par son jeu seulement (le serveur et la liste Tab gardent le vrai). En « spectateur », son
     * jeu ne dessine plus le viseur, la main, ni la barre d'XP ; la molette et les touches 1-9 suivent, elles, le mode
     * de la liste Tab : elles changent toujours d'objet (onglets du menu). Son clic gauche part alors en « action de
     * spectateur » au lieu d'un coup : voir {@link #listenClicks}. {@code spectator} faux : remet son vrai mode et ses
     * vraies capacités (vol). Renvoie false en cas d'échec.
     */
    public static boolean fakeSpectator(Player viewer, boolean spectator) {
        if (modeFailed) {
            return false;
        }
        try {
            init(viewer);
            if (gameEventPacket == null) {
                Class<?> packet = Class.forName("net.minecraft.network.protocol.game.ClientboundGameEventPacket");
                changeGameMode = packet.getField("CHANGE_GAME_MODE").get(null);
                gameEventPacket = packet.getConstructor(changeGameMode.getClass(), float.class);
            }
            float mode = spectator ? 3 : switch (viewer.getGameMode()) {
                case CREATIVE -> 1;
                case ADVENTURE -> 2;
                case SPECTATOR -> 3;
                default -> 0;
            };
            sendPacket(viewer, gameEventPacket.newInstance(changeGameMode, mode));
            if (!spectator) {
                viewer.setAllowFlight(viewer.getAllowFlight()); // renvoie ses vraies capacités (le mode les avait changées)
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            modeFailed = true;
            org.bukkit.Bukkit.getLogger().warning("[XSMP] Menu plein écran : impossible de cacher le viseur (" + e + ").");
            return false;
        }
    }

    /**
     * Ses clics gauches pendant le menu, quand son jeu le croit spectateur ({@link #fakeSpectator}) : il n'envoie plus
     * de coup mais une « action de spectateur », que le serveur ignore (pour lui, il ne l'est pas). On la capte à
     * l'arrivée, avant le serveur, et {@code onClick} est appelé (sur le fil réseau : à lui de repasser sur le fil
     * principal). {@code onClick} nul : arrête d'écouter. Renvoie false en cas d'échec.
     */
    static boolean listenClicks(Player viewer, Runnable onClick) {
        return listen(viewer, onClick, null);
    }

    /**
     * Comme {@link #listenClicks}, et {@code onLook} est appelé (fil réseau) après chaque mouvement de souris reçu,
     * une fois le paquet passé au serveur.
     */
    static boolean listen(Player viewer, Runnable onClick, Runnable onLook) {
        if (clicksFailed) {
            return false;
        }
        try {
            init(viewer);
            Object pipeline = pipeline(viewer);
            Class<?> pipelineType = Class.forName("io.netty.channel.ChannelPipeline");
            if (pipelineType.getMethod("get", String.class).invoke(pipeline, CLICKS) != null) {
                pipelineType.getMethod("remove", String.class).invoke(pipeline, CLICKS);
            }
            if (onClick == null) {
                return true;
            }
            Class<?> inbound = Class.forName("io.netty.channel.ChannelInboundHandler");
            Class<?> context = Class.forName("io.netty.channel.ChannelHandlerContext");
            Object handler = java.lang.reflect.Proxy.newProxyInstance(inbound.getClassLoader(), new Class<?>[]{inbound}, (proxy, method, args) -> {
                String name = method.getName();
                switch (name) {
                    case "handlerAdded", "handlerRemoved" -> {
                        return null;
                    }
                    case "hashCode" -> {
                        return System.identityHashCode(proxy);
                    }
                    case "equals" -> {
                        return proxy == args[0];
                    }
                    case "toString" -> {
                        return CLICKS;
                    }
                    default -> {
                    }
                }
                if (name.equals("channelRead") && args[1].getClass().getSimpleName().equals("ServerboundSpectatorActionPacket")) {
                    onClick.run();
                    return null; // inutile au serveur
                }
                boolean look = onLook != null && name.equals("channelRead")
                        && args[1].getClass().getName().startsWith("net.minecraft.network.protocol.game.ServerboundMovePlayerPacket");
                // Tout le reste passe tel quel au gestionnaire suivant (channelRead -> fireChannelRead...)
                Method forward = forwards.computeIfAbsent(name, n -> {
                    Class<?>[] types = java.util.Arrays.copyOfRange(method.getParameterTypes(), 1, method.getParameterCount());
                    try {
                        return context.getMethod("fire" + Character.toUpperCase(n.charAt(0)) + n.substring(1), types);
                    } catch (NoSuchMethodException e) {
                        throw new IllegalStateException(e);
                    }
                });
                try {
                    forward.invoke(args[0], java.util.Arrays.copyOfRange(args, 1, args.length));
                } catch (java.lang.reflect.InvocationTargetException e) {
                    throw e.getCause();
                }
                if (look) {
                    onLook.run(); // après le paquet : le serveur le traite avant la tâche lancée par onLook
                }
                return null;
            });
            pipelineType.getMethod("addBefore", String.class, String.class, Class.forName("io.netty.channel.ChannelHandler"))
                    .invoke(pipeline, "packet_handler", CLICKS, handler);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            clicksFailed = true;
            org.bukkit.Bukkit.getLogger().warning("[XSMP] Menu plein écran : impossible de capter les clics (" + e + ").");
            return false;
        }
    }

    private static Method trackedEntity;
    private static Method sendChanges;
    private static boolean flushFailed;

    /**
     * Envoie tout de suite les changements d'une entité (position, aspect) aux joueurs qui la voient, sans attendre
     * la fin du tick. À appeler sur le fil principal.
     */
    static void flush(Entity entity) {
        if (flushFailed || entity == null || !entity.isValid()) {
            return;
        }
        try {
            Object handle = entity.getClass().getMethod("getHandle").invoke(entity);
            if (trackedEntity == null) {
                trackedEntity = Class.forName("net.minecraft.world.entity.Entity").getMethod("moonrise$getTrackedEntity");
                sendChanges = Class.forName("net.minecraft.server.level.ServerEntity").getMethod("sendChanges");
            }
            Object tracked = trackedEntity.invoke(handle);
            if (tracked != null) {
                sendChanges.invoke(tracked.getClass().getField("serverEntity").get(tracked));
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            flushFailed = true;
            org.bukkit.Bukkit.getLogger().warning("[XSMP] Menu plein écran : envoi immédiat de la flèche impossible (" + e + ").");
        }
    }

    /** Pour lancer une tâche sur le fil principal dès que possible (entre deux ticks, comme les paquets reçus). */
    static java.util.concurrent.Executor mainThread() {
        try {
            Object server = org.bukkit.Bukkit.getServer().getClass().getMethod("getServer").invoke(org.bukkit.Bukkit.getServer());
            if (server instanceof java.util.concurrent.Executor executor) {
                return executor;
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // repli : au tick suivant
        }
        return null;
    }

    /** Chaîne Netty de sa connexion. */
    private static Object pipeline(Player viewer) throws ReflectiveOperationException {
        Object listener = connection.get(playerHandle.invoke(viewer));
        Object conn = listener.getClass().getField("connection").get(listener);
        Object channel = conn.getClass().getField("channel").get(conn);
        return channel.getClass().getMethod("pipeline").invoke(channel);
    }

    /** Fin du tick : referme les groupes ouverts (sans quoi le client garderait tout pour lui). */
    static void endBundles() {
        for (Player p : bundling) {
            try {
                if (p.isOnline()) {
                    sendPacket(p, delimiter);
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // déconnecté entre-temps
            }
        }
        bundling.clear();
    }

    /** Cache (ou remontre) ses mains, chez lui seulement : objets tenus vidés, bras invisible. */
    public static void hideHands(Player viewer, boolean hide) {
        if (hide) {
            ItemStack air = ItemStack.empty();
            // Armure aussi : pendant l'animation d'entrée, la caméra passe derrière sa tête
            viewer.sendEquipmentChange(viewer, Map.of(EquipmentSlot.HAND, air, EquipmentSlot.OFF_HAND, air,
                    EquipmentSlot.HEAD, air, EquipmentSlot.CHEST, air, EquipmentSlot.LEGS, air, EquipmentSlot.FEET, air));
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
