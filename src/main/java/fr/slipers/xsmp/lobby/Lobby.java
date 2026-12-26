package fr.slipers.xsmp.lobby;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.gui.MenuScene;
import fr.slipers.xsmp.util.Text;
import fr.slipers.xsmp.util.VoidGenerator;
import fr.slipers.xsmp.util.VoidWorlds;
import io.papermc.paper.event.player.AsyncPlayerSpawnLocationEvent;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.event.weather.WeatherChangeEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Le lobby du réseau. Chaque joueur qui arrive est posé seul, loin des autres, dans l'un des décors (grotte
 * luxuriante, Nether, End, Deep Dark, désert, glace, cerisiers ou temple sous-marin, tiré au hasard à chaque connexion), et le menu plein écran du lobby s'ouvre : il ne peut
 * pas le quitter. Les mondes du lobby sont vides et ne contiennent que les joueurs (jamais d'arène : elles auront leur
 * propre monde), donc personne ne peut apparaître dans une arène.
 * <p>
 * Rien ne s'abîme au lobby : pas de dégâts, de faim, de blocs cassés ni d'objets jetés ; les commandes du SMP n'y
 * marchent pas.
 */
public final class Lobby implements Listener {

    /** Les décors, chacun dans son monde (le Nether et l'End ont leur ciel, leur brume et leur lumière). */
    public enum Scene {
        CAVE("xsmp_lobby", World.Environment.NORMAL, MenuScene.Theme.LUSH),
        NETHER("xsmp_lobby_nether", World.Environment.NETHER, MenuScene.Theme.NETHER),
        END("xsmp_lobby_end", World.Environment.THE_END, MenuScene.Theme.END),
        DEEP_DARK("xsmp_lobby_sculk", World.Environment.NORMAL, MenuScene.Theme.DEEP_DARK),
        DESERT("xsmp_lobby_desert", World.Environment.NORMAL, MenuScene.Theme.DESERT),
        ICE("xsmp_lobby_ice", World.Environment.NORMAL, MenuScene.Theme.ICE),
        CHERRY("xsmp_lobby_cherry", World.Environment.NORMAL, MenuScene.Theme.CHERRY),
        OCEAN("xsmp_lobby_ocean", World.Environment.NORMAL, MenuScene.Theme.OCEAN);

        final String world;
        final World.Environment environment;
        public final MenuScene.Theme theme;

        Scene(String world, World.Environment environment, MenuScene.Theme theme) {
            this.world = world;
            this.environment = environment;
            this.theme = theme;
        }

        String worldName() {
            return VoidWorlds.name(world, SERIES);
        }
    }

    /**
     * Loin du centre (dans l'End, le centre a le portail et le dragon), et chaque joueur à 512 blocs du suivant. Pas à
     * 4096, l'ancienne place : d'anciennes versions y ont laissé du terrain naturel, où l'on se retrouvait dans un mur.
     */
    private static final int ORIGIN = 40960;
    private static final int SPACING = 512;
    private static final double Y = 100;
    /** Commandes permises à tous au lobby ; les autres (celles du SMP) sont réservées aux admins. */
    private static final Set<String> ALLOWED = Set.of("msg", "tell", "w", "m", "r", "reply", "ami", "amis", "friend", "friends",
            "ignore", "ignorer", "lobby", "hub", "serveur", "serveurs", "smp", "server", "servers", "reglement", "help", "list",
            "duel", "duels", "defi", "defier", "1v1", "quitter", "menu", "donjon", "donjons", "dungeon", "minijeux", "minijeu", "mj",
            "candidature", "cand", "apply");

    /**
     * Série des mondes du lobby (voir {@link VoidWorlds}) : toujours créés vides depuis la 2.1.2. Ceux d'avant, sans
     * numéro, ont pu garder du terrain naturel : ils ne servent plus.
     */
    private static final int SERIES = 2;

    private final XSMPPlugin plugin;
    private final Map<UUID, Scene> scenes = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> slots = new ConcurrentHashMap<>();
    private final Set<UUID> packReady = ConcurrentHashMap.newKeySet();
    private BukkitTask task;
    private BukkitTask hush;
    /** Arrivés d'un autre monde (après un duel) : le menu attend que leur jeu ait chargé le décor. */
    private final Map<UUID, Long> loading = new ConcurrentHashMap<>();

