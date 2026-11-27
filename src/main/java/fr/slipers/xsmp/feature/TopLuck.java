package fr.slipers.xsmp.feature;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.discord.DiscordEvent;
import fr.slipers.xsmp.discord.DiscordNotifier;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.Statistic;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * TopLuck (anti x-ray) : compare les minerais rares trouvés par chaque joueur aux blocs qu'il a minés.
 *
 * <p>Les chiffres viennent des statistiques de Minecraft ("blocs minés"), donc tout l'historique du serveur
 * est pris en compte, joueurs hors ligne compris. Les trouvailles récentes (position des diamants, débris...)
 * sont relevées en direct pour pouvoir aller vérifier sur place.
 */
public final class TopLuck implements Listener {

    /** Minerais affichés. Les "rares" (avec un seuil) servent au score de chance. */
    public enum Ore {
        DIAMOND("Diamants", "diamant", "#5ce9f5", false, "diamond", 1.0, Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE),
        EMERALD("Émeraudes", "émeraude", "#55e07a", false, "emerald", 0.5, Material.EMERALD_ORE, Material.DEEPSLATE_EMERALD_ORE),
        DEBRIS("Débris antiques", "débris antique", "#c2825a", true, "ancient-debris", 2.0, Material.ANCIENT_DEBRIS),
        GOLD("Or", "or", "#ffd23f", false, null, 0, Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE),
        IRON("Fer", "fer", "#e3c0a5", false, null, 0, Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE);

        private final String label;
        private final String single;
        private final String color;
        private final boolean nether;
        private final String thresholdKey;
        private final double defaultThreshold;
        private final Material[] blocks;

        Ore(String label, String single, String color, boolean nether, String thresholdKey, double defaultThreshold, Material... blocks) {
            this.label = label;
            this.single = single;
            this.color = color;
            this.nether = nether;
            this.thresholdKey = thresholdKey;
            this.defaultThreshold = defaultThreshold;
            this.blocks = blocks;
        }

        public String label() {
            return label;
        }

        public String single() {
            return single;
        }

        /** Couleur MiniMessage, ex : "#5ce9f5". */
        public String color() {
            return color;
        }

        public boolean nether() {
            return nether;
        }

        public boolean rare() {
            return thresholdKey != null;
        }

        static Ore of(Material material) {
            for (Ore ore : values()) {
                for (Material m : ore.blocks) {
                    if (m == material) {
                        return ore;
                    }
                }
            }
            return null;
        }
    }

    /** Blocs "de fond" : ce qu'on mine forcément en cherchant des minerais. */
    private static final Material[] OVERWORLD = {
            Material.STONE, Material.DEEPSLATE, Material.TUFF, Material.GRANITE, Material.DIORITE, Material.ANDESITE,
            Material.CALCITE, Material.DRIPSTONE_BLOCK, Material.SMOOTH_BASALT,
            Material.COAL_ORE, Material.DEEPSLATE_COAL_ORE, Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE,
            Material.COPPER_ORE, Material.DEEPSLATE_COPPER_ORE, Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE,
            Material.REDSTONE_ORE, Material.DEEPSLATE_REDSTONE_ORE, Material.LAPIS_ORE, Material.DEEPSLATE_LAPIS_ORE,
            Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE, Material.EMERALD_ORE, Material.DEEPSLATE_EMERALD_ORE};
    private static final Material[] NETHER = {
            Material.NETHERRACK, Material.BASALT, Material.BLACKSTONE,
            Material.NETHER_GOLD_ORE, Material.NETHER_QUARTZ_ORE, Material.GILDED_BLACKSTONE, Material.ANCIENT_DEBRIS};

    /** Statistiques de minage d'un joueur. */
    public record Stats(UUID uuid, String name, boolean online, int overworld, int nether, Map<Ore, Integer> ores) {

        public int count(Ore ore) {
            return ores.getOrDefault(ore, 0);
        }

        /** Blocs minés dans la dimension du minerai (pierre, deepslate... ou netherrack...). */
        public int base(Ore ore) {
            return ore.nether() ? nether : overworld;
        }

        /** Part du minerai parmi les blocs minés, en %. */
        public double percent(Ore ore) {
            int base = base(ore);
            return base <= 0 ? 0 : count(ore) * 100.0 / base;
        }

        public int total() {
            return overworld + nether;
        }
    }

    /** Minerais rares trouvés d'un coup (un filon). */
    public record Find(Ore ore, int count, String world, int x, int y, int z, long time) {
    }

    private record CachedFile(long modified, Map<String, Integer> mined) {
    }

    private final XSMPPlugin plugin;
    private final Map<UUID, Deque<Find>> finds = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastAlert = new HashMap<>();
    private final Map<UUID, CachedFile> files = new ConcurrentHashMap<>();

