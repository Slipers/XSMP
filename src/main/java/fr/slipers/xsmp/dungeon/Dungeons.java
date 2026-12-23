package fr.slipers.xsmp.dungeon;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.boss.Creature;
import fr.slipers.xsmp.boss.Creatures;
import fr.slipers.xsmp.cosmetic.Cosmetics;
import fr.slipers.xsmp.util.Text;
import fr.slipers.xsmp.util.VoidGenerator;
import fr.slipers.xsmp.util.VoidWorlds;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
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
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.WorldInfo;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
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
    /** Ceux qui attendent que leur donjon soit construit. */
    private final Map<UUID, DungeonRun> waiting = new HashMap<>();
    private final Map<UUID, Keep> keeps = new HashMap<>();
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

    /** Le lieu dont c'est la place, d'après X. */
    private static Lair lairAt(int x) {
        return Lair.values()[Math.floorMod(Math.floorDiv(x + SPACING / 2, SPACING), Lair.values().length)];
    }

    public World world() {
        String name = VoidWorlds.name(WORLD, series);
        if (world != null && Bukkit.getWorld(name) == world) {
            return world;
        }
        world = Bukkit.getWorld(name);
        if (world != null) {
            return world;
        }
        World w = new WorldCreator(name).generator(new VoidGenerator() {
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
        }).generateStructures(false).createWorld();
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

    /** Crée un donjon pour ce joueur et invite les autres. Renvoie la raison si c'est impossible. */
    public String create(Player p, DungeonRun.Settings s, Collection<UUID> guests) {
        String no = refuse(p);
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
        int ox = SPACING * (slot * Lair.values().length + s.lair().ordinal());
        DungeonRun run = new DungeonRun(this, plugin, w, ox, s, p.getUniqueId());
        runs.add(run);
        waiting.put(p.getUniqueId(), run);
        long seed = ThreadLocalRandom.current().nextLong();
        List<CompletableFuture<?>> work = new ArrayList<>();
        CompletableFuture<Blueprint> plan = CompletableFuture.supplyAsync(() -> Architect.draw(s.lair(), seed));
        work.add(plan);
        for (int cx = ox - 36 >> 4; cx <= ox + 36 >> 4; cx++) {
            for (int cz = -1; cz <= 13; cz++) {
                int x = cx;
                int z = cz;
                work.add(w.getChunkAtAsync(x, z).thenAccept(c -> w.addPluginChunkTicket(x, z, plugin)));
            }
        }
        CompletableFuture.allOf(work.toArray(CompletableFuture[]::new)).whenComplete((ok, ex) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (ex != null) {
                plugin.getLogger().warning("Donjon : " + ex);
                waiting.values().removeIf(r -> r == run);
                run.end();
                return;
            }
            run.build(plan.join());
        }));
        for (UUID g : guests) {
            invite(p, run, g);
        }
        p.sendActionBar(Text.mm("<" + s.lair().color + ">Le donjon s'ouvre…"));
        return null;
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
        String no = refuse(p);
        if (no != null) {
            return no;
        }
        Invite i = invites.get(p.getUniqueId());
        DungeonRun run = i != null && i.leader().equals(leader) && i.until() > System.currentTimeMillis() ? i.run() : null;
        if (run == null || !runs.contains(run)) {
            return "Cette invitation n'est plus valable.";
        }
        if (run.state() == DungeonRun.State.BUILDING) {
            waiting.put(p.getUniqueId(), run);
            return null;
        }
        if (run.state() != DungeonRun.State.LOBBY) {
            return "Ce donjon a déjà commencé.";
        }
        invites.remove(p.getUniqueId());
        enter(p, run);
        return null;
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
        if (world == null) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> arrive(p), 40L);
            return;
        }
        pending.remove(p.getUniqueId());
        String no = w.join() != null ? join(p, w.join()) : create(p, w.settings(), w.guests());
        if (no != null) {
            Text.send(p, "<prefix><red>" + no);
        }
    }

    // ───────────────────────────── Entrer, sortir ─────────────────────────────

    /** Le lieu est construit : ceux qui attendaient y entrent. */
    void ready(DungeonRun run) {
        for (Map.Entry<UUID, DungeonRun> e : Map.copyOf(waiting).entrySet()) {
            if (e.getValue() != run) {
                continue;
            }
            waiting.remove(e.getKey());
            Player p = Bukkit.getPlayer(e.getKey());
            if (p == null) {
                continue;
            }
            String no = refuse(p);
            if (no != null) {
                Text.send(p, "<prefix><red>" + no);
                continue;
            }
            invites.remove(p.getUniqueId());
            enter(p, run);
        }
    }

    private void enter(Player p, DungeonRun run) {
        plugin.worldMenus().leaveInPlace(p);
        p.closeInventory();
        p.leaveVehicle();
        boolean lent = run.settings().loadout().lent();
        Keep keep = Keep.of(p, lent);
        Keep hall = halls.take(p);
        if (hall != null) {
            keep.from(hall);
        }
        if (!keep.save()) {
            Text.send(p, "<prefix><red>Impossible de mettre tes affaires de côté : le donjon n'a pas démarré.");
            return;
        }
        UUID id = p.getUniqueId();
        keeps.put(id, keep);
        inside.put(id, run);
        run.fighters.put(id, new DungeonRun.Fighter(id, p.getName()));
        move(p, run.entrance(run.fighters.size() - 1), ok -> {
            if (!p.isOnline() || inside.get(id) != run) {
                return;
            }
            if (!ok) {
                leave(p, false);
                Text.send(p, "<prefix><red>Impossible d'entrer dans le donjon.");
                return;
            }
            dress(p, run);
        });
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

    private void dress(Player p, DungeonRun run) {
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
        run.hideBar(p);
        run.forget(id);
        if (keep != null) {
            restore(p, keep, now, true);
        }
        if (run.fighters.isEmpty() && run.state() != DungeonRun.State.ENDED) {
            run.end();
        }
    }

    /** Déconnecté depuis trop longtemps : son donjon continue sans lui (il sera remis en place à son retour). */
    void drop(UUID id, DungeonRun run) {
        inside.remove(id, run);
        keeps.remove(id);
        run.forget(id);
    }

    /** Remet un joueur dans l'état d'avant. {@code move} : le ramène aussi là d'où il venait. */
    void restore(Player p, Keep keep, boolean now, boolean move) {
        DungeonRun.clearAttributes(p);
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.closeInventory();
        if (keep.state != null) {
            keep.state.apply(p);
        } else {
            p.setGameMode(keep.mode);
            p.setHealth(p.getAttribute(Attribute.MAX_HEALTH).getValue());
        }
        purge(p);
        Location back = keep.back();
        if (back == null || isDungeonWorld(back.getWorld())) {
            back = p.getRespawnLocation() != null ? p.getRespawnLocation() : Bukkit.getWorlds().getFirst().getSpawnLocation().add(0.5, 0, 0.5);
        }
        UUID id = p.getUniqueId();
        Runnable end = () -> {
            moving.remove(id);
            if (!p.isOnline()) {
                return; // le fichier reste : à sa prochaine connexion
            }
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
        List<ItemStack> loot = Loot.roll(p.getName(), value, first, today <= FULL_WINS);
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
        if (run.settings().loadout().lent()) {
            if (keep != null) {
                keep.loot.addAll(loot);
                keep.xp += xp;
                keep.save();
            }
        } else {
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
        Text.send(p, "<prefix><#ffd35c>+" + coins + " " + Cosmetics.COIN + "</#ffd35c> <gray>et</gray> <white>" + n + " objets</white>"
                + (run.settings().loadout().lent() ? " <gray>(ils t'attendent à la sortie)" : "") + (today > FULL_WINS ? " <dark_gray>· butin réduit, " + FULL_WINS + " victoires déjà faites aujourd'hui" : ""));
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
        World w = run.world;
        for (int cx = run.ox() - 36 >> 4; cx <= run.ox() + 36 >> 4; cx++) {
            for (int cz = -1; cz <= 13; cz++) {
                w.removePluginChunkTicket(cx, cz, plugin);
            }
        }
    }

    // ───────────────────────────── Tour de jeu ─────────────────────────────

    private void tick() {
        halls.tick();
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
            }, 30L);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        waiting.remove(id);
        moving.remove(id);
        halls.quit(event.getPlayer());
        DungeonRun run = inside.get(id);
        if (run == null) {
            return;
        }
        DungeonRun.Fighter f = run.fighters.get(id);
        if (run.state() == DungeonRun.State.LOBBY || run.state() == DungeonRun.State.TREASURE || run.state() == DungeonRun.State.ENDED || f == null) {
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
        if (event.getCause() == EntityDamageEvent.DamageCause.VOID || !run.fighting() || f.shield > 0 || f.down) {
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
        if (of(event.getPlayer()) != null && Loadout.isLent(event.getItemDrop().getItemStack()) || halls.in(event.getPlayer())) {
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
