package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.XSMPPlugin;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.SpawnCategory;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.world.WorldLoadEvent;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * Nombre de mobs qui apparaissent naturellement, réglé en pourcentage du normal, séparément pour les mobs
 * passifs (animaux, poissons, chauves-souris...) et les mobs agressifs (zombies, squelettes, creepers...).
 * <p>
 * Agit sur les limites de spawn de chaque monde (comme spawn-limits de bukkit.yml) : effet immédiat, sans
 * redémarrage. Les valeurs d'origine sont gardées dans les propriétés de la JVM pour survivre à une mise à jour
 * à chaud, et remises quand le plugin s'arrête.
 * <p>
 * Règle aussi l'XP donnée par la reproduction des animaux (en % du normal, ×3 par défaut).
 */
public final class MobCaps implements Listener {

    public static final int MIN = 0;
    public static final int MAX = 500;
    private static final String BASE_PROP = "xsmp.mobs.base.";

    public enum Kind {
        PASSIVE("passive-percent", "Mobs passifs", "animaux, poissons, chauves-souris...",
                EnumSet.of(SpawnCategory.ANIMAL, SpawnCategory.WATER_ANIMAL, SpawnCategory.WATER_AMBIENT,
                        SpawnCategory.WATER_UNDERGROUND_CREATURE, SpawnCategory.AXOLOTL, SpawnCategory.AMBIENT),
                SpawnCategory.ANIMAL),
        HOSTILE("hostile-percent", "Mobs agressifs", "zombies, squelettes, creepers, araignées...",
                EnumSet.of(SpawnCategory.MONSTER), SpawnCategory.MONSTER);

        private final String key;
        private final String label;
        private final String examples;
        private final Set<SpawnCategory> categories;
        private final SpawnCategory main;

        Kind(String key, String label, String examples, Set<SpawnCategory> categories, SpawnCategory main) {
            this.key = key;
            this.label = label;
            this.examples = examples;
            this.categories = categories;
            this.main = main;
        }

        public String label() {
            return label;
        }

        public String examples() {
            return examples;
        }

        /** passifs / agressifs (et variantes anglaises). */
        public static Kind parse(String input) {
            return switch (input.toLowerCase(Locale.ROOT)) {
                case "passif", "passifs", "passive", "passives", "animaux", "animals", "pacifiques" -> PASSIVE;
                case "agressif", "agressifs", "agressive", "agressives", "hostile", "hostiles", "monstres", "monsters" -> HOSTILE;
                default -> null;
            };
        }
    }

    private final XSMPPlugin plugin;

    public MobCaps(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        applyAll();
    }

    /** Remet les limites d'origine dans tous les mondes. */
    public void shutdown() {
        for (World world : Bukkit.getWorlds()) {
            for (Kind kind : Kind.values()) {
                for (SpawnCategory category : kind.categories) {
                    world.setSpawnLimit(category, base(world, category));
                }
            }
        }
    }

    public int percent(Kind kind) {
        return clamp(plugin.getConfig().getInt("mobs." + kind.key, 100));
    }

    /** Change le pourcentage, l'enregistre et l'applique tout de suite à tous les mondes. Renvoie la valeur gardée. */
    public int setPercent(Kind kind, int percent) {
        int value = clamp(percent);
        plugin.getConfig().set("mobs." + kind.key, value);
        plugin.saveConfig();
        applyAll();
        plugin.getLogger().info(kind.label + " : " + value + " % du normal (limite " + limit(kind) + ", normal " + normalLimit(kind) + ").");
        return value;
    }

    public void applyAll() {
        for (World world : Bukkit.getWorlds()) {
            apply(world);
        }
    }

    private void apply(World world) {
        for (Kind kind : Kind.values()) {
            int percent = percent(kind);
            for (SpawnCategory category : kind.categories) {
                world.setSpawnLimit(category, scaled(base(world, category), percent));
            }
        }
    }