    public TopLuck(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    // ───────────────────────── Réglages ─────────────────────────

    public double threshold(Ore ore) {
        return ore.rare() ? plugin.getConfig().getDouble("topluck.thresholds." + ore.thresholdKey, ore.defaultThreshold) : 0;
    }

    public int minBlocks() {
        return Math.max(1, plugin.getConfig().getInt("topluck.min-blocks", 300));
    }

    public boolean alertsEnabled() {
        return plugin.getConfig().getBoolean("topluck.alerts", true);
    }

    // ───────────────────────── Score ─────────────────────────

    /** 0 à 100 : 50 = seuil suspect atteint, 100 = deux fois le seuil. 0 si pas assez de blocs minés pour juger. */
    public double score(Stats stats, Ore ore) {
        double threshold = threshold(ore);
        if (threshold <= 0 || stats.base(ore) < minBlocks() || stats.count(ore) < 3) {
            return 0;
        }
        return Math.min(100, 50 * stats.percent(ore) / threshold);
    }

    public double score(Stats stats) {
        double best = 0;
        for (Ore ore : Ore.values()) {
            best = Math.max(best, score(stats, ore));
        }
        return best;
    }

    /** Minerai le plus suspect du joueur (ou null). */
    public Ore worst(Stats stats) {
        Ore worst = null;
        double best = 0;
        for (Ore ore : Ore.values()) {
            double s = score(stats, ore);
            if (s > best) {
                best = s;
                worst = ore;
            }
        }
        return worst;
    }

    public boolean judged(Stats stats) {
        return stats.overworld() >= minBlocks() || stats.nether() >= minBlocks();
    }

    public static String scoreColor(double score) {
        return score >= 90 ? "#ff3b3b" : score >= 50 ? "#ff7a59" : score >= 25 ? "#ffd23f" : "#5fe07a";
    }

    public String verdict(Stats stats) {
        if (!judged(stats)) {
            return "<gray>Pas assez minés pour juger";
        }
        double score = score(stats);
        String label = score >= 90 ? "Très suspect" : score >= 50 ? "Suspect" : score >= 25 ? "À surveiller" : "Normal";
        return "<" + scoreColor(score) + ">" + label;
    }

    /** Moyenne du serveur (en %) pour chaque minerai, sur les joueurs ayant assez miné. */
    public Map<Ore, Double> averages(List<Stats> all) {
        Map<Ore, Double> result = new EnumMap<>(Ore.class);
        for (Ore ore : Ore.values()) {
            long found = 0;
            long base = 0;
            for (Stats s : all) {
                if (s.base(ore) >= minBlocks()) {
                    found += s.count(ore);
                    base += s.base(ore);
                }
            }
            result.put(ore, base == 0 ? 0 : found * 100.0 / base);
        }
        return result;
    }

    // ───────────────────────── Lecture des statistiques ─────────────────────────

    /** Tous les joueurs qui ont déjà miné quelque chose, en ligne ou non. */
    public List<Stats> all() {
        List<Stats> list = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            seen.add(p.getUniqueId());
            Stats s = of(p);
            if (s.total() > 0) {
                list.add(s);
            }
        }
        // Joueurs hors ligne : un fichier de statistiques par joueur (world/players/stats/<uuid>.json)
        File[] files = statsFolder().toFile().listFiles((dir, name) -> name.endsWith(".json"));
        if (files != null) {
            for (File f : files) {
                UUID uuid;
                try {
                    uuid = UUID.fromString(f.getName().substring(0, f.getName().length() - 5));
                } catch (IllegalArgumentException e) {
                    continue;
                }
                if (!seen.add(uuid)) {
                    continue;
                }
                Stats s = offline(uuid, DeathTracker.nameOf(uuid));
                if (s != null && s.total() > 0) {
                    list.add(s);
                }
            }
        }
        return list;
    }

    public Stats of(Player player) {
        Map<Ore, Integer> ores = new EnumMap<>(Ore.class);
        for (Ore ore : Ore.values()) {
            int n = 0;
            for (Material m : ore.blocks) {
                n += mined(player, m);
            }
            ores.put(ore, n);
        }
        int overworld = 0;
        for (Material m : OVERWORLD) {
            overworld += mined(player, m);
        }
        int nether = 0;
        for (Material m : NETHER) {
            nether += mined(player, m);
        }
        return new Stats(player.getUniqueId(), player.getName(), true, overworld, nether, ores);
    }

