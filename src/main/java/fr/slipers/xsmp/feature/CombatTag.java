package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Anti-déco combat (SMP seulement). Un coup donné à un joueur ou reçu d'un joueur (à la main, à l'arc, à la potion, à
 * la TNT, par son loup...) met les deux en combat pendant {@code combat-log.seconds} secondes, compte à rebours en bas
 * de l'écran, relancé à chaque coup. Se déconnecter pendant ce temps tue le joueur : son stuff part dans son coffre de
 * mort comme pour une mort normale, l'adversaire est compté comme son tueur, et le chat l'annonce.
 * <p>
 * En combat, rien de ce qui ferait fuir : pas de /home, de changement de serveur, de menu plein écran, de profil ni de
 * duel ({@code combat-log.blocked-commands}). Ne comptent pas : une expulsion (admin, anti-triche...), l'arrêt du
 * serveur et un départ décidé par XSMP (envoi au lobby pour une fermeture ou un redémarrage), ni les duels.
 */
public final class CombatTag implements Listener {

    private record Tag(long until, UUID foe, String foeName) {
    }

    private static final List<String> BLOCKED = List.of("home", "maison", "homes", "maisons", "listhomes",
            "lobby", "hub", "serveur", "smp", "survie", "servers", "serveurs", "profile", "profil", "profils", "profiles",
            "parametres", "parametre", "settings", "options", "reglages", "afk", "duel", "duels", "defi", "defier", "1v1",
            "ami", "amis", "friend", "friends", "noel", "noël", "christmas");

    private final XSMPPlugin plugin;
    private final Map<UUID, Tag> tags = new ConcurrentHashMap<>();
    /** Tués à l'instant pour s'être déconnectés en combat → nom de l'adversaire (message de mort). */
    private final Map<UUID, String> dying = new HashMap<>();
    /** Morts en se déconnectant : un mot à leur retour. */
    private final Set<UUID> punished = new HashSet<>();
    private BukkitTask task;

