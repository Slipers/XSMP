package fr.slipers.xsmp.minigame;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.gui.CameraFlight;
import fr.slipers.xsmp.gui.Holo;
import fr.slipers.xsmp.util.BossBars;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Une partie de mini-jeu : la map se prépare pendant que les joueurs attendent dans le menu, la caméra les y emmène (voir
 * {@link Flyover}), 3, 2, 1, on joue, puis les résultats s'affichent et la caméra les ramène au lobby.
 */
abstract class MiniMatch {

    enum State { PREPARING, LOADING, COUNTDOWN, PLAYING, PAUSE, OVER }

    /** Un participant : un joueur, ou un bot. */
    static final class Seat {
        final UUID id;
        final String name;
        final String color;
        final MiniBot bot;
        /** Parti avant la fin. */
        boolean gone;
        /** La caméra l'a déposé à sa place. */
        boolean loaded;
        /** Le voyage en cours : à l'arrivée, ou vers le menu. */
        Flyover flight;
        int place;
        // Sols qui se cassent
        boolean alive;
        int points;
        int wins;
        int last;
        /** Depuis combien de ticks il est posé ailleurs que sur le sol. */
        int off;
        int jumps;
        int jumpAt;
        int dug;
        // Courses
        int next;
        int done = -1;
        /** Son record d'avant (0 : aucun), et ce que cette course a battu. */
        int before;
        boolean best;
        boolean server;
        int step;
        int backAt;
        int stuck;
        Vector prev;
        Trace.Recorder rec;
        Ghost ghost;
        int[] splits;
        BossBar bar;

        Seat(UUID id, String name, String color, MiniBot bot) {
            this.id = id;
            this.name = name;
            this.color = color;
            this.bot = bot;
        }

        String colored() {
            return "<" + color + ">" + Text.escape(name) + "</" + color + ">";
        }
    }

    /** Couleurs des joueurs, dans l'ordre d'arrivée. */
    private static final String[] COLORS = {"#6fd3ff", "#ff9ac1", "#9ff28a", "#ffd166", "#c9a7ff", "#ff9d6b", "#7ff0dc", "#f4f4f8"};
    /** Au plus ce temps pour charger la map et la survoler : ensuite, on joue. */
    private static final int LOAD_MAX = CameraFlight.LOAD_WAIT + Flyover.LONGEST + 60;
    static final int RESULTS = 60;
    /** Part du chargement affichée pendant que la map se prépare (en %). */
    static final int PREPARED = 40;

    final MiniGames games;
    final XSMPPlugin plugin;
    final int id;
    final Party party;
    final Stage stage;
    final Ground ground;
    final List<Seat> seats = new ArrayList<>();
    State state = State.PREPARING;
    /** Ticks depuis le début de cet état. */
    int age;
    int countdown;
    /** Ticks depuis que la caméra du menu s'éloigne (−1 : la map se prépare encore). */
    private int departing = -1;
    /** Ticks de jeu (depuis « GO »), et durée totale de la partie. */
    int clock;
    int played;

    MiniMatch(MiniGames games, int id, Party party, Stage stage, Ground ground) {
        this.games = games;
        this.plugin = games.plugin();
        this.id = id;
        this.party = party;
        this.stage = stage;
        this.ground = ground;
        for (Map.Entry<UUID, String> e : party.members.entrySet()) {
            seats.add(new Seat(e.getKey(), e.getValue(), COLORS[seats.size() % COLORS.length], null));
        }
    }

    // ───────────────────────────── Participants ─────────────────────────────

    Seat seat(UUID id) {
        for (Seat s : seats) {
            if (s.id.equals(id)) {
                return s;
            }
        }
        return null;
    }

    static Player player(Seat s) {
        return s.bot != null || s.gone ? null : Bukkit.getPlayer(s.id);
    }

    /** Les joueurs présents (sans les bots). */
    List<Player> players() {
        List<Player> all = new ArrayList<>();
        for (Seat s : seats) {
            Player p = player(s);
            if (p != null) {
                all.add(p);
            }
        }
        return all;
    }

