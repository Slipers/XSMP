package fr.slipers.xsmp.duel;

import com.google.gson.JsonObject;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.discord.DiscordEvent;
import fr.slipers.xsmp.net.Network;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Duels à enjeu, côté SMP. Deux joueurs du SMP posent chacun une mise dans une fenêtre d'échange ; quand les deux ont
 * validé, les mises sont mises de côté ici (enregistrées dans {@code enjeux.yml}), une copie de leur inventaire part au
 * lobby avec eux, et ils s'y battent avec. Rien de leur vrai inventaire ne bouge : seule la mise change de main. Le
 * lobby renvoie le résultat ; le gagnant reçoit les deux mises à son retour au SMP. Duel annulé, ou pas de nouvelles du
 * lobby au bout d'un moment : chacun récupère sa mise.
 */
public final class Stakes implements Listener {

    /**
     * Une mise de côté pendant le duel. {@code remote} : mise posée au lobby (avec une copie de l'inventaire du SMP) ; les
     * objets sont encore dans l'inventaire du SMP des joueurs et en sont retirés à leur prochaine venue.
     */
    record Pot(String id, UUID a, String aName, UUID b, String bName, List<ItemStack> stakeA, List<ItemStack> stakeB, int rounds, long since,
               boolean remote) {
        String name(UUID id) {
            return id.equals(a) ? aName : bName;
        }
    }

    private static final int SIZE = 54;
    private static final int READY = 45;
    private static final int INFO = 47;
    private static final int CANCEL = 49;
    private static final int ROUNDS = 51;
    private static final int OTHER = 53;
    /** Les deux ont validé : encore 3 secondes pour changer d'avis. */
    private static final int COUNTDOWN = 60;

    private final XSMPPlugin plugin;
    private final File file;
    private final Map<String, Pot> pots = new LinkedHashMap<>();
    /** Objets à donner (gains, mises rendues) dès que le joueur est là et a de la place. */
    private final Map<UUID, List<ItemStack>> payouts = new HashMap<>();
    private final Map<UUID, Trade> trades = new HashMap<>();
    /** SMP : objets misés au lobby, à retirer de l'inventaire du joueur à sa prochaine venue. */
    private final Map<UUID, List<ItemStack>> debits = new HashMap<>();
    /** Au lobby, la fenêtre de mise travaille sur des copies (les vrais objets restent au SMP). */
    private final boolean lobby;
    private BukkitTask task;

