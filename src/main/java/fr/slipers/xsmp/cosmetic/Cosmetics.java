package fr.slipers.xsmp.cosmetic;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.net.Network;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.advancement.AdvancementDisplay;
import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * XCoins et cosmétiques. Le lobby tient les comptes (cosmetiques.yml) : le SMP lui envoie ce qui s'y gagne et reçoit
 * en retour ce que chacun porte, pour le montrer. Les XCoins se gagnent en jouant, jamais en payant.
 * <p>
 * Gains : 5 par tranche de 10 min de jeu actif (rien en AFK), 10 à la première connexion du jour (+5 par jour de
 * série, 40 au plus), 15 par duel gagné et 3 par duel perdu (pas contre un bot), 20 par défi du jour, 10 par progrès
 * du SMP.
 */
public final class Cosmetics implements Listener {

    /** La pièce XCoin (police du pack), à mettre après un montant. */
    public static final String COIN = "<font:xsmp:icons>\ue201</font>";
    public static final int ACTIVE_STEP = 5;
    public static final int ACTIVE_MINUTES = 10;
    public static final int DUEL_WIN = 15;
    public static final int DUEL_LOSS = 3;
    public static final int DAILY = 20;
    public static final int ADVANCEMENT = 10;

    /** Le compte d'un joueur. Au SMP : copie de celui du lobby (ce qu'il porte, pour le montrer). */
    public static final class Wallet {
        String name = "?";
        long coins;
        final EnumSet<Cosmetic> owned = EnumSet.noneOf(Cosmetic.class);
        final EnumMap<Cosmetic.Slot, Cosmetic> worn = new EnumMap<>(Cosmetic.Slot.class);
        long lastDay = -1;
        int streak;
        /** Il a choisi de ne pas montrer ses cosmétiques (/parametres). */
        boolean hidden;

        public long coins() {
            return coins;
        }

        public boolean owns(Cosmetic c) {
            return owned.contains(c);
        }

        public Cosmetic worn(Cosmetic.Slot slot) {
            return worn.get(slot);
        }

        public Collection<Cosmetic> wornAll() {
            return worn.values();
        }

        public boolean wears(Cosmetic c) {
            return worn.get(c.slot) == c;
        }

        public int streak() {
            return streak;
        }
    }

    private final XSMPPlugin plugin;
    private final File file;
    private final Map<UUID, Wallet> wallets = new ConcurrentHashMap<>();
    private boolean dirty;
    /** Activité : dernier geste, dernière position vue, minutes actives depuis le dernier gain. */
    private final Map<UUID, Long> activeAt = new HashMap<>();
    private final Map<UUID, Location> lastSeen = new HashMap<>();
    private final Map<UUID, Integer> activeMinutes = new HashMap<>();
    /** SMP : gains pas encore envoyés au lobby (réseau pas encore prêt). */
    private final List<JsonObject> pending = new ArrayList<>();
    private final CosmeticRenderer renderer;
    private final List<BukkitTask> tasks = new ArrayList<>();
    /** Changement d'un compte (pour redessiner l'onglet Cosmétiques). */
    private java.util.function.Consumer<UUID> listener = id -> {
    };

