package fr.slipers.xsmp.profile;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.io.File;
import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Profils d'inventaire des admins (et de ceux qui ont xsmp.profile) : plusieurs « vies » par joueur
 * (jouer, construire, modérer...). Changer de profil range l'état actuel dans le profil actif puis
 * charge l'autre : on ne perd jamais rien. Un fichier par joueur dans plugins/XSMP/profils/.
 */
public final class ProfileManager implements Listener {

    public static final String PERM = "xsmp.profile";
    public static final int NAME_MAX = 24;
    private static final long SWITCH_COOLDOWN_MS = 1500;

    /** Un profil d'un joueur. {@code state} est null pour le profil actif jamais encore rangé. */
    public static final class Profile {
        final String id;
        String name;
        Material icon;
        long created;
        long saved;
        ProfileState state;

        Profile(String id, String name, Material icon) {
            this.id = id;
            this.name = name;
            this.icon = icon;
            this.created = System.currentTimeMillis();
        }

        public String id() {
            return id;
        }

        public String name() {
            return name;
        }

        public Material icon() {
            return icon;
        }

        public long saved() {
            return saved;
        }

        public ProfileState state() {
            return state;
        }
    }

    /** Les profils d'un joueur. */
    private static final class Book {
        String active;
        Boolean teleport;
        final LinkedHashMap<String, Profile> profiles = new LinkedHashMap<>();
    }

    private final XSMPPlugin plugin;
    private final File dir;
    private final Map<UUID, Book> books = new HashMap<>();
    private final Map<UUID, Long> lastSwitch = new HashMap<>();

