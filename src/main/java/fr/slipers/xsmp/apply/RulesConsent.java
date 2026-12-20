package fr.slipers.xsmp.apply;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.gui.RulesScreen;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Le règlement du formulaire (questions « règlement ») : quand un admin le modifie, chaque joueur doit le relire et
 * l'accepter à sa prochaine connexion. En attendant, il ne peut ni bouger, ni agir, ni parler ; s'il refuse, il est
 * déconnecté (sans rien perdre) et le règlement lui sera reproposé. Les admins ne sont jamais concernés.
 */
public final class RulesConsent implements Listener {

    private static final Set<String> ALLOWED_COMMANDS = Set.of("reglement", "règlement", "regles", "règles", "rules");

    private final XSMPPlugin plugin;
    private final File file;
    /** Empreinte du règlement actuel (null : pas de règlement dans le formulaire). */
    private String current;
    /** Règlement en place quand cette fonction est arrivée : accepté d'office par les joueurs déjà là. */
    private String baseline;
    private long changedAt;
    private final Map<UUID, String> accepted = new HashMap<>();
    /** Joueurs connectés qui doivent accepter le nouveau règlement avant de jouer. */
    private final Set<UUID> pending = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> lastPrompt = new HashMap<>();
    private BukkitTask announce;

    public RulesConsent(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "reglement.yml");
    }

    public boolean enabled() {
        // Au lobby, le règlement se lit dans la candidature ; c'est le SMP qui demande de le réaccepter
        return !plugin.isLobby() && plugin.getConfig().getBoolean("applications.rules-reaccept", true);
    }

    // ───────────────────────────── Empreinte du règlement ─────────────────────────────

    /** Les questions « règlement » du formulaire, avec au moins une page. */
    public List<Question> rules() {
        return plugin.applications().questions().stream()
                .filter(q -> q.type() == Question.Type.RULES && q.pages().stream().anyMatch(page -> !page.isBlank()))
                .toList();
    }

    /** Empreinte du texte du règlement (titre et pages) : change dès qu'un mot change. */
    static String fingerprint(List<Question> rules) {
        if (rules.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (Question q : rules) {
            sb.append(q.id()).append('\u0000').append(q.text()).append('\u0000');
            for (String page : q.pages()) {
                sb.append(page.strip()).append('\u0001');
            }
            sb.append('\u0002');
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 12; i++) {
                hex.append(String.format("%02x", hash[i]));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Date de la dernière modification du règlement (0 : jamais modifié depuis l'arrivée de cette fonction). */
    public long changedAt() {
        return current == null || current.equals(baseline) ? 0 : changedAt;
    }

    /** Joueurs qui ont déjà accepté la version actuelle. */
    public int acceptedCount() {
        return current == null ? 0 : (int) accepted.values().stream().filter(current::equals).count();
    }

    // ───────────────────────────── Fichier ─────────────────────────────

    public void load() {
        accepted.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        baseline = y.getString("depart");
        current = y.getString("actuel");
        changedAt = y.getLong("modifie-le");
        ConfigurationSection s = y.getConfigurationSection("acceptes");
        if (s != null) {
            for (String key : s.getKeys(false)) {
                try {
                    accepted.put(UUID.fromString(key), s.getString(key));
                } catch (IllegalArgumentException ignored) {
                    // ligne invalide
                }
            }
        }
        String now = fingerprint(rules());
        if (!file.isFile()) {
            // Première fois : le règlement actuel est considéré comme accepté par tout le monde
            baseline = now;
            current = now;
            save();
        } else if (!java.util.Objects.equals(now, current)) {
            // Modifié pendant que le serveur était éteint (ou à la main dans candidatures.yml)
            changed(now);
        }
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Versions du règlement acceptées par les joueurs (ne pas modifier à la main).",
                "Supprimer ce fichier = le règlement actuel compte comme accepté par tout le monde."));
        y.set("depart", baseline);
        y.set("actuel", current);
        y.set("modifie-le", changedAt == 0 ? null : changedAt);
        accepted.forEach((id, hash) -> y.set("acceptes." + id, hash));
        try {
            y.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Impossible d'enregistrer reglement.yml : " + e.getMessage());
        }
    }

    // ───────────────────────────── Changement du règlement ─────────────────────────────

    /** Le formulaire vient d'être enregistré (menus, livre importé, éditeur web) : le règlement a-t-il changé ? */
    public void formSaved() {
        String now = fingerprint(rules());
        if (!java.util.Objects.equals(now, current)) {
            changed(now);
        }
    }

    private void changed(String now) {
        current = now;
        changedAt = System.currentTimeMillis();
        save();
        if (now == null) {
            plugin.getLogger().info("Règlement retiré du formulaire.");
            pending.clear();
            return;
        }
        plugin.getLogger().info("Règlement modifié : chaque joueur devra l'accepter à nouveau à sa prochaine connexion.");
        // On attend que l'admin ait fini ses retouches avant de prévenir les joueurs
        if (announce != null) {
            announce.cancel();
        }
        announce = Bukkit.getScheduler().runTaskLater(plugin, this::announceChange, 200L);
    }

    private void announceChange() {
        announce = null;
        if (!enabled() || current == null) {
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission(Perms.ADMIN)) {
                Text.send(p, "<prefix><#ffd27f>☰ Règlement modifié :</#ffd27f> <gray>chaque joueur devra l'accepter à nouveau à sa prochaine connexion.");
            } else if (mustAccept(p) && !pending.contains(p.getUniqueId())) {
                Text.send(p, "<prefix><#ffd27f>☰ Le règlement a changé.</#ffd27f> <gray>Tu devras le relire et l'accepter à ta prochaine connexion. "
                        + "<click:run_command:'/reglement'><hover:show_text:'<gray>Le lire et l\\'accepter maintenant'><#7bed9f><bold>[Le lire maintenant]</bold></hover></click>");
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.8f, 1.4f);
            }
        }
    }

    // ───────────────────────────── Joueurs ─────────────────────────────

    /** Ce joueur doit-il (re)accepter le règlement actuel ? */
    public boolean mustAccept(Player p) {
        if (!enabled() || current == null || p.hasPermission(Perms.ADMIN) || plugin.applications().isWaiting(p)) {
            return false;
        }
        return !current.equals(accepted.getOrDefault(p.getUniqueId(), baseline));
    }

    public boolean isPending(Player p) {
        return pending.contains(p.getUniqueId());
    }

    /** A déjà accepté la version actuelle (ou n'a rien à accepter). */
    public boolean upToDate(Player p) {
        return current == null || current.equals(accepted.getOrDefault(p.getUniqueId(), baseline));
    }

    /** Le joueur accepte le règlement actuel (ou une candidature l'envoie après l'avoir lu dans le formulaire). */
    public void accept(UUID id) {
        if (current == null) {
            return;
        }
        accepted.put(id, current);
        save();
        pending.remove(id);
    }

    public void accept(Player p) {
        boolean wasPending = pending.contains(p.getUniqueId());
        accept(p.getUniqueId());
        if (wasPending) {
            Text.send(p, "<prefix><green>✔ Merci d'avoir accepté le règlement.</green> <gray>Bon jeu !");
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.4f);
            plugin.getLogger().info(p.getName() + " a accepté le nouveau règlement.");
        }
    }

    /** Refus : déconnecté sans rien perdre, le règlement lui sera reproposé. */
    public void refuse(Player p) {
        plugin.getLogger().info(p.getName() + " a refusé le nouveau règlement (déconnecté).");
        p.kick(Text.mm("<server>\n\n<white>Le règlement du serveur a changé : tu dois l'accepter pour continuer à jouer."
                + "\n\n<gray>Reconnecte-toi quand tu veux pour le relire. Tu ne perds rien."));
    }

    private void prompt(Player p, boolean force) {
        long now = System.currentTimeMillis();
        Long last = lastPrompt.get(p.getUniqueId());
        if (!force && last != null && now - last < 2500) {
            return;
        }
        lastPrompt.put(p.getUniqueId(), now);
        new RulesScreen(plugin, p).open();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (!mustAccept(p)) {
            return;
        }
        pending.add(p.getUniqueId());
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && pending.contains(p.getUniqueId())) {
                Text.send(p, "<prefix><#ffd27f>☰ Le règlement a changé depuis ta dernière visite :</#ffd27f> <gray>lis-le et accepte-le pour continuer à jouer.");
                prompt(p, true);
            }
        }, 40L);
    }

    @EventHandler
    public void onPack(PlayerResourcePackStatusEvent event) {
        // L'écran de chargement du pack peut fermer le règlement : on le rouvre
        if (event.getStatus() == PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED && pending.contains(event.getPlayer().getUniqueId())) {
            Player p = event.getPlayer();
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && pending.contains(p.getUniqueId())) {
                    prompt(p, true);
                }
            }, 10L);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        pending.remove(event.getPlayer().getUniqueId());
        lastPrompt.remove(event.getPlayer().getUniqueId());
    }

    // ───────────────────────────── En attendant l'acceptation : rien ne bouge ─────────────────────────────

    private boolean blocked(Player p) {
        return pending.contains(p.getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!blocked(event.getPlayer())) {
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getX() != to.getX() || from.getY() < to.getY() || from.getZ() != to.getZ()) {
            // On peut tourner la tête (et tomber), pas se déplacer
            Location back = from.clone();
            back.setYaw(to.getYaw());
            back.setPitch(to.getPitch());
            back.setY(Math.min(from.getY(), to.getY()));
            event.setTo(back);
            prompt(event.getPlayer(), false);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (blocked(event.getPlayer())) {
            event.setCancelled(true);
            prompt(event.getPlayer(), false);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (blocked(event.getPlayer())) {
            event.setCancelled(true);
            prompt(event.getPlayer(), false);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (blocked(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (blocked(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (blocked(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        // Le temps de lire, le joueur ne risque rien
        if (event.getEntity() instanceof Player p && blocked(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player p && blocked(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (!blocked(event.getPlayer())) {
            return;
        }
        String label = event.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        int colon = label.indexOf(':');
        if (colon >= 0) {
            label = label.substring(colon + 1);
        }
        if (!ALLOWED_COMMANDS.contains(label)) {
            event.setCancelled(true);
            Text.send(event.getPlayer(), "<prefix><gray>Accepte d'abord le nouveau règlement : <white>/reglement");
            prompt(event.getPlayer(), true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player p = event.getPlayer();
        if (blocked(p)) {
            event.setCancelled(true);
            Bukkit.getScheduler().runTask(plugin, () -> {
                Text.send(p, "<prefix><gray>Accepte d'abord le nouveau règlement pour pouvoir parler : <white>/reglement");
                prompt(p, true);
            });
        }
    }
}