    /** Limite actuelle de la catégorie principale (animaux / monstres) dans le monde principal. */
    public int limit(Kind kind) {
        World world = mainWorld();
        return world == null ? 0 : world.getSpawnLimit(kind.main);
    }

    /** Limite normale (sans réglage XSMP) de la catégorie principale. */
    public int normalLimit(Kind kind) {
        World world = mainWorld();
        return world == null ? 0 : base(world, kind.main);
    }

    /** Mobs de ce type chargés en ce moment, tous mondes confondus. */
    public int loaded(Kind kind) {
        int count = 0;
        for (World world : Bukkit.getWorlds()) {
            if (fr.slipers.xsmp.util.VoidWorlds.ours(world)) {
                continue;
            }
            for (LivingEntity entity : world.getLivingEntities()) {
                if (kind.categories.contains(entity.getSpawnCategory())) {
                    count++;
                }
            }
        }
        return count;
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        apply(event.getWorld());
    }

    // ───────────────────────────── XP de l'élevage ─────────────────────────────

    public static final int XP_MAX = 1000;

    /** XP donnée par une reproduction, en % du normal (vanilla : 1 à 7 points). */
    public int breedingXpPercent() {
        return Math.max(0, Math.min(XP_MAX, plugin.getConfig().getInt("mobs.breeding-xp-percent", 300)));
    }

    public int setBreedingXpPercent(int percent) {
        int value = Math.max(0, Math.min(XP_MAX, percent));
        plugin.getConfig().set("mobs.breeding-xp-percent", value);
        plugin.saveConfig();
        plugin.getLogger().info("XP de l'élevage : " + value + " % du normal.");
        return value;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreed(EntityBreedEvent event) {
        int percent = breedingXpPercent();
        if (percent != 100) {
            event.setExperience(scaledXp(event.getExperience(), percent));
        }
    }

    public static int scaledXp(int base, int percent) {
        return Math.max(0, (int) Math.round(base * percent / 100.0));
    }

    private static World mainWorld() {
        return Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().getFirst();
    }

    /** Limite d'origine du monde, retenue la première fois qu'on la voit (avant toute modification). */
    private static int base(World world, SpawnCategory category) {
        String key = BASE_PROP + world.getUID() + "." + category.name();
        String stored = System.getProperty(key);
        if (stored != null) {
            try {
                return Integer.parseInt(stored);
            } catch (NumberFormatException ignored) {
                // valeur abîmée : on la reprend du monde
            }
        }
        int base = world.getSpawnLimit(category);
        System.setProperty(key, String.valueOf(base));
        return base;
    }

    static int clamp(int percent) {
        return Math.max(MIN, Math.min(MAX, percent));
    }

    /** Limite pour un pourcentage ; jamais 0 tant que le pourcentage n'est pas 0. */
    static int scaled(int base, int percent) {
        if (base <= 0 || percent <= 0) {
            return percent <= 0 ? 0 : base;
        }
        return Math.max(1, (int) Math.round(base * percent / 100.0));
    }

    /** « 150 % » coloré : vert si normal, jaune si modifié, rouge si 0 ou très haut. */
    public static String coloredPercent(int percent) {
        String color = percent == 100 ? "<green>" : percent == 0 || percent > 200 ? "<red>" : "<yellow>";
        return color + percent + " %" + (percent == 100 ? " <dark_gray>(normal)" : "");
    }

    /** Lit « 150 », « 150% », « +10 », « -20 » (relatif au pourcentage actuel) ou « reset ». Null si invalide. */
    public static Integer parsePercent(String input, int current) {
        String s = input.trim().replace("%", "").replace(" ", "");
        if (s.equalsIgnoreCase("reset") || s.equalsIgnoreCase("normal") || s.equalsIgnoreCase("defaut") || s.equalsIgnoreCase("défaut")) {
            return 100;
        }
        try {
            int value = Integer.parseInt(s.startsWith("+") ? s.substring(1) : s);
            return s.startsWith("+") || s.startsWith("-") ? current + value : value;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