    public CombatTag(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
        }
        tags.clear();
    }

    public boolean enabled() {
        return !plugin.isLobby() && plugin.getConfig().getBoolean("combat-log.enabled", true);
    }

    public int seconds() {
        return Math.max(5, Math.min(60, plugin.getConfig().getInt("combat-log.seconds", 15)));
    }

    private Set<String> blocked() {
        List<String> list = plugin.getConfig().isList("combat-log.blocked-commands")
                ? plugin.getConfig().getStringList("combat-log.blocked-commands") : BLOCKED;
        Set<String> out = new HashSet<>();
        for (String s : list) {
            out.add(s.toLowerCase(Locale.ROOT).replaceFirst("^/", ""));
        }
        return out;
    }

    /** Secondes de combat qui lui restent (0 : pas en combat). */
    public int remaining(Player p) {
        Tag t = tags.get(p.getUniqueId());
        if (t == null || !enabled()) {
            return 0;
        }
        long left = t.until - System.currentTimeMillis();
        return left <= 0 ? 0 : (int) Math.ceil(left / 1000.0);
    }

    public boolean inCombat(Player p) {
        return remaining(p) > 0;
    }

    /** Vrai (et il est prévenu) s'il est en combat : à refuser, ce serait une façon de fuir. */
    public boolean refuse(Player p) {
        int left = remaining(p);
        if (left <= 0) {
            return false;
        }
        Text.send(p, "<prefix><red>⚔ Impossible en plein combat : attends encore <white>" + left + " s</white>.");
        return true;
    }

    /** XSMP l'envoie lui-même sur un autre serveur (fermeture, redémarrage...) : ce n'est pas une fuite. */
    public void forget(Player p) {
        tags.remove(p.getUniqueId());
    }

    // ───────────────────────────── Coups ─────────────────────────────

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        // Dégâts nuls (boule de neige, œuf) : pas un combat ; un coup paré au bouclier en est un
        if (!(event.getEntity() instanceof Player victim) || event.getDamage() <= 0 || !enabled()) {
            return;
        }
        Player attacker = attacker(event.getDamager());
        if (attacker == null || attacker.equals(victim) || !fighting(victim) || !fighting(attacker)
                || plugin.vanish().isVanished(attacker)) {
            return;
        }
        tag(victim, attacker);
        tag(attacker, victim);
    }

    /** Le joueur derrière ces dégâts : lui-même, son tir, sa potion, sa TNT ou son animal. */
    private static Player attacker(Entity damager) {
        if (damager instanceof Player p) {
            return p;
        }
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player p) {
            return p;
        }
        if (damager instanceof AreaEffectCloud cloud && cloud.getSource() instanceof Player p) {
            return p;
        }
        if (damager instanceof TNTPrimed tnt && tnt.getSource() instanceof Player p) {
            return p;
        }
        if (damager instanceof Tameable pet && pet.isTamed() && pet.getOwner() instanceof Player p) {
            return p;
        }
        return null;
    }

    /** Peut être en combat : en survie (ou aventure), vivant, pas en duel (le duel a ses propres règles). */
    private boolean fighting(Player p) {
        GameMode mode = p.getGameMode();
        return (mode == GameMode.SURVIVAL || mode == GameMode.ADVENTURE) && !p.isDead()
                && (plugin.duels() == null || plugin.duels().match(p.getUniqueId()) == null);
    }

    private void tag(Player p, Player foe) {
        boolean fresh = remaining(p) <= 0;
        tags.put(p.getUniqueId(), new Tag(System.currentTimeMillis() + seconds() * 1000L, foe.getUniqueId(), foe.getName()));
        if (fresh) {
            Text.send(p, "<prefix><red>⚔ En combat contre <white>" + Text.escape(foe.getName()) + "</white> !</red> <gray>Si tu te déconnectes"
                    + " avant <white>" + seconds() + " s</white> sans coup, tu meurs.");
            p.sendActionBar(Text.mm(bar(seconds())));
        }
    }

    private static String bar(int left) {
        return "<red>⚔ En combat <dark_gray>·</dark_gray> <white>" + left + " s</white> <dark_gray>·</dark_gray> <gray>ne te déconnecte pas";
    }

    /** Compte à rebours en bas de l'écran, puis le feu vert. */
    private void tick() {
        long now = System.currentTimeMillis();
        boolean on = enabled();
        for (Iterator<Map.Entry<UUID, Tag>> it = tags.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Tag> e = it.next();
            Player p = Bukkit.getPlayer(e.getKey());
            if (p == null) {
                it.remove();
                continue;
            }
            long left = e.getValue().until - now;
            if (left <= 0 || !on) {
                it.remove();
                p.sendActionBar(Text.mm("<green>✔ Tu n'es plus en combat."));
            } else {
                p.sendActionBar(Text.mm(bar((int) Math.ceil(left / 1000.0))));
            }
        }
    }

    // ───────────────────────────── Déconnexion ─────────────────────────────

    /** Avant tout le reste (copie d'inventaire pour le réseau, sauvegardes) : l'inventaire est déjà dans le coffre. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        Player p = event.getPlayer();
        Tag t = tags.remove(p.getUniqueId());
        if (t == null || t.until <= System.currentTimeMillis() || !enabled() || Bukkit.isStopping() || !fighting(p)) {
            return;
        }
        PlayerQuitEvent.QuitReason reason = event.getReason();
        if (reason != PlayerQuitEvent.QuitReason.DISCONNECTED && reason != PlayerQuitEvent.QuitReason.TIMED_OUT) {
            return; // expulsé : pas sa faute
        }
        Player foe = Bukkit.getPlayer(t.foe);
        if (foe != null && !foe.equals(p)) {
            p.setKiller(foe);
        }
        dying.put(p.getUniqueId(), t.foeName == null ? "" : t.foeName);
        p.setHealth(0);
        dying.remove(p.getUniqueId());
        punished.add(p.getUniqueId());
        plugin.getLogger().info(p.getName() + " s'est déconnecté en plein combat (contre " + t.foeName + ") : tué.");
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        Player p = event.getPlayer();
        tags.remove(p.getUniqueId());
        String foe = dying.get(p.getUniqueId());
        if (foe != null) {
            event.deathMessage(Text.mm("<red>☠</red> <white>" + Text.escape(p.getName()) + "</white> <gray>s'est déconnecté en plein combat"
                    + (foe.isEmpty() ? "" : " contre <white>" + Text.escape(foe) + "</white>") + "."));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (!punished.remove(p.getUniqueId())) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) {
                Text.send(p, "<prefix><red>☠ Tu t'es déconnecté en plein combat : tu es mort.</red> <gray>"
                        + (plugin.deathChests().enabled() ? "Ton stuff t'attend dans ton coffre de mort." : "Ton stuff est tombé là où tu étais."));
            }
        }, 60L);
    }

    // ───────────────────────────── Fuites ─────────────────────────────

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player p = event.getPlayer();
        if (remaining(p) <= 0) {
            return;
        }
        String label = event.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        int colon = label.indexOf(':');
        if (colon >= 0) {
            label = label.substring(colon + 1);
        }
        if (blocked().contains(label)) {
            event.setCancelled(true);
            refuse(p);
        }
    }
}