    private static int mined(Player player, Material material) {
        try {
            return player.getStatistic(Statistic.MINE_BLOCK, material);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** Joueur en ligne ou non (null si aucune statistique). */
    public Stats of(UUID uuid, String name) {
        Player online = Bukkit.getPlayer(uuid);
        return online != null ? of(online) : offline(uuid, name);
    }

    private Stats offline(UUID uuid, String name) {
        Map<String, Integer> mined = readMined(uuid);
        if (mined == null) {
            return null;
        }
        Map<Ore, Integer> ores = new EnumMap<>(Ore.class);
        for (Ore ore : Ore.values()) {
            int n = 0;
            for (Material m : ore.blocks) {
                n += mined.getOrDefault(m.getKey().toString(), 0);
            }
            ores.put(ore, n);
        }
        int overworld = 0;
        for (Material m : OVERWORLD) {
            overworld += mined.getOrDefault(m.getKey().toString(), 0);
        }
        int nether = 0;
        for (Material m : NETHER) {
            nether += mined.getOrDefault(m.getKey().toString(), 0);
        }
        return new Stats(uuid, name, false, overworld, nether, ores);
    }

    /** Dossier des statistiques : world/players/stats (Minecraft 26) ou world/stats (anciens mondes). */
    private Path statsFolder() {
        List<World> worlds = Bukkit.getWorlds();
        String level = worlds.isEmpty() ? "world" : worlds.getFirst().getName();
        Path root = Bukkit.getWorldContainer().toPath().resolve(level);
        for (String sub : new String[]{"players/stats", "stats"}) {
            Path p = root.resolve(sub);
            if (Files.isDirectory(p)) {
                return p;
            }
        }
        return root.resolve("players/stats");
    }

    /** Lit "blocs minés" dans le fichier de statistiques d'un joueur hors ligne (avec cache). */
    private Map<String, Integer> readMined(UUID uuid) {
        Path file = statsFolder().resolve(uuid + ".json");
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            long modified = Files.getLastModifiedTime(file).toMillis();
            CachedFile cached = files.get(uuid);
            if (cached != null && cached.modified() == modified) {
                return cached.mined();
            }
            Map<String, Integer> mined = new HashMap<>();
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                JsonElement root = JsonParser.parseReader(reader);
                JsonObject stats = root.isJsonObject() ? root.getAsJsonObject().getAsJsonObject("stats") : null;
                JsonObject section = stats != null ? stats.getAsJsonObject("minecraft:mined") : null;
                if (section != null) {
                    for (Map.Entry<String, JsonElement> e : section.entrySet()) {
                        mined.put(e.getKey(), e.getValue().getAsInt());
                    }
                }
            }
            files.put(uuid, new CachedFile(modified, mined));
            return mined;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    // ───────────────────────── Trouvailles en direct ─────────────────────────

    public List<Find> finds(UUID uuid) {
        Deque<Find> deque = finds.get(uuid);
        if (deque == null) {
            return List.of();
        }
        synchronized (deque) {
            List<Find> list = new ArrayList<>(deque);
            Collections.reverse(list);
            return list;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Ore ore = Ore.of(event.getBlock().getType());
        Player player = event.getPlayer();
        if (ore == null || !ore.rare() || (player.getGameMode() != GameMode.SURVIVAL && player.getGameMode() != GameMode.ADVENTURE)) {
            return;
        }
        Location loc = event.getBlock().getLocation();
        long now = System.currentTimeMillis();
        Deque<Find> deque = finds.computeIfAbsent(player.getUniqueId(), k -> new ArrayDeque<>());
        synchronized (deque) {
            Find last = deque.peekLast();
            // Même filon : même minerai, tout près et dans la minute
            if (last != null && last.ore() == ore && last.world().equals(loc.getWorld().getName())
                    && Math.abs(last.x() - loc.getBlockX()) <= 4 && Math.abs(last.y() - loc.getBlockY()) <= 4
                    && Math.abs(last.z() - loc.getBlockZ()) <= 4 && now - last.time() < 60_000) {
                deque.pollLast();
                deque.addLast(new Find(ore, last.count() + 1, last.world(), last.x(), last.y(), last.z(), now));
            } else {
                deque.addLast(new Find(ore, 1, loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ(), now));
                while (deque.size() > 20) {
                    deque.pollFirst();
                }
            }
        }
        // La statistique "miné" n'est comptée qu'après l'événement
        Bukkit.getScheduler().runTask(plugin, () -> checkAlert(player));
    }

    private void checkAlert(Player player) {
        if (!alertsEnabled() || !player.isOnline()) {
            return;
        }
        Stats stats = of(player);
        double score = score(stats);
        if (score < plugin.getConfig().getDouble("topluck.alert-score", 50)) {
            return;
        }
        long now = System.currentTimeMillis();
        long cooldown = Math.max(1, plugin.getConfig().getLong("topluck.alert-cooldown-minutes", 15)) * 60_000L;
        Long last = lastAlert.get(player.getUniqueId());
        if (last != null && now - last < cooldown) {
            return;
        }
        lastAlert.put(player.getUniqueId(), now);
        Ore ore = worst(stats);
        if (ore == null) {
            return;
        }
        Map<Ore, Double> avg = averages(all());
        String percent = percent(stats.percent(ore));
        String times = times(stats.percent(ore), avg.get(ore));
        String name = player.getName();
        String message = "<prefix><#ff7a59>⚠ TopLuck :</#ff7a59> <white>" + name + "</white> <gray>a trouvé <" + ore.color() + ">"
                + stats.count(ore) + " " + ore.label().toLowerCase(Locale.ROOT) + "</" + ore.color() + "> pour <white>"
                + stats.base(ore) + "</white> blocs minés (<white>" + percent + "</white>" + times + ").</gray> "
                + "<click:run_command:'/xsmp topluck " + name + "'><hover:show_text:'<gray>Voir le détail'><gold>[Détails]</gold></hover></click> "
                + "<click:run_command:'/xsmp topluck " + name + " tp'><hover:show_text:'<gray>Se téléporter à lui'><aqua>[TP]</aqua></hover></click>";
        plugin.getLogger().warning("TopLuck : " + name + " a trouvé " + stats.count(ore) + " " + ore.label().toLowerCase(Locale.ROOT)
                + " pour " + stats.base(ore) + " blocs minés (" + percent + times + ").");
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission(Perms.ADMIN)) {
                Text.send(p, message);
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BIT, 0.8f, 0.6f);
            }
        }
        plugin.discord().send(DiscordEvent.TOPLUCK, "🔎 Alerte TopLuck : " + DiscordNotifier.escape(name),
                "**" + DiscordNotifier.escape(name) + "** a trouvé " + stats.count(ore) + " " + ore.label().toLowerCase(Locale.ROOT)
                        + " pour " + stats.base(ore) + " blocs minés (" + percent + times + "). "
                        + "Score de chance : " + Math.round(score) + "/100.",
                player.getUniqueId(), name);
    }

