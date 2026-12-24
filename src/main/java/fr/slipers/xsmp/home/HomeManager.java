package fr.slipers.xsmp.home;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitRunnable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Homes : points de téléportation personnels (/home, /sethome, /delhome, /homes). Réservés pour l'instant à la
 * permission xsmp.home (les admins l'ont d'office). Les admins gèrent ceux de tout le monde dans un menu vanilla.
 * Données dans plugins/XSMP/homes.yml, réécrit à chaque changement.
 */
public final class HomeManager implements Listener {

    public static final String PERM = "xsmp.home";
    public static final String DEFAULT_NAME = "home";
    public static final int NAME_MAX = 20;
    /** Plafond absolu (les admins n'ont pas de limite réglable). */
    public static final int HARD_MAX = 54;

    /** Un home d'un joueur. */
    public static final class Home {
        final String id;
        String name;
        String world;
        double x;
        double y;
        double z;
        float yaw;
        float pitch;
        Material icon;
        long created;

        Home(String id, String name) {
            this.id = id;
            this.name = name;
            this.icon = Material.RED_BED;
            this.created = System.currentTimeMillis();
        }

        public String id() {
            return id;
        }

        public String name() {
            return name;
        }

        public String world() {
            return world;
        }

        public Material icon() {
            return icon;
        }

        public long created() {
            return created;
        }

        public int blockX() {
            return (int) Math.floor(x);
        }

        public int blockY() {
            return (int) Math.floor(y);
        }

        public int blockZ() {
            return (int) Math.floor(z);
        }

        /** Position du home, ou null si son monde n'est plus chargé. */
        public Location location() {
            World w = Bukkit.getWorld(world);
            return w == null ? null : new Location(w, x, y, z, yaw, pitch);
        }

        void moveTo(Location l) {
            world = l.getWorld().getName();
            x = l.getX();
            y = l.getY();
            z = l.getZ();
            yaw = l.getYaw();
            pitch = l.getPitch();
        }
    }

    /** Les homes d'un joueur. */
    private static final class Owner {
        String name;
        final LinkedHashMap<String, Home> homes = new LinkedHashMap<>();
    }

    private final XSMPPlugin plugin;
    private final File file;
    private final Map<UUID, Owner> owners = new HashMap<>();
    private final Map<UUID, BukkitRunnable> warmups = new HashMap<>();

