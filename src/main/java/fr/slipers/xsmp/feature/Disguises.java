package fr.slipers.xsmp.feature;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.cosmetic.MobHead;
import fr.slipers.xsmp.inventory.OfflineInventory;
import fr.slipers.xsmp.profile.ProfileState;
import fr.slipers.xsmp.rank.Rank;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Slime;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.EntityBlockFormEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDropItemEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * /disguise (admins) : se transformer en mob ou en un autre joueur.
 * <ul>
 *     <li>Mob : le joueur est caché aux autres et un mob sans IA le suit pas à pas (il frappe quand il frappe,
 *     les coups reçus par le mob sont pour lui). Il reçoit l'équipement du mob. Lui voit une copie du mob à la place de
 *     son corps (voir {@link #showView}). Ses cosmétiques sont posés sur le mob.</li>
 *     <li>Joueur : il prend son skin, son pseudo (au-dessus de la tête, Tab, chat) et son rang, et une copie de son
 *     stuff s'il est déjà venu sur le serveur.</li>
 * </ul>
 * L'inventaire d'avant est gardé dans {@code deguisements.yml} et rendu à la fin du déguisement (même après un crash,
 * à la connexion suivante). Mourir déguisé ne fait rien tomber.
 */
public final class Disguises implements Listener {

    private static final Set<EntityType> EXCLUDED = EnumSet.of(EntityType.ENDER_DRAGON, EntityType.WITHER);

    private static final class Disguise {
        final String label;
        final EntityType type;
        final ItemStack[] before;
        final PlayerProfile original;
        final String originalName;
        final String fakeName;
        final Rank rank;
        LivingEntity mob;
        /** La copie du mob que lui seul voit, à la place de son corps ; et si elle est montrée en ce moment. */
        LivingEntity view;
        boolean viewShown;
        MobHead head;
        Location last;
        ItemStack lastHand;

        Disguise(String label, EntityType type, ItemStack[] before, PlayerProfile original, String originalName, String fakeName, Rank rank) {
            this.label = label;
            this.type = type;
            this.before = before;
            this.original = original;
            this.originalName = originalName;
            this.fakeName = fakeName;
            this.rank = rank;
        }
    }

    private final XSMPPlugin plugin;
    private final NamespacedKey tag;
    private final File file;
    private final Map<UUID, Disguise> active = new HashMap<>();
    private BukkitTask task;
    private int ticks;

    public Disguises(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.tag = new NamespacedKey(plugin, "disguise");
        this.file = new File(plugin.getDataFolder(), "deguisements.yml");
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    public void shutdown() {
        for (UUID id : List.copyOf(active.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                undisguise(p, false);
            }
        }
        if (task != null) {
            task.cancel();
        }
    }

    /** Tous les mobs du jeu, gentils ou non (sans les deux boss). */
    public static List<EntityType> mobs() {
        List<EntityType> list = new ArrayList<>();
        for (EntityType t : Registry.ENTITY_TYPE) {
            Class<?> c = t.getEntityClass();
            if (c != null && t.isSpawnable() && t.isAlive() && Mob.class.isAssignableFrom(c) && !EXCLUDED.contains(t)) {
                list.add(t);
            }
        }
        return list;
    }

    public static EntityType mob(String name) {
        String key = name.toLowerCase(Locale.ROOT).replace("minecraft:", "");
        for (EntityType t : mobs()) {
            if (t.getKey().getKey().equals(key)) {
                return t;
            }
        }
        return null;
    }

    /** Déguisement en cours (« Zombie », « Bob »), ou null. */
    public String current(Player p) {
        Disguise d = active.get(p.getUniqueId());
        return d == null ? null : d.label;
    }

    /** Rang à afficher pour un joueur déguisé en joueur (celui de sa cible), sinon null. */
    public Rank rankOverride(Player p) {
        Disguise d = active.get(p.getUniqueId());
        return d == null ? null : d.rank;
    }

    /** Le mob que les autres voient à sa place, ou null. */
    public LivingEntity mob(Player p) {
        Disguise d = active.get(p.getUniqueId());
        return d == null || d.mob == null || !d.mob.isValid() ? null : d.mob;
    }

    /** Le mob qu'il voit à la place de son propre corps, ou null s'il ne le voit pas en ce moment. */
    public LivingEntity view(Player p) {
        Disguise d = active.get(p.getUniqueId());
        return d == null || !d.viewShown || d.view == null || !d.view.isValid() ? null : d.view;
    }

    // ───────────────────────────── Mob ─────────────────────────────

    /** Dans un donjon, le sac qu'il a sur lui n'est pas toujours le sien : pas d'échange. */
    private boolean away(Player p) {
        return plugin.dungeons() != null && plugin.dungeons().busy(p);
    }

    public String disguiseAsMob(Player p, EntityType type) {
        if (away(p)) {
            return "<red>Pas pendant un donjon.";
        }
        undisguise(p, false);
        ItemStack[] before = copy(p.getInventory().getContents());
        if (!save(p.getUniqueId(), before)) {
            return "<red>Impossible de mettre ton inventaire de côté (voir la console).";
        }
        String label = name(type);
        Disguise d = new Disguise(label, type, before, null, p.getName(), null, null);
        active.put(p.getUniqueId(), d);
        spawnMob(p, d);
        plugin.cosmetics().refresh(p);

        // Son équipement à lui
        PlayerInventory inv = p.getInventory();
        inv.clear();
        EntityEquipment eq = d.mob.getEquipment();
        if (eq != null) {
            inv.setItemInMainHand(clean(eq.getItemInMainHand()));
            inv.setItemInOffHand(clean(eq.getItemInOffHand()));
            inv.setArmorContents(copy(eq.getArmorContents()));
            Material hand = inv.getItemInMainHand().getType();
            if (hand == Material.BOW || hand == Material.CROSSBOW) {
                inv.addItem(new ItemStack(Material.ARROW, 64));
            }
        }
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other != p) {
                other.hidePlayer(plugin, p);
            }
        }
        plugin.getLogger().info(p.getName() + " se déguise en " + label + ".");
        return "<green>✔ Tu es déguisé en <white>" + label + "</white>.</green> <gray>/disguise off pour redevenir toi.";
    }

    private void spawnMob(Player p, Disguise d) {
        Location loc = p.getLocation();
        @SuppressWarnings("unchecked")
        Class<LivingEntity> cls = (Class<LivingEntity>) d.type.getEntityClass();
        d.mob = p.getWorld().spawn(loc, cls, m -> {
            m.setPersistent(false);
            m.setAI(false);
            m.setSilent(true);
            m.setCollidable(false);
            m.setCanPickupItems(false);
            if (m instanceof Ageable a) {
                a.setAdult();
            }
            if (m instanceof Slime s) {
                s.setSize(2);
            }
            m.getPersistentDataContainer().set(tag, PersistentDataType.BYTE, (byte) 1);
        });
        p.hideEntity(plugin, d.mob);
        d.last = null;
        d.lastHand = null;
        d.head = MobHead.of(d.mob);
        spawnView(p, d);
    }

    /** La copie que lui seul voit : même mob, même couleur, mêmes variantes. */
    private void spawnView(Player p, Disguise d) {
        if (d.view != null) {
            d.view.remove();
        }
        d.viewShown = false;
        Consumer<Entity> setup = e -> {
            LivingEntity m = (LivingEntity) e;
            m.setVisibleByDefault(false);
            m.setPersistent(false);
            m.setAI(false);
            m.setSilent(true);
            m.setCollidable(false);
            m.setCanPickupItems(false);
            m.getPersistentDataContainer().set(tag, PersistentDataType.BYTE, (byte) 1);
            EntityEquipment eq = m.getEquipment();
            if (eq != null) {
                eq.clear(); // son équipement, il le porte déjà pour de vrai
            }
        };
        try {
            LivingEntity copy = (LivingEntity) d.mob.copy();
            setup.accept(copy);
            copy.spawnAt(p.getLocation(), CreatureSpawnEvent.SpawnReason.CUSTOM);
            d.view = copy;
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "[Déguisement] Copie de " + d.label + " impossible", e);
            d.view = null;
        }
        p.setInvisible(true);
    }

    /**
     * Le mob à la place de son corps. Son jeu le dessine aussi en première personne : il doit donc rester sous ses yeux
     * (un grand mob, ou un chapeau, est rapetissé dans sa vue à lui seul), et s'effacer quand il regarde vers le bas,
     * sinon ses clics toucheraient le mob au lieu des blocs à ses pieds.
     */
    private void showView(Player p, Disguise d, Location loc) {
        if (d.view == null || !d.view.isValid() || d.view.getWorld() != p.getWorld()) {
            spawnView(p, d);
            if (d.view == null) {
                return;
            }
        }
        if (!p.isInvisible()) {
            p.setInvisible(true);
        }
        double eye = p.getEyeHeight();
        double full = Math.max(d.head.height(), d.head.top() + d.head.extra(plugin.cosmetics().shownHead(p.getUniqueId())));
        double scale = Math.max(0.0625, Math.min(1, (eye - 0.32) / full));
        AttributeInstance size = d.view.getAttribute(Attribute.SCALE);
        if (size != null && Math.abs(size.getBaseValue() - scale) > 0.001) {
            size.setBaseValue(scale);
        }
        // L'angle à partir duquel son regard touche le mob
        double limit = Math.toDegrees(Math.atan2(eye - d.head.height() * scale, d.head.body() * scale * 0.71)) - 5;
        boolean show = eye > 1 && !p.isInsideVehicle() && !p.isSleeping() && loc.getPitch() < (d.viewShown ? limit : limit - 5);
        if (show != d.viewShown) {
            d.viewShown = show;
            if (show) {
                d.view.teleport(loc);
                p.showEntity(plugin, d.view);
            } else {
                p.hideEntity(plugin, d.view);
            }
        }
    }

    private static void removeMobs(Disguise d) {
        if (d.mob != null) {
            d.mob.remove();
        }
        if (d.view != null) {
            d.view.remove();
        }
        d.viewShown = false;
    }

    // ───────────────────────────── Joueur ─────────────────────────────

    /** Lance le déguisement en joueur (le skin d'un joueur absent arrive de Mojang en arrière-plan). */
    public void disguiseAsPlayer(Player p, String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online == p || name.equalsIgnoreCase(originalName(p))) {
            Text.send(p, "<prefix><red>C'est déjà toi.");
            return;
        }
        if (online != null) {
            apply(p, online.getName(), online.getPlayerProfile().getProperties(), copy(online.getInventory().getContents()),
                    plugin.ranks().displayRank(online));
            return;
        }
        OfflinePlayer known = Bukkit.getOfflinePlayerIfCached(name);
        UUID id = known == null ? null : known.getUniqueId();
        String knownName = known == null || known.getName() == null ? name : known.getName();
        ItemStack[] items = null;
        if (id != null) {
            try {
                items = OfflineInventory.load(id);
            } catch (IOException | RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "[Déguisement] Sauvegarde de " + knownName + " illisible", e);
            }
        }
        ItemStack[] stuff = items;
        Text.send(p, "<prefix><gray>Récupération du skin de <white>" + Text.escape(knownName) + "</white>...");
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            PlayerProfile profile = id != null ? Bukkit.createProfile(id, knownName) : Bukkit.createProfile(knownName);
            boolean found;
            try {
                found = profile.complete(true, true);
            } catch (RuntimeException e) {
                found = false;
            }
            boolean skin = found && profile.hasTextures();
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!p.isOnline()) {
                    return;
                }
                if (!skin && stuff == null) {
                    Text.send(p, "<prefix><red>Joueur introuvable : <white>" + Text.escape(knownName) + "</white>.");
                    return;
                }
                String realName = profile.getName() != null ? profile.getName() : knownName;
                apply(p, realName, skin ? profile.getProperties() : Set.of(), stuff, Rank.PREPA);
            });
        });
    }

    private void apply(Player p, String name, Set<ProfileProperty> properties, ItemStack[] items, Rank rank) {
        if (away(p)) {
            Text.send(p, "<prefix><red>Pas pendant un donjon.");
            return;
        }
        undisguise(p, false);
        ItemStack[] before = copy(p.getInventory().getContents());
        if (items != null && !save(p.getUniqueId(), before)) {
            Text.send(p, "<prefix><red>Impossible de mettre ton inventaire de côté (voir la console).");
            return;
        }
        String originalName = p.getName();
        PlayerProfile original = p.getPlayerProfile().clone();
        PlayerProfile fake = Bukkit.createProfileExact(p.getUniqueId(), name);
        List<ProfileProperty> textures = new ArrayList<>();
        for (ProfileProperty prop : properties) {
            if ("textures".equals(prop.getName())) {
                textures.add(prop);
            }
        }
        fake.setProperties(textures);
        active.put(p.getUniqueId(), new Disguise(name, null, items == null ? null : before, original, originalName, name, rank));
        p.setPlayerProfile(fake);
        if (items != null) {
            p.getInventory().setContents(items);
        }
        plugin.ranks().refresh(p);
        plugin.tablist().updateAll();
        plugin.getLogger().info(originalName + " se déguise en " + name + ".");
        Text.send(p, "<prefix><green>✔ Tu as l'apparence de <white>" + Text.escape(name) + "</white>"
                + (items != null ? " et une copie de son stuff" : textures.isEmpty() ? " (pseudo seulement : skin introuvable)" : "")
                + ".</green> <gray>/disguise off pour redevenir toi."
                + (items == null ? " <dark_gray>(ton stuff ne change pas : il n'est jamais venu)" : ""));
    }

    private String originalName(Player p) {
        Disguise d = active.get(p.getUniqueId());
        return d == null ? p.getName() : d.originalName;
    }

    // ───────────────────────────── Fin du déguisement ─────────────────────────────

    /** Redevient soi-même : apparence, inventaire d'avant, visibilité. Renvoie false s'il n'était pas déguisé. */
    public boolean undisguise(Player p, boolean message) {
        Disguise d = active.remove(p.getUniqueId());
        if (d == null) {
            return false;
        }
        if (d.mob != null) {
            removeMobs(d);
            p.setInvisible(false);
            showAgain(p);
            plugin.cosmetics().refresh(p);
        }
        if (d.original != null) {
            plugin.ranks().forgetEntry(p, d.fakeName);
            try {
                p.setPlayerProfile(d.original);
            } catch (RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "[Déguisement] Apparence de " + d.originalName + " non remise", e);
            }
            plugin.ranks().refresh(p);
            plugin.tablist().updateAll();
        }
        if (d.before != null) {
            p.getInventory().setContents(d.before);
            forget(p.getUniqueId());
        }
        if (message) {
            p.sendActionBar(net.kyori.adventure.text.Component.empty());
            Text.send(p, "<prefix><green>✔ Tu redeviens toi-même.");
        }
        return true;
    }

    /** Remontre le joueur à ceux qui ont le droit de le voir (le vanish garde la main). */
    private void showAgain(Player p) {
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other != p && (plugin.vanish() == null || plugin.vanish().canSee(other, p))) {
                other.showPlayer(plugin, p);
            }
        }
    }

    // ───────────────────────────── Chaque tick ─────────────────────────────

    private void tick() {
        ticks++;
        if (active.isEmpty()) {
            return;
        }
        for (Map.Entry<UUID, Disguise> e : active.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            Disguise d = e.getValue();
            if (p == null) {
                continue;
            }
            if (ticks % 40 == 0) {
                p.sendActionBar(Text.mm("<gray>Déguisé en <white>" + Text.escape(d.label) + "</white>  <dark_gray>·</dark_gray>  /disguise off"));
            }
            if (d.type == null || p.isDead()) {
                continue;
            }
            if (d.mob == null || !d.mob.isValid() || d.mob.getWorld() != p.getWorld()) {
                removeMobs(d);
                spawnMob(p, d);
            }
            Location loc = p.getLocation();
            showView(p, d, loc);
            if (d.last == null || !d.last.equals(loc)) {
                d.mob.teleport(loc);
                d.mob.setBodyYaw(loc.getYaw());
                if (d.view != null) {
                    d.view.teleport(loc);
                    d.view.setBodyYaw(loc.getYaw());
                }
                d.last = loc;
            }
            ItemStack hand = p.getInventory().getItemInMainHand();
            if (d.lastHand == null || !d.lastHand.equals(hand)) {
                EntityEquipment eq = d.mob.getEquipment();
                if (eq != null) {
                    eq.setItemInMainHand(hand.clone());
                }
                d.lastHand = hand.clone();
            }
        }
    }

    /** Le joueur déguisé en ce mob, ou null. */
    public Player ownerOf(Entity mob) {
        if (!mob.getPersistentDataContainer().has(tag)) {
            return null;
        }
        for (Map.Entry<UUID, Disguise> e : active.entrySet()) {
            if (mob.equals(e.getValue().mob) || mob.equals(e.getValue().view)) {
                return Bukkit.getPlayer(e.getKey());
            }
        }
        return null;
    }

    // ───────────────────────────── Inventaire gardé de côté ─────────────────────────────

    private boolean save(UUID id, ItemStack[] items) {
        try {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
            yaml.set(id.toString(), ProfileState.encode(items));
            yaml.save(file);
            return true;
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "[Déguisement] Écriture de deguisements.yml impossible", e);
            return false;
        }
    }

    private void forget(UUID id) {
        if (!file.isFile()) {
            return;
        }
        try {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
            yaml.set(id.toString(), null);
            yaml.save(file);
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "[Déguisement] Écriture de deguisements.yml impossible", e);
        }
    }

    private static ItemStack clean(ItemStack item) {
        return item == null || item.isEmpty() ? null : item.clone();
    }

    private static ItemStack[] copy(ItemStack[] items) {
        ItemStack[] out = new ItemStack[items.length];
        for (int i = 0; i < items.length; i++) {
            out[i] = clean(items[i]);
        }
        return out;
    }

    private static String name(EntityType type) {
        String key = type.getKey().getKey().replace('_', ' ');
        return Character.toUpperCase(key.charAt(0)) + key.substring(1);
    }

    // ───────────────────────────── Événements ─────────────────────────────

    /** Crash pendant un déguisement : l'inventaire d'avant est rendu à la connexion suivante. */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player joined = event.getPlayer();
        for (Map.Entry<UUID, Disguise> e : active.entrySet()) {
            Player disguised = Bukkit.getPlayer(e.getKey());
            if (disguised != null && e.getValue().type != null) {
                joined.hidePlayer(plugin, disguised);
            }
        }
        if (!file.isFile()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        String data = yaml.getString(joined.getUniqueId().toString());
        if (data == null) {
            return;
        }
        try {
            joined.getInventory().setContents(ProfileState.decode(data, OfflineInventory.SIZE));
            joined.setInvisible(false); // déguisé en mob, son corps était invisible
            forget(joined.getUniqueId());
            Text.send(joined, "<prefix><green>Ton inventaire d'avant le déguisement t'a été rendu.");
        } catch (RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, "[Déguisement] Inventaire gardé illisible pour " + joined.getName(), ex);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        undisguise(event.getPlayer(), false);
    }

    /** Mourir déguisé ne fait rien tomber (pas de stuff copié dupliqué) ; il redevient lui-même en réapparaissant. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent event) {
        Disguise d = active.get(event.getPlayer().getUniqueId());
        if (d == null) {
            return;
        }
        event.getDrops().clear();
        event.setKeepInventory(true);
        removeMobs(d);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        if (active.containsKey(p.getUniqueId())) {
            Bukkit.getScheduler().runTask(plugin, () -> undisguise(p, true));
        }
    }

    /** Il frappe : son monstre aussi. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onSwing(io.papermc.paper.event.player.PlayerArmSwingEvent event) {
        Disguise d = active.get(event.getPlayer().getUniqueId());
        if (d != null && d.mob != null && d.mob.isValid() && event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND) {
            d.mob.swingMainHand();
            if (d.viewShown && d.view != null) {
                d.view.swingMainHand();
            }
        }
    }

    /** Coups sur le monstre : pour le joueur déguisé. Le monstre lui-même ne prend rien (feu, chute, étouffement...). */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onMobDamage(EntityDamageEvent event) {
        Entity mob = event.getEntity();
        if (!mob.getPersistentDataContainer().has(tag)) {
            if (mob instanceof Player p && !event.isCancelled()) {
                Disguise d = active.get(p.getUniqueId());
                if (d != null && d.mob != null && d.mob.isValid()) {
                    d.mob.playHurtAnimation(0);
                    if (d.viewShown && d.view != null) {
                        d.view.playHurtAnimation(0);
                    }
                    Sound hurt = d.mob.getHurtSound();
                    if (hurt != null) {
                        p.getWorld().playSound(d.mob, hurt, 1f, 1f);
                    }
                }
            }
            return;
        }
        event.setCancelled(true);
        Player owner = ownerOf(mob);
        if (owner == null || !(event instanceof EntityDamageByEntityEvent hit)) {
            return;
        }
        Entity damager = hit.getDamager();
        Entity attacker = damager instanceof Projectile pr && pr.getShooter() instanceof Entity shooter ? shooter : damager;
        if (attacker != owner) {
            owner.damage(event.getDamage(), damager);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCombust(EntityCombustEvent event) {
        if (event.getEntity().getPersistentDataContainer().has(tag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEntityEvent event) {
        if (event.getRightClicked().getPersistentDataContainer().has(tag)) {
            event.setCancelled(true);
        }
    }

    /** Un mob de déguisement ne pond pas, ne laisse pas de neige derrière lui, ne se transforme pas. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(EntityDropItemEvent event) {
        if (event.getEntity().getPersistentDataContainer().has(tag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTrace(EntityBlockFormEvent event) {
        if (event.getEntity().getPersistentDataContainer().has(tag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTransform(EntityTransformEvent event) {
        if (event.getEntity().getPersistentDataContainer().has(tag)) {
            event.setCancelled(true);
        }
    }

    /** Les monstres laissent tranquille un des leurs. */
    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        if (event.getTarget() instanceof Player p) {
            Disguise d = active.get(p.getUniqueId());
            if (d != null && d.type != null) {
                event.setCancelled(true);
            }
        }
    }

    /** Monstre de déguisement resté dans un chunk après un crash : supprimé. */
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity e : event.getEntities()) {
            // Ceux d'aujourd'hui ne s'enregistrent jamais : un déguisement mis pendant le chargement de la zone reste
            if (e.isPersistent() && e.getPersistentDataContainer().has(tag)) {
                e.remove();
            }
        }
    }
}
