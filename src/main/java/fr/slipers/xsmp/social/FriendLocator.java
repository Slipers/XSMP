package fr.slipers.xsmp.social;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Packets;
import org.bukkit.Bukkit;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Les amis sur la barre de localisation du jeu (le repère au-dessus de la barre d'XP) : un repère rose par ami en ligne
 * dans le même monde, s'il l'autorise ({@link Friends.Option#LOCATOR}), envoyé à toi seul.
 * <p>
 * Quand la règle du jeu {@code locator_bar} est active, le jeu montre déjà tout le monde à tout le monde : on ne fait
 * rien. Pendant un menu plein écran, les repères sont retirés (la barre s'afficherait par-dessus le menu).
 */
final class FriendLocator {

    /** Rose des amis (comme le ♥ du chat). */
    private static final int COLOR = 0xFF6B81;

    private final XSMPPlugin plugin;
    private final Friends friends;
    /** Repères envoyés : joueur → (ami → position envoyée, en bloc). */
    private final Map<UUID, Map<UUID, Long>> shown = new HashMap<>();
    private Method add;
    private Method update;
    private Method remove;
    private Constructor<?> blockPos;
    private Object icon;
    private boolean failed;

    FriendLocator(XSMPPlugin plugin, Friends friends) {
        this.plugin = plugin;
        this.friends = friends;
    }

    /** Met à jour les repères de tout le monde (appelé tous les 5 ticks). */
    void tick() {
        if (failed) {
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            refresh(p);
        }
        shown.keySet().removeIf(id -> Bukkit.getPlayer(id) == null);
    }

    /** Retire tous ses repères (changement de monde, arrêt du plugin). */
    void clear(Player p) {
        Map<UUID, Long> sent = shown.remove(p.getUniqueId());
        if (sent != null && !failed) {
            for (UUID friend : sent.keySet()) {
                send(p, () -> remove.invoke(null, id(friend)));
            }
        }
    }

    void forget(UUID player) {
        shown.remove(player);
    }

    private void refresh(Player p) {
        Map<UUID, Long> sent = shown.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
        Map<UUID, Location> want = new HashMap<>();
        if (!Boolean.TRUE.equals(p.getWorld().getGameRuleValue(GameRules.LOCATOR_BAR)) && !plugin.worldMenus().isOpen(p)) {
            for (UUID u : friends.friends(p)) {
                Player f = friends.online(p, u);
                if (f != null && f.getWorld().equals(p.getWorld()) && friends.option(u, Friends.Option.LOCATOR)) {
                    want.put(u, f.getLocation());
                }
            }
        }
        for (Iterator<Map.Entry<UUID, Long>> it = sent.entrySet().iterator(); it.hasNext(); ) {
            UUID friend = it.next().getKey();
            if (!want.containsKey(friend)) {
                it.remove();
                send(p, () -> remove.invoke(null, id(friend)));
            }
        }
        for (Map.Entry<UUID, Location> e : want.entrySet()) {
            Location l = e.getValue();
            long key = (long) l.getBlockX() << 38 | ((long) l.getBlockZ() & 0x3FFFFFFL) << 12 | (l.getBlockY() & 0xFFFL);
            Long before = sent.put(e.getKey(), key);
            if (before == null || before != key) {
                Method how = before == null ? add : update;
                UUID friend = e.getKey();
                send(p, () -> how.invoke(null, id(friend), icon(), blockPos.newInstance(l.getBlockX(), l.getBlockY(), l.getBlockZ())));
            }
        }
    }

    /** Identifiant du repère : pas celui du joueur, pour ne jamais toucher aux repères du jeu lui-même. */
    private static UUID id(UUID friend) {
        return UUID.nameUUIDFromBytes(("xsmp-friend:" + friend).getBytes(StandardCharsets.UTF_8));
    }

    private interface PacketMaker {
        Object make() throws ReflectiveOperationException;
    }

    private void send(Player p, PacketMaker maker) {
        if (failed) {
            return;
        }
        try {
            init();
            Packets.send(p, maker.make());
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed = true;
            plugin.getLogger().warning("Amis sur la barre de localisation désactivés : " + e);
        }
    }

    private void init() throws ReflectiveOperationException {
        if (add != null) {
            return;
        }
        Class<?> packet = Class.forName("net.minecraft.network.protocol.game.ClientboundTrackedWaypointPacket");
        Class<?> iconType = Class.forName("net.minecraft.world.waypoints.Waypoint$Icon");
        Class<?> vec = Class.forName("net.minecraft.core.Vec3i");
        add = packet.getMethod("addWaypointPosition", UUID.class, iconType, vec);
        update = packet.getMethod("updateWaypointPosition", UUID.class, iconType, vec);
        remove = packet.getMethod("removeWaypoint", UUID.class);
        blockPos = Class.forName("net.minecraft.core.BlockPos").getConstructor(int.class, int.class, int.class);
    }

    private Object icon() throws ReflectiveOperationException {
        if (icon == null) {
            Class<?> iconType = Class.forName("net.minecraft.world.waypoints.Waypoint$Icon");
            Object made = iconType.getConstructor().newInstance();
            iconType.getField("color").set(made, Optional.of(COLOR));
            icon = made;
        }
        return icon;
    }
}
