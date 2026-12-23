package fr.slipers.xsmp.minigame;

import com.google.gson.JsonObject;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.cosmetic.Cosmetics;
import fr.slipers.xsmp.duel.BotLevel;
import fr.slipers.xsmp.gui.Holo;
import fr.slipers.xsmp.net.Network;
import fr.slipers.xsmp.util.Text;
import fr.slipers.xsmp.util.VoidWorlds;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Snowball;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.FluidLevelChangeEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Les mini-jeux du lobby : les salles d'attente, les invitations (jusqu'au SMP), les parties en cours et leur monde. Au
 * SMP, il ne reste que la commande : elle emmène au lobby.
 */
public final class MiniGames implements Listener {

    static final NamespacedKey FREEZE = new NamespacedKey("xsmp", "mini_fige");
    public static final int MAX = 8;
    /** Une partie à plusieurs rapporte des XCoins si elle a duré au moins ça (ticks). */
    private static final int WORTH = 25 * 20;
    private static final int GROUP = 1_000_000;
    private static final long INVITE = 120_000L;
    private static final long ARRIVAL = 60_000L;
    /** Une map qui ne sert plus reste prête un moment, pour la revanche. */
    private static final long KEEP = 60_000L;
    /** Retour automatique au serveur d'où l'on vient, après une partie. */
    private static final int RETURN_SECONDS = 20;
    private static final int QUIT_SLOT = 8;

    /** Invité au SMP : il arrive au lobby. */
    private record Arrival(String owner, String origin, long until) {
    }

    private final XSMPPlugin plugin;
    private final boolean lobby;
    private final Scores scores;
    private World world;
    private int series = 2;
    private BukkitTask task;
    private int ticks;
    private int ids;
    private final List<Party> parties = new ArrayList<>();
    private final Map<UUID, Party> byPlayer = new HashMap<>();
    private final List<MiniMatch> matches = new ArrayList<>();
    private final Map<UUID, MiniMatch> playing = new HashMap<>();
    private final Map<UUID, Outcome> outcomes = new HashMap<>();
    private final List<Ground> grounds = new ArrayList<>();
    /** Invitations reçues : numéro de la salle et fin de validité. */
    private final Map<UUID, Map<Integer, Long>> invites = new HashMap<>();
    private final Map<UUID, Arrival> arrivals = new HashMap<>();
    private final Map<UUID, String> origins = new HashMap<>();
    private final Set<UUID> staying = new HashSet<>();
    private final Map<UUID, Long> quitting = new HashMap<>();
    /** Les maps que chacun a déjà survolées depuis sa connexion. */
    private final Map<UUID, Set<Stage>> seen = new HashMap<>();

    public MiniGames(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.lobby = plugin.isLobby();
        this.scores = new Scores(plugin);
    }

    XSMPPlugin plugin() {
        return plugin;
    }

    public Scores scores() {
        return scores;
    }

    // ───────────────────────────── Démarrage ─────────────────────────────

    public void start() {
        if (!lobby) {
            return;
        }
        scores.load();
        openWorld();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        if (plugin.network() != null) {
            plugin.network().on("mini-join", (carrier, b) -> arrivals.put(UUID.fromString(b.get("id").getAsString()),
                    new Arrival(b.has("owner") ? b.get("owner").getAsString() : null, b.has("from") ? b.get("from").getAsString() : null, System.currentTimeMillis() + ARRIVAL)));
        }
    }

