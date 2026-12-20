package fr.slipers.xsmp.social;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.chat.Emojis;
import fr.slipers.xsmp.command.XsmpCommand;
import fr.slipers.xsmp.feature.PlayerSettings.Setting;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Messages privés : /msg (et /tell, /w…), /r pour répondre au dernier, /ignorer pour ne plus rien recevoir de
 * quelqu'un (ni message, ni demande d'ami). Son de notification selon le réglage « Son des mentions ».
 */
public final class PrivateMessages implements Listener {

    private static final String COLOR = "#c8a2ff";

    private final XSMPPlugin plugin;
    private final Map<UUID, UUID> lastPartner = new HashMap<>();

    public PrivateMessages(XSMPPlugin plugin) {
        this.plugin = plugin;
        if (plugin.network() != null) {
            plugin.network().on("pm", this::receive);
        }
    }

    // ───────────────────────────── Entre serveurs (lobby ↔ SMP) ─────────────────────────────

    /** Message privé à un joueur connecté sur un autre serveur du réseau. */
    private String sendRemote(Player from, UUID to, String toName, String raw) {
        if (friends().ignores(to, from.getUniqueId()) && !from.hasPermission(Perms.ADMIN)) {
            return toName + " ne reçoit pas tes messages.";
        }
        if (friends().ignores(from.getUniqueId(), to)) {
            return "Tu ignores " + toName + " : /ignorer " + toName + " pour lui écrire.";
        }
        Component message = Emojis.apply(Component.text(raw));
        from.sendMessage(Text.mm("<dark_gray>[<" + COLOR + ">moi → " + Text.escape(toName) + "</" + COLOR + ">] </dark_gray>").append(message.colorIfAbsent(
                net.kyori.adventure.text.format.NamedTextColor.GRAY)));
        com.google.gson.JsonObject b = new com.google.gson.JsonObject();
        b.addProperty("from", from.getUniqueId().toString());
        b.addProperty("fromName", from.getName());
        b.addProperty("text", raw);
        plugin.network().toPlayer(to, "pm", b);
        lastPartner.put(from.getUniqueId(), to);
        return null;
    }

    /** Message privé arrivé d'un autre serveur. */
    private void receive(Player to, com.google.gson.JsonObject b) {
        UUID from = UUID.fromString(b.get("from").getAsString());
        if (friends().ignores(to.getUniqueId(), from)) {
            return;
        }
        String fromName = Text.escape(b.get("fromName").getAsString());
        Component message = Emojis.apply(Component.text(b.get("text").getAsString()));
        to.sendMessage(Text.mm("<click:suggest_command:'/msg " + fromName + " '><hover:show_text:'<gray>Répondre à " + fromName + "'>"
                + "<dark_gray>[<" + COLOR + ">" + fromName + " → moi</" + COLOR + ">] </dark_gray></hover></click>").append(message.colorIfAbsent(
                net.kyori.adventure.text.format.NamedTextColor.WHITE)));
        if (plugin.settings().get(to, Setting.MENTION_SOUND)) {
            to.playSound(to.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.8f);
        }
        lastPartner.put(to.getUniqueId(), from);
    }

    /** Joueur connecté sur un autre serveur du réseau, par son pseudo (null sinon). */
    private UUID remote(String name) {
        if (plugin.network() == null || !plugin.network().active()) {
            return null;
        }
        UUID id = plugin.network().idOf(name);
        return id != null && friends().elsewhere(id) != null ? id : null;
    }

    private Friends friends() {
        return plugin.friends();
    }

    /** Envoie un message privé ; renvoie une erreur, ou null. */
    public String send(Player from, Player to, String raw) {
        if (to == from) {
            return "Tu ne peux pas t'écrire à toi-même.";
        }
        if (friends().ignores(to.getUniqueId(), from.getUniqueId()) && !from.hasPermission(Perms.ADMIN)) {
            return to.getName() + " ne reçoit pas tes messages.";
        }
        if (friends().ignores(from.getUniqueId(), to.getUniqueId())) {
            return "Tu ignores " + to.getName() + " : /ignorer " + to.getName() + " pour lui écrire.";
        }
        Component message = Emojis.apply(Component.text(raw));
        String toName = Text.escape(to.getName());
        String fromName = Text.escape(from.getName());
        from.sendMessage(Text.mm("<dark_gray>[<" + COLOR + ">moi → " + toName + "</" + COLOR + ">] </dark_gray>").append(message.colorIfAbsent(
                net.kyori.adventure.text.format.NamedTextColor.GRAY)));
        to.sendMessage(Text.mm("<click:suggest_command:'/msg " + fromName + " '><hover:show_text:'<gray>Répondre à " + fromName + "'>"
                + "<dark_gray>[<" + COLOR + ">" + fromName + " → moi</" + COLOR + ">] </dark_gray></hover></click>").append(message.colorIfAbsent(
                net.kyori.adventure.text.format.NamedTextColor.WHITE)));
        if (plugin.settings().get(to, Setting.MENTION_SOUND)) {
            to.playSound(to.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.8f);
        }
        lastPartner.put(from.getUniqueId(), to.getUniqueId());
        lastPartner.put(to.getUniqueId(), from.getUniqueId());
        return null;
    }

