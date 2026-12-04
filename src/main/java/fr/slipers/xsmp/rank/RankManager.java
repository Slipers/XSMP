package fr.slipers.xsmp.rank;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Glyphs;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Affiche le rang : badge avant le pseudo au-dessus de la tête et dans la tab list (via une équipe
 * de scoreboard par joueur), tri de la tab list, tag AFK.
 */
public final class RankManager implements Listener {

    private static final String TEAM_PREFIX = "xsmp_";

    private final XSMPPlugin plugin;
    private final Map<UUID, Rank> ranks = new ConcurrentHashMap<>();
    private final Map<UUID, String> applied = new HashMap<>();
    private BukkitTask task;

    public RankManager(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        // Nettoie les équipes laissées par un arrêt brutal
        Scoreboard board = board();
        for (Team team : new ArrayList<>(board.getTeams())) {
            if (team.getName().startsWith(TEAM_PREFIX)) {
                team.unregister();
            }
        }
        refreshAll();
        // Les rangs viennent de LuckPerms : on revérifie régulièrement (changement de groupe en jeu)
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::refreshAll, 100L, 100L);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            remove(p);
        }
    }

    private static Scoreboard board() {
        return Bukkit.getScoreboardManager().getMainScoreboard();
    }

    /** Rang calculé depuis les permissions (thread principal). */
    public Rank rankOf(Player player) {
        for (Rank r : Rank.values()) {
            if (r != Rank.PREPARATIONNAIRE && !r.automatic() && player.hasPermission(r.permission())) {
                return r;
            }
        }
        return Rank.PREPARATIONNAIRE;
    }

    /** Rang affiché : Minorant pour le joueur qui a le plus de morts, sinon son rang. */
    public Rank displayRank(Player player) {
        if (plugin.deaths() != null && plugin.deaths().isMinorant(player.getUniqueId())) {
            return Rank.MINORANT;
        }
        return rankOf(player);
    }

    /** Dernier rang affiché connu (utilisable depuis le chat asynchrone). */
    public Rank cachedRank(UUID uuid) {
        return ranks.getOrDefault(uuid, Rank.PREPARATIONNAIRE);
    }

    /** Badge du rang : glyphe du pack, ou texte si le pack est désactivé. */
    public Component badge(Rank rank) {
        if (plugin.pack().isEnabled()) {
            return Glyphs.glyph(rank.glyph());
        }
        return textBadge(rank);
    }

    public static Component textBadge(Rank rank) {
        return Component.text("[" + rank.label() + "]", rank.nameColor()).decorate(TextDecoration.BOLD);
    }

    /** Pseudo coloré, avec survol (rang) et clic (message privé), suivi du tag de faction et du tag Polyglotte. */
    public Component chatName(Player player, Rank rank) {
        Component name = Component.text(player.getName(), rank.nameColor())
                .hoverEvent(HoverEvent.showText(Text.msg("name-hover",
                        Text.phc("rank", Component.text(rank.label(), rank.nameColor())),
                        Text.ph("player", player.getName()))))
                .clickEvent(ClickEvent.suggestCommand("/msg " + player.getName() + " "));
        Component tag = tags(player.getUniqueId());
        return tag == null ? name : name.append(Component.space()).append(tag);
    }

    /** Tags affichés après le pseudo : faction (si visible) puis Polyglotte, ou null. Utilisable hors du thread principal. */
    private Component tags(UUID uuid) {
        Component faction = plugin.applications() == null ? null : plugin.applications().factionTag(uuid);
        Component vocab = vocabTag(uuid);
        if (faction == null) {
            return vocab;
        }
        return vocab == null ? faction : faction.append(Component.space()).append(vocab);
    }

    /** Tag du jeu de vocabulaire (record absolu), ou null. */
    private Component vocabTag(UUID uuid) {
        return plugin.vocab() == null ? null : plugin.vocab().tagFor(uuid);
    }

    public void refreshAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            refresh(p);
        }
    }

    public void refresh(Player player) {
        UUID id = player.getUniqueId();
        Rank rank = displayRank(player);
        ranks.put(id, rank);
        boolean afk = plugin.afk() != null && plugin.afk().isAfk(id);
        boolean pack = plugin.pack().isEnabled();
        Component tag = tags(id);
        String state = rank.name() + '|' + afk + '|' + pack + '|' + (tag == null ? "" : net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().serialize(tag));
        String teamName = teamName(id);
        Team team = board().getTeam(teamName);
        if (team != null && state.equals(applied.get(id)) && team.hasEntry(player.getName())) {
            return;
        }
        if (team == null) {
            team = board().registerNewTeam(teamName);
        }
        team.prefix(badge(rank).append(pack ? Glyphs.space() : Component.space()));
        team.color(rank.teamColor());
        Component suffix = tag == null ? Component.empty() : Component.space().append(tag);
        team.suffix(afk ? suffix.append(Text.msg("afk-suffix")) : suffix);
        if (!team.hasEntry(player.getName())) {
            team.addEntry(player.getName());
        }
        player.setPlayerListOrder(rank.listOrder());
        applied.put(id, state);
    }

    private void remove(Player player) {
        UUID id = player.getUniqueId();
        Team team = board().getTeam(teamName(id));
        if (team != null) {
            team.unregister();
        }
        ranks.remove(id);
        applied.remove(id);
    }

    private static String teamName(UUID uuid) {
        return TEAM_PREFIX + uuid.toString().replace("-", "").substring(0, 11);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        refresh(event.getPlayer());
        // LuckPerms peut finir de charger les permissions juste après : on revérifie
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (event.getPlayer().isOnline()) {
                refresh(event.getPlayer());
            }
        }, 20L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        remove(event.getPlayer());
    }

    /** Commandes LuckPerms pour créer le groupe d'un rang (sans effet s'il existe déjà). */
    public static List<String> groupSetupCommands(Rank rank) {
        if (rank.automatic() || rank == Rank.PREPARATIONNAIRE) {
            return List.of();
        }
        String g = rank.luckPermsGroup();
        return List.of("lp creategroup " + g,
                "lp group " + g + " setweight " + rank.listOrder(),
                "lp group " + g + " permission set " + rank.permission() + " true");
    }

    /** Commandes LuckPerms pour créer les groupes de rangs. */
    public static List<String> luckPermsSetupCommands() {
        return List.of(
                "lp creategroup majorant",
                "lp creategroup maire",
                "lp creategroup mvp",
                "lp group majorant setweight 300",
                "lp group maire setweight 200",
                "lp group mvp setweight 150",
                "lp group majorant permission set xsmp.rank.majorant true",
                "lp group majorant permission set * true",
                "lp group maire permission set xsmp.rank.maire true",
                "lp group mvp permission set xsmp.rank.mvp true",
                "lp group majorant setdisplayname Majorant",
                "lp group maire setdisplayname Maire",
                "lp group mvp setdisplayname MVP",
                "lp group default setdisplayname Préparationnaire");
    }
}