    public Stakes(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "enjeux.yml");
        this.lobby = plugin.isLobby();
    }

    public void start() {
        Network net = plugin.network();
        if (!lobby) {
            load();
            if (net != null) {
                net.on("stake-result", (carrier, b) -> result(b));
                net.on("stake-open", (carrier, b) -> openRemote(b));
            }
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 5L, 5L);
    }

    /** Au tick suivant, ou tout de suite si le plugin s'arrête (on ne peut plus rien programmer). */
    private void soon(Runnable r) {
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, r);
        } else {
            r.run();
        }
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
        }
        for (Trade t : List.copyOf(trades.values())) {
            cancel(t, "le serveur redémarre");
        }
        if (!lobby) {
            save();
        }
    }

    public boolean enabled() {
        return plugin.getConfig().getBoolean("duels.enjeu.enabled", true);
    }

    /** A-t-il une mise en cours (fenêtre ouverte ou duel pas encore réglé) ? */
    public boolean involved(UUID id) {
        if (trades.containsKey(id)) {
            return true;
        }
        for (Pot p : pots.values()) {
            if (p.a.equals(id) || p.b.equals(id)) {
                return true;
            }
        }
        return false;
    }

    // ───────────────────────────── Fenêtre d'échange ─────────────────────────────

    private static final class Trade {
        final UUID[] who = new UUID[2];
        final String[] names = new String[2];
        final View[] views = new View[2];
        final boolean[] ready = new boolean[2];
        final int rounds;
        int countdown = -1;
        boolean done;
        boolean syncing;
        /** Ouverte au lobby, sur une copie des inventaires du SMP. */
        boolean lobby;
        MapPick map = MapPick.RANDOM;

        Trade(Player a, Player b, int rounds) {
            who[0] = a.getUniqueId();
            who[1] = b.getUniqueId();
            names[0] = a.getName();
            names[1] = b.getName();
            this.rounds = rounds;
        }

        int side(UUID id) {
            return who[0].equals(id) ? 0 : 1;
        }
    }

    /** La fenêtre telle que la voit un des deux (sa mise à gauche, celle de l'autre à droite). */
    static final class View implements InventoryHolder {
        private final Trade trade;
        private final int side;
        private Inventory inventory;

        private View(Trade trade, int side) {
            this.trade = trade;
            this.side = side;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    /** Sa mise : les 4 colonnes de gauche des 5 premières lignes. */
    private static boolean mine(int slot) {
        return slot >= 0 && slot < 45 && slot % 9 < 4;
    }

    /** Ouvre la fenêtre de mise pour les deux (défi à enjeu accepté). Null si c'est parti, sinon pourquoi pas. */
    public String open(Player a, Player b, int rounds) {
        if (!enabled()) {
            return "Les duels à enjeu sont désactivés.";
        }
        Network net = plugin.network();
        if (net == null || !net.hasLobby()) {
            return "Aucun lobby joignable pour le duel.";
        }
        if (involved(a.getUniqueId()) || involved(b.getUniqueId())) {
            return "Une mise est déjà en cours pour l'un de vous deux.";
        }
        Trade t = new Trade(a, b, rounds);
        for (int side = 0; side < 2; side++) {
            View v = new View(t, side);
            v.inventory = Bukkit.createInventory(v, SIZE, Text.mm("<dark_gray>Mise contre " + Text.escape(t.names[1 - side])));
            t.views[side] = v;
        }
        trades.put(t.who[0], t);
        trades.put(t.who[1], t);
        render(t);
        a.openInventory(t.views[0].inventory);
        b.openInventory(t.views[1].inventory);
        for (Player p : List.of(a, b)) {
            Text.send(p, "<prefix><gold>⚔ Duel à enjeu</gold> <gray>: pose ta mise à gauche (tu la vois aussi chez l'autre), puis valide."
                    + " Le gagnant prend les deux mises. Le reste de ton inventaire ne risque rien : tu te bats avec une copie.");
            p.playSound(p, Sound.BLOCK_CHEST_OPEN, 0.7f, 1.1f);
        }
        return null;
    }

    /**
     * Lobby : la fenêtre de mise sur une copie de l'inventaire du SMP de chacun (mise dans son inventaire le temps de
     * l'échange). Ce qui est misé sera retiré de son inventaire du SMP ; le reste sert pour le duel.
     */
    public String openLobby(Player a, Player b, int rounds, ItemStack[] la, ItemStack[] lb, MapPick map) {
        if (!lobby) {
            return "La mise au lobby ne se fait qu'au lobby.";
        }
        if (trading(a) || trading(b)) {
            return "Une mise est déjà en cours pour l'un de vous deux.";
        }
        Trade t = new Trade(a, b, rounds);
        t.lobby = true;
        t.map = map;
        for (int side = 0; side < 2; side++) {
            View v = new View(t, side);
            v.inventory = Bukkit.createInventory(v, SIZE, Text.mm("<dark_gray>Mise contre " + Text.escape(t.names[1 - side])));
            t.views[side] = v;
        }
        trades.put(t.who[0], t);
        trades.put(t.who[1], t);
        render(t);
        ItemStack[][] copies = {la, lb};
        Player[] players = {a, b};
        for (int side = 0; side < 2; side++) {
            Player p = players[side];
            plugin.lobby().hold(p);
            ItemStack[] items = new ItemStack[Kit.SIZE];
            for (int i = 0; i < Math.min(copies[side].length, Kit.SIZE); i++) {
                ItemStack it = copies[side][i];
                items[i] = it == null || it.isEmpty() ? null : it.clone();
            }
            p.getInventory().setContents(items);
            p.updateInventory();
            p.openInventory(t.views[side].inventory);
            Text.send(p, "<prefix><gold>⚔ Duel avec mise</gold> <gray>: voici ton inventaire du SMP. Pose ta mise à gauche (tu la vois aussi chez l'autre), puis valide."
                    + " Le gagnant récupère les deux mises au SMP ; ce que tu mises est retiré de ton inventaire du SMP. Le reste ne risque rien : tu te bats avec une copie.");
            p.playSound(p, Sound.BLOCK_CHEST_OPEN, 0.7f, 1.1f);
        }
        return null;
    }

    private void render(Trade t) {
        for (int side = 0; side < 2; side++) {
            Inventory inv = t.views[side].inventory;
            ItemStack divider = pane(Material.BLACK_STAINED_GLASS_PANE, " ");
            for (int row = 0; row < 5; row++) {
                inv.setItem(row * 9 + 4, divider);
            }
            ItemStack filler = pane(Material.GRAY_STAINED_GLASS_PANE, " ");
            for (int s = 45; s < 54; s++) {
                inv.setItem(s, filler);
            }
            boolean me = t.ready[side];
            boolean other = t.ready[1 - side];
            String count = t.countdown >= 0 ? " <gray>(départ dans " + Math.max(1, (t.countdown + 19) / 20) + " s)" : "";
            inv.setItem(READY, button(me ? Material.LIME_DYE : Material.GRAY_DYE,
                    me ? "<green><bold>Validé</bold>" + count : "<yellow>Valider ma mise",
                    me ? "<gray>Clique pour changer d'avis." : "<gray>Quand vous avez validé tous les deux,", me ? "" : "<gray>le duel part au lobby."));
            inv.setItem(INFO, button(Material.BOOK, "<gold>Comment ça marche",
                    "<gray>À gauche : ta mise. À droite : la sienne.", "<gray>Le gagnant prend les deux mises.",
                    "<gray>Tu te bats avec une copie de ton inventaire :", "<gray>rien d'autre n'est perdu."));
            inv.setItem(CANCEL, button(Material.BARRIER, "<red>Annuler", "<gray>Chacun récupère sa mise."));
            inv.setItem(ROUNDS, button(Material.CLOCK, "<white>" + (t.rounds == 1 ? "1 manche" : t.rounds + " manches"),
                    "<gray>Contre <white>" + Text.escape(t.names[1 - side])));
            inv.setItem(OTHER, pane(other ? Material.LIME_STAINED_GLASS_PANE : Material.RED_STAINED_GLASS_PANE,
                    other ? "<green>" + Text.escape(t.names[1 - side]) + " a validé" : "<red>" + Text.escape(t.names[1 - side]) + " n'a pas validé"));
        }
    }

    private static ItemStack pane(Material m, String name) {
        return button(m, name);
    }

    private static ItemStack button(Material m, String name, String... lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.itemName(Text.mm(name));
        List<net.kyori.adventure.text.Component> lines = new ArrayList<>();
        for (String l : lore) {
            if (!l.isEmpty()) {
                lines.add(Text.mm("<!italic>" + l));
            }
        }
        meta.lore(lines);
        it.setItemMeta(meta);
        return it;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof View v)) {
            return;
        }
        Trade t = v.trade;
        if (t.done) {
            event.setCancelled(true);
            return;
        }
        // Double-clic « tout ramasser » : il pourrait prendre dans la mise de l'autre
        if (event.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
            event.setCancelled(true);
            return;
        }
        int raw = event.getRawSlot();
        if (raw >= 0 && raw < SIZE) {
            if (mine(raw)) {
                changed(t);
                return;
            }
            event.setCancelled(true);
            if (raw == READY) {
                t.ready[v.side] = !t.ready[v.side];
                t.countdown = t.ready[0] && t.ready[1] ? COUNTDOWN : -1;
                render(t);
                for (UUID id : t.who) {
                    Player p = Bukkit.getPlayer(id);
                    if (p != null) {
                        p.playSound(p, t.ready[v.side] ? Sound.BLOCK_NOTE_BLOCK_PLING : Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 1.4f);
                    }
                }
            } else if (raw == CANCEL) {
                cancel(t, Text.escape(event.getWhoClicked().getName()) + " a annulé");
            }
            return;
        }
        // Dans son inventaire : Maj + clic envoie dans SA mise (pas dans la première case libre, qui serait chez l'autre)
        if (event.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY) {
            event.setCancelled(true);
            ItemStack it = event.getCurrentItem();
            if (it == null || it.isEmpty()) {
                return;
            }
            ItemStack left = put(v.inventory, it.clone());
            event.setCurrentItem(left == null || left.isEmpty() ? null : left);
            changed(t);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDrag(InventoryDragEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof View v)) {
            return;
        }
        if (v.trade.done) {
            event.setCancelled(true);
            return;
        }
        for (int raw : event.getRawSlots()) {
            if (raw < SIZE && !mine(raw)) {
                event.setCancelled(true);
                return;
            }
        }
        changed(v.trade);
    }

    /** Range un objet dans sa mise (complète les piles, puis les cases vides) ; ce qui ne rentre pas est rendu. */
    private static ItemStack put(Inventory inv, ItemStack it) {
        for (int s = 0; s < 45 && !it.isEmpty(); s++) {
            ItemStack cur = inv.getItem(s);
            if (mine(s) && cur != null && cur.isSimilar(it) && cur.getAmount() < cur.getMaxStackSize()) {
                int n = Math.min(it.getAmount(), cur.getMaxStackSize() - cur.getAmount());
                cur.setAmount(cur.getAmount() + n);
                it.setAmount(it.getAmount() - n);
            }
        }
        for (int s = 0; s < 45 && !it.isEmpty(); s++) {
            ItemStack cur = inv.getItem(s);
            if (mine(s) && (cur == null || cur.isEmpty())) {
                inv.setItem(s, it.clone());
                it.setAmount(0);
            }
        }
        return it;
    }

    /** Une mise a changé : plus personne n'a validé, et l'autre voit la nouvelle mise (au tick suivant, après le clic). */
    private void changed(Trade t) {
        t.ready[0] = false;
        t.ready[1] = false;
        t.countdown = -1;
        if (t.syncing) {
            return;
        }
        t.syncing = true;
        Bukkit.getScheduler().runTask(plugin, () -> {
            t.syncing = false;
            if (t.done) {
                return;
            }
            for (int side = 0; side < 2; side++) {
                Inventory from = t.views[side].inventory;
                Inventory to = t.views[1 - side].inventory;
                for (int s = 0; s < 45; s++) {
                    if (mine(s)) {
                        ItemStack it = from.getItem(s);
                        to.setItem(s + 5, it == null || it.isEmpty() ? null : it.clone());
                    }
                }
            }
            render(t);
        });
    }

    /** Ce qu'il a posé dans sa mise (et la fenêtre est vidée). */
    private static List<ItemStack> take(View v) {
        List<ItemStack> list = new ArrayList<>();
        for (int s = 0; s < 45; s++) {
            if (mine(s)) {
                ItemStack it = v.inventory.getItem(s);
                if (it != null && !it.isEmpty()) {
                    list.add(it.clone());
                }
                v.inventory.setItem(s, null);
            }
        }
        return list;
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder() instanceof View v && !v.trade.done) {
            cancel(v.trade, Text.escape(event.getPlayer().getName()) + " a fermé la fenêtre");
        }
    }

    private void cancel(Trade t, String why) {
        if (t.done) {
            return;
        }
        t.done = true;
        trades.remove(t.who[0]);
        trades.remove(t.who[1]);
        if (t.lobby) {
            // Au lobby, tout n'était que des copies : on efface, et retour au menu
            for (int side = 0; side < 2; side++) {
                take(t.views[side]);
                Player p = Bukkit.getPlayer(t.who[side]);
                if (p != null) {
                    p.setItemOnCursor(null);
                    p.getInventory().clear();
                }
            }
            soon(() -> {
                for (int side = 0; side < 2; side++) {
                    Player p = Bukkit.getPlayer(t.who[side]);
                    if (p == null) {
                        continue;
                    }
                    if (p.getOpenInventory().getTopInventory().getHolder() instanceof View) {
                        p.closeInventory();
                    }
                    p.getInventory().clear();
                    Text.send(p, "<prefix><gray>Duel avec mise annulé (" + why + ") : rien n'a bougé.");
                    if (plugin.lobby() != null && plugin.isEnabled()) {
                        plugin.lobby().comeBack(p);
                    }
                }
                if (plugin.duels() != null && plugin.isEnabled()) {
                    plugin.duels().smpHome(t.who[0], t.who[1]);
                }
            });
            return;
        }
        for (int side = 0; side < 2; side++) {
            give(t.who[side], take(t.views[side]));
        }
        soon(() -> {
            for (int side = 0; side < 2; side++) {
                Player p = Bukkit.getPlayer(t.who[side]);
                if (p == null) {
                    continue;
                }
                if (p.getOpenInventory().getTopInventory().getHolder() instanceof View) {
                    p.closeInventory();
                }
                Text.send(p, "<prefix><gray>Duel à enjeu annulé (" + why + ") : chacun récupère sa mise.");
            }
        });
    }

    private void tick() {
        for (Trade t : List.copyOf(trades.values())) {
            if (t.done || t.countdown < 0) {
                continue;
            }
            t.countdown -= 5;
            if (t.countdown <= 0) {
                lock(t);
            } else {
                render(t);
                if (t.countdown % 20 == 0) {
                    for (UUID id : t.who) {
                        Player p = Bukkit.getPlayer(id);
                        if (p != null) {
                            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_HAT, 0.7f, 1.6f);
                        }
                    }
                }
            }
        }
        // Le lobby ne répond plus (planté...) : chacun récupère sa mise
        long limit = plugin.getConfig().getLong("duels.enjeu.remboursement-minutes", 60) * 60_000L;
        long now = System.currentTimeMillis();
        for (Pot p : List.copyOf(pots.values())) {
            if (limit > 0 && now - p.since > limit) {
                pots.remove(p.id);
                refund(p, p.a, p.stakeA);
                refund(p, p.b, p.stakeB);
                plugin.getLogger().warning("Duel à enjeu " + p.id + " sans résultat du lobby : mises rendues à " + p.aName + " et " + p.bName + ".");
                save();
            }
        }
    }

    /** Les deux ont validé : les mises sont mises de côté, et le duel part au lobby avec une copie des inventaires. */
    private void lock(Trade t) {
        if (t.lobby) {
            lockLobby(t);
            return;
        }
        Player a = Bukkit.getPlayer(t.who[0]);
        Player b = Bukkit.getPlayer(t.who[1]);
        Network net = plugin.network();
        Duels d = plugin.duels();
        if (a == null || b == null || net == null || !net.hasLobby() || d == null) {
            cancel(t, "le lobby n'est pas joignable");
            return;
        }
        t.done = true;
        trades.remove(t.who[0]);
        trades.remove(t.who[1]);
        Pot pot = new Pot(UUID.randomUUID().toString().substring(0, 8), t.who[0], t.names[0], t.who[1], t.names[1],
                take(t.views[0]), take(t.views[1]), t.rounds, System.currentTimeMillis(), false);
        pots.put(pot.id, pot);
        save();
        a.closeInventory();
        b.closeInventory();
        Map<UUID, String> loadouts = new HashMap<>();
        loadouts.put(a.getUniqueId(), encode(a.getInventory().getContents()));
        loadouts.put(b.getUniqueId(), encode(b.getInventory().getContents()));
        String potText = describe(pot.stakeA) + " contre " + describe(pot.stakeB);
        d.startStake(a, b, pot.rounds, pot.id, loadouts, potText);
        announceStart(pot);
    }

    /**
     * Lobby : les deux ont validé. Le SMP garde la mise (et la retirera de leurs inventaires du SMP), le duel part ici
     * avec ce qui reste de la copie de chacun.
     */
    private void lockLobby(Trade t) {
        Player a = Bukkit.getPlayer(t.who[0]);
        Player b = Bukkit.getPlayer(t.who[1]);
        Network net = plugin.network();
        Duels d = plugin.duels();
        if (a == null || b == null || net == null || d == null || !d.smpReachable()) {
            cancel(t, "le réseau ne répond pas");
            return;
        }
        t.done = true;
        trades.remove(t.who[0]);
        trades.remove(t.who[1]);
        List<ItemStack> stakeA = take(t.views[0]);
        List<ItemStack> stakeB = take(t.views[1]);
        ItemStack[] la = copy(a.getInventory().getContents());
        ItemStack[] lb = copy(b.getInventory().getContents());
        for (Player p : List.of(a, b)) {
            p.setItemOnCursor(null);
            p.closeInventory();
            p.getInventory().clear();
        }
        String id = null;
        String potText = null;
        if (!stakeA.isEmpty() || !stakeB.isEmpty()) {
            id = UUID.randomUUID().toString().substring(0, 8);
            JsonObject body = new JsonObject();
            body.addProperty("id", id);
            body.addProperty("a", t.who[0].toString());
            body.addProperty("aName", t.names[0]);
            body.addProperty("b", t.who[1].toString());
            body.addProperty("bName", t.names[1]);
            body.addProperty("stakeA", encodeList(stakeA));
            body.addProperty("stakeB", encodeList(stakeB));
            body.addProperty("rounds", t.rounds);
            net.toServer("@survie", "stake-open", body, true);
            potText = describe(stakeA) + " contre " + describe(stakeB);
            // La copie gardée par le proxy perd tout de suite la mise (sinon on pourrait la remiser avant d'aller au SMP)
            JsonObject inv = new JsonObject();
            long now = System.currentTimeMillis();
            ItemStack[][] rest = {la, lb};
            for (int side = 0; side < 2; side++) {
                JsonObject s = new JsonObject();
                s.addProperty("at", now);
                s.addProperty("d", Arrays.stream(rest[side]).anyMatch(it -> it != null && !it.isEmpty()) ? encode(rest[side]) : "");
                inv.add(t.who[side].toString(), s);
            }
            JsonObject snap = new JsonObject();
            snap.add("inv", inv);
            net.send("inv-snap", snap, a);
        }
        for (Player p : List.of(a, b)) {
            Text.send(p, "<prefix><gold>⚔</gold> Mises validées : le duel commence !");
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.6f);
            if (plugin.lobby() != null) {
                plugin.lobby().comeBack(p);
            }
        }
        d.startSmpMatch(a, b, t.rounds, la, lb, id, potText, t.map);
    }

    private static ItemStack[] copy(ItemStack[] items) {
        ItemStack[] out = new ItemStack[items.length];
        for (int i = 0; i < items.length; i++) {
            out[i] = items[i] == null || items[i].isEmpty() ? null : items[i].clone();
        }
        return out;
    }

    // ───────────────────────────── Mises posées au lobby (côté SMP) ─────────────────────────────

    /** SMP : une mise validée au lobby. Les objets seront retirés de l'inventaire des deux joueurs à leur venue. */
    private void openRemote(JsonObject b) {
        String id = b.get("id").getAsString();
        if (pots.containsKey(id)) {
            return;
        }
        Pot pot = new Pot(id, UUID.fromString(b.get("a").getAsString()), b.get("aName").getAsString(),
                UUID.fromString(b.get("b").getAsString()), b.get("bName").getAsString(),
                decodeList(b.get("stakeA").getAsString()), decodeList(b.get("stakeB").getAsString()),
                b.get("rounds").getAsInt(), System.currentTimeMillis(), true);
        pots.put(id, pot);
        debit(pot.a, pot.stakeA);
        debit(pot.b, pot.stakeB);
        save();
        announceStart(pot);
    }

    private void debit(UUID id, List<ItemStack> items) {
        if (items.isEmpty()) {
            return;
        }
        List<ItemStack> list = debits.computeIfAbsent(id, k -> new ArrayList<>());
        items.forEach(it -> list.add(it.clone()));
        Player p = Bukkit.getPlayer(id);
        if (p != null) {
            applyDebits(p);
        }
    }

    /** Retire de son inventaire ce qu'il a misé au lobby. */
    private void applyDebits(Player p) {
        List<ItemStack> list = debits.remove(p.getUniqueId());
        if (list == null || list.isEmpty()) {
            return;
        }
        ItemStack[] contents = p.getInventory().getContents();
        List<ItemStack> missing = removeFrom(contents, list);
        p.getInventory().setContents(contents);
        p.updateInventory();
        if (!missing.isEmpty()) {
            // Peut-être rangé ailleurs pour l'instant (salle d'attente...) : on réessaiera à sa prochaine venue
            debits.put(p.getUniqueId(), missing);
            plugin.getLogger().warning("Duel avec mise : " + p.getName() + " n'a pas sur lui tout ce qu'il a misé au lobby (" + plainList(missing)
                    + ") ; le reste lui sera retiré à sa prochaine venue.");
        }
        save();
    }

    /** Retire ces objets (par quantité, où qu'ils soient rangés) ; renvoie ce qui manquait. */
    private static List<ItemStack> removeFrom(ItemStack[] contents, List<ItemStack> items) {
        List<ItemStack> missing = new ArrayList<>();
        for (ItemStack want : items) {
            int n = want.getAmount();
            for (int i = 0; i < contents.length && n > 0; i++) {
                ItemStack cur = contents[i];
                if (cur == null || cur.isEmpty() || !cur.isSimilar(want)) {
                    continue;
                }
                int k = Math.min(n, cur.getAmount());
                n -= k;
                if (k >= cur.getAmount()) {
                    contents[i] = null;
                } else {
                    ItemStack rest = cur.clone();
                    rest.setAmount(cur.getAmount() - k);
                    contents[i] = rest;
                }
            }
            if (n > 0) {
                ItemStack m = want.clone();
                m.setAmount(n);
                missing.add(m);
            }
        }
        return missing;
    }

    /** Sa copie d'inventaire, sans ce qu'il a déjà misé et pas encore rendu (pour un nouveau duel au lobby). */
    ItemStack[] withDebits(UUID id, ItemStack[] items) {
        ItemStack[] out = copy(items);
        List<ItemStack> list = debits.get(id);
        if (list != null && !list.isEmpty()) {
            removeFrom(out, list);
        }
        return out;
    }

    /** Mise rendue : une mise posée au lobby est simplement annulée (si elle n'a pas encore été retirée), sinon rendue. */
    private void refund(Pot pot, UUID id, List<ItemStack> items) {
        if (!pot.remote) {
            give(id, items);
            return;
        }
        List<ItemStack> pending = debits.get(id);
        List<ItemStack> back = new ArrayList<>();
        for (ItemStack it : items) {
            int n = it.getAmount();
            if (pending != null) {
                for (int i = 0; i < pending.size() && n > 0; i++) {
                    ItemStack d = pending.get(i);
                    if (!d.isSimilar(it)) {
                        continue;
                    }
                    int k = Math.min(n, d.getAmount());
                    n -= k;
                    if (k >= d.getAmount()) {
                        pending.remove(i--);
                    } else {
                        ItemStack rest = d.clone();
                        rest.setAmount(d.getAmount() - k);
                        pending.set(i, rest);
                    }
                }
            }
            if (n > 0) {
                ItemStack b = it.clone();
                b.setAmount(n);
                back.add(b);
            }
        }
        if (pending != null && pending.isEmpty()) {
            debits.remove(id);
        }
        give(id, back);
    }

    // ───────────────────────────── Résultat ─────────────────────────────

    /** Le lobby a réglé le duel : le gagnant prend tout (ou chacun récupère sa mise si le duel a été annulé). */
    private void result(JsonObject b) {
        Pot pot = pots.remove(b.get("id").getAsString());
        if (pot == null) {
            return;
        }
        if (b.has("cancelled") && b.get("cancelled").getAsBoolean()) {
            refund(pot, pot.a, pot.stakeA);
            refund(pot, pot.b, pot.stakeB);
            notice(pot.a, "<prefix><gray>Duel à enjeu annulé : ta mise t'est rendue.");
            notice(pot.b, "<prefix><gray>Duel à enjeu annulé : ta mise t'est rendue.");
        } else {
            UUID winner = UUID.fromString(b.get("winner").getAsString());
            UUID loser = winner.equals(pot.a) ? pot.b : pot.a;
            List<ItemStack> all = new ArrayList<>(pot.stakeA);
            all.addAll(pot.stakeB);
            give(winner, all);
            String score = b.has("score") ? b.get("score").getAsString() : "";
            announceResult(pot, winner, loser, score);
        }
        save();
    }

    private void notice(UUID id, String mm) {
        Player p = Bukkit.getPlayer(id);
        if (p != null) {
            Text.send(p, mm);
        } else if (plugin.network() != null) {
            plugin.network().notice(id, mm);
        }
    }

    // ───────────────────────────── Paiements ─────────────────────────────

    /** Donne ces objets : tout de suite s'il est là, sinon à son retour ; ce qui ne rentre pas attend /duel recuperer. */
    private void give(UUID id, List<ItemStack> items) {
        if (items.isEmpty()) {
            return;
        }
        payouts.computeIfAbsent(id, k -> new ArrayList<>()).addAll(items);
        Player p = Bukkit.getPlayer(id);
        if (p != null) {
            claim(p, false);
        }
        save();
    }

    /** Remet au joueur ce qui l'attend, tant qu'il a de la place. */
    public void claim(Player p, boolean asked) {
        List<ItemStack> list = payouts.get(p.getUniqueId());
        if (list == null || list.isEmpty()) {
            if (asked) {
                Text.send(p, "<prefix><gray>Rien à récupérer.");
            }
            return;
        }
        if (plugin.dungeons() != null && plugin.dungeons().busy(p)) {
            // Son vrai sac est peut-être de côté : à sa sortie
            if (asked) {
                Text.send(p, "<prefix><gray>Sors d'abord du donjon : tes objets t'attendent.");
            } else {
                claimLater(p.getUniqueId(), 100L);
            }
            return;
        }
        int given = 0;
        List<ItemStack> left = new ArrayList<>();
        for (ItemStack it : list) {
            Map<Integer, ItemStack> rest = p.getInventory().addItem(it.clone());
            if (rest.isEmpty()) {
                given++;
            } else {
                left.addAll(rest.values());
            }
        }
        if (left.isEmpty()) {
            payouts.remove(p.getUniqueId());
        } else {
            payouts.put(p.getUniqueId(), left);
        }
        if (given > 0) {
            p.playSound(p, Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.3f);
            Text.send(p, "<prefix><gold>⚔</gold> Objets du duel à enjeu reçus.");
        }
        if (!left.isEmpty()) {
            Text.send(p, "<prefix><yellow>Inventaire plein : " + left.size() + (left.size() > 1 ? " objets t'attendent." : " objet t'attend.") + " Fais de la place puis tape "
                    + "<click:run_command:'/duel recuperer'><white><u>/duel recuperer</u></white></click>.");
        }
        save();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (lobby) {
            return;
        }
        applyDebits(p);
        if (payouts.containsKey(p.getUniqueId())) {
            claimLater(p.getUniqueId(), 40L);
        }
    }

    private void claimLater(UUID id, long ticks) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                claim(p, false);
            }
        }, ticks);
    }

    // ───────────────────────────── Annonces ─────────────────────────────

    private void announceStart(Pot pot) {
        String rounds = pot.rounds == 1 ? "1 manche" : pot.rounds + " manches";
        String mm = "<prefix><gold>⚔ Duel à enjeu</gold> : <white>" + Text.escape(pot.aName) + "</white> <gray>contre</gray> <white>"
                + Text.escape(pot.bName) + "</white> <gray>(" + rounds + ", au lobby) · mises :</gray> "
                + hover(pot.aName, pot.stakeA) + " <gray>contre</gray> " + hover(pot.bName, pot.stakeB);
        Bukkit.getOnlinePlayers().forEach(p -> Text.send(p, mm));
        if (plugin.discord() != null) {
            plugin.discord().send(DiscordEvent.STAKE_DUEL, "⚔️ Duel à enjeu",
                    "**" + fr.slipers.xsmp.discord.DiscordNotifier.escape(pot.aName) + "** contre **" + fr.slipers.xsmp.discord.DiscordNotifier.escape(pot.bName) + "** (" + rounds + ")\n"
                            + "Mise de " + fr.slipers.xsmp.discord.DiscordNotifier.escape(pot.aName) + " : " + plainList(pot.stakeA) + "\n"
                            + "Mise de " + fr.slipers.xsmp.discord.DiscordNotifier.escape(pot.bName) + " : " + plainList(pot.stakeB));
        }
    }

    private void announceResult(Pot pot, UUID winner, UUID loser, String score) {
        String w = pot.name(winner);
        String l = pot.name(loser);
        int count = pot.stakeA.size() + pot.stakeB.size();
        String mm = "<prefix><gold>⚔</gold> <white>" + Text.escape(w) + "</white> remporte le duel à enjeu contre <white>" + Text.escape(l)
                + "</white>" + (score.isEmpty() ? "" : " <gray>(" + Text.escape(score) + ")</gray>")
                + (count == 0 ? "." : " et rafle la mise !");
        Bukkit.getOnlinePlayers().forEach(p -> Text.send(p, mm));
        if (plugin.discord() != null) {
            plugin.discord().send(DiscordEvent.STAKE_DUEL, "🏆 Duel à enjeu remporté",
                    "**" + fr.slipers.xsmp.discord.DiscordNotifier.escape(w) + "** bat **" + fr.slipers.xsmp.discord.DiscordNotifier.escape(l) + "**" + (score.isEmpty() ? "" : " (" + score + ")")
                            + (count == 0 ? "." : "\nIl rafle la mise : " + plainList(pot.stakeA) + " + " + plainList(pot.stakeB)));
        }
    }

    /** « 12 objets » (nombre de piles), avec le détail au survol. */
    private static String hover(String who, List<ItemStack> items) {
        if (items.isEmpty()) {
            return "<dark_gray>rien</dark_gray>";
        }
        StringBuilder sb = new StringBuilder("<white>Mise de " + Text.escape(who) + "</white>");
        for (ItemStack it : items) {
            sb.append("<br><gray>").append(it.getAmount()).append("× ").append(nameMm(it));
        }
        return "<hover:show_text:'" + sb.toString().replace("'", "\\'") + "'><yellow><u>" + describe(items) + "</u></yellow></hover>";
    }

    private static String nameMm(ItemStack it) {
        ItemMeta meta = it.getItemMeta();
        if (meta != null && meta.hasDisplayName() && meta.displayName() != null) {
            return Text.escape(Text.plain(meta.displayName()));
        }
        return "<lang:" + it.translationKey() + ">";
    }

    private static String describe(List<ItemStack> items) {
        if (items.isEmpty()) {
            return "rien";
        }
        return items.size() + (items.size() > 1 ? " objets" : " objet");
    }

    /** Liste lisible pour Discord (pas de traduction côté serveur : noms anglais du jeu). */
    private static String plainList(List<ItemStack> items) {
        if (items.isEmpty()) {
            return "rien";
        }
        List<String> parts = new ArrayList<>();
        for (ItemStack it : items) {
            ItemMeta meta = it.getItemMeta();
            String name = meta != null && meta.hasDisplayName() && meta.displayName() != null
                    ? Text.plain(meta.displayName()) : it.getType().getKey().getKey().replace('_', ' ');
            parts.add(it.getAmount() + "× " + name);
            if (parts.size() == 8 && items.size() > 9) {
                parts.add("et " + (items.size() - 8) + " autres");
                break;
            }
        }
        return String.join(", ", parts);
    }

    // ───────────────────────────── Sérialisation et fichier ─────────────────────────────

    /** Objets → texte (format du jeu, gardé à travers les versions). */
    static String encode(ItemStack[] items) {
        ItemStack[] c = new ItemStack[items.length];
        for (int i = 0; i < items.length; i++) {
            c[i] = items[i] == null ? ItemStack.empty() : items[i];
        }
        return Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(c));
    }

    static ItemStack[] decode(String s) {
        return ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(s));
    }

    private static String encodeList(List<ItemStack> items) {
        return encode(items.toArray(new ItemStack[0]));
    }

    private static List<ItemStack> decodeList(String s) {
        List<ItemStack> list = new ArrayList<>();
        if (s == null || s.isEmpty()) {
            return list;
        }
        for (ItemStack it : decode(s)) {
            if (it != null && !it.isEmpty()) {
                list.add(it);
            }
        }
        return list;
    }

    private void load() {
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection ps = yml.getConfigurationSection("mises");
        if (ps != null) {
            for (String id : ps.getKeys(false)) {
                ConfigurationSection s = ps.getConfigurationSection(id);
                if (s == null) {
                    continue;
                }
                try {
                    pots.put(id, new Pot(id, UUID.fromString(s.getString("a")), s.getString("a-nom", "?"), UUID.fromString(s.getString("b")),
                            s.getString("b-nom", "?"), decodeList(s.getString("mise-a")), decodeList(s.getString("mise-b")),
                            s.getInt("manches", 1), s.getLong("depuis"), s.getBoolean("distante", false)));
                } catch (RuntimeException e) {
                    plugin.getLogger().warning("enjeux.yml : mise " + id + " illisible (" + e.getMessage() + ").");
                }
            }
        }
        ConfigurationSection deb = yml.getConfigurationSection("a-retirer");
        if (deb != null) {
            for (String id : deb.getKeys(false)) {
                try {
                    List<ItemStack> list = decodeList(deb.getString(id));
                    if (!list.isEmpty()) {
                        debits.put(UUID.fromString(id), list);
                    }
                } catch (RuntimeException e) {
                    plugin.getLogger().warning("enjeux.yml : objets à retirer à " + id + " illisibles (" + e.getMessage() + ").");
                }
            }
        }
        ConfigurationSection pay = yml.getConfigurationSection("a-donner");
        if (pay != null) {
            for (String id : pay.getKeys(false)) {
                try {
                    List<ItemStack> list = decodeList(pay.getString(id));
                    if (!list.isEmpty()) {
                        payouts.put(UUID.fromString(id), list);
                    }
                } catch (RuntimeException e) {
                    plugin.getLogger().warning("enjeux.yml : objets à donner à " + id + " illisibles (" + e.getMessage() + ").");
                }
            }
        }
    }

    private void save() {
        YamlConfiguration yml = new YamlConfiguration();
        for (Pot p : pots.values()) {
            String base = "mises." + p.id;
            yml.set(base + ".a", p.a.toString());
            yml.set(base + ".a-nom", p.aName);
            yml.set(base + ".b", p.b.toString());
            yml.set(base + ".b-nom", p.bName);
            yml.set(base + ".mise-a", encodeList(p.stakeA));
            yml.set(base + ".mise-b", encodeList(p.stakeB));
            yml.set(base + ".manches", p.rounds);
            yml.set(base + ".depuis", p.since);
            if (p.remote) {
                yml.set(base + ".distante", true);
            }
        }
        debits.forEach((id, list) -> {
            if (!list.isEmpty()) {
                yml.set("a-retirer." + id, encodeList(list));
            }
        });
        payouts.forEach((id, list) -> {
            if (!list.isEmpty()) {
                yml.set("a-donner." + id, encodeList(list));
            }
        });
        try {
            yml.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("enjeux.yml : enregistrement impossible (" + e.getMessage() + ").");
        }
    }

    /** Pour les messages : le joueur est-il dans la fenêtre de mise ? */
    public boolean trading(HumanEntity p) {
        return trades.containsKey(p.getUniqueId());
    }
}