    int humans() {
        int n = 0;
        for (Seat s : seats) {
            if (s.bot == null && !s.gone) {
                n++;
            }
        }
        return n;
    }

    /** Dans la map (plus dans le menu). */
    boolean inside() {
        return state != State.PREPARING;
    }

    // ───────────────────────────── Déroulé ─────────────────────────────

    void prepare() {
        ground.users++;
        ground.open(this::depart, why -> {
            players().forEach(p -> Text.send(p, "<prefix><red>" + why));
            games.abort(this);
        });
    }

    /** La map est prête : la caméra du menu recule et l'écran passe au noir, puis on y va. */
    private void depart() {
        if (state == State.PREPARING) {
            departing = 0;
            players().forEach(p -> plugin.worldMenus().depart(p, CameraFlight.DEPART));
        }
    }

    private void enterAll() {
        if (state != State.PREPARING) {
            return; // annulée entre-temps
        }
        List<Player> all = players();
        if (all.isEmpty()) {
            games.abort(this);
            return;
        }
        to(State.LOADING);
        build();
        for (Player p : all) {
            games.enter(p, this);
        }
        plugin.duels().isolate(all);
        boolean brief = games.seen(all, stage);
        List<Flyover> group = new ArrayList<>();
        for (Seat s : seats) {
            Player p = player(s);
            if (p == null) {
                seated(s); // les bots attendent déjà à leur place
                continue;
            }
            s.flight = new Flyover(this, p, spot(s), brief, others(all, p), group);
            group.add(s.flight);
            s.flight.start(PREPARED, q -> land(s));
        }
    }

    private static List<Player> others(List<Player> all, Player p) {
        return all.stream().filter(o -> o != p).toList();
    }

    /** La caméra l'a déposé (ou on ne l'attend plus) : à lui de jouer. */
    private void land(Seat s) {
        if (s.flight == null) {
            return;
        }
        halt(s);
        s.loaded = true;
        seated(s);
    }

    /** Arrête la caméra qui l'emmène : il retrouve ses yeux. */
    static void halt(Seat s) {
        Flyover f = s.flight;
        s.flight = null;
        if (f != null) {
            f.stop();
        }
    }

    /** Fini : la caméra s'élève au-dessus de la map, et l'écran passe au noir jusqu'au menu. */
    private void leave() {
        List<Player> all = players();
        for (Seat s : seats) {
            Player p = player(s);
            if (p != null) {
                s.flight = new Flyover(this, p, others(all, p));
                s.flight.leave();
            }
        }
    }

    /** L'attribut à zéro change le champ de vision ; la vitesse de marche à zéro, non : on reste figé sans effet de zoom. */
    static void freeze(Player p, boolean on) {
        p.setWalkSpeed(on ? 0f : 0.2f);
        org.bukkit.attribute.AttributeInstance jump = p.getAttribute(org.bukkit.attribute.Attribute.JUMP_STRENGTH);
        if (jump != null) {
            jump.removeModifier(MiniGames.FREEZE);
            if (on) {
                jump.addTransientModifier(new org.bukkit.attribute.AttributeModifier(MiniGames.FREEZE, -1, org.bukkit.attribute.AttributeModifier.Operation.MULTIPLY_SCALAR_1));
            }
        }
    }

    void to(State s) {
        state = s;
        age = 0;
    }

