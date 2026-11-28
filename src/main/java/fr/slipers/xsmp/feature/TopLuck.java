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
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.Statistic;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.ConfigurationSection;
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
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * TopLuck (anti x-ray).
 *
 * <p>Deux sources :
 * <ul>
 *   <li><b>Le suivi en direct</b> (la vraie mesure) : pour chaque filon de minerai rare, on regarde s'il était
 *   visible (une grotte, de l'eau, de la lave le montrait) ou caché (le joueur a creusé lui-même jusqu'à lui).
 *   Trouver beaucoup de diamants dans les grottes est normal ; en trouver beaucoup de cachés en creusant très peu,
 *   c'est le signe d'un x-ray.</li>
 *   <li><b>L'historique</b> (statistiques Minecraft, joueurs hors ligne compris) : il ne sait pas d'où viennent les
 *   minerais, il donne donc au plus « À surveiller ». Il ne se méfie que si les diamants dépassent de loin les
 *   autres minerais (un joueur qui mine dans les grottes ramasse aussi du fer, du charbon...).</li>
 * </ul>
 */
public final class TopLuck implements Listener {

    /** Minerais affichés. Les "rares" (avec une clé de réglage) servent au score de chance. */
    public enum Ore {
        DIAMOND("Diamants", "diamant", "#5ce9f5", false, "diamond", 1.0, 30, 10, Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE),
        EMERALD("Émeraudes", "émeraude", "#55e07a", false, "emerald", 0.5, 8, 8, Material.EMERALD_ORE, Material.DEEPSLATE_EMERALD_ORE),
        DEBRIS("Débris antiques", "débris antique", "#c2825a", true, "ancient-debris", 0, 0, 12, Material.ANCIENT_DEBRIS),
        GOLD("Or", "or", "#ffd23f", false, null, 0, 0, 0, Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE),
        IRON("Fer", "fer", "#e3c0a5", false, null, 0, 0, 0, Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE);

        private final String label;
        private final String single;
        private final String color;
        private final boolean nether;
        private final String key;
        private final double defaultPercent;
        private final double defaultShare;
        private final double defaultHidden;
        private final Material[] blocks;

