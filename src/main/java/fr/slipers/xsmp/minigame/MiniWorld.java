package fr.slipers.xsmp.minigame;

import fr.slipers.xsmp.util.VoidGenerator;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameRule;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.Biome;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;
import org.jetbrains.annotations.NotNull;

import java.lang.ref.SoftReference;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

/**
 * Le monde des mini-jeux : chaque map a sa bande de 4096 blocs le long de X, et s'y répète le long de Z pour que plusieurs
 * parties se jouent en même temps. Le dessin se fait à la première visite, hors du fil principal, pendant que le monde
 * prépare ses tronçons ; une fois sauvegardés, ils se rechargent comme n'importe lesquels.
 */
final class MiniWorld {

    /** Le nom du monde, reconnu partout comme un monde à nous. */
    static final String BASE = "xsmp_minijeux";
    /** À augmenter quand le dessin d'une map change : le monde est alors refait, et les anciens fantômes oubliés. */
    static final int DESIGN = 1;

    /** Le décor et le plan d'une map. Le décor se redessine tout seul si la mémoire l'a repris. */
    static final class Sketch {
        private final Stage stage;
        private volatile Plan plan;
        private SoftReference<Canvas> canvas = new SoftReference<>(null);

        Sketch(Stage stage) {
            this.stage = stage;
        }

        synchronized Canvas canvas() {
            Canvas c = canvas.get();
            if (c == null) {
                c = new Canvas(1000L + stage.ordinal() * 77L);
                Plan p = stage.draw(c);
                if (plan == null) {
                    plan = p;
                }
                canvas = new SoftReference<>(c);
            }
            return c;
        }

        Plan plan() {
            if (plan == null) {
                canvas();
            }
            return plan;
        }

        boolean ready() {
            return plan != null;
        }
    }

    private static final Map<Stage, Sketch> SKETCHES = new EnumMap<>(Stage.class);

    static {
        for (Stage s : Stage.values()) {
            SKETCHES.put(s, new Sketch(s));
        }
    }

    static Sketch sketch(Stage s) {
        return SKETCHES.get(s);
    }

    private MiniWorld() {
    }

    /** Pose le dessin dans un tronçon neuf, après le nettoyage de {@link VoidGenerator}. */
    private static final BlockPopulator PAINT = new BlockPopulator() {
        @Override
        public void populate(@NotNull WorldInfo info, @NotNull Random random, int chunkX, int chunkZ, @NotNull LimitedRegion region) {
            Stage s = Stage.at(chunkX << 4);
            if (s == null) {
                return;
            }
            int cx = chunkX - (s.ox() >> 4);
            int every = Stage.COPIES_SPACING >> 4;
            int cz = Math.floorMod(chunkZ + every / 2, every) - every / 2;
            if (!s.game.floor && chunkZ != cz) {
                return;
            }
            int x0 = chunkX << 4;
            int z0 = chunkZ << 4;
            sketch(s).canvas().chunk(cx, cz, info.getMinHeight(), info.getMaxHeight() - 1, (x, y, z, d) -> region.setBlockData(x0 + x, y, z0 + z, d));
        }
    };

    private static final class Generator extends VoidGenerator {
        @Override
        public @NotNull List<BlockPopulator> getDefaultPopulators(@NotNull World world) {
            List<BlockPopulator> all = new java.util.ArrayList<>(super.getDefaultPopulators(world));
            all.add(PAINT);
            return all;
        }

        @Override
        public BiomeProvider getDefaultBiomeProvider(@NotNull WorldInfo info) {
            return new BiomeProvider() {
                private final List<Biome> all = Arrays.stream(Stage.values()).map(s -> s.biome).collect(Collectors.toSet()).stream().toList();

                @Override
                public @NotNull Biome getBiome(@NotNull WorldInfo w, int x, int y, int z) {
                    Stage s = Stage.at(x);
                    return s == null ? Biome.THE_VOID : s.biome;
                }

                @Override
                public @NotNull List<Biome> getBiomes(@NotNull WorldInfo w) {
                    return all.contains(Biome.THE_VOID) ? all : java.util.stream.Stream.concat(all.stream(), java.util.stream.Stream.of(Biome.THE_VOID)).toList();
                }
            };
        }

        @Override
        public Location getFixedSpawnLocation(@NotNull World world, @NotNull Random random) {
            return new Location(world, 0.5, 80, 0.5);
        }
    }

    static World open(String name) {
        World w = new WorldCreator(name).generator(new Generator()).generateStructures(false).createWorld();
        if (w == null) {
            throw new IllegalStateException("Impossible de créer le monde des mini-jeux.");
        }
        w.setDifficulty(Difficulty.NORMAL);
        w.setAutoSave(true);
        w.setSpawnLocation(new Location(w, 0, 80, 0));
        for (GameRule<Boolean> off : List.of(GameRules.ADVANCE_TIME, GameRules.ADVANCE_WEATHER, GameRules.SPAWN_MOBS, GameRules.SPAWN_MONSTERS, GameRules.SPAWN_PHANTOMS, GameRules.SPAWN_PATROLS,
                GameRules.SPAWN_WANDERING_TRADERS, GameRules.SPAWN_WARDENS, GameRules.SHOW_DEATH_MESSAGES, GameRules.SHOW_ADVANCEMENT_MESSAGES, GameRules.LOCATOR_BAR, GameRules.BLOCK_DROPS,
                GameRules.ENTITY_DROPS, GameRules.MOB_GRIEFING, GameRules.FALL_DAMAGE, GameRules.WATER_SOURCE_CONVERSION, GameRules.LAVA_SOURCE_CONVERSION)) {
            w.setGameRule(off, false);
        }
        w.setGameRule(GameRules.KEEP_INVENTORY, true);
        w.setGameRule(GameRules.IMMEDIATE_RESPAWN, true);
        w.setGameRule(GameRules.PVP, true);
        w.setGameRule(GameRules.RANDOM_TICK_SPEED, 0);
        w.setGameRule(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, 0);
        w.setTime(6000);
        w.setStorm(false);
        return w;
    }
}
