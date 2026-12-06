package fr.slipers.xsmp.claim;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.gui.CompassPassageMenu;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Le Passage du Compas : à l'autel, un arpenteur transmet son Compas du Géomètre à un autre membre de sa faction
 * (qui doit accepter). Le compas s'élève au-dessus de la magnétite, une rose des vents s'allume au sol, l'aiguille
 * s'affole puis désigne l'héritier, et le compas vole jusqu'à lui. Un passage par territoire toutes les 24 h (réglable).
 */
public final class CompassPassage implements Listener {

    /** Distance à l'autel pour le donneur et l'héritier. */
    public static final double RADIUS = 12;
    private static final double ABORT_RADIUS = 24;
    private static final long OFFER_MILLIS = 60_000;
    private static final int LIFT = 30;
    private static final int SPIN_START = 40;
    private static final int SPIN_STOP = 100;
    private static final int POINTED = 130;
    private static final int FLIGHT = 145;
    private static final int END = 172;
    private static final Color GOLD = Color.fromRGB(0xffd27f);
    private static final Color COPPER = Color.fromRGB(0xe0a96d);

    /** Une proposition en attente de la réponse de l'héritier. */
    public record Offer(UUID giver, String giverName, UUID heir, String heirName, String owner, long expires) {
        public boolean expired() {
            return System.currentTimeMillis() > expires;
        }

        public int secondsLeft() {
            return (int) Math.max(0, (expires - System.currentTimeMillis() + 999) / 1000);
        }
    }

    private final XSMPPlugin plugin;
    private final Ritual ritual;
    private final GeometerCompass compass;
    private Offer offer;
    private Ceremony ceremony;

    CompassPassage(XSMPPlugin plugin, Ritual ritual, GeometerCompass compass) {
        this.plugin = plugin;
        this.ritual = ritual;
        this.compass = compass;
    }

    /** Une cérémonie est-elle en cours ? (l'autel n'accepte alors pas d'offrande) */
    public boolean busy() {
        return ceremony != null;
    }

    /** La proposition en attente pour cet héritier (null si aucune ou expirée). */
    public Offer offerFor(UUID heir) {
        Offer o = offer;
        if (o == null || o.expired()) {
            return null;
        }
        return o.heir().equals(heir) ? o : null;
    }

    /** La proposition faite par ce donneur (null si aucune ou expirée). */
    public Offer offerBy(UUID giver) {
        Offer o = offer;
        if (o == null || o.expired()) {
            return null;
        }
        return o.giver().equals(giver) ? o : null;
    }

    /** Temps restant avant le prochain passage de ce territoire (0 = possible). */
    public long cooldownLeft(String owner) {
        long last = plugin.claims().lastPassage(owner);
        if (last <= 0) {
            return 0;
        }
        return Math.max(0, last + ritual.passageCooldownHours() * 3_600_000L - System.currentTimeMillis());
    }

    /** « 3 h 20 min » */
    public static String duration(long millis) {
        long minutes = Math.max(1, (millis + 59_999) / 60_000);
        long h = minutes / 60;
        long m = minutes % 60;
        if (h == 0) {
            return m + " min";
        }
        return m == 0 ? h + " h" : h + " h " + m + " min";
    }

    /** Pourquoi ce joueur ne peut pas transmettre son compas maintenant (null = il peut). */
    public String check(Player giver) {
        ClaimManager claims = plugin.claims();
        if (!claims.enabled()) {
            return "les territoires sont désactivés sur ce serveur.";
        }
        if (!ritual.hasAltars()) {
            return "l'autel n'a pas encore été bâti.";
        }
        if (ceremony != null) {
            return "un Passage du Compas est déjà en cours.";
        }
        if (ritual.performing()) {
            return "un rituel est en cours à l'autel, attends qu'il s'achève.";
        }
        String owner = claims.ownerOf(giver);
        if (ClaimManager.isPersonal(owner)) {
            return "ton territoire est personnel : rejoins une faction pour transmettre ton compas.";
        }
        if (!claims.isSurveyor(giver.getUniqueId(), owner)) {
            return "tu n'es pas arpenteur de ton territoire (il faut avoir accompli un rituel).";
        }
        if (!compass.has(giver)) {
            return "il te faut ton Compas du Géomètre sur toi.";
        }
        if (!ritual.nearAltar(giver, RADIUS)) {
            return "approche-toi de l'autel (" + (int) RADIUS + " blocs).";
        }
        if (ritual.settling(ritual.altarNear(giver.getLocation(), RADIUS))) {
            return "l'autel s'effondre, attends quelques secondes.";
        }
        long left = cooldownLeft(owner);
        if (left > 0) {
            return "le compas de ta faction a déjà changé de main : prochain passage dans " + duration(left) + ".";
        }
        return null;
    }