        Ore(String label, String single, String color, boolean nether, String key,
            double defaultPercent, double defaultShare, double defaultHidden, Material... blocks) {
            this.label = label;
            this.single = single;
            this.color = color;
            this.nether = nether;
            this.key = key;
            this.defaultPercent = defaultPercent;
            this.defaultShare = defaultShare;
            this.defaultHidden = defaultHidden;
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
            return key != null;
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
    /** Tous les minerais du monde normal (pour la part des diamants parmi les minerais minés). */
    private static final Material[] OVERWORLD_ORES = {
            Material.COAL_ORE, Material.DEEPSLATE_COAL_ORE, Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE,
            Material.COPPER_ORE, Material.DEEPSLATE_COPPER_ORE, Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE,
            Material.REDSTONE_ORE, Material.DEEPSLATE_REDSTONE_ORE, Material.LAPIS_ORE, Material.DEEPSLATE_LAPIS_ORE,
            Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE, Material.EMERALD_ORE, Material.DEEPSLATE_EMERALD_ORE};
    private static final Material[] NETHER = {
            Material.NETHERRACK, Material.BASALT, Material.BLACKSTONE,
            Material.NETHER_GOLD_ORE, Material.NETHER_QUARTZ_ORE, Material.GILDED_BLACKSTONE, Material.ANCIENT_DEBRIS};
    /** Bloc de fond → true s'il est du Nether. */
    private static final Map<Material, Boolean> BACKGROUND = new EnumMap<>(Material.class);

    static {
        for (Material m : OVERWORLD) {
            BACKGROUND.put(m, false);
        }
        for (Material m : NETHER) {
            BACKGROUND.put(m, true);
        }
    }

    private static final BlockFace[] FACES = {BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};

    /** L'historique seul ne dépasse jamais « À surveiller ». */
    static final double HISTORY_MAX = 40;
    /** Filons cachés minimum avant de juger sur le suivi en direct. */
    static final int MIN_HIDDEN = 4;
    /** Fenêtre "récente" du suivi (jours) : un joueur qui se met au x-ray n'est pas noyé par son ancien minage. */
    public static final int RECENT_DAYS = 7;
    private static final int KEEP_DAYS = 30;
    /** On se souvient des blocs cassés par chaque joueur pendant 15 min (les galeries qu'il vient de creuser). */
    private static final long BREAK_MEMORY = 15 * 60_000L;
    /** Deux blocs du même minerai à 2 blocs d'écart et à moins de 10 min : même filon. */
    private static final long VEIN_WINDOW = 10 * 60_000L;
    private static final int MAX_FINDS = 20;
    private static final long DAY = 86_400_000L;

    /** Statistiques Minecraft d'un joueur (tout l'historique). */
    public record Stats(UUID uuid, String name, boolean online, int overworld, int nether, int overworldOres, Map<Ore, Integer> ores) {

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

        /** Part du minerai parmi tous les minerais minés du monde normal, en %. */
        public double share(Ore ore) {
            return ore.nether() || overworldOres <= 0 ? 0 : count(ore) * 100.0 / overworldOres;
        }

        public int total() {
            return overworld + nether;
        }
    }

    /** Compteurs du suivi en direct : blocs de fond minés et filons cachés / visibles. */
    public static final class Counts {
        private int overworld;
        private int nether;
        private final int[] hidden = new int[Ore.values().length];
        private final int[] visible = new int[Ore.values().length];

        public int overworld() {
            return overworld;
        }

        public int nether() {
            return nether;
        }

        public int base(Ore ore) {
            return ore.nether() ? nether : overworld;
        }

        public int hidden(Ore ore) {
            return hidden[ore.ordinal()];
        }

        public int visible(Ore ore) {
            return visible[ore.ordinal()];
        }

        /** Filons cachés de tous les minerais rares. */
        public int hiddenRare() {
            int n = 0;
            for (Ore ore : Ore.values()) {
                if (ore.rare()) {
                    n += hidden[ore.ordinal()];
                }
            }
            return n;
        }

        public boolean empty() {
            if (overworld > 0 || nether > 0) {
                return false;
            }
            for (int i = 0; i < hidden.length; i++) {
                if (hidden[i] > 0 || visible[i] > 0) {
                    return false;
                }
            }
            return true;
        }

        void addBase(boolean inNether) {
            if (inNether) {
                nether++;
            } else {
                overworld++;
            }
        }

        void vein(Ore ore, boolean isHidden) {
            (isHidden ? hidden : visible)[ore.ordinal()]++;
        }

        /** Un filon compté caché s'est révélé visible (une autre partie touchait une grotte). */
        void reveal(Ore ore) {
            if (hidden[ore.ordinal()] > 0) {
                hidden[ore.ordinal()]--;
                visible[ore.ordinal()]++;
            }
        }

        void add(Counts other) {
            overworld += other.overworld;
            nether += other.nether;
            for (int i = 0; i < hidden.length; i++) {
                hidden[i] += other.hidden[i];
                visible[i] += other.visible[i];
            }
        }

        /** "1240;0;DIAMOND=3/12;EMERALD=0/1" */
        String serialize() {
            StringBuilder sb = new StringBuilder().append(overworld).append(';').append(nether);
            for (Ore ore : Ore.values()) {
                int i = ore.ordinal();
                if (hidden[i] > 0 || visible[i] > 0) {
                    sb.append(';').append(ore.name()).append('=').append(hidden[i]).append('/').append(visible[i]);
                }
            }
            return sb.toString();
        }

        static Counts parse(String line) {
            Counts c = new Counts();
            if (line == null || line.isBlank()) {
                return c;
            }
            String[] parts = line.split(";");
            try {
                c.overworld = Math.max(0, Integer.parseInt(parts[0].trim()));
                c.nether = parts.length > 1 ? Math.max(0, Integer.parseInt(parts[1].trim())) : 0;
            } catch (NumberFormatException e) {
                return new Counts();
            }
            for (int p = 2; p < parts.length; p++) {
                String[] kv = parts[p].split("=", 2);
                String[] hv = kv.length == 2 ? kv[1].split("/", 2) : new String[0];
                if (hv.length != 2) {
                    continue;
                }
                try {
                    Ore ore = Ore.valueOf(kv[0].trim());
                    c.hidden[ore.ordinal()] = Math.max(0, Integer.parseInt(hv[0].trim()));
                    c.visible[ore.ordinal()] = Math.max(0, Integer.parseInt(hv[1].trim()));
                } catch (IllegalArgumentException ignored) {
                    // minerai inconnu ou nombre abîmé : ignoré
                }
            }
            return c;
        }
    }

    /** Suivi en direct d'un joueur : depuis quand, en tout et sur les {@link #RECENT_DAYS} derniers jours. */
    public record Tracking(long since, Counts total, Counts recent) {
    }

    /** Un filon de minerai rare trouvé par un joueur. hidden : true = caché, false = visible, null = inconnu (ancienne version). */
    public static final class Find {
        private final Ore ore;
        private final String world;
        private final int x;
        private final int y;
        private final int z;
        private final long first;
        private int count;
        private long time;
        private Boolean hidden;

        Find(Ore ore, int count, String world, int x, int y, int z, long first, long time, Boolean hidden) {
            this.ore = ore;
            this.count = count;
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.first = first;
            this.time = time;
            this.hidden = hidden;
        }

        public Ore ore() {
            return ore;
        }

        public int count() {
            return count;
        }

        public String world() {
            return world;
        }

        public int x() {
            return x;
        }

        public int y() {
            return y;
        }

        public int z() {
            return z;
        }

        /** Dernier bloc miné du filon. */
        public long time() {
            return time;
        }

        public Boolean hidden() {
            return hidden;
        }

        /** " · caché" / " · visible" (MiniMessage), vide si inconnu. */
        public String exposureTag() {
            if (hidden == null) {
                return "";
            }
            return hidden ? " <#ff7a59>caché</#ff7a59>" : " <dark_gray>visible</dark_gray>";
        }

        String serialize() {
            return ore.name() + ";" + count + ";" + world + ";" + x + ";" + y + ";" + z + ";" + time + ";" + first + ";"
                    + (hidden == null ? "?" : hidden ? "H" : "V");
        }

        /** Format 1.4.2 (9 champs) ou ancien format (7 champs, sans visibilité). */
        static Find parse(String line) {
            String[] p = line.split(";");
            if (p.length != 7 && p.length != 9) {
                return null;
            }
            try {
                long time = Long.parseLong(p[6]);
                long first = p.length == 9 ? Long.parseLong(p[7]) : time;
                Boolean hidden = p.length == 9 ? switch (p[8]) {
                    case "H" -> Boolean.TRUE;
                    case "V" -> Boolean.FALSE;
                    default -> null;
                } : null;
                return new Find(Ore.valueOf(p[0]), Integer.parseInt(p[1]), p[2],
                        Integer.parseInt(p[3]), Integer.parseInt(p[4]), Integer.parseInt(p[5]), first, time, hidden);
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    /** Suivi en direct d'un joueur. */
    private static final class Miner {
        long since;
        final Counts total = new Counts();
        final TreeMap<Long, Counts> days = new TreeMap<>();
        final List<Find> finds = new ArrayList<>();

        Counts day(long day) {
            Counts c = days.computeIfAbsent(day, d -> new Counts());
            while (days.size() > KEEP_DAYS) {
                days.pollFirstEntry();
            }
            return c;
        }

        Counts recent(long today) {
            Counts sum = new Counts();
            for (Counts c : days.tailMap(today - RECENT_DAYS + 1, true).values()) {
                sum.add(c);
            }
            return sum;
        }
    }

    /** Bloc cassé par un joueur (pour reconnaître les galeries qu'il vient de creuser). */
    private record Mark(UUID player, long time, Material type) {
    }

    private record CachedFile(long modified, Map<String, Integer> mined) {
    }

    private final XSMPPlugin plugin;
    private final Map<UUID, Miner> miners = new ConcurrentHashMap<>();
    /** Monde → position du bloc → dernier joueur qui l'a cassé. */
    private final Map<UUID, Map<Long, Mark>> marks = new HashMap<>();
    private final Map<UUID, Long> lastAlert = new HashMap<>();
    private final Map<UUID, CachedFile> files = new ConcurrentHashMap<>();

    public TopLuck(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::prune, 1200L, 1200L);
        // Le suivi en direct est précieux : on l'enregistre régulièrement (pas seulement à l'arrêt)
        Bukkit.getScheduler().runTaskTimer(plugin, this::save, 6000L, 6000L);
    }

    // ───────────────────────── Réglages ─────────────────────────

    /** Historique : % minimum des blocs minés avant de se méfier. */
    public double threshold(Ore ore) {
        return ore.rare() ? plugin.getConfig().getDouble("topluck.thresholds." + ore.key, ore.defaultPercent) : 0;
    }

    /** Historique : part (en %) des minerais minés à partir de laquelle c'est louche. */
    public double shareThreshold(Ore ore) {
        return ore.rare() && !ore.nether() ? plugin.getConfig().getDouble("topluck.share." + ore.key, ore.defaultShare) : 0;
    }

    /** Suivi en direct : filons cachés pour 1000 blocs minés = seuil suspect (score 50). */
    public double hiddenThreshold(Ore ore) {
        return ore.rare() ? plugin.getConfig().getDouble("topluck.hidden-veins." + ore.key, ore.defaultHidden) : 0;
    }

    public int minBlocks() {
        return Math.max(1, plugin.getConfig().getInt("topluck.min-blocks", 300));
    }

    public boolean alertsEnabled() {
        return plugin.getConfig().getBoolean("topluck.alerts", true);
    }

    // ───────────────────────── Score ─────────────────────────

    /**
     * Score "historique" (0 à {@link #HISTORY_MAX}) : seulement si le minerai dépasse un % des blocs minés ET
     * représente une part anormale des minerais minés. Plus il y a de données, plus il compte.
     */
    static double historyScore(int count, int base, int ores, double minPercent, double share, int minBlocks) {
        if (minPercent <= 0 || share <= 0 || base < minBlocks || count < 3 || ores <= 0) {
            return 0;
        }
        if (count * 100.0 / base < minPercent) {
            return 0;
        }
        double shareRatio = (count * 100.0 / ores) / share;
        double strength = Math.max(0, Math.min(1, (shareRatio - 0.75) / 1.25));
        double confidence = Math.min(1, count / 20.0) * Math.min(1, base / 1500.0);
        return HISTORY_MAX * strength * confidence;
    }

    /**
     * Score du suivi en direct (0 à 100) : 50 = autant de filons cachés que le seuil (pour 1000 blocs minés),
     * 100 = deux fois plus. Peu de filons = score réduit (au moins {@link #MIN_HIDDEN}, pleine confiance à 12).
     */
    static double hiddenScore(int hidden, int base, double perThousand) {
        if (perThousand <= 0 || hidden < MIN_HIDDEN || base <= 0) {
            return 0;
        }
        double rate = hidden * 1000.0 / base;
        return Math.min(100, 50 * rate / perThousand) * Math.min(1, 0.4 + hidden / 20.0);
    }

    public double historyScore(Stats stats, Ore ore) {
        if (!ore.rare()) {
            return 0;
        }
        return historyScore(stats.count(ore), stats.base(ore), stats.overworldOres(), threshold(ore), shareThreshold(ore), minBlocks());
    }

    public double trackedScore(UUID uuid, Ore ore) {
        Tracking t = tracking(uuid);
        if (t == null || !ore.rare()) {
            return 0;
        }
        double threshold = hiddenThreshold(ore);
        return Math.max(hiddenScore(t.total().hidden(ore), t.total().base(ore), threshold),
                hiddenScore(t.recent().hidden(ore), t.recent().base(ore), threshold));
    }

    /** 0 à 100 : le pire des deux (historique plafonné à 40, suivi en direct). */
    public double score(Stats stats, Ore ore) {
        return Math.max(historyScore(stats, ore), trackedScore(stats.uuid(), ore));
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
        return stats.overworld() >= minBlocks() || stats.nether() >= minBlocks() || score(stats) > 0;
    }

    public static String scoreColor(double score) {
        return score >= 75 ? "#ff3b3b" : score >= 50 ? "#ff7a59" : score >= 25 ? "#ffd23f" : "#5fe07a";
    }

    public static String label(double score) {
        return score >= 75 ? "Très suspect" : score >= 50 ? "Suspect" : score >= 25 ? "À surveiller" : "Normal";
    }

    public String verdict(Stats stats) {
        if (!judged(stats)) {
            return "<gray>Pas assez miné pour juger";
        }
        double score = score(stats);
        return "<" + scoreColor(score) + ">" + label(score);
    }

    /** Pourquoi ce score (texte brut, sans couleurs), ou null si rien de notable. */
    public String reason(Stats stats) {
        Ore ore = worst(stats);
        if (ore == null) {
            return null;
        }
        String name = ore.label().toLowerCase(Locale.ROOT);
        double history = historyScore(stats, ore);
        Tracking t = tracking(stats.uuid());
        if (t != null && trackedScore(stats.uuid(), ore) >= history) {
            double threshold = hiddenThreshold(ore);
            boolean recent = hiddenScore(t.recent().hidden(ore), t.recent().base(ore), threshold)
                    >= hiddenScore(t.total().hidden(ore), t.total().base(ore), threshold);
            Counts c = recent ? t.recent() : t.total();
            return c.hidden(ore) + " filons de " + name + " cachés pour " + c.base(ore) + " blocs minés"
                    + (recent ? " (" + RECENT_DAYS + " derniers jours)" : " (depuis le début du suivi)");
        }
        return percent(stats.share(ore)) + " des minerais minés sont des " + name
                + " (" + stats.count(ore) + " pour " + stats.base(ore) + " blocs minés)";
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

    // ───────────────────────── Suivi en direct ─────────────────────────

    /** Position d'un bloc en un seul nombre (x et z sur 26 bits, y sur 12). */
    static long key(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38 | ((long) z & 0x3FFFFFFL) << 12 | (y & 0xFFFL);
    }

    private static long day(long time) {
        return Math.floorDiv(time, DAY);
    }

    /** Suivi en direct du joueur, ou null s'il n'a encore rien miné depuis l'installation. */
    public Tracking tracking(UUID uuid) {
        Miner m = miners.get(uuid);
        if (m == null || m.total.empty()) {
            return null;
        }
        return new Tracking(m.since, m.total, m.recent(day(System.currentTimeMillis())));
    }

    /** Filons cachés (tous minerais rares) depuis le début du suivi. */
    public int hiddenVeins(UUID uuid) {
        Miner m = miners.get(uuid);
        return m == null ? 0 : m.total.hiddenRare();
    }

    private Miner miner(UUID uuid, long now) {
        return miners.computeIfAbsent(uuid, k -> {
            Miner m = new Miner();
            m.since = now;
            return m;
        });
    }

    public List<Find> finds(UUID uuid) {
        Miner m = miners.get(uuid);
        if (m == null) {
            return List.of();
        }
        return new ArrayList<>(m.finds).reversed();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        if (player.getGameMode() != GameMode.SURVIVAL && player.getGameMode() != GameMode.ADVENTURE) {
            return;
        }
        if (record(player.getUniqueId(), event.getBlock(), event.getBlock().getType(), System.currentTimeMillis())) {
            // Les statistiques Minecraft ne sont comptées qu'après l'événement
            Bukkit.getScheduler().runTask(plugin, () -> checkAlert(player));
        }
    }

    /** Enregistre un bloc cassé par un joueur. true si c'était un minerai rare (vérifier l'alerte). */
    boolean record(UUID id, Block block, Material type, long now) {
        Map<Long, Mark> worldMarks = marks.computeIfAbsent(block.getWorld().getUID(), k -> new HashMap<>());
        boolean rare = false;
        Boolean inNether = BACKGROUND.get(type);
        if (inNether != null) {
            Miner miner = miner(id, now);
            miner.total.addBase(inNether);
            miner.day(day(now)).addBase(inNether);
        }
        Ore ore = Ore.of(type);
        if (ore != null && ore.rare()) {
            Miner miner = miner(id, now);
            boolean visible = exposed(block, id, now, worldMarks);
            Find vein = continuation(miner, ore, block, id, now, worldMarks);
            if (vein != null) {
                vein.count++;
                vein.time = now;
                if (visible && Boolean.TRUE.equals(vein.hidden)) {
                    vein.hidden = false;
                    miner.total.reveal(ore);
                    Counts c = miner.days.get(day(vein.first));
                    if (c != null) {
                        c.reveal(ore);
                    }
                }
            } else {
                miner.finds.add(new Find(ore, 1, block.getWorld().getName(), block.getX(), block.getY(), block.getZ(), now, now, !visible));
                while (miner.finds.size() > MAX_FINDS) {
                    miner.finds.removeFirst();
                }
                miner.total.vein(ore, !visible);
                miner.day(day(now)).vein(ore, !visible);
            }
            rare = true;
        }
        worldMarks.put(key(block.getX(), block.getY(), block.getZ()), new Mark(id, now, type));
        return rare;
    }

    /**
     * Le minerai était-il visible ? Oui si une de ses faces touche de l'air, de l'eau, de la lave... qui n'est pas une
     * galerie que ce joueur vient de creuser lui-même (grotte, ravin, mine abandonnée, trou fait par quelqu'un d'autre, TNT...).
     */
    private static boolean exposed(Block block, UUID player, long now, Map<Long, Mark> worldMarks) {
        for (BlockFace face : FACES) {
            Block next = block.getRelative(face);
            if (next.getBlockData().isOccluding()) {
                continue;
            }
            Mark mark = worldMarks.get(key(next.getX(), next.getY(), next.getZ()));
            if (mark != null && mark.player().equals(player) && now - mark.time() <= BREAK_MEMORY) {
                continue;
            }
            return true;
        }
        return false;
    }

    /** Le filon que le joueur est en train de miner, si ce bloc en fait partie (même minerai cassé tout près, récemment). */
    private static Find continuation(Miner miner, Ore ore, Block block, UUID player, long now, Map<Long, Mark> worldMarks) {
        boolean connected = false;
        search:
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    Mark mark = worldMarks.get(key(block.getX() + dx, block.getY() + dy, block.getZ() + dz));
                    if (mark != null && mark.player().equals(player) && now - mark.time() <= VEIN_WINDOW && Ore.of(mark.type()) == ore) {
                        connected = true;
                        break search;
                    }
                }
            }
        }
        if (!connected) {
            return null;
        }
        String world = block.getWorld().getName();
        for (int i = miner.finds.size() - 1; i >= 0; i--) {
            Find f = miner.finds.get(i);
            if (f.ore == ore) {
                return f.world.equals(world) && now - f.time <= VEIN_WINDOW ? f : null;
            }
        }
        return null;
    }

    /** Oublie les blocs cassés il y a plus de 15 min. */
    private void prune() {
        long now = System.currentTimeMillis();
        marks.values().forEach(map -> map.values().removeIf(m -> now - m.time() > BREAK_MEMORY));
        marks.values().removeIf(Map::isEmpty);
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
        String reason = reason(stats);
        if (reason == null) {
            return;
        }
        lastAlert.put(player.getUniqueId(), now);
        String name = player.getName();
        String verdict = label(score) + " (" + Math.round(score) + "/100)";
        String message = "<prefix><#ff7a59>⚠ TopLuck :</#ff7a59> <white>" + name + "</white> <gray>— " + Text.escape(reason) + ". "
                + "<" + scoreColor(score) + ">" + verdict + "</" + scoreColor(score) + "></gray> "
                + "<click:run_command:'/xsmp topluck " + name + "'><hover:show_text:'<gray>Voir le détail'><gold>[Détails]</gold></hover></click> "
                + "<click:run_command:'/xsmp topluck " + name + " tp'><hover:show_text:'<gray>Se téléporter à lui'><aqua>[TP]</aqua></hover></click>";
        plugin.getLogger().warning("TopLuck : " + name + " — " + reason + ". " + verdict + ".");
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission(Perms.ADMIN)) {
                Text.send(p, message);
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BIT, 0.8f, 0.6f);
            }
        }
        plugin.discord().send(DiscordEvent.TOPLUCK, "🔎 Alerte TopLuck : " + DiscordNotifier.escape(name),
                "**" + DiscordNotifier.escape(name) + "** — " + DiscordNotifier.escape(reason) + ".\nScore de chance : "
                        + Math.round(score) + "/100 (" + label(score) + ").",
                player.getUniqueId(), name);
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
        return new Stats(player.getUniqueId(), player.getName(), true,
                sum(OVERWORLD, m -> mined(player, m)), sum(NETHER, m -> mined(player, m)), sum(OVERWORLD_ORES, m -> mined(player, m)), ores);
    }

    private static int sum(Material[] materials, java.util.function.ToIntFunction<Material> mined) {
        int n = 0;
        for (Material m : materials) {
            n += mined.applyAsInt(m);
        }
        return n;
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
        java.util.function.ToIntFunction<Material> count = m -> mined.getOrDefault(m.getKey().toString(), 0);
        Map<Ore, Integer> ores = new EnumMap<>(Ore.class);
        for (Ore ore : Ore.values()) {
            ores.put(ore, sum(ore.blocks, count));
        }
        return new Stats(uuid, name, false, sum(OVERWORLD, count), sum(NETHER, count), sum(OVERWORLD_ORES, count), ores);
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

    // ───────────────────────── Textes ─────────────────────────

    public static String percent(double value) {
        return String.format(Locale.FRANCE, value >= 10 ? "%.1f %%" : "%.2f %%", value);
    }

    /** ", ×2,4 la moyenne" (vide si pas de moyenne). */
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
        ConfigurationSection findSection = yaml.getConfigurationSection("finds");
        if (findSection != null) {
            for (String key : findSection.getKeys(false)) {
                UUID uuid = uuid(key);
                if (uuid == null) {
                    continue;
                }
                Miner miner = miner(uuid, System.currentTimeMillis());
                for (String line : findSection.getStringList(key)) {
                    Find f = Find.parse(line);
                    if (f != null) {
                        miner.finds.add(f);
                    }
                }
                while (miner.finds.size() > MAX_FINDS) {
                    miner.finds.removeFirst();
                }
            }
        }
        ConfigurationSection tracked = yaml.getConfigurationSection("tracked");
        if (tracked != null) {
            for (String key : tracked.getKeys(false)) {
                UUID uuid = uuid(key);
                ConfigurationSection s = tracked.getConfigurationSection(key);
                if (uuid == null || s == null) {
                    continue;
                }
                Miner miner = miner(uuid, s.getLong("since", System.currentTimeMillis()));
                miner.since = s.getLong("since", miner.since);
                Counts total = Counts.parse(s.getString("total"));
                miner.total.add(total);
                ConfigurationSection days = s.getConfigurationSection("days");
                if (days != null) {
                    for (String d : days.getKeys(false)) {
                        try {
                            miner.day(Long.parseLong(d)).add(Counts.parse(days.getString(d)));
                        } catch (NumberFormatException ignored) {
                            // jour abîmé : ignoré
                        }
                    }
                }
            }
        }
    }

    private static UUID uuid(String key) {
        try {
            return UUID.fromString(key);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().setHeader(List.of(
                "TopLuck (anti x-ray), géré par XSMP.",
                "finds : derniers filons de minerais rares. Format : minerai;nombre;monde;x;y;z;dernier bloc;premier bloc;H (caché) / V (visible)",
                "tracked : suivi en direct. Format : blocs monde normal;blocs Nether;MINERAI=cachés/visibles..."));
        miners.forEach((uuid, miner) -> {
            if (!miner.finds.isEmpty()) {
                yaml.set("finds." + uuid, miner.finds.stream().map(Find::serialize).toList());
            }
            if (!miner.total.empty()) {
                String path = "tracked." + uuid;
                yaml.set(path + ".since", miner.since);
                yaml.set(path + ".total", miner.total.serialize());
                miner.days.forEach((d, c) -> yaml.set(path + ".days." + d, c.serialize()));
            }
        });
        try {
            yaml.save(file());
        } catch (IOException e) {
            plugin.getLogger().warning("Impossible d'enregistrer topluck.yml : " + e.getMessage());
        }
    }
}