    /** Joueur en ligne que {@code viewer} a le droit de connaître (même règles que /stats). */
    private Player visible(Player viewer, String name) {
        Player p = Bukkit.getPlayerExact(name);
        if (p == null) {
            return null;
        }
        return friends().online(viewer, p.getUniqueId());
    }

    private List<String> names(Player viewer) {
        List<String> list = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p != viewer && friends().online(viewer, p.getUniqueId()) != null) {
                list.add(p.getName());
            }
        }
        return list;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastPartner.remove(event.getPlayer().getUniqueId());
    }

    // ───────────────────────────── /msg ─────────────────────────────

    public TabExecutor msg() {
        return new TabExecutor() {
            @Override
            public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
                if (!(sender instanceof Player p)) {
                    Text.send(sender, "<prefix><red>Réservé aux joueurs.");
                    return true;
                }
                if (args.length < 2) {
                    Text.send(p, "<prefix><red>Usage : /" + label + " " + Text.escape("<joueur> <message>"));
                    return true;
                }
                Player to = visible(p, args[0]);
                String text = String.join(" ", List.of(args).subList(1, args.length));
                if (to == null) {
                    UUID elsewhere = remote(args[0]);
                    String error = elsewhere == null ? null : sendRemote(p, elsewhere, plugin.network().nameOf(elsewhere), text);
                    if (elsewhere == null) {
                        Text.send(p, "<prefix><red><white>" + Text.escape(args[0]) + "</white> n'est pas en ligne.");
                    } else if (error != null) {
                        Text.send(p, "<prefix><red>" + Text.escape(error));
                    }
                    return true;
                }
                String error = send(p, to, text);
                if (error != null) {
                    Text.send(p, "<prefix><red>" + Text.escape(error));
                }
                return true;
            }

            @Override
            public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
                if (args.length != 1 || !(sender instanceof Player p)) {
                    return List.of();
                }
                List<String> all = new ArrayList<>(names(p));
                if (plugin.network() != null && plugin.network().active()) {
                    all.addAll(plugin.network().namesElsewhere());
                }
                return XsmpCommand.filter(all, args[0]);
            }
        };
    }

    // ───────────────────────────── /r ─────────────────────────────

    public TabExecutor reply() {
        return new TabExecutor() {
            @Override
            public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
                if (!(sender instanceof Player p)) {
                    Text.send(sender, "<prefix><red>Réservé aux joueurs.");
                    return true;
                }
                if (args.length == 0) {
                    Text.send(p, "<prefix><red>Usage : /" + label + " " + Text.escape("<message>"));
                    return true;
                }
                UUID partner = lastPartner.get(p.getUniqueId());
                Player to = partner == null ? null : friends().online(p, partner);
                if (to == null && partner != null && friends().elsewhere(partner) != null) {
                    String error = sendRemote(p, partner, plugin.network().nameOf(partner), String.join(" ", args));
                    if (error != null) {
                        Text.send(p, "<prefix><red>" + Text.escape(error));
                    }
                    return true;
                }
                if (to == null) {
                    Text.send(p, "<prefix><red>Personne à qui répondre (ou il n'est plus en ligne).");
                    return true;
                }
                String error = send(p, to, String.join(" ", args));
                if (error != null) {
                    Text.send(p, "<prefix><red>" + Text.escape(error));
                }
                return true;
            }

            @Override
            public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
                return List.of();
            }
        };
    }

    // ───────────────────────────── /ignorer ─────────────────────────────

    public TabExecutor ignore() {
        return new TabExecutor() {
            @Override
            public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
                if (!(sender instanceof Player p)) {
                    Text.send(sender, "<prefix><red>Réservé aux joueurs.");
                    return true;
                }
                if (args.length == 0) {
                    List<UUID> list = friends().ignored(p.getUniqueId());
                    if (list.isEmpty()) {
                        Text.send(p, "<prefix><gray>Tu n'ignores personne. <dark_gray>/" + label + " " + Text.escape("<joueur>"));
                    } else {
                        Text.send(p, "<prefix><gray>Tu ignores : <white>" + Text.escape(String.join(", ", list.stream().map(friends()::nameOf).toList())));
                    }
                    return true;
                }
                OfflinePlayer target = Bukkit.getPlayerExact(args[0]);
                if (target == null) {
                    target = Bukkit.getOfflinePlayerIfCached(args[0]);
                }
                if (target == null || target.getUniqueId().equals(p.getUniqueId())) {
                    Text.send(p, "<prefix><red>Joueur inconnu : <white>" + Text.escape(args[0]));
                    return true;
                }
                String name = Text.escape(target.getName() == null ? args[0] : target.getName());
                boolean now = friends().toggleIgnore(p, target.getUniqueId());
                Text.send(p, now ? "<prefix><gray>Tu ignores <white>" + name + "</white> : plus de messages privés ni de demandes d'ami de sa part."
                        : "<prefix><gray>Tu n'ignores plus <white>" + name + "</white>.");
                return true;
            }

            @Override
            public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
                if (args.length != 1 || !(sender instanceof Player p)) {
                    return List.of();
                }
                List<String> list = new ArrayList<>(names(p));
                friends().ignored(p.getUniqueId()).forEach(u -> list.add(friends().nameOf(u)));
                return XsmpCommand.filter(list, args[0]);
            }
        };
    }
}