    public ProfileManager(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "profils");
    }

    public boolean allowed(Player p) {
        return p.hasPermission(PERM) || p.hasPermission(Perms.ADMIN);
    }

    public int max() {
        return Math.max(2, Math.min(28, plugin.getConfig().getInt("profiles.max", 10)));
    }

    // ───────────────────────────── Lecture ─────────────────────────────

    public List<Profile> profiles(Player p) {
        return new ArrayList<>(book(p).profiles.values());
    }

    public Profile active(Player p) {
        Book b = book(p);
        return b.profiles.get(b.active);
    }

    public String activeName(Player p) {
        Profile a = active(p);
        return a == null ? "Principal" : a.name;
    }

    public boolean isActive(Player p, Profile profile) {
        return profile.id.equals(book(p).active);
    }

    public Profile find(Player p, String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        Book b = book(p);
        Profile byId = b.profiles.get(slug(query));
        if (byId != null) {
            return byId;
        }
        for (Profile pr : b.profiles.values()) {
            if (pr.name.equalsIgnoreCase(query.strip())) {
                return pr;
            }
        }
        return null;
    }

    /** Téléporter à la position du profil quand on en change (réglage perso, défaut dans config.yml). */
    public boolean teleport(Player p) {
        Boolean t = book(p).teleport;
        return t != null ? t : plugin.getConfig().getBoolean("profiles.teleport", true);
    }

    public void setTeleport(Player p, boolean value) {
        book(p).teleport = value;
        write(p.getUniqueId());
    }

    // ───────────────────────────── Actions (renvoient un message d'erreur ou null) ─────────────────────────────

    public String create(Player p, String rawName, boolean copyCurrent, Material icon) {
        String name = cleanName(rawName);
        String problem = checkName(p, name, null);
        if (problem != null) {
            return problem;
        }
        Book b = book(p);
        if (b.profiles.size() >= max()) {
            return "Tu as déjà " + max() + " profils (le maximum).";
        }
        Profile pr = new Profile(slug(name), name, icon == null ? Material.CHEST : icon);
        pr.state = copyCurrent ? ProfileState.capture(p) : ProfileState.fresh(p);
        pr.saved = System.currentTimeMillis();
        b.profiles.put(pr.id, pr);
        if (!write(p.getUniqueId())) {
            b.profiles.remove(pr.id);
            return "Impossible d'enregistrer le fichier des profils (voir la console).";
        }
        plugin.getLogger().info("[Profils] " + p.getName() + " a créé le profil « " + name + " »" + (copyCurrent ? " (copie)" : "") + ".");
        return null;
    }

    /** Range l'état actuel dans le profil actif. */
    public String save(Player p) {
        Profile a = active(p);
        if (a == null) {
            return "Aucun profil actif.";
        }
        ProfileState before = a.state;
        long beforeSaved = a.saved;
        a.state = ProfileState.capture(p);
        a.saved = System.currentTimeMillis();
        if (!write(p.getUniqueId())) {
            a.state = before;
            a.saved = beforeSaved;
            return "Impossible d'enregistrer le fichier des profils (voir la console).";
        }
        return null;
    }

    public String switchTo(Player p, Profile target) {
        if (!allowed(p)) {
            return "Tu n'as pas la permission d'utiliser les profils.";
        }
        Book b = book(p);
        if (target == null || !b.profiles.containsKey(target.id)) {
            return "Ce profil n'existe pas.";
        }
        if (target.id.equals(b.active)) {
            return "Tu es déjà sur le profil « " + target.name + " ».";
        }
        if (p.isDead()) {
            return "Impossible pendant que tu es mort.";
        }
        if (plugin.applications().isWaiting(p)) {
            return "Impossible pendant une candidature.";
        }
        if (plugin.dungeons() != null && plugin.dungeons().busy(p)) {
            return "Pas pendant un donjon.";
        }
        long now = System.currentTimeMillis();
        Long last = lastSwitch.get(p.getUniqueId());
        if (last != null && now - last < SWITCH_COOLDOWN_MS) {
            return "Doucement : attends une seconde avant de rechanger de profil.";
        }
        ProfileState next = target.state == null ? ProfileState.fresh(p) : target.state;
        // Vérifie que le profil visé se lit bien AVANT de toucher au joueur
        try {
            ProfileState.decode(next.inventory, p.getInventory().getSize());
            ProfileState.decode(next.ender, p.getEnderChest().getSize());
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[Profils] Profil « " + target.name + " » de " + p.getName() + " illisible : " + e.getMessage());
            return "Le profil « " + target.name + " » est illisible (voir la console) : rien n'a changé.";
        }
        if (p.isInsideVehicle()) {
            p.leaveVehicle();
        }
        p.closeInventory();

        Profile current = b.profiles.get(b.active);
        ProfileState live = ProfileState.capture(p);
        ProfileState oldState = current == null ? null : current.state;
        long oldSaved = current == null ? 0 : current.saved;
        String oldActive = b.active;
        if (current != null) {
            current.state = live;
            current.saved = now;
        }
        b.active = target.id;
        if (!write(p.getUniqueId())) {
            if (current != null) {
                current.state = oldState;
                current.saved = oldSaved;
            }
            b.active = oldActive;
            return "Impossible d'enregistrer le fichier des profils (voir la console) : rien n'a changé.";
        }
        try {
            next.apply(p);
        } catch (RuntimeException e) {
            // On remet l'état d'avant : le joueur ne perd rien
            plugin.getLogger().warning("[Profils] Échec du chargement de « " + target.name + " » pour " + p.getName() + " : " + e.getMessage());
            live.apply(p);
            b.active = oldActive;
            write(p.getUniqueId());
            return "Le chargement du profil a échoué (voir la console) : tu es resté sur « " + (current == null ? "?" : current.name) + " ».";
        }
        lastSwitch.put(p.getUniqueId(), now);
        Location to = next.location();
        boolean moved = false;
        if (teleport(p) && to != null) {
            moved = p.teleport(to);
        }
        p.playSound(p.getLocation(), Sound.ITEM_ARMOR_EQUIP_GENERIC, 0.8f, 1.1f);
        Text.send(p, "<prefix><gray>Profil <#7bed9f>" + Text.escape(target.name) + "</#7bed9f> chargé"
                + (current == null ? "" : " <dark_gray>(« " + Text.escape(current.name) + " » sauvegardé)")
                + (moved ? "<gray>, téléporté à sa position." : "<gray>."));
        plugin.getLogger().info("[Profils] " + p.getName() + " : " + (current == null ? "?" : current.name) + " → " + target.name);
        return null;
    }

    public String rename(Player p, Profile profile, String rawName) {
        String name = cleanName(rawName);
        String problem = checkName(p, name, profile);
        if (problem != null) {
            return problem;
        }
        String old = profile.name;
        profile.name = name;
        if (!write(p.getUniqueId())) {
            profile.name = old;
            return "Impossible d'enregistrer le fichier des profils (voir la console).";
        }
        return null;
    }

    public String setIcon(Player p, Profile profile, Material icon) {
        if (icon == null || icon.isAir() || !icon.isItem()) {
            return "Prends un objet en main pour en faire l'icône.";
        }
        profile.icon = icon;
        write(p.getUniqueId());
        return null;
    }

    public String delete(Player p, Profile profile) {
        Book b = book(p);
        if (profile.id.equals(b.active)) {
            return "Tu ne peux pas supprimer le profil actif : change d'abord de profil.";
        }
        if (b.profiles.remove(profile.id) == null) {
            return "Ce profil n'existe plus.";
        }
        if (!write(p.getUniqueId())) {
            b.profiles.put(profile.id, profile);
            return "Impossible d'enregistrer le fichier des profils (voir la console).";
        }
        plugin.getLogger().info("[Profils] " + p.getName() + " a supprimé le profil « " + profile.name + " ».");
        return null;
    }

    // ───────────────────────────── Fichiers ─────────────────────────────

    private Book book(Player p) {
        return books.computeIfAbsent(p.getUniqueId(), id -> read(id));
    }

    private Book read(UUID id) {
        Book b = new Book();
        File f = new File(dir, id + ".yml");
        if (f.isFile()) {
            YamlConfiguration yml = YamlConfiguration.loadConfiguration(f);
            b.active = yml.getString("active");
            b.teleport = yml.isBoolean("teleport") ? yml.getBoolean("teleport") : null;
            ConfigurationSection list = yml.getConfigurationSection("profiles");
            if (list != null) {
                for (String key : list.getKeys(false)) {
                    ConfigurationSection s = list.getConfigurationSection(key);
                    if (s == null) {
                        continue;
                    }
                    Material icon = Material.matchMaterial(s.getString("icon", "chest"));
                    Profile pr = new Profile(key, s.getString("name", key), icon == null ? Material.CHEST : icon);
                    pr.created = s.getLong("created");
                    pr.saved = s.getLong("saved");
                    pr.state = s.isConfigurationSection("state") ? ProfileState.load(s.getConfigurationSection("state")) : null;
                    b.profiles.put(key, pr);
                }
            }
        }
        if (b.profiles.isEmpty()) {
            Profile main = new Profile("principal", "Principal", Material.GRASS_BLOCK);
            b.profiles.put(main.id, main);
        }
        if (b.active == null || !b.profiles.containsKey(b.active)) {
            b.active = b.profiles.keySet().iterator().next();
        }
        return b;
    }

    private boolean write(UUID id) {
        Book b = books.get(id);
        if (b == null) {
            return true;
        }
        YamlConfiguration yml = new YamlConfiguration();
        yml.options().setHeader(List.of("Profils d'inventaire XSMP de " + id + ". Ne pas modifier à la main."));
        yml.set("active", b.active);
        yml.set("teleport", b.teleport);
        for (Profile pr : b.profiles.values()) {
            String base = "profiles." + pr.id;
            yml.set(base + ".name", pr.name);
            yml.set(base + ".icon", pr.icon.getKey().getKey());
            yml.set(base + ".created", pr.created);
            yml.set(base + ".saved", pr.saved);
            if (pr.state != null) {
                pr.state.save(yml.createSection(base + ".state"));
            }
        }
        try {
            if (!dir.isDirectory() && !dir.mkdirs()) {
                throw new IOException("dossier " + dir + " impossible à créer");
            }
            File target = new File(dir, id + ".yml");
            File tmp = new File(dir, id + ".yml.tmp");
            yml.save(tmp);
            java.nio.file.Files.move(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().warning("[Profils] Sauvegarde impossible pour " + id + " : " + e.getMessage());
            return false;
        }
    }

    /** À la déconnexion : l'état du profil actif est mis à jour (copie de secours) puis libéré de la mémoire. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player p = event.getPlayer();
        UUID id = p.getUniqueId();
        lastSwitch.remove(id);
        Book b = books.get(id);
        if (b != null) {
            Profile a = b.profiles.get(b.active);
            if (a != null && a.state != null && !plugin.applications().isWaiting(p)) {
                a.state = ProfileState.capture(p);
                a.saved = System.currentTimeMillis();
                write(id);
            }
            books.remove(id);
        }
    }

    public void shutdown() {
        books.clear();
        lastSwitch.clear();
    }

    // ───────────────────────────── Noms ─────────────────────────────

    static String cleanName(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replaceAll("[<>\\\\§&]", "").replaceAll("\\s+", " ").strip();
    }

    private String checkName(Player p, String name, Profile self) {
        if (name.isEmpty()) {
            return "Donne un nom au profil.";
        }
        if (name.length() > NAME_MAX) {
            return "Nom trop long (" + NAME_MAX + " caractères max).";
        }
        String slug = slug(name);
        if (slug.isEmpty()) {
            return "Le nom doit contenir au moins une lettre ou un chiffre.";
        }
        if (List.of("sauver", "save", "menu", "liste", "list", "nouveau", "new", "aide", "help").contains(slug)) {
            return "« " + name + " » est réservé, choisis un autre nom.";
        }
        Profile other = book(p).profiles.get(slug);
        if (other != null && other != self) {
            return "Tu as déjà un profil « " + other.name + " ».";
        }
        if (self != null && !self.id.equals(slug)) {
            // L'identifiant reste celui d'origine ; seul le nom affiché change
            for (Profile pr : book(p).profiles.values()) {
                if (pr != self && pr.name.equalsIgnoreCase(name)) {
                    return "Tu as déjà un profil « " + pr.name + " ».";
                }
            }
        }
        return null;
    }

    /** « Build Créatif » → « build-creatif ». */
    static String slug(String name) {
        String s = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        s = s.replaceAll("[^a-z0-9_-]+", "-").replaceAll("-{2,}", "-").replaceAll("^-|-$", "");
        return s.length() > 32 ? s.substring(0, 32) : s;
    }
}