    final void tick() {
        if (state == State.PREPARING) {
            if (departing >= 0 && ++departing > CameraFlight.DEPART) {
                enterAll();
            }
            return;
        }
        age++;
        played++;
        // Déplacé par autre chose que la partie (un /tp d'admin...) : il n'y joue plus
        for (Seat s : List.copyOf(seats)) {
            Player p = player(s);
            if (p != null && state != State.LOADING && p.getWorld() != ground.world && !p.isDead()) {
                games.quit(p, false);
            }
        }
        switch (state) {
            case LOADING -> {
                waiting();
                for (Seat s : seats) {
                    if (s.flight != null && (age >= LOAD_MAX || s.flight.over())) {
                        land(s);
                    }
                }
                if (seats.stream().allMatch(s -> s.bot != null || s.gone || s.loaded)) {
                    start(3);
                }
            }
            case COUNTDOWN -> {
                if (age % 20 == 1) {
                    if (countdown == 0) {
                        clock = 0;
                        to(State.PLAYING);
                        for (Player p : players()) {
                            freeze(p, false);
                            title(p, "<" + stage.game.color + ">GO !", " ", 0, 700, 250);
                            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_PLING, 0.9f, 1.9f);
                            p.playSound(p, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 0.7f, 1.1f);
                        }
                        go();
                        return;
                    }
                    for (Player p : players()) {
                        title(p, "<white>" + countdown, subtitle(), 0, 1000, 100);
                        p.playSound(p, Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, countdown > 3 ? 0.8f : 1.2f);
                    }
                    countdown--;
                }
                waiting();
            }
            case PLAYING -> {
                clock++;
                play();
            }
            case PAUSE -> pause();
            case OVER -> {
                if (age < RESULTS) {
                    after();
                } else if (age == RESULTS) {
                    leave();
                } else if (age >= RESULTS + CameraFlight.LEAVE) {
                    games.finish(this);
                }
            }
            default -> {
            }
        }
        if (age % 5 == 0) {
            bars();
        }
    }

    /** 3, 2, 1 : tout le monde est figé à sa place. */
    void start(int seconds) {
        countdown = seconds;
        to(State.COUNTDOWN);
        for (Seat s : seats) {
            Player p = player(s);
            if (p != null) {
                freeze(p, true);
            }
        }
    }

    static void title(Player p, String big, String small, int in, int stay, int out) {
        p.showTitle(Title.title(Text.mm(Holo.title(big)), Text.mm(Holo.tech(small)), Title.Times.times(Duration.ofMillis(in), Duration.ofMillis(stay), Duration.ofMillis(out))));
    }

    Location at(Plan.Spot s) {
        return new Location(ground.world, ground.ox + s.x(), s.y(), ground.oz + s.z(), s.yaw(), s.pitch());
    }

    /** Éliminé ou arrivé : il regarde la suite d'en haut. */
    void watch(Player p, Location from) {
        p.setGliding(false);
        p.getInventory().clear();
        p.setAllowFlight(true);
        p.setGameMode(GameMode.SPECTATOR);
        p.setFlySpeed(0.1f);
        if (from != null) {
            p.teleport(from);
        }
        games.quitItem(p);
    }

    void chat(String mm) {
        players().forEach(p -> Text.send(p, mm));
    }

    void show(Seat s, BossBar bar) {
        Player p = player(s);
        if (p != null) {
            BossBars.show(p, bar);
        }
    }

    void end() {
        if (state != State.OVER) {
            seats.forEach(this::land); // fini pendant l'arrivée : l'autre est parti
            to(State.OVER);
        }
    }

    // ───────────────────────────── À chaque jeu ─────────────────────────────

    /** La map est prête : pose ce qui sert à jouer. */
    abstract void build();

    /** Sa place de départ, en ce moment. */
    abstract Plan.Spot spot(Seat s);

    /** Met ce participant à sa place de départ. */
    abstract void seated(Seat s);

    abstract String subtitle();

    abstract void go();

    abstract void play();

    /** Pendant le compte à rebours. */
    void waiting() {
    }

    void pause() {
    }

    /** Pendant les résultats. */
    void after() {
    }

    abstract void bars();

    /** Un joueur s'en va : la partie s'adapte (ou se termine). */
    abstract void left(Seat s);

    /** Clic droit avec l'objet de cette case. */
    void use(Seat s, Player p, int slot) {
    }

    /** Le classement, et le reste du résultat pour ce joueur. */
    abstract Outcome outcome(Seat s, int coins, String origin);

    /** Range ce qui a été posé (la map elle-même reste). */
    abstract void clear();
}