    /** Les héritiers possibles : membres de la faction près de l'autel, en ligne, pas déjà arpenteurs. */
    public List<Player> heirs(Player giver) {
        List<Player> list = new ArrayList<>();
        ClaimManager claims = plugin.claims();
        String owner = claims.ownerOf(giver);
        for (UUID u : claims.members(owner)) {
            Player p = Bukkit.getPlayer(u);
            if (p != null && p != giver && p.getGameMode() != GameMode.SPECTATOR && !p.isDead() && ritual.nearAltar(p, RADIUS)
                    && !claims.isSurveyor(u, owner) && !plugin.applications().isWaiting(p)) {
                list.add(p);
            }
        }
        return list;
    }

    /** Clic sur la magnétite, compas en main : ouvre le choix de l'héritier (ou dit pourquoi c'est impossible). */
    public void open(Player giver) {
        String error = check(giver);
        if (error != null) {
            Text.send(giver, "<prefix><gray>✦ Passage du Compas : <white>" + Text.escape(error));
            return;
        }
        new CompassPassageMenu(plugin, giver).open();
    }

    /** Propose le compas à un héritier ; rend une erreur ou null. */
    public String propose(Player giver, Player heir) {
        String error = check(giver);
        if (error != null) {
            return error;
        }
        if (!heirs(giver).contains(heir)) {
            return heir.getName() + " doit être près de l'autel, membre de ta faction et pas déjà arpenteur.";
        }
        Offer current = offer;
        if (current != null && !current.expired() && !current.giver().equals(giver.getUniqueId())) {
            return "une autre proposition attend déjà sa réponse (" + current.secondsLeft() + " s).";
        }
        String owner = plugin.claims().ownerOf(giver);
        offer = new Offer(giver.getUniqueId(), giver.getName(), heir.getUniqueId(), heir.getName(), owner, System.currentTimeMillis() + OFFER_MILLIS);
        Text.send(giver, "<prefix><#ffd27f>✦ Tu proposes ton Compas du Géomètre à <white>" + Text.escape(heir.getName())
                + "</white>.</#ffd27f> <gray>Il a 60 s pour accepter.");
        Text.send(giver, "<prefix><dark_gray>" + ritual.wearWarning(ritual.altarNear(giver.getLocation(), RADIUS), "ce passage"));
        Text.send(heir, "<prefix><#ffd27f>✦ " + Text.escape(giver.getName()) + " veut te transmettre son Compas du Géomètre.</#ffd27f> "
                + "<gray>Réponds dans le menu (ou <white>/claim</white>) dans les 60 s.");
        heir.playSound(heir.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1f, 1.2f);
        CompassPassageMenu.offer(plugin, heir);
        return null;
    }

    /** L'héritier répond ; rend une erreur ou null. */
    public String answer(Player heir, boolean accept) {
        Offer o = offerFor(heir.getUniqueId());
        if (o == null) {
            return "cette proposition n'est plus valable.";
        }
        offer = null;
        Player giver = Bukkit.getPlayer(o.giver());
        if (!accept) {
            if (giver != null) {
                Text.send(giver, "<prefix><gray>✦ <white>" + Text.escape(heir.getName()) + "</white> a refusé ton compas.");
            }
            Text.send(heir, "<prefix><gray>Tu as refusé le compas de " + Text.escape(o.giverName()) + ".");
            return null;
        }
        if (giver == null) {
            return o.giverName() + " n'est plus connecté.";
        }
        String error = check(giver);
        if (error != null) {
            return o.giverName() + " ne peut plus transmettre son compas : " + error;
        }
        if (!plugin.claims().ownerOf(giver).equals(o.owner()) || !heirs(giver).contains(heir)) {
            return "tu dois être près de l'autel, membre de la faction de " + o.giverName() + " et pas déjà arpenteur.";
        }
        begin(giver, heir, o.owner());
        return null;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Offer o = offer;
        UUID u = event.getPlayer().getUniqueId();
        if (o != null && (o.giver().equals(u) || o.heir().equals(u))) {
            offer = null;
            Player other = Bukkit.getPlayer(o.giver().equals(u) ? o.heir() : o.giver());
            if (other != null) {
                Text.send(other, "<prefix><gray>✦ Passage du Compas annulé : <white>" + Text.escape(event.getPlayer().getName()) + "</white> s'est déconnecté.");
            }
        }
    }

