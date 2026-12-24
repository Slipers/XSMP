package fr.slipers.xsmp.duel;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Firework;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.util.Vector;

/**
 * Un duel au lobby : deux équipes (1 ou 2 joueurs, ou un bot), un kit, 1, 3 ou 5 manches. Déroulé : on attend que tout
 * le monde soit au lobby, le vote de la map s'il y en a un, 5 secondes de compte à rebours, l'arrivée en ascenseur ({@link Cinematic}), puis les manches
 * (3, 2, 1, combattez !). Un joueur à terre (ou tombé, au sumo) regarde la fin de la manche en spectateur.
 */
public final class Match {

    public enum State {WAITING, VOTING, COUNTDOWN, CINEMATIC, FREEZE, FIGHT, ROUND_END, ENDED}

    private static int nextId = 1;
    public static final int BOXING_HITS = 100;
    /** Temps pour voter la map (il s'arrête dès que tout le monde a voté). */
    private static final int VOTE_TICKS = 12 * 20;

    final int id = nextId++;
    final Duels duels;
    final XSMPPlugin plugin;
    final Kit kit;
    final int rounds;
    final boolean ranked;
    final List<List<UUID>> teams;
    final Map<UUID, String> names;
    /** Serveur d'où vient chaque joueur (null : du lobby), pour l'y renvoyer après. */
    final Map<UUID, String> origins;
    final Set<UUID> spectators = new LinkedHashSet<>();
    final Set<UUID> alive = new HashSet<>();
    final Map<UUID, Integer> hits = new HashMap<>();
    final Map<UUID, Double> dealt = new HashMap<>();
    final int[] score = new int[2];
    State state = State.WAITING;
    Arena arena;
    /** La map (null tant que le vote n'est pas fini). */
    ArenaTheme theme;
    final MapPick map;
    private final Map<UUID, MapPick> votes = new HashMap<>();
    private int lastVote;
    /** Adversaire d'entraînement (null : que des joueurs) ; il est seul dans son équipe. */
    final Bot bot;
    long deadline;
    long createdAt = System.currentTimeMillis();
    private int countdown;
    private int stateTicks;
    /** L'arène qui se prépare (pour l'avancement affiché). */
    private Arena preparing;
    private int shownLoading = -1;
    /** Temps passé dans l'arène une fois le duel fini, avant le retour au menu. */
    static final int STAY = 7 * 20;
    /** Tick du départ (la caméra du menu recule, fondu au noir), à la fin du compte à rebours. */
    private int departAt = -1;
    /** Duel à enjeu : la mise gardée sur ce SMP, et la copie de l'inventaire du SMP de chacun. */
    String stakeId;
    String stakeServer;
    String pot;
    final Map<UUID, ItemStack[]> loadouts = new HashMap<>();
    /** Kit perso : celui du joueur qui a lancé le défi, tel qu'il était à ce moment-là (les deux se battent avec). */
    CustomKit custom;
    /** Entre deux manches : ceux qui ont été reposés sur leur trappe ; tick du départ en l'air. */
    private final Set<UUID> landed = new HashSet<>();
    private int relaunchAt = -1;
    private long roundSeed;
    private int round;
    private final List<Cinematic> cinematics = new ArrayList<>();
    /** Le coup final au ralenti en cours ; le dernier joueur à terre de la manche (pour son corps). */
    private FinalBlow finale;
    private FinalBlow.Fall fall;
    private UUID fallBy;
    /** Le coup final : foudre, son de victoire, message et titre, joués après le ralenti (au point où le perdant est tombé). */
    private java.util.function.Consumer<Location> afterBlow;
    private final Set<UUID> arrived = new HashSet<>();

    Match(Duels duels, Kit kit, int rounds, boolean ranked, List<List<UUID>> teams, Map<UUID, String> names, Map<UUID, String> origins,
          MapPick map, Bot bot) {
        this.duels = duels;
        this.map = map;
        this.bot = bot;
        this.plugin = duels.plugin;
        this.kit = kit;
        this.rounds = rounds;
        this.ranked = ranked;
        this.teams = teams;
        this.names = names;
        this.origins = origins;
        this.theme = map.theme() != null ? map.theme() : map.vote() && duels.maps(kit).size() > 1 ? null : randomMap();
        this.deadline = System.currentTimeMillis() + 30_000;
    }

    private ArenaTheme randomMap() {
        List<ArenaTheme> all = duels.maps(kit);
        return all.get(ThreadLocalRandom.current().nextInt(all.size()));
    }

    // ───────────────────────────── Vote de la map ─────────────────────────────

