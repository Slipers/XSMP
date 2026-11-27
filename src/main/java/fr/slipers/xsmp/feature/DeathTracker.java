package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.data.DataStore;
import fr.slipers.xsmp.discord.DiscordEvent;
import fr.slipers.xsmp.discord.DiscordNotifier;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import com.destroystokyo.paper.profile.PlayerProfile;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.Statistic;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Compteur de morts et tag Minorant : le joueur qui a le plus de morts porte le badge Minorant.
 * Il le garde tant que personne ne le dépasse strictement.
 */
public final class DeathTracker implements Listener {

    public static final int MAX_DEATHS = 100_000;

    public record Row(UUID uuid, String name, int deaths) {
    }

    private final XSMPPlugin plugin;

    public DeathTracker(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isEnabled() {
        return plugin.getConfig().getBoolean("minorant.enabled", true);
    }

    /** Au tout premier lancement, reprend les morts déjà comptées par Minecraft. */
    public void start() {
        DataStore data = plugin.data();
        if (data.deathsImported()) {
            return;
        }
        int imported = 0;
        for (OfflinePlayer op : Bukkit.getOfflinePlayers()) {
            int n = vanillaDeaths(op);
            if (n > 0) {
                data.deaths().put(op.getUniqueId(), Math.min(n, MAX_DEATHS));
                imported++;
            }
        }
        data.setDeathsImported(true);
        recompute(false);
        data.save();
        if (imported > 0) {
            plugin.getLogger().info("Compteur de morts initialisé depuis les statistiques Minecraft (" + imported + " joueur(s)).");
        }
    }

    private int vanillaDeaths(OfflinePlayer player) {
        try {
            return player.getStatistic(Statistic.DEATHS);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    public int deaths(UUID uuid) {
        return plugin.data().deaths().getOrDefault(uuid, 0);
    }

    /** Porteur actuel du tag (même si la fonction est désactivée). */
    public UUID minorant() {
        return plugin.data().minorant();
    }

    public boolean isMinorant(UUID uuid) {
        return isEnabled() && uuid.equals(plugin.data().minorant());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        int count = plugin.data().deaths().merge(id, 1, (a, b) -> Math.min(MAX_DEATHS, a + b));

        // Tuer un autre joueur rachète une mort (jamais en dessous de 0)
        Player killer = player.getKiller();
        if (killer != null && !killer.equals(player) && plugin.getConfig().getBoolean("minorant.kill-removes-death", true)) {
            UUID kid = killer.getUniqueId();
            int before = deaths(kid);
            if (before > 0) {
                if (before == 1) {
                    plugin.data().deaths().remove(kid);
                } else {
                    plugin.data().deaths().put(kid, before - 1);
                }
                killer.sendMessage(Text.msg("kill-death-removed", Text.ph("player", player.getName()),
                        Text.ph("deaths", label(before - 1))));
            }
            recompute(true);
        } else {
            UUID holder = minorant();
            if (!id.equals(holder) && (holder == null || count > deaths(holder))) {
                setMinorant(id, true);
            }
        }
        plugin.data().save();
    }

    /** Change le nombre de morts d'un joueur (GUI / commande). */
    public void set(UUID uuid, int value, CommandSender by) {
        int clamped = Math.max(0, Math.min(MAX_DEATHS, value));
        if (clamped == 0) {
            plugin.data().deaths().remove(uuid);
        } else {
            plugin.data().deaths().put(uuid, clamped);
        }
        recompute(true);
        plugin.data().save();
        plugin.getLogger().info(by.getName() + " a mis le nombre de morts de " + nameOf(uuid) + " à " + clamped + ".");
    }

    /** Remet tous les compteurs à zéro : plus personne n'est Minorant. */
    public void resetAll(CommandSender by) {
        plugin.data().deaths().clear();
        setMinorant(null, false);
        plugin.data().save();
        plugin.getLogger().info(by.getName() + " a remis à zéro le compteur de morts.");
        if (isEnabled()) {
            Component message = Text.msg("minorant-reset");
            Bukkit.getConsoleSender().sendMessage(message);
            Bukkit.getOnlinePlayers().forEach(p -> p.sendMessage(message));
        }
    }

    /** Garde le Minorant actuel s'il est encore en tête (même ex æquo), sinon prend le premier du classement. */
    public void recompute(boolean announce) {
        List<Row> top = leaderboard();
        UUID next = null;
        if (!top.isEmpty()) {
            UUID holder = minorant();
            int max = top.getFirst().deaths();
            next = holder != null && deaths(holder) == max ? holder : top.getFirst().uuid();
        }
        setMinorant(next, announce);
    }

    private void setMinorant(UUID next, boolean announce) {
        UUID previous = plugin.data().minorant();
        if (Objects.equals(previous, next)) {
            return;
        }
        plugin.data().setMinorant(next);
        refresh(previous);
        refresh(next);
        if (!announce || !isEnabled() || next == null) {
            return;
        }
        String deaths = label(deaths(next));
        Component message = previous == null
                ? Text.msg("minorant-first", Text.ph("player", nameOf(next)), Text.ph("deaths", deaths))
                : Text.msg("minorant-new", Text.ph("player", nameOf(next)), Text.ph("deaths", deaths), Text.ph("previous", nameOf(previous)));
        Bukkit.getConsoleSender().sendMessage(message);
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(message);
            p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SKELETON_AMBIENT, 0.8f, 0.7f);
        }
        plugin.discord().send(DiscordEvent.MINORANT, "☠️ Nouveau Minorant",
                "**" + DiscordNotifier.escape(nameOf(next)) + "** devient le Minorant avec " + deaths + " !"
                        + (previous != null ? " " + DiscordNotifier.escape(nameOf(previous)) + " retrouve son rang." : ""),
                next, nameOf(next));
        Player holder = Bukkit.getPlayer(next);
        if (holder != null) {
            holder.showTitle(Title.title(Text.msg("minorant-title"), Text.msg("minorant-subtitle", Text.ph("deaths", deaths)),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofMillis(800))));
        }
    }

