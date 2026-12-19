package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.BossBars;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Raid;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.boss.BossBar;
import org.bukkit.boss.DragonBattle;
import org.bukkit.entity.Boss;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.UUID;

/**
 * Ouvre, fait vivre et ferme les menus plein écran ({@link WorldMenu}).
 * <p>
 * À l'ouverture, le joueur s'assoit sur un siège invisible, là où il est (il ne peut plus bouger, et son client
 * envoie les mouvements de sa souris), et sa vue passe sur une caméra fixe à hauteur de ses yeux : plus de barre
 * d'objets, de cœurs ni de main, seulement le menu sur le monde. Il garde son mode de jeu : un coup reçu ferme le
 * menu. S'accroupir ou « Fermer » le referme aussi, et le joueur retrouve sa place et son regard. Les barres de boss
 * (quiz, redémarrage, rituel, Wither, dragon, raids) sont cachées le temps du menu.
 */
public final class WorldMenus implements Listener {

    static final List<Double> SPEEDS = List.of(0.5, 0.75, 1.0, 1.25, 1.5, 2.0, 2.5);

    /** {@code gameBars} : barres du jeu cachées pendant le menu, avec le boss à qui elles appartiennent (null : raid, dragon). */
    private record Open(WorldMenu menu, Display seat, Display camera, Location back, Map<BossBar, Entity> gameBars) {
    }

    private final XSMPPlugin plugin;
    private final NamespacedKey tag;
    private final NamespacedKey sizeKey;
    private final NamespacedKey speedKey;
    private final Map<UUID, Open> open = new HashMap<>();
    private final Map<UUID, Long> lastHurt = new HashMap<>();
    private BukkitTask task;
    private boolean busy;
    private int ticks;

