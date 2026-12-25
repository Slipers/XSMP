package fr.slipers.xsmp.dungeon;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.boss.Creature;
import fr.slipers.xsmp.boss.Creatures;
import fr.slipers.xsmp.cosmetic.Cosmetics;
import fr.slipers.xsmp.gui.CameraFlight;
import fr.slipers.xsmp.util.Text;
import fr.slipers.xsmp.util.VoidGenerator;
import fr.slipers.xsmp.util.VoidWorlds;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Biome;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Les donjons du SMP, dans leur propre monde vide (refait à neuf à chaque démarrage) : créer, inviter, entrer, sortir.
 * Chaque donjon a sa place à lui, loin des autres. Ce qu'un joueur avait avant d'entrer (et d'où il venait) est sur le
 * disque tant qu'il est dedans : un plantage, une déconnexion ou une mise à jour ne lui coûtent rien.
 */
public final class Dungeons implements Listener {

    public static final String WORLD = "xsmp_donjons";
    static final String TAG = "xsmp_donjon";
    static final int SPACING = 512;
    /** Au-delà de ce nombre de victoires dans la journée, le butin est réduit. */
    static final int FULL_WINS = 3;
    private static final long INVITE = 120_000L;
    private static final Set<String> ALLOWED = Set.of("donjon", "donjons", "dungeon", "msg", "tell", "w", "m", "mp", "whisper", "r", "reply", "rep", "emote", "emotes",
            "ignorer", "ignore", "lobby", "hub", "emojis", "emoji", "xsmp:donjon", "doom", "musee", "musée");

    private record Invite(UUID leader, String from, DungeonRun run, long until) {
    }

    /** Demande venue du lobby : le joueur arrive. */
    private record Pending(DungeonRun.Settings settings, List<UUID> guests, UUID join, long until) {
    }

    private final XSMPPlugin plugin;
    private final Records records;
    private final Halls halls;
    private World world;
    private int series = 1;
    private int slot;
    private BukkitTask task;
    private final List<DungeonRun> runs = new ArrayList<>();
    private final Map<UUID, DungeonRun> inside = new HashMap<>();
    /** Ceux qui partent pour ce donjon (leur menu passe au noir). */
    private final Map<UUID, DungeonRun> waiting = new HashMap<>();
    /** Ceux qui y arrivent : leur écran de chargement est affiché. */
    private final Map<UUID, Arrival> arrivals = new HashMap<>();
    /** Ceux qu'on ramène chez eux : leurs affaires ne sont pas encore toutes rendues. */
    private final Set<UUID> returning = new java.util.HashSet<>();
    /** Le plan de chaque donjon ouvert, par place (X / {@link #SPACING}) : le monde le peint en créant ses tronçons. */
    private final Map<Integer, CompletableFuture<Blueprint>> plans = new ConcurrentHashMap<>();
    private final Map<UUID, Keep> keeps = new HashMap<>();
    /** Les diamants payés pour une classe prêtée, rendus si le donjon ne commence pas. */
    private final Map<UUID, Integer> paid = new HashMap<>();
    /** Sur un objet à lui, son usure à l'entrée du donjon : il est remis dans cet état à la sortie. */
    private static final org.bukkit.NamespacedKey WORN = new org.bukkit.NamespacedKey("xsmp", "donjon_usure");
    private final Map<UUID, Invite> invites = new HashMap<>();
    private final Map<UUID, Pending> pending = new HashMap<>();
    /** Le plugin déplace lui-même ce joueur : ses téléportations passent. */
    private final Set<UUID> moving = new java.util.HashSet<>();

    public Dungeons(XSMPPlugin plugin) {
        this.plugin = plugin;
        Keep.folder = new File(plugin.getDataFolder(), "donjons");
        this.records = new Records(new File(plugin.getDataFolder(), "donjons.yml"), plugin.getLogger());
        this.halls = new Halls(plugin, this);
    }

    /** Les salles à visiter : le trône de Doom, le musée. */
    public Halls halls() {
        return halls;
    }

    // ───────────────────────────── Démarrage ─────────────────────────────

    public void start() {
        records.load();
        series = VoidWorlds.freeSeries(List.of(WORLD));
        for (int n = 1; n <= Math.max(9, series); n++) {
            VoidWorlds.erase(VoidWorlds.name(WORLD, n));
        }
        VoidWorlds.retire(plugin, List.of(WORLD), series, VoidWorlds::erase);
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        // Créer un monde fige le serveur un instant : autant que ce soit juste après le démarrage
        Bukkit.getScheduler().runTaskLater(plugin, this::world, 100L);
        for (Player p : Bukkit.getOnlinePlayers()) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> recover(p), 20L); // mise à jour à chaud
        }
        plugin.network().on("donjon-creer", (carrier, b) -> fromLobby(b));
        plugin.network().on("donjon-rejoindre", (carrier, b) -> {
            UUID id = UUID.fromString(b.get("id").getAsString());
            pending.put(id, new Pending(null, List.of(), UUID.fromString(b.get("leader").getAsString()), System.currentTimeMillis() + 60_000));
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                arrive(p);
            }
        });
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
        }
        for (UUID id : List.copyOf(inside.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                leave(p, true);
            }
        }
        halls.shutdown();
        List.copyOf(runs).forEach(DungeonRun::end); // chacun se retire de la liste en se fermant
        runs.clear();
        records.save();
    }

    public boolean enabled() {
        return plugin.getConfig().getBoolean("donjons.enabled", true);
    }

    public Records records() {
        return records;
    }

    /** La place où tombe X. */
    private static int place(int x) {
        return Math.floorDiv(x + SPACING / 2, SPACING);
    }

    /** Le lieu dont c'est la place, d'après X. */
    private static Lair lairAt(int x) {
        return Lair.values()[Math.floorMod(place(x), Lair.values().length)];
    }

    private interface Each {
        void at(int x, int z);
    }

    /** Tous les tronçons du donjon posé à {@code ox}. */
    private static void tiles(int ox, Each each) {
        for (int cx = ox - 36 >> 4; cx <= ox + 36 >> 4; cx++) {
            for (int cz = -1; cz <= 13; cz++) {
                each.at(cx, cz);
            }
        }
    }

    /** Peint les donjons dans les tronçons neufs (hors du fil principal), après le nettoyage de {@link VoidGenerator}. */
    private final BlockPopulator painter = new BlockPopulator() {
        @Override
        public void populate(@NotNull WorldInfo info, @NotNull Random random, int chunkX, int chunkZ, @NotNull LimitedRegion region) {
            int place = place((chunkX << 4) + 8);
            CompletableFuture<Blueprint> plan = plans.get(place);
            if (plan == null) {
                return;
            }
            int ox = place * SPACING;
            try {
                plan.join().paint(chunkX - (ox >> 4), chunkZ, (x, y, z, data) -> region.setBlockData(ox + x, DungeonRun.Y + y, z, data));
            } catch (CompletionException e) {
                // le dessin a raté : create() ferme ce donjon et le dit
            }
        }
    };

    public World world() {
        String name = VoidWorlds.name(WORLD, series);
        if (world != null && Bukkit.getWorld(name) == world) {
            return world;
        }
        world = Bukkit.getWorld(name);
        if (world != null) {
            return world;
        }
        World w = VoidGenerator.flat(name).generator(new VoidGenerator() {
            @Override
            public @NotNull List<BlockPopulator> getDefaultPopulators(@NotNull World world) {
                List<BlockPopulator> all = new ArrayList<>(super.getDefaultPopulators(world));
                all.add(painter);
                return all;
            }

            @Override
            public BiomeProvider getDefaultBiomeProvider(@NotNull WorldInfo info) {
                return new BiomeProvider() {
                    @Override
                    public @NotNull Biome getBiome(@NotNull WorldInfo i, int x, int y, int z) {
                        return lairAt(x).biome;
                    }

                    @Override
                    public @NotNull List<Biome> getBiomes(@NotNull WorldInfo i) {
                        return Stream.of(Lair.values()).map(l -> l.biome).collect(Collectors.toList());
                    }
                };
            }
        }).createWorld();
        if (w == null) {
            return null;
        }
        world = w;
        w.setDifficulty(org.bukkit.Difficulty.NORMAL);
        w.setAutoSave(true); // sans enregistrement, le jeu ne décharge jamais un tronçon
        w.setSpawnLocation(new Location(w, 0, 80, -200));
        w.setGameRule(GameRules.ADVANCE_TIME, false);
        w.setGameRule(GameRules.ADVANCE_WEATHER, false);
        w.setGameRule(GameRules.SPAWN_MOBS, false);
        w.setGameRule(GameRules.SPAWN_MONSTERS, false);
        w.setGameRule(GameRules.SPAWN_PHANTOMS, false);
        w.setGameRule(GameRules.SPAWN_PATROLS, false);
        w.setGameRule(GameRules.SPAWN_WANDERING_TRADERS, false);
        w.setGameRule(GameRules.SPAWN_WARDENS, false);
        w.setGameRule(GameRules.RANDOM_TICK_SPEED, 0);
        w.setGameRule(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, 0);
        w.setGameRule(GameRules.SHOW_DEATH_MESSAGES, false);
        w.setGameRule(GameRules.SHOW_ADVANCEMENT_MESSAGES, false);
        w.setGameRule(GameRules.LOCATOR_BAR, false);
        w.setGameRule(GameRules.KEEP_INVENTORY, true);
        w.setGameRule(GameRules.BLOCK_DROPS, false);
        w.setGameRule(GameRules.MOB_GRIEFING, false);
        w.setGameRule(GameRules.IMMEDIATE_RESPAWN, true);
        w.setGameRule(GameRules.WATER_SOURCE_CONVERSION, false);
        w.setGameRule(GameRules.LAVA_SOURCE_CONVERSION, false);
        w.setTime(18000);
        w.setStorm(false);
        return w;
    }

    public static boolean isDungeonWorld(World w) {
        return w != null && w.getName().startsWith(WORLD);
    }

    // ───────────────────────────── État ─────────────────────────────

    public DungeonRun of(Player p) {
        return inside.get(p.getUniqueId());
    }

    /** Son écran de chargement est encore là. */
    boolean arriving(UUID id) {
        return arrivals.containsKey(id);
    }

    /** Quelqu'un est en route pour ce donjon. */
    boolean awaits(DungeonRun run) {
        return waiting.containsValue(run);
    }

    public boolean busy(Player p) {
        return inside.containsKey(p.getUniqueId()) || waiting.containsKey(p.getUniqueId()) || halls.in(p);
    }

    public List<DungeonRun> runs() {
        return List.copyOf(runs);
    }

    /** Pourquoi il ne peut pas entrer maintenant (null : il peut). */
    public String refuse(Player p) {
        if (!enabled()) {
            return "Les donjons sont fermés.";
        }
        if (world == null) {
            return "Les donjons se préparent, réessaie dans quelques secondes.";
        }
        if (inside.containsKey(p.getUniqueId()) || waiting.containsKey(p.getUniqueId())) {
            return "Tu es déjà dans un donjon.";
        }
        if (returning.contains(p.getUniqueId())) {
            return "Tes affaires te sont rendues : réessaie dans un instant.";
        }
        if (plugin.applications().isWaiting(p)) {
            return "Il faut d'abord être accepté sur le serveur.";
        }
        if (plugin.combat().inCombat(p)) {
            return "Tu es en plein combat.";
        }
        if (p.isDead()) {
            return "Réapparais d'abord.";
        }
        return null;
    }

    // ───────────────────────────── Créer, inviter, rejoindre ─────────────────────────────

    /** Comme {@link #refuse}, pour un donjon. Déguisé, son sac n'est pas le sien : on ne le met pas de côté. */
    private String stopped(Player p) {
        String no = refuse(p);
        return no == null && plugin.disguises() != null && plugin.disguises().current(p) != null ? "Enlève d'abord ton déguisement : /disguise off." : no;
    }

    /** Crée un donjon pour ce joueur et invite les autres. Renvoie la raison si c'est impossible. */
    public String create(Player p, DungeonRun.Settings asked, Collection<UUID> guests) {
        // Sans classes prêtées (un vieux menu du lobby, une commande) : il vient avec ses affaires
        DungeonRun.Settings s = asked.loadout().lent() && !Loadout.offered(plugin.getConfig())
                ? new DungeonRun.Settings(asked.lair(), asked.rounds(), asked.difficulty(), Loadout.PERSO) : asked;
        String no = stopped(p);
        if (no == null) {
            no = unpaid(p, s);
        }
        if (no != null) {
            return no;
        }
        if (runs.size() >= Math.max(1, plugin.getConfig().getInt("donjons.max-en-meme-temps", 4))) {
            return "Tous les donjons sont occupés, réessaie dans quelques minutes.";
        }
        World w = world();
        if (w == null) {
            return "Le monde des donjons ne s'ouvre pas.";
        }
        slot++;
        int place = slot * Lair.values().length + s.lair().ordinal();
        DungeonRun run = new DungeonRun(this, plugin, w, SPACING * place, s, p.getUniqueId());
        runs.add(run);
        long seed = ThreadLocalRandom.current().nextLong();
        CompletableFuture<Blueprint> plan = CompletableFuture.supplyAsync(() -> Architect.draw(s.lair(), seed).split());
        plans.put(place, plan);
        List<CompletableFuture<?>> work = new ArrayList<>(List.of(plan));
        tiles(run.ox(), (x, z) -> {
            run.expect();
            work.add(w.getChunkAtAsync(x, z).thenAccept(c -> {
                if (run.state() != DungeonRun.State.ENDED) {
                    w.addPluginChunkTicket(x, z, plugin);
                    run.arrived();
                }
            }));
        });
        CompletableFuture.allOf(work.toArray(CompletableFuture[]::new)).whenComplete((ok, ex) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (run.state() == DungeonRun.State.ENDED) {
                return;
            }
            if (ex != null) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "Donjon : le lieu n'a pas pu être créé", ex);
                cancel(run);
                return;
            }
            run.ready(plan.join());
        }));
        for (UUID g : guests) {
            invite(p, run, g);
        }
        depart(p, run);
        return null;
    }

    /** Le donjon ne s'ouvrira pas : tout le monde rentre. */
    void cancel(DungeonRun run) {
        for (UUID id : List.copyOf(run.fighters.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                leave(p, false);
                Text.send(p, "<prefix><red>Le donjon n'a pas pu s'ouvrir. Réessaie.");
            }
        }
        run.end(); // ceux qui étaient en route l'apprennent en partant (voir depart)
    }

    /** Invite ce joueur (sur le SMP ou au lobby). */
    private void invite(Player from, DungeonRun run, UUID guest) {
        if (guest.equals(from.getUniqueId()) || run.fighters.containsKey(guest)) {
            return;
        }
        invites.put(guest, new Invite(from.getUniqueId(), from.getName(), run, System.currentTimeMillis() + INVITE));
        DungeonRun.Settings s = run.settings();
        String mm = "<prefix><white>" + Text.escape(from.getName()) + "</white> <gray>t'invite dans</gray> " + s.lair().colored() + " <gray>(" + s.roundsLabel() + ", " + s.difficulty().label.toLowerCase(Locale.ROOT)
                + ")</gray> <click:run_command:'/donjon rejoindre " + from.getName() + "'><hover:show_text:'<green>Y aller'><green><bold>[Rejoindre]</bold></green></hover></click>";
        Player p = Bukkit.getPlayer(guest);
        if (p != null) {
            Text.send(p, mm);
            p.playSound(p, org.bukkit.Sound.BLOCK_NOTE_BLOCK_BELL, 0.8f, 1.3f);
        } else {
            plugin.network().notice(guest, mm);
        }
    }

    /** /donjon inviter : pendant qu'on attend à l'entrée. */
    public String inviteFrom(Player p, UUID guest, String name) {
        DungeonRun run = of(p) != null ? of(p) : waiting.get(p.getUniqueId());
        if (run == null) {
            return "Crée d'abord un donjon (/donjon).";
        }
        if (run.state() != DungeonRun.State.LOBBY && run.state() != DungeonRun.State.BUILDING) {
            return "Le donjon a déjà commencé.";
        }
        invite(p, run, guest);
        Text.send(p, "<prefix><gray>Invitation envoyée à <white>" + Text.escape(name) + "</white>.");
        return null;
    }

    /** Rejoint le donjon de ce joueur, s'il y a été invité (ou si c'est un ami du chef). */
    public String join(Player p, UUID leader) {
        String no = stopped(p);
        if (no != null) {
            return no;
        }
        Invite i = invites.get(p.getUniqueId());
        DungeonRun run = i != null && i.leader().equals(leader) && i.until() > System.currentTimeMillis() ? i.run() : null;
        if (run == null || !runs.contains(run)) {
            return "Cette invitation n'est plus valable.";
        }
        if (!run.waits()) {
            return "Ce donjon a déjà commencé.";
        }
        no = unpaid(p, run.settings());
        if (no != null) {
            return no;
        }
        depart(p, run);
        return null;
    }

    /** Il n'a pas de quoi payer la classe prêtée (null : il a assez de diamants, ou il vient avec ses affaires). */
    private String unpaid(Player p, DungeonRun.Settings s) {
        int fee = s.loadout().fee(s.difficulty(), plugin.getConfig());
        return Loadout.diamonds(p) >= fee ? null : "Une classe prêtée en " + s.difficulty().label.toLowerCase(Locale.ROOT) + " coûte " + fee + " diamants : tu en as " + Loadout.diamonds(p) + ".";
    }

    private void fromLobby(JsonObject b) {
        UUID id = UUID.fromString(b.get("id").getAsString());
        Lair lair = Lair.parse(b.get("lieu").getAsString());
        if (lair == null) {
            return;
        }
        List<UUID> guests = new ArrayList<>();
        JsonArray a = b.has("invites") ? b.getAsJsonArray("invites") : new JsonArray();
        for (JsonElement e : a) {
            guests.add(UUID.fromString(e.getAsString()));
        }
        pending.put(id, new Pending(new DungeonRun.Settings(lair, b.get("manches").getAsInt(), Difficulty.parse(b.get("difficulte").getAsString()),
                Loadout.parse(b.get("equipement").getAsString())), guests, null, System.currentTimeMillis() + 60_000));
        Player p = Bukkit.getPlayer(id);
        if (p != null) {
            arrive(p);
        }
    }

    /** Un joueur demandé par le lobby est là : son donjon s'ouvre. */
    private void arrive(Player p) {
        Pending w = pending.get(p.getUniqueId());
        if (w == null) {
            return;
        }
        if (w.until() < System.currentTimeMillis()) {
            pending.remove(p.getUniqueId());
            return;
        }
        if (!p.isOnline()) {
            return;
        }
        if (p.isDead() || returning.contains(p.getUniqueId()) || Keep.exists(p.getUniqueId())) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> arrive(p), 5L); // ce qu'il avait laissé dans un donjon lui est d'abord rendu
            return;
        }
        world(); // le serveur vient de démarrer : il attend déjà
        pending.remove(p.getUniqueId());
        String no = w.join() != null ? join(p, w.join()) : create(p, w.settings(), w.guests());
        if (no != null) {
            Text.send(p, "<prefix><red>" + no);
        }
    }

    // ───────────────────────────── Entrer, sortir ─────────────────────────────

    /** Il part pour ce donjon, qui se prépare pendant ce temps. Du menu, l'écran passe d'abord au noir. */
    private void depart(Player p, DungeonRun run) {
        UUID id = p.getUniqueId();
        waiting.put(id, run);
        boolean menu = plugin.worldMenus().isOpen(p);
        if (menu) {
            plugin.worldMenus().depart(p, CameraFlight.DEPART);
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) {
                return;
            }
            String no = !waiting.remove(id, run) ? "Ce donjon est fermé." : refuse(p);
            if (no == null) {
                no = board(p, run);
            }
            if (no != null) {
                plugin.worldMenus().stay(p);
                Text.send(p, "<prefix><red>" + no);
            }
        }, menu ? CameraFlight.DEPART : 1L);
    }

    /** Ses affaires sont mises de côté, tout devient noir et son arrivée commence. Renvoie la raison si c'est impossible. */
    private String board(Player p, DungeonRun run) {
        UUID id = p.getUniqueId();
        if (!run.waits()) {
            return "Ce donjon a déjà commencé.";
        }
        p.closeInventory(); // ce qu'il tenait au curseur retourne dans son sac, avant qu'on mette ce sac de côté
        int fee = run.settings().loadout().fee(run.settings().difficulty(), plugin.getConfig());
        if (!Loadout.takeDiamonds(p, fee)) { // pris avant de mettre son sac de côté : il ne les retrouve pas à la sortie
            return unpaid(p, run.settings());
        }
        Keep keep = Keep.of(p, run.settings().loadout().lent(), plugin.worldMenus().home(p));
        Keep hall = halls.keep(p);
        if (hall != null) {
            keep.from(hall);
        } else if (Keep.exists(id)) {
            refund(p, fee);
            return "Tes affaires te sont rendues : réessaie dans un instant.";
        }
        if (!keep.save()) {
            refund(p, fee);
            return "Impossible de mettre tes affaires de côté : le donjon n'a pas démarré.";
        }
        if (fee > 0) {
            paid.put(id, fee);
            Text.send(p, "<prefix><gray>Classe prêtée : <aqua>" + fee + " diamants</aqua> payés. Rendus si le donjon ne commence pas.");
        }
        invites.remove(id);
        keeps.put(id, keep);
        inside.put(id, run);
        run.fighters.put(id, new DungeonRun.Fighter(id, p.getName()));
        Arrival a = new Arrival(plugin, this, p, run, run.entrance(run.fighters.size() - 1));
        arrivals.put(id, a);
        a.dark();
        halls.take(p);
        plugin.worldMenus().leaveInPlace(p);
        p.leaveVehicle();
        a.start();
        return null;
    }

    private void refund(Player p, int fee) {
        if (fee > 0) {
            plugin.give(p, new ItemStack(org.bukkit.Material.DIAMOND, fee));
        }
    }

    /** Son arrivée a échoué : il rentre. */
    void stranded(Player p) {
        if (p.isOnline()) {
            leave(p, false);
            Text.send(p, "<prefix><red>Impossible d'entrer dans le donjon.");
        }
    }

    /** Arrête le chargement en cours ; faux s'il n'y en avait pas. */
    private boolean interrupt(UUID id) {
        Arrival a = arrivals.remove(id);
        if (a != null) {
            a.stop();
        }
        return a != null;
    }

    /** Déplace ce joueur sans que ses protections s'y opposent, puis dit si c'est fait. */
    void move(Player p, Location to, java.util.function.Consumer<Boolean> then) {
        UUID id = p.getUniqueId();
        moving.add(id);
        p.teleportAsync(to).whenComplete((ok, ex) -> Bukkit.getScheduler().runTask(plugin, () -> {
            moving.remove(id);
            then.accept(ex == null && Boolean.TRUE.equals(ok));
        }));
    }

    void dress(Player p, DungeonRun run) {
        p.setGameMode(GameMode.ADVENTURE);
        p.setAllowFlight(false);
        p.setGliding(false);
        p.setFireTicks(0);
        p.setFallDistance(0);
        if (run.settings().loadout().lent()) {
            for (PotionEffect e : p.getActivePotionEffects()) {
                p.removePotionEffect(e.getType());
            }
            p.setLevel(0);
            p.setExp(0);
            run.settings().loadout().give(p, 0);
        }
        p.setHealth(p.getAttribute(Attribute.MAX_HEALTH).getValue());
        p.setFoodLevel(20);
        p.setSaturation(10);
        p.playSound(p, org.bukkit.Sound.BLOCK_PORTAL_TRAVEL, 0.25f, 1.5f);
        DungeonRun.title(p, run.lair.colored(), "<gray>" + run.lair.description, 400, 2200, 600);
    }

    /**
     * Sort ce joueur de son donjon : il retrouve sa place, son inventaire et reçoit son butin. {@code now} : tout de suite
     * (arrêt du plugin).
     */
    public void leave(Player p, boolean now) {
        UUID id = p.getUniqueId();
        waiting.remove(id);
        DungeonRun run = inside.remove(id);
        if (run == null) {
            halls.leave(p, now);
            return;
        }
        boolean loading = interrupt(id);
        Keep keep = keeps.remove(id);
        if (keep == null) {
            keep = Keep.load(id);
        }
        // Ce qu'il a jeté dans le donjon lui revient
        for (Item i : run.dropped()) {
            if (id.equals(i.getThrower()) && !Loadout.isLent(i.getItemStack())) {
                if (keep != null) {
                    keep.loot.add(i.getItemStack());
                }
                i.remove();
            }
        }
        Integer fee = paid.remove(id);
        if (fee != null && keep != null && run.waits()) {
            keep.loot.add(new ItemStack(org.bukkit.Material.DIAMOND, fee)); // parti avant le début : il est remboursé
        }
        run.hideBar(p);
        run.forget(id);
        if (keep != null) {
            restore(p, keep, now, true);
        }
        if (loading && !now) {
            Arrival.dark(p, 25); // il était très haut au-dessus du donjon : il ne voit pas son retour
        }
        if (run.fighters.isEmpty() && run.state() != DungeonRun.State.ENDED) {
            run.end();
        }
    }

    /** Déconnecté depuis trop longtemps : son donjon continue sans lui (il sera remis en place à son retour). */
    void drop(UUID id, DungeonRun run) {
        inside.remove(id, run);
        keeps.remove(id);
        paid.remove(id);
        interrupt(id);
        run.forget(id);
    }

    /** Remet un joueur dans l'état d'avant. {@code move} : le ramène aussi là d'où il venait. */
    void restore(Player p, Keep keep, boolean now, boolean move) {
        DungeonRun.clearAttributes(p);
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.closeInventory();
        if (p.getFlySpeed() == 0) {
            p.setFlySpeed(0.1f); // le serveur s'est arrêté net pendant son chargement
        }
        if (keep.state != null) {
            keep.state.apply(p);
        } else {
            p.setHealth(p.getAttribute(Attribute.MAX_HEALTH).getValue());
        }
        p.setGameMode(keep.mode); // celui d'avant, même s'il est passé par une salle entre-temps
        purge(p);
        boolean fixed = mend(p);
        for (ItemStack i : keep.loot) {
            fixed |= mend(i) == 2;
        }
        if (fixed) {
            Text.send(p, "<prefix><gray>Ton équipement est réparé.");
        }
        Location back = keep.back();
        if (back == null || isDungeonWorld(back.getWorld())) {
            back = p.getRespawnLocation() != null ? p.getRespawnLocation() : Bukkit.getWorlds().getFirst().getSpawnLocation().add(0.5, 0, 0.5);
        }
        UUID id = p.getUniqueId();
        Runnable end = () -> {
            moving.remove(id);
            returning.remove(id);
            if (!p.isOnline()) {
                return; // le fichier reste : à sa prochaine connexion
            }
            p.setFallDistance(0);
            for (ItemStack i : keep.loot) {
                for (ItemStack left : p.getInventory().addItem(i).values()) {
                    p.getWorld().dropItem(p.getLocation(), left);
                }
            }
            if (keep.xp > 0) {
                p.giveExp(keep.xp);
            }
            keep.loot.clear();
            p.saveData();
            keep.delete();
        };
        if (!move) {
            end.run();
            return;
        }
        moving.add(id);
        if (now) {
            p.teleport(back);
            end.run();
        } else {
            returning.add(id);
            p.teleportAsync(back).whenComplete((ok, ex) -> Bukkit.getScheduler().runTask(plugin, end));
        }
    }

    /** Aucun objet prêté ne sort d'un donjon. */
    private static void purge(Player p) {
        ItemStack[] all = p.getInventory().getContents();
        boolean changed = false;
        for (int i = 0; i < all.length; i++) {
            if (Loadout.isLent(all[i])) {
                all[i] = null;
                changed = true;
            }
        }
        if (changed) {
            p.getInventory().setContents(all);
        }
        if (Loadout.isLent(p.getItemOnCursor())) {
            p.setItemOnCursor(null);
        }
    }

    /** Remet ses objets dans l'état où ils étaient à l'entrée du donjon. Vrai si l'un d'eux s'était usé. */
    private static boolean mend(Player p) {
        ItemStack[] all = p.getInventory().getContents();
        int done = 0;
        boolean changed = false;
        for (ItemStack i : all) {
            int m = mend(i);
            changed |= m > 0;
            done = Math.max(done, m);
        }
        if (changed) {
            p.getInventory().setContents(all);
        }
        return done == 2 | mend(p.getItemOnCursor()) == 2;
    }

    /** 0 : rien à faire ; 1 : il ne s'était pas usé ; 2 : il est réparé. */
    static int mend(ItemStack it) {
        if (it == null || it.isEmpty() || !it.hasItemMeta() || !(it.getItemMeta() instanceof Damageable d) || !d.getPersistentDataContainer().has(WORN)) {
            return 0;
        }
        int before = d.getPersistentDataContainer().getOrDefault(WORN, PersistentDataType.INTEGER, 0);
        boolean worn = d.getDamage() > before;
        d.setDamage(Math.min(d.getDamage(), before)); // réparé par Raccommodage entre-temps : on n'y touche pas
        d.getPersistentDataContainer().remove(WORN);
        it.setItemMeta(d);
        return worn ? 2 : 1;
    }

    /**
     * Ses propres objets s'usent dans un donjon, mais ne cassent pas, et sont réparés à la sortie : on note leur usure à
     * l'entrée la première fois qu'ils s'usent.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onWear(PlayerItemDamageEvent event) {
        ItemStack it = event.getItem();
        if (Loadout.isLent(it) || !(it.getItemMeta() instanceof Damageable d)) {
            return;
        }
        boolean tagged = d.getPersistentDataContainer().has(WORN);
        if (!inside.containsKey(event.getPlayer().getUniqueId())) {
            if (tagged) { // sorti autrement (jeté, donné) : il ne sera plus réparé
                it.editMeta(m -> m.getPersistentDataContainer().remove(WORN));
            }
            return;
        }
        int max = d.hasMaxDamage() ? d.getMaxDamage() : it.getType().getMaxDurability();
        if (max <= 0) {
            return;
        }
        int now = d.getDamage();
        if (!tagged) {
            it.editMeta(m -> m.getPersistentDataContainer().set(WORN, PersistentDataType.INTEGER, now));
        }
        int room = max - 1 - now;
        if (room <= 0) {
            event.setCancelled(true);
        } else if (event.getDamage() > room) {
            event.setDamage(room);
        }
    }

    /** Un joueur resté « dans un donjon » (plantage, arrêt, déconnexion trop longue) : tout lui est rendu. */
    private void recover(Player p) {
        if (!p.isOnline() || inside.containsKey(p.getUniqueId())) {
            return;
        }
        Keep keep = Keep.load(p.getUniqueId());
        if (keep != null) {
            restore(p, keep, false, true);
            Text.send(p, "<prefix><gray>Te revoilà où tu étais avant d'y entrer, avec tes affaires.");
        } else {
            purge(p);
            mend(p);
            DungeonRun.clearAttributes(p);
            if (isDungeonWorld(p.getWorld())) {
                Location l = p.getRespawnLocation();
                p.teleportAsync(l != null ? l : Bukkit.getWorlds().getFirst().getSpawnLocation().add(0.5, 0, 0.5));
                if (p.getGameMode() == GameMode.ADVENTURE || p.getGameMode() == GameMode.SPECTATOR) {
                    p.setGameMode(GameMode.SURVIVAL);
                }
            }
        }
    }

    // ───────────────────────────── Récompenses ─────────────────────────────

    void started(DungeonRun run) {
        invites.values().removeIf(i -> i.run() == run);
        run.fighters.keySet().forEach(paid::remove); // c'est parti : plus de remboursement
        boolean solo = run.fighters.size() == 1;
        for (DungeonRun.Fighter f : run.fighters.values()) {
            if (solo) {
                f.revives = 1;
            }
            records.add(f.id, f.name, "donjons", 1);
        }
    }

    void roundDone(DungeonRun run) {
        for (DungeonRun.Fighter f : run.fighters.values()) {
            Player p = f.player();
            if (p != null) {
                plugin.factions().adventure(p, fr.slipers.xsmp.faction.Quest.ROUND, 1);
            }
        }
        if (run.settings().endless()) {
            records.offer(run.settings(), run.round(), names(run));
            records.save();
        }
    }

    private static String names(DungeonRun run) {
        return run.fighters.values().stream().map(f -> f.name).collect(Collectors.joining(", "));
    }

    void bossDown(DungeonRun run) {
        roundDone(run);
        boolean best = !run.settings().endless() && records.offer(run.settings(), run.seconds(), names(run));
        for (DungeonRun.Fighter f : run.fighters.values()) {
            Player p = f.player();
            if (p != null) {
                plugin.bossBeaten(p);
                plugin.factions().adventure(p, fr.slipers.xsmp.faction.Quest.DUNGEON, 1);
                if (best) {
                    Text.send(p, "<prefix><#ffd35c>Nouveau record</#ffd35c> <gray>: " + Records.time(run.seconds()));
                }
            }
        }
        records.save();
    }

    /**
     * S'il joue avec un équipement prêté, son vrai sac est de côté : ces objets et cette expérience l'attendent à la sortie
     * (dans son sac d'ici, ils disparaîtraient). Faux s'il a son sac sur lui : rien n'est fait.
     */
    public boolean hold(Player p, int xp, ItemStack... items) {
        Keep keep = keeps.get(p.getUniqueId());
        if (keep == null || keep.state == null) {
            return false;
        }
        for (ItemStack i : items) {
            for (int n = i.getAmount(); n > 0; n -= i.getMaxStackSize()) {
                keep.loot.add(i.asQuantity(Math.min(n, i.getMaxStackSize())));
            }
        }
        keep.xp += xp;
        keep.save();
        return true;
    }

    void reward(DungeonRun run, DungeonRun.Fighter f, Player p, Location from) {
        Difficulty d = run.settings().difficulty();
        int rounds = run.settings().endless() ? 5 : run.settings().rounds();
        boolean first = records.count(f.id, "victoires") == 0;
        int today = records.winToday(f.id);
        double k = today <= FULL_WINS ? 1 : 0.35;
        double value = rounds * d.reward * (run.settings().endless() ? 1 + 0.25 * (run.round() / 5 - 1) : 1) * k;
        records.add(f.id, f.name, "victoires", 1);
        if (today <= FULL_WINS) {
            plugin.factions().bonus(p, 2 * rounds, "donjon");
        }
        List<ItemStack> loot = Loot.roll(p.getName(), value, first, today <= FULL_WINS, d.compareTo(Difficulty.DIFFICILE) >= 0);
        var doom = plugin.doom();
        int shards = today <= FULL_WINS || first ? doom.drop(run.settings(), first) : 0;
        if (shards > 0) {
            loot.add(fr.slipers.xsmp.doom.Doom.fragments(shards));
        }
        boolean relic = run.unsealed() && doom.seeks(f.id, run.lair);
        List<ItemStack> shown = new ArrayList<>(loot.stream().map(ItemStack::clone).toList());
        if (relic) {
            shown.add(fr.slipers.xsmp.doom.Doom.relic(run.lair));
        }
        run.fountain(p, from, shown);
        Keep keep = keeps.get(f.id);
        int xp = (int) Math.round(value * 14);
        if (!hold(p, xp, loot.toArray(ItemStack[]::new))) {
            p.giveExp(xp);
            for (ItemStack i : loot) {
                for (ItemStack left : p.getInventory().addItem(i).values()) {
                    if (keep != null) {
                        keep.loot.add(left);
                    }
                }
            }
            if (keep != null) {
                keep.save();
            }
        }
        int coins = (int) Math.round(run.coinsFor(f) * k);
        pay(run, f, coins);
        int n = loot.stream().mapToInt(ItemStack::getAmount).sum();
        Text.send(p, "<prefix><#ffd35c>+" + coins + " " + Cosmetics.COIN + "</#ffd35c>"
                + (n == 0 ? "" : " <gray>et</gray> <white>" + n + (n > 1 ? " objets</white>" : " objet</white>")
                + (run.settings().loadout().lent() ? (n > 1 ? " <gray>(ils t'attendent à la sortie)" : " <gray>(il t'attend à la sortie)") : ""))
                + (today > FULL_WINS ? " <dark_gray>· butin réduit, " + FULL_WINS + " victoires déjà faites aujourd'hui" : ""));
        records.save();
        doom.found(p, shards);
        if (relic) {
            doom.grant(p, run.lair);
        }
        if (run.lair == Lair.CITADELLE) {
            doom.triumph(p);
        }
    }

    private void pay(DungeonRun run, DungeonRun.Fighter f, int coins) {
        records.add(f.id, f.name, "creatures", f.kills);
        f.kills = 0;
        f.coins = 0;
        if (coins > 0) {
            plugin.cosmetics().gain(f.id, f.name, coins, "donjon");
        }
    }

    void lost(DungeonRun run) {
        for (DungeonRun.Fighter f : run.fighters.values()) {
            int coins = f.coins / 2;
            pay(run, f, coins);
            Player p = f.player();
            if (p != null && coins > 0) {
                Text.send(p, "<prefix><gray>Pour tes manches : <#ffd35c>+" + coins + " " + Cosmetics.COIN);
            }
        }
        records.save();
    }

    void closed(DungeonRun run) {
        runs.remove(run);
        invites.values().removeIf(i -> i.run() == run);
        waiting.values().removeIf(r -> r == run);
        plans.remove(place(run.ox()));
        tiles(run.ox(), (x, z) -> run.world.removePluginChunkTicket(x, z, plugin));
    }

    // ───────────────────────────── Tour de jeu ─────────────────────────────

    private void tick() {
        halls.tick();
        for (Map.Entry<UUID, Arrival> e : List.copyOf(arrivals.entrySet())) {
            Arrival a = e.getValue();
            try {
                a.tick();
            } catch (RuntimeException ex) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "Donjon : une arrivée a échoué", ex);
                Player p = Bukkit.getPlayer(e.getKey());
                if (p != null) {
                    stranded(p);
                }
            }
            if (a.over()) {
                arrivals.remove(e.getKey(), a);
            }
        }
        for (DungeonRun r : List.copyOf(runs)) {
            try {
                r.tick();
            } catch (RuntimeException e) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "Donjon arrêté après une erreur", e);
                for (UUID id : List.copyOf(r.fighters.keySet())) {
                    Player p = Bukkit.getPlayer(id);
                    if (p != null) {
                        leave(p, false);
                        Text.send(p, "<prefix><red>Un problème a arrêté le donjon. Tes affaires te sont rendues.");
                    }
                }
                r.end();
            }
        }
    }

    // ───────────────────────────── Événements ─────────────────────────────

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        UUID id = p.getUniqueId();
        DungeonRun run = inside.get(id);
        if (run != null) {
            DungeonRun.Fighter f = run.fighters.get(id);
            if (f != null && run.state() != DungeonRun.State.ENDED && isDungeonWorld(p.getWorld())) {
                f.away = 0; // de retour à temps : il reprend où il en était
                p.setGameMode(f.down ? GameMode.SPECTATOR : GameMode.ADVENTURE);
                return;
            }
            inside.remove(id);
            keeps.remove(id);
        }
        if (Keep.exists(id) || isDungeonWorld(p.getWorld())) {
            Bukkit.getScheduler().runTask(plugin, () -> recover(p));
        } else {
            purge(p);
        }
        if (pending.containsKey(id)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) {
                    arrive(p);
                }
            }, 2L);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        waiting.remove(id);
        moving.remove(id);
        returning.remove(id);
        interrupt(id);
        halls.quit(event.getPlayer());
        DungeonRun run = inside.get(id);
        if (run == null) {
            return;
        }
        DungeonRun.Fighter f = run.fighters.get(id);
        if (run.waits() || run.state() == DungeonRun.State.TREASURE || run.state() == DungeonRun.State.ENDED || f == null) {
            // Rien à reprendre : il retrouvera ses affaires à sa prochaine connexion
            drop(id, run);
            if (run.fighters.isEmpty()) {
                run.end();
            }
            return;
        }
        f.away = 1;
        if (f.cards != null) {
            f.cards.remove();
            f.cards = null;
        }
        DungeonRun.clearAttributes(event.getPlayer());
    }

    private DungeonRun.Fighter fighter(Player p) {
        DungeonRun r = of(p);
        return r == null ? null : r.fighters.get(p.getUniqueId());
    }

    private static Entity source(EntityDamageByEntityEvent e) {
        return e.getDamager() instanceof Projectile p && p.getShooter() instanceof Entity s ? s : e.getDamager();
    }

    /** Ce qu'un joueur inflige : ses bonus (avant les résistances de la créature). */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onStrike(EntityDamageByEntityEvent event) {
        if (!(source(event) instanceof Player p)) {
            return;
        }
        DungeonRun run = of(p);
        if (run == null) {
            return;
        }
        if (event.getEntity() instanceof Player) {
            event.setCancelled(true); // pas de coups entre alliés
            return;
        }
        DungeonRun.Fighter f = fighter(p);
        if (f == null || f.down || f.cards != null && run.state() == DungeonRun.State.BREAK) {
            event.setCancelled(true);
            return;
        }
        if (Creatures.of(event.getEntity()) != null) {
            event.setDamage(run.strike(f, p, event.getDamage(), run.magic || event.getDamager() instanceof Projectile));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onStruck(EntityDamageByEntityEvent event) {
        if (!(source(event) instanceof Player p) || !(event.getEntity() instanceof LivingEntity body)) {
            return;
        }
        DungeonRun run = of(p);
        Creature c = run == null ? null : Creatures.of(body);
        DungeonRun.Fighter f = c == null ? null : fighter(p);
        if (f != null) {
            run.struck(f, p, body, event.getFinalDamage());
        }
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player p)) {
            return;
        }
        DungeonRun run = of(p);
        DungeonRun.Fighter f = run == null ? null : fighter(p);
        if (f == null) {
            if (halls.in(p)) {
                event.setCancelled(true); // on ne se blesse pas en visite
            }
            return;
        }
        if (event.getCause() == EntityDamageEvent.DamageCause.VOID || arriving(f.id) || !run.fighting() || f.shield > 0 || f.down) {
            event.setCancelled(true);
            return;
        }
        event.setDamage(run.taken(f, event.getDamage()));
    }

    /** Le coup de trop : K.O. au lieu de mourir. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLast(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player p)) {
            return;
        }
        DungeonRun run = of(p);
        if (run == null) {
            return;
        }
        if (event instanceof EntityDamageByEntityEvent by) {
            DungeonRun.Fighter f = fighter(p);
            if (f != null) {
                run.thorns(f, p, source(by), event.getFinalDamage());
            }
        }
        if (event.getFinalDamage() < p.getHealth()) {
            return;
        }
        // Un vrai totem en main fait son travail
        if (p.getInventory().getItemInMainHand().getType() == org.bukkit.Material.TOTEM_OF_UNDYING || p.getInventory().getItemInOffHand().getType() == org.bukkit.Material.TOTEM_OF_UNDYING) {
            return;
        }
        event.setCancelled(true);
        run.down(p);
    }

    /** Une vraie mort (commande, bug) : rien n'est perdu, et il sort du donjon en réapparaissant. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent event) {
        if (of(event.getPlayer()) != null || isDungeonWorld(event.getPlayer().getWorld())) {
            event.setKeepInventory(true);
            event.setKeepLevel(true);
            event.getDrops().clear();
            event.setDroppedExp(0);
            event.deathMessage(null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        if (of(p) != null || halls.in(p)) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (p.isOnline()) {
                    leave(p, false);
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent event) {
        Player p = event.getPlayer();
        DungeonRun run = of(p);
        if (run == null || event.getAction() == Action.PHYSICAL) {
            return;
        }
        DungeonRun.Fighter f = fighter(p);
        if (arriving(p.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (f != null && f.cards != null) {
            event.setCancelled(true);
            f.cards.click();
            return;
        }
        ItemStack i = event.getItem();
        if (event.getHand() != EquipmentSlot.HAND || i == null || !i.hasItemMeta() || event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        ItemMeta m = i.getItemMeta();
        Integer tier = m.getPersistentDataContainer().get(Loadout.STAFF, PersistentDataType.INTEGER);
        if (tier != null) {
            event.setUseItemInHand(Event.Result.DENY);
            run.cast(p, tier);
        } else if (m.getPersistentDataContainer().has(Loadout.HEAL)) {
            event.setUseItemInHand(Event.Result.DENY);
            run.bookHeal(p);
        }
    }

    /** Un coup dans le vide prend aussi la carte regardée. */
    @EventHandler
    public void onSwing(io.papermc.paper.event.player.PlayerArmSwingEvent event) {
        DungeonRun.Fighter f = fighter(event.getPlayer());
        if (f != null && f.cards != null && event.getHand() == EquipmentSlot.HAND) {
            f.cards.click();
        }
    }

    private boolean touch(Player p, Entity e) {
        DungeonRun run = of(p);
        if (run == null) {
            return halls.touch(p, e);
        }
        DungeonRun.Fighter f = fighter(p);
        if (f != null && f.cards != null) {
            f.cards.click();
            return true;
        }
        if (e.equals(run.altarEntity())) {
            run.altarClick(p);
            return true;
        }
        if (e.equals(run.chestEntity())) {
            run.chestClick(p);
            return true;
        }
        return run.sealClick(p, e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTouch(PlayerInteractEntityEvent event) {
        if (event.getHand() == EquipmentSlot.HAND && touch(event.getPlayer(), event.getRightClicked())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHit(io.papermc.paper.event.player.PrePlayerAttackEntityEvent event) {
        if (touch(event.getPlayer(), event.getAttacked())) {
            event.setCancelled(true);
        }
    }

    /** Personne ne sort d'une salle par une perle, et un spectateur ne suit pas quelqu'un hors du donjon. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player p = event.getPlayer();
        DungeonRun run = of(p);
        if (moving.contains(p.getUniqueId())) {
            return;
        }
        if (run == null) {
            if (halls.in(p) && (event.getCause() == PlayerTeleportEvent.TeleportCause.ENDER_PEARL || event.getCause() == PlayerTeleportEvent.TeleportCause.CONSUMABLE_EFFECT)) {
                event.setCancelled(true);
            }
            return;
        }
        switch (event.getCause()) {
            case ENDER_PEARL, CONSUMABLE_EFFECT -> {
                if (run.state() == DungeonRun.State.WALK || event.getTo().getWorld() != run.world || event.getTo().distance(run.center()) > run.radius() + 2) {
                    event.setCancelled(true);
                }
            }
            case SPECTATE -> {
                if (event.getTo().getWorld() != run.world || Math.abs(event.getTo().getX() - run.ox()) > 60) {
                    event.setCancelled(true);
                }
            }
            default -> {
            }
        }
    }

    /** Sorti autrement (téléporté par un admin…) : on lui rend ses affaires là où il est. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent event) {
        Player p = event.getPlayer();
        UUID id = p.getUniqueId();
        DungeonRun run = inside.get(id);
        if (moving.contains(id) || isDungeonWorld(p.getWorld())) {
            return;
        }
        if (run == null) {
            halls.gone(p);
            return;
        }
        inside.remove(id);
        interrupt(id);
        Keep keep = keeps.remove(id);
        run.hideBar(p);
        run.forget(id);
        if (keep != null) {
            restore(p, keep, true, false);
        }
        if (run.fighters.isEmpty() && run.state() != DungeonRun.State.ENDED) {
            run.end();
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player p = event.getPlayer();
        if (!busy(p) || p.hasPermission(fr.slipers.xsmp.Perms.ADMIN)) {
            return;
        }
        String cmd = event.getMessage().substring(1).split(" ")[0].toLowerCase(Locale.ROOT);
        if (!ALLOWED.contains(cmd)) {
            event.setCancelled(true);
            Text.send(p, halls.in(p) ? "<prefix><gray>Passe d'abord le portail pour sortir." : "<prefix><gray>Pas dans un donjon. <white>/donjon quitter</white> pour sortir.");
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (of(event.getPlayer()) != null && (arriving(event.getPlayer().getUniqueId()) || Loadout.isLent(event.getItemDrop().getItemStack())) || halls.in(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    /** Pendant son chargement, son sac est déjà mis de côté : plus rien n'y bouge. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (arriving(event.getWhoClicked().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (arriving(event.getWhoClicked().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    /** Un coffre ouvert ailleurs avec un objet prêté en poche : il disparaît (ne devrait jamais arriver). */
    @EventHandler
    public void onOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player p && !inside.containsKey(p.getUniqueId())) {
            purge(p);
        }
    }

    // Rien ne change dans le décor

    private static boolean locked(World w, Player p) {
        return isDungeonWorld(w) && (p == null || p.getGameMode() != GameMode.CREATIVE);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (locked(event.getBlock().getWorld(), event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (locked(event.getBlock().getWorld(), event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent event) {
        if (locked(event.getBlock().getWorld(), event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onFill(PlayerBucketFillEvent event) {
        if (locked(event.getBlock().getWorld(), event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent event) {
        if (locked(event.getBlock().getWorld(), event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHanging(HangingPlaceEvent event) {
        if (locked(event.getBlock().getWorld(), event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent event) {
        if (locked(event.getBlock().getWorld(), null)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        if (isDungeonWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        if (isDungeonWorld(event.getEntity().getWorld())) {
            event.blockList().clear();
        }
    }

    static ClickEvent run(String command) {
        return ClickEvent.runCommand(command);
    }
}