    // ───────────────────────── Textes ─────────────────────────

    public static String percent(double value) {
        return String.format(Locale.FRANCE, value >= 10 ? "%.1f %%" : "%.2f %%", value);
    }

    /** " · ×2,4 la moyenne" (vide si pas de moyenne). */
    public static String times(double value, Double average) {
        if (average == null || average <= 0) {
            return "";
        }
        return ", ×" + String.format(Locale.FRANCE, "%.1f", value / average) + " la moyenne";
    }

    public static String ago(long time) {
        long minutes = Math.max(0, (System.currentTimeMillis() - time) / 60_000);
        if (minutes < 1) {
            return "à l'instant";
        }
        if (minutes < 60) {
            return "il y a " + minutes + " min";
        }
        long hours = minutes / 60;
        if (hours < 48) {
            return "il y a " + hours + " h";
        }
        return "il y a " + (hours / 24) + " j";
    }

    // ───────────────────────── Sauvegarde ─────────────────────────

    private File file() {
        return new File(plugin.getDataFolder(), "topluck.yml");
    }

    public void load() {
        File file = file();
        if (!file.isFile()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        var section = yaml.getConfigurationSection("finds");
        if (section == null) {
            return;
        }
        for (String key : section.getKeys(false)) {
            try {
                UUID uuid = UUID.fromString(key);
                Deque<Find> deque = new ArrayDeque<>();
                for (String line : section.getStringList(key)) {
                    String[] p = line.split(";");
                    if (p.length == 7) {
                        deque.addLast(new Find(Ore.valueOf(p[0]), Integer.parseInt(p[1]), p[2],
                                Integer.parseInt(p[3]), Integer.parseInt(p[4]), Integer.parseInt(p[5]), Long.parseLong(p[6])));
                    }
                }
                finds.put(uuid, deque);
            } catch (IllegalArgumentException ignored) {
                // ligne abîmée : ignorée
            }
        }
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().setHeader(List.of("Dernières trouvailles de minerais rares (TopLuck). Format : minerai;nombre;monde;x;y;z;date"));
        finds.forEach((uuid, deque) -> {
            List<String> lines = new ArrayList<>();
            synchronized (deque) {
                for (Find f : deque) {
                    lines.add(f.ore().name() + ";" + f.count() + ";" + f.world() + ";" + f.x() + ";" + f.y() + ";" + f.z() + ";" + f.time());
                }
            }
            yaml.set("finds." + uuid, lines);
        });
        try {
            yaml.save(file());
        } catch (IOException e) {
            plugin.getLogger().warning("Impossible d'enregistrer topluck.yml : " + e.getMessage());
        }
    }
}