    public Lobby(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        if (Bukkit.hasWhitelist()) {
            // Tout le monde entre au lobby ; c'est le SMP qui trie (candidatures, horaires, bans)
            Bukkit.setWhitelist(false);
            plugin.getLogger().info("Lobby : whitelist de Minecraft coupée (white-list=false), tout le monde doit pouvoir entrer au lobby.");
        }
        java.util.List<String> bases = java.util.Arrays.stream(Scene.values()).map(s -> s.world).toList();
        for (Scene s : Scene.values()) {
            setup(world(s), s);
        }
        VoidWorlds.retire(plugin, bases, SERIES, name -> {
        });
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 40L, 20L);
        hush = Bukkit.getScheduler().runTaskTimer(plugin, this::hush, 20L, 2L);
        for (Player p : Bukkit.getOnlinePlayers()) {
            arrive(p, true);
        }
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
        }
        if (hush != null) {
            hush.cancel();
        }
    }

    /**
     * Pas de bruits de créatures dans les décors : les sons d'ambiance des biomes (gémissements du Nether, bruits de
     * grotte) sont coupés dès qu'ils commencent. Les sons du décor, eux, ne passent pas par cette catégorie.
     */
    private void hush() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!busy(p) && scenes.containsKey(p.getUniqueId())) {
                p.stopSound(SoundCategory.AMBIENT);
            }
        }
    }

    // ───────────────────────────── Mondes ─────────────────────────────

    private World world(Scene s) {
        World w = Bukkit.getWorld(s.worldName());
        if (w == null) {
            w = new WorldCreator(s.worldName()).generator(new VoidGenerator()).environment(s.environment).generateStructures(false).createWorld();
            if (w == null) {
                return Bukkit.getWorlds().getFirst();
            }
        }
        return w;
    }

    /** Réglages du décor : rien ne pousse, ne tombe ni ne meurt, et l'heure est figée. */
    private static void setup(World w, Scene s) {
        w.setDifficulty(Difficulty.PEACEFUL);
        w.setSpawnLocation(new Location(w, ORIGIN + 0.5, Y, ORIGIN + 0.5));
        w.setAutoSave(true); // sans enregistrement, le jeu ne décharge jamais un tronçon : la mémoire se remplit
        w.setGameRule(GameRules.ADVANCE_TIME, false);
        w.setGameRule(GameRules.ADVANCE_WEATHER, false);
        w.setGameRule(GameRules.SPAWN_MOBS, false);
        w.setGameRule(GameRules.SPAWN_MONSTERS, false);
        w.setGameRule(GameRules.FALL_DAMAGE, false);
        w.setGameRule(GameRules.SHOW_DEATH_MESSAGES, false);
        w.setGameRule(GameRules.SHOW_ADVANCEMENT_MESSAGES, false);
        w.setGameRule(GameRules.LOCATOR_BAR, false);
        try {
            w.setTime(s == Scene.CAVE || s == Scene.DEEP_DARK ? 18000 : 6000);
        } catch (IllegalArgumentException ignored) {
            // Nether et End n'ont pas d'horloge depuis la 26.x : rien à régler
        }
        w.setStorm(false);
    }

    /** Une place libre, loin de tous les autres joueurs du lobby. */
    private int freeSlot() {
        Set<Integer> used = Set.copyOf(slots.values());
        for (int i = 0; ; i++) {
            if (!used.contains(i)) {
                return i;
            }
        }
    }

    private Location spot(Scene s, int slot) {
        return new Location(world(s), ORIGIN + slot * SPACING + 0.5, Y, ORIGIN + 0.5, ThreadLocalRandom.current().nextInt(4) * 90f, 0);
    }

    // ───────────────────────────── Arrivée ─────────────────────────────

    /** Il apparaît directement à sa place dans le décor tiré au sort (pas de détour par le monde principal). */
    @EventHandler
    public void onSpawnLocation(AsyncPlayerSpawnLocationEvent event) {
        UUID id = event.getConnection().getProfile().getId();
        if (id == null) {
            return;
        }
        Scene[] all = Scene.values();
        Scene s = all[ThreadLocalRandom.current().nextInt(all.length)];
        scenes.put(id, s);
        int slot;
        synchronized (slots) {
            slot = freeSlot();
            slots.put(id, slot);
        }
        Location at = spot(s, slot);
        if (at.getWorld() != null) {
            event.setSpawnLocation(at);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoin(PlayerJoinEvent event) {
        arrive(event.getPlayer(), false);
    }

    private void arrive(Player p, boolean reload) {
        UUID id = p.getUniqueId();
        Scene s = scenes.computeIfAbsent(id, k -> Scene.values()[ThreadLocalRandom.current().nextInt(Scene.values().length)]);
        if (!slots.containsKey(id)) {
            synchronized (slots) {
                slots.put(id, freeSlot());
            }
        }
        Location at = spot(s, slots.get(id));
        if (!p.getWorld().equals(at.getWorld())) {
            // Le menu s'ouvrira quand son jeu aura chargé le décor (sinon la grotte se dessine dans le vide)
            loading.put(id, System.currentTimeMillis());
            p.teleport(at);
        } else if (p.getLocation().distanceSquared(at) > 4) {
            p.teleport(at);
        }
        p.setGameMode(GameMode.ADVENTURE);
        p.getInventory().clear();
        p.setHealth(p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH) == null ? 20 : p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue());
        p.setFoodLevel(20);
        p.setFireTicks(0);
        p.getActivePotionEffects().forEach(e -> p.removePotionEffect(e.getType()));
        p.setAllowFlight(true);
        p.setFlying(true); // en l'air dans le vide, sans tomber : le menu s'ouvre « posé »
        p.setFlySpeed(0f);
        if (reload) {
            packReady.add(id);
        }
        // Le menu s'ouvre quand le pack de ressources est chargé (la flèche et les icônes en viennent), 8 s au plus
        Bukkit.getScheduler().runTaskLater(plugin, () -> open(p), reload ? 5L : 160L);
    }

    @EventHandler
    public void onPack(PlayerResourcePackStatusEvent event) {
        if (event.getStatus() == PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED
                || event.getStatus() == PlayerResourcePackStatusEvent.Status.DECLINED
                || event.getStatus() == PlayerResourcePackStatusEvent.Status.FAILED_DOWNLOAD) {
            Player p = event.getPlayer();
            if (packReady.add(p.getUniqueId())) {
                Bukkit.getScheduler().runTaskLater(plugin, () -> open(p), 10L);
            }
        }
    }

    @EventHandler
    public void onLoaded(io.papermc.paper.event.player.PlayerClientLoadedWorldEvent event) {
        Player p = event.getPlayer();
        if (loading.remove(p.getUniqueId()) != null) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> open(p), 3L);
        }
    }

    /** Ouvre le menu du lobby s'il ne l'est pas déjà. */
    public void open(Player p) {
        if (!p.isOnline() || plugin.worldMenus().isOpen(p) || busy(p)) {
            return;
        }
        Long since = loading.get(p.getUniqueId());
        if (since != null) {
            if (System.currentTimeMillis() - since < 6000) {
                return;
            }
            loading.remove(p.getUniqueId());
        }
        if (!surrounded(p)) {
            return;
        }
        Scene s = scenes.getOrDefault(p.getUniqueId(), Scene.CAVE);
        Integer slot = slots.get(p.getUniqueId());
        // Toujours à sa place dans son décor (jamais dans une arène ou ailleurs)
        if (slot == null || !p.getWorld().getName().equals(s.worldName()) || p.getLocation().distanceSquared(spot(s, slot)) > 9) {
            arrive(p, true);
            return;
        }
        // Juste après un duel (ou un duel qui se prépare) : directement sur l'onglet Duels
        var d = plugin.duels();
        boolean duels = d != null && (d.result(p.getUniqueId()) != null || d.match(p.getUniqueId()) != null);
        String error = plugin.worldMenus().openLobby(p, s.theme, duels);
        if (error != null) {
            plugin.getLogger().fine("Menu du lobby pour " + p.getName() + " : " + error);
        } else if (welcomed.add(p.getUniqueId())) {
            welcome(p, s.theme.arrival);
        }
    }

    /** Depuis quand on attend les tronçons autour de lui. */
    private final Map<UUID, Long> waiting = new ConcurrentHashMap<>();

    /**
     * Son jeu a-t-il reçu tout ce qui entoure le menu ? Sinon il ignorerait le décor (des blocs montrés à lui seul) et la
     * caméra : il resterait dans le vide. On réessaie tout seul, 8 s au plus.
     */
    private boolean surrounded(Player p) {
        UUID id = p.getUniqueId();
        int cx = p.getLocation().getBlockX() >> 4;
        int cz = p.getLocation().getBlockZ() >> 4;
        for (int x = cx - 2; x <= cx + 2; x++) {
            for (int z = cz - 2; z <= cz + 2; z++) {
                if (!p.isChunkSent(org.bukkit.Chunk.getChunkKey(x, z))) {
                    long now = System.currentTimeMillis();
                    if (now - waiting.computeIfAbsent(id, k -> now) < 8000) {
                        Bukkit.getScheduler().runTaskLater(plugin, () -> open(p), 2L);
                        return false;
                    }
                }
            }
        }
        waiting.remove(id);
        return true;
    }

    /** Joueurs qui ont déjà eu le son d'arrivée depuis leur connexion. */
    private final Set<UUID> welcomed = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Petit son d'arrivée, propre au décor (après l'ouverture du menu, quand la caméra est en place). */
    private void welcome(Player p, MenuScene.Theme.Arrival a) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) {
                p.playSound(p, a.first(), a.firstVolume(), a.firstPitch());
            }
        }, 8L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) {
                p.playSound(p, a.second(), a.secondVolume(), a.secondPitch());
            }
        }, 20L);
    }

    /** Joueur occupé ailleurs que dans le menu (arène, spectateur, éditeur de kit). */
    public boolean busy(Player p) {
        return plugin.duels() != null && plugin.duels().busy(p);
    }

    /** Retour à sa place dans son décor (après un duel, l'éditeur de kit...), menu rouvert. */
    public void comeBack(Player p) {
        comeBack(p, false);
    }

    /** {@code dark} : l'écran reste noir pendant le voyage, puis la caméra descend jusqu'au menu. */
    public void comeBack(Player p, boolean dark) {
        arrive(p, true);
        if (dark) {
            plugin.worldMenus().blackout(p);
        }
    }

    /** Menu fermé pour une fenêtre (la mise d'un duel) : il reste à sa place, immobile dans le vide, sur fond noir. */
    public void hold(Player p) {
        Location at = spot(scenes.getOrDefault(p.getUniqueId(), Scene.CAVE), slots.getOrDefault(p.getUniqueId(), 0));
        plugin.worldMenus().leaveInPlace(p);
        p.teleport(at);
        p.setGameMode(GameMode.ADVENTURE);
        p.setVelocity(new org.bukkit.util.Vector());
        p.setAllowFlight(true);
        p.setFlying(true);
        p.setFlySpeed(0f);
        p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.BLINDNESS,
                org.bukkit.potion.PotionEffect.INFINITE_DURATION, 0, true, false, false)); // retiré par arrive()
    }

    /** Le menu du lobby ne se ferme pas (sauf pour aller jouer). */
    public boolean locked(Player p) {
        return !busy(p);
    }

    /** Toutes les secondes : un joueur du lobby sans menu (erreur, téléportation...) le retrouve. */
    private void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!busy(p) && !plugin.worldMenus().isOpen(p) && packReady.contains(p.getUniqueId())) {
                if (!p.isFlying()) {
                    p.setAllowFlight(true);
                    p.setFlying(true);
                }
                open(p);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        scenes.remove(id);
        slots.remove(id);
        loading.remove(id);
        waiting.remove(id);
        packReady.remove(id);
        welcomed.remove(id);
    }

    // ───────────────────────────── Rien ne s'abîme ─────────────────────────────

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player p && (!busy(p) || plugin.stakes() != null && plugin.stakes().trading(p))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFood(FoodLevelChangeEvent event) {
        event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        // En duel (UHC, crystal...) : ce sont les règles des duels qui décident
        if (!event.getPlayer().hasPermission(Perms.ADMIN) && !busy(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (!event.getPlayer().hasPermission(Perms.ADMIN) && !busy(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onWeather(WeatherChangeEvent event) {
        if (event.toWeatherState()) {
            event.setCancelled(true);
        }
    }

    /** Les commandes du SMP (homes, claims...) n'ont pas de sens ici : réservées aux admins. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player p = event.getPlayer();
        if (p.hasPermission(Perms.ADMIN) || p.isOp()) {
            return;
        }
        String label = event.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        int colon = label.indexOf(':');
        if (colon >= 0) {
            label = label.substring(colon + 1);
        }
        if (!ALLOWED.contains(label)) {
            event.setCancelled(true);
            Text.send(p, "<prefix><gray>Cette commande ne marche que sur le SMP. Va dans l'onglet <white>Jouer</white> du menu pour t'y rendre.");
        }
    }

    /** Pour les tests : le décor d'un joueur. */
    public Scene scene(Player p) {
        return scenes.get(p.getUniqueId());
    }

    @SuppressWarnings("unused")
    private static Random random() {
        return ThreadLocalRandom.current();
    }
}