    public HomeManager(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "homes.yml");
    }

    // ───────────────────────────── Réglages ─────────────────────────────

    public boolean allowed(Player p) {
        return p.hasPermission(PERM) || p.hasPermission(Perms.ADMIN);
    }

    /** Nombre de homes par joueur (config homes.max). */
    public int max() {
        return Math.max(1, Math.min(HARD_MAX, plugin.getConfig().getInt("homes.max", 3)));
    }

    /** Limite de ce joueur : les admins n'en ont pas (hors plafond absolu). */
    public int limit(Player p) {
        return p.hasPermission(Perms.ADMIN) ? HARD_MAX : max();
    }

    /** Secondes sans bouger avant la téléportation (0 = tout de suite). */
    public int delay() {
        return Math.max(0, Math.min(30, plugin.getConfig().getInt("homes.delay", 3)));
    }

    /** Interdire les homes dans le territoire d'une autre faction. */
    public boolean protectClaims() {
        return plugin.getConfig().getBoolean("homes.claims", true);
    }

    // ───────────────────────────── Lecture ─────────────────────────────

    public List<Home> homes(UUID owner) {
        Owner o = owners.get(owner);
        return o == null ? List.of() : new ArrayList<>(o.homes.values());
    }

    public int count(UUID owner) {
        Owner o = owners.get(owner);
        return o == null ? 0 : o.homes.size();
    }

    public int total() {
        int n = 0;
        for (Owner o : owners.values()) {
            n += o.homes.size();
        }
        return n;
    }

    /** Joueurs qui ont au moins un home, par nom. */
    public List<UUID> owners() {
        List<UUID> list = new ArrayList<>();
        for (Map.Entry<UUID, Owner> e : owners.entrySet()) {
            if (!e.getValue().homes.isEmpty()) {
                list.add(e.getKey());
            }
        }
        list.sort(Comparator.comparing(id -> ownerName(id).toLowerCase(Locale.ROOT)));
        return list;
    }

    public String ownerName(UUID owner) {
        Owner o = owners.get(owner);
        if (o != null && o.name != null) {
            return o.name;
        }
        String name = Bukkit.getOfflinePlayer(owner).getName();
        return name == null ? owner.toString().substring(0, 8) : name;
    }

    public Home find(UUID owner, String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        Owner o = owners.get(owner);
        if (o == null) {
            return null;
        }
        Home byId = o.homes.get(slug(query));
        if (byId != null) {
            return byId;
        }
        for (Home h : o.homes.values()) {
            if (h.name.equalsIgnoreCase(query.strip())) {
                return h;
            }
        }
        return null;
    }

    /** Nom proposé pour un nouveau home : « home », puis « home2 », « home3 »... */
    public String suggestName(UUID owner) {
        if (find(owner, DEFAULT_NAME) == null) {
            return DEFAULT_NAME;
        }
        for (int i = 2; i < HARD_MAX + 2; i++) {
            if (find(owner, DEFAULT_NAME + i) == null) {
                return DEFAULT_NAME + i;
            }
        }
        return "";
    }

    // ───────────────────────────── Actions (renvoient un message d'erreur ou null) ─────────────────────────────

    /** Pose un home là où est le joueur (ou le déplace s'il existe déjà). */
    public String set(Player p, String rawName) {
        if (!allowed(p)) {
            return "Tu n'as pas la permission d'utiliser les homes.";
        }
        String name = cleanName(rawName == null || rawName.isBlank() ? DEFAULT_NAME : rawName);
        String problem = checkName(name);
        if (problem != null) {
            return problem;
        }
        Location here = p.getLocation();
        problem = checkPlace(p, here);
        if (problem != null) {
            return problem;
        }
        Owner o = owner(p.getUniqueId());
        o.name = p.getName();
        Home existing = o.homes.get(slug(name));
        if (existing != null) {
            return move(p, p.getUniqueId(), existing);
        }
        if (o.homes.size() >= limit(p)) {
            return "Tu as déjà " + o.homes.size() + " home" + Text.s(o.homes.size()) + ", le maximum. Supprime-en un (/delhome <nom>) ou déplace-en un (/sethome <nom>).";
        }
        Home h = new Home(slug(name), name);
        h.moveTo(here);
        o.homes.put(h.id, h);
        if (!save()) {
            o.homes.remove(h.id);
            return "Impossible d'enregistrer les homes (voir la console).";
        }
        plugin.getLogger().info("[Homes] " + p.getName() + " a posé le home « " + name + " » en " + where(h) + ".");
        return null;
    }

    /** Déplace un home (de {@code owner}) à la position de {@code p}. */
    public String move(Player p, UUID owner, Home h) {
        Location here = p.getLocation();
        String problem = checkPlace(p, here);
        if (problem != null) {
            return problem;
        }
        Owner o = owners.get(owner);
        if (o == null || o.homes.get(h.id) != h) {
            return "Ce home n'existe plus.";
        }
        String oldWorld = h.world;
        double ox = h.x, oy = h.y, oz = h.z;
        float oyaw = h.yaw, opitch = h.pitch;
        h.moveTo(here);
        if (!save()) {
            h.world = oldWorld;
            h.x = ox;
            h.y = oy;
            h.z = oz;
            h.yaw = oyaw;
            h.pitch = opitch;
            return "Impossible d'enregistrer les homes (voir la console).";
        }
        plugin.getLogger().info("[Homes] " + p.getName() + " a déplacé le home « " + h.name + " » de " + ownerName(owner) + " en " + where(h) + ".");
        return null;
    }

    public String rename(UUID owner, Home h, String rawName) {
        String name = cleanName(rawName);
        String problem = checkName(name);
        if (problem != null) {
            return problem;
        }
        Owner o = owners.get(owner);
        if (o == null || o.homes.get(h.id) != h) {
            return "Ce home n'existe plus.";
        }
        String id = slug(name);
        Home other = o.homes.get(id);
        if (other != null && other != h) {
            return "Il y a déjà un home « " + other.name + " ».";
        }
        // L'identifiant suit le nom (pour /home <nom>) : on reconstruit la liste dans le même ordre
        LinkedHashMap<String, Home> before = new LinkedHashMap<>(o.homes);
        Home renamed = new Home(id, name);
        renamed.world = h.world;
        renamed.x = h.x;
        renamed.y = h.y;
        renamed.z = h.z;
        renamed.yaw = h.yaw;
        renamed.pitch = h.pitch;
        renamed.icon = h.icon;
        renamed.created = h.created;
        o.homes.clear();
        for (Map.Entry<String, Home> e : before.entrySet()) {
            if (e.getValue() == h) {
                o.homes.put(id, renamed);
            } else {
                o.homes.put(e.getKey(), e.getValue());
            }
        }
        if (!save()) {
            o.homes.clear();
            o.homes.putAll(before);
            return "Impossible d'enregistrer les homes (voir la console).";
        }
        return null;
    }

    public String setIcon(UUID owner, Home h, Material icon) {
        if (icon == null || icon.isAir() || !icon.isItem()) {
            return "Prends un objet en main pour en faire l'icône.";
        }
        Owner o = owners.get(owner);
        if (o == null || o.homes.get(h.id) != h) {
            return "Ce home n'existe plus.";
        }
        h.icon = icon;
        save();
        return null;
    }

    public String delete(UUID owner, Home h) {
        Owner o = owners.get(owner);
        if (o == null || o.homes.get(h.id) != h) {
            return "Ce home n'existe plus.";
        }
        o.homes.remove(h.id);
        if (!save()) {
            o.homes.put(h.id, h);
            return "Impossible d'enregistrer les homes (voir la console).";
        }
        plugin.getLogger().info("[Homes] Home « " + h.name + " » de " + ownerName(owner) + " supprimé.");
        return null;
    }

    /** Supprime tous les homes d'un joueur. */
    public String deleteAll(UUID owner) {
        Owner o = owners.remove(owner);
        if (o == null) {
            return null;
        }
        if (!save()) {
            owners.put(owner, o);
            return "Impossible d'enregistrer les homes (voir la console).";
        }
        plugin.getLogger().info("[Homes] Tous les homes de " + (o.name == null ? owner : o.name) + " supprimés.");
        return null;
    }

    // ───────────────────────────── Téléportation ─────────────────────────────

    /**
     * Téléporte {@code p} à un home. Sans bouger pendant {@link #delay()} secondes, sauf pour les admins
     * (et pour un admin qui va au home d'un autre joueur).
     */
    public String teleport(Player p, Home h) {
        if (!allowed(p)) {
            return "Tu n'as pas la permission d'utiliser les homes.";
        }
        if (p.isDead()) {
            return "Impossible pendant que tu es mort.";
        }
        if (plugin.applications().isWaiting(p)) {
            return "Impossible pendant une candidature.";
        }
        if (plugin.rules() != null && plugin.rules().isPending(p)) {
            return "Accepte d'abord le nouveau règlement.";
        }
        Location to = h.location();
        if (to == null) {
            return "Le monde de ce home (« " + h.world + " ») n'existe plus.";
        }
        cancelWarmup(p, null);
        int delay = p.hasPermission(Perms.ADMIN) ? 0 : delay();
        if (delay <= 0) {
            go(p, h, to);
            return null;
        }
        Location from = p.getLocation();
        String name = Text.escape(h.name);
        BukkitRunnable task = new BukkitRunnable() {
            int ticks = delay * 20;

            @Override
            public void run() {
                if (!p.isOnline()) {
                    warmups.remove(p.getUniqueId());
                    cancel();
                    return;
                }
                Location now = p.getLocation();
                if (now.getWorld() != from.getWorld() || now.distanceSquared(from) > 0.36) {
                    cancelWarmup(p, "Téléportation annulée : tu as bougé.");
                    return;
                }
                if (ticks <= 0) {
                    warmups.remove(p.getUniqueId());
                    cancel();
                    Location target = h.location();
                    if (target == null) {
                        Text.send(p, "<prefix><red>Le monde de ce home n'existe plus.");
                        return;
                    }
                    go(p, h, target);
                    return;
                }
                if (ticks % 20 == 0) {
                    p.sendActionBar(Text.mm("<#ffd27f>⌂ " + name + " <gray>dans <white>" + (ticks / 20) + " s <dark_gray>• <gray>ne bouge pas"));
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.4f, 1.6f);
                }
                ticks -= 5;
            }
        };
        warmups.put(p.getUniqueId(), task);
        task.runTaskTimer(plugin, 0L, 5L);
        Text.send(p, "<prefix><gray>Téléportation vers <#ffd27f>" + name + "</#ffd27f> dans <white>" + delay + " s</white> : ne bouge pas.");
        return null;
    }

    private void go(Player p, Home h, Location to) {
        if (p.isInsideVehicle()) {
            p.leaveVehicle();
        }
        String name = Text.escape(h.name);
        p.teleportAsync(to).thenAccept(ok -> {
            if (ok) {
                p.playSound(to, Sound.ENTITY_ENDERMAN_TELEPORT, 0.6f, 1.2f);
                p.sendActionBar(Text.mm("<#ffd27f>⌂ " + name));
            } else {
                Text.send(p, "<prefix><red>La téléportation vers <white>" + name + "</white> a échoué.");
            }
        });
    }

    private void cancelWarmup(Player p, String reason) {
        BukkitRunnable task = warmups.remove(p.getUniqueId());
        if (task == null) {
            return;
        }
        task.cancel();
        if (reason != null && p.isOnline()) {
            Text.send(p, "<prefix><red>" + reason);
            p.sendActionBar(Text.mm("<red>✖ Téléportation annulée"));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player p && warmups.containsKey(p.getUniqueId())) {
            cancelWarmup(p, "Téléportation annulée : tu as pris des dégâts.");
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        Owner o = owners.get(p.getUniqueId());
        if (o != null && !p.getName().equals(o.name)) {
            o.name = p.getName();
            save();
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        cancelWarmup(event.getPlayer(), null);
    }

    public void shutdown() {
        for (BukkitRunnable task : warmups.values()) {
            task.cancel();
        }
        warmups.clear();
    }

    // ───────────────────────────── Vérifications ─────────────────────────────

    private String checkPlace(Player p, Location l) {
        if (l.getWorld() == null) {
            return "Position invalide.";
        }
        if (plugin.applications().isWaiting(p) || l.getWorld().getName().equals(plugin.applications().worldName())) {
            return "Impossible de poser un home dans la salle d'attente.";
        }
        if (fr.slipers.xsmp.util.VoidWorlds.ours(l.getWorld())) {
            return "Impossible de poser un home ici.";
        }
        if (protectClaims() && !p.hasPermission(Perms.ADMIN) && plugin.claims() != null) {
            String owner = plugin.claims().ownerId(l);
            if (owner != null && !plugin.claims().isMember(p.getUniqueId(), owner)) {
                return "Tu ne peux pas poser de home dans le territoire d'une autre faction.";
            }
        }
        return null;
    }

    static String cleanName(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replaceAll("[<>\\\\§&:\"]", "").replaceAll("\\s+", " ").strip();
    }

    private static String checkName(String name) {
        if (name.isEmpty()) {
            return "Donne un nom au home.";
        }
        if (name.length() > NAME_MAX) {
            return "Nom trop long (" + NAME_MAX + " caractères max).";
        }
        if (slug(name).isEmpty()) {
            return "Nom invalide : utilise des lettres ou des chiffres.";
        }
        return null;
    }

    /** Identifiant d'un nom : minuscules sans accents, espaces en tirets (« Ma Base » → « ma-base »). */
    static String slug(String name) {
        String s = Normalizer.normalize(name.strip().toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        s = s.replaceAll("\\s+", "-").replaceAll("[^a-z0-9_-]", "");
        return s.length() > 32 ? s.substring(0, 32) : s;
    }

    public static String where(Home h) {
        return h.blockX() + " " + h.blockY() + " " + h.blockZ() + " (" + worldLabel(h.world) + ")";
    }

    public static String worldLabel(String world) {
        World w = world == null ? null : Bukkit.getWorld(world);
        if (w == null) {
            return world == null ? "?" : world;
        }
        return switch (w.getEnvironment()) {
            case NETHER -> "Nether";
            case THE_END -> "End";
            default -> w.equals(Bukkit.getWorlds().getFirst()) ? "Monde" : world;
        };
    }

    // ───────────────────────────── Fichier ─────────────────────────────

    private Owner owner(UUID id) {
        return owners.computeIfAbsent(id, k -> new Owner());
    }

    public void load() {
        owners.clear();
        if (!file.isFile()) {
            return;
        }
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection players = yml.getConfigurationSection("joueurs");
        if (players == null) {
            return;
        }
        int count = 0;
        for (String key : players.getKeys(false)) {
            UUID id;
            try {
                id = UUID.fromString(key);
            } catch (IllegalArgumentException e) {
                continue;
            }
            ConfigurationSection s = players.getConfigurationSection(key);
            if (s == null) {
                continue;
            }
            Owner o = new Owner();
            o.name = s.getString("nom");
            ConfigurationSection list = s.getConfigurationSection("homes");
            if (list != null) {
                for (String hid : list.getKeys(false)) {
                    ConfigurationSection hs = list.getConfigurationSection(hid);
                    if (hs == null || hs.getString("monde") == null) {
                        continue;
                    }
                    Home h = new Home(hid, hs.getString("nom", hid));
                    h.world = hs.getString("monde");
                    h.x = hs.getDouble("x");
                    h.y = hs.getDouble("y");
                    h.z = hs.getDouble("z");
                    h.yaw = (float) hs.getDouble("yaw");
                    h.pitch = (float) hs.getDouble("pitch");
                    Material icon = Material.matchMaterial(hs.getString("icone", "red_bed"));
                    h.icon = icon == null || !icon.isItem() ? Material.RED_BED : icon;
                    h.created = hs.getLong("cree");
                    o.homes.put(hid, h);
                    count++;
                }
            }
            if (!o.homes.isEmpty()) {
                owners.put(id, o);
            }
        }
        plugin.getLogger().info("Homes : " + count + " home(s) chargé(s).");
    }

    private boolean save() {
        YamlConfiguration yml = new YamlConfiguration();
        yml.options().setHeader(List.of("Homes XSMP (/home, /sethome). Se gèrent en jeu : /homes ou /xsmp homes."));
        for (Map.Entry<UUID, Owner> e : owners.entrySet()) {
            Owner o = e.getValue();
            if (o.homes.isEmpty()) {
                continue;
            }
            String base = "joueurs." + e.getKey();
            yml.set(base + ".nom", o.name);
            for (Home h : o.homes.values()) {
                String hb = base + ".homes." + h.id;
                yml.set(hb + ".nom", h.name);
                yml.set(hb + ".monde", h.world);
                yml.set(hb + ".x", round(h.x));
                yml.set(hb + ".y", round(h.y));
                yml.set(hb + ".z", round(h.z));
                yml.set(hb + ".yaw", round(h.yaw));
                yml.set(hb + ".pitch", round(h.pitch));
                yml.set(hb + ".icone", h.icon.getKey().getKey());
                yml.set(hb + ".cree", h.created);
            }
        }
        try {
            File dir = file.getParentFile();
            if (!dir.isDirectory() && !dir.mkdirs()) {
                throw new IOException("dossier " + dir + " impossible à créer");
            }
            File tmp = new File(dir, "homes.yml.tmp");
            yml.save(tmp);
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().warning("[Homes] Sauvegarde impossible : " + e.getMessage());
            return false;
        }
    }

    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
