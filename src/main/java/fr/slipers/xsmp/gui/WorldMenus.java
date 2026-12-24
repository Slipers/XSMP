package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.PlayerSettings;
import fr.slipers.xsmp.util.BossBars;
import fr.slipers.xsmp.util.Text;
import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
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
import org.bukkit.entity.TextDisplay;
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
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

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

    static final List<Double> SPEEDS = List.of(0.25, 0.35, 0.5, 0.75, 1.0, 1.25, 1.5, 2.0, 2.5);

    // ───────────────────────────── Animation d'entrée ─────────────────────────────

    /** Animation d'entrée en cours, par joueur. */
    private final Map<UUID, Intro> intros = new HashMap<>();
    /** Menus ouverts dont le joueur n'est pas encore installé sur le siège (les premiers ticks). */
    private final java.util.Set<UUID> settling = new java.util.HashSet<>();

    /**
     * Animation d'entrée : la caméra glisse jusqu'aux yeux du menu dans la grotte (elle s'enfonce, puis file vers le
     * menu), le regard plongeant un peu puis se posant sur le menu ; départ et arrivée sans à-coup.
     */
    private static final class Intro {
        private final Vector start;
        private final float startYaw;
        private final float startPitch;
        private final Vector end;
        private final float yaw;
        private final int duration;
        /** Regard un peu plongé pendant la glissade, vers le tunnel. */
        private final float dip;
        private int tick;

        Intro(Location start, Location end, float yaw, int duration, float dip) {
            this.start = start.toVector();
            this.startYaw = start.getYaw();
            this.startPitch = start.getPitch();
            this.end = end.toVector();
            this.yaw = yaw;
            this.duration = duration;
            this.dip = dip;
        }

        private static double smooth(double t) {
            return 0.5 - 0.5 * Math.cos(Math.PI * Math.max(0, Math.min(1, t)));
        }

        private static float wrap(float angle) {
            float a = angle % 360f;
            if (a >= 180f) {
                a -= 360f;
            } else if (a < -180f) {
                a += 360f;
            }
            return a;
        }

        /** Position de la caméra au prochain tick (null : l'animation est finie, dernière position comprise). */
        Location next(World world) {
            tick++;
            double t = Math.min(1, tick / (double) duration);
            if (t >= 1) {
                return new Location(world, end.getX(), end.getY(), end.getZ(), yaw, 0);
            }
            Vector pos = LushCave.slide(start, end, t);
            double w = smooth(t / 0.7);
            float yawNow = startYaw + (float) (wrap(yaw - startYaw) * w);
            float pitchNow = (float) (startPitch * (1 - w) + dip * Math.sin(Math.PI * LushCave.down(t)));
            return new Location(world, pos.getX(), pos.getY(), pos.getZ(), yawNow, pitchNow);
        }

        boolean done() {
            return tick >= duration;
        }
    }

    /**
     * {@code gameBars} : barres du jeu cachées pendant le menu, avec le boss à qui elles appartiennent (null : raid,
     * dragon) ; {@code curtain} : rideau du fondu au noir (null si la caméra part de ses yeux) ; {@code animate} :
     * descente animée dans la grotte (réglage du joueur) ; {@code dark} : il arrive d'un duel, l'écran déjà noir, et la
     * caméra prend son temps pour descendre jusqu'au menu.
     */
    private record Open(WorldMenu menu, Display seat, Display camera, Location back, Map<BossBar, Entity> gameBars,
                        LushCave cave, TextDisplay curtain, boolean animate, boolean dark) {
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
        this.sizeKey = new NamespacedKey(plugin, "menu_size");
        this.speedKey = new NamespacedKey(plugin, "menu_speed");
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        if (plugin.cosmetics() != null) {
            // Solde ou cosmétiques changés (gain, achat, admin) : l'onglet Cosmétiques se met à jour
            plugin.cosmetics().onChange(id -> {
                Player p = Bukkit.getPlayer(id);
                Open o = p == null ? null : open.get(id);
                if (o != null && o.menu instanceof WorldHub hub && hub.showing(WorldHub.Tab.COSMETICS) && !settling.contains(id)) {
                    hub.render();
                }
            });
        }
    }

    /** Fin du tick : les changements de menu groupés partent d'un coup (voir Camera.bundleTick). */
    @EventHandler
    public void onTickEnd(ServerTickEndEvent event) {
        Camera.endBundles();
    }

    public void shutdown() {
        Camera.endBundles();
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
        return open(p, tab, plugin.settings().get(p, PlayerSettings.Setting.MENU_DESERT) ? MenuScene.Theme.DESERT : MenuScene.Theme.LUSH);
    }

    /** Menu du lobby (onglet Jouer), dans le décor tiré au sort à la connexion. Renvoie la raison si impossible. */
    public String openLobby(Player p, MenuScene.Theme theme) {
        return open(p, WorldHub.Tab.PLAY, theme);
    }

    /** Menu du lobby, sur l'onglet Duels si {@code duels} (retour d'un duel, duel qui se prépare). */
    public String openLobby(Player p, MenuScene.Theme theme, boolean duels) {
        return open(p, WorldHub.Tab.PLAY, theme); // les duels (compte à rebours, résultat) s'affichent dans Jouer
    }

    /** Redessine Jouer ou le classement s'il est affiché (défi reçu, file, compte à rebours...). */
    public void refreshDuels(Player p) {
        Open o = open.get(p.getUniqueId());
        if (o != null && o.menu instanceof WorldHub hub && (hub.showing(WorldHub.Tab.PLAY) || hub.showing(WorldHub.Tab.DUELS))
                && !settling.contains(p.getUniqueId())) {
            hub.render();
        }
    }

    /** Passe le menu ouvert sur Jouer (le duel se prépare : compte à rebours). */
    public void showDuels(Player p) {
        Open o = open.get(p.getUniqueId());
        if (o != null && o.menu instanceof WorldHub hub) {
            if (hub.showing(WorldHub.Tab.PLAY)) {
                hub.render();
            } else {
                hub.show(WorldHub.Tab.PLAY);
            }
        }
    }

    /** Au lobby, le menu ne se ferme pas (sauf pour aller jouer : voir {@link #forceClose}). */
    private boolean locked(Player p) {
        return plugin.lobby() != null && plugin.lobby().locked(p);
    }

    /** Départ en duel : la caméra du menu recule et monte, l'écran passe au noir (la suite se passe dans l'arène). */
    private record Depart(Location from, Vector back, TextDisplay curtain, int total, int[] step) {
    }

    private final Map<UUID, Depart> departs = new HashMap<>();

    /**
     * Fin du compte à rebours d'un duel : pendant {@code ticks}, la caméra s'éloigne du menu en reculant et en montant,
     * et l'écran passe au noir. Le menu est fermé ensuite par le départ vers l'arène (qui reprend sur un écran noir).
     */
    public void depart(Player p, int ticks) {
        Open o = open.get(p.getUniqueId());
        if (o == null || settling.contains(p.getUniqueId())) {
            return;
        }
        UUID id = p.getUniqueId();
        intros.remove(id);
        fades.remove(id);
        Location from = o.camera.getLocation();
        Vector back = from.getDirection().setY(0);
        if (back.lengthSquared() < 1e-4) {
            back = new Vector(0, 0, 1);
        }
        back.normalize().multiply(-3.4);
        TextDisplay c = curtain(p, from);
        o.camera.setTeleportDuration(2);
        c.setTeleportDuration(2);
        departs.put(id, new Depart(from, back, c, Math.max(4, ticks), new int[1]));
        p.playSound(p.getLocation(), Sound.ITEM_TRIDENT_RIPTIDE_1, 0.5f, 0.8f);
    }

    /** Finalement il ne part pas (partie annulée) : la caméra revient devant le menu et l'écran se rallume. */
    public void stay(Player p) {
        Depart d = departs.remove(p.getUniqueId());
        if (d == null) {
            return;
        }
        d.curtain().remove();
        Open o = open.get(p.getUniqueId());
        if (o != null) {
            o.camera.teleport(d.from());
        }
    }

    private void departStep(Player p, Open o, Depart d) {
        int t = ++d.step()[0];
        double u = Math.min(1, t / (double) d.total());
        double e = u * u * (3 - 2 * u);
        Location at = d.from().clone().add(d.back().clone().multiply(e)).add(0, 1.4 * e, 0);
        at.setPitch((float) (d.from().getPitch() + 14 * e));
        o.camera.teleport(at);
        if (d.curtain().isValid()) {
            d.curtain().teleport(curtainAt(at));
            int a = (int) Math.max(0, Math.min(255, (u - 0.3) / 0.6 * 255));
            d.curtain().setBackgroundColor(Color.fromARGB(a, 0, 0, 0));
        }
    }

    /** Écran gardé noir jusqu'à l'ouverture du menu (retour d'un duel). */
    private final Map<UUID, TextDisplay> blackouts = new HashMap<>();

    /** Joueurs aveuglés le temps d'un voyage (avant que le rideau et la caméra n'arrivent chez eux). */
    private final java.util.Set<UUID> veiled = new java.util.HashSet<>();

    private void unveil(Player p) {
        if (veiled.remove(p.getUniqueId())) {
            p.removePotionEffect(org.bukkit.potion.PotionEffectType.BLINDNESS);
        }
    }

    /** L'écran de ce joueur est noir là où il est ; le prochain menu s'ouvrira du noir, la caméra descendant jusqu'à lui. */
    public void blackout(Player p) {
        UUID id = p.getUniqueId();
        TextDisplay c = curtain(p, p.getEyeLocation());
        c.setBackgroundColor(Color.fromARGB(255, 0, 0, 0));
        Camera.hideHands(p, true);
        Camera.fakeSpectator(p, true);
        p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.BLINDNESS,
                org.bukkit.potion.PotionEffect.INFINITE_DURATION, 0, true, false, false));
        veiled.add(id);
        TextDisplay old = blackouts.put(id, c);
        if (old != null) {
            old.remove();
        }
        // Jamais coincé dans le noir si le menu ne s'ouvre pas
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (blackouts.remove(id, c)) {
                c.remove();
                if (p.isOnline()) {
                    unveil(p);
                    if (!open.containsKey(id)) {
                        Camera.hideHands(p, false);
                        Camera.fakeSpectator(p, false);
                    }
                }
            }
        }, 300L);
    }

    /** Ferme le menu même au lobby (départ en duel...). */
    public void forceClose(Player p) {
        close(p, true, false);
    }

    /** Pareil, mais sans le remettre à sa place d'avant : celui qui appelle l'envoie où il faut. */
    public void leaveInPlace(Player p) {
        close(p, true, false, false);
    }

    /** Où il est vraiment : menu ouvert, là où il était en l'ouvrant. */
    public Location home(Player p) {
        Open o = open.get(p.getUniqueId());
        return o == null ? p.getLocation() : o.back.clone();
    }

    private String open(Player p, WorldHub.Tab tab, MenuScene.Theme theme) {
        if (plugin.dungeons() != null && plugin.dungeons().busy(p)) {
            return plugin.dungeons().halls().in(p) ? "Passe d'abord le portail pour sortir." : "Pas pendant un donjon.";
        }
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
        if (plugin.combat() != null && plugin.combat().inCombat(p)) {
            return "Tu es en plein combat : attends encore " + plugin.combat().remaining(p) + " s.";
        }
        Double saved = p.getPersistentDataContainer().get(sizeKey, PersistentDataType.DOUBLE);
        double size = saved == null ? WorldMenu.BASE_SIZE : saved;
        // Orientation arrondie au cran que le jeu transmet aux clients (360/256 °) : sinon la caméra et les éléments
        // tout juste créés (un onglet changé) n'ont pas tout à fait la même, et le menu paraît incliné ou décalé
        float yaw = Math.round(p.getLocation().getYaw() * 256f / 360f) * (360f / 256f);
        Location eye = p.getEyeLocation();
        eye.setPitch(0);
        eye.setYaw(yaw);
        // Le menu s'ouvre au fond d'une grotte luxuriante (pour lui seul), creusée sous lui ; trop près du fond du
        // monde, tout autour de lui
        LushCave cave = LushCave.plan(eye, yaw, theme);
        Location menuEye = cave.eye();
        Screen.closeFor(p);
        Location back = p.getLocation();
        // Regard remis à l'horizontale (plus tard, caméra déjà en place) : la souris a autant de marge vers le haut
        // que vers le bas
        Location flat = back.clone();
        flat.setPitch(0);
        flat.setYaw(yaw);
        ItemDisplay seat = p.getWorld().spawn(flat.clone(), ItemDisplay.class, d -> prepare(d, p));
        p.showEntity(plugin, seat);
        // Caméra posée exactement sur son point de vue du moment : le passage à la caméra ne se voit pas
        ItemDisplay camera = p.getWorld().spawn(p.getEyeLocation(), ItemDisplay.class, d -> prepare(d, p));
        p.showEntity(plugin, camera);

        // Plus d'écran de calibrage imposé : la taille par défaut convient à la plupart (réglable dans Paramètres)
        WorldHub hub = new WorldHub(plugin, p, tag, menuEye, 1, size, setting(p, speedKey, 1.0), false, tab);
        hub.openSpace();
        // Grotte autour de lui : un rideau, transparent pour l'instant, pour le fondu au noir
        // Animation coupée dans ses paramètres : le menu s'ouvre directement dans la grotte
        boolean animate = plugin.settings().get(p, PlayerSettings.Setting.MENU_INTRO);
        TextDisplay black = blackouts.remove(p.getUniqueId());
        if (black != null && !black.isValid()) {
            // Posé à l'instant de son arrivée, il a pu disparaître pendant que la zone finissait de charger : un neuf
            black.remove();
            black = curtain(p, p.getEyeLocation());
            black.setBackgroundColor(Color.fromARGB(255, 0, 0, 0));
        }
        boolean dark = animate && black != null;
        TextDisplay curtain = dark ? black : cave.fromEyes() || !animate ? null : curtain(p, p.getEyeLocation());
        if (black != null && !dark) {
            black.remove();
        }
        Open session = new Open(hub, seat, camera, back, new HashMap<>(), cave, curtain, animate, dark);
        UUID id = p.getUniqueId();
        open.put(id, session);
        settling.add(id);
        if (cave.fromEyes() || !animate) {
            hub.render(); // sous terre, au bout du tunnel : il ne le verra qu'en y arrivant
        }
        BossBars.mute(p, true);
        hideGameBars(p, session, true);
        p.clearActiveItem();
        p.playSound(p.getLocation(), Sound.UI_TOAST_IN, 0.9f, 1.25f);
        // Un tick après : caméra recalée sur son regard (il a pu bouger la souris entre-temps)
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (open.get(id) == session && p.isOnline()) {
                camera.teleport(p.getEyeLocation());
                if (curtain != null) {
                    curtain.teleport(curtainAt(p.getEyeLocation()));
                }
            }
        }, 1L);
        // Deux ticks après (le client connaît la caméra) : on la lui donne, puis on l'installe
        Location end = menuEye;
        Bukkit.getScheduler().runTaskLater(plugin, () -> settle(p, session, flat, end, yaw), 2L);
        return null;
    }

    /**
     * Le client voit par la caméra, posée sur son point de vue : on l'installe alors sur le siège, regard à
     * l'horizontale (invisible pour lui). Au tick suivant (assis, donc il ne tombe pas), le sol s'ouvre sur le tunnel
     * et la caméra glisse jusqu'à la grotte ; s'il n'y a pas la place dessous, fondu au noir (voir fade).
     */
    private void settle(Player p, Open session, Location flat, Location end, float yaw) {
        UUID id = p.getUniqueId();
        if (open.get(id) != session || !p.isOnline()) {
            return;
        }
        Location start = session.camera.getLocation();
        // Mains vides, armure et bras invisibles (chez lui seulement) : rien devant la caméra
        Camera.hideHands(p, true);
        if (!Camera.set(p, session.camera)) {
            close(p, false, false);
            Text.send(p, "<prefix><red>Le menu plein écran ne marche pas sur ce serveur.");
            return;
        }
        unveil(p); // sa vue passe par la caméra : c'est le rideau qui fait le noir
        boolean seated;
        busy = true;
        try {
            p.teleport(flat);
            seated = session.seat.addPassenger(p);
        } finally {
            busy = false;
        }
        settling.remove(id);
        if (!seated) {
            close(p, false, false);
            Text.send(p, "<prefix><red>Impossible de t'installer ici.");
            return;
        }
        session.menu.resync();
        // Assis sur le siège, son jeu lui explique comment en descendre : on l'efface aussitôt
        for (long t : new long[]{1, 3}) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (open.get(id) == session && p.isOnline()) {
                    p.sendActionBar(Component.empty());
                }
            }, t);
        }
        // Plus de viseur ni de barre d'XP : son jeu le croit spectateur, et ses clics sont captés à l'arrivée
        // La flèche bouge dès qu'un mouvement de souris arrive, pas seulement au tick suivant
        java.util.concurrent.Executor main = Camera.mainThread();
        Runnable onLook = main == null ? null : () -> main.execute(() -> {
            if (open.get(id) == session && p.isOnline()) {
                session.menu.look(true);
            }
        });
        if (Camera.listen(p, () -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (open.get(id) == session && p.isOnline()) {
                session.menu.click();
            }
        }), onLook)) {
            Camera.fakeSpectator(p, true);
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (open.get(id) != session || !p.isOnline()) {
                return;
            }
            LushCave cave = session.cave;
            if (!session.animate) {
                // Sans animation : grotte construite, puis la caméra y saute d'un coup (le temps que son jeu
                // l'affiche, pour ne pas la voir se monter)
                cave.show(p);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (open.get(id) == session && p.isOnline()) {
                        session.camera.setTeleportDuration(0);
                        session.camera.teleport(end);
                        p.playSound(end, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f, 1.4f);
                    }
                }, 2L);
            } else if (cave.fromEyes()) {
                // Le sol s'ouvre sous lui et la caméra glisse jusqu'à la grotte, déjà là au bout du tunnel
                cave.show(p);
                session.camera.setTeleportDuration(2);
                p.playSound(session.camera.getLocation(), Sound.BLOCK_ROOTED_DIRT_BREAK, 0.8f, 0.7f);
                double drop = start.getY() - end.getY();
                intros.put(id, new Intro(start, end, yaw, (int) Math.round(session.dark ? 34 + drop : 20 + drop), 28f));
                if (session.dark) {
                    session.curtain.setTeleportDuration(2);
                    fades.put(id, 7); // déjà dans le noir : il s'efface pendant la descente
                }
            } else {
                fades.put(id, session.dark ? 3 : 0); // grotte autour de lui : construite dans le noir (voir fade)
            }
        }, 1L);
    }

    // ───────────────────────────── Fondu au noir ─────────────────────────────

    /** Fondu au noir en cours (étape), quand la grotte se fait autour de lui. */
    private final Map<UUID, Integer> fades = new HashMap<>();

    /** Rideau noir juste devant la caméra (transparent au départ), pour le fondu. */
    private TextDisplay curtain(Player p, Location cam) {
        TextDisplay d = p.getWorld().spawn(curtainAt(cam), TextDisplay.class, e -> {
            prepare(e, p);
            e.setBillboard(Display.Billboard.CENTER);
            e.setBrightness(new Display.Brightness(15, 15));
            e.text(Component.text(" "));
            e.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            // Un « espace » (5 × 10 pixels) étiré à 6 × 6 blocs, centré : tout l'écran, quel que soit le champ de vision
            e.setTransformation(new Transformation(new Vector3f(-0.0125f * 48, -0.125f * 24, 0), new Quaternionf(),
                    new Vector3f(48, 24, 1), new Quaternionf()));
        });
        p.showEntity(plugin, d);
        return d;
    }

    private static Location curtainAt(Location cam) {
        return cam.clone().add(cam.getDirection().multiply(0.35));
    }

    /**
     * Une étape du fondu : l'écran passe au noir, la caméra file en haut du tunnel, le menu se dessine et la grotte se
     * construit (le client a le temps de l'afficher), puis le noir s'efface pendant que la caméra commence à glisser.
     */
    private void fade(Player p, Open o, int step) {
        UUID id = p.getUniqueId();
        fades.put(id, step);
        TextDisplay c = o.curtain;
        if (c == null || !c.isValid()) {
            // Plus de rideau : pas de fondu, mais le décor, le menu et la caméra se mettent en place quand même
            fades.remove(id);
            intros.remove(id);
            o.camera.setTeleportDuration(0);
            o.camera.teleport(o.cave.eye());
            o.cave.show(p);
            o.menu.render();
            Camera.set(p, o.camera);
            return;
        }
        if (step <= 3) {
            c.setBackgroundColor(Color.fromARGB(85 * step, 0, 0, 0));
        } else if (step == 4) {
            Location s = o.cave.start();
            o.camera.teleport(s);
            c.teleport(curtainAt(s));
            o.menu.render(); // le menu n'apparaît que dans le noir, déjà dans la grotte
        } else if (step == 5) {
            o.cave.show(p);
            p.playSound(o.cave.start(), Sound.BLOCK_AZALEA_LEAVES_PLACE, 0.8f, 0.8f);
        } else if (step == 6) {
            o.camera.setTeleportDuration(2);
            c.setTeleportDuration(2);
        } else if (step == 8 && !o.cave.fromEyes()) {
            Location eye = o.cave.eye();
            intros.put(id, new Intro(o.cave.start(), eye, eye.getYaw(), o.dark ? 46 : 24, 8f));
            p.playSound(o.cave.start(), Sound.BLOCK_MOSS_PLACE, 0.9f, 0.8f);
        } else if (step > 8 && step < 13) {
            c.setBackgroundColor(Color.fromARGB(255 * (13 - step) / 5, 0, 0, 0));
        } else if (step >= 13) {
            fades.remove(id);
            c.remove();
        }
    }

    private void prepare(Display d, Player viewer) {
        d.setVisibleByDefault(false);
        d.setPersistent(false);
        d.setTeleportDuration(0);
        d.getPersistentDataContainer().set(tag, PersistentDataType.BYTE, (byte) 1);
    }

    /** Le choix d'un donjon : l'onglet Donjons au SMP, les étapes dans Jouer au lobby. Renvoie la raison si impossible. */
    public String openDungeons(Player p) {
        if (!plugin.isLobby()) {
            return plugin.dungeons() == null || !plugin.dungeons().enabled() ? "Les donjons sont fermés." : open(p, WorldHub.Tab.DUNGEONS);
        }
        if (!isOpen(p)) {
            plugin.lobby().open(p);
        }
        onceThere(p, 400, WorldHub::startDungeon);
        return null;
    }

    /**
     * Au lobby, amène le menu sur une de ses pages ; s'il n'est pas encore ouvert (le pack, puis le décor arrivent : jusqu'à
     * 16 s sur un PC lent), dès qu'il est là. Pas s'il est parti jouer entre-temps.
     */
    private void onceThere(Player p, int left, java.util.function.Consumer<WorldHub> page) {
        if (left > 0 && p.isOnline() && !plugin.lobby().busy(p) && (settling.contains(p.getUniqueId()) || !isOpen(p))) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> onceThere(p, left - 1, page), 1L);
            return;
        }
        Open o = open.get(p.getUniqueId());
        if (o != null && o.menu instanceof WorldHub hub) {
            page.accept(hub);
        }
    }

    /** Le menu du lobby, sur les mini-jeux. */
    public void openMiniGames(Player p) {
        if (!isOpen(p)) {
            plugin.lobby().open(p);
        }
        onceThere(p, 400, WorldHub::startMini);
    }

    /** La page de l'armure de Doom (SMP). Renvoie la raison si elle ne peut pas s'ouvrir ici. */
    public String openDoom(Player p) {
        String no = open(p, WorldHub.Tab.DUNGEONS);
        if (no != null) {
            return no;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Open o = open.get(p.getUniqueId());
            if (o != null && o.menu instanceof WorldHub hub) {
                hub.startDoom();
            }
        }, settling.contains(p.getUniqueId()) ? 24L : 0L);
        return null;
    }

    /** L'onglet Faction (SMP), sur cette vue. Renvoie la raison s'il ne peut pas s'ouvrir ici. */
    public String openFaction(Player p, String view) {
        String no = open(p, WorldHub.Tab.FACTION);
        if (no != null) {
            return no;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Open o = open.get(p.getUniqueId());
            if (o != null && o.menu instanceof WorldHub hub) {
                hub.startFaction(view);
            }
        }, settling.contains(p.getUniqueId()) ? 1L : 0L);
        return null;
    }

    /** Le choix d'une émote (SMP). Renvoie la raison s'il ne peut pas s'ouvrir ici. */
    public String openEmotes(Player p) {
        String no = open(p, WorldHub.Tab.PROFILE);
        if (no != null) {
            return no;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Open o = open.get(p.getUniqueId());
            if (o != null && o.menu instanceof WorldHub hub) {
                hub.startEmotes();
            }
        }, settling.contains(p.getUniqueId()) ? 24L : 0L);
        return null;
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
        if (locked(p)) {
            return;
        }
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
        intros.remove(p.getUniqueId());
        settling.remove(p.getUniqueId());
        fades.remove(p.getUniqueId());
        lost.remove(p.getUniqueId());
        Depart dep = departs.remove(p.getUniqueId());
        if (dep != null) {
            dep.curtain().remove();
        }
        if (o == null) {
            return;
        }
        o.cave.hide(p); // les vrais blocs reviennent
        Camera.hideHands(p, false);
        Camera.set(p, p);
        Camera.fakeSpectator(p, false);
        Camera.listenClicks(p, null);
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
        if (o.curtain != null) {
            o.curtain.remove();
        }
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

    /** Depuis combien de ticks son siège manque, quand le menu ne peut pas se fermer (au lobby). */
    private final Map<UUID, Integer> lost = new HashMap<>();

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
                intros.remove(id);
                settling.remove(id);
                BossBars.forget(id);
                fades.remove(id);
                Depart dep = departs.remove(id);
                if (dep != null) {
                    dep.curtain().remove();
                }
                o.menu.clear();
                o.seat.remove();
                o.camera.remove();
                if (o.curtain != null) {
                    o.curtain.remove();
                }
                continue;
            }
            if (settling.contains(id)) {
                continue; // pas encore installé sur le siège (voir settle)
            }
            if (!o.seat.isValid() || !o.camera.isValid() || !o.seat.getPassengers().contains(p)) {
                if (!locked(p)) {
                    close(p);
                } else if (lost.merge(id, 1, Integer::sum) > 20) {
                    close(p, false, false); // au lobby, il se rouvre aussitôt (jamais figé sur un siège disparu)
                }
                continue;
            }
            lost.remove(id);
            if (ticks % 20 == 0) {
                Camera.hideHands(p, true); // un objet ramassé ou changé réapparaîtrait sinon
                Camera.set(p, o.camera); // au cas où son jeu l'aurait perdue
            }
            Depart dep = departs.get(id);
            if (dep != null) {
                departStep(p, o, dep);
                o.menu.tick();
                continue;
            }
            Integer fade = fades.get(id);
            if (fade != null) {
                fade(p, o, fade + 1);
            }
            Intro intro = intros.get(id);
            if (intro != null) {
                o.camera.teleport(intro.next(o.camera.getWorld()));
                if (fades.containsKey(id) && o.curtain != null && o.curtain.isValid()) {
                    o.curtain.teleport(curtainAt(o.camera.getLocation())); // le rideau suit la caméra
                }
                if (intro.done()) {
                    intros.remove(id);
                    Location at = o.menu.eye();
                    p.playSound(at, Sound.BLOCK_MOSS_CARPET_FALL, 1f, 0.8f);
                    p.playSound(at, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f, 1.4f);
                }
            } else if (fade == null && ticks % 40 == 0 && Math.random() < 0.6) {
                o.cave.ambient(p); // gouttes, feuilles, bulles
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
        if (!locked(p)) {
            Bukkit.getScheduler().runTask(plugin, () -> close(p));
        }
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
        veiled.remove(event.getPlayer().getUniqueId());
        BossBars.forget(event.getPlayer().getUniqueId());
    }

    /** Décors à renvoyer (un tronçon vient d'arriver par-dessus). */
    private final java.util.Set<UUID> redo = new java.util.HashSet<>();

    /**
     * Un tronçon arrive chez lui pendant que le menu est ouvert : il effacerait le décor, et tout ce qui a été envoyé
     * avant lui a pu se perdre. Au tick suivant, le décor et la caméra lui sont redonnés.
     */
    @EventHandler
    public void onChunkSent(io.papermc.paper.event.packet.PlayerChunkLoadEvent event) {
        Player p = event.getPlayer();
        UUID id = p.getUniqueId();
        Open o = open.get(id);
        if (o == null || !o.cave.covers(event.getChunk().getX(), event.getChunk().getZ()) || !redo.add(id)) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            redo.remove(id);
            if (open.get(id) == o && p.isOnline() && !settling.contains(id) && o.camera.isValid()) {
                o.cave.show(p);
                Camera.set(p, o.camera);
            }
        }, 1L);
    }

    /** Entités d'un menu restées dans un chunk (normalement jamais sauvegardées) : supprimées au chargement. */
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity e : event.getEntities()) {
            // Les nôtres ne s'enregistrent jamais : celui d'un menu ouvert pendant que la zone finissait de charger reste
            if (e.isPersistent() && e.getPersistentDataContainer().has(tag)) {
                e.remove();
            }
        }
    }
}