    /**
     * Le monde se garde d'un démarrage à l'autre (les maps n'ont pas à être redessinées), sauf si leur dessin a changé
     * depuis : une note dit de quel dessin date chaque série.
     */
    private void openWorld() {
        Properties p = note();
        series = VoidWorlds.freeSeries(List.of(MiniWorld.BASE));
        for (int n = 1; n <= Math.max(9, series); n++) {
            boolean good = n == series && String.valueOf(MiniWorld.DESIGN).equals(p.getProperty(String.valueOf(n)));
            if (!good) {
                VoidWorlds.erase(VoidWorlds.name(MiniWorld.BASE, n));
                p.remove(String.valueOf(n));
                if (n == series) {
                    p.keySet().removeIf(k -> k.toString().startsWith("map."));
                }
            }
        }
        p.setProperty(String.valueOf(series), String.valueOf(MiniWorld.DESIGN));
        note(p);
        for (Stage s : Stage.values()) {
            if (p.getProperty("map." + s.key) == null) {
                blank.add(s);
            }
        }
        VoidWorlds.retire(plugin, List.of(MiniWorld.BASE), series, VoidWorlds::erase);
        // Créer un monde fige le serveur un instant : autant que ce soit juste après le démarrage
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            try {
                world = MiniWorld.open(VoidWorlds.name(MiniWorld.BASE, series));
                world.setViewDistance(12);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Mini-jeux : " + e);
            }
        }, 60L);
    }

    private File noteFile() {
        return new File(plugin.getDataFolder(), "minijeux" + File.separator + "monde.properties");
    }

    /** Ce que l'on sait du monde : de quel dessin il date, et quelles maps y sont déjà. */
    private Properties note() {
        Properties p = new Properties();
        if (noteFile().isFile()) {
            try (var in = java.nio.file.Files.newBufferedReader(noteFile().toPath())) {
                p.load(in);
            } catch (IOException | IllegalArgumentException ignored) {
                p.clear(); // illisible : on refait le monde
            }
        }
        return p;
    }

    private void note(Properties p) {
        try (var out = java.nio.file.Files.newBufferedWriter(noteFile().toPath())) {
            p.store(out, null);
        } catch (IOException e) {
            plugin.getLogger().warning("Mini-jeux : " + e.getMessage());
        }
    }

    // ───────────────────────────── Maps dessinées d'avance ─────────────────────────────

    /** Tronçons demandés à la fois, et ticks entre deux lots : personne ne doit le sentir. */
    private static final int BATCH = 4;
    private static final int REST = 8;
    /** Les maps que personne n'a encore vues : leurs premiers joueurs n'auront pas à attendre leur dessin. */
    private final java.util.ArrayDeque<Stage> blank = new java.util.ArrayDeque<>();
    private int[] sketching;
    private int sketched;
    private boolean pending;

    private void sketchAhead() {
        if (pending || blank.isEmpty() || world == null || ticks < 600 || ticks % REST != 0 || !matches.isEmpty() || Bukkit.getAverageTickTime() > 30) {
            return;
        }
        Stage s = blank.peek();
        if (sketching == null) {
            pending = true;
            java.util.concurrent.CompletableFuture.supplyAsync(() -> MiniWorld.sketch(s).canvas().columns()).whenComplete((cols, e) -> calm(() -> {
                sketching = e == null ? cols : new int[0];
                sketched = 0;
            }));
            return;
        }
        if (sketched >= sketching.length / 2) {
            blank.poll();
            sketching = null;
            Properties p = note();
            p.setProperty("map." + s.key, "1");
            note(p);
            return;
        }
        pending = true;
        List<java.util.concurrent.CompletableFuture<?>> all = new ArrayList<>();
        for (int i = 0; i < BATCH && sketched < sketching.length / 2; i++, sketched++) {
            all.add(world.getChunkAtAsync(sketching[sketched * 2] + (s.ox() >> 4), sketching[sketched * 2 + 1]));
        }
        java.util.concurrent.CompletableFuture.allOf(all.toArray(new java.util.concurrent.CompletableFuture[0])).whenComplete((v, e) -> calm(() -> {
        }));
    }

    private void calm(Runnable then) {
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                pending = false;
                then.run();
            });
        }
    }

    public void shutdown() {
        if (!lobby) {
            return;
        }
        if (task != null) {
            task.cancel();
        }
        for (MiniMatch m : List.copyOf(matches)) {
            m.seats.forEach(MiniMatch::halt);
            for (Player p : m.players()) {
                MiniMatch.freeze(p, false);
            }
            if (m.inside()) {
                m.clear();
            }
        }
        matches.clear();
        playing.clear();
        grounds.forEach(Ground::close);
        grounds.clear();
        scores.save();
    }

    static boolean is(World w) {
        return w != null && w.getName().startsWith(MiniWorld.BASE);
    }

    // ───────────────────────────── État ─────────────────────────────

    /** Ouvert ici (au lobby). */
    public boolean here() {
        return lobby && plugin.getConfig().getBoolean("minijeux.enabled", true);
    }

    /** Dans une map de mini-jeu : le menu du lobby reste fermé. */
    public boolean playing(UUID id) {
        MiniMatch m = playing.get(id);
        return m != null && m.inside();
    }

    /** Joueurs en partie, à plusieurs ({@code training} : à l'entraînement). */
    public int count(boolean training) {
        return (int) playing.values().stream().filter(m -> m.party.training == training).count();
    }

    public Party of(UUID id) {
        return byPlayer.get(id);
    }

    public Outcome outcome(UUID id) {
        return outcomes.get(id);
    }

    /** Les salles où il peut entrer : publiques, ou invité. */
    public List<Party> open(UUID id) {
        long now = System.currentTimeMillis();
        Map<Integer, Long> mine = invites.getOrDefault(id, Map.of());
        return parties.stream().filter(p -> !p.training && !p.started() && p.members.size() < MAX && !p.members.containsKey(id) && (p.open || mine.getOrDefault(p.id, 0L) > now)).toList();
    }

    public boolean invited(UUID id, Party p) {
        return invites.getOrDefault(id, Map.of()).getOrDefault(p.id, 0L) > System.currentTimeMillis();
    }

    /** Secondes avant le retour au serveur d'où il vient (−1 : il reste). */
    public long returnIn(UUID id) {
        Outcome o = outcomes.get(id);
        if (o == null || o.origin() == null || staying.contains(id)) {
            return -1;
        }
        return Math.max(0, RETURN_SECONDS - (System.currentTimeMillis() - o.at()) / 1000);
    }

    private String refuse(Player p) {
        if (!here()) {
            return "Les mini-jeux sont fermés.";
        }
        if (world == null) {
            return "Les mini-jeux se préparent, réessaie dans quelques secondes.";
        }
        if (playing.containsKey(p.getUniqueId())) {
            return "Tu joues déjà.";
        }
        var d = plugin.duels();
        if (d != null && (d.busy(p) || d.match(p.getUniqueId()) != null)) {
            return "Termine d'abord ton duel.";
        }
        return null;
    }

    // ───────────────────────────── Salles d'attente ─────────────────────────────

    /** Ouvre une salle ({@code stage} null : map au hasard). Renvoie la raison si c'est impossible. */
    public String create(Player p, Game game, Stage stage, int rounds, boolean open) {
        String no = refuse(p);
        if (no != null) {
            return no;
        }
        leave(p);
        Party party = new Party(++ids, p.getUniqueId(), p.getName(), game, stage, game.floor ? rounds : 1, open, false, null);
        parties.add(party);
        byPlayer.put(p.getUniqueId(), party);
        plugin.duels().leaveQueue(p);
        outcomes.remove(p.getUniqueId());
        refresh(party);
        return null;
    }

    /** Change la map, les manches ou l'accès de sa salle. */
    public String change(Player p, Stage stage, int rounds, boolean open) {
        Party party = byPlayer.get(p.getUniqueId());
        if (party == null || party.started() || !party.owner.equals(p.getUniqueId())) {
            return "Seul le chef de la salle peut faire ça.";
        }
        party.stage = stage;
        party.rounds = party.game.floor ? rounds : 1;
        party.open = open;
        refresh(party);
        return null;
    }

    public String invite(Player p, UUID guest) {
        Party party = byPlayer.get(p.getUniqueId());
        if (party == null || party.training) {
            return "Ouvre d'abord une salle.";
        }
        if (party.members.containsKey(guest)) {
            return "Déjà dans ta salle.";
        }
        if (party.members.size() >= MAX) {
            return "La salle est pleine.";
        }
        invites.computeIfAbsent(guest, k -> new HashMap<>()).put(party.id, System.currentTimeMillis() + INVITE);
        String mm = "<prefix><white>" + Text.escape(p.getName()) + "</white> <gray>t'invite :</gray> " + party.game.colored()
                + " <click:run_command:'/minijeux rejoindre " + p.getName() + "'><hover:show_text:'<green>Y aller'><green><bold>[Rejoindre]</bold></green></hover></click>";
        Player g = Bukkit.getPlayer(guest);
        if (g != null) {
            Text.send(g, mm);
            g.playSound(g, Sound.BLOCK_NOTE_BLOCK_BELL, 0.8f, 1.3f);
            plugin.duels().touchMenu(g);
        } else if (plugin.network() != null) {
            plugin.network().notice(guest, mm);
        }
        return null;
    }

    /** Entre dans la salle de ce joueur. */
    public String join(Player p, String owner) {
        Party party = parties.stream().filter(x -> !x.training && (x.ownerName().equalsIgnoreCase(owner) || x.members.containsValue(owner))).findFirst().orElse(null);
        return party == null ? "Cette salle n'existe plus." : join(p, party);
    }

    public String join(Player p, Party party) {
        String no = refuse(p);
        if (no != null) {
            return no;
        }
        if (party == null || !parties.contains(party) || party.training) {
            return "Cette salle n'existe plus.";
        }
        if (party.members.containsKey(p.getUniqueId())) {
            return null;
        }
        if (!party.open && !invited(p.getUniqueId(), party)) {
            return "Il faut une invitation pour cette salle.";
        }
        if (party.started()) {
            return "La partie a déjà commencé.";
        }
        if (party.members.size() >= MAX) {
            return "La salle est pleine.";
        }
        leave(p);
        invites.getOrDefault(p.getUniqueId(), new HashMap<>()).remove(party.id);
        party.members.put(p.getUniqueId(), p.getName());
        byPlayer.put(p.getUniqueId(), party);
        plugin.duels().leaveQueue(p);
        outcomes.remove(p.getUniqueId());
        for (Player o : online(party)) {
            if (o != p) {
                Text.send(o, "<prefix><white>" + Text.escape(p.getName()) + "</white> <gray>rejoint la salle.");
                o.playSound(o, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.7f, 1.4f);
            }
        }
        plugin.worldMenus().showDuels(p);
        refresh(party);
        return null;
    }

    private static List<Player> online(Party party) {
        List<Player> all = new ArrayList<>();
        for (UUID id : party.members.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                all.add(p);
            }
        }
        return all;
    }

    /** Quitte sa salle (et la partie qu'elle prépare). */
    public void leave(Player p) {
        MiniMatch m = playing.get(p.getUniqueId());
        if (m != null) {
            quit(p, m.inside());
            return;
        }
        drop(p.getUniqueId());
    }

    private void drop(UUID id) {
        Party party = byPlayer.remove(id);
        if (party == null) {
            return;
        }
        String name = party.name(id);
        party.members.remove(id);
        if (party.members.isEmpty()) {
            parties.remove(party);
        } else {
            if (party.owner.equals(id)) {
                party.owner = party.members.keySet().iterator().next();
            }
            online(party).forEach(o -> Text.send(o, "<prefix><white>" + Text.escape(name) + "</white> <gray>quitte la salle."));
            refresh(party);
        }
        Player p = Bukkit.getPlayer(id);
        if (p != null) {
            plugin.duels().touchMenu(p);
        }
    }

    private void refresh(Party party) {
        online(party).forEach(p -> plugin.duels().touchMenu(p));
        if (party.open) {
            // Ceux qui regardent la liste des salles
            Bukkit.getOnlinePlayers().stream().filter(p -> !byPlayer.containsKey(p.getUniqueId())).forEach(p -> plugin.duels().touchMenu(p));
        }
    }

    // ───────────────────────────── Lancer ─────────────────────────────

    /** Le chef lance la partie (deux joueurs au moins). */
    public String launch(Player p) {
        Party party = byPlayer.get(p.getUniqueId());
        if (party == null || party.training || !party.owner.equals(p.getUniqueId())) {
            return "Seul le chef de la salle peut lancer.";
        }
        if (party.started()) {
            return "La partie se prépare déjà.";
        }
        for (UUID id : List.copyOf(party.members.keySet())) {
            Player o = Bukkit.getPlayer(id);
            if (o == null || plugin.duels().busy(o) || plugin.duels().match(id) != null) {
                drop(id);
            }
        }
        if (party.members.size() < 2) {
            return "Il faut être au moins deux.";
        }
        begin(party);
        return null;
    }

    /** L'entraînement : seul contre des bots, un fantôme, ou rien que le chrono ({@code rival} null). */
    public String train(Player p, Stage stage, Rival rival, int rounds) {
        String no = refuse(p);
        if (no != null) {
            return no;
        }
        leave(p);
        Party party = new Party(++ids, p.getUniqueId(), p.getName(), stage.game, stage, stage.game.floor ? rounds : 1, false, true, stage.game.floor && rival == null ? Rival.of(BotLevel.EASY) : rival);
        parties.add(party);
        byPlayer.put(p.getUniqueId(), party);
        plugin.duels().leaveQueue(p);
        begin(party);
        return null;
    }

    /** Une autre partie, pareille. */
    public String again(Player p) {
        Outcome o = outcomes.remove(p.getUniqueId());
        if (o == null) {
            return "Pas de partie récente.";
        }
        if (o.training()) {
            return train(p, o.stage(), o.rival(), o.rounds());
        }
        Party party = byPlayer.get(p.getUniqueId());
        if (party == null) {
            return "Ta salle est fermée.";
        }
        plugin.duels().touchMenu(p);
        return null;
    }

    private void begin(Party party) {
        Stage s = party.stage;
        if (s == null) {
            // Au hasard, mais pas deux fois de suite la même
            List<Stage> all = party.game.stages().stream().filter(x -> x != party.last).toList();
            s = all.get(ThreadLocalRandom.current().nextInt(all.size()));
        }
        party.last = s;
        Ground g = ground(s);
        int id = ++ids;
        MiniMatch m = s.game.floor ? new FloorMatch(this, id, party, s, g) : new RaceMatch(this, id, party, s, g);
        party.match = m;
        matches.add(m);
        for (UUID u : party.members.keySet()) {
            playing.put(u, m);
            outcomes.remove(u);
            staying.remove(u);
        }
        refresh(party);
        m.prepare();
    }

    /** Un exemplaire libre de cette map : partagé pour les courses, à soi pour les sols qui se cassent. */
    private Ground ground(Stage s) {
        for (Ground g : grounds) {
            if (g.stage == s && (!s.game.floor || g.users == 0)) {
                return g;
            }
        }
        int copy = 0;
        while (taken(s, copy)) {
            copy++;
        }
        Ground g = new Ground(plugin, world, s, copy);
        grounds.add(g);
        return g;
    }

    private boolean taken(Stage s, int copy) {
        return grounds.stream().anyMatch(g -> g.stage == s && g.copy == copy);
    }

    // ───────────────────────────── Entrer, sortir ─────────────────────────────

    /** Vrai si tous ont déjà survolé cette map : cette fois, la caméra va droit au but. */
    boolean seen(List<Player> all, Stage s) {
        boolean known = all.stream().allMatch(p -> seen.getOrDefault(p.getUniqueId(), Set.of()).contains(s));
        all.forEach(p -> seen.computeIfAbsent(p.getUniqueId(), k -> EnumSet.noneOf(Stage.class)).add(s));
        return known;
    }

    /** Sorti du menu, à part des autres, à l'heure de la map. */
    void enter(Player p, MiniMatch m) {
        plugin.duels().enterGroup(p, GROUP + m.id);
        p.setPlayerTime(m.stage.time, false);
        p.setPlayerWeather(org.bukkit.WeatherType.CLEAR);
        ready(p);
    }

    /** Comme neuf, avant chaque manche. */
    void ready(Player p) {
        p.leaveVehicle();
        p.setGliding(false);
        if (p.getGameMode() != GameMode.ADVENTURE) {
            p.setGameMode(GameMode.ADVENTURE);
        }
        p.setFlying(false);
        p.setAllowFlight(false);
        p.setFlySpeed(0.1f);
        p.getActivePotionEffects().forEach(e -> p.removePotionEffect(e.getType()));
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        p.setHealth(max == null ? 20 : max.getValue());
        p.setFoodLevel(20);
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.setVelocity(new org.bukkit.util.Vector());
    }

    void quitItem(Player p) {
        ItemStack it = new ItemStack(Material.RED_DYE);
        it.editMeta(m -> m.displayName(Text.mm("<!italic><#ff8a96>Quitter <gray>(deux clics)")));
        p.getInventory().setItem(QUIT_SLOT, it);
    }

    /** Ce joueur abandonne la partie ; {@code home} : retour au menu du lobby. */
    public void quit(Player p, boolean home) {
        UUID id = p.getUniqueId();
        MiniMatch m = playing.remove(id);
        if (m == null) {
            return;
        }
        MiniMatch.Seat s = m.seat(id);
        boolean inside = m.inside();
        if (s != null) {
            MiniMatch.halt(s);
            s.gone = true;
        }
        MiniMatch.freeze(p, false);
        if (s != null) {
            m.left(s);
        }
        drop(id);
        if (!inside) {
            plugin.worldMenus().stay(p);
            // Pendant la préparation : à deux, il n'y a plus de partie
            m.seats.remove(s);
            if (m.seats.stream().filter(x -> x.bot == null).count() < (m.party.training ? 1 : 2)) {
                abort(m);
            }
        }
        if (inside && home) {
            plugin.duels().leaveGroup(p, false);
        }
        plugin.duels().touchMenu(p);
    }

    /** La partie s'arrête sans résultat. */
    void abort(MiniMatch m) {
        if (!matches.remove(m)) {
            return;
        }
        boolean inside = m.inside();
        List<Player> all = m.players();
        m.state = MiniMatch.State.OVER;
        m.seats.forEach(MiniMatch::halt);
        close(m);
        for (Player p : all) {
            playing.remove(p.getUniqueId(), m);
            if (inside) {
                MiniMatch.freeze(p, false);
                plugin.duels().leaveGroup(p, false);
            } else {
                plugin.worldMenus().stay(p);
                Text.send(p, "<prefix><gray>Partie annulée.");
            }
        }
        if (m.party.training) {
            all.forEach(p -> drop(p.getUniqueId()));
        }
        refresh(m.party);
    }

    private void close(MiniMatch m) {
        if (m.ground.ready()) {
            m.clear();
        }
        m.ground.users--;
        m.ground.idleSince = System.currentTimeMillis();
        m.party.match = null;
    }

    /** Résultats affichés : tout le monde revient au lobby, où la salle attend pour une autre partie. */
    void finish(MiniMatch m) {
        if (!matches.remove(m)) {
            return;
        }
        List<MiniMatch.Seat> seats = List.copyOf(m.seats);
        int real = (int) seats.stream().filter(s -> s.bot == null).count();
        for (MiniMatch.Seat s : seats) {
            if (s.bot != null || s.gone) {
                continue;
            }
            boolean won = s.place == 1;
            int coins = 0;
            if (!m.party.training) {
                scores.count(s.id, s.name, m.stage.game, won);
                if (real >= 2 && m.played >= WORTH && plugin.cosmetics() != null) {
                    coins = won ? Cosmetics.DUEL_WIN : Cosmetics.DUEL_LOSS;
                    plugin.cosmetics().gain(s.id, s.name, coins, won ? "mini-jeu gagné" : "mini-jeu joué");
                }
            }
            Outcome o = m.outcome(s, coins, origins.get(s.id));
            if (m.party.training && m.stage.game.floor && o.won() && m.party.rival != null) {
                scores.beat(s.id, s.name, m.stage.game, m.party.rival.level());
            }
            outcomes.put(s.id, o);
        }
        List<Player> all = m.players();
        m.seats.forEach(MiniMatch::halt);
        close(m);
        for (Player p : all) {
            playing.remove(p.getUniqueId(), m);
            MiniMatch.freeze(p, false);
            plugin.duels().leaveGroup(p, true);
        }
        if (m.party.training) {
            all.forEach(p -> drop(p.getUniqueId()));
        }
        refresh(m.party);
        scores.save();
    }

    public void dismiss(Player p) {
        outcomes.remove(p.getUniqueId());
        plugin.duels().touchMenu(p);
    }

    /** Il reste au lobby au lieu de repartir. */
    public void stay(Player p) {
        staying.add(p.getUniqueId());
        plugin.duels().touchMenu(p);
    }

    public void returnNow(Player p) {
        String to = origins.remove(p.getUniqueId());
        outcomes.remove(p.getUniqueId());
        drop(p.getUniqueId());
        if (to != null && plugin.network() != null) {
            plugin.network().connect(p, to);
        }
    }

    // ───────────────────────────── Du SMP au lobby ─────────────────────────────

    /** Au SMP : part pour le lobby, dans la salle de ce joueur ({@code owner} null : la page des mini-jeux). */
    public String travel(Player p, String owner) {
        Network net = plugin.network();
        if (net == null || !net.hasLobby()) {
            return "Le lobby est injoignable pour l'instant.";
        }
        JsonObject b = new JsonObject();
        b.addProperty("id", p.getUniqueId().toString());
        if (owner != null) {
            b.addProperty("owner", owner);
        }
        b.addProperty("from", net.self());
        net.toServer("@lobby", "mini-join", b, true);
        net.connect(p, "@lobby");
        return null;
    }

    private void arrived() {
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, Arrival> e : List.copyOf(arrivals.entrySet())) {
            Player p = Bukkit.getPlayer(e.getKey());
            Arrival a = e.getValue();
            if (now > a.until()) {
                arrivals.remove(e.getKey());
            } else if (p != null && p.getTicksLived() >= 40) {
                arrivals.remove(e.getKey());
                if (a.origin() != null) {
                    origins.put(e.getKey(), a.origin());
                }
                if (a.owner() == null) {
                    plugin.worldMenus().openMiniGames(p); // il a tapé /minijeux au SMP
                    continue;
                }
                String no = join(p, a.owner());
                if (no != null) {
                    Text.send(p, "<prefix><gray>" + no);
                }
            }
        }
    }

    // ───────────────────────────── Chaque tick ─────────────────────────────

    private void tick() {
        ticks++;
        for (MiniMatch m : List.copyOf(matches)) {
            try {
                m.tick();
            } catch (RuntimeException e) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "Mini-jeu n°" + m.id, e);
                abort(m);
            }
        }
        grounds.forEach(Ground::tick);
        sketchAhead();
        if (ticks % 10 == 0) {
            for (MiniMatch m : matches) {
                if (!m.inside()) {
                    m.players().forEach(p -> plugin.duels().touchMenu(p));
                }
            }
        }
        if (ticks % 20 != 0) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!arrivals.isEmpty()) {
            arrived();
        }
        grounds.removeIf(g -> {
            if (g.users > 0 || now - g.idleSince < KEEP) {
                return false;
            }
            g.close();
            return true;
        });
        invites.values().removeIf(m -> {
            m.values().removeIf(t -> t < now);
            return m.isEmpty();
        });
        for (UUID id : List.copyOf(outcomes.keySet())) {
            Player p = Bukkit.getPlayer(id);
            long left = returnIn(id);
            if (p == null) {
                outcomes.remove(id);
            } else if (left == 0 && !playing.containsKey(id)) {
                returnNow(p);
            } else if (left > 0) {
                plugin.duels().touchMenu(p);
            }
        }
        if (ticks % 1200 == 0) {
            scores.save();
        }
    }

    // ───────────────────────────── Joueurs ─────────────────────────────

    /** Un arrêt brutal pendant le compte à rebours l'aurait laissé figé. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        if (lobby) {
            MiniMatch.freeze(event.getPlayer(), false);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onQuit(PlayerQuitEvent event) {
        if (!lobby) {
            return;
        }
        Player p = event.getPlayer();
        UUID id = p.getUniqueId();
        boolean in = playing(id);
        if (playing.containsKey(id)) {
            quit(p, false);
        }
        if (in) {
            p.getInventory().clear();
            plugin.duels().forgetGroup(p);
        }
        drop(id);
        outcomes.remove(id);
        origins.remove(id);
        staying.remove(id);
        quitting.remove(id);
        arrivals.remove(id);
        seen.remove(id);
    }

    /** /lobby, /quitter, /menu : quitte la partie. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (!lobby || !playing(event.getPlayer().getUniqueId())) {
            return;
        }
        String label = event.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        if (label.equals("lobby") || label.equals("hub") || label.equals("quitter") || label.equals("menu")) {
            event.setCancelled(true);
            quit(event.getPlayer(), true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        Player p = event.getPlayer();
        MiniMatch m = is(p.getWorld()) ? playing.get(p.getUniqueId()) : null;
        if (m == null) {
            return;
        }
        if (event.getAction() == Action.PHYSICAL) {
            event.setCancelled(true);
            return;
        }
        int slot = p.getInventory().getHeldItemSlot();
        boolean right = event.getAction().isRightClick();
        if (right && event.getClickedBlock() != null) {
            event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
        }
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        if (slot == QUIT_SLOT) {
            event.setCancelled(true);
            long now = System.currentTimeMillis();
            Long before = quitting.put(p.getUniqueId(), now);
            if (before != null && now - before < 3000 && now - before > 150) {
                quitting.remove(p.getUniqueId());
                quit(p, true);
            } else if (before == null || now - before >= 3000) {
                p.sendActionBar(Text.mm(Holo.tech("<#ff8a96>Clique encore pour quitter")));
            }
            return;
        }
        MiniMatch.Seat s = m.seat(p.getUniqueId());
        if (right && s != null) {
            m.use(s, p, slot);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFlight(PlayerToggleFlightEvent event) {
        Player p = event.getPlayer();
        if (event.isFlying() && p.getGameMode() == GameMode.ADVENTURE && playing.get(p.getUniqueId()) instanceof FloorMatch m && m.inside() && m.seat(p.getUniqueId()).flight == null) {
            event.setCancelled(true);
            p.setFlying(false);
            m.hop(m.seat(p.getUniqueId()), p);
        }
    }

    /** En course, les ailes ne se replient pas en l'air (la touche Saut les fermerait). */
    @EventHandler(ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent event) {
        if (!event.isGliding() && event.getEntity() instanceof Player p && is(p.getWorld()) && !p.isOnGround() && !p.isInWater()
                && playing.get(p.getUniqueId()) instanceof RaceMatch m && m.state == MiniMatch.State.PLAYING && m.stage.game == Game.ELYTRA) {
            MiniMatch.Seat s = m.seat(p.getUniqueId());
            if (s != null && s.done < 0) {
                event.setCancelled(true);
            }
        }
    }

    /** Un spectateur ne quitte pas la map (menu des spectateurs, molette). */
    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.SPECTATE && is(event.getFrom().getWorld()) && !event.getFrom().getWorld().equals(event.getTo().getWorld())) {
            event.setCancelled(true);
        }
    }

    // ───────────────────────────── Le monde ne bouge pas ─────────────────────────────

    @EventHandler(priority = EventPriority.LOW)
    public void onDamage(EntityDamageEvent event) {
        if (is(event.getEntity().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onBreak(BlockBreakEvent event) {
        if (!is(event.getBlock().getWorld())) {
            return;
        }
        event.setCancelled(true);
        if (playing.get(event.getPlayer().getUniqueId()) instanceof FloorMatch m) {
            m.broke(event.getPlayer(), event.getBlock());
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onHit(ProjectileHitEvent event) {
        Projectile ball = event.getEntity();
        if (!is(ball.getWorld()) || ball instanceof Firework) {
            return;
        }
        if (ball instanceof Snowball) {
            Entity by = ball.getShooter() instanceof Entity e ? e : null;
            for (MiniMatch m : matches) {
                if (m instanceof FloorMatch f && by != null && f.seats.stream().anyMatch(s -> s.bot != null ? s.bot.body() == by : s.id.equals(by.getUniqueId()))) {
                    f.snowball(ball, event.getHitBlock(), event.getHitEntity());
                }
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        cancel(event.getBlock().getWorld(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        cancel(event.getBlock().getWorld(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onLevel(FluidLevelChangeEvent event) {
        cancel(event.getBlock().getWorld(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPhysics(BlockPhysicsEvent event) {
        cancel(event.getBlock().getWorld(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onChange(EntityChangeBlockEvent event) {
        cancel(event.getBlock().getWorld(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFade(BlockFadeEvent event) {
        cancel(event.getBlock().getWorld(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onForm(BlockFormEvent event) {
        cancel(event.getBlock().getWorld(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent event) {
        cancel(event.getBlock().getWorld(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDecay(LeavesDecayEvent event) {
        cancel(event.getBlock().getWorld(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        cancel(event.getPlayer().getWorld(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        cancel(event.getPlayer().getWorld(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        cancel(event.getWhoClicked().getWorld(), event);
    }

    private static void cancel(World w, org.bukkit.event.Cancellable event) {
        if (is(w)) {
            event.setCancelled(true);
        }
    }

    /** Pour les tests. */
    Map<UUID, MiniMatch> matches() {
        return new LinkedHashMap<>(playing);
    }
}