    public WorldMenus(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.tag = new NamespacedKey(plugin, "world_menu");
        this.sizeKey = new NamespacedKey(plugin, "menu_scale");
        this.speedKey = new NamespacedKey(plugin, "menu_speed");
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    public void shutdown() {
        for (UUID id : List.copyOf(open.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                close(p, false, true);
            }
        }
        open.clear();
        if (task != null) {
            task.cancel();
        }
    }

    public boolean isOpen(Player p) {
        return open.containsKey(p.getUniqueId());
    }

    // ───────────────────────────── Ouverture ─────────────────────────────

    /** Ouvre le menu sur cet onglet (ou y passe s'il est déjà ouvert). Renvoie la raison si ce n'est pas possible ici. */
    String open(Player p, WorldHub.Tab tab) {
        Open current = open.get(p.getUniqueId());
        if (current != null) {
            if (current.menu instanceof WorldHub hub) {
                hub.show(tab);
            }
            return null;
        }
        if (p.isInsideVehicle() || p.isGliding() || p.isSwimming() || p.isSleeping() || p.isDead() || p.isInLava()
                || (!((Entity) p).isOnGround() && !p.isFlying())) {
            return "Pose-toi d'abord au sol.";
        }
        Long hurt = lastHurt.get(p.getUniqueId());
        if (hurt != null && System.currentTimeMillis() - hurt < 5000) {
            return "Tu viens de prendre un coup : attends quelques secondes.";
        }
        Double saved = p.getPersistentDataContainer().get(sizeKey, PersistentDataType.DOUBLE);
        double size = saved == null ? 1.0 : saved;
        // Orientation arrondie au cran que le jeu transmet aux clients (360/256 °) : sinon la caméra et les éléments
        // tout juste créés (un onglet changé) n'ont pas tout à fait la même, et le menu paraît incliné ou décalé
        float yaw = Math.round(p.getLocation().getYaw() * 256f / 360f) * (360f / 256f);
        Location eye = p.getEyeLocation();
        eye.setPitch(0);
        eye.setYaw(yaw);
        double room = WorldMenu.room(eye, size);
        if (room <= 0 && size > 1) {
            size = 1;
            room = WorldMenu.room(eye, size);
        }
        if (room <= 0) {
            return "Il faut un peu de place devant toi.";
        }
        Screen.closeFor(p);
        Location back = p.getLocation();
        // Regard remis à l'horizontale : la souris a autant de marge vers le haut que vers le bas
        Location flat = back.clone();
        flat.setPitch(0);
        flat.setYaw(yaw);
        busy = true;
        try {
            p.teleport(flat);
        } finally {
            busy = false;
        }

        // Siège invisible là où il est, caméra fixe à hauteur des yeux
        ItemDisplay seat = p.getWorld().spawn(flat.clone(), ItemDisplay.class, d -> prepare(d, p));
        p.showEntity(plugin, seat);
        busy = true;
        boolean seated;
        try {
            seated = seat.addPassenger(p);
        } finally {
            busy = false;
        }
        if (!seated) {
            seat.remove();
            return "Impossible de t'installer ici.";
        }
        ItemDisplay camera = p.getWorld().spawn(eye, ItemDisplay.class, d -> prepare(d, p));
        p.showEntity(plugin, camera);

        WorldHub hub = new WorldHub(plugin, p, tag, eye, room, size, setting(p, speedKey, 1.0), saved == null, tab);
        Open session = new Open(hub, seat, camera, back, new HashMap<>());
        open.put(p.getUniqueId(), session);
        hub.render();
        BossBars.mute(p, true);
        hideGameBars(p, session, true);
        // Mains vides et bras invisible (chez lui seulement) : plus de main ni d'objet en train d'être utilisé
        p.clearActiveItem();
        Camera.hideHands(p, true);
        p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f, 1.4f);
        // Le client doit connaître la caméra avant qu'on la lui donne
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Open o = open.get(p.getUniqueId());
            if (o != null && o.camera == camera && p.isOnline() && !Camera.set(p, camera)) {
                close(p, false, false);
                Text.send(p, "<prefix><red>Le menu plein écran ne marche pas sur ce serveur.");
            }
        }, 2L);
        return null;
    }

    private void prepare(Display d, Player viewer) {
        d.setVisibleByDefault(false);
        d.setPersistent(false);
        d.setTeleportDuration(0);
        d.getPersistentDataContainer().set(tag, PersistentDataType.BYTE, (byte) 1);
    }

    /** Ouvre le menu, ou à défaut le menu classique des paramètres (avec la raison dans la barre d'action). */
    public void openOrClassic(Player p, String tab) {
        WorldHub.Tab t = switch (tab == null ? "" : tab) {
            case "noel" -> WorldHub.Tab.CHRISTMAS;
            case "profil" -> WorldHub.Tab.PROFILE;
            case "amis" -> WorldHub.Tab.FRIENDS;
            case "inventaires", "profils" -> WorldHub.Tab.INVENTORIES;
            default -> WorldHub.Tab.SETTINGS;
        };
        String refused = open(p, t);
        if (refused != null) {
            if (t == WorldHub.Tab.INVENTORIES) {
                new ProfilesMenu(plugin, p).open();
            } else {
                new PlayerSettingsMenu(plugin, p, null).open();
            }
            p.sendActionBar(Text.mm("<gray>Nouveau menu : " + Text.escape(refused)));
        }
    }

    // ───────────────────────────── Saisie au clavier ─────────────────────────────

    /** Champ en cours de saisie : le prochain message de chat du joueur va au menu au lieu du chat. */
    private final Map<UUID, Consumer<String>> typing = new ConcurrentHashMap<>();

    /** Le prochain message de chat de ce joueur ira à {@code onText} (null : plus de saisie). */
    void type(Player p, Consumer<String> onText) {
        if (onText == null) {
            typing.remove(p.getUniqueId());
        } else {
            typing.put(p.getUniqueId(), onText);
        }
    }

    boolean typing(Player p) {
        return typing.containsKey(p.getUniqueId());
    }

    /** Avant tout le reste (Discord, vocabulaire, mentions) : le texte tapé pour le menu ne part pas dans le chat. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Consumer<String> onText = typing.get(id);
        if (onText == null) {
            return;
        }
        event.setCancelled(true);
        String text = PlainTextComponentSerializer.plainText().serialize(event.originalMessage()).strip();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (typing.remove(id, onText) && open.containsKey(id)) {
                onText.accept(text);
            }
        });
    }

    /** Ouvre l'onglet Amis ; faux si le menu ne peut pas s'ouvrir ici (la raison est dans la barre d'action). */
    public boolean openFriends(Player p) {
        String refused = open(p, WorldHub.Tab.FRIENDS);
        if (refused != null) {
            p.sendActionBar(Text.mm("<gray>Menu des amis : " + Text.escape(refused)));
            return false;
        }
        return true;
    }

    // ───────────────────────────── Fermeture ─────────────────────────────

    public void close(Player p) {
        close(p, true, false, true);
    }

    private void close(Player p, boolean sound, boolean now) {
        close(p, sound, now, true);
    }

    /**
     * {@code now} : tout remettre tout de suite (arrêt du plugin, déconnexion), sans attendre le client.
     * {@code place} : remettre le joueur à sa place et dans sa direction d'avant (pas après un coup : ça annulerait le recul).
     */
    private void close(Player p, boolean sound, boolean now, boolean place) {
        Open o = open.remove(p.getUniqueId());
        typing.remove(p.getUniqueId());
        if (o == null) {
            return;
        }
        Camera.hideHands(p, false);
        Camera.set(p, p);
        BossBars.mute(p, false);
        showGameBars(p, o);
        busy = true;
        try {
            p.leaveVehicle();
        } finally {
            busy = false;
        }
        o.menu.clear();
        o.seat.remove();
        o.camera.remove();
        if (sound) {
            p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_STEP, 0.8f, 0.8f);
        }
        if (!place) {
            return;
        }
        // Remis à sa place et dans sa direction d'avant (le temps que le client soit descendu du siège)
        Runnable restore = () -> {
            if (p.isOnline() && !p.isDead() && p.getWorld().equals(o.back.getWorld())
                    && p.getLocation().distanceSquared(o.back) < 4) {
                busy = true;
                try {
                    p.teleport(o.back);
                } finally {
                    busy = false;
                }
            }
        };
        if (now) {
            restore.run();
        } else {
            Bukkit.getScheduler().runTaskLater(plugin, restore, 2L);
        }
    }

    private void tick() {
        ticks++;
        if (open.isEmpty()) {
            return;
        }
        for (UUID id : List.copyOf(open.keySet())) {
            Player p = Bukkit.getPlayer(id);
            Open o = open.get(id);
            if (p == null || !p.isOnline()) {
                open.remove(id);
                BossBars.forget(id);
                o.menu.clear();
                o.seat.remove();
                o.camera.remove();
                continue;
            }
            if (!o.seat.isValid() || !o.seat.getPassengers().contains(p)) {
                close(p);
                continue;
            }
            if (ticks % 20 == 0) {
                Camera.hideHands(p, true); // un objet ramassé ou changé réapparaîtrait sinon
            }
            hideGameBars(p, o, ticks % 10 == 0);
            o.menu.tick();
        }
    }

    // ───────────────────────────── Barres de boss du jeu ─────────────────────────────

    /**
     * Retire le joueur des barres du dragon et des raids (le jeu l'y remet chaque seconde, d'où chaque tick) et, si
     * {@code bosses}, de celles des boss proches (Wither : posée une seule fois, quand il arrive à portée).
     */
    private void hideGameBars(Player p, Open o, boolean bosses) {
        World world = p.getWorld();
        List<BossBar> bars = new ArrayList<>();
        DragonBattle battle = world.getEnderDragonBattle();
        if (battle != null) {
            bars.add(battle.getBossBar());
        }
        for (Raid raid : world.getRaids()) {
            bars.add(raid.getBossBar());
        }
        for (BossBar bar : bars) {
            if (bar != null && bar.getPlayers().contains(p)) {
                bar.removePlayer(p);
                o.gameBars.putIfAbsent(bar, null);
            }
        }
        if (bosses) {
            for (Boss boss : world.getEntitiesByClass(Boss.class)) {
                BossBar bar = boss.getBossBar();
                if (bar != null && bar.getPlayers().contains(p)) {
                    bar.removePlayer(p);
                    o.gameBars.put(bar, boss);
                }
            }
        }
    }

    /** Remet les barres des boss encore là (celles du dragon et des raids, le jeu les remet tout seul). */
    private void showGameBars(Player p, Open o) {
        o.gameBars.forEach((bar, boss) -> {
            if (boss != null && boss.isValid() && boss.getTrackedBy().contains(p)) {
                bar.addPlayer(p);
            }
        });
        o.gameBars.clear();
    }

    // ───────────────────────────── Réglages du joueur ─────────────────────────────

    private double setting(Player p, NamespacedKey key, double def) {
        Double v = p.getPersistentDataContainer().get(key, PersistentDataType.DOUBLE);
        return v == null ? def : v;
    }

    /** Vitesse suivante (+1) ou précédente (-1) du curseur, gardée pour le joueur. Renvoie la nouvelle vitesse. */
    double stepSpeed(Player p, int direction) {
        Open o = open.get(p.getUniqueId());
        if (o == null) {
            return 1;
        }
        int i = 0;
        for (int j = 0; j < SPEEDS.size(); j++) {
            if (Math.abs(SPEEDS.get(j) - o.menu.speed()) < 1e-6) {
                i = j;
            }
        }
        double next = SPEEDS.get(Math.max(0, Math.min(SPEEDS.size() - 1, i + direction)));
        p.getPersistentDataContainer().set(speedKey, PersistentDataType.DOUBLE, next);
        o.menu.setSpeed(next);
        return next;
    }

    // ───────────────────────────── Clics et touches ─────────────────────────────

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSwing(io.papermc.paper.event.player.PlayerArmSwingEvent event) {
        Open o = open.get(event.getPlayer().getUniqueId());
        if (o != null && event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND) {
            o.menu.click();
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        Open o = open.get(event.getPlayer().getUniqueId());
        if (o == null) {
            return;
        }
        event.setCancelled(true);
        if (event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK) {
            o.menu.click();
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Open o = open.get(event.getPlayer().getUniqueId());
        if (o != null) {
            event.setCancelled(true);
            o.menu.click();
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHit(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player p && isOpen(p)) {
            event.setCancelled(true);
        }
    }

    /**
     * Un coup reçu ferme le menu (il ne protège de rien) et empêche de le rouvrir quelques secondes. Le joueur n'est pas
     * remis à sa place : le recul du coup s'applique comme d'habitude.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player p) {
            lastHurt.put(p.getUniqueId(), System.currentTimeMillis());
            if (isOpen(p)) {
                close(p, true, false, false);
            }
        }
    }

    /** S'accroupir = descendre du siège : on referme le menu proprement à la place. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDismount(EntityDismountEvent event) {
        if (busy || !(event.getEntity() instanceof Player p) || !isOpen(p)) {
            return;
        }
        event.setCancelled(true);
        Bukkit.getScheduler().runTask(plugin, () -> close(p));
    }

    @EventHandler
    public void onSneak(PlayerToggleSneakEvent event) {
        if (event.isSneaking() && isOpen(event.getPlayer())) {
            close(event.getPlayer());
        }
    }

    /** Molette : onglet précédent / suivant (la case de la barre ne bouge pas). */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onScroll(PlayerItemHeldEvent event) {
        Open o = open.get(event.getPlayer().getUniqueId());
        if (o == null) {
            return;
        }
        event.setCancelled(true);
        int diff = Math.floorMod(event.getNewSlot() - event.getPreviousSlot(), 9);
        if (diff == 1) {
            o.menu.wheel(1);
        } else if (diff == 8) {
            o.menu.wheel(-1);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent event) {
        if (isOpen(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        if (isOpen(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (!busy && isOpen(event.getPlayer())) {
            close(event.getPlayer(), false, true);
        }
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent event) {
        close(event.getPlayer(), false, true);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        close(event.getPlayer(), false, true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        typing.remove(event.getPlayer().getUniqueId());
        close(event.getPlayer(), false, true);
        lastHurt.remove(event.getPlayer().getUniqueId());
        BossBars.forget(event.getPlayer().getUniqueId());
    }

    /** Entités d'un menu restées dans un chunk (normalement jamais sauvegardées) : supprimées au chargement. */
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity e : event.getEntities()) {
            if (e.getPersistentDataContainer().has(tag)) {
                e.remove();
            }
        }
    }
}
