package fr.slipers.xsmp.social;

import fr.slipers.xsmp.XSMPPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Team;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Un ♥ à côté du pseudo de ses amis dans la liste Tab, vu par soi seul. Le jeu n'a pas d'outil pour donner à chaque
 * joueur sa propre version de la liste : on envoie à chacun un « nom affiché » rien qu'à lui (paquet de la liste des
 * joueurs, fabriqué par réflexion), en recopiant le badge de rang. Si le jeu change et que ça ne marche plus, les
 * cœurs disparaissent simplement (message dans la console, une fois).
 */
final class TabHearts {

    private static final TextColor HEART = TextColor.fromHexString(Friends.COLOR);

    private final XSMPPlugin plugin;
    private final Friends friends;
    /** Pour chaque joueur : ceux qui ont un ♥ dans sa liste. */
    private final Map<UUID, Set<UUID>> shown = new HashMap<>();

    private boolean ready;
    private boolean broken;
    private Method getHandle;
    private Field connection;
    private Method send;
    private Constructor<?> singlePacket;
    private Constructor<?> entryPacket;
    private Method entries;
    private Object updateDisplayName;
    private Constructor<?> entryConstructor;
    private RecordComponent[] components;
    private int displayIndex = -1;
    private Method asVanilla;

    TabHearts(XSMPPlugin plugin, Friends friends) {
        this.plugin = plugin;
        this.friends = friends;
    }

    private boolean init(Player sample) {
        if (ready || broken) {
            return ready;
        }
        try {
            getHandle = sample.getClass().getMethod("getHandle");
            Object handle = getHandle.invoke(sample);
            connection = handle.getClass().getField("connection");
            Class<?> packetType = Class.forName("net.minecraft.network.protocol.Packet");
            send = connection.getType().getMethod("send", packetType);
            Class<?> packet = Class.forName("net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket");
            Class<?> action = Class.forName("net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket$Action");
            Class<?> entry = Class.forName("net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket$Entry");
            Class<?> serverPlayer = Class.forName("net.minecraft.server.level.ServerPlayer");
            Class<?> component = Class.forName("net.minecraft.network.chat.Component");
            updateDisplayName = action.getField("UPDATE_DISPLAY_NAME").get(null);
            singlePacket = packet.getConstructor(action, serverPlayer);
            entryPacket = packet.getConstructor(EnumSet.class, entry);
            entries = packet.getMethod("entries");
            components = entry.getRecordComponents();
            Class<?>[] types = new Class<?>[components.length];
            for (int i = 0; i < components.length; i++) {
                types[i] = components[i].getType();
                if (types[i] == component) {
                    displayIndex = i;
                }
            }
            entryConstructor = entry.getDeclaredConstructor(types);
            asVanilla = Class.forName("io.papermc.paper.adventure.PaperAdventure").getMethod("asVanilla", Component.class);
            if (displayIndex < 0) {
                throw new IllegalStateException("nom affiché introuvable dans la liste des joueurs");
            }
            ready = true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            plugin.getLogger().log(Level.WARNING, "Cœurs des amis dans la liste Tab indisponibles sur cette version du jeu", e);
        }
        return ready;
    }

    /** Envoie à {@code viewer} le nom de {@code target} dans sa liste (null : le nom normal, avec son badge). */
    private void sendName(Player viewer, Player target, Component name) {
        if (!init(viewer)) {
            return;
        }
        try {
            Object handle = getHandle.invoke(target);
            Object template = singlePacket.newInstance(updateDisplayName, handle);
            Object base = ((List<?>) entries.invoke(template)).getFirst();
            Object[] args = new Object[components.length];
            for (int i = 0; i < components.length; i++) {
                args[i] = components[i].getAccessor().invoke(base);
            }
            args[displayIndex] = name == null ? null : asVanilla.invoke(null, name);
            Object entry = entryConstructor.newInstance(args);
            Object packet = entryPacket.newInstance(actions(), entry);
            send.invoke(connection.get(getHandle.invoke(viewer)), packet);
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            ready = false;
            plugin.getLogger().log(Level.WARNING, "Cœurs des amis dans la liste Tab coupés", e);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private EnumSet<?> actions() {
        return EnumSet.of((Enum) updateDisplayName);
    }

    /** Le nom tel que la liste l'affiche (badge de rang, couleur), suivi d'un ♥. */
    private static Component heartName(Player viewer, Player target) {
        Team team = viewer.getScoreboard().getEntryTeam(target.getName());
        Component name = Component.text(target.getName());
        if (team == null) {
            return name.append(Component.text(" ♥", HEART));
        }
        if (team.hasColor()) {
            try {
                name = name.color(team.color());
            } catch (IllegalStateException ignored) {
                // couleur « reset » : pas de couleur
            }
        }
        return Component.empty().append(team.prefix()).append(name).append(team.suffix()).append(Component.text(" ♥", HEART))
                .colorIfAbsent(NamedTextColor.WHITE);
    }

    private boolean wants(Player viewer, Player target) {
        return viewer != target && friends.areFriends(viewer.getUniqueId(), target.getUniqueId())
                && friends.online(viewer, target.getUniqueId()) != null && viewer.canSee(target);
    }

    /** Met à jour les ♥ que {@code viewer} voit dans sa liste. */
    void refreshFor(Player viewer) {
        if (broken) {
            return;
        }
        Set<UUID> had = shown.computeIfAbsent(viewer.getUniqueId(), k -> new HashSet<>());
        for (Player target : Bukkit.getOnlinePlayers()) {
            boolean want = wants(viewer, target);
            if (want) {
                sendName(viewer, target, heartName(viewer, target));
                had.add(target.getUniqueId());
            } else if (had.remove(target.getUniqueId()) && viewer.canSee(target)) {
                sendName(viewer, target, null);
            }
        }
        had.removeIf(u -> Bukkit.getPlayer(u) == null);
    }

    void refreshPair(Player a, Player b) {
        refreshFor(a);
        refreshFor(b);
    }

    /** Toutes les 2 secondes : le jeu renvoie parfois la liste (déguisement, changement de rang). */
    void refreshAll() {
        if (broken) {
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (shown.containsKey(p.getUniqueId()) || friends.count(p.getUniqueId()) > 0) {
                refreshFor(p);
            }
        }
    }

    void forget(Player p) {
        shown.remove(p.getUniqueId());
        for (Set<UUID> set : shown.values()) {
            set.remove(p.getUniqueId());
        }
    }
}