    private void refresh(UUID uuid) {
        if (uuid == null) {
            return;
        }
        Player player = Bukkit.getPlayer(uuid);
        if (player != null) {
            plugin.ranks().refresh(player);
        }
    }

    /** Joueurs ayant au moins une mort, du plus au moins mort. */
    public List<Row> leaderboard() {
        List<Row> rows = new ArrayList<>();
        plugin.data().deaths().forEach((uuid, n) -> {
            if (n > 0) {
                rows.add(new Row(uuid, nameOf(uuid), n));
            }
        });
        rows.sort(ORDER);
        return rows;
    }

    /** Classement des 10 joueurs les plus morts (/mort top, /xsmp morts). */
    public void sendLeaderboard(CommandSender sender) {
        List<Row> rows = leaderboard();
        Text.send(sender, "<newline><prefix><#b87dff><bold>☠ Classement des morts");
        if (rows.isEmpty()) {
            Text.send(sender, "<gray>  Personne n'est encore mort. Ça ne va pas durer !");
            return;
        }
        UUID holder = isEnabled() ? minorant() : null;
        for (int i = 0; i < rows.size() && i < 10; i++) {
            Row row = rows.get(i);
            boolean isHolder = row.uuid().equals(holder);
            Text.send(sender, "  " + (isHolder ? "<#b87dff>" : "<gray>") + "<bold>" + (i + 1) + ".</bold> " + Text.escape(row.name())
                    + " <dark_gray>—</dark_gray> <white>" + label(row.deaths()) + (isHolder ? " <#b87dff>☠ Minorant" : ""));
        }
    }

    /** Tous les joueurs connus du serveur (pour le GUI), du plus au moins mort. */
    public List<Row> everyone() {
        List<Row> rows = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (OfflinePlayer op : Bukkit.getOfflinePlayers()) {
            if (op.getName() != null && (op.isOnline() || op.hasPlayedBefore()) && seen.add(op.getUniqueId())) {
                rows.add(new Row(op.getUniqueId(), op.getName(), deaths(op.getUniqueId())));
            }
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (seen.add(p.getUniqueId())) {
                rows.add(new Row(p.getUniqueId(), p.getName(), deaths(p.getUniqueId())));
            }
        }
        plugin.data().deaths().forEach((uuid, n) -> {
            if (seen.add(uuid)) {
                rows.add(new Row(uuid, nameOf(uuid), n));
            }
        });
        rows.sort(ORDER);
        return rows;
    }

    private static final Comparator<Row> ORDER = Comparator.comparingInt(Row::deaths).reversed()
            .thenComparing(r -> r.name().toLowerCase(Locale.ROOT));

    /** Cherche un joueur connu par son pseudo (en ligne ou déjà venu). */
    public UUID find(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online.getUniqueId();
        }
        for (Row row : everyone()) {
            if (row.name().equalsIgnoreCase(name)) {
                return row.uuid();
            }
        }
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
        return cached != null ? cached.getUniqueId() : null;
    }

    public static String nameOf(UUID uuid) {
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) {
            return online.getName();
        }
        String name = Bukkit.getOfflinePlayer(uuid).getName();
        if (name == null) {
            // Pas de données de joueur : on tente le cache des pseudos du serveur (usercache.json), sans requête réseau
            PlayerProfile profile = Bukkit.createProfile(uuid);
            if (profile.completeFromCache()) {
                name = profile.getName();
            }
        }
        return name != null ? name : uuid.toString().substring(0, 8);
    }

    /** "1 mort", "3 morts". */
    public static String label(int deaths) {
        return deaths + (deaths > 1 ? " morts" : " mort");
    }
}
