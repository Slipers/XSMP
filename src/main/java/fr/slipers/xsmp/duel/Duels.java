package fr.slipers.xsmp.duel;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.net.Network;
import fr.slipers.xsmp.social.Friends;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Les duels du réseau.
 * <ul>
 *     <li>Partout : défier quelqu'un (où qu'il soit), recevoir et accepter un défi. Le défi est gardé par le serveur du
 *     joueur défié (celui qui l'affiche) : ça marche même quand le lobby est vide.</li>
 *     <li>Au lobby : les matchs (arènes, manches), la file d'attente 1v1 et 2v2 par ELO, les spectateurs, les stats et
 *     le classement, l'éditeur de kit. Un joueur du SMP est amené au lobby pour son duel, puis ramené là où il était.</li>
 * </ul>
 * Pendant un duel, ses joueurs et ses spectateurs sont à part : ils ne voient (ni dans le monde ni dans la liste Tab)
 * et n'entendent (chat) que les leurs.
 */
public final class Duels implements Listener {

    public static final long CHALLENGE_MS = 60_000;
    static final int RETURN_SECONDS = 15;

    final XSMPPlugin plugin;
    final Arenas arenas;
    private final boolean lobby;
    private final NamespacedKey editorTag;
    private final File file;
    private BukkitTask task;
    private int ticks;
    private boolean dirty;

    // ── Stats et rangements (lobby) ──
    public static final class Stats {
        public String name = "?";
        public int wins;
        public int losses;
        public int streak;
        public int best;
        /** Effet de victoire choisi, meilleur combo sur le mannequin, défis du jour réussis (en tout). */
        public String effect = VictoryEffect.LIGHTNING.key;
        public int comboRecord;
        public int dailyDone;
        /** Les défis du jour : le jour, et l'avancée de chacun des trois. */
        long dailyDay;
        final int[] daily = new int[3];

        /** L'avancée des défis d'aujourd'hui (remise à zéro au changement de jour). */
        public int[] daily() {
            roll();
            return daily.clone();
        }

        void roll() {
            long t = Daily.today();
            if (dailyDay != t) {
                dailyDay = t;
                java.util.Arrays.fill(daily, 0);
            }
        }
        /** Le classement de chaque kit (ELO, victoires, défaites) : un niveau par kit. */
        final Map<Kit, KitStats> kits = new EnumMap<>(Kit.class);

        public KitStats kit(Kit k) {
            return kits.computeIfAbsent(k, x -> new KitStats());
        }

        /** Le classement de ce kit, ou null s'il n'y a jamais joué en classé. */
        public KitStats peek(Kit k) {
            return kits.get(k);
        }

        /** Moyenne des kits placés (parties de placement finies), ou -1 s'il n'y en a aucun. */
        public int globalElo() {
            return (int) Math.round(kits.values().stream().filter(KitStats::placed).mapToInt(k -> k.elo).average().orElse(-1));
        }

        /** Training : le plus haut niveau de bot battu dans chaque kit. */
        final Map<Kit, BotLevel> beaten = new EnumMap<>(Kit.class);
        /** Ses derniers duels, le plus récent d'abord. */
        final List<Past> history = new ArrayList<>();

        /** Le plus haut niveau de bot qu'il a battu dans ce kit (null : aucun). */
        public BotLevel beaten(Kit k) {
            return beaten.get(k);
        }

        public List<Past> history() {
            return List.copyOf(history);
        }

        /** Défis de Training réussis : les kits où il a battu le bot expert. */
        public int mastered() {
            return (int) Kit.ranked().stream().filter(k -> beaten.get(k) == BotLevel.EXPERT).count();
        }

        /** Le bot expert battu dans tous les kits : le tag « Maître du Training ». */
        public boolean master() {
            return mastered() == Kit.ranked().size();
        }
    }

    /**
     * Un duel passé, pour l'historique (vu par ce joueur) : {@code score} le sien d'abord, {@code mode} 0 classé,
     * 1 non classé, 2 avec un bot ; {@code elo} : l'ELO gagné ou perdu (classé).
     */
    public record Past(long at, Kit kit, String map, boolean won, String score, String opponents, String mates, int mode, int elo, BotLevel bot) {
        /** Duels gardés pour chacun. */
        public static final int KEEP = 10;

        /** La map (null : celle d'un fichier de maps retiré depuis). */
        public ArenaTheme theme() {
            return ArenaTheme.parse(map);
        }

        public String mapLabel() {
            ArenaTheme t = theme();
            return t != null ? t.label : map;
        }

        String encode() {
            return at + "|" + kit.key + "|" + map + "|" + (won ? 1 : 0) + "|" + score + "|" + mode + "|" + elo + "|" + (bot == null ? "" : bot.key)
                    + "|" + opponents + "|" + mates;
        }

        static Past decode(String s) {
            String[] f = s.split("\\|", -1);
            if (f.length != 10 || Kit.parse(f[1]) == null) {
                return null;
            }
            try {
                return new Past(Long.parseLong(f[0]), Kit.parse(f[1]), f[2], f[3].equals("1"), f[4], f[8], f[9], Integer.parseInt(f[5]),
                        Integer.parseInt(f[6]), BotLevel.parse(f[7]));
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    /** Couleur du tag « Maître du Training » (celle de la tuile Training). */
    public static final String MASTER_TAG = "<#8fb8ff>◎ Maître du Training</#8fb8ff>";

    /** Ceux qui ont le tag « Maître du Training » (lu par le chat, sur un autre fil). */
    private final Set<UUID> masters = ConcurrentHashMap.newKeySet();

    /** Tag après le pseudo (au lobby) : le bot expert battu dans tous les kits ; null sinon. */
    public net.kyori.adventure.text.Component trainingTag(UUID id) {
        Integer n = streaks.get(id);
        net.kyori.adventure.text.Component fire = n != null && n >= STREAK_TAG ? Text.mm("<#ff8c3a>🔥" + n + "</#ff8c3a>") : null;
        net.kyori.adventure.text.Component master = masters.contains(id) ? Text.mm(MASTER_TAG) : null;
        if (fire == null) {
            return master;
        }
        return master == null ? fire : fire.append(net.kyori.adventure.text.Component.space()).append(master);
    }

    /** Série de victoires affichée près du pseudo à partir de ce nombre. */
    static final int STREAK_TAG = 3;
    /** Les séries en cours (lues par le chat, sur un autre fil). */
    private final Map<UUID, Integer> streaks = new ConcurrentHashMap<>();

    /** L'effet de victoire de ce joueur (l'éclair pour un bot ou s'il n'est plus débloqué). */
    public VictoryEffect effectOf(UUID id) {
        Stats s = id == null ? null : stats.get(id);
        if (s == null) {
            return VictoryEffect.LIGHTNING;
        }
        VictoryEffect e = VictoryEffect.parse(s.effect);
        return e.unlocked(s) ? e : VictoryEffect.LIGHTNING;
    }

    public void chooseEffect(Player p, VictoryEffect e) {
        Stats s = stats(p.getUniqueId());
        if (e.unlocked(s)) {
            s.effect = e.key;
            dirty = true;
        }
    }

    void touch() {
        dirty = true;
    }

    /** « il y a 5 min », « il y a 3 h », « il y a 2 j ». */
    public static String ago(long at) {
        long s = Math.max(0, (System.currentTimeMillis() - at) / 1000);
        return s < 60 ? "à l'instant" : s < 3600 ? "il y a " + s / 60 + " min" : s < 86_400 ? "il y a " + s / 3600 + " h" : "il y a " + s / 86_400 + " j";
    }

    public static final class KitStats {
        public int elo = Tier.START;
        public int wins;
        public int losses;

        public int games() {
            return wins + losses;
        }

        public boolean placed() {
            return games() >= Tier.PLACEMENT;
        }
    }

    private final Map<UUID, Stats> stats = new HashMap<>();
    private final Map<UUID, Map<Kit, Map<Integer, Integer>>> layouts = new HashMap<>();
    /** Les kits composés par chaque joueur (voir {@link CustomKit}), chacun avec son nom. */
    private final Map<UUID, Persos> customs = new HashMap<>();

    /** Kits perso par joueur, au plus. */
    public static final int MAX_PERSOS = 5;

    /** Les kits perso d'un joueur ; le choisi sert aux défis et contre les bots, et s'ouvre dans l'atelier. */
    private static final class Persos {
        final List<String> names = new ArrayList<>();
        final List<CustomKit> kits = new ArrayList<>();
        int chosen;

        CustomKit current() {
            chosen = Math.max(0, Math.min(chosen, kits.size() - 1));
            return kits.get(chosen);
        }

        boolean trivial() {
            return kits.size() == 1 && kits.getFirst().isEmpty();
        }

        String freeName() {
            for (int n = kits.size() + 1; ; n++) {
                String name = "Kit " + n;
                if (names.stream().noneMatch(x -> x.equalsIgnoreCase(name))) {
                    return name;
                }
            }
        }
    }

    // ── Défis (sur le serveur du joueur défié) ──
    /** {@code mise} : duel avec le stuff du SMP et une mise (sinon, chacun se bat avec une copie de son stuff, rien ne change de main). */
    public record Challenge(UUID from, String fromName, String fromServer, Kit kit, int rounds, long at, boolean mise, MapPick map) {
    }

    public record Outgoing(UUID to, String toName, Kit kit, int rounds, long at, boolean mise, MapPick map) {
    }

    // ── Kit SMP au lobby : inventaires demandés au SMP ──
    /** A-t-il du stuff sauvegardé sur le SMP (null : le SMP n'a pas encore répondu) ? */
    private final Map<UUID, Boolean> smpStuff = new ConcurrentHashMap<>();
    /** Les duels avec mise sont-ils permis par le SMP ? */
    private volatile boolean smpStakes = true;

    record PendingSmp(UUID a, String aName, UUID b, String bName, int rounds, boolean mise, long at, MapPick map) {
    }

    private final Map<String, PendingSmp> pendingSmp = new HashMap<>();

    /** Défi « stuff du SMP » accepté depuis un autre serveur : on attend ce joueur ici pour préparer le duel. */
    private record Arrival(Challenge challenge, UUID who, String name, String origin, long at) {
    }

    private final List<Arrival> arrivals = new ArrayList<>();
    /** Venus d'un autre serveur pour un duel « stuff du SMP » : où les ramener. */
    private final Map<UUID, String> smpOrigins = new HashMap<>();
    private static final long SMP_TIMEOUT_MS = 10_000;
    private static final long ARRIVAL_MS = 45_000;

    private final Map<UUID, Map<UUID, Challenge>> incoming = new HashMap<>();
    private final Map<UUID, Outgoing> outgoing = new HashMap<>();

    // ── Lobby ──
    private final List<Match> matches = new ArrayList<>();
    private final Map<UUID, Match> byPlayer = new HashMap<>();
    private final Map<UUID, Match> bySpectator = new HashMap<>();
    /** Groupe de chat (n° du duel) des joueurs et spectateurs d'un duel ; lu par le chat (fil à part). */
    private final Map<UUID, Integer> chatGroup = new ConcurrentHashMap<>();

    public record QueueEntry(Kit kit, int size, boolean ranked, int rounds, long since, MapPick map) {
    }

    private final Map<UUID, QueueEntry> queue = new LinkedHashMap<>();
    private final Map<UUID, Kit> editing = new HashMap<>();

    public record Result(int matchId, Kit kit, int rounds, boolean ranked, boolean won, String scoreline, String opponents,
                         int eloBefore, int eloAfter, int games, List<List<UUID>> teams, Map<UUID, String> names, Map<UUID, String> origins,
                         long at, String stake, MapPick map, BotLevel bot, UUID botId, FightLine fight, boolean dummy, int comboRecord, ArenaTheme arena) {
    }

    /** Ses chiffres du duel : dégâts donnés et reçus (en points de vie), critiques, meilleur combo, flèches tirées et touchées. */
    public record FightLine(double dealt, double taken, int crits, int combo, int shot, int hit) {

        /** « ⚔ 12,5 ❤ · ⛨ 8 ❤ · Combo 5 · Critiques 3 · Arc 4/9 ». */
        public String line() {
            return "<gray>⚔ <white>" + hearts(dealt) + " ❤ <dark_gray>·</dark_gray> <gray>⛨ <white>" + hearts(taken) + " ❤ <dark_gray>·</dark_gray> <gray>Combo <white>" + combo
                    + " <dark_gray>·</dark_gray> <gray>Critiques <white>" + crits + (shot > 0 ? " <dark_gray>·</dark_gray> <gray>Arc <white>" + hit + "/" + shot : "");
        }

        /** Le détail (survol). */
        public String details() {
            return "<gray>Dégâts infligés : <white>" + hearts(dealt) + " ❤\n<gray>Dégâts reçus : <white>" + hearts(taken) + " ❤\n<gray>Plus long combo : <white>" + combo
                    + " coups\n<gray>Coups critiques : <white>" + crits + (shot > 0 ? "\n<gray>Précision à l'arc : <white>" + hit + "/" + shot + " (" + Math.round(100.0 * hit / shot) + " %)" : "");
        }

        private static String hearts(double hp) {
            return String.format(Locale.FRANCE, "%.1f", hp / 2).replace(",0", "");
        }
    }

    private final Map<UUID, Result> results = new HashMap<>();
    private final Map<Integer, Set<UUID>> rematch = new HashMap<>();
    private final Set<UUID> staying = new HashSet<>();
    private final Map<UUID, UUID> pendingSpectate = new HashMap<>();
    private final Map<UUID, String> spectatorOrigin = new HashMap<>();
    private final Map<UUID, Object[]> lastAttacker = new HashMap<>();
    /** Corps (mannequin) de chaque bot en jeu. */
    final Map<UUID, Bot> botBodies = new HashMap<>();

    /** Choix du menu (kit, manches, 1v1 ou 2v2), gardés d'une ouverture à l'autre. */
    public static final class Prefs {
        public Kit kit = Kit.SWORD;
        public int rounds = 1;
        public int size = 1;
        /** Kit SMP : avec mise (case à cocher, décochée par défaut). */
        public boolean mise;
        public MapPick map = MapPick.RANDOM;
        public BotLevel bot = BotLevel.MEDIUM;
    }

    private final Map<UUID, Prefs> prefs = new HashMap<>();

    public Duels(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.lobby = plugin.isLobby();
        this.arenas = lobby ? new Arenas(plugin) : null;
        this.editorTag = new NamespacedKey(plugin, "kit_slot");
        this.file = new File(plugin.getDataFolder(), "duels.yml");
    }

    public void start() {
        // Les cœurs sous le pseudo : au lobby et sur le SMP
        try {
            showHearts();
        } catch (Exception e) {
            plugin.getLogger().warning("Cœurs sous le pseudo impossibles : " + e.getMessage());
        }
        if (lobby) {
            load();
            ArenaPack.load(plugin);
            arenas.start();
            Bukkit.getPluginManager().registerEvents(arenas, plugin);
        }
        Network net = plugin.network();
        if (net != null) {
            net.on("duel-invite", (carrier, b) -> receiveChallenge(b));
            net.on("duel-answer", (carrier, b) -> {
                UUID from = UUID.fromString(b.get("player").getAsString());
                outgoing.remove(from);
                refreshMenus(List.of(from));
            });
            net.on("duel-uninvite", (carrier, b) -> {
                UUID to = UUID.fromString(b.get("player").getAsString());
                UUID from = UUID.fromString(b.get("from").getAsString());
                Map<UUID, Challenge> m = incoming.get(to);
                if (m != null && m.remove(from) != null) {
                    refreshMenus(List.of(to));
                }
            });
            net.on("duel-go", (carrier, b) -> {
                Player p = Bukkit.getPlayer(UUID.fromString(b.get("player").getAsString()));
                if (p != null && !lobby) {
                    Text.send(p, "<prefix><#ff5c9e>⚔</#ff5c9e> <white>" + Text.escape(b.get("vs").getAsString())
                            + "</white> a accepté : direction le lobby pour le duel !");
                    p.playSound(p, Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.6f);
                    net.connect(p, "@lobby");
                }
            });
            if (lobby) {
                net.on("duel-loadout-status", (carrier, b) -> smpStatus(b));
                net.on("duel-loadouts", (carrier, b) -> smpLoadouts(b));
            } else {
                // Copie des inventaires pour les duels « stuff du SMP » au lobby
                net.beforeLeave(this::pushInventory);
                // Les joueurs hors ligne : une fois par démarrage, dès que le réseau répond (il faut un joueur connecté)
                net.onChange(() -> {
                    if (!offlinePushed && inventorySync()) {
                        offlinePushed = true;
                        pushOfflineInventories();
                    }
                });
            }
            if (lobby) {
                net.on("duel-match", (carrier, b) -> remoteMatch(b));
                net.on("duel-smp", (carrier, b) -> {
                    MapPick map = MapPick.parse(b.get("map").getAsString());
                    UUID from = UUID.fromString(b.get("from").getAsString());
                    arrivals.add(new Arrival(new Challenge(from, b.get("fromName").getAsString(), self(), Kit.STAKE, b.get("rounds").getAsInt(),
                            System.currentTimeMillis(), b.get("mise").getAsBoolean(), map == null ? MapPick.RANDOM : map),
                            UUID.fromString(b.get("player").getAsString()), b.get("name").getAsString(), b.get("origin").getAsString(), System.currentTimeMillis()));
                });
                net.on("duel-spectate", (carrier, b) -> {
                    UUID viewer = UUID.fromString(b.get("player").getAsString());
                    pendingSpectate.put(viewer, UUID.fromString(b.get("target").getAsString()));
                    spectatorOrigin.put(viewer, b.get("server").getAsString());
                });
            }
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
        }
        for (Match m : List.copyOf(matches)) {
            m.stopCinematics();
            if (m.bot != null) {
                m.bot.remove();
            }
            for (Player p : m.members()) {
                resetPlayer(p);
            }
        }
        for (UUID id : List.copyOf(editing.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.getInventory().clear();
            }
        }
        if (arenas != null) {
            arenas.shutdown();
        }
        save();
    }

    // ───────────────────────────── Lecture (menu, commandes) ─────────────────────────────

    /**
     * Maps proposées (réglage {@code duels.arenes}) : par défaut, la plaine (générée par le code), l'oasis, le dojo, le
     * Colisée et le Canyon. Les autres thèmes existent toujours et peuvent être remis dans la liste.
     */
    public List<ArenaTheme> themes() {
        List<ArenaTheme> list = new ArrayList<>();
        for (String s : plugin.getConfig().getStringList("duels.arenes")) {
            ArenaTheme t = ArenaTheme.parse(s);
            if (t != null && !list.contains(t)) {
                list.add(t);
            }
        }
        if (list.isEmpty()) {
            list.addAll(List.of(ArenaTheme.PLAINS, ArenaTheme.OASIS, ArenaTheme.DOJO, ArenaTheme.COLOSSEUM, ArenaTheme.CANYON));
        }
        // Les maps d'un fichier posé à côté du plugin : proposées sans rien régler
        for (ArenaTheme t : ArenaTheme.values()) {
            if (t.added() && !list.contains(t)) {
                list.add(t);
            }
        }
        return list;
    }

    /** Les maps jouables avec ce kit (toujours au moins une). */
    public List<ArenaTheme> maps(Kit kit) {
        List<ArenaTheme> list = themes().stream().filter(t -> t.fits(kit)).toList();
        return list.isEmpty() ? List.of(ArenaTheme.PLAINS) : list;
    }

    /** Maps favorites de chacun (leur nom court : une map du zip retiré reste notée pour son retour). */
    private final Map<UUID, Set<String>> favorites = new HashMap<>();

    public boolean favorite(UUID id, ArenaTheme map) {
        return favorites.getOrDefault(id, Set.of()).contains(map.key());
    }

    public void toggleFavorite(UUID id, ArenaTheme map) {
        Set<String> f = favorites.computeIfAbsent(id, k -> new java.util.LinkedHashSet<>());
        if (!f.remove(map.key())) {
            f.add(map.key());
        }
        dirty = true;
    }

    /** Les mêmes maps, ses favorites en premier. */
    public List<ArenaTheme> favoritesFirst(UUID id, List<ArenaTheme> maps) {
        return maps.stream().sorted(Comparator.comparing(t -> !favorite(id, t))).toList();
    }

    /** Ce choix, ou « aléatoire » si la map n'est pas proposée avec ce kit. */
    public MapPick fit(Kit kit, MapPick pick) {
        return pick == null || pick.theme() != null && !maps(kit).contains(pick.theme()) ? MapPick.RANDOM : pick;
    }

    /** Vote de la map, juste avant le duel. Renvoie l'erreur à afficher, ou null. */
    public String vote(Player p, MapPick pick) {
        Match m = byPlayer.get(p.getUniqueId());
        if (m == null || m.state != Match.State.VOTING) {
            return "Pas de vote en ce moment.";
        }
        if (pick == null || !m.vote(p.getUniqueId(), pick)) {
            return "Cette map n'est pas proposée pour ce duel.";
        }
        refreshMenus(m.participants());
        return null;
    }

    public boolean isLobby() {
        return lobby;
    }

    /** Les arènes (au lobby ; null ailleurs). */
    public Arenas arenas() {
        return arenas;
    }

    /** Duels possibles depuis ce serveur (au lobby, ou relié à un lobby). */
    public boolean available() {
        return lobby || plugin.network() != null && plugin.network().hasLobby();
    }

    /** Occupé hors du menu (en arène, spectateur, éditeur de kit) : le menu du lobby reste fermé. */
    public boolean busy(Player p) {
        UUID id = p.getUniqueId();
        Match m = byPlayer.get(id);
        // Fin de duel : encore dans l'arène quelques secondes (titre, résultat), pas de menu du lobby là-bas
        return editing.containsKey(id) || bySpectator.containsKey(id) || m != null && (m.active() || m.state == Match.State.ENDED)
                || plugin.stakes() != null && plugin.stakes().trading(p) || plugin.miniGames() != null && plugin.miniGames().playing(id);
    }

    public Match match(UUID id) {
        return byPlayer.get(id);
    }

    public Match spectating(UUID id) {
        return bySpectator.get(id);
    }

    public Prefs prefs(UUID id) {
        return prefs.computeIfAbsent(id, k -> new Prefs());
    }

    public Stats stats(UUID id) {
        return stats.computeIfAbsent(id, k -> new Stats());
    }

    /** ELO de ce joueur : celui du kit, ou sa moyenne (kit null ; -1 sans kit placé). */
    public static int eloOf(Stats s, Kit kit) {
        return kit == null ? s.globalElo() : s.kits.containsKey(kit) ? s.kits.get(kit).elo : Tier.START;
    }

    /** Les meilleurs d'un kit (au moins une partie classée), ou de tous les kits (kit null : au moins un kit placé). */
    public List<Map.Entry<UUID, Stats>> top(Kit kit, int n) {
        return stats.entrySet().stream()
                .filter(e -> kit == null ? e.getValue().globalElo() >= 0 : e.getValue().kits.containsKey(kit) && e.getValue().kits.get(kit).games() > 0)
                .sorted(Comparator.comparingInt((Map.Entry<UUID, Stats> e) -> -eloOf(e.getValue(), kit))).limit(n).toList();
    }

    /** Tous ceux qui ont des stats (pour retrouver un nom). */
    public List<Map.Entry<UUID, Stats>> top(int n) {
        return stats.entrySet().stream().limit(n).toList();
    }

    public int rank(UUID id, Kit kit) {
        List<Map.Entry<UUID, Stats>> all = top(kit, Integer.MAX_VALUE);
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).getKey().equals(id)) {
                return i + 1;
            }
        }
        return -1;
    }

    public List<Challenge> incoming(UUID id) {
        Map<UUID, Challenge> m = incoming.get(id);
        return m == null ? List.of() : List.copyOf(m.values());
    }

    public Outgoing outgoing(UUID id) {
        return outgoing.get(id);
    }

    /** Secondes qui restent pour répondre à un défi lancé à {@code at} (0 : expiré). */
    public static long secondsLeft(long at, long now) {
        return Math.max(0, (at + CHALLENGE_MS - now + 999) / 1000);
    }

    public QueueEntry queued(UUID id) {
        return queue.get(id);
    }

    public int queueCount(Kit kit, int size, boolean ranked) {
        return (int) queue.values().stream().filter(q -> q.kit() == kit && q.size() == size && q.ranked() == ranked).count();
    }

    /** Joueurs en duel entre eux en ce moment (au lobby). */
    public int playing() {
        return (int) byPlayer.values().stream().filter(m -> m.active() && !m.training()).count();
    }

    /** Joueurs qui s'entraînent contre un bot en ce moment. */
    public int training() {
        return (int) byPlayer.values().stream().filter(m -> m.active() && m.training()).count();
    }

    private Persos persos(UUID id) {
        return customs.computeIfAbsent(id, k -> {
            Persos ps = new Persos();
            ps.names.add("Kit 1");
            ps.kits.add(new CustomKit());
            return ps;
        });
    }

    /** Le kit perso choisi par ce joueur (vide au début) ; après un changement : {@link #customChanged}. */
    public CustomKit custom(UUID id) {
        return persos(id).current();
    }

    /** Les noms de ses kits perso, dans l'ordre. */
    public List<String> customNames(UUID id) {
        return List.copyOf(persos(id).names);
    }

    public boolean customEmpty(UUID id, int index) {
        Persos ps = persos(id);
        return index < 0 || index >= ps.kits.size() || ps.kits.get(index).isEmpty();
    }

    public int customChosen(UUID id) {
        Persos ps = persos(id);
        ps.current();
        return ps.chosen;
    }

    public String customName(UUID id) {
        return persos(id).names.get(customChosen(id));
    }

    public void chooseCustom(Player p, int index) {
        Persos ps = persos(p.getUniqueId());
        if (index >= 0 && index < ps.kits.size()) {
            ps.chosen = index;
            customChanged(p);
        }
    }

    /** Un nouveau kit perso vide, choisi tout de suite. Renvoie une erreur, ou null. */
    public String newCustom(Player p) {
        Persos ps = persos(p.getUniqueId());
        if (ps.kits.size() >= MAX_PERSOS) {
            return "Tu as déjà " + MAX_PERSOS + " kits perso : supprimes-en un d'abord.";
        }
        ps.names.add(ps.freeName());
        ps.kits.add(new CustomKit());
        ps.chosen = ps.kits.size() - 1;
        customChanged(p);
        return null;
    }

    /** Renomme le kit perso choisi. Renvoie une erreur, ou null. */
    public String renameCustom(Player p, String name) {
        Persos ps = persos(p.getUniqueId());
        String n = name == null ? "" : name.strip().replaceAll("\\s+", " ");
        if (n.isEmpty() || n.length() > 20) {
            return "Le nom doit faire de 1 à 20 caractères.";
        }
        int at = customChosen(p.getUniqueId());
        for (int i = 0; i < ps.names.size(); i++) {
            if (i != at && ps.names.get(i).equalsIgnoreCase(n)) {
                return "Tu as déjà un kit « " + n + " ».";
            }
        }
        ps.names.set(at, n);
        customChanged(p);
        return null;
    }

    /** Supprime le kit perso choisi (il en reste toujours un). */
    public void deleteCustom(Player p) {
        Persos ps = persos(p.getUniqueId());
        int at = customChosen(p.getUniqueId());
        if (ps.kits.size() <= 1) {
            ps.kits.getFirst().clear();
            ps.names.set(0, "Kit 1");
        } else {
            ps.kits.remove(at);
            ps.names.remove(at);
            ps.chosen = Math.max(0, at - 1);
        }
        customChanged(p);
    }

    public void customChanged(Player p) {
        stats(p.getUniqueId()).name = p.getName();
        dirty = true;
    }

    private boolean noCustom(UUID id) {
        Persos c = customs.get(id);
        return c == null || c.current().isEmpty();
    }

    private static final String HEARTS = "xsmp_coeurs";
    private static final String EMPTY_KIT = "Ton kit perso est vide : compose-le d'abord (au lobby, Jouer → Duels → Kit perso).";

    public int queueSize() {
        return queue.size();
    }

    public Result result(UUID id) {
        return results.get(id);
    }

    public boolean rematchAsked(UUID id) {
        Result r = results.get(id);
        return r != null && rematch.getOrDefault(r.matchId(), Set.of()).contains(id);
    }

    /** Quelqu'un d'autre du dernier duel veut une revanche. */
    public boolean rematchOffered(UUID id) {
        Result r = results.get(id);
        return r != null && rematch.getOrDefault(r.matchId(), Set.of()).stream().anyMatch(u -> !u.equals(id));
    }

    /** Secondes avant le retour automatique au serveur d'origine (-1 : pas de retour prévu). */
    public long returnIn(UUID id) {
        Result r = results.get(id);
        if (r == null || r.origins().get(id) == null || staying.contains(id)) {
            return -1;
        }
        return Math.max(0, RETURN_SECONDS - (System.currentTimeMillis() - r.at()) / 1000);
    }

    public String origin(UUID id) {
        Result r = results.get(id);
        return r == null ? null : r.origins().get(id);
    }

    public List<Match> ongoing() {
        return matches.stream().filter(Match::active).toList();
    }

    Map<Integer, Integer> layout(UUID id, Kit kit) {
        Map<Kit, Map<Integer, Integer>> m = layouts.get(id);
        return m == null ? null : m.get(kit);
    }

    public boolean hasLayout(UUID id, Kit kit) {
        Map<Integer, Integer> l = layout(id, kit);
        return l != null && !l.isEmpty();
    }

    public Friends.DuelSetting setting(UUID id) {
        return plugin.friends() == null ? Friends.DuelSetting.ALL : plugin.friends().duelSetting(id);
    }

    public void setSetting(Player p, Friends.DuelSetting s) {
        if (plugin.friends() != null) {
            plugin.friends().setDuelSetting(p, s);
        }
    }

    // ───────────────────────────── Défis ─────────────────────────────

    /**
     * Défie un joueur, où qu'il soit sur le réseau. Renvoie l'erreur à afficher, ou null si le défi est parti.
     *
     * @param mise kit SMP seulement : avec une mise (fenêtre d'échange) ou non. Depuis le SMP, toujours avec.
     */
    public String challenge(Player from, String targetName, Kit kit, int rounds, boolean mise, MapPick wanted) {
        MapPick map = fit(kit, wanted);
        if (!available()) {
            return "Les duels ont lieu au lobby, et aucun lobby n'est joignable pour le moment.";
        }
        if (kit.custom() && lobby && noCustom(from.getUniqueId())) {
            return EMPTY_KIT;
        }
        mise = mise && kit.stake();
        if (kit.stake() && lobby) {
            String err = smpCheck(from, targetName, mise);
            if (err != null) {
                return err;
            }
        } else if (kit.stake()) {
            // Duel à enjeu lancé au SMP : les deux au SMP (les mises et les inventaires sont là)
            mise = true;
            Stakes st = plugin.stakes();
            if (st == null) {
                return "Les duels à enjeu ne sont pas disponibles ici.";
            }
            if (!st.enabled()) {
                return "Les duels à enjeu sont désactivés.";
            }
            if (Bukkit.getPlayerExact(targetName) == null) {
                return targetName + " doit être connecté au SMP pour un duel à enjeu.";
            }
            if (st.involved(from.getUniqueId())) {
                return "Tu as déjà une mise en cours.";
            }
        }
        if (busy(from) || byPlayer.containsKey(from.getUniqueId())) {
            return "Tu es déjà en duel.";
        }
        Player local = Bukkit.getPlayerExact(targetName);
        Network net = plugin.network();
        UUID target = local != null ? local.getUniqueId() : net != null && net.active() ? net.idOf(targetName) : null;
        if (target == null) {
            return targetName + " n'est connecté nulle part.";
        }
        if (target.equals(from.getUniqueId())) {
            return "Tu ne peux pas te défier toi-même.";
        }
        String name = local != null ? local.getName() : net.nameOf(target);
        rounds = rounds == 3 || rounds == 5 ? rounds : 1;
        JsonObject b = new JsonObject();
        b.addProperty("player", target.toString());
        b.addProperty("from", from.getUniqueId().toString());
        b.addProperty("fromName", from.getName());
        b.addProperty("fromServer", self());
        b.addProperty("kit", kit.key);
        b.addProperty("rounds", rounds);
        b.addProperty("mise", mise);
        b.addProperty("map", map.key());
        b.addProperty("mapLabel", map.label());
        if (local != null) {
            // Ici même : la réponse tout de suite, plutôt qu'un « défi envoyé » aussitôt refusé
            if (plugin.friends() != null && !plugin.friends().acceptsDuel(target, from.getUniqueId())) {
                return name + " n'accepte pas les défis en ce moment.";
            }
            if (busy(local) || byPlayer.containsKey(target)) {
                return name + " est déjà en duel.";
            }
        }
        outgoing.put(from.getUniqueId(), new Outgoing(target, name, kit, rounds, System.currentTimeMillis(), mise, map));
        Text.send(from, "<prefix><#ff5c9e>⚔</#ff5c9e> Défi envoyé à <white>" + Text.escape(name) + "</white> : " + kit.colored()
                + (kit.stake() ? (mise ? " <gold>avec mise</gold>" : " <gray>sans mise") : "")
                + " <gray>· " + rounds + (rounds > 1 ? " manches" : " manche") + " · " + map.label() + ". Il a 60 s pour répondre.");
        if (local != null) {
            receiveChallenge(b);
        } else {
            net.toPlayer(target, "duel-invite", b);
        }
        refreshMenus(List.of(from.getUniqueId()));
        return null;
    }

    private String self() {
        Network net = plugin.network();
        return net != null && net.self() != null ? net.self() : "";
    }

    /** Défi reçu pour un joueur de ce serveur. */
    private void receiveChallenge(JsonObject b) {
        UUID target = UUID.fromString(b.get("player").getAsString());
        UUID from = UUID.fromString(b.get("from").getAsString());
        String fromName = b.get("fromName").getAsString();
        Player p = Bukkit.getPlayer(target);
        if (p == null) {
            return;
        }
        Kit kit = Kit.parse(b.get("kit").getAsString());
        if (kit == null) {
            kit = Kit.SWORD;
        }
        int rounds = b.get("rounds").getAsInt();
        boolean mise = kit.stake() && (b.has("mise") ? b.get("mise").getAsBoolean() : !lobby);
        MapPick map = b.has("map") ? MapPick.parse(b.get("map").getAsString()) : MapPick.RANDOM;
        if (lobby) {
            map = fit(kit, map);
        } else if (map == null) {
            // Une map ajoutée au lobby, inconnue ici : le lobby la retrouvera par son nom
            map = b.has("mapLabel") ? MapPick.away(b.get("map").getAsString(), b.get("mapLabel").getAsString()) : MapPick.RANDOM;
        }
        if (plugin.friends() != null && !plugin.friends().acceptsDuel(target, from)) {
            answer(from, "<prefix><gray><white>" + Text.escape(p.getName()) + "</white> n'accepte pas les défis en ce moment.");
            return;
        }
        if (busy(p) || byPlayer.containsKey(target)) {
            answer(from, "<prefix><gray><white>" + Text.escape(p.getName()) + "</white> est déjà en duel.");
            return;
        }
        incoming.computeIfAbsent(target, k -> new LinkedHashMap<>())
                .put(from, new Challenge(from, fromName, b.get("fromServer").getAsString(), kit, rounds, System.currentTimeMillis(), mise, map));
        String n = Text.escape(fromName);
        String how = kit.custom() ? " · vous vous battez tous les deux avec son kit" : !kit.stake() ? "" : mise ? " · chacun mise des objets de son inventaire du SMP, le gagnant prend tout (on se bat avec une copie de son stuff)"
                : " · chacun se bat avec une copie de son stuff du SMP, rien n'est perdu";
        Text.send(p, "<prefix><#ff5c9e>⚔</#ff5c9e> <white>" + n + "</white> te défie en duel" + (mise ? " <gold>à enjeu</gold>" : "") + " : " + kit.colored()
                + " <gray>· " + rounds + (rounds > 1 ? " manches" : " manche") + " · " + map.label() + how + "</gray>   "
                + "<click:run_command:'/duel accepter " + n + "'><hover:show_text:'<gray>Accepter le duel'><green><bold>[Accepter]</bold></green></hover></click> "
                + "<click:run_command:'/duel refuser " + n + "'><hover:show_text:'<gray>Refuser'><red>[Refuser]</red></hover></click>");
        p.playSound(p, Sound.ITEM_TRIDENT_RETURN, 0.8f, 1.2f);
        p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BELL, 0.6f, 1.4f);
        if (!lobby) {
            // En pleine partie, le chat se rate facilement
            p.sendActionBar(Text.mm("<#ff5c9e>⚔</#ff5c9e> <white>" + n + "</white> <gray>te défie en duel : réponds dans le chat"));
        }
        refreshMenus(List.of(target));
    }

    /** Message pour celui qui a lancé le défi (et on oublie son défi en cours). */
    private void answer(UUID challenger, String mm) {
        Network net = plugin.network();
        JsonObject b = new JsonObject();
        b.addProperty("player", challenger.toString());
        if (Bukkit.getPlayer(challenger) != null || net == null) {
            outgoing.remove(challenger);
            Player p = Bukkit.getPlayer(challenger);
            if (p != null) {
                Text.send(p, mm);
            }
            refreshMenus(List.of(challenger));
        } else {
            net.toPlayer(challenger, "duel-answer", b);
            net.notice(challenger, mm);
        }
    }

    public String deny(Player p, String fromName) {
        Challenge c = findChallenge(p.getUniqueId(), fromName);
        if (c == null) {
            return "Aucun défi de " + fromName + ".";
        }
        incoming.get(p.getUniqueId()).remove(c.from());
        answer(c.from(), "<prefix><gray><white>" + Text.escape(p.getName()) + "</white> a refusé ton défi.");
        Text.send(p, "<prefix><gray>Défi de <white>" + Text.escape(c.fromName()) + "</white> refusé.");
        refreshMenus(List.of(p.getUniqueId()));
        return null;
    }

    public void cancelOutgoing(Player p) {
        Outgoing o = outgoing.remove(p.getUniqueId());
        if (o == null) {
            Text.send(p, "<prefix><gray>Tu n'as pas de défi en cours.");
            return;
        }
        JsonObject b = new JsonObject();
        b.addProperty("player", o.to().toString());
        b.addProperty("from", p.getUniqueId().toString());
        Map<UUID, Challenge> local = incoming.get(o.to());
        if (local != null && local.remove(p.getUniqueId()) != null) {
            refreshMenus(List.of(o.to()));
        } else if (plugin.network() != null) {
            plugin.network().toPlayer(o.to(), "duel-uninvite", b);
        }
        Text.send(p, "<prefix><gray>Défi à <white>" + Text.escape(o.toName()) + "</white> annulé.");
        refreshMenus(List.of(p.getUniqueId()));
    }

    private Challenge findChallenge(UUID target, String fromName) {
        Map<UUID, Challenge> m = incoming.get(target);
        if (m == null) {
            return null;
        }
        for (Challenge c : m.values()) {
            if (fromName == null || c.fromName().equalsIgnoreCase(fromName)) {
                return c;
            }
        }
        return null;
    }

    /** Accepte un défi : le duel se prépare au lobby, et chacun y est amené. */
    public String accept(Player p, String fromName) {
        Challenge c = findChallenge(p.getUniqueId(), fromName);
        if (c == null) {
            return "Aucun défi en cours" + (fromName == null ? "." : " de " + fromName + ".");
        }
        if (!lobby && plugin.combat() != null && plugin.combat().inCombat(p)) {
            return "Tu es en plein combat : accepte dès qu'il est fini."; // le défi reste là
        }
        incoming.get(p.getUniqueId()).remove(c.from());
        if (System.currentTimeMillis() - c.at() > CHALLENGE_MS) {
            return "Ce défi a expiré.";
        }
        Network net = plugin.network();
        Player challenger = Bukkit.getPlayer(c.from());
        String where = challenger != null ? self() : net != null ? net.serverOf(c.from()) : null;
        if (challenger == null && where == null) {
            return c.fromName() + " n'est plus connecté.";
        }
        if (busy(p) || byPlayer.containsKey(p.getUniqueId())) {
            return "Tu es déjà en duel.";
        }
        if (c.kit().stake() && lobby) {
            String err = smpAccept(p, c, challenger);
            if (err == null) {
                answer(c.from(), accepted(p));
            }
            return err;
        }
        Network.ServerEntry there = net == null || challenger != null ? null : net.server(where);
        if (c.kit().stake() && there != null && there.lobby()) {
            return smpAway(p, c, net);
        }
        if (c.kit().stake() && !c.mise()) {
            return c.fromName() + " n'est plus au lobby.";
        }
        if (c.kit().stake()) {
            // D'abord les mises, ici au SMP ; le duel part au lobby quand les deux ont validé
            if (challenger == null) {
                return c.fromName() + " n'est plus sur le SMP.";
            }
            Stakes st = plugin.stakes();
            String err = st == null ? "Les duels à enjeu ne sont pas disponibles ici." : st.open(challenger, p, c.rounds());
            if (err == null) {
                outgoing.remove(c.from());
                refreshMenus(List.of(c.from(), p.getUniqueId()));
            }
            return err;
        }
        List<List<UUID>> teams = List.of(List.of(c.from()), List.of(p.getUniqueId()));
        Map<UUID, String> names = new HashMap<>(Map.of(c.from(), c.fromName(), p.getUniqueId(), p.getName()));
        Map<UUID, String> origins = new HashMap<>();
        boolean challengerHere = challenger != null;
        if (lobby) {
            if (!challengerHere) {
                origins.put(c.from(), where);
            }
            if (challengerHere && (busy(challenger) || byPlayer.containsKey(c.from()))) {
                return c.fromName() + " est déjà en duel.";
            }
            createMatch(c.kit(), c.rounds(), false, teams, names, origins, c.map());
            if (!challengerHere) {
                go(c.from(), p.getName());
            }
        } else {
            if (net == null || !net.hasLobby()) {
                return "Aucun lobby joignable pour le duel.";
            }
            origins.put(p.getUniqueId(), self());
            String lobbyName = net.servers().stream().filter(Network.ServerEntry::lobby).map(Network.ServerEntry::name).findFirst().orElse("");
            if (!lobbyName.equals(where)) {
                origins.put(c.from(), where);
            }
            JsonObject b = matchBody(c.kit(), c.rounds(), false, teams, names, origins, c.map());
            net.toServer("@lobby", "duel-match", b, true);
            Text.send(p, "<prefix><#ff5c9e>⚔</#ff5c9e> Duel contre <white>" + Text.escape(c.fromName()) + "</white> : direction le lobby !");
            net.connect(p, "@lobby");
            if (!lobbyName.equals(where)) {
                go(c.from(), p.getName());
            }
        }
        answer(c.from(), accepted(p));
        return null;
    }

    private static String accepted(Player p) {
        return "<prefix><#ff5c9e>⚔</#ff5c9e> <white>" + Text.escape(p.getName()) + "</white> a accepté ton défi !";
    }

    /** SMP : défi « stuff du SMP » d'un joueur du lobby, accepté ici. Il part au lobby (avec sa copie d'inventaire à jour). */
    private String smpAway(Player p, Challenge c, Network net) {
        Stakes st = plugin.stakes();
        if (c.mise() && (st == null || !st.enabled())) {
            return "Les duels avec mise sont désactivés sur le SMP.";
        }
        if (st != null && st.involved(p.getUniqueId())) {
            return "Tu as déjà une mise en cours.";
        }
        if (inventoryCopy(p.getUniqueId(), p.getInventory().getContents()).isEmpty()) {
            return "Ton inventaire est vide : prends de quoi te battre, puis refais-toi défier.";
        }
        JsonObject b = new JsonObject();
        b.addProperty("player", p.getUniqueId().toString());
        b.addProperty("name", p.getName());
        b.addProperty("from", c.from().toString());
        b.addProperty("fromName", c.fromName());
        b.addProperty("rounds", c.rounds());
        b.addProperty("mise", c.mise());
        b.addProperty("map", c.map().key());
        b.addProperty("origin", self());
        net.toServer("@lobby", "duel-smp", b, true);
        Text.send(p, "<prefix><#ff5c9e>⚔</#ff5c9e> Duel contre <white>" + Text.escape(c.fromName()) + "</white> : direction le lobby !");
        net.connect(p, "@lobby");
        answer(c.from(), accepted(p));
        return null;
    }

    /** Lobby : ceux qu'on attend pour un duel « stuff du SMP » ; le duel se prépare dès qu'ils sont là. */
    private void smpArrivals() {
        for (Arrival a : List.copyOf(arrivals)) {
            Player p = Bukkit.getPlayer(a.who());
            Player challenger = Bukkit.getPlayer(a.challenge().from());
            boolean late = System.currentTimeMillis() - a.at() > ARRIVAL_MS;
            if (challenger != null && !late && (p == null || p.getTicksLived() < 40)) {
                continue;
            }
            arrivals.remove(a);
            String err;
            if (p == null) {
                err = a.name() + " n'est pas arrivé au lobby à temps.";
            } else {
                smpOrigins.put(a.who(), a.origin());
                err = busy(p) || byPlayer.containsKey(a.who()) ? "Tu es déjà en duel." : smpAccept(p, a.challenge(), challenger);
            }
            if (err != null) {
                for (Player o : new Player[]{p, challenger}) {
                    if (o != null) {
                        Text.send(o, "<prefix><gray>Duel annulé : " + Text.escape(err));
                    }
                }
                smpHome(a.who());
            }
        }
    }

    /** Duel « stuff du SMP » abandonné avant de commencer : ceux venus d'un autre serveur y retournent. */
    void smpHome(UUID... ids) {
        for (UUID id : ids) {
            sendBackLater(id, smpOrigins.remove(id), 80L);
        }
    }

    /** Amène au lobby un joueur d'un autre serveur, pour son duel. */
    private void go(UUID id, String vs) {
        Network net = plugin.network();
        if (net == null) {
            return;
        }
        JsonObject b = new JsonObject();
        b.addProperty("player", id.toString());
        b.addProperty("vs", vs);
        net.toPlayer(id, "duel-go", b);
    }

    /** Mises validées (SMP) : le duel part au lobby avec la copie des inventaires, et les deux joueurs y vont. */
    void startStake(Player a, Player b, int rounds, String stakeId, Map<UUID, String> loadouts, String pot) {
        Network net = plugin.network();
        List<List<UUID>> teams = List.of(List.of(a.getUniqueId()), List.of(b.getUniqueId()));
        Map<UUID, String> names = new HashMap<>(Map.of(a.getUniqueId(), a.getName(), b.getUniqueId(), b.getName()));
        Map<UUID, String> origins = new HashMap<>(Map.of(a.getUniqueId(), self(), b.getUniqueId(), self()));
        JsonObject body = matchBody(Kit.STAKE, rounds, false, teams, names, origins, MapPick.RANDOM);
        body.addProperty("stake", stakeId);
        body.addProperty("stakeServer", self());
        body.addProperty("pot", pot);
        JsonObject lo = new JsonObject();
        loadouts.forEach((id, data) -> lo.addProperty(id.toString(), data));
        body.add("loadouts", lo);
        net.toServer("@lobby", "duel-match", body, true);
        for (Player p : List.of(a, b)) {
            Text.send(p, "<prefix><gold>⚔</gold> Mises validées : direction le lobby pour le duel à enjeu !");
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.6f);
        }
        // Un instant, que le duel arrive au lobby avant eux
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (Player p : List.of(a, b)) {
                if (p.isOnline()) {
                    net.connect(p, "@lobby");
                }
            }
        }, 10L);
    }

    /** Résultat d'un duel à enjeu pour le SMP qui garde les mises : le gagnant, ou annulé (chacun récupère sa mise). */
    private void stakeResult(Match m, UUID winner, String score) {
        if (m.stakeId == null || plugin.network() == null) {
            return;
        }
        JsonObject b = new JsonObject();
        b.addProperty("id", m.stakeId);
        if (winner == null) {
            b.addProperty("cancelled", true);
        } else {
            b.addProperty("winner", winner.toString());
            b.addProperty("score", score);
        }
        plugin.network().toServer(m.stakeServer, "stake-result", b, true);
        m.stakeId = null;
    }

    private static JsonObject matchBody(Kit kit, int rounds, boolean ranked, List<List<UUID>> teams, Map<UUID, String> names, Map<UUID, String> origins,
                                        MapPick map) {
        JsonObject b = new JsonObject();
        b.addProperty("map", map.key());
        b.addProperty("kit", kit.key);
        b.addProperty("rounds", rounds);
        b.addProperty("ranked", ranked);
        JsonArray ts = new JsonArray();
        for (List<UUID> t : teams) {
            JsonArray a = new JsonArray();
            t.forEach(u -> a.add(u.toString()));
            ts.add(a);
        }
        b.add("teams", ts);
        JsonObject n = new JsonObject();
        names.forEach((k, v) -> n.addProperty(k.toString(), v));
        b.add("names", n);
        JsonObject o = new JsonObject();
        origins.forEach((k, v) -> {
            if (v != null) {
                o.addProperty(k.toString(), v);
            }
        });
        b.add("origins", o);
        return b;
    }

    /** Un duel accepté sur un autre serveur : on attend ses joueurs ici. */
    private void remoteMatch(JsonObject b) {
        Kit kit = Kit.parse(b.get("kit").getAsString());
        List<List<UUID>> teams = new ArrayList<>();
        for (JsonElement t : b.getAsJsonArray("teams")) {
            List<UUID> list = new ArrayList<>();
            t.getAsJsonArray().forEach(e -> list.add(UUID.fromString(e.getAsString())));
            teams.add(list);
        }
        Map<UUID, String> names = new HashMap<>();
        b.getAsJsonObject("names").entrySet().forEach(e -> names.put(UUID.fromString(e.getKey()), e.getValue().getAsString()));
        Map<UUID, String> origins = new HashMap<>();
        b.getAsJsonObject("origins").entrySet().forEach(e -> origins.put(UUID.fromString(e.getKey()), e.getValue().getAsString()));
        for (List<UUID> t : teams) {
            for (UUID id : t) {
                Player p = Bukkit.getPlayer(id);
                if (byPlayer.containsKey(id) || p != null && busy(p)) {
                    for (List<UUID> tt : teams) {
                        tt.forEach(u -> plugin.network().notice(u, "<prefix><gray>Duel annulé : <white>"
                                + Text.escape(names.getOrDefault(id, "?")) + "</white> est déjà en duel."));
                    }
                    origins.forEach((u, server) -> sendBackLater(u, server, 100L));
                    if (b.has("stake") && plugin.network() != null) {
                        JsonObject r = new JsonObject();
                        r.addProperty("id", b.get("stake").getAsString());
                        r.addProperty("cancelled", true);
                        plugin.network().toServer(b.get("stakeServer").getAsString(), "stake-result", r, true);
                    }
                    return;
                }
            }
        }
        Match m = createMatch(kit == null ? Kit.SWORD : kit, b.get("rounds").getAsInt(), b.has("ranked") && b.get("ranked").getAsBoolean(), teams, names, origins,
                b.has("map") ? MapPick.parse(b.get("map").getAsString()) : MapPick.RANDOM);
        if (b.has("stake")) {
            m.stakeId = b.get("stake").getAsString();
            m.stakeServer = b.get("stakeServer").getAsString();
            m.pot = b.has("pot") ? b.get("pot").getAsString() : null;
            if (b.has("loadouts")) {
                for (Map.Entry<String, JsonElement> e : b.getAsJsonObject("loadouts").entrySet()) {
                    try {
                        m.loadouts.put(UUID.fromString(e.getKey()), Stakes.decode(e.getValue().getAsString()));
                    } catch (RuntimeException ex) {
                        plugin.getLogger().warning("Duel à enjeu : inventaire illisible pour " + e.getKey() + " (" + ex.getMessage() + ").");
                    }
                }
            }
        }
    }

    // ───────────────────────────── Matchs ─────────────────────────────

    /**
     * Duel d'entraînement contre un bot, au lobby : il part tout de suite, sans ELO ni victoire ou défaite comptée.
     * Renvoie l'erreur à afficher, ou null.
     */
    /** Entraînement au combo : une minute contre un mannequin qui ne se défend pas. */
    public String startDummy(Player p, Kit kit, MapPick map) {
        if (!lobby) {
            return "L'entraînement est au lobby (/lobby).";
        }
        if (kit.stake()) {
            return "Pas d'entraînement avec le stuff du SMP.";
        }
        if (kit.custom() && noCustom(p.getUniqueId())) {
            return EMPTY_KIT;
        }
        if (busy(p) || byPlayer.containsKey(p.getUniqueId())) {
            return "Tu es déjà en duel.";
        }
        Bot bot = new Bot(this, BotLevel.EASY);
        bot.dummy = true;
        Map<UUID, String> names = new HashMap<>(Map.of(p.getUniqueId(), p.getName(), bot.id, Bot.DUMMY_NAME));
        createMatch(kit, 1, false, List.of(List.of(p.getUniqueId()), List.of(bot.id)), names, new HashMap<>(), map, bot);
        return null;
    }

    public String startBot(Player p, Kit kit, int rounds, BotLevel level, MapPick map) {
        return startBot(p, kit, rounds, level, map, new HashMap<>());
    }

    private String startBot(Player p, Kit kit, int rounds, BotLevel level, MapPick map, Map<UUID, String> origins) {
        if (!lobby) {
            return "Les bots sont au lobby (/lobby).";
        }
        if (kit.stake()) {
            return "Pas de bot avec le stuff du SMP : défie un joueur.";
        }
        if (kit.custom() && noCustom(p.getUniqueId())) {
            return EMPTY_KIT;
        }
        if (busy(p) || byPlayer.containsKey(p.getUniqueId())) {
            return "Tu es déjà en duel.";
        }
        Bot bot = new Bot(this, level);
        Map<UUID, String> names = new HashMap<>(Map.of(p.getUniqueId(), p.getName(), bot.id, level.botName()));
        createMatch(kit, rounds == 3 || rounds == 5 ? rounds : 1, false, List.of(List.of(p.getUniqueId()), List.of(bot.id)), names, origins, map, bot);
        return null;
    }

    Match createMatch(Kit kit, int rounds, boolean ranked, List<List<UUID>> teams, Map<UUID, String> names, Map<UUID, String> origins, MapPick map) {
        return createMatch(kit, rounds, ranked, teams, names, origins, map, null);
    }

    private Match createMatch(Kit kit, int rounds, boolean ranked, List<List<UUID>> teams, Map<UUID, String> names, Map<UUID, String> origins,
                              MapPick map, Bot bot) {
        CustomKit custom = null;
        if (kit.custom()) {
            // Le kit de celui qui a lancé le défi, pour tout le monde ; défié depuis le SMP, on découvre ici s'il est vide
            UUID owner = teams.getFirst().getFirst();
            if (noCustom(owner)) {
                kit = Kit.SWORD;
                String note = "<prefix><gray>Le kit perso de <white>" + Text.escape(names.getOrDefault(owner, "?")) + "</white> est vide : duel avec le kit "
                        + kit.colored() + "<gray>.";
                for (List<UUID> t : teams) {
                    for (UUID id : t) {
                        Player p = Bukkit.getPlayer(id);
                        if (p != null) {
                            Text.send(p, note);
                        }
                    }
                }
            } else {
                custom = custom(owner).copy();
            }
        }
        Match m = new Match(this, kit, rounds, ranked, teams, names, origins, fit(kit, map), bot);
        m.custom = custom;
        if (bot != null) {
            bot.join(m);
        }
        matches.add(m);
        for (UUID id : m.humans()) {
            Player human = Bukkit.getPlayer(id);
            if (human != null && plugin.miniGames() != null) {
                plugin.miniGames().leave(human);
            }
            byPlayer.put(id, m);
            queue.remove(id);
            results.remove(id);
            staying.remove(id);
            outgoing.remove(id);
            Map<UUID, Challenge> in = incoming.get(id);
            if (in != null) {
                in.clear();
            }
        }
        // Ceux qui ont le menu ouvert passent sur l'onglet Duels (le compte à rebours y est)
        for (UUID id : m.participants()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && lobby) {
                plugin.worldMenus().showDuels(p);
            }
        }
        refreshMenus(m.participants());
        return m;
    }

    /** Duel annulé avant la fin : chacun revient au lobby (et ceux venus du SMP y retournent). */
    void cancel(Match m, String reason) {
        if (m.state == Match.State.ENDED) {
            return;
        }
        boolean inArena = m.active();
        m.state = Match.State.ENDED;
        m.stopCinematics();
        if (m.bot != null) {
            m.bot.remove();
        }
        matches.remove(m);
        stakeResult(m, null, null);
        for (UUID id : m.participants()) {
            byPlayer.remove(id, m);
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                Text.send(p, "<prefix>" + reason);
                if (inArena) {
                    toLobby(p);
                } else {
                    plugin.worldMenus().stay(p);
                }
            }
            sendBackLater(id, m.origins.get(id), 80L);
        }
        for (UUID id : List.copyOf(m.spectators)) {
            leaveSpectate(id, true);
        }
        if (m.arena != null) {
            arenas.release(m.arena);
        }
        refreshMenus(m.participants());
    }

    private void sendBackLater(UUID id, String server, long delay) {
        if (server == null || server.isEmpty()) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player p = Bukkit.getPlayer(id);
            if (p != null && !byPlayer.containsKey(id) && !busy(p) && plugin.network() != null) {
                plugin.network().connect(p, server);
            }
        }, delay);
    }

    /** Fin du duel : stats, ELO, résultat ; quelques secondes dans l'arène, puis la caméra repart vers le menu. */
    void finish(Match m, int winner) {
        if (m.state == Match.State.ENDED) {
            return;
        }
        m.ended(winner);
        m.stopCinematics();
        int loser = 1 - winner;
        Map<UUID, int[]> elo = new HashMap<>();
        if (m.ranked) {
            // ELO du kit joué ; pendant les parties de placement, il bouge plus vite (K 48 au lieu de 32)
            double a = m.teams.get(winner).stream().mapToInt(id -> stats(id).kit(m.kit).elo).average().orElse(Tier.START);
            double b = m.teams.get(loser).stream().mapToInt(id -> stats(id).kit(m.kit).elo).average().orElse(Tier.START);
            double expected = 1 / (1 + Math.pow(10, (b - a) / 400));
            for (UUID id : m.teams.get(winner)) {
                KitStats k = stats(id).kit(m.kit);
                int delta = Math.max(1, (int) Math.round((k.placed() ? 32 : 48) * (1 - expected)));
                elo.put(id, new int[]{k.elo, k.elo + delta});
            }
            for (UUID id : m.teams.get(loser)) {
                KitStats k = stats(id).kit(m.kit);
                int delta = Math.max(1, (int) Math.round((k.placed() ? 32 : 48) * (1 - expected)));
                elo.put(id, new int[]{k.elo, Math.max(100, k.elo - delta)});
            }
        }
        String scoreline = m.score[winner] + " - " + m.score[loser];
        stakeResult(m, m.teams.get(winner).getFirst(), scoreline);
        long now = System.currentTimeMillis();
        for (int t = 0; t < 2; t++) {
            for (UUID id : m.teams.get(t)) {
                if (m.isBot(id)) {
                    continue;
                }
                Stats s = stats(id);
                s.name = m.name(id);
                boolean won = t == winner;
                if (m.bot != null) {
                    // Entraînement : ni victoire, ni défaite, ni série
                    dirty = true;
                } else if (won) {
                    s.wins++;
                    s.streak++;
                    s.best = Math.max(s.best, s.streak);
                    unlocked(id, s, false);
                } else {
                    s.losses++;
                    s.streak = 0;
                }
                Integer before = streaks.put(id, s.streak);
                if ((before != null && before >= STREAK_TAG || s.streak >= STREAK_TAG) && plugin.ranks() != null) {
                    Player sp = Bukkit.getPlayer(id);
                    if (sp != null) {
                        plugin.ranks().refresh(sp);
                    }
                }
                dailyProgress(id, s, m, won);
                if (m.bot == null && plugin.cosmetics() != null) {
                    // XCoins : un vrai duel, gagné ou perdu (pas l'entraînement contre un bot)
                    plugin.cosmetics().gain(id, m.name(id), won ? fr.slipers.xsmp.cosmetic.Cosmetics.DUEL_WIN : fr.slipers.xsmp.cosmetic.Cosmetics.DUEL_LOSS,
                            won ? "duel gagné" : "duel joué");
                }
                int[] e = elo.get(id);
                if (e != null) {
                    KitStats k = s.kit(m.kit); // seulement en classé : un non classé ne crée pas de niveau
                    k.elo = e[1];
                    if (won) {
                        k.wins++;
                    } else {
                        k.losses++;
                    }
                }
                String mates = String.join(" et ", m.teams.get(t).stream().filter(x -> !x.equals(id)).map(m::name).toList());
                if (!m.dummy()) s.history.addFirst(new Past(System.currentTimeMillis(), m.kit, m.theme == null ? "" : m.theme.key(), won, m.score[t] + " - " + m.score[1 - t],
                        m.teamNames(1 - t), mates, m.bot != null ? 2 : m.ranked ? 0 : 1, e == null ? 0 : e[1] - e[0], m.bot == null ? null : m.bot.level));
                while (s.history.size() > Past.KEEP) {
                    s.history.removeLast();
                }
                if (won && m.training() && !m.dummy()) {
                    challenge(id, s, m.kit, m.bot.level);
                }
                KitStats k = s.peek(m.kit);
                int cur = k == null ? Tier.START : k.elo;
                results.put(id, new Result(m.id, m.kit, m.rounds, m.ranked, won, scoreline, m.teamNames(1 - t),
                        e == null ? cur : e[0], cur, k == null ? 0 : k.games(), m.teams, m.names, m.origins, now + (Match.STAY + Cinematic.LEAVE) * 50L, m.pot,
                        m.map, m.bot == null ? null : m.bot.level, m.bot == null ? null : m.bot.id, fightLine(m, id), m.dummy(), s.comboRecord, m.theme));
            }
        }
        dirty = true;
        save();
        String summary = "<prefix><#ff5c9e>⚔</#ff5c9e> " + m.kit.colored() + " <dark_gray>·</dark_gray> <green>" + Text.escape(m.teamNames(winner))
                + "</green> <white>" + scoreline + "</white> <red>" + Text.escape(m.teamNames(loser)) + "</red>";
        for (Player p : m.members()) {
            int team = m.team(p.getUniqueId());
            boolean won = team == winner;
            String sub;
            int[] e = elo.get(p.getUniqueId());
            sub = "<white>" + scoreline + (e != null ? "   <gray>ELO <white>" + e[1] + " " + (e[1] >= e[0] ? "<green>+" : "<red>") + (e[1] - e[0]) : "");
            if (m.dummy()) {
                Match.Fight f = m.fight(p.getUniqueId());
                sub = "<gray>Meilleur combo <white>" + f.best + " <dark_gray>·</dark_gray> <gray>Record <white>" + stats(p.getUniqueId()).comboRecord;
            }
            p.showTitle(Title.title(Text.mm(m.dummy() ? "<#ffcf5c><bold>Fin de l'entraînement" : team < 0 ? "<white><bold>" + Text.escape(m.teamNames(winner)) : won ? "<green><bold>Victoire !" : "<red><bold>Défaite"),
                    Text.mm(sub), Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(2600), Duration.ofMillis(400))));
            p.playSound(p, won ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_WITHER_SPAWN, won ? 0.8f : 0.25f, won ? 1f : 1.6f);
            if (!m.dummy()) {
                Text.send(p, summary);
            }
            if (team >= 0) {
                Text.send(p, "   " + fightLine(m, p.getUniqueId()).line());
            }
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!matches.contains(m)) {
                return; // serveur qui s'arrête
            }
            if (m.flyHome()) {
                Bukkit.getScheduler().runTaskLater(plugin, () -> home(m), Cinematic.LEAVE);
            } else {
                home(m);
            }
        }, Match.STAY);
    }

    /** Tout le monde au lobby (l'écran est noir) : le menu s'y ouvre, et l'arène se libère. */
    private void home(Match m) {
        m.stopCinematics();
        matches.remove(m);
        if (m.bot != null) {
            m.bot.remove();
        }
        for (UUID id : m.participants()) {
            if (!byPlayer.remove(id, m)) {
                continue; // parti entre-temps
            }
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) {
                toLobby(p, true);
                String origin = m.origins.get(id);
                if (origin != null && !origin.isEmpty()) {
                    Text.send(p, "<prefix><gray>Retour sur <white>" + Text.escape(display(origin)) + "</white> dans " + RETURN_SECONDS + " s.  "
                            + "<click:run_command:'/duel rester'><hover:show_text:'<gray>Rester au lobby'><aqua>[Rester au lobby]</aqua></hover></click>");
                }
            }
        }
        for (UUID id : List.copyOf(m.spectators)) {
            leaveSpectate(id, true);
        }
        if (m.arena != null) {
            arenas.release(m.arena);
        }
        refreshMenus(m.participants());
    }

    private String display(String server) {
        return plugin.network() == null ? server : plugin.network().display(server);
    }

    /** Juste avant l'ascenseur : menu fermé, à part des autres, réglages de l'arène pour lui. */
    void prepareForArena(Player p, Match m) {
        queue.remove(p.getUniqueId());
        plugin.worldMenus().forceClose(p);
        chatGroup.put(p.getUniqueId(), m.id);
        p.setWorldBorder(m.arena.border());
        if (m.arena.world().getEnvironment() == org.bukkit.World.Environment.NORMAL) {
            p.setPlayerTime(m.theme.time, false);
        }
        p.setPlayerWeather(org.bukkit.WeatherType.CLEAR);
    }

    /** Les joueurs et spectateurs du duel ne voient plus les autres (ni dans le monde, ni dans la liste Tab). */
    void isolate(Match m) {
        isolate(m.members());
    }

    /** Ces joueurs se voient entre eux, et plus personne d'autre. */
    public void isolate(Collection<? extends Player> group) {
        Set<UUID> ids = new HashSet<>();
        group.forEach(p -> ids.add(p.getUniqueId()));
        for (Player p : group) {
            for (Player o : Bukkit.getOnlinePlayers()) {
                if (o != p && !ids.contains(o.getUniqueId())) {
                    p.hidePlayer(plugin, o);
                    o.hidePlayer(plugin, p);
                }
            }
        }
    }

    /** Il part jouer à un mini-jeu : menu fermé, hors de la file, et son chat n'est plus celui du lobby. */
    public void enterGroup(Player p, int group) {
        queue.remove(p.getUniqueId());
        plugin.worldMenus().forceClose(p);
        chatGroup.put(p.getUniqueId(), group);
    }

    /** Fini : il revoit tout le monde et retrouve sa place au lobby ({@code dark} : son écran est déjà noir). */
    public void leaveGroup(Player p, boolean dark) {
        toLobby(p, dark);
    }

    /** Il se déconnecte pendant un mini-jeu : rien de la partie ne reste sur lui. */
    public void forgetGroup(Player p) {
        chatGroup.remove(p.getUniqueId());
        resetPlayer(p);
    }

    /** De retour au lobby : il revoit les joueurs du lobby (pas ceux des autres duels). */
    private void unisolate(Player p) {
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o == p || chatGroup.containsKey(o.getUniqueId())) {
                continue;
            }
            p.showPlayer(plugin, o);
            o.showPlayer(plugin, p);
        }
        if (plugin.vanish() != null) {
            plugin.vanish().refreshFor(p);
        }
    }

    private void resetPlayer(Player p) {
        Match.retro(plugin, p, false);
        p.setWorldBorder(null);
        p.resetPlayerTime();
        p.resetPlayerWeather();
        if (p.getGameMode() != GameMode.ADVENTURE) {
            p.setGameMode(GameMode.ADVENTURE);
        }
        p.getInventory().clear();
        p.getActivePotionEffects().forEach(e -> p.removePotionEffect(e.getType()));
        p.setFireTicks(0);
        p.setFallDistance(0);
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        p.setHealth(max == null ? 20 : max.getValue());
        p.setAbsorptionAmount(0);
    }

    /** Retour au lobby (sa place, son décor, le menu sur l'onglet Duels). */
    void toLobby(Player p) {
        toLobby(p, false);
    }

    /** {@code dark} : son écran est déjà noir (cinématique du retour) ; il le reste jusqu'à la descente vers le menu. */
    private void toLobby(Player p, boolean dark) {
        chatGroup.remove(p.getUniqueId());
        resetPlayer(p);
        unisolate(p);
        if (plugin.lobby() != null) {
            plugin.lobby().comeBack(p, dark);
        }
    }

    // ───────────────────────────── Revanche, retour ─────────────────────────────

    public void askRematch(Player p) {
        Result r = results.get(p.getUniqueId());
        if (r == null) {
            Text.send(p, "<prefix><gray>Pas de duel récent.");
            return;
        }
        if (r.kit().stake()) {
            Text.send(p, "<prefix><gray>Pas de revanche pour un duel à enjeu : relance-en un depuis le SMP (/duel enjeu).");
            return;
        }
        if (r.bot() != null && r.teams().stream().allMatch(t -> t.size() == 1)) {
            // Un bot est toujours d'accord
            String err = startBot(p, r.kit(), r.rounds(), r.bot(), r.map(), r.origins());
            if (err != null) {
                Text.send(p, "<prefix><gray>" + Text.escape(err));
            }
            return;
        }
        Set<UUID> votes = rematch.computeIfAbsent(r.matchId(), k -> new HashSet<>());
        votes.add(p.getUniqueId());
        staying.add(p.getUniqueId());
        List<UUID> all = new ArrayList<>();
        r.teams().forEach(all::addAll);
        all.remove(r.botId()); // le bot qui complétait un 2 contre 2 est toujours d'accord
        if (votes.containsAll(all)) {
            for (UUID id : all) {
                Player o = Bukkit.getPlayer(id);
                if (o == null || busy(o) || byPlayer.containsKey(id)) {
                    Text.send(p, "<prefix><gray>Revanche impossible : tout le monde n'est plus là.");
                    return;
                }
            }
            rematch.remove(r.matchId());
            Map<UUID, String> origins = new HashMap<>();
            for (UUID id : all) {
                Result ri = results.get(id);
                if (ri != null && ri.origins().get(id) != null) {
                    origins.put(id, ri.origins().get(id));
                }
            }
            if (r.botId() != null) {
                // Un nouveau bot, au même niveau, à la même place
                Bot bot = new Bot(this, r.bot());
                bot.dummy = r.dummy();
                List<List<UUID>> teams = r.teams().stream().map(t -> t.stream().map(id -> id.equals(r.botId()) ? bot.id : id).toList()).toList();
                Map<UUID, String> names = new HashMap<>(r.names());
                names.remove(r.botId());
                names.put(bot.id, bot.dummy ? Bot.DUMMY_NAME : r.bot().botName());
                createMatch(r.kit(), r.rounds(), false, teams, names, origins, r.map(), bot);
            } else {
                createMatch(r.kit(), r.rounds(), false, r.teams(), r.names(), origins, r.map());
            }
        } else {
            for (UUID id : all) {
                Player o = Bukkit.getPlayer(id);
                if (o != null && !id.equals(p.getUniqueId())) {
                    staying.add(id);
                    Text.send(o, "<prefix><#ff5c9e>⚔</#ff5c9e> <white>" + Text.escape(p.getName()) + "</white> veut une revanche !  "
                            + "<click:run_command:'/duel revanche'><hover:show_text:'<gray>Accepter la revanche'><green><bold>[Revanche]</bold></green></hover></click>");
                    o.playSound(o, Sound.BLOCK_NOTE_BLOCK_BELL, 0.7f, 1.3f);
                }
            }
            Text.send(p, "<prefix><gray>Revanche demandée…");
        }
        refreshMenus(all);
    }

    public void stay(Player p) {
        staying.add(p.getUniqueId());
        Text.send(p, "<prefix><gray>Tu restes au lobby. <white>/serveur</white> pour repartir.");
        refreshMenus(List.of(p.getUniqueId()));
    }

    public void returnNow(Player p) {
        String origin = origin(p.getUniqueId());
        results.remove(p.getUniqueId());
        if (origin != null && plugin.network() != null) {
            plugin.network().connect(p, origin);
        }
    }

    public void dismissResult(Player p) {
        results.remove(p.getUniqueId());
        refreshMenus(List.of(p.getUniqueId()));
    }

    // ───────────────────────────── File d'attente ─────────────────────────────

    public String joinQueue(Player p, Kit kit, int size, boolean ranked, int rounds, MapPick map) {
        if (!lobby) {
            return "La file d'attente est au lobby (/lobby).";
        }
        if (busy(p) || byPlayer.containsKey(p.getUniqueId())) {
            return "Tu es déjà en duel.";
        }
        if (kit.stake()) {
            return "Pas de file d'attente avec le stuff du SMP : défie un joueur (bouton « SMP » du choix des kits).";
        }
        if (kit.custom()) {
            return "Pas de file d'attente avec un kit perso : défie un joueur, ou un bot dans Training.";
        }
        if (size == 2 && !kit.teams()) {
            return kit.label + " ne se joue qu'en 1 contre 1.";
        }
        queue.put(p.getUniqueId(), new QueueEntry(kit, size, ranked, rounds == 3 || rounds == 5 ? rounds : 1, System.currentTimeMillis(),
                fit(kit, map)));
        p.playSound(p, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.7f, 1.2f);
        refreshMenus(List.of(p.getUniqueId()));
        return null;
    }

    public void leaveQueue(Player p) {
        if (queue.remove(p.getUniqueId()) != null) {
            refreshMenus(List.of(p.getUniqueId()));
        }
    }

    private void matchQueue() {
        long now = System.currentTimeMillis();
        Map<String, List<UUID>> groups = new LinkedHashMap<>();
        // Même kit, même format, même nombre de manches, classé ou non
        queue.forEach((id, q) -> groups.computeIfAbsent(q.kit().key + ":" + q.size() + ":" + q.ranked() + ":" + q.rounds(), k -> new ArrayList<>()).add(id));
        for (List<UUID> list : groups.values()) {
            if (list.isEmpty()) {
                continue;
            }
            QueueEntry first = queue.get(list.getFirst());
            if (first.size() == 1) {
                for (int i = 0; i < list.size(); i++) {
                    UUID a = list.get(i);
                    for (int j = i + 1; j < list.size(); j++) {
                        UUID b = list.get(j);
                        int diff = Math.abs(eloOf(stats(a), first.kit()) - eloOf(stats(b), first.kit()));
                        if (!first.ranked() || diff <= range(queue.get(a), now) && diff <= range(queue.get(b), now)) {
                            queueMatch(first, List.of(List.of(a), List.of(b)));
                            return;
                        }
                    }
                }
            } else if (list.size() >= 4) {
                List<UUID> four = new ArrayList<>(list.subList(0, 4));
                four.sort(Comparator.comparingInt(u -> -eloOf(stats(u), first.kit())));
                queueMatch(first, List.of(List.of(four.get(0), four.get(3)), List.of(four.get(1), four.get(2))));
                return;
            } else if (list.size() == 3 && fillAfter() > 0 && list.stream().allMatch(id -> now - queue.get(id).since() >= fillAfter() * 1000L)) {
                fillWithBot(first, list);
                return;
            }
        }
    }

    /** Secondes à attendre à 3 dans une file 2 contre 2 avant qu'un bot complète (0 : jamais). */
    private int fillAfter() {
        return plugin.getConfig().getInt("duels.bot-2v2-secondes", 15);
    }

    /**
     * Trois joueurs attendent un 2 contre 2 : un bot rejoint le plus fort, contre les deux autres. Son niveau suit leur
     * ELO moyen dans ce kit. Avec un bot, rien ne compte (ni ELO, ni stats).
     */
    private void fillWithBot(QueueEntry q, List<UUID> three) {
        List<UUID> sorted = new ArrayList<>(three);
        sorted.sort(Comparator.comparingInt(u -> -eloOf(stats(u), q.kit())));
        double avg = sorted.stream().mapToInt(u -> eloOf(stats(u), q.kit())).average().orElse(Tier.START);
        BotLevel level = avg < 950 ? BotLevel.EASY : avg < 1150 ? BotLevel.MEDIUM : avg < 1350 ? BotLevel.HARD : BotLevel.EXPERT;
        Bot bot = new Bot(this, level);
        Map<UUID, String> names = new HashMap<>();
        List<MapPick> picks = new ArrayList<>();
        for (UUID id : sorted) {
            picks.add(queue.get(id).map());
            Player p = Bukkit.getPlayer(id);
            names.put(id, p == null ? "?" : p.getName());
        }
        names.put(bot.id, level.botName());
        for (UUID id : sorted) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                Text.send(p, "<prefix><#ff5c9e>⚔</#ff5c9e> Pas de 4e joueur : le bot " + level.colored() + " <gray>rejoint <white>"
                        + Text.escape(names.get(sorted.getFirst())) + "</white>. " + q.kit().colored() + " <gray>(rien ne compte dans les stats)");
            }
        }
        createMatch(q.kit(), q.rounds(), false, List.of(List.of(sorted.get(0), bot.id), List.of(sorted.get(1), sorted.get(2))), names,
                new HashMap<>(), agree(picks, java.util.concurrent.ThreadLocalRandom.current()), bot);
    }

    /** File 2 contre 2 à trois : secondes avant que le bot complète (-1 : pas de bot prévu). */
    public long fillIn(UUID id) {
        QueueEntry q = queue.get(id);
        if (q == null || q.size() != 2 || fillAfter() <= 0) {
            return -1;
        }
        List<QueueEntry> same = queue.values().stream().filter(o -> o.kit() == q.kit() && o.size() == 2 && o.ranked() == q.ranked() && o.rounds() == q.rounds()).toList();
        if (same.size() != 3) {
            return -1;
        }
        long newest = same.stream().mapToLong(QueueEntry::since).max().orElse(System.currentTimeMillis());
        return Math.max(0, fillAfter() - (System.currentTimeMillis() - newest) / 1000);
    }

    private static int range(QueueEntry q, long now) {
        return 150 + (int) ((now - q.since()) / 1000) * 25;
    }

    private void queueMatch(QueueEntry q, List<List<UUID>> teams) {
        Kit kit = q.kit();
        Map<UUID, String> names = new HashMap<>();
        List<MapPick> picks = new ArrayList<>();
        for (List<UUID> t : teams) {
            for (UUID id : t) {
                picks.add(queue.get(id).map());
                Player p = Bukkit.getPlayer(id);
                names.put(id, p == null ? "?" : p.getName());
                if (p != null) {
                    Text.send(p, "<prefix><#ff5c9e>⚔</#ff5c9e> Adversaire trouvé ! " + kit.colored() + " <gray>(" + (q.ranked() ? "classé" : "non classé") + ")");
                }
            }
        }
        createMatch(kit, q.rounds(), q.ranked(), teams, names, new HashMap<>(), agree(picks, java.util.concurrent.ThreadLocalRandom.current()));
    }

    /**
     * La map de joueurs réunis par la file : un vote si l'un d'eux veut voter ; sinon une des maps qu'ils ont choisies
     * (« aléatoire » laisse l'autre décider).
     */
    static MapPick agree(List<MapPick> picks, java.util.Random random) {
        if (picks.contains(MapPick.VOTE)) {
            return MapPick.VOTE;
        }
        List<MapPick> chosen = picks.stream().filter(p -> p.theme() != null).toList();
        return chosen.isEmpty() ? MapPick.RANDOM : chosen.get(random.nextInt(chosen.size()));
    }

    // ───────────────────────────── Spectateurs ─────────────────────────────

    /** Regarder le duel de ce joueur (au lobby). */
    public String spectate(Player viewer, UUID target) {
        Match m = byPlayer.get(target);
        if (m == null || !m.active()) {
            return "Ce joueur n'est pas en duel.";
        }
        if (busy(viewer) || byPlayer.containsKey(viewer.getUniqueId())) {
            return "Tu es déjà en duel.";
        }
        queue.remove(viewer.getUniqueId());
        plugin.worldMenus().forceClose(viewer);
        m.spectators.add(viewer.getUniqueId());
        bySpectator.put(viewer.getUniqueId(), m);
        chatGroup.put(viewer.getUniqueId(), m.id);
        viewer.setGameMode(GameMode.SPECTATOR);
        if (m.arena.world().getEnvironment() == org.bukkit.World.Environment.NORMAL) {
            viewer.setPlayerTime(m.theme.time, false);
        }
        Location view = m.arena.center().add(0, 8, 0);
        view.setPitch(40);
        view.setYaw(90);
        viewer.teleport(view);
        viewer.setWorldBorder(m.arena.border()); // après le changement de monde (qui remet celui du monde)
        isolate(m);
        for (Player o : m.members()) {
            if (o != viewer) {
                o.sendMessage(Text.mm("<dark_gray>👁 <gray>" + Text.escape(viewer.getName()) + " regarde le duel."));
            }
        }
        viewer.showTitle(Title.title(Text.mm("<white>Spectateur"), Text.mm("<gray>Tape <white>/lobby</white> pour revenir au menu"),
                Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(3), Duration.ofMillis(500))));
        return null;
    }

    /** Depuis le SMP : aller au lobby regarder ce joueur. */
    public String spectateRemote(Player viewer, String targetName) {
        Network net = plugin.network();
        UUID target = net == null ? null : net.idOf(targetName);
        if (target == null) {
            return targetName + " n'est connecté nulle part.";
        }
        String where = net.serverOf(target);
        Network.ServerEntry e = net.server(where);
        if (e == null || !e.lobby()) {
            return targetName + " n'est pas au lobby (pas en duel).";
        }
        JsonObject b = new JsonObject();
        b.addProperty("player", viewer.getUniqueId().toString());
        b.addProperty("target", target.toString());
        b.addProperty("server", self());
        net.toServer("@lobby", "duel-spectate", b, true);
        net.connect(viewer, "@lobby");
        return null;
    }

    void leaveSpectate(UUID id, boolean matchOver) {
        Match m = bySpectator.remove(id);
        if (m != null) {
            m.spectators.remove(id);
            m.release(id);
        }
        Player p = Bukkit.getPlayer(id);
        String origin = spectatorOrigin.remove(id);
        if (p != null) {
            toLobby(p);
            if (matchOver && origin != null) {
                sendBackLater(id, origin, 100L);
            }
        }
    }

    // ───────────────────────────── Éditeur de kit ─────────────────────────────

    public String edit(Player p, Kit kit) {
        if (!lobby) {
            return "L'éditeur de kit est au lobby.";
        }
        if (kit.custom()) {
            return "Ton kit perso se compose dans le menu : Jouer → Duels → Kit perso.";
        }
        if (!kit.editable()) {
            return "Ce kit ne se range pas.";
        }
        if (busy(p) || byPlayer.containsKey(p.getUniqueId())) {
            return "Tu es en duel.";
        }
        queue.remove(p.getUniqueId());
        editing.put(p.getUniqueId(), kit);
        plugin.worldMenus().forceClose(p);
        p.getInventory().setContents(kit.forEditor(layout(p.getUniqueId(), kit), editorTag));
        p.getInventory().setHeldItemSlot(0);
        p.updateInventory();
        p.showTitle(Title.title(Text.mm(kit.colored()), Text.mm("<gray>Range ton inventaire <white>(E)</white>, puis accroupis-toi pour enregistrer"),
                Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(4), Duration.ofMillis(500))));
        Text.send(p, "<prefix>Éditeur de kit : " + kit.colored() + ". Range les objets comme tu veux dans ton inventaire <white>(E)</white>.  "
                + "<click:run_command:'/duel kit enregistrer'><green><bold>[Enregistrer]</bold></green></click> "
                + "<click:run_command:'/duel kit defaut'><yellow>[Par défaut]</yellow></click> "
                + "<click:run_command:'/duel kit annuler'><red>[Annuler]</red></click>");
        p.playSound(p, Sound.ITEM_ARMOR_EQUIP_GENERIC, 0.8f, 1f);
        return null;
    }

    public void saveEdit(Player p) {
        Kit kit = editing.remove(p.getUniqueId());
        if (kit == null) {
            return;
        }
        Map<Integer, Integer> layout = new HashMap<>();
        ItemStack[] contents = p.getInventory().getContents();
        for (int s = 0; s < contents.length && s < Kit.SIZE; s++) {
            ItemStack it = contents[s];
            if (it == null || !Kit.movable(s) || !it.hasItemMeta()) {
                continue;
            }
            Integer d = it.getItemMeta().getPersistentDataContainer().get(editorTag, PersistentDataType.INTEGER);
            if (d != null) {
                layout.put(d, s);
            }
        }
        layouts.computeIfAbsent(p.getUniqueId(), k -> new EnumMap<>(Kit.class)).put(kit, layout);
        stats(p.getUniqueId()).name = p.getName();
        dirty = true;
        save();
        p.getInventory().clear();
        Text.send(p, "<prefix><green>Kit " + Text.escape(kit.label) + " enregistré.");
        p.playSound(p, Sound.ENTITY_VILLAGER_WORK_ARMORER, 0.8f, 1.2f);
        backToMenu(p);
    }

    public void resetEdit(Player p) {
        Kit kit = editing.get(p.getUniqueId());
        if (kit == null) {
            return;
        }
        Map<Kit, Map<Integer, Integer>> m = layouts.get(p.getUniqueId());
        if (m != null) {
            m.remove(kit);
        }
        dirty = true;
        p.getInventory().setContents(kit.forEditor(null, editorTag));
        p.updateInventory();
        Text.send(p, "<prefix><gray>Rangement par défaut remis. Accroupis-toi pour enregistrer.");
    }

    public void cancelEdit(Player p) {
        if (editing.remove(p.getUniqueId()) != null) {
            p.getInventory().clear();
            Text.send(p, "<prefix><gray>Modifications annulées.");
            backToMenu(p);
        }
    }

    public boolean editing(Player p) {
        return editing.containsKey(p.getUniqueId());
    }

    private void backToMenu(Player p) {
        if (plugin.lobby() != null) {
            plugin.lobby().comeBack(p);
        }
    }

    // ───────────────────────────── Chaque tick ─────────────────────────────

    private void tick() {
        ticks++;
        if (!lobby && ticks % 40 == 0) {
            pushInventories();
        }
        if (!pendingSmp.isEmpty() && ticks % 20 == 0) {
            long now = System.currentTimeMillis();
            for (Map.Entry<String, PendingSmp> e : List.copyOf(pendingSmp.entrySet())) {
                if (now - e.getValue().at() > SMP_TIMEOUT_MS) {
                    pendingSmp.remove(e.getKey());
                    smpCancel(e.getValue(), "<prefix><red>Le réseau n'a pas envoyé vos inventaires du SMP à temps : duel annulé.");
                }
            }
        }
        for (Match m : List.copyOf(matches)) {
            try {
                m.tick();
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Duel n°" + m.id + " : " + e);
                cancel(m, "<red>Erreur pendant le duel : annulé.");
            }
        }
        if (ticks % 20 != 0) {
            return;
        }
        long now = System.currentTimeMillis();
        // Défis expirés
        incoming.forEach((to, m) -> {
            List<Challenge> expired = m.values().stream().filter(c -> now - c.at() > CHALLENGE_MS).toList();
            if (expired.isEmpty()) {
                return;
            }
            // Retirés avant de redessiner le menu : sinon le bandeau du défi expiré y reste
            expired.forEach(c -> m.remove(c.from()));
            for (Challenge c : expired) {
                answer(c.from(), "<prefix><gray>Ton défi à <white>" + Text.escape(Objects.requireNonNullElse(nameOnline(to), "?")) + "</white> a expiré.");
            }
            refreshMenus(List.of(to));
        });
        outgoing.values().removeIf(o -> now - o.at() > CHALLENGE_MS + 5000);
        if (!lobby) {
            return;
        }
        smpArrivals();
        // File d'attente : rien que des joueurs encore là et libres
        queue.keySet().removeIf(id -> {
            Player p = Bukkit.getPlayer(id);
            return p == null || busy(p) || byPlayer.containsKey(id);
        });
        matchQueue();
        // Retour automatique au SMP après un duel
        for (Map.Entry<UUID, Result> e : List.copyOf(results.entrySet())) {
            UUID id = e.getKey();
            Result r = e.getValue();
            String origin = r.origins().get(id);
            Player p = Bukkit.getPlayer(id);
            if (p == null) {
                results.remove(id);
                continue;
            }
            if (origin != null && !staying.contains(id) && !byPlayer.containsKey(id) && !busy(p) && returnIn(id) == 0) {
                results.remove(id);
                if (plugin.network() != null) {
                    plugin.network().connect(p, origin);
                }
            } else if (now - r.at() > 120_000) {
                results.remove(id);
            }
        }
        // Spectateurs venus d'un autre serveur
        for (Map.Entry<UUID, UUID> e : List.copyOf(pendingSpectate.entrySet())) {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p != null && p.getTicksLived() > 60) {
                pendingSpectate.remove(e.getKey());
                String err = spectate(p, e.getValue());
                if (err != null) {
                    Text.send(p, "<prefix><gray>" + Text.escape(err));
                }
            }
        }
        if (dirty && ticks % 600 == 0) {
            save();
        }
    }

    private String nameOnline(UUID id) {
        Player p = Bukkit.getPlayer(id);
        return p != null ? p.getName() : null;
    }

    void refreshMenus(Collection<UUID> ids) {
        if (plugin.worldMenus() == null) {
            return;
        }
        for (UUID id : ids) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                plugin.worldMenus().refreshDuels(p);
            }
        }
    }

    // ───────────────────────────── Évènements ─────────────────────────────

    /** Assis dans l'ascenseur ou en vol entre deux manches : on n'en descend pas (touche Maj). */
    @EventHandler(priority = org.bukkit.event.EventPriority.LOW)
    public void onDismount(org.bukkit.event.entity.EntityDismountEvent event) {
        if (event.isCancellable() && event.getEntity() instanceof Player p && Cinematic.riding(p.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    /** Son jeu a chargé l'arène (après le changement de monde) : le survol peut commencer. */
    @EventHandler
    public void onLoaded(io.papermc.paper.event.player.PlayerClientLoadedWorldEvent event) {
        Cinematic.loaded(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        incoming.remove(id);
        if (!lobby) {
            pushLeaving(event.getPlayer());
            return;
        }
        queue.remove(id);
        if (editing.remove(id) != null) {
            event.getPlayer().getInventory().clear();
        }
        if (bySpectator.containsKey(id)) {
            Match m = bySpectator.remove(id);
            m.spectators.remove(id);
            resetPlayer(event.getPlayer());
        }
        Match m = byPlayer.get(id);
        if (m != null) {
            m.leave(id);
            if (m.state == Match.State.ENDED || !m.active()) {
                byPlayer.remove(id, m);
            }
            resetPlayer(event.getPlayer());
        }
        chatGroup.remove(id);
        staying.remove(id);
        smpOrigins.remove(id);
        lastAttacker.remove(id);
    }

    /** Les PV sous le pseudo ne se montrent pas pour un joueur en créatif ou en spectateur. */
    private static final org.bukkit.NamespacedKey HIDE_HEARTS = new org.bukkit.NamespacedKey("xsmp", "coeurs_caches");

    private static void heartsFor(Player p) {
        org.bukkit.attribute.AttributeInstance a = p.getAttribute(org.bukkit.attribute.Attribute.BELOW_NAME_DISTANCE);
        if (a == null) {
            return;
        }
        boolean hide = p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR;
        boolean hidden = a.getModifier(HIDE_HEARTS) != null;
        if (hide && !hidden) {
            // Distance d'affichage ramenée à 0 : personne ne voit la ligne sous son pseudo
            a.addTransientModifier(new org.bukkit.attribute.AttributeModifier(HIDE_HEARTS, -1, org.bukkit.attribute.AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        } else if (!hide && hidden) {
            a.removeModifier(HIDE_HEARTS);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHeartsMode(org.bukkit.event.player.PlayerGameModeChangeEvent event) {
        Player p = event.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) {
                heartsFor(p);
            }
        });
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        heartsFor(event.getPlayer());
        if (!lobby) {
            return;
        }
        Player p = event.getPlayer();
        // Ceux qui sont en duel ne le voient pas (et lui ne les voit pas)
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o != p && chatGroup.containsKey(o.getUniqueId())) {
                p.hidePlayer(plugin, o);
                o.hidePlayer(plugin, p);
            }
        }
        p.setWorldBorder(null);
        p.resetPlayerTime();
        // A-t-il du stuff au SMP ? (pour le bouton « SMP » du choix des kits)
        Network net = plugin.network();
        if (net != null && net.active()) {
            JsonObject b = new JsonObject();
            b.addProperty("check", true);
            JsonArray ids = new JsonArray();
            ids.add(p.getUniqueId().toString());
            b.add("players", ids);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) {
                    net.send("inv-ask", b, p);
                }
            }, 20L);
        }
    }

    // ───────────────────────────── Kit SMP (au lobby) ─────────────────────────────

    /** Null : pas encore de réponse du SMP. */
    public Boolean smpStuff(UUID id) {
        return smpStuff.get(id);
    }

    public boolean smpStakes() {
        return smpStakes;
    }

    /** Le réseau répond (le proxy garde la copie des inventaires du SMP, même quand le SMP est vide ou éteint). */
    public boolean smpReachable() {
        Network net = plugin.network();
        return net != null && net.active();
    }

    private String smpCheck(Player from, String targetName, boolean mise) {
        if (!smpReachable()) {
            return "Le réseau ne répond pas : impossible de récupérer vos inventaires du SMP.";
        }
        Boolean mine = smpStuff.get(from.getUniqueId());
        if (!Boolean.TRUE.equals(mine)) {
            return mine == null ? "Le SMP n'a pas encore répondu, réessaie dans un instant." : "Tu n'as pas encore de stuff sur le SMP.";
        }
        Player target = Bukkit.getPlayerExact(targetName); // ailleurs : son serveur vérifiera quand il acceptera
        if (target != null && Boolean.FALSE.equals(smpStuff.get(target.getUniqueId()))) {
            return target.getName() + " n'a pas encore de stuff sur le SMP.";
        }
        if (mise && !smpStakes) {
            return "Les duels avec mise sont désactivés sur le SMP.";
        }
        return null;
    }

    /** Défi « stuff du SMP » accepté au lobby : on demande au SMP une copie des deux inventaires. */
    private String smpAccept(Player p, Challenge c, Player challenger) {
        if (challenger == null) {
            return c.fromName() + " n'est plus au lobby.";
        }
        if (busy(challenger) || byPlayer.containsKey(c.from())) {
            return c.fromName() + " est déjà en duel.";
        }
        if (!smpReachable()) {
            return "Le réseau ne répond pas : impossible de récupérer vos inventaires du SMP.";
        }
        for (PendingSmp ps : pendingSmp.values()) {
            if (ps.a().equals(c.from()) || ps.b().equals(c.from()) || ps.a().equals(p.getUniqueId()) || ps.b().equals(p.getUniqueId())) {
                return "Un duel avec le stuff du SMP se prépare déjà pour l'un de vous deux.";
            }
        }
        String req = UUID.randomUUID().toString().substring(0, 8);
        PendingSmp ps = new PendingSmp(c.from(), c.fromName(), p.getUniqueId(), p.getName(), c.rounds(), c.mise(), System.currentTimeMillis(), c.map());
        pendingSmp.put(req, ps);
        JsonObject b = new JsonObject();
        b.addProperty("req", req);
        b.addProperty("mise", c.mise());
        JsonArray ids = new JsonArray();
        ids.add(c.from().toString());
        ids.add(p.getUniqueId().toString());
        b.add("players", ids);
        plugin.network().send("inv-ask", b, p);
        smpNotice(ps, "<prefix><gray>On récupère vos inventaires du SMP…");
        refreshMenus(List.of(c.from(), p.getUniqueId()));
        return null;
    }

    private void smpCancel(PendingSmp ps, String mm) {
        smpNotice(ps, mm);
        smpHome(ps.a(), ps.b());
    }

    private void smpNotice(PendingSmp ps, String mm) {
        for (UUID id : List.of(ps.a(), ps.b())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                Text.send(p, mm);
            }
        }
    }

    /** Lobby : qui a du stuff au SMP. */
    private void smpStatus(JsonObject b) {
        if (b.has("stakes")) {
            smpStakes = b.get("stakes").getAsBoolean();
        }
        List<UUID> changed = new ArrayList<>();
        for (Map.Entry<String, JsonElement> e : b.getAsJsonObject("has").entrySet()) {
            UUID id = UUID.fromString(e.getKey());
            smpStuff.put(id, e.getValue().getAsBoolean());
            changed.add(id);
        }
        refreshMenus(changed);
    }

    /** Lobby : les inventaires du SMP sont arrivés : le duel part (ou la fenêtre de mise s'ouvre). */
    private void smpLoadouts(JsonObject b) {
        smpStatus(b);
        PendingSmp ps = pendingSmp.remove(b.get("req").getAsString());
        if (ps == null) {
            return;
        }
        Player a = Bukkit.getPlayer(ps.a());
        Player o = Bukkit.getPlayer(ps.b());
        if (a == null || o == null) {
            smpCancel(ps, "<prefix><gray>Duel annulé : <white>" + Text.escape(a == null ? ps.aName() : ps.bName()) + "</white> n'est plus là.");
            return;
        }
        if (b.has("error")) {
            smpCancel(ps, "<prefix><red>Duel annulé : " + Text.escape(b.get("error").getAsString()));
            return;
        }
        if (busy(a) || busy(o) || byPlayer.containsKey(ps.a()) || byPlayer.containsKey(ps.b())) {
            smpCancel(ps, "<prefix><gray>Duel annulé : l'un de vous est déjà occupé.");
            return;
        }
        ItemStack[] la;
        ItemStack[] lb;
        try {
            JsonObject lo = b.getAsJsonObject("loadouts");
            la = Stakes.decode(lo.get(ps.a().toString()).getAsString());
            lb = Stakes.decode(lo.get(ps.b().toString()).getAsString());
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Kit SMP : inventaires illisibles (" + e.getMessage() + ").");
            smpCancel(ps, "<prefix><red>Duel annulé : inventaires du SMP illisibles.");
            return;
        }
        if (!ps.mise()) {
            startSmpMatch(a, o, ps.rounds(), la, lb, null, null, ps.map());
            return;
        }
        Stakes st = plugin.stakes();
        String err = st == null ? "Les mises ne sont pas disponibles ici." : st.openLobby(a, o, ps.rounds(), la, lb, ps.map());
        if (err != null) {
            smpCancel(ps, "<prefix><red>Duel annulé : " + Text.escape(err));
        }
    }

    /** Lobby : duel avec une copie du stuff du SMP de chacun (et la mise, gardée par le SMP, s'il y en a une). */
    void startSmpMatch(Player a, Player b, int rounds, ItemStack[] la, ItemStack[] lb, String stakeId, String pot, MapPick map) {
        List<List<UUID>> teams = List.of(List.of(a.getUniqueId()), List.of(b.getUniqueId()));
        Map<UUID, String> names = new HashMap<>(Map.of(a.getUniqueId(), a.getName(), b.getUniqueId(), b.getName()));
        Map<UUID, String> origins = new HashMap<>();
        for (Player p : List.of(a, b)) {
            String origin = smpOrigins.remove(p.getUniqueId());
            if (origin != null) {
                origins.put(p.getUniqueId(), origin);
            }
        }
        Match m = createMatch(Kit.STAKE, rounds, false, teams, names, origins, map);
        m.loadouts.put(a.getUniqueId(), la);
        m.loadouts.put(b.getUniqueId(), lb);
        if (stakeId != null) {
            m.stakeId = stakeId;
            m.stakeServer = "@survie";
            m.pot = pot;
        }
    }

    // ── SMP : copie des inventaires gardée par le proxy (le lobby la lui demande, même si le SMP est vide) ──

    /** Dernière copie envoyée de chacun (on n'envoie que ce qui change). */
    private final Map<UUID, String> sentInventories = new HashMap<>();
    private boolean offlinePushed;

    /** Sa copie d'inventaire du SMP, sans ce qu'il a misé au lobby et pas encore rendu ; vide : rien sur lui. */
    private String inventoryCopy(UUID id, ItemStack[] items) {
        Stakes st = plugin.stakes();
        ItemStack[] copy = st == null ? items : st.withDebits(id, items);
        for (ItemStack it : copy) {
            if (it != null && !it.isEmpty()) {
                return Stakes.encode(copy);
            }
        }
        return "";
    }

    private static JsonObject snap(long at, String items) {
        JsonObject o = new JsonObject();
        o.addProperty("at", at);
        o.addProperty("d", items);
        return o;
    }

    private JsonObject inventoryBody(JsonObject inv) {
        JsonObject b = new JsonObject();
        Stakes st = plugin.stakes();
        b.addProperty("stakes", st != null && st.enabled());
        b.add("inv", inv);
        return b;
    }

    private boolean inventorySync() {
        Network net = plugin.network();
        return !lobby && net != null && net.active() && net.hasLobby();
    }

    /** Toutes les 2 s : les inventaires qui ont changé. */
    private void pushInventories() {
        if (!inventorySync() || Bukkit.getOnlinePlayers().isEmpty()) {
            return;
        }
        JsonObject inv = new JsonObject();
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            String c = inventoryCopy(p.getUniqueId(), p.getInventory().getContents());
            if (!c.equals(sentInventories.put(p.getUniqueId(), c))) {
                inv.add(p.getUniqueId().toString(), snap(now, c));
            }
        }
        if (!inv.isEmpty()) {
            plugin.network().send("inv-snap", inventoryBody(inv), null);
        }
    }

    /** Juste avant qu'XSMP l'envoie au lobby : sa copie exacte, par sa propre connexion. */
    private void pushInventory(Player p) {
        if (!inventorySync()) {
            return;
        }
        String c = inventoryCopy(p.getUniqueId(), p.getInventory().getContents());
        sentInventories.put(p.getUniqueId(), c);
        JsonObject inv = new JsonObject();
        inv.add(p.getUniqueId().toString(), snap(System.currentTimeMillis(), c));
        plugin.network().send("inv-snap", inventoryBody(inv), p);
    }

    /** Il quitte le SMP (déconnexion) : sa copie finale, par un autre joueur, ou en attente du prochain. */
    private void pushLeaving(Player p) {
        String c = inventoryCopy(p.getUniqueId(), p.getInventory().getContents());
        sentInventories.remove(p.getUniqueId());
        if (!inventorySync()) {
            return;
        }
        JsonObject inv = new JsonObject();
        inv.add(p.getUniqueId().toString(), snap(System.currentTimeMillis(), c));
        plugin.network().sendWithout("inv-snap", inventoryBody(inv), p);
    }

    /**
     * Au démarrage du SMP : la copie des joueurs hors ligne (venus ces 120 derniers jours, 300 au plus), envoyée au proxy
     * dès qu'un joueur se connecte. Lue 5 par tick pour ne pas figer le serveur.
     */
    private void pushOfflineInventories() {
        if (!inventorySync()) {
            return;
        }
        long since = System.currentTimeMillis() - 120L * 24 * 3600 * 1000;
        List<org.bukkit.OfflinePlayer> list = new ArrayList<>();
        for (org.bukkit.OfflinePlayer o : Bukkit.getOfflinePlayers()) {
            if (!o.isOnline() && o.getLastSeen() > since) {
                list.add(o);
            }
        }
        list.sort(Comparator.comparingLong(org.bukkit.OfflinePlayer::getLastSeen).reversed());
        java.util.Iterator<org.bukkit.OfflinePlayer> it = list.subList(0, Math.min(300, list.size())).iterator();
        JsonObject[] batch = {new JsonObject()};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            for (int i = 0; i < 5 && it.hasNext(); i++) {
                org.bukkit.OfflinePlayer o = it.next();
                if (o.isOnline()) {
                    continue;
                }
                try {
                    ItemStack[] items = fr.slipers.xsmp.inventory.OfflineInventory.load(o.getUniqueId());
                    if (items != null) {
                        batch[0].add(o.getUniqueId().toString(), snap(o.getLastSeen(), inventoryCopy(o.getUniqueId(), items)));
                    }
                } catch (IOException | RuntimeException e) {
                    plugin.getLogger().fine("Copie d'inventaire de " + o.getName() + " impossible : " + e.getMessage());
                }
            }
            if (batch[0].size() >= 20 || !it.hasNext() && !batch[0].isEmpty()) {
                plugin.network().send("inv-snap", inventoryBody(batch[0]), null);
                batch[0] = new JsonObject();
            }
            if (!it.hasNext()) {
                task.cancel();
            }
        }, 1L, 1L);
    }

    /** Participant (joueur ou bot) derrière cette entité, ou null. */
    private UUID fighter(Object entity) {
        if (entity instanceof Player p) {
            return p.getUniqueId();
        }
        Bot bot = entity instanceof Mannequin m ? botBodies.get(m.getUniqueId()) : null;
        return bot == null ? null : bot.id;
    }

    /** Duel de cette entité (joueur ou corps de bot), ou null. */
    private Match matchOf(Entity entity) {
        if (entity instanceof Player p) {
            return byPlayer.get(p.getUniqueId());
        }
        UUID id = fighter(entity);
        return id == null ? null : matches.stream().filter(m -> m.isBot(id)).findFirst().orElse(null);
    }

    /** {@code by} est responsable de ce qui va arriver à {@code victim} (explosion d'un cristal). */
    void blame(UUID victim, UUID by) {
        lastAttacker.put(victim, new Object[]{by, System.currentTimeMillis()});
    }

    /** Le dernier à l'avoir touché, il y a moins de 10 s (ou null). */
    UUID lastAttacker(UUID victim) {
        Object[] last = lastAttacker.get(victim);
        return last != null && System.currentTimeMillis() - (Long) last[1] < 10_000 ? (UUID) last[0] : null;
    }

    private UUID attacker(EntityDamageEvent event) {
        return event instanceof EntityDamageByEntityEvent e
                ? fighter(e.getDamager() instanceof Projectile pr ? pr.getShooter() : e.getDamager()) : null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        UUID victim = lobby ? fighter(event.getEntity()) : null;
        Match m = victim == null ? null : matchOf(event.getEntity());
        if (m == null) {
            return;
        }
        if (!m.fighting(victim) || m.isBot(victim) && event.getCause() == EntityDamageEvent.DamageCause.FALL && m.bot.softLanding()) {
            event.setCancelled(true);
            return;
        }
        UUID by = attacker(event);
        if (by != null) {
            if (m.team(by) == m.team(victim) && !by.equals(victim)) {
                event.setCancelled(true); // pas de tir ami
                return;
            }
            if (!m.fighting(by)) {
                event.setCancelled(true);
                return;
            }
            blame(victim, by);
        }
        if (m.isBot(victim) && m.bot.parries(event)) {
            event.setCancelled(true);
            return;
        }
        if (by != null && !by.equals(victim) && event instanceof EntityDamageByEntityEvent e) {
            boolean arrow = e.getDamager() instanceof org.bukkit.entity.AbstractArrow && !(e.getDamager() instanceof org.bukkit.entity.Trident);
            boolean melee = event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK && !(e.getDamager() instanceof Projectile);
            m.landed(by, victim, melee, e.isCritical(), arrow);
        }
        if (m.dummy() && m.isBot(victim)) {
            // Le mannequin ne perd pas de vie : il recule, c'est tout
            if (by == null) {
                event.setCancelled(true);
            } else {
                event.setDamage(0);
            }
            return;
        }
        if (m.kit.noDamage()) {
            if (by != null && event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK) {
                event.setDamage(0);
                m.hit(by, victim, 0);
            } else {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLethal(EntityDamageEvent event) {
        UUID id = lobby ? fighter(event.getEntity()) : null;
        Match m = id == null ? null : matchOf(event.getEntity());
        if (m == null || !(event.getEntity() instanceof LivingEntity victim) || !m.fighting(id) || m.kit.noDamage()) {
            return;
        }
        UUID by = attacker(event);
        double real = Math.min(event.getFinalDamage(), victim.getHealth() + victim.getAbsorptionAmount());
        if (by != null && !by.equals(id)) {
            m.hit(by, id, real);
        }
        m.taken(id, real);
        if (victim.getHealth() + victim.getAbsorptionAmount() - event.getFinalDamage() > 0) {
            return;
        }
        if (victim.getEquipment() != null && (victim.getEquipment().getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
                || victim.getEquipment().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING)) {
            return; // le totem le sauve, comme en vrai
        }
        event.setCancelled(true);
        m.eliminate(id, by != null ? by : lastAttacker(id));
    }

    /** Le corps du perdant au ralenti ne laisse rien tomber. */
    @EventHandler
    public void onCorpse(org.bukkit.event.entity.EntityDeathEvent event) {
        if (event.getEntity().getScoreboardTags().contains(FinalBlow.TAG)) {
            event.getDrops().clear();
            event.setDroppedExp(0);
        }
    }

    /** Les cœurs sous le pseudo des joueurs (et sous le nom des bots), au lobby comme sur le SMP. */
    boolean heartsShown() {
        return plugin.getConfig().getBoolean("duels.coeurs-au-dessus-de-la-tete", true);
    }

    private void showHearts() {
        org.bukkit.scoreboard.Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
        org.bukkit.scoreboard.Objective o = board.getObjective(HEARTS);
        if (!heartsShown()) {
            if (o != null) {
                o.unregister();
            }
            return;
        }
        if (o == null) {
            o = board.registerNewObjective(HEARTS, org.bukkit.scoreboard.Criteria.HEALTH,
                    net.kyori.adventure.text.Component.text("❤", net.kyori.adventure.text.format.NamedTextColor.RED), org.bukkit.scoreboard.RenderType.INTEGER);
        }
        o.setDisplaySlot(org.bukkit.scoreboard.DisplaySlot.BELOW_NAME);
        // Les joueurs déjà là : le jeu ne remet leur score à jour qu'au prochain changement de vie
        for (Player p : Bukkit.getOnlinePlayers()) {
            heartsFor(p);
            try {
                o.getScore(p.getName()).setScore((int) Math.ceil(p.getHealth() + p.getAbsorptionAmount()));
            } catch (Exception ignored) {
                // score en lecture seule : il viendra au prochain changement
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player p = event.getPlayer();
        Match m = lobby ? byPlayer.get(p.getUniqueId()) : null;
        if (m != null) {
            event.setCancelled(true);
            event.deathMessage(null);
            m.eliminate(p.getUniqueId(), null);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onRegain(EntityRegainHealthEvent event) {
        if (!lobby || !(event.getEntity() instanceof Player p)) {
            return;
        }
        Match m = byPlayer.get(p.getUniqueId());
        if (m != null && !m.kit.regen() && (event.getRegainReason() == EntityRegainHealthEvent.RegainReason.SATIATED
                || event.getRegainReason() == EntityRegainHealthEvent.RegainReason.REGEN)) {
            event.setCancelled(true);
        }
    }

    /** Pendant le 3, 2, 1 : on peut tourner la tête, pas bouger. */
    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!lobby) {
            return;
        }
        Match m = byPlayer.get(event.getPlayer().getUniqueId());
        if (m == null || m.state != Match.State.FREEZE || !m.alive.contains(event.getPlayer().getUniqueId())) {
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getX() != to.getX() || from.getZ() != to.getZ() || to.getY() > from.getY()) {
            Location back = from.clone();
            back.setYaw(to.getYaw());
            back.setPitch(to.getPitch());
            event.setTo(back);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (!lobby) {
            return;
        }
        Match m = byPlayer.get(event.getPlayer().getUniqueId());
        if (m != null && !m.fighting(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    /** Les soupes : un clic droit rend 3,5 cœurs tout de suite, sans la boire. (Un clic dans le vide arrive déjà « annulé ».) */
    @EventHandler
    public void onSoup(PlayerInteractEvent event) {
        if (!lobby || !event.getAction().isRightClick() || event.getItem() == null || event.getItem().getType() != Material.MUSHROOM_STEW
                || event.getHand() == null) {
            return;
        }
        Player p = event.getPlayer();
        Match m = byPlayer.get(p.getUniqueId());
        if (m == null || m.kit.stake()) {
            return;
        }
        event.setCancelled(true);
        var max = p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
        double full = max == null ? 20 : max.getValue();
        if (!m.fighting(p.getUniqueId()) || p.getHealth() >= full) {
            return;
        }
        p.setHealth(Math.min(full, p.getHealth() + SOUP_HEAL));
        p.getInventory().setItem(event.getHand(), null);
        p.getWorld().playSound(p, Sound.ENTITY_GENERIC_DRINK, 0.6f, 1.3f);
    }

    /** Vie rendue par une soupe. */
    static final double SOUP_HEAL = 7;

    @EventHandler(ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent event) {
        if (lobby && event.getEntity().getShooter() instanceof Player p) {
            Match m = byPlayer.get(p.getUniqueId());
            if (m != null && !m.fighting(p.getUniqueId())) {
                event.setCancelled(true);
            } else if (m != null && event.getEntity() instanceof org.bukkit.entity.AbstractArrow && !(event.getEntity() instanceof org.bukkit.entity.Trident)) {
                m.fight(p.getUniqueId()).shot++;
            }
        }
    }

    /** Une perle lancée hors de l'arène ne l'emmène pas dehors. */
    @EventHandler(ignoreCancelled = true)
    public void onPearl(PlayerTeleportEvent event) {
        if (!lobby || event.getCause() != PlayerTeleportEvent.TeleportCause.ENDER_PEARL) {
            return;
        }
        Match m = byPlayer.get(event.getPlayer().getUniqueId());
        if (m != null && m.arena != null) {
            if (m.arena.beyond(event.getTo(), 0.4)) {
                event.setCancelled(true);
            }
        }
    }

    /** Le lobby interdit les blocs ; en duel UHC ou Crystal, on peut poser (et casser ce qu'on a posé). */
    public boolean buildAllowed(Player p) {
        Match m = byPlayer.get(p.getUniqueId());
        return m != null && m.kit.build() && m.fighting(p.getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlace(BlockPlaceEvent event) {
        if (!lobby || !arenas.isArenaWorld(event.getBlock().getWorld())) {
            return;
        }
        Player p = event.getPlayer();
        Match m = byPlayer.get(p.getUniqueId());
        if (m == null) {
            if (!p.isOp()) {
                event.setCancelled(true);
            }
            return;
        }
        Block b = event.getBlock();
        if (!buildAllowed(p) || !m.arena.insideBlock(b.getX(), b.getZ()) || b.getY() > Arena.SURFACE + 24 || b.getY() < Arena.FLOOR) {
            event.setCancelled(true);
            return;
        }
        event.setCancelled(false);
        arenas.touch(b);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBreak(BlockBreakEvent event) {
        if (!lobby || !arenas.isArenaWorld(event.getBlock().getWorld())) {
            return;
        }
        Player p = event.getPlayer();
        Match m = byPlayer.get(p.getUniqueId());
        if (m == null) {
            if (!p.isOp()) {
                event.setCancelled(true);
            }
            return;
        }
        if (!buildAllowed(p) || !arenas.placed(event.getBlock())) {
            event.setCancelled(true);
            return;
        }
        event.setCancelled(false);
        event.setDropItems(false);
        arenas.touch(event.getBlock());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBucket(PlayerBucketEmptyEvent event) {
        if (!lobby || !arenas.isArenaWorld(event.getBlock().getWorld())) {
            return;
        }
        Match m = byPlayer.get(event.getPlayer().getUniqueId());
        if (!buildAllowed(event.getPlayer()) || !m.arena.insideBlock(event.getBlock().getX(), event.getBlock().getZ())) {
            event.setCancelled(true);
            return;
        }
        arenas.touch(event.getBlock());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onFill(PlayerBucketFillEvent event) {
        if (!lobby || !arenas.isArenaWorld(event.getBlock().getWorld())) {
            return;
        }
        Block b = event.getBlockClicked();
        if (!buildAllowed(event.getPlayer()) || !arenas.placed(b)) {
            event.setCancelled(true);
            return;
        }
        arenas.touch(b);
    }

    /** Éditeur de kit : s'accroupir enregistre ; l'armure ne se range pas. */
    @EventHandler
    public void onSneak(PlayerToggleSneakEvent event) {
        if (event.isSneaking() && editing.containsKey(event.getPlayer().getUniqueId())) {
            saveEdit(event.getPlayer());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player p && editing.containsKey(p.getUniqueId())
                && (event.getSlotType() == InventoryType.SlotType.ARMOR || event.getClick().isKeyboardClick() && event.getHotbarButton() < 0)) {
            event.setCancelled(true);
        }
    }

    /** {@code /lobby} pendant un duel regardé ou l'éditeur : retour au menu. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (!lobby) {
            return;
        }
        Player p = event.getPlayer();
        String label = event.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        if (!label.equals("lobby") && !label.equals("hub") && !label.equals("quitter") && !label.equals("menu")) {
            return;
        }
        if (bySpectator.containsKey(p.getUniqueId())) {
            event.setCancelled(true);
            leaveSpectate(p.getUniqueId(), false);
        } else if (editing.containsKey(p.getUniqueId())) {
            event.setCancelled(true);
            cancelEdit(p);
        }
    }

    /** Chat d'un duel : seulement entre ses joueurs et spectateurs (et le lobby ne l'entend pas). */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        if (!lobby) {
            return;
        }
        Integer group = chatGroup.get(event.getPlayer().getUniqueId());
        event.viewers().removeIf((Audience a) -> a instanceof Player v && !Objects.equals(chatGroup.get(v.getUniqueId()), group));
    }

    // ───────────────────────────── Fichier ─────────────────────────────

    private void load() {
        if (!file.isFile()) {
            return;
        }
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection js = yml.getConfigurationSection("joueurs");
        if (js == null) {
            return;
        }
        for (String key : js.getKeys(false)) {
            ConfigurationSection s = js.getConfigurationSection(key);
            UUID id;
            try {
                id = UUID.fromString(key);
            } catch (IllegalArgumentException e) {
                continue;
            }
            if (s == null) {
                continue;
            }
            Stats st = new Stats();
            st.name = s.getString("nom", "?");
            st.wins = s.getInt("victoires");
            st.losses = s.getInt("defaites");
            st.streak = s.getInt("serie");
            st.best = s.getInt("record");
            st.effect = s.getString("effet", VictoryEffect.LIGHTNING.key);
            st.comboRecord = s.getInt("combo");
            st.dailyDone = s.getInt("defis-reussis");
            st.dailyDay = s.getLong("defis-jour");
            List<Integer> prog = s.getIntegerList("defis");
            for (int i = 0; i < Math.min(3, prog.size()); i++) {
                st.daily[i] = prog.get(i);
            }
            if (st.streak > 0) {
                streaks.put(id, st.streak);
            }
            stats.put(id, st);
            ConfigurationSection lv = s.getConfigurationSection("niveaux");
            if (lv != null) {
                for (String k : lv.getKeys(false)) {
                    Kit kit = Kit.parse(k);
                    String[] parts = lv.getString(k, "").split(";");
                    if (kit == null || parts.length != 3) {
                        continue;
                    }
                    try {
                        KitStats kst = st.kit(kit);
                        kst.elo = Integer.parseInt(parts[0]);
                        kst.wins = Integer.parseInt(parts[1]);
                        kst.losses = Integer.parseInt(parts[2]);
                    } catch (NumberFormatException ignored) {
                        st.kits.remove(kit);
                    }
                }
            }
            ConfigurationSection tr = s.getConfigurationSection("entrainement");
            if (tr != null) {
                for (String k : tr.getKeys(false)) {
                    Kit kit = Kit.parse(k);
                    BotLevel level = BotLevel.parse(tr.getString(k));
                    if (kit != null && level != null) {
                        st.beaten.put(kit, level);
                    }
                }
            }
            if (st.master()) {
                masters.add(id);
            }
            for (String h : s.getStringList("historique")) {
                Past past = Past.decode(h);
                if (past != null && st.history.size() < Past.KEEP) {
                    st.history.add(past);
                }
            }
            if (!s.getStringList("favoris").isEmpty()) {
                favorites.put(id, new java.util.LinkedHashSet<>(s.getStringList("favoris")));
            }
            List<Map<?, ?>> named = s.getMapList("persos");
            if (!named.isEmpty()) {
                Persos ps = new Persos();
                for (Map<?, ?> m : named) {
                    if (ps.kits.size() >= MAX_PERSOS) {
                        break;
                    }
                    Object n = m.get("nom");
                    Object k = m.get("kit");
                    ps.names.add(n == null ? ps.freeName() : String.valueOf(n));
                    ps.kits.add(CustomKit.parse(k == null ? "" : String.valueOf(k)));
                }
                ps.chosen = s.getInt("perso-choisi");
                ps.current();
                customs.put(id, ps);
            } else {
                CustomKit own = CustomKit.parse(s.getString("perso"));
                if (!own.isEmpty()) {
                    Persos ps = persos(id);
                    ps.kits.set(0, own);
                }
            }
            ConfigurationSection ks = s.getConfigurationSection("kits");
            if (ks != null) {
                for (String k : ks.getKeys(false)) {
                    Kit kit = Kit.parse(k);
                    if (kit == null) {
                        continue;
                    }
                    Map<Integer, Integer> layout = new HashMap<>();
                    for (String pair : ks.getString(k, "").split(";")) {
                        String[] kv = pair.split("=");
                        if (kv.length == 2) {
                            try {
                                layout.put(Integer.parseInt(kv[0]), Integer.parseInt(kv[1]));
                            } catch (NumberFormatException ignored) {
                                // ignoré
                            }
                        }
                    }
                    layouts.computeIfAbsent(id, x -> new EnumMap<>(Kit.class)).put(kit, layout);
                }
            }
        }
    }

    private void save() {
        if (!lobby) {
            return;
        }
        YamlConfiguration yml = new YamlConfiguration();
        Set<UUID> ids = new HashSet<>(stats.keySet());
        ids.addAll(layouts.keySet());
        favorites.forEach((id, f) -> {
            if (!f.isEmpty()) {
                ids.add(id);
            }
        });
        customs.forEach((id, c) -> {
            if (!c.trivial()) {
                ids.add(id);
            }
        });
        for (UUID id : ids) {
            Stats s = stats(id);
            String base = "joueurs." + id;
            yml.set(base + ".nom", s.name);
            s.kits.forEach((kit, k) -> yml.set(base + ".niveaux." + kit.key, k.elo + ";" + k.wins + ";" + k.losses));
            yml.set(base + ".victoires", s.wins);
            yml.set(base + ".defaites", s.losses);
            yml.set(base + ".serie", s.streak);
            yml.set(base + ".record", s.best);
            if (!VictoryEffect.LIGHTNING.key.equals(s.effect)) {
                yml.set(base + ".effet", s.effect);
            }
            if (s.comboRecord > 0) {
                yml.set(base + ".combo", s.comboRecord);
            }
            if (s.dailyDone > 0) {
                yml.set(base + ".defis-reussis", s.dailyDone);
            }
            if (s.dailyDay > 0) {
                yml.set(base + ".defis-jour", s.dailyDay);
                yml.set(base + ".defis", java.util.Arrays.stream(s.daily).boxed().toList());
            }
            s.beaten.forEach((kit, level) -> yml.set(base + ".entrainement." + kit.key, level.key));
            if (!s.history.isEmpty()) {
                yml.set(base + ".historique", s.history.stream().map(Past::encode).toList());
            }
            if (!favorites.getOrDefault(id, Set.of()).isEmpty()) {
                yml.set(base + ".favoris", List.copyOf(favorites.get(id)));
            }
            Persos ps = customs.get(id);
            if (ps != null && !ps.trivial()) {
                // « perso » : le kit choisi (lu par les anciennes versions) ; « persos » : tous, avec leur nom
                yml.set(base + ".perso", ps.current().toString());
                List<Map<String, Object>> named = new ArrayList<>();
                for (int i = 0; i < ps.kits.size(); i++) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("nom", ps.names.get(i));
                    m.put("kit", ps.kits.get(i).toString());
                    named.add(m);
                }
                yml.set(base + ".persos", named);
                yml.set(base + ".perso-choisi", ps.chosen);
            }
            Map<Kit, Map<Integer, Integer>> l = layouts.get(id);
            if (l != null) {
                l.forEach((kit, map) -> {
                    StringBuilder b = new StringBuilder();
                    map.forEach((d, slot) -> b.append(b.isEmpty() ? "" : ";").append(d).append('=').append(slot));
                    yml.set(base + ".kits." + kit.key, b.toString());
                });
            }
        }
        try {
            yml.save(file);
            dirty = false;
        } catch (IOException e) {
            plugin.getLogger().warning("duels.yml : " + e.getMessage());
        }
    }

    /** Pour /duel stats. */
    public String statsLine(UUID id) {
        Stats s = stats(id);
        int global = s.globalElo();
        int r = rank(id, null);
        StringBuilder kits = new StringBuilder();
        s.kits.forEach((kit, k) -> {
            if (k.games() > 0) {
                kits.append("\n<gray>   ").append(kit.colored()).append(" <dark_gray>·</dark_gray> ").append(Tier.describe(k.elo, k.games()))
                        .append(" <dark_gray>(").append(k.elo).append(" ELO, ").append(k.wins).append("V ").append(k.losses).append("D)");
            }
        });
        StringBuilder past = new StringBuilder();
        if (!s.history.isEmpty()) {
            past.append("\n<gray>Derniers duels :");
            for (Past h : s.history) {
                past.append("\n<gray>   ").append(pastLine(h));
            }
        }
        int done = s.mastered();
        String training = done == 0 && s.beaten.isEmpty() ? "" : "\n<gray>Défis de Training : <white>" + done + "/" + Kit.ranked().size()
                + "</white> kits où le bot expert est battu" + (s.master() ? " <dark_gray>·</dark_gray> " + MASTER_TAG : "");
        return "<white>" + Text.escape(s.name) + " <dark_gray>·</dark_gray> <gray>Niveau " + (global < 0 ? "<gray>à placer" : Tier.of(global).colored()
                + " <gray>(" + global + (r > 0 ? ", #" + r : "") + ")") + " <dark_gray>·</dark_gray> <green>" + s.wins + " V</green> <red>" + s.losses + " D</red> <dark_gray>·</dark_gray> <gray>série <white>" + s.streak
                + " <gray>(record " + s.best + ")" + kits + training + past;
    }

    /** Une ligne de l'historique : « V 2 - 1 Épée contre Bob · Dojo · +14 · il y a 3 h ». */
    public static String pastLine(Past h) {
        String mode = h.mode() == 0 ? (h.elo() >= 0 ? "<green>+" : "<red>") + h.elo() + " ELO" : h.mode() == 2 ? "<#8fb8ff>avec un bot" : "<gray>non classé";
        return (h.won() ? "<green><bold>V</bold>" : "<red><bold>D</bold>") + " <white>" + h.score() + "</white> " + h.kit().colored() + " <gray>contre <white>"
                + Text.escape(h.opponents()) + "</white>" + (h.mates().isEmpty() ? "" : " <gray>avec <white>" + Text.escape(h.mates()) + "</white>")
                + " <dark_gray>·</dark_gray> <gray>" + Text.escape(h.mapLabel()) + " <dark_gray>·</dark_gray> " + mode + " <dark_gray>·</dark_gray> <gray>" + ago(h.at());
    }

    /** Les chiffres du duel de ce joueur. */
    private FightLine fightLine(Match m, UUID id) {
        Match.Fight f = m.fight(id);
        return new FightLine(m.dealt(id), f.taken, f.crits, f.best, f.shot, f.hit);
    }

    /** Les défis d'aujourd'hui (les mêmes pour tous). */
    public List<Daily.Goal> dailyGoals() {
        return Daily.of(Daily.today());
    }

    /** Ce duel fait avancer ses défis du jour ; un défi réussi est annoncé (à lui seul) un peu après. */
    private void dailyProgress(UUID id, Stats s, Match m, boolean won) {
        s.roll();
        List<Daily.Goal> goals = Daily.of(s.dailyDay);
        Match.Fight f = m.fight(id);
        boolean players = m.bot == null;
        List<String> done = new ArrayList<>();
        for (int i = 0; i < Math.min(goals.size(), s.daily.length); i++) {
            Daily.Goal g = goals.get(i);
            int before = s.daily[i];
            if (before >= g.target()) {
                continue;
            }
            int now = switch (g.type()) {
                case WIN_KIT -> before + (players && won && m.kit == g.kit() ? 1 : 0);
                case PLAY -> before + (players ? 1 : 0);
                case BOT -> m.training() && !m.dummy() && won && m.kit == g.kit() && m.bot.level.ordinal() >= g.level().ordinal() ? 1 : before;
                case COMBO -> Math.max(before, f.best);
                case CRITS -> before + f.crits;
                case ARROWS -> before + f.hit;
            };
            s.daily[i] = Math.min(now, g.target());
            if (s.daily[i] >= g.target()) {
                s.dailyDone++;
                done.add(g.label());
                if (plugin.cosmetics() != null) {
                    plugin.cosmetics().gain(id, s.name, fr.slipers.xsmp.cosmetic.Cosmetics.DAILY, "défi du jour");
                }
            }
        }
        if (done.isEmpty()) {
            return;
        }
        dirty = true;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !p.isOnline()) {
                return;
            }
            int all = (int) java.util.stream.IntStream.range(0, goals.size()).filter(i -> s.daily[i] >= goals.get(i).target()).count();
            for (String label : done) {
                Text.send(p, "<prefix><#ffcf5c>☀</#ffcf5c> Défi du jour réussi : <white>" + Text.escape(label) + "</white> <gray>(" + all + "/" + goals.size() + ").");
            }
            p.playSound(p, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.7f, 1.4f);
            unlocked(id, s, true);
        }, 60L);
    }

    /** Un effet de victoire vient de se débloquer (par une victoire, ou par un défi du jour) : il le sait. */
    private void unlocked(UUID id, Stats s, boolean byDaily) {
        for (VictoryEffect e : VictoryEffect.values()) {
            boolean now = byDaily ? e.daily > 0 && e.daily == s.dailyDone : e.wins > 0 && e.wins == s.wins;
            if (!now || !e.unlocked(s)) {
                continue;
            }
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                Player p = Bukkit.getPlayer(id);
                if (p != null && p.isOnline()) {
                    Text.send(p, "<prefix><#ff8fb8>✦</#ff8fb8> Effet de victoire débloqué : <white>" + e.label + "</white><gray>. Choisis-le dans Duels → Classement → Effets.");
                }
            }, 80L);
        }
    }

    /** Bot battu en Training : retenu s'il est plus fort que les précédents dans ce kit. */
    private void challenge(UUID id, Stats s, Kit kit, BotLevel level) {
        if (!Kit.ranked().contains(kit)) {
            return; // le kit perso : chacun a le sien
        }
        BotLevel before = s.beaten.get(kit);
        if (before != null && before.ordinal() >= level.ordinal()) {
            return;
        }
        boolean wasMaster = s.master();
        s.beaten.put(kit, level);
        if (s.master()) {
            masters.add(id);
        }
        Player p = Bukkit.getPlayer(id);
        if (p == null || level != BotLevel.EXPERT) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) {
                return;
            }
            if (s.master() && !wasMaster) {
                Text.send(p, "<prefix><#8fb8ff>◎</#8fb8ff> Bot expert battu dans <white>tous les kits</white> : tu gagnes le tag " + MASTER_TAG + "<gray> !");
                p.playSound(p, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.9f, 1.2f);
                if (plugin.ranks() != null) {
                    plugin.ranks().refresh(p);
                }
            } else {
                Text.send(p, "<prefix><#8fb8ff>◎</#8fb8ff> Défi de Training réussi : bot " + BotLevel.EXPERT.colored() + "<gray> battu en " + kit.colored()
                        + " <gray>(<white>" + s.mastered() + "/" + Kit.ranked().size() + "</white>).");
            }
        }, 40L);
    }

    /** Joueurs qu'on peut défier : ceux du réseau (et d'ici), amis d'abord. */
    public List<UUID> challengeable(Player viewer) {
        Set<UUID> ids = new java.util.LinkedHashSet<>();
        Bukkit.getOnlinePlayers().forEach(p -> ids.add(p.getUniqueId()));
        Network net = plugin.network();
        if (net != null && net.active()) {
            ids.addAll(net.everyone());
        }
        ids.remove(viewer.getUniqueId());
        List<UUID> list = new ArrayList<>(ids);
        Set<UUID> friends = plugin.friends() == null ? Set.of() : plugin.friends().friendIds(viewer.getUniqueId());
        list.sort(Comparator.comparing((UUID u) -> !friends.contains(u)).thenComparing(u -> nameOf(u).toLowerCase(Locale.ROOT)));
        return list;
    }

    public String nameOf(UUID id) {
        Player p = Bukkit.getPlayer(id);
        if (p != null) {
            return p.getName();
        }
        Network net = plugin.network();
        String n = net == null ? null : net.nameOf(id);
        return n != null ? n : stats.containsKey(id) ? stats.get(id).name : "?";
    }

    /** Serveur de ce joueur (nom affiché) ; null s'il est ici. */
    public String serverOf(UUID id) {
        if (Bukkit.getPlayer(id) != null) {
            return null;
        }
        Network net = plugin.network();
        String s = net == null ? null : net.serverOf(id);
        return s == null ? null : net.display(s);
    }

    /** En duel (au lobby). */
    public boolean inDuel(UUID id) {
        Match m = byPlayer.get(id);
        return m != null && m.active();
    }

    public NamespacedKey editorTag() {
        return editorTag;
    }

    public void touchMenu(Player p) {
        refreshMenus(List.of(p.getUniqueId()));
    }
}