    public Cosmetics(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "cosmetiques.yml");
        this.renderer = new CosmeticRenderer(plugin, this);
    }

    public void start() {
        load();
        Network net = plugin.network();
        if (net != null) {
            net.on("xcoins-notice", (carrier, b) -> {
                Player p = Bukkit.getPlayer(UUID.fromString(b.get("player").getAsString()));
                if (p != null) {
                    announce(p, b.get("amount").getAsInt(), b.get("reason").getAsString());
                }
            });
            if (plugin.isLobby()) {
                net.on("xcoins", (carrier, b) -> received(b));
            } else {
                net.on("cosmetics-state", (carrier, b) -> state(b));
                net.onChange(this::flush);
            }
        }
        Bukkit.getPluginManager().registerEvents(renderer, plugin);
        renderer.start();
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, this::sample, 20L, 20L));
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, this::minute, 1200L, 1200L));
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (dirty) {
                save();
            }
        }, 600L, 600L));
        for (Player p : Bukkit.getOnlinePlayers()) {
            activeAt.put(p.getUniqueId(), System.currentTimeMillis());
        }
    }

    public void shutdown() {
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        renderer.shutdown();
        if (dirty) {
            save();
        }
    }

    public void onChange(java.util.function.Consumer<UUID> l) {
        this.listener = l;
    }

    /** Ce serveur tient les comptes (le lobby). */
    public boolean authority() {
        return plugin.isLobby();
    }

    public Wallet wallet(UUID id) {
        return wallets.get(id);
    }

    /** Le compte de ce joueur, créé vide s'il n'en a pas. */
    public Wallet walletOf(UUID id, String name) {
        Wallet w = wallets.computeIfAbsent(id, k -> new Wallet());
        if (name != null) {
            w.name = name;
        }
        return w;
    }

    public CosmeticRenderer renderer() {
        return renderer;
    }

    // ───────────────────────────── Gains ─────────────────────────────

    /** Ce joueur gagne {@code amount} XCoins (au SMP : envoyés au lobby, annoncés tout de suite). */
    public void gain(UUID id, String name, int amount, String reason) {
        if (amount <= 0) {
            return;
        }
        if (authority()) {
            add(id, name, amount);
            notice(id, amount, reason);
            return;
        }
        Player p = Bukkit.getPlayer(id);
        if (p != null) {
            announce(p, amount, reason);
        }
        JsonObject b = new JsonObject();
        b.addProperty("kind", "gain");
        b.addProperty("player", id.toString());
        b.addProperty("name", name);
        b.addProperty("amount", amount);
        toLobby(b);
    }

    private void add(UUID id, String name, long amount) {
        Wallet w = walletOf(id, name);
        w.coins = Math.max(0, w.coins + amount);
        changed(id);
    }

    /** Première connexion du jour : 10 XCoins, +5 par jour de série (40 au plus). */
    private void login(UUID id, String name) {
        Wallet w = walletOf(id, name);
        long today = LocalDate.now().toEpochDay();
        if (w.lastDay >= today) {
            return;
        }
        w.streak = w.lastDay == today - 1 ? w.streak + 1 : 1;
        w.lastDay = today;
        int amount = Math.min(40, 10 + 5 * (w.streak - 1));
        w.coins += amount;
        changed(id);
        notice(id, amount, w.streak > 1 ? "connexion du jour · série de " + w.streak + " jours" : "connexion du jour");
    }

    /** Admin : solde mis à {@code value}, ou changé de {@code value} si {@code relative}. Renvoie le nouveau solde. */
    public long adminSet(UUID id, String name, long value, boolean relative) {
        if (!authority()) {
            JsonObject b = new JsonObject();
            b.addProperty("kind", "admin");
            b.addProperty("player", id.toString());
            b.addProperty("name", name);
            b.addProperty("value", value);
            b.addProperty("relative", relative);
            toLobby(b);
            return -1;
        }
        Wallet w = walletOf(id, name);
        w.coins = Math.max(0, relative ? w.coins + value : value);
        changed(id);
        return w.coins;
    }

    /** Le lobby reçoit ce qui s'est passé au SMP. */
    private void received(JsonObject b) {
        UUID id = UUID.fromString(b.get("player").getAsString());
        String name = b.has("name") ? b.get("name").getAsString() : null;
        switch (b.get("kind").getAsString()) {
            case "gain" -> add(id, name, b.get("amount").getAsInt());
            case "login" -> login(id, name);
            // Le SMP vient de recevoir ce joueur : il veut son compte à jour (ce qu'il porte)
            case "sync" -> pushState(id);
            case "visible" -> setVisible(id, b.get("value").getAsBoolean());
            case "grant" -> give(id, name, Cosmetic.parse(b.get("cosmetic").getAsString()));
            case "admin" -> adminSet(id, name, b.get("value").getAsLong(), b.get("relative").getAsBoolean());
            default -> {
            }
        }
    }

    private void toLobby(JsonObject b) {
        Network net = plugin.network();
        if (net != null && net.active()) {
            net.toServer("@lobby", "xcoins", b, true);
        } else {
            synchronized (pending) {
                pending.add(b);
                while (pending.size() > 500) {
                    pending.removeFirst();
                }
            }
        }
    }

    private void flush() {
        Network net = plugin.network();
        if (net == null || !net.active()) {
            return;
        }
        List<JsonObject> list;
        synchronized (pending) {
            list = new ArrayList<>(pending);
            pending.clear();
        }
        list.forEach(b -> net.toServer("@lobby", "xcoins", b, true));
    }

    /** Annonce discrète du gain, là où est le joueur. */
    private void notice(UUID id, int amount, String reason) {
        Player p = Bukkit.getPlayer(id);
        if (p != null) {
            announce(p, amount, reason);
            return;
        }
        Network net = plugin.network();
        if (net != null && net.active()) {
            JsonObject b = new JsonObject();
            b.addProperty("player", id.toString());
            b.addProperty("amount", amount);
            b.addProperty("reason", reason);
            net.toPlayer(id, "xcoins-notice", b);
        }
    }

    private void announce(Player p, int amount, String reason) {
        p.sendActionBar(Text.mm("<gold>+" + amount + " " + COIN + " <gray>" + Text.escape(reason)));
    }

    // ───────────────────────────── Achats ─────────────────────────────

    /** Achète ce cosmétique (lobby). Renvoie la raison si ce n'est pas possible. */
    public String buy(Player p, Cosmetic c) {
        if (!authority()) {
            return "Les cosmétiques s'achètent au lobby.";
        }
        Wallet w = walletOf(p.getUniqueId(), p.getName());
        if (w.owned.contains(c)) {
            return null;
        }
        if (c.earned()) {
            return c.about;
        }
        if (w.coins < c.price) {
            return "Il te manque " + (c.price - w.coins) + " XCoins.";
        }
        w.coins -= c.price;
        w.owned.add(c);
        w.worn.put(c.slot, c);
        changed(p.getUniqueId());
        return null;
    }

    /**
     * Un cosmétique gagné en jeu. Vrai s'il ne l'avait pas encore, d'après ce que sait ce serveur ; le lobby, qui tient les
     * comptes, est prévenu à chaque fois (il a pu manquer la première).
     */
    public boolean grant(Player p, Cosmetic c) {
        UUID id = p.getUniqueId();
        boolean fresh = give(id, p.getName(), c);
        if (!authority()) {
            JsonObject b = new JsonObject();
            b.addProperty("kind", "grant");
            b.addProperty("player", id.toString());
            b.addProperty("name", p.getName());
            b.addProperty("cosmetic", c.name());
            toLobby(b);
        }
        return fresh;
    }

    private boolean give(UUID id, String name, Cosmetic c) {
        Wallet w = walletOf(id, name);
        if (c == null || !w.owned.add(c)) {
            return false;
        }
        w.worn.putIfAbsent(c.slot, c);
        changed(id);
        return true;
    }

    /** Porte ce cosmétique (il remplace celui du même emplacement), ou l'enlève. */
    public void wear(Player p, Cosmetic c, boolean on) {
        Wallet w = walletOf(p.getUniqueId(), p.getName());
        if (on && !w.owned.contains(c)) {
            return;
        }
        if (on) {
            w.worn.put(c.slot, c);
        } else if (w.worn.get(c.slot) == c) {
            w.worn.remove(c.slot);
        }
        changed(p.getUniqueId());
    }

    /** Ses cosmétiques se voient en jeu (réglage de /parametres, gardé avec son compte : le même au lobby et au SMP). */
    public boolean visible(UUID id) {
        Wallet w = wallets.get(id);
        return w == null || !w.hidden;
    }

    public void setVisible(UUID id, boolean on) {
        walletOf(id, null).hidden = !on;
        changed(id);
        if (!authority()) {
            JsonObject b = new JsonObject();
            b.addProperty("kind", "visible");
            b.addProperty("player", id.toString());
            b.addProperty("value", on);
            toLobby(b);
        }
    }

    /** Son apparence change (déguisement) : sa tenue est refaite tout de suite. */
    public void refresh(Player p) {
        renderer.refresh(p.getUniqueId());
    }

    /** Ce qu'il porte sur la tête et qui se voit, ou null. */
    public Cosmetic shownHead(UUID id) {
        Wallet w = wallets.get(id);
        return w == null || w.hidden ? null : w.worn.get(Cosmetic.Slot.HEAD);
    }

    private void changed(UUID id) {
        dirty = true;
        renderer.refresh(id);
        if (authority()) {
            pushState(id);
        }
        listener.accept(id);
    }

    /** Le lobby envoie au SMP le compte de ce joueur (ce qu'il porte, son solde). */
    private void pushState(UUID id) {
        Network net = plugin.network();
        Wallet w = wallets.get(id);
        if (net == null || !net.active() || w == null) {
            return;
        }
        JsonObject b = new JsonObject();
        b.addProperty("player", id.toString());
        b.addProperty("name", w.name);
        b.addProperty("coins", w.coins);
        JsonArray owned = new JsonArray();
        w.owned.forEach(c -> owned.add(c.name()));
        b.add("owned", owned);
        JsonObject worn = new JsonObject();
        w.worn.forEach((s, c) -> worn.addProperty(s.name(), c.name()));
        b.add("worn", worn);
        b.addProperty("hidden", w.hidden);
        net.toServer("@survie", "cosmetics-state", b, true);
    }

    /** Le SMP reçoit le compte d'un joueur. */
    private void state(JsonObject b) {
        UUID id = UUID.fromString(b.get("player").getAsString());
        Wallet w = walletOf(id, b.get("name").getAsString());
        w.coins = b.get("coins").getAsLong();
        w.owned.clear();
        for (JsonElement e : b.getAsJsonArray("owned")) {
            Cosmetic c = Cosmetic.parse(e.getAsString());
            if (c != null) {
                w.owned.add(c);
            }
        }
        w.worn.clear();
        for (Map.Entry<String, JsonElement> e : b.getAsJsonObject("worn").entrySet()) {
            Cosmetic c = Cosmetic.parse(e.getValue().getAsString());
            if (c != null) {
                w.worn.put(c.slot, c);
            }
        }
        w.hidden = b.has("hidden") && b.get("hidden").getAsBoolean();
        changed(id);
    }

    // ───────────────────────────── Activité ─────────────────────────────

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        activeAt.put(p.getUniqueId(), System.currentTimeMillis());
        if (!authority()) {
            // Le compte peut avoir changé pendant que ce serveur était éteint ou sans lien avec le lobby
            JsonObject sync = new JsonObject();
            sync.addProperty("kind", "sync");
            sync.addProperty("player", p.getUniqueId().toString());
            sync.addProperty("name", p.getName());
            toLobby(sync);
        }
        // Un peu après l'arrivée : le gain du jour se voit
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) {
                return;
            }
            if (authority()) {
                login(p.getUniqueId(), p.getName());
            } else {
                JsonObject b = new JsonObject();
                b.addProperty("kind", "login");
                b.addProperty("player", p.getUniqueId().toString());
                b.addProperty("name", p.getName());
                toLobby(b);
            }
        }, 200L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        activeAt.remove(id);
        lastSeen.remove(id);
        activeMinutes.remove(id);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Bukkit.getScheduler().runTask(plugin, () -> activeAt.put(id, System.currentTimeMillis()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        activeAt.put(event.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent event) {
        activeAt.put(event.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    /** Chaque seconde : un joueur qui a bougé ou tourné la tête est actif. */
    private void sample() {
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            Location at = p.getLocation();
            Location before = lastSeen.put(p.getUniqueId(), at);
            if (before != null && before.getWorld() == at.getWorld() && (before.distanceSquared(at) > 0.01
                    || Math.abs(before.getYaw() - at.getYaw()) > 0.5 || Math.abs(before.getPitch() - at.getPitch()) > 0.5)) {
                activeAt.put(p.getUniqueId(), now);
            }
        }
    }

    /** Chaque minute : une minute active de plus ; toutes les 10, des XCoins. */
    private void minute() {
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            Long at = activeAt.get(id);
            boolean afk = plugin.afk() != null && !plugin.isLobby() && plugin.afk().isAfk(id);
            if (at == null || now - at > 75_000 || afk) {
                continue;
            }
            int m = activeMinutes.merge(id, 1, Integer::sum);
            if (m >= ACTIVE_MINUTES) {
                activeMinutes.put(id, 0);
                gain(id, p.getName(), ACTIVE_STEP, "temps de jeu");
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onAdvancement(PlayerAdvancementDoneEvent event) {
        if (plugin.isLobby()) {
            return;
        }
        AdvancementDisplay display = event.getAdvancement().getDisplay();
        if (display == null || !display.doesAnnounceToChat() || event.getAdvancement().getKey().getKey().startsWith("recipes/")) {
            return;
        }
        Player p = event.getPlayer();
        gain(p.getUniqueId(), p.getName(), ADVANCEMENT, "progrès");
    }

    // ───────────────────────────── Fichier ─────────────────────────────

    private void load() {
        wallets.clear();
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection players = yml.getConfigurationSection("players");
        if (players == null) {
            return;
        }
        for (String key : players.getKeys(false)) {
            ConfigurationSection s = players.getConfigurationSection(key);
            UUID id;
            try {
                id = UUID.fromString(key);
            } catch (IllegalArgumentException e) {
                continue;
            }
            if (s == null) {
                continue;
            }
            Wallet w = new Wallet();
            w.name = s.getString("name", "?");
            w.coins = s.getLong("coins");
            for (String o : s.getStringList("owned")) {
                Cosmetic c = Cosmetic.parse(o);
                Integer refund = Cosmetic.REMOVED.get(o.trim().toUpperCase(java.util.Locale.ROOT));
                if (c != null) {
                    w.owned.add(c);
                } else if (refund != null && authority()) {
                    // Retiré du jeu (ailes, épées) : remboursé une fois, il disparaît du compte à la sauvegarde
                    w.coins += refund;
                    dirty = true;
                    plugin.getLogger().info("Cosmétiques : " + w.name + " remboursé de " + refund + " XCoins (" + o + " retiré du jeu).");
                }
            }
            ConfigurationSection worn = s.getConfigurationSection("worn");
            if (worn != null) {
                for (String slot : worn.getKeys(false)) {
                    Cosmetic c = Cosmetic.parse(worn.getString(slot));
                    if (c != null) {
                        w.worn.put(c.slot, c);
                    }
                }
            }
            w.lastDay = s.getLong("lastDay", -1);
            w.streak = s.getInt("streak");
            w.hidden = s.getBoolean("hidden");
            wallets.put(id, w);
        }
        if (dirty) {
            save(); // un remboursement ne doit jamais compter deux fois
        }
    }

    private void save() {
        dirty = false;
        YamlConfiguration yml = new YamlConfiguration();
        yml.options().setHeader(List.of("XCoins et cosmétiques de chaque joueur (" + (authority() ? "comptes du réseau" : "copie reçue du lobby") + ")."));
        wallets.forEach((id, w) -> {
            String k = "players." + id + ".";
            yml.set(k + "name", w.name);
            yml.set(k + "coins", w.coins);
            yml.set(k + "owned", w.owned.stream().map(Enum::name).toList());
            w.worn.forEach((s, c) -> yml.set(k + "worn." + s.name(), c.name()));
            yml.set(k + "lastDay", w.lastDay);
            yml.set(k + "streak", w.streak);
            yml.set(k + "hidden", w.hidden ? true : null);
        });
        try {
            yml.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("cosmetiques.yml : " + e.getMessage());
        }
    }
}