    /** Arrêt du serveur : la cérémonie est annulée, le compas reste à son arpenteur. */
    void shutdown() {
        offer = null;
        if (ceremony != null) {
            abort(ceremony, "redémarrage du serveur");
        }
    }

    // ───────────────────────────── La cérémonie ─────────────────────────────

    private final class Ceremony {
        final UUID giver;
        final String giverName;
        final UUID heir;
        final String heirName;
        final String owner;
        final ItemDisplay item;
        final Location from;
        final Altar altar;
        BukkitTask task;
        int tick;
        float needle;
        float speed;
        float spinFrom;
        float spinBy;
        Location flightFrom;

        Ceremony(Player giver, Player heir, String owner, ItemDisplay item, Location from, Altar altar) {
            this.giver = giver.getUniqueId();
            this.giverName = giver.getName();
            this.heir = heir.getUniqueId();
            this.heirName = heir.getName();
            this.owner = owner;
            this.item = item;
            this.from = from;
            this.altar = altar;
        }
    }

    private void begin(Player giver, Player heir, String owner) {
        takeCompasses(giver);
        Location from = giver.getEyeLocation().subtract(0, 0.4, 0).add(giver.getLocation().getDirection().multiply(0.6));
        ItemStack shown = compass.create(giver);
        ItemDisplay display = from.getWorld().spawn(from, ItemDisplay.class, d -> {
            d.setItemStack(shown);
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            d.setPersistent(false);
            d.setBillboard(Display.Billboard.FIXED);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setGlowing(true);
            d.setGlowColorOverride(GOLD);
            d.setTeleportDuration(2);
            d.setInterpolationDuration(2);
            d.setTransformation(flat(0, 0.8f));
        });
        Ceremony c = new Ceremony(giver, heir, owner, display, from, ritual.altarNear(giver.getLocation(), RADIUS * 2));
        ceremony = c;
        ritual.setBulbs(c.altar, false);
        World w = from.getWorld();
        w.playSound(from, Sound.ENTITY_ALLAY_ITEM_THROWN, 1.2f, 0.8f);
        w.playSound(from, Sound.ITEM_LODESTONE_COMPASS_LOCK, 1.2f, 0.7f);
        Text.send(heir, "<prefix><#ffd27f>✦ Tu acceptes le compas de " + Text.escape(giver.getName()) + ".</#ffd27f> <gray>Reste près de l'autel…");
        Text.send(giver, "<prefix><#ffd27f>✦ " + Text.escape(heir.getName()) + " accepte ton compas.</#ffd27f> <gray>Le Passage commence…");
        Text.send(heir, "<prefix><dark_gray>" + ritual.wearWarning(c.altar, "ce passage"));
        c.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> step(c), 1L, 1L);
    }

    /** Retire tous les compas liés à ce joueur de son inventaire. */
    private void takeCompasses(Player p) {
        PlayerInventory inv = p.getInventory();
        ItemStack[] contents = inv.getContents();
        for (int i = 0; i < contents.length; i++) {
            if (p.getUniqueId().equals(compass.owner(contents[i]))) {
                inv.setItem(i, null);
            }
        }
        if (p.getUniqueId().equals(compass.owner(p.getItemOnCursor()))) {
            p.setItemOnCursor(null);
        }
    }

    /** Le compas à plat, tourné de {@code yaw} degrés. */
    private static Transformation flat(float yaw, float scale) {
        Quaternionf q = new Quaternionf().rotateY((float) Math.toRadians(yaw)).rotateX((float) Math.toRadians(-90));
        return new Transformation(new Vector3f(), q, new Vector3f(scale, scale, scale), new Quaternionf());
    }

    /** Le cap (en degrés) qui fait pointer l'aiguille du compas posé à plat vers ce point. */
    private static float heading(Location from, Location to) {
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        return (float) Math.toDegrees(Math.atan2(-dx, -dz));
    }

    private void step(Ceremony c) {
        if (ceremony != c) {
            c.task.cancel();
            return;
        }
        Location center = c.altar == null ? null : c.altar.location();
        Player heir = Bukkit.getPlayer(c.heir);
        if (center == null) {
            abort(c, "l'autel a disparu");
            return;
        }
        if (heir == null || heir.isDead() || heir.getWorld() != center.getWorld() || heir.getLocation().distanceSquared(center) > ABORT_RADIUS * ABORT_RADIUS) {
            abort(c, c.heirName + " s'est éloigné de l'autel");
            return;
        }
        int t = ++c.tick;
        World w = center.getWorld();
        Location hover = center.clone().add(0, 1.2, 0);
        Location at;
        if (t <= LIFT) {
            // Le compas quitte la main du donneur et rejoint la magnétite en arc
            double s = t / (double) LIFT;
            double e = s * s * (3 - 2 * s);
            at = lerp(c.from, hover, e).add(0, Math.sin(Math.PI * s) * 1.2, 0);
            if (t % 2 == 0) {
                w.spawnParticle(Particle.END_ROD, at, 1, 0, 0, 0, 0);
            }
            if (t == LIFT) {
                w.playSound(hover, Sound.BLOCK_RESPAWN_ANCHOR_SET_SPAWN, 1.2f, 1.1f);
                w.spawnParticle(Particle.WAX_OFF, hover, 20, 0.3, 0.3, 0.3, 0.6);
            }
        } else if (t < FLIGHT) {
            double bob = Math.sin(t / 8.0) * 0.08;
            at = hover.clone().add(0, Math.min(1, (t - LIFT) / 30.0) * 0.6 + bob, 0);
        } else {
            // Vol jusqu'à l'héritier
            if (c.flightFrom == null) {
                c.flightFrom = c.item.isValid() ? c.item.getLocation() : hover.clone().add(0, 0.6, 0);
                w.playSound(c.flightFrom, Sound.ENTITY_ALLAY_ITEM_THROWN, 1.2f, 1.2f);
            }
            double s = Math.min(1, (t - FLIGHT) / (double) (END - FLIGHT));
            double e = s * s * (3 - 2 * s);
            Location target = heir.getEyeLocation().subtract(0, 0.5, 0);
            at = lerp(c.flightFrom, target, e).add(0, Math.sin(Math.PI * s) * 2.0, 0);
            w.spawnParticle(Particle.END_ROD, at, 2, 0.05, 0.05, 0.05, 0.01);
            w.spawnParticle(Particle.DUST, at, 2, 0.1, 0.1, 0.1, 0, new Particle.DustOptions(GOLD, 1f));
        }
        // Les piliers s'éveillent un à un
        for (int i = 0; i < AltarStructure.PILLARS.length; i++) {
            int awake = LIFT + i * 8;
            if (t == awake) {
                ritual.awaken(c.altar, i);
            } else if (t > awake && t < FLIGHT && t % 4 == 0) {
                Ritual.beam(w, ritual.pillarTop(c.altar, i), at);
            }
        }
        // La rose des vents au sol
        if (t > LIFT && t < FLIGHT + 10 && t % 4 == 0) {
            rose(w, center, t, heir);
        }
        // L'aiguille : elle s'affole, puis ralentit et désigne l'héritier
        float heading = heading(hover, heir.getLocation());
        if (t >= SPIN_START && t < SPIN_STOP) {
            c.speed = Math.min(42f, (t - SPIN_START) * 0.8f);
            c.needle += c.speed;
            if (t % 6 == 0) {
                w.playSound(hover, Sound.BLOCK_CHAIN_PLACE, 0.7f, 0.6f + c.speed / 42f);
            }
        } else if (t >= SPIN_STOP && t < POINTED) {
            if (t == SPIN_STOP) {
                c.spinFrom = c.needle;
                float wanted = c.speed * (POINTED - SPIN_STOP) / 2f;
                float base = ((heading - c.needle) % 360 + 360) % 360;
                c.spinBy = base + 360 * Math.max(0, Math.round((wanted - base) / 360f));
            }
            double s = (t - SPIN_STOP) / (double) (POINTED - SPIN_STOP);
            c.needle = (float) (c.spinFrom + c.spinBy * (1 - (1 - s) * (1 - s)));
        } else if (t >= POINTED) {
            c.needle = heading;
        }
        if (t == POINTED) {
            w.playSound(hover, Sound.ITEM_LODESTONE_COMPASS_LOCK, 1.5f, 0.6f);
            w.playSound(hover, Sound.BLOCK_VAULT_OPEN_SHUTTER, 1.2f, 0.8f);
            Title title = Title.title(Text.mm("<#ffd27f>✦"), Text.mm("<gray>L'aiguille désigne <white>" + Text.escape(c.heirName)),
                    Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1500), Duration.ofMillis(400)));
            for (Player p : viewers(center)) {
                p.showTitle(title);
            }
        }
        if (t >= POINTED && t < FLIGHT) {
            line(w, at.clone(), heir.getEyeLocation().subtract(0, 0.3, 0));
        }
        if (c.item.isValid()) {
            at.setYaw(0);
            at.setPitch(0);
            if (t % 2 == 0 || t >= FLIGHT) {
                c.item.teleport(at);
            }
            c.item.setInterpolationDelay(0);
            c.item.setInterpolationDuration(1);
            c.item.setTransformation(flat(c.needle, t < LIFT ? 0.8f : 1.1f));
        }
        if (t >= END) {
            finish(c, heir);
        }
    }

    private static Location lerp(Location a, Location b, double s) {
        return new Location(a.getWorld(), a.getX() + (b.getX() - a.getX()) * s, a.getY() + (b.getY() - a.getY()) * s, a.getZ() + (b.getZ() - a.getZ()) * s);
    }

    /** Une rose des vents de particules autour de l'autel ; la branche vers l'héritier brille plus fort à la fin. */
    private void rose(World w, Location center, int t, Player heir) {
        double floor = center.getY() - 0.9;
        Particle.DustOptions copper = new Particle.DustOptions(COPPER, 0.9f);
        Particle.DustOptions gold = new Particle.DustOptions(GOLD, 1.3f);
        double r = 3.5;
        int points = 36;
        double turn = t * 0.02;
        for (int i = 0; i < points; i++) {
            double a = turn + 2 * Math.PI * i / points;
            w.spawnParticle(Particle.DUST, center.getX() + Math.cos(a) * r, floor, center.getZ() + Math.sin(a) * r, 1, 0, 0, 0, 0, copper);
        }
        for (int k = 0; k < 8; k++) {
            double a = k * Math.PI / 4;
            double len = k % 2 == 0 ? r : r * 0.6;
            for (double d = 0.6; d <= len; d += 0.5) {
                w.spawnParticle(Particle.DUST, center.getX() + Math.sin(a) * d, floor, center.getZ() + Math.cos(a) * d, 1, 0, 0, 0, 0,
                        k % 2 == 0 ? gold : copper);
            }
        }
        if (t >= POINTED) {
            Vector dir = heir.getLocation().toVector().subtract(center.toVector()).setY(0);
            if (dir.lengthSquared() > 0.01) {
                dir.normalize();
                for (double d = 0.6; d <= r + 1; d += 0.3) {
                    w.spawnParticle(Particle.DUST, center.getX() + dir.getX() * d, floor + 0.05, center.getZ() + dir.getZ() * d, 1, 0, 0, 0, 0, gold);
                }
            }
        }
    }

    private static void line(World w, Location from, Location to) {
        Vector d = to.toVector().subtract(from.toVector());
        double len = d.length();
        if (len < 0.1) {
            return;
        }
        d.multiply(1 / len);
        Particle.DustOptions gold = new Particle.DustOptions(GOLD, 0.8f);
        for (double s = 0; s <= len; s += 0.35) {
            w.spawnParticle(Particle.DUST, from.getX() + d.getX() * s, from.getY() + d.getY() * s, from.getZ() + d.getZ() * s, 1, 0, 0, 0, 0, gold);
        }
    }

    private static List<Player> viewers(Location center) {
        List<Player> list = new ArrayList<>();
        for (Player p : center.getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(center) < 48 * 48) {
                list.add(p);
            }
        }
        return list;
    }

    private void finish(Ceremony c, Player heir) {
        c.task.cancel();
        ceremony = null;
        if (c.item.isValid()) {
            c.item.remove();
        }
        ClaimManager claims = plugin.claims();
        claims.passSurveyor(c.owner, c.giver, c.heir);
        Ritual.give(heir, compass.create(heir));
        World w = heir.getWorld();
        Location l = heir.getLocation().add(0, 1, 0);
        w.spawnParticle(Particle.TOTEM_OF_UNDYING, l, 80, 0.4, 0.6, 0.4, 0.4);
        w.spawnParticle(Particle.END_ROD, l, 30, 0.3, 0.5, 0.3, 0.1);
        w.playSound(l, Sound.ITEM_LODESTONE_COMPASS_LOCK, 1.5f, 1.2f);
        w.playSound(l, Sound.ENTITY_PLAYER_LEVELUP, 1f, 0.8f);
        String tag = claims.ownerTag(c.owner);
        plugin.getLogger().info("Passage du Compas : " + c.giverName + " → " + c.heirName + " (" + claims.ownerName(c.owner) + ").");
        heir.showTitle(Title.title(Text.mm("<#ffd27f>✦ Le Compas est à toi ✦"), Text.mm("<gray>Tu es désormais arpenteur de " + tag),
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofSeconds(1))));
        Text.send(heir, "<prefix><#ffd27f>✦ " + Text.escape(c.giverName) + " t'a transmis le Compas du Géomètre.</#ffd27f> <gray><white>Clic droit</white> pour "
                + "ajouter le chunk où tu es, <white>accroupi + clic droit</white> pour envoyer la demande. Suivi : <white>/claim");
        Player giver = Bukkit.getPlayer(c.giver);
        if (giver != null) {
            giver.showTitle(Title.title(Text.mm("<#ffd27f>✦ Le Compas a changé de main"), Text.mm("<gray>" + Text.escape(c.heirName) + " est l'arpenteur de " + tag),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofSeconds(1))));
        }
        String hours = ritual.passageCooldownHours() > 0 ? " <dark_gray>(prochain passage dans " + ritual.passageCooldownHours() + " h)" : "";
        for (UUID u : claims.members(c.owner)) {
            Player m = Bukkit.getPlayer(u);
            if (m != null && m != heir) {
                Text.send(m, "<prefix><#ffd27f>✦</#ffd27f> <white>" + Text.escape(c.giverName) + "</white> <gray>a transmis le Compas du Géomètre à <white>"
                        + Text.escape(c.heirName) + "</white>." + hours);
            }
        }
        if (ritual.announce()) {
            for (Player o : Text.audience()) {
                if (!claims.isMember(o.getUniqueId(), c.owner)) {
                    Text.send(o, "<prefix><#ffd27f>✦</#ffd27f> <gray>Le Compas du Géomètre de " + tag + " <gray>passe de <white>" + Text.escape(c.giverName)
                            + "</white> à <white>" + Text.escape(c.heirName) + "</white>.");
                }
            }
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (ceremony == null && !ritual.performing()) {
                ritual.setBulbs(c.altar, false);
            }
        }, 100L);
        // Comme chaque rituel, le passage use l'autel d'un cran (une fois la cérémonie achevée)
        ritual.wear(c.altar, "Passage du Compas de " + c.giverName, true, 60);
    }

    /** La cérémonie s'interrompt : le compas revient à son arpenteur, sans compter le délai. */
    private void abort(Ceremony c, String why) {
        if (c.task != null) {
            c.task.cancel();
        }
        ceremony = null;
        if (c.item.isValid()) {
            Location l = c.item.getLocation();
            l.getWorld().spawnParticle(Particle.SMOKE, l, 12, 0.2, 0.2, 0.2, 0.02);
            l.getWorld().playSound(l, Sound.BLOCK_BEACON_DEACTIVATE, 1f, 1.2f);
            c.item.remove();
        }
        ritual.setBulbs(c.altar, false);
        Player giver = Bukkit.getPlayer(c.giver);
        if (giver != null) {
            Ritual.give(giver, compass.create(giver));
            Text.send(giver, "<prefix><gray>✦ Le Passage du Compas s'interrompt (" + Text.escape(why) + ") : ton compas te revient.");
        } else {
            ritual.oweCompass(c.giver);
        }
        Player heir = Bukkit.getPlayer(c.heir);
        if (heir != null) {
            Text.send(heir, "<prefix><gray>✦ Le Passage du Compas s'interrompt (" + Text.escape(why) + ").");
        }
    }
}