    private void startVote() {
        state = State.VOTING;
        stateTicks = 0;
        for (Player p : online(participants())) {
            if (plugin.worldMenus() != null && plugin.worldMenus().isOpen(p)) {
                plugin.worldMenus().showDuels(p);
            } else {
                StringBuilder line = new StringBuilder("<prefix>Vote pour la map : ");
                for (MapPick m : choices()) {
                    line.append("<click:run_command:'/duel vote ").append(m.key()).append("'><aqua>[").append(m.theme() == null ? "Aléatoire" : m.label())
                            .append("]</aqua></click> ");
                }
                Text.send(p, line.toString());
            }
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.7f, 1.4f);
        }
    }

    /** Ce qu'on peut voter : chaque map de ce kit, puis « aléatoire ». */
    public List<MapPick> choices() {
        List<MapPick> list = new ArrayList<>(duels.maps(kit).stream().map(MapPick::of).toList());
        list.add(MapPick.RANDOM);
        return list;
    }

    boolean vote(UUID id, MapPick pick) {
        if (state != State.VOTING || !has(id) || !choices().contains(pick)) {
            return false;
        }
        votes.put(id, pick);
        lastVote = stateTicks;
        return true;
    }

    public MapPick voted(UUID id) {
        return votes.get(id);
    }

    public int votes(MapPick pick) {
        return (int) votes.values().stream().filter(pick::equals).count();
    }

    public int voteSeconds() {
        return Math.max(0, (VOTE_TICKS - stateTicks + 19) / 20);
    }

    /** La map la plus votée ; à égalité, une de celles-là au hasard. Sans vote : au hasard. */
    static MapPick winner(java.util.Collection<MapPick> votes, java.util.Random random) {
        Map<MapPick, Integer> count = new java.util.LinkedHashMap<>();
        votes.forEach(v -> count.merge(v, 1, Integer::sum));
        int top = count.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        List<MapPick> first = count.entrySet().stream().filter(e -> e.getValue() == top).map(Map.Entry::getKey).toList();
        return first.isEmpty() ? MapPick.RANDOM : first.get(random.nextInt(first.size()));
    }

    private void endVote() {
        MapPick w = winner(votes.values(), ThreadLocalRandom.current());
        theme = w.theme() != null ? w.theme() : randomMap();
        begin();
    }

    // ───────────────────────────── Lecture ─────────────────────────────

    public int id() {
        return id;
    }

    public Kit kit() {
        return kit;
    }

    public int rounds() {
        return rounds;
    }

    public boolean ranked() {
        return ranked;
    }

    public State state() {
        return state;
    }

    public int[] score() {
        return score.clone();
    }

    /** La map du duel (null tant que le vote n'est pas fini). */
    public ArenaTheme theme() {
        return theme;
    }

    /** L'arène du duel (null tant qu'elle n'est pas prête). */
    public Arena arena() {
        return arena;
    }

    public int countdown() {
        return countdown;
    }

    /**
     * Chargement affiché dans le menu une fois le compte à rebours fini : la construction de l'arène, la première part
     * de la barre. La suite se passe dans l'arène, selon ce que chaque joueur a reçu.
     */
    public int loading() {
        return arena != null ? BUILD_PART : preparing == null ? 0 : (int) (preparing.progress() * BUILD_PART);
    }

    private static final int BUILD_PART = 25;

    /** Le duel est fini : le temps passé dans l'arène commence. */
    void ended(int winner) {
        this.winner = winner;
        state = State.ENDED;
        stateTicks = 0;
    }

    /** L'équipe gagnante (-1 : duel pas fini). */
    private int winner = -1;

    /** Trois petits feux d'artifice au-dessus de chaque gagnant (sans dégâts : le combat est fini). */
    private void celebrate() {
        if (winner < 0 || arena == null || stateTicks > 40 || stateTicks % 14 != 6) {
            return;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (Player p : online(teams.get(winner))) {
            if (!p.getWorld().equals(arena.world) || p.getGameMode() == GameMode.SPECTATOR) {
                continue;
            }
            Color[] colors = {Color.fromRGB(0xFF5C9E), Color.fromRGB(0xFFD35C), Color.fromRGB(0x7DFF8A)};
            p.getWorld().spawn(p.getLocation().add(r.nextDouble(-1, 1), 2.2, r.nextDouble(-1, 1)), Firework.class, f -> {
                FireworkMeta meta = f.getFireworkMeta();
                meta.addEffect(FireworkEffect.builder().with(FireworkEffect.Type.BALL).withColor(colors[stateTicks / 14 % colors.length], Color.WHITE)
                        .withFade(colors[(stateTicks / 14 + 1) % colors.length]).trail(true).flicker(true).build());
                f.setFireworkMeta(meta);
                f.setPersistent(false);
            }).setTicksToDetonate(16);
        }
    }

    /** La caméra de chacun quitte l'arène vers le menu ; vrai si au moins un joueur est là pour la voir. */
    boolean flyHome() {
        stopCinematics();
        List<Player> here = online(participants());
        here.removeIf(p -> arena == null || !p.getWorld().equals(arena.world));
        for (Player p : here) {
            List<Player> others = new ArrayList<>(members());
            others.remove(p);
            int t = Math.max(0, team(p.getUniqueId()));
            Cinematic c = new Cinematic(plugin, p, arena, t, 0, others);
            cinematics.add(c);
            c.leave();
        }
        return !here.isEmpty();
    }

    public List<List<UUID>> teams() {
        return teams;
    }

    public String name(UUID id) {
        return names.getOrDefault(id, "?");
    }

    public List<UUID> participants() {
        List<UUID> all = new ArrayList<>();
        teams.forEach(all::addAll);
        return all;
    }

    /** Les participants, sans le bot. */
    List<UUID> humans() {
        List<UUID> all = participants();
        all.removeIf(this::isBot);
        return all;
    }

    public boolean isBot(UUID id) {
        return bot != null && bot.id.equals(id);
    }

    /** Un duel de Training : seul contre un bot (pas un 2 contre 2 complété par un bot). */
    public boolean training() {
        return bot != null && teams.get(team(bot.id)).size() == 1;
    }

    /** Entraînement au combo : le bot est un mannequin qui ne se défend pas. */
    public boolean dummy() {
        return bot != null && bot.dummy;
    }

    /** Le niveau du bot (null : pas de bot). */
    public BotLevel level() {
        return bot == null ? null : bot.level;
    }

    /** Où le bot commence chaque manche (à sa place dans son équipe). */
    private Location botSpawn() {
        int side = team(bot.id);
        List<UUID> mine = teams.get(side);
        int[] lanes = arena.lanes(side, mine.size());
        return arena.spawn(side, lanes[Math.min(mine.indexOf(bot.id), lanes.length - 1)]);
    }

    /** L'adversaire du bot : le plus proche encore debout. */
    private Player botTarget() {
        Location at = bot.present() ? bot.body().getLocation() : null;
        return online(teams.get(1 - team(bot.id))).stream().filter(p -> alive.contains(p.getUniqueId()))
                .min(java.util.Comparator.comparingDouble(p -> at == null || p.getWorld() != at.getWorld() ? 0 : p.getLocation().distanceSquared(at)))
                .orElse(null);
    }

    public boolean has(UUID id) {
        return teams.get(0).contains(id) || teams.get(1).contains(id);
    }

    public int team(UUID id) {
        return teams.get(0).contains(id) ? 0 : teams.get(1).contains(id) ? 1 : -1;
    }

    int winsNeeded() {
        return rounds / 2 + 1;
    }

    /** « Slipers » ou « Slipers et Bob ». */
    public String teamNames(int t) {
        List<String> n = teams.get(t).stream().map(this::name).toList();
        return String.join(" et ", n);
    }

    /** En jeu pour de vrai (le menu du lobby reste fermé). */
    boolean active() {
        return state == State.CINEMATIC || state == State.FREEZE || state == State.FIGHT || state == State.ROUND_END;
    }

    boolean fighting(UUID id) {
        return state == State.FIGHT && alive.contains(id);
    }

    List<Player> online(Iterable<UUID> ids) {
        List<Player> list = new ArrayList<>();
        for (UUID id : ids) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) {
                list.add(p);
            }
        }
        return list;
    }

    List<Player> members() {
        List<Player> list = online(participants());
        list.addAll(online(spectators));
        return list;
    }

    // ───────────────────────────── Départ ─────────────────────────────

    /** Tout le monde est au lobby : compte à rebours de 5 s (l'arène se construit pendant ce temps). */
    void begin() {
        state = State.COUNTDOWN;
        countdown = 5;
        stateTicks = 0;
        preparing = duels.arenas.acquire(theme, kit == Kit.SUMO, a -> {
            if (state == State.ENDED) {
                duels.arenas.release(a);
                return;
            }
            arena = a;
            if (a == null) {
                duels.cancel(this, "<red>Impossible de préparer l'arène.");
            }
        });
        announceCountdown();
    }

    private void announceCountdown() {
        for (Player p : online(participants())) {
            // Le menu affiche déjà le compte à rebours : le titre seulement pour qui ne l'a pas
            if (plugin.worldMenus() == null || !plugin.worldMenus().isOpen(p)) {
                p.showTitle(Title.title(Text.mm("<#ffcf5c><bold>" + countdown),
                        Text.mm("<gray>Duel " + kit.colored() + " <dark_gray>·</dark_gray> <white>" + theme.label),
                        Title.Times.times(Duration.ZERO, Duration.ofMillis(1100), Duration.ofMillis(150))));
            }
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_HAT, 0.8f, 1.4f + (5 - countdown) * 0.08f);
        }
        duels.refreshMenus(participants());
    }

    private void startCinematic() {
        state = State.CINEMATIC;
        stateTicks = 0;
        duels.isolate(this);
        if (bot != null) {
            bot.place(botSpawn()); // il attend déjà sur sa trappe
        }
        List<Player> players = online(participants());
        for (int t = 0; t < 2; t++) {
            int[] lanes = arena.lanes(t, teams.get(t).size());
            int i = 0;
            for (UUID id : teams.get(t)) {
                Player p = Bukkit.getPlayer(id);
                int lane = lanes[Math.min(i++, lanes.length - 1)];
                if (p == null) {
                    continue;
                }
                duels.prepareForArena(p, this);
                List<Player> others = new ArrayList<>(players);
                others.remove(p);
                others.addAll(online(spectators));
                Cinematic c = new Cinematic(plugin, p, arena, t, lane, others, cinematics);
                cinematics.add(c);
                c.start(loading(), this::arrived);
            }
        }
    }

    private void arrived(Player p) {
        arrived.add(p.getUniqueId());
        if (arrived.containsAll(online(participants()).stream().map(Player::getUniqueId).toList())) {
            startRound();
        }
    }

    // ───────────────────────────── Manches ─────────────────────────────

    private void startRound() {
        if (state == State.ENDED) {
            return;
        }
        round++;
        fall = null;
        afterBlow = null;
        roundSeed = ThreadLocalRandom.current().nextLong();
        alive.clear();
        hits.clear();
        state = State.FREEZE;
        stateTicks = 0;
        countdown = 3;
        for (int t = 0; t < 2; t++) {
            int[] lanes = arena.lanes(t, teams.get(t).size());
            int i = 0;
            for (UUID id : teams.get(t)) {
                int lane = lanes[Math.min(i++, lanes.length - 1)];
                if (isBot(id)) {
                    alive.add(id);
                    bot.place(botSpawn());
                    bot.equip(custom != null ? custom.items() : kit.contents(roundSeed), kit);
                    continue;
                }
                Player p = Bukkit.getPlayer(id);
                if (p == null || !p.isOnline()) {
                    continue;
                }
                alive.add(id);
                if (p.isInsideVehicle()) {
                    p.leaveVehicle();
                }
                if (p.getLocation().distanceSquared(arena.spawn(t, lane)) > 2) {
                    p.teleport(arena.spawn(t, lane));
                }
                // Après le changement de monde (le jeu remet le bord du monde) : le bord de l'arène, à chaque manche
                p.setWorldBorder(arena.border());
                equip(p);
            }
        }
        freezeTick();
    }

    private void equip(Player p) {
        p.setGameMode(kit.build() ? GameMode.SURVIVAL : GameMode.ADVENTURE);
        p.setAllowFlight(false);
        p.setFlying(false);
        p.setFallDistance(0);
        p.setFireTicks(0);
        p.getActivePotionEffects().forEach(e -> p.removePotionEffect(e.getType()));
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        p.setHealth(max == null ? 20 : max.getValue());
        p.setAbsorptionAmount(0);
        p.setFoodLevel(20);
        p.setSaturation(5);
        p.setExp(0);
        p.setLevel(0);
        ItemStack[] items;
        if (kit.stake()) {
            // Une copie neuve de son inventaire du SMP à chaque manche
            ItemStack[] base = loadouts.getOrDefault(p.getUniqueId(), new ItemStack[0]);
            items = new ItemStack[Kit.SIZE];
            for (int i = 0; i < Math.min(base.length, Kit.SIZE); i++) {
                items[i] = base[i] == null || base[i].isEmpty() ? null : base[i].clone();
            }
        } else if (custom != null) {
            items = custom.items();
        } else {
            items = kit.arranged(duels.layout(p.getUniqueId(), kit), roundSeed);
        }
        p.getInventory().setContents(items);
        p.getInventory().setHeldItemSlot(0);
        retro(plugin, p, kit == Kit.RETRO);
        if (kit == Kit.BOXING) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, PotionEffect.INFINITE_DURATION, 1, false, false, true));
        }
        p.updateInventory();
    }

    /** Rétro 1.8 : vitesse d'attaque énorme, donc plus de temps de recharge ; retirée au retour au lobby. */
    static void retro(org.bukkit.plugin.Plugin plugin, Player p, boolean on) {
        org.bukkit.attribute.AttributeInstance speed = p.getAttribute(Attribute.ATTACK_SPEED);
        if (speed == null) {
            return;
        }
        org.bukkit.NamespacedKey key = new org.bukkit.NamespacedKey(plugin, "retro");
        speed.removeModifier(key);
        if (on) {
            speed.addModifier(new org.bukkit.attribute.AttributeModifier(key, 1000, org.bukkit.attribute.AttributeModifier.Operation.ADD_NUMBER,
                    org.bukkit.inventory.EquipmentSlotGroup.ANY));
        }
    }

    private void freezeTick() {
        for (Player p : members()) {
            String sub = "<gray>Manche " + round + (rounds > 1 ? " <dark_gray>·</dark_gray> <white>" + score[0] + " - " + score[1] : "");
            p.showTitle(Title.title(Text.mm("<#ffcf5c><bold>" + countdown), Text.mm(sub),
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(1100), Duration.ofMillis(100))));
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 0.8f + (3 - countdown) * 0.2f);
        }
    }

    private void fight() {
        state = State.FIGHT;
        stateTicks = 0;
        for (Player p : members()) {
            p.showTitle(Title.title(Text.mm("<#ff5c9e><bold>Combattez !"), Text.mm(kit == Kit.BOXING ? "<gray>Le premier à " + BOXING_HITS + " coups" : kit == Kit.SUMO ? "<gray>Fais-le tomber" : ""),
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(900), Duration.ofMillis(300))));
            p.playSound(p, Sound.ENTITY_ENDER_DRAGON_FLAP, 0.6f, 1.2f);
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 2f);
        }
    }

    /** Un joueur à terre (mort, tombé, déconnecté) : en spectateur jusqu'à la fin de la manche. */
    void eliminate(UUID victim, UUID killer) {
        if (!alive.remove(victim)) {
            return;
        }
        fallBy = killer != null && !killer.equals(victim) ? killer : duels.lastAttacker(victim);
        fall = fallOf(victim, fallBy);
        Player v = Bukkit.getPlayer(victim);
        boolean bodyBot = isBot(victim) && bot.body() != null;
        Location fallen = bodyBot ? bot.body().getLocation() : v != null && v.isOnline() ? v.getLocation() : null;
        String how = killer != null && !killer.equals(victim) ? "<gray> par <white>" + Text.escape(name(killer)) : "";
        UUID striker = fallBy;
        java.util.function.Consumer<Location> fx = at -> {
            for (Player p : members()) {
                p.sendMessage(Text.mm("<dark_gray>☠ <white>" + Text.escape(name(victim)) + "</white> est à terre" + how + "<gray>."));
            }
            Location strike = at != null ? at : fallen;
            if (strike != null && strike.getWorld() != null) {
                duels.effectOf(striker).play(plugin, strike);
            }
            Player vv = Bukkit.getPlayer(victim);
            if (vv != null && vv.isOnline()) {
                vv.showTitle(Title.title(Text.mm("<red><bold>À terre"), Text.mm("<gray>Fin de la manche en spectateur"),
                        Title.Times.times(Duration.ZERO, Duration.ofSeconds(2), Duration.ofMillis(300))));
            }
            Player k = killer == null ? null : Bukkit.getPlayer(killer);
            if (k != null) {
                k.playSound(k, Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.6f);
            }
        };
        boolean last = fall != null && arena != null && plugin.getConfig().getBoolean("duels.ralenti", true) && endsMatch();
        if (bodyBot) {
            bot.remove();
        }
        if (v != null && v.isOnline()) {
            v.getInventory().clear();
            v.setGameMode(GameMode.SPECTATOR);
            Location view = arena.center().add(0, 6, 0);
            view.setPitch(35);
            view.setYaw(v.getLocation().getYaw());
            v.teleport(view);
        }
        if (last) {
            afterBlow = fx; // le coup final : tout ça après le ralenti
        } else {
            fx.accept(null);
        }
        checkRound();
    }

    /** Vrai si ce joueur à terre fait gagner le duel (dernier de son équipe, dernière manche). */
    private boolean endsMatch() {
        if (state != State.FIGHT && state != State.FREEZE) {
            return false;
        }
        boolean a = teams.get(0).stream().anyMatch(alive::contains);
        boolean b = teams.get(1).stream().anyMatch(alive::contains);
        if (a && b) {
            return false;
        }
        return score[a ? 0 : 1] + 1 >= winsNeeded();
    }

    /** Le joueur à terre tel qu'il était (avant de passer spectateur), pour son corps au ralenti. */
    private FinalBlow.Fall fallOf(UUID victim, UUID killer) {
        try {
            LivingEntity body = isBot(victim) ? bot.body() : Bukkit.getPlayer(victim);
            if (body == null || !body.isValid() || arena == null || body.getWorld() != arena.world()) {
                return null;
            }
            LivingEntity by = killer == null ? null : isBot(killer) ? bot.body() : Bukkit.getPlayer(killer);
            io.papermc.paper.datacomponent.item.ResolvableProfile profile = body instanceof Player p
                    ? io.papermc.paper.datacomponent.item.ResolvableProfile.resolvableProfile(p.getPlayerProfile()) : Bot.skin(bot.level);
            return FinalBlow.Fall.of(victim, body, profile, Text.mm("<white>" + Text.escape(name(victim))), by == null ? null : by.getLocation());
        } catch (Throwable t) {
            return null;
        }
    }

    private void checkRound() {
        if (state != State.FIGHT && state != State.FREEZE) {
            return;
        }
        boolean a = teams.get(0).stream().anyMatch(alive::contains);
        boolean b = teams.get(1).stream().anyMatch(alive::contains);
        if (!a || !b) {
            roundWon(a ? 0 : 1);
        }
    }

    private void roundWon(int team) {
        score[team]++;
        state = State.ROUND_END;
        stateTicks = 0;
        boolean over = score[team] >= winsNeeded();
        for (Player p : members()) {
            boolean mine = team(p.getUniqueId()) == team;
            String title = over ? "" : (mine ? "<green><bold>Manche gagnée" : team(p.getUniqueId()) < 0 ? "<white><bold>Manche pour " + Text.escape(teamNames(team)) : "<red><bold>Manche perdue");
            if (!over) {
                p.showTitle(Title.title(Text.mm(title), Text.mm("<white>" + score[0] + " <dark_gray>-</dark_gray> " + score[1]),
                        Title.Times.times(Duration.ofMillis(100), Duration.ofSeconds(2), Duration.ofMillis(300))));
                p.playSound(p, mine ? Sound.ENTITY_PLAYER_LEVELUP : Sound.ENTITY_VILLAGER_NO, 0.7f, 1f);
            }
        }
        if (over) {
            // Le coup final au ralenti, tout de suite (vu seulement par ce duel), puis la fin (feux d'artifice)
            FinalBlow.Fall down = fall;
            fall = null;
            Runnable next = () -> {
                Location at = finale != null ? finale.where() : null;
                finale = null;
                java.util.function.Consumer<Location> fx = afterBlow;
                afterBlow = null;
                if (state != State.ROUND_END) {
                    return; // forfait entre-temps : déjà fini
                }
                if (fx == null) {
                    duels.finish(this, team);
                    return;
                }
                // Après le ralenti : la foudre et le son de victoire, puis les feux d'artifice
                fx.accept(at);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (state == State.ROUND_END) {
                        duels.finish(this, team);
                    }
                }, 12L);
            };
            if (down != null && arena != null && plugin.getConfig().getBoolean("duels.ralenti", true)) {
                finale = new FinalBlow(plugin, this, down, fallBy, next);
                try {
                    finale.start();
                } catch (RuntimeException e) {
                    plugin.getLogger().warning("Coup final au ralenti : " + e);
                    finale.stop();
                    next.run();
                }
            } else {
                Bukkit.getScheduler().runTaskLater(plugin, next, 30L);
            }
        } else {
            // Une seconde après : tout le monde est projeté en l'air et reposé sur sa trappe (l'arène se remet à neuf
            // pendant le vol), puis la manche suivante commence
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (state == State.ROUND_END) {
                    relaunch();
                }
            }, 24L);
        }
    }

    private void relaunch() {
        landed.clear();
        relaunchAt = stateTicks;
        stopCinematics();
        if (bot != null) {
            bot.place(botSpawn());
        }
        for (int t = 0; t < 2; t++) {
            int[] lanes = arena.lanes(t, teams.get(t).size());
            int i = 0;
            for (UUID id : teams.get(t)) {
                int lane = lanes[Math.min(i++, lanes.length - 1)];
                Player p = Bukkit.getPlayer(id);
                if (p == null || !p.isOnline()) {
                    continue;
                }
                Cinematic c = new Cinematic(plugin, p, arena, t, lane, List.of());
                cinematics.add(c);
                c.relaunch(this::landed);
            }
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (state == State.ROUND_END) {
                duels.arenas.resetNow(arena);
            }
        }, 12L);
    }

    private void landed(Player p) {
        landed.add(p.getUniqueId());
        if (state == State.ROUND_END && landed.containsAll(online(participants()).stream().map(Player::getUniqueId).toList())) {
            relaunchAt = -1;
            cinematics.clear();
            startRound();
        }
    }

    /** Un joueur s'en va (déconnexion, retour au SMP) : à terre, et forfait si son équipe n'a plus personne. */
    void leave(UUID id) {
        if (finale != null) {
            finale.release(id);
        }
        if (!has(id) || state == State.ENDED) {
            return;
        }
        if (state == State.WAITING || state == State.VOTING || state == State.COUNTDOWN) {
            duels.cancel(this, "<gray>" + Text.escape(name(id)) + " est parti : duel annulé.");
            return;
        }
        alive.remove(id);
        int t = team(id);
        boolean teamGone = online(teams.get(t)).stream().noneMatch(p -> !p.getUniqueId().equals(id));
        if (teamGone) {
            score[1 - t] = winsNeeded();
            state = State.ROUND_END;
            Bukkit.getScheduler().runTaskLater(plugin, () -> duels.finish(this, 1 - t), 10L);
        } else {
            checkRound();
        }
    }

    // ───────────────────────────── Boxe et dégâts ─────────────────────────────

    void hit(UUID attacker, UUID victim, double damage) {
        dealt.merge(attacker, damage, Double::sum);
        if (kit == Kit.BOXING && fighting(attacker)) {
            int n = hits.merge(attacker, 1, Integer::sum);
            if (n >= BOXING_HITS) {
                for (UUID id : teams.get(team(victim))) {
                    alive.remove(id);
                }
                checkRound();
            }
        }
    }

    // ───────────────────────────── Chaque tick ─────────────────────────────

    void tick() {
        stateTicks++;
        switch (state) {
            case WAITING -> {
                if (System.currentTimeMillis() > deadline) {
                    duels.cancel(this, "<gray>Tout le monde n'est pas arrivé à temps : duel annulé.");
                } else if (online(participants()).size() == humans().size() && stateTicks > 20) {
                    if (theme == null) {
                        startVote();
                    } else {
                        begin();
                    }
                }
            }
            case VOTING -> {
                // Tout le monde a voté : une seconde pour changer d'avis, puis on y va
                if (stateTicks >= VOTE_TICKS || votes.keySet().containsAll(humans()) && stateTicks - lastVote >= 20) {
                    endVote();
                }
            }
            case COUNTDOWN -> {
                if (departAt >= 0) {
                    if (stateTicks - departAt >= Cinematic.DEPART) {
                        departAt = -1;
                        startCinematic();
                    }
                } else if (countdown > 0) {
                    if (stateTicks % 20 == 0) {
                        countdown--;
                        if (countdown > 0) {
                            announceCountdown();
                        }
                    }
                }
                if (countdown == 0 && departAt < 0 && state == State.COUNTDOWN) {
                    if (arena == null) {
                        // L'arène se construit encore : la barre avance dans le menu
                        if (stateTicks % 3 == 0 && loading() != shownLoading) {
                            shownLoading = loading();
                            duels.refreshMenus(participants());
                        }
                    } else {
                        // Tout est prêt : la caméra du menu recule et l'écran passe au noir, puis l'arène
                        departAt = stateTicks;
                        for (Player p : online(participants())) {
                            if (plugin.worldMenus() != null) {
                                plugin.worldMenus().depart(p, Cinematic.DEPART);
                            }
                        }
                        duels.refreshMenus(participants());
                    }
                }
            }
            case CINEMATIC -> {
                if (stateTicks > Cinematic.TOTAL + Cinematic.LOAD_WAIT + 60 && state == State.CINEMATIC) {
                    startRound(); // quelqu'un n'a pas fini son ascenseur (déconnecté...) : on y va
                }
            }
            case FREEZE -> {
                if (bot != null) {
                    bot.wait(botTarget());
                }
                if (stateTicks % 20 == 0) {
                    if (countdown > 1) {
                        countdown--;
                        freezeTick();
                    } else {
                        fight();
                    }
                }
            }
            case FIGHT -> {
                for (UUID id : List.copyOf(alive)) {
                    Player p = Bukkit.getPlayer(id);
                    if (p != null && p.getLocation().getY() < arena.fallY()) {
                        eliminate(id, null);
                    } else if (p != null && !arena.sumo) {
                        keepInside(p);
                    }
                }
                if (bot != null && fighting(bot.id)) {
                    if (dummy()) {
                        dummyTick();
                    } else {
                        botTick();
                    }
                }
                if (kit == Kit.BOXING && stateTicks % 5 == 0) {
                    for (Player p : members()) {
                        p.sendActionBar(Text.mm(boxingBar()));
                    }
                }
            }
            case ROUND_END -> {
                if (relaunchAt >= 0 && stateTicks - relaunchAt > Cinematic.RELAUNCH + 40) {
                    relaunchAt = -1; // quelqu'un n'est pas retombé (déconnecté...) : on y va
                    stopCinematics();
                    startRound();
                }
            }
            case ENDED -> {
                celebrate();
                int left = STAY - stateTicks;
                for (Player p : online(participants())) {
                    if (left > 0 && left % 20 == 0) {
                        p.sendActionBar(Text.mm("<gray>Retour au menu dans <yellow>" + left / 20 + " s"));
                    }
                    if (left > 0 && arena != null && p.getWorld().equals(arena.world) && p.getGameMode() != GameMode.SPECTATOR) {
                        if (p.getLocation().getY() < arena.fallY()) {
                            p.setFallDistance(0);
                            p.teleport(arena.center()); // tombé du ring après sa victoire
                        } else if (!arena.sumo) {
                            keepInside(p);
                        }
                    }
                }
            }
            default -> {
            }
        }
        if (arena != null && (state == State.FIGHT || state == State.ROUND_END || state == State.FREEZE) && stateTicks % 10 == 0) {
            for (Player p : online(spectators)) {
                if (!arena.inside(p.getLocation()) || p.getLocation().getY() < Arena.SURFACE - 10 || p.getLocation().getY() > Arena.SURFACE + 40) {
                    Location view = arena.center().add(0, 8, 0);
                    view.setPitch(40);
                    p.teleport(view);
                }
            }
        }
    }

    /** Jamais hors de l'arène (bord du monde perdu, élan d'une charge de vent...) : ramené juste à l'intérieur. */
    private void keepInside(LivingEntity p) {
        Location l = p.getLocation();
        if (l.getWorld() != arena.world) {
            return;
        }
        if (!arena.beyond(l, 0.2)) {
            return;
        }
        double limX = arena.halfX - 0.3;
        double limZ = arena.halfZ - 0.3;
        Location back = l.clone();
        back.setX(arena.cx + 0.5 + Math.max(-limX, Math.min(limX, l.getX() - (arena.cx + 0.5))));
        back.setZ(arena.cz + 0.5 + Math.max(-limZ, Math.min(limZ, l.getZ() - (arena.cz + 0.5))));
        back.setY(Math.max(Arena.SURFACE, l.getY()));
        p.teleport(back);
        p.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
        if (p instanceof Player player) {
            player.setWorldBorder(arena.border());
        }
    }

    private void botTick() {
        if (!bot.present() || bot.body().getLocation().getY() < arena.fallY()) {
            eliminate(bot.id, duels.lastAttacker(bot.id));
            return;
        }
        if (!arena.sumo) {
            keepInside(bot.body());
        }
        bot.tick(botTarget());
    }

    private String boxingBar() {
        StringBuilder b = new StringBuilder();
        for (int t = 0; t < 2; t++) {
            if (t == 1) {
                b.append("   <dark_gray>·</dark_gray>   ");
            }
            int n = teams.get(t).stream().mapToInt(id -> hits.getOrDefault(id, 0)).sum();
            b.append(t == 0 ? "<#9edcff>" : "<#ff5c9e>").append(Text.escape(teamNames(t))).append(" <white>").append(n);
        }
        return b + " <gray>/ " + BOXING_HITS;
    }

    // ───────────────────────────── Fin ─────────────────────────────

    void stopCinematics() {
        cinematics.forEach(Cinematic::stop);
        cinematics.clear();
        if (finale != null) {
            finale.stop();
            finale = null;
        }
    }

    /** Ce spectateur ne regarde plus : il retrouve ses yeux s'il regardait le coup final. */
    void release(UUID id) {
        if (finale != null) {
            finale.release(id);
        }
    }

    /** Pour le résumé : dégâts infligés par ce joueur. */
    double dealt(UUID id) {
        return dealt.getOrDefault(id, 0.0);
    }

    // ───────────────────────────── Statistiques du combat ─────────────────────────────

    /** Un combo s'arrête après ce temps (ticks) sans nouveau coup, ou dès qu'on est touché. */
    static final int COMBO_GAP = 30;
    /** Durée d'une séance d'entraînement au combo (secondes). */
    static final int DUMMY_SECONDS = 60;

    /** Ce que chacun a fait pendant le duel (toutes manches) : flèches tirées et touchées, critiques, combos, dégâts reçus. */
    static final class Fight {
        int shot;
        int hit;
        int crits;
        int combo;
        int best;
        long last = -1000;
        double taken;
    }

    private final Map<UUID, Fight> fights = new HashMap<>();

    Fight fight(UUID id) {
        return fights.computeIfAbsent(id, k -> new Fight());
    }

    /** Un coup qui porte : à l'arc, au corps à corps (combo), critique ou non. La victime perd son combo. */
    void landed(UUID by, UUID victim, boolean melee, boolean crit, boolean arrow) {
        if (by == null || by.equals(victim) || team(by) == team(victim)) {
            return;
        }
        Fight f = fight(by);
        long now = Bukkit.getCurrentTick();
        if (arrow) {
            f.hit++;
        }
        if (crit) {
            f.crits++;
        }
        if (melee) {
            f.combo = now - f.last <= COMBO_GAP ? f.combo + 1 : 1;
            f.last = now;
            f.best = Math.max(f.best, f.combo);
        }
        if (!dummy()) {
            fight(victim).combo = 0;
        }
        if (dummy() && isBot(victim) && bot.present()) {
            bot.body().setDescription(Text.mm("<#ffcf5c>Combo <white>" + f.combo));
            Player p = Bukkit.getPlayer(by);
            if (p != null && melee) {
                p.playSound(p, Sound.BLOCK_NOTE_BLOCK_PLING, 0.5f, (float) Math.min(2, 0.7 + f.combo * 0.08));
            }
        }
    }

    void taken(UUID id, double damage) {
        fight(id).taken += damage;
    }

    /** Le mannequin : face au joueur, ramené au centre s'il s'éloigne ; la séance s'arrête au bout du temps. */
    private void dummyTick() {
        UUID me = humans().isEmpty() ? null : humans().getFirst();
        Player p = me == null ? null : Bukkit.getPlayer(me);
        if (!bot.present() || p == null) {
            return;
        }
        org.bukkit.entity.Mannequin b = bot.body();
        Location at = b.getLocation();
        if (at.getY() < arena.fallY() || at.getWorld() != arena.world() || at.distanceSquared(arena.center()) > 18 * 18) {
            bot.place(botSpawn());
        } else if (!arena.sumo) {
            keepInside(b);
        }
        Vector look = p.getLocation().toVector().subtract(b.getLocation().toVector());
        if (look.lengthSquared() > 1.0E-4) {
            Location dir = b.getLocation().setDirection(look);
            b.setRotation(dir.getYaw(), 0);
            b.setBodyYaw(dir.getYaw());
        }
        Fight f = fight(me);
        long now = Bukkit.getCurrentTick();
        if (f.combo > 0 && now - f.last > COMBO_GAP) {
            comboOver(p, f.combo);
            f.combo = 0;
            b.setDescription(Text.mm("<gray>Frappe-moi !"));
        }
        int left = Math.max(0, DUMMY_SECONDS - stateTicks / 20);
        if (stateTicks % 5 == 0) {
            int record = duels.stats(me).comboRecord;
            p.sendActionBar(Text.mm("<#ffcf5c>Combo <white>" + f.combo + " <dark_gray>·</dark_gray> <gray>Meilleur <white>" + f.best
                    + " <dark_gray>·</dark_gray> <gray>Record <white>" + record + " <dark_gray>·</dark_gray> <gray>" + left + " s"));
        }
        if (stateTicks >= DUMMY_SECONDS * 20) {
            if (f.combo > 0) {
                comboOver(p, f.combo);
                f.combo = 0;
            }
            int side = team(me);
            score[side] = 1;
            state = State.ROUND_END;
            duels.finish(this, side);
        }
    }

    /** Un combo fini sur le mannequin : nouveau record ? */
    private void comboOver(Player p, int n) {
        Duels.Stats s = duels.stats(p.getUniqueId());
        if (n > s.comboRecord && n >= 2) {
            s.comboRecord = n;
            duels.touch();
            p.showTitle(Title.title(Text.mm(""), Text.mm("<#ffcf5c>Nouveau record : <white>" + n + " coup" + Text.s(n)),
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(1200), Duration.ofMillis(300))));
            p.playSound(p, Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.4f);
        } else if (n >= 2) {
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.8f);
        }
    }
}
