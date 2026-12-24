package fr.slipers.xsmp.faction;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Faction;
import fr.slipers.xsmp.claim.ClaimManager;
import fr.slipers.xsmp.cosmetic.Cosmetics;
import fr.slipers.xsmp.dungeon.Dungeons;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDispenseLootEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.FurnaceExtractEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.raid.RaidFinishEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * La vie des factions : six quêtes communes par semaine, de l'expérience et des niveaux, un coffre partagé. Un joueur sans
 * faction a la même chose pour lui seul. Tout est dans factions.yml, par territoire ({@link ClaimManager#ownerOf}).
 */
public final class Factions implements Listener {

    public static final int QUEST_XP = 100;
    public static final int ALL_XP = 200;
    private static final int QUEST_COINS = 40;
    /** Part de la quête à apporter pour toucher ses XCoins. */
    private static final double FAIR = 0.08;
    /** Joueur actif : vu depuis moins longtemps que ça au début de la semaine. */
    private static final long ACTIVE_MS = 14L * 86_400_000;

    /** Blocs qui ne comptent pas s'ils ont été posés par un joueur. */
    private static final Set<Material> TRACKED = new HashSet<>();

    static {
        for (Quest q : Quest.ALL) {
            if (q.kind() == Quest.Kind.MINAGE) {
                q.what().forEach(m -> TRACKED.add((Material) m));
            }
        }
        TRACKED.addAll(Set.of(Material.PUMPKIN, Material.MELON));
    }

    private final XSMPPlugin plugin;
    private final File file;
    private final NamespacedKey placed;
    private final Map<String, Crew> crews = new HashMap<>();
    private final Map<String, Inventory> chests = new HashMap<>();
    /** Dernier rappel d'avancée affiché à ce joueur. */
    private final Map<UUID, Long> told = new HashMap<>();
    /** L'heure du serveur (les essais la décalent). */
    private Clock clock = Clock.systemUTC();
    private BukkitTask task;
    private boolean dirty;
    /** Change à chaque avancée : une page ouverte sait qu'elle doit se redessiner. */
    private long version;

    public Factions(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "factions.yml");
        this.placed = new NamespacedKey(plugin, "poses");
    }

    public void start() {
        YamlConfiguration y = file.isFile() ? YamlConfiguration.loadConfiguration(file) : new YamlConfiguration();
        ConfigurationSection all = y.getConfigurationSection("factions");
        if (all != null) {
            for (String k : all.getKeys(false)) {
                try {
                    crews.put(k, Crew.load(k, all.getConfigurationSection(k)));
                } catch (RuntimeException e) {
                    plugin.getLogger().warning("factions.yml, " + k + " : " + e);
                }
            }
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (dirty) {
                save();
            }
        }, 1200L, 1200L);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
        }
        for (String owner : List.copyOf(chests.keySet())) {
            Inventory inv = chests.get(owner);
            List.copyOf(inv.getViewers()).forEach(v -> v.closeInventory());
            store(owner, inv);
        }
        chests.clear();
        save();
    }

    private void save() {
        dirty = false;
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Factions : expérience, quêtes de la semaine, coffres (rempli par le plugin)."));
        crews.forEach((k, c) -> {
            if (!c.empty()) {
                c.save(y.createSection("factions." + k));
            }
        });
        try {
            // D'abord à côté, puis à la place : une coupure en pleine écriture ne perd pas les coffres
            File next = new File(file.getParentFile(), file.getName() + ".tmp");
            y.save(next);
            java.nio.file.Files.move(next.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            plugin.getLogger().warning("factions.yml : " + e.getMessage());
        }
    }

    private void touch() {
        dirty = true;
        version++;
    }

    public long version() {
        return version;
    }

    // ───────────────────────────── Lecture ─────────────────────────────

    private ZoneId zone() {
        return plugin.access() == null ? ZoneId.systemDefault() : plugin.access().zone();
    }

    /** Le numéro de la semaine en cours (du lundi au dimanche). */
    public long week() {
        return Math.floorDiv(LocalDate.now(clock.withZone(zone())).toEpochDay() + 3, 7L);
    }

    /** L'heure des prochaines quêtes : lundi, minuit. */
    public long nextWeek() {
        return LocalDate.ofEpochDay((week() + 1) * 7 - 3).atStartOfDay(zone()).toInstant().toEpochMilli();
    }

    /** Millisecondes avant les prochaines quêtes (même horloge que les semaines). */
    public long untilNextWeek() {
        return Math.max(0, nextWeek() - clock.millis());
    }

    public List<Quest> quests() {
        return Quest.of(week(), plugin.dungeons() != null && plugin.dungeons().enabled());
    }

    public String owner(Player p) {
        return plugin.claims().ownerOf(p);
    }

    /** La faction (ou le joueur solo), avec ses quêtes de cette semaine. */
    public Crew crew(String owner) {
        Crew c = crews.computeIfAbsent(owner, Crew::new);
        long now = week();
        if (c.week != now) {
            c.week = now;
            c.done.clear();
            c.parts.clear();
            c.size = active(owner);
            touch();
        }
        return c;
    }

    private int active(String owner) {
        long since = System.currentTimeMillis() - ACTIVE_MS;
        return Math.max(1, (int) plugin.claims().members(owner).stream().filter(u -> Bukkit.getPlayer(u) != null || Bukkit.getOfflinePlayer(u).getLastSeen() > since).count());
    }

    /** Une faction du classement. */
    public record Row(String owner, int level, int xp, int members, int finished) {
    }

    public List<Row> top() {
        ClaimManager claims = plugin.claims();
        List<Row> rows = new ArrayList<>();
        for (Crew c : crews.values()) {
            if (c.xp > 0 && claims.exists(c.owner) && !claims.members(c.owner).isEmpty()) {
                // Passé dans une faction : son avancée en solo ne compte plus
                if (ClaimManager.isPersonal(c.owner) && !c.owner.equals(claims.ownerOf(ClaimManager.personalUuid(c.owner)))) {
                    continue;
                }
                rows.add(new Row(c.owner, c.level(), c.xp, claims.members(c.owner).size(), c.finished));
            }
        }
        rows.sort(Comparator.comparingInt(Row::xp).reversed().thenComparing(Row::owner));
        return rows;
    }

    /** Son rang au classement (0 : pas encore classée). */
    public int rank(String owner) {
        List<Row> rows = top();
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).owner().equals(owner)) {
                return i + 1;
            }
        }
        return 0;
    }

    // ───────────────────────────── Avancer ─────────────────────────────

    private boolean counts(Player p) {
        return p != null && p.getGameMode() == GameMode.SURVIVAL && !Dungeons.isDungeonWorld(p.getWorld()) && !plugin.applications().isWaiting(p);
    }

    /** Ce joueur vient de faire {@code what} : les quêtes qui l'attendaient avancent. */
    private void did(Player p, Quest.Kind kind, Object what, int n) {
        for (Quest q : quests()) {
            if (q.kind() == kind && q.what().contains(what)) {
                add(p, q, n);
            }
        }
    }

    /** Une aventure (manche de donjon, Arpenteur, raid…) : voir les constantes de {@link Quest}. */
    public void adventure(Player p, String what, int n) {
        if (!plugin.applications().isWaiting(p)) {
            did(p, Quest.Kind.AVENTURE, what, n);
        }
    }

    private void add(Player p, Quest q, int n) {
        String owner = owner(p);
        Crew c = crew(owner);
        int target = c.target(q);
        int before = c.done(q);
        if (before >= target || n <= 0) {
            return;
        }
        int more = Math.min(n, target - before);
        int now = before + more;
        c.done.put(q.id(), now);
        c.parts.computeIfAbsent(q.id(), k -> new HashMap<>()).merge(p.getUniqueId(), more, Integer::sum);
        touch();
        if (now >= target) {
            finish(c, q);
            return;
        }
        // Un petit rappel de temps en temps : tous les dixièmes, ou la première fois depuis longtemps
        long at = System.currentTimeMillis();
        if (now * 10 / target != before * 10 / target || at - told.getOrDefault(p.getUniqueId(), 0L) > 600_000) {
            told.put(p.getUniqueId(), at);
            p.sendActionBar(Text.mm("<" + q.kind().color + ">Quête</" + q.kind().color + "> <gray>" + q.label() + " <white>" + now + "</white> / " + target));
        }
    }

    private void finish(Crew c, Quest q) {
        c.finished++;
        boolean all = quests().stream().allMatch(c::complete);
        List<UUID> members = plugin.claims().members(c.owner);
        for (UUID u : members) {
            Player m = Bukkit.getPlayer(u);
            if (m != null) {
                Text.send(m, "<prefix><#7bed9f>✔ Quête accomplie</#7bed9f> <gray>:</gray> <white>" + q.label() + "</white> <gray>· +" + QUEST_XP + " XP"
                        + (all ? " · <#ffd35c>les six sont faites : +" + ALL_XP + " XP</#ffd35c>" : ""));
                m.playSound(m, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, all ? 1.0f : 1.3f);
            }
        }
        for (Map.Entry<UUID, Integer> e : c.parts.getOrDefault(q.id(), Map.of()).entrySet()) {
            if (e.getValue() >= c.target(q) * FAIR) {
                plugin.cosmetics().gain(e.getKey(), plugin.claims().playerName(e.getKey()), QUEST_COINS, "quête de faction");
            }
        }
        gain(c, QUEST_XP + (all ? ALL_XP : 0));
        save();
    }

    /** De l'expérience gagnée hors des quêtes (rituel, donjon, musée…). */
    public void bonus(Player p, int xp, String why) {
        if (xp > 0 && !plugin.applications().isWaiting(p)) {
            p.sendActionBar(Text.mm("<#c79bff>+" + xp + " XP de faction</#c79bff> <gray>· " + why));
            gain(crew(owner(p)), xp);
        }
    }

    public void gain(Crew c, int xp) {
        int before = c.level();
        c.xp = Math.max(0, c.xp + xp);
        touch();
        for (int l = before + 1; l <= c.level(); l++) {
            levelUp(c, l);
        }
    }

    private void levelUp(Crew c, int level) {
        ClaimManager claims = plugin.claims();
        claims.setCredits(c.owner, claims.credits(c.owner) + claims.chunkCost());
        boolean row = Crew.rows(level) > Crew.rows(level - 1);
        int coins = Crew.coins(level);
        for (UUID u : claims.members(c.owner)) {
            if (coins > 0) {
                plugin.cosmetics().gain(u, claims.playerName(u), coins, "niveau " + level + " de ta faction");
            }
            Player m = Bukkit.getPlayer(u);
            if (m != null) {
                m.showTitle(Title.title(Text.mm("<" + color(c.owner) + ">Niveau " + level), Text.mm("<gray>" + rewards(level)),
                        Title.Times.times(Duration.ofMillis(250), Duration.ofMillis(2600), Duration.ofMillis(600))));
                m.playSound(m, Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 0.9f);
            }
        }
        if (row) {
            widen(c);
        }
    }

    /** Ce que donne ce niveau, sur une ligne. */
    public static String rewards(int level) {
        List<String> l = new ArrayList<>(List.of("+1 chunk à prendre"));
        if (Crew.rows(level) > Crew.rows(level - 1)) {
            l.add(level == 1 ? "coffre de faction" : "+1 rangée de coffre");
        }
        if (Crew.coins(level) > 0) {
            l.add("+" + Crew.coins(level) + " " + Cosmetics.COIN + " chacun");
        }
        return String.join(" · ", l);
    }

    public String color(String owner) {
        Faction f = ClaimManager.isPersonal(owner) ? null : plugin.applications().faction(owner);
        return f == null ? "#9edcff" : f.color();
    }

    // ───────────────────────────── Livrer ─────────────────────────────

    /** Combien il a sur lui de ce que demande cette quête (objets ordinaires seulement). */
    public int carried(Player p, Quest q) {
        int n = 0;
        for (ItemStack i : p.getInventory().getStorageContents()) {
            if (gives(i, q)) {
                n += i.getAmount();
            }
        }
        return n;
    }

    private static boolean gives(ItemStack i, Quest q) {
        return i != null && q.what().contains(i.getType()) && !i.hasItemMeta();
    }

    /** Donne ce qu'il a sur lui pour cette quête. Renvoie la raison si rien n'est donné. */
    public String deliver(Player p, Quest q) {
        if (!counts(p)) {
            return "Pas ici : seulement en survie, sur le SMP.";
        }
        Crew c = crew(owner(p));
        int need = c.target(q) - c.done(q);
        if (need <= 0) {
            return "Cette quête est déjà faite.";
        }
        ItemStack[] all = p.getInventory().getStorageContents();
        int given = 0;
        for (int i = 0; i < all.length && given < need; i++) {
            if (gives(all[i], q)) {
                int n = Math.min(need - given, all[i].getAmount());
                given += n;
                ItemStack left = all[i].clone();
                left.setAmount(all[i].getAmount() - n);
                all[i] = left.getAmount() <= 0 ? null : left;
            }
        }
        if (given == 0) {
            return "Tu n'en as pas sur toi.";
        }
        p.getInventory().setStorageContents(all);
        p.playSound(p, Sound.ENTITY_ITEM_PICKUP, 0.8f, 0.7f);
        add(p, q, given);
        return null;
    }

    // ───────────────────────────── Coffre ─────────────────────────────

    private record Chest(String owner) implements InventoryHolder {
        @Override
        public @NotNull Inventory getInventory() {
            return Bukkit.createInventory(this, 9);
        }
    }

    /** Rangées du coffre de cette faction (toujours assez pour ce qu'il contient déjà). */
    private static int rows(Crew c) {
        int last = 0;
        for (int i = 0; i < c.chest.length; i++) {
            if (c.chest[i] != null && !c.chest[i].isEmpty()) {
                last = i + 1;
            }
        }
        return Math.clamp(Math.max(Crew.rows(c.level()), (last + 8) / 9), 1, 6);
    }

    /** Ouvre le coffre de sa faction. Renvoie la raison si c'est impossible. */
    public String openChest(Player p) {
        if (!counts(p)) {
            return "Pas ici : seulement en survie, sur le SMP.";
        }
        if (plugin.combat() != null && plugin.combat().inCombat(p)) {
            return "Tu es en plein combat.";
        }
        String owner = owner(p);
        p.openInventory(chests.computeIfAbsent(owner, k -> make(crew(k))));
        p.playSound(p, Sound.BLOCK_ENDER_CHEST_OPEN, 0.5f, 1.2f);
        return null;
    }

    private Inventory make(Crew c) {
        Inventory inv = Bukkit.createInventory(new Chest(c.owner), rows(c) * 9, Text.mm("Coffre · " + Text.escape(plugin.claims().ownerName(c.owner))));
        for (int i = 0; i < Math.min(inv.getSize(), c.chest.length); i++) {
            inv.setItem(i, c.chest[i]);
        }
        return inv;
    }

    private void store(String owner, Inventory inv) {
        crews.computeIfAbsent(owner, Crew::new).chest = Arrays.stream(inv.getContents()).map(i -> i == null ? null : i.clone()).toArray(ItemStack[]::new);
        dirty = true;
    }

    /** Une rangée de plus : ceux qui avaient le coffre ouvert le retrouvent agrandi. */
    private void widen(Crew c) {
        Inventory old = chests.remove(c.owner);
        if (old == null) {
            return;
        }
        store(c.owner, old);
        List<Player> viewers = old.getViewers().stream().filter(v -> v instanceof Player).map(v -> (Player) v).toList();
        if (!viewers.isEmpty()) {
            Inventory next = make(c);
            chests.put(c.owner, next);
            viewers.forEach(v -> v.openInventory(next));
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder(false) instanceof Chest c)) {
            return;
        }
        Inventory inv = chests.get(c.owner());
        if (inv == null || inv != event.getInventory() && !inv.equals(event.getInventory())) {
            return; // déjà remplacé par un plus grand
        }
        store(c.owner(), inv);
        if (inv.getViewers().stream().noneMatch(v -> !v.equals(event.getPlayer()))) {
            chests.remove(c.owner());
            save();
        }
    }

    // ───────────────────────────── Changer de faction ─────────────────────────────

    /** Il entre dans une faction : son expérience et son coffre de solo la rejoignent. */
    public void merge(UUID who, String to) {
        String from = ClaimManager.personalId(who);
        Crew solo = crews.get(from);
        if (solo == null || from.equals(to)) {
            return;
        }
        shut(from);
        shut(to);
        Crew c = crew(to);
        int xp = solo.xp;
        solo.xp = 0;
        solo.finished = 0;
        solo.done.clear();
        solo.parts.clear();
        solo.chest = pour(c, solo.chest);
        gain(c, xp);
        handBack(who);
        save();
    }

    /** Une faction supprimée : ses membres se partagent ce qu'il y avait dans le coffre. */
    public void dissolve(String owner, Collection<UUID> members) {
        shut(owner);
        Crew c = crews.get(owner);
        if (c == null) {
            return;
        }
        if (c.hasItems() && members.isEmpty()) {
            plugin.getLogger().warning("Faction supprimée sans membre : son coffre reste dans factions.yml (" + owner + ").");
            c.xp = 0;
            save();
            return;
        }
        List<UUID> list = List.copyOf(members);
        int n = 0;
        for (ItemStack i : c.chest) {
            if (i != null && !i.isEmpty()) {
                Crew solo = crews.computeIfAbsent(ClaimManager.personalId(list.get(n++ % list.size())), Crew::new);
                pour(solo, new ItemStack[]{i});
            }
        }
        crews.remove(owner);
        save();
    }

    /** Ferme ce coffre et range ce qu'il contient. */
    private void shut(String owner) {
        Inventory inv = chests.remove(owner);
        if (inv != null) {
            store(owner, inv);
            List.copyOf(inv.getViewers()).forEach(v -> v.closeInventory());
        }
    }

    /** Verse ces objets dans ce coffre ; renvoie ce qui n'est pas entré. */
    private static ItemStack[] pour(Crew c, ItemStack[] items) {
        Inventory all = Bukkit.createInventory(null, 54);
        for (int i = 0; i < Math.min(54, c.chest.length); i++) {
            all.setItem(i, c.chest[i]);
        }
        ItemStack[] left = all.addItem(Arrays.stream(items).filter(i -> i != null && !i.isEmpty()).map(ItemStack::clone).toArray(ItemStack[]::new)).values().toArray(ItemStack[]::new);
        c.chest = all.getContents();
        return left;
    }

    /** Membre d'une faction avec des objets restés dans son coffre de solo : ils lui sont rendus en main propre. */
    private void handBack(UUID who) {
        Crew solo = crews.get(ClaimManager.personalId(who));
        Player p = Bukkit.getPlayer(who);
        if (solo == null || p == null || !solo.hasItems() || solo.owner.equals(owner(p)) || p.getGameMode() != GameMode.SURVIVAL || Dungeons.isDungeonWorld(p.getWorld())) {
            return;
        }
        ItemStack[] items = Arrays.stream(solo.chest).filter(i -> i != null && !i.isEmpty()).toArray(ItemStack[]::new);
        solo.chest = new ItemStack[0];
        for (ItemStack i : p.getInventory().addItem(items).values()) {
            p.getWorld().dropItem(p.getLocation(), i);
        }
        Text.send(p, "<prefix><gray>Le reste de ton coffre perso t'est rendu.");
        save();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> handBack(id), 60L);
    }

    // ───────────────────────────── Ce qui fait avancer les quêtes ─────────────────────────────

    /** Un bloc posé par un joueur : le casser ne comptera pas (gardé dans son tronçon). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Block b = event.getBlock();
        if (TRACKED.contains(b.getType())) {
            int[] old = b.getChunk().getPersistentDataContainer().getOrDefault(placed, PersistentDataType.INTEGER_ARRAY, new int[0]);
            int[] next = Arrays.copyOf(old, old.length + 1);
            next[old.length] = spot(b);
            b.getChunk().getPersistentDataContainer().set(placed, PersistentDataType.INTEGER_ARRAY, next);
        }
    }

    /** La place d'un bloc dans son tronçon. */
    private static int spot(Block b) {
        return b.getY() + 2048 << 8 | (b.getX() & 15) << 4 | b.getZ() & 15;
    }

    /** Vrai si ce bloc avait été posé par un joueur (il est alors oublié). */
    private boolean wasPlaced(Block b) {
        Chunk c = b.getChunk();
        int[] all = c.getPersistentDataContainer().get(placed, PersistentDataType.INTEGER_ARRAY);
        if (all == null) {
            return false;
        }
        int key = spot(b);
        int[] left = Arrays.stream(all).filter(k -> k != key).toArray();
        if (left.length == all.length) {
            return false;
        }
        if (left.length == 0) {
            c.getPersistentDataContainer().remove(placed);
        } else {
            c.getPersistentDataContainer().set(placed, PersistentDataType.INTEGER_ARRAY, left);
        }
        return true;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Block b = event.getBlock();
        Material m = b.getType();
        boolean tracked = TRACKED.contains(m);
        if (tracked && wasPlaced(b) || !counts(event.getPlayer())) {
            return;
        }
        if (b.getBlockData() instanceof Ageable a) {
            if (a.getAge() == a.getMaximumAge()) {
                did(event.getPlayer(), Quest.Kind.RECOLTE, m, 1);
            }
        } else if (tracked) {
            ItemStack tool = event.getPlayer().getInventory().getItemInMainHand();
            boolean silk = tool.getEnchantmentLevel(Enchantment.SILK_TOUCH) > 0 && m != Material.OBSIDIAN && m != Material.ANCIENT_DEBRIS;
            if (!silk && (m == Material.PUMPKIN || m == Material.MELON || b.isPreferredTool(tool))) {
                did(event.getPlayer(), Quest.Kind.MINAGE, m, 1);
                did(event.getPlayer(), Quest.Kind.RECOLTE, m, 1);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent event) {
        LivingEntity e = event.getEntity();
        if (counts(e.getKiller()) && e.getEntitySpawnReason() != CreatureSpawnEvent.SpawnReason.SPAWNER) {
            did(e.getKiller(), Quest.Kind.CHASSE, e.getType(), 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        if (event.getState() == PlayerFishEvent.State.CAUGHT_FISH && event.getCaught() instanceof Item i && counts(event.getPlayer()) && org.bukkit.Tag.ITEMS_FISHES.isTagged(i.getItemStack().getType())) {
            did(event.getPlayer(), Quest.Kind.METIER, Quest.FISH, 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreed(EntityBreedEvent event) {
        if (event.getBreeder() instanceof Player p && counts(p)) {
            did(p, Quest.Kind.METIER, Quest.BREED, 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrade(io.papermc.paper.event.player.PlayerTradeEvent event) {
        if (counts(event.getPlayer())) {
            did(event.getPlayer(), Quest.Kind.METIER, Quest.TRADE, 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEnchant(EnchantItemEvent event) {
        if (counts(event.getEnchanter())) {
            did(event.getEnchanter(), Quest.Kind.METIER, Quest.ENCHANT, 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSmelt(FurnaceExtractEvent event) {
        if (counts(event.getPlayer())) {
            did(event.getPlayer(), Quest.Kind.METIER, Quest.SMELT, event.getItemAmount());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVault(BlockDispenseLootEvent event) {
        if (event.getBlock().getType() == Material.VAULT && counts(event.getPlayer())) {
            did(event.getPlayer(), Quest.Kind.AVENTURE, Quest.VAULT, 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRaid(RaidFinishEvent event) {
        // Une seule fois par faction, même si plusieurs membres étaient là
        Set<String> seen = new HashSet<>();
        for (Player p : event.getWinners()) {
            if (counts(p) && seen.add(owner(p))) {
                did(p, Quest.Kind.AVENTURE, Quest.RAID, 1);
            }
        }
    }

    // ───────────────────────────── Réglages (admins, tests) ─────────────────────────────

    /** Le territoire de ce nom : une faction, ou un joueur solo (null : introuvable). */
    public String find(String name) {
        for (Faction f : plugin.applications().factions()) {
            if (!f.isWilderness() && (f.name().equalsIgnoreCase(name) || f.id().equalsIgnoreCase(name))) {
                return f.id();
            }
        }
        Player p = Bukkit.getPlayerExact(name);
        return p == null ? null : owner(p);
    }

    /** Pour les tests : relit le fichier comme au démarrage. */
    void reload() {
        save();
        crews.clear();
        task.cancel();
        start();
    }
}
