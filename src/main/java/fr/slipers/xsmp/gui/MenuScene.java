package fr.slipers.xsmp.gui;

import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.block.data.BlockData;

import java.util.HashMap;
import java.util.Map;

/**
 * Les décors du menu plein écran. La grotte ({@link LushCave}) est toujours creusée de la même façon ; seul son
 * habillage change : mousse et azalées, ou désert (au choix sur le SMP, réglage Affichage → « Décor désert »), Nether,
 * End, Deep Dark du Warden, glace, cerisiers ou temple sous-marin (au lobby, l'un des huit est tiré au sort à chaque
 * connexion).
 */
public final class MenuScene {

    private MenuScene() {
    }

    public enum Theme {
        LUSH(Map.of(), new Sound[]{Sound.BLOCK_POINTED_DRIPSTONE_DRIP_WATER, Sound.BLOCK_AZALEA_LEAVES_FALL,
                Sound.BLOCK_BUBBLE_COLUMN_BUBBLE_POP, Sound.BLOCK_SPORE_BLOSSOM_STEP},
                new Arrival(Sound.BLOCK_POINTED_DRIPSTONE_DRIP_WATER_INTO_CAULDRON, 0.8f, 1.1f, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 0.7f, 1.3f)),
        NETHER(nether(), new Sound[]{Sound.BLOCK_LAVA_POP, Sound.BLOCK_LAVA_AMBIENT, Sound.BLOCK_FIRE_AMBIENT,
                Sound.BLOCK_SHROOMLIGHT_STEP},
                new Arrival(Sound.BLOCK_RESPAWN_ANCHOR_SET_SPAWN, 0.5f, 0.9f, Sound.BLOCK_LAVA_POP, 0.8f, 0.8f)),
        END(end(), new Sound[]{Sound.BLOCK_AMETHYST_BLOCK_CHIME, Sound.BLOCK_CHORUS_FLOWER_GROW,
                Sound.BLOCK_END_PORTAL_FRAME_FILL, Sound.BLOCK_AMETHYST_CLUSTER_STEP},
                new Arrival(Sound.BLOCK_END_PORTAL_FRAME_FILL, 0.8f, 0.9f, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 0.6f, 0.7f)),
        DEEP_DARK(deepDark(), new Sound[]{Sound.BLOCK_SCULK_SENSOR_CLICKING, Sound.BLOCK_SCULK_SPREAD,
                Sound.BLOCK_SCULK_CATALYST_BLOOM, Sound.BLOCK_SCULK_CHARGE},
                new Arrival(Sound.BLOCK_SCULK_CATALYST_BLOOM, 1f, 0.9f, Sound.BLOCK_SCULK_SHRIEKER_SHRIEK, 0.25f, 0.8f)),
        DESERT(desert(), new Sound[]{Sound.BLOCK_SAND_IDLE, Sound.BLOCK_DRY_GRASS_AMBIENT, Sound.BLOCK_DEADBUSH_IDLE,
                Sound.BLOCK_SAND_STEP},
                new Arrival(Sound.BLOCK_SAND_FALL, 0.8f, 0.9f, Sound.BLOCK_DRY_GRASS_AMBIENT, 0.9f, 1.0f)),
        ICE(ice(), new Sound[]{Sound.BLOCK_POWDER_SNOW_STEP, Sound.BLOCK_SNOW_STEP, Sound.BLOCK_AMETHYST_BLOCK_CHIME,
                Sound.BLOCK_GLASS_STEP},
                new Arrival(Sound.BLOCK_POWDER_SNOW_BREAK, 0.8f, 1.0f, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 0.6f, 1.6f)),
        CHERRY(cherry(), new Sound[]{Sound.BLOCK_AZALEA_LEAVES_FALL, Sound.BLOCK_CHERRY_LEAVES_STEP, Sound.BLOCK_PINK_PETALS_STEP,
                Sound.BLOCK_BUBBLE_COLUMN_BUBBLE_POP},
                new Arrival(Sound.BLOCK_PINK_PETALS_PLACE, 0.9f, 1.0f, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.6f, 1.4f)),
        OCEAN(ocean(), new Sound[]{Sound.BLOCK_BUBBLE_COLUMN_BUBBLE_POP, Sound.BLOCK_CONDUIT_AMBIENT_SHORT,
                Sound.BLOCK_BUBBLE_COLUMN_UPWARDS_AMBIENT, Sound.BLOCK_WET_GRASS_STEP},
                new Arrival(Sound.BLOCK_CONDUIT_ACTIVATE, 0.6f, 1.0f, Sound.BLOCK_BUBBLE_COLUMN_BUBBLE_POP, 0.8f, 1.2f));

        /** Petit son à l'arrivée dans le lobby : deux sons du décor, le second un peu après. */
        public record Arrival(Sound first, float firstVolume, float firstPitch, Sound second, float secondVolume, float secondPitch) {
        }

        /** Bloc de la grotte luxuriante → bloc de ce décor (« cave_air » : retiré). */
        private final Map<String, String> swaps;
        final Sound[] ambient;
        public final Arrival arrival;
        private final Map<BlockData, BlockData> cache = new HashMap<>();

        Theme(Map<String, String> swaps, Sound[] ambient, Arrival arrival) {
            this.swaps = swaps;
            this.ambient = ambient;
            this.arrival = arrival;
        }

        /** Le bloc habillé pour ce décor (le même si rien ne change). */
        synchronized BlockData dress(BlockData d) {
            if (swaps.isEmpty()) {
                return d;
            }
            return cache.computeIfAbsent(d, k -> {
                String key = k.getMaterial().getKey().getKey();
                if (key.equals("small_dripleaf") && k.getAsString().contains("half=upper")) {
                    return Bukkit.createBlockData("minecraft:cave_air");
                }
                String to = swaps.get(key);
                return to == null ? k : Bukkit.createBlockData("minecraft:" + to);
            });
        }
    }

    private static Map<String, String> nether() {
        Map<String, String> m = new HashMap<>();
        m.put("stone", "netherrack");
        m.put("moss_block", "crimson_nylium");
        m.put("clay", "blackstone");
        m.put("rooted_dirt", "soul_soil");
        m.put("tuff", "basalt");
        m.put("azalea_leaves", "nether_wart_block");
        m.put("flowering_azalea_leaves", "shroomlight");
        m.put("water", "lava");
        m.put("moss_carpet", "crimson_roots");
        m.put("short_grass", "nether_sprouts");
        m.put("azalea", "crimson_fungus");
        m.put("flowering_azalea", "warped_fungus");
        m.put("small_dripleaf", "crimson_roots");
        m.put("big_dripleaf", "warped_roots");
        m.put("cave_vines", "weeping_vines");
        m.put("cave_vines_plant", "weeping_vines_plant");
        m.put("spore_blossom", "shroomlight");
        m.put("hanging_roots", "weeping_vines");
        m.put("glow_lichen", "cave_air");
        return Map.copyOf(m);
    }

    /** Le Deep Dark, chez le Warden : deepslate, sculk, capteurs, hurleurs et bougies d'une cité antique. */
    private static Map<String, String> deepDark() {
        Map<String, String> m = new HashMap<>();
        m.put("stone", "deepslate");
        m.put("moss_block", "sculk");
        m.put("clay", "cobbled_deepslate");
        m.put("rooted_dirt", "deepslate_tiles");
        m.put("tuff", "sculk");
        m.put("azalea_leaves", "sculk");
        m.put("flowering_azalea_leaves", "sculk_catalyst");
        m.put("water", "sculk");
        m.put("moss_carpet", "sculk_vein[down=true]");
        m.put("short_grass", "cave_air");
        m.put("azalea", "sculk_sensor");
        m.put("flowering_azalea", "sculk_shrieker");
        m.put("small_dripleaf", "candle[candles=3,lit=true]");
        m.put("big_dripleaf", "sculk_sensor");
        m.put("cave_vines", "cave_air");
        m.put("cave_vines_plant", "cave_air");
        m.put("spore_blossom", "soul_lantern[hanging=true]");
        m.put("hanging_roots", "sculk_vein[up=true]");
        m.put("glow_lichen", "cave_air");
        return Map.copyOf(m);
    }

    /** Une grotte de grès : sable, strates de terre cuite, cactus, buissons morts, lanternes et une petite oasis. */
    private static Map<String, String> desert() {
        Map<String, String> m = new HashMap<>();
        m.put("stone", "sandstone");
        m.put("moss_block", "sand");
        m.put("clay", "smooth_sandstone");
        m.put("rooted_dirt", "orange_terracotta");
        m.put("tuff", "cut_sandstone");
        m.put("azalea_leaves", "smooth_sandstone");
        m.put("flowering_azalea_leaves", "chiseled_sandstone");
        // L'eau de la mare reste : c'est l'oasis
        m.put("moss_carpet", "cave_air");
        m.put("short_grass", "short_dry_grass");
        m.put("azalea", "dead_bush");
        m.put("flowering_azalea", "cactus");
        m.put("small_dripleaf", "tall_dry_grass");
        m.put("big_dripleaf", "cactus");
        m.put("cave_vines", "cave_air");
        m.put("cave_vines_plant", "cave_air");
        m.put("spore_blossom", "lantern[hanging=true]");
        m.put("hanging_roots", "cave_air");
        m.put("glow_lichen", "cave_air");
        return Map.copyOf(m);
    }

    /** Une grotte de glace : glace tassée et bleue, neige, lac gelé, lanternes d'âme. */
    private static Map<String, String> ice() {
        Map<String, String> m = new HashMap<>();
        m.put("stone", "packed_ice");
        m.put("moss_block", "snow_block");
        m.put("clay", "blue_ice");
        m.put("rooted_dirt", "calcite");
        m.put("tuff", "packed_ice");
        m.put("azalea_leaves", "snow_block");
        m.put("flowering_azalea_leaves", "blue_ice");
        m.put("water", "ice");
        m.put("moss_carpet", "snow[layers=1]");
        m.put("short_grass", "snow[layers=2]");
        m.put("azalea", "soul_lantern");
        m.put("flowering_azalea", "blue_ice");
        m.put("small_dripleaf", "snow[layers=3]");
        m.put("big_dripleaf", "packed_ice");
        m.put("cave_vines", "cave_air");
        m.put("cave_vines_plant", "cave_air");
        m.put("spore_blossom", "soul_lantern[hanging=true]");
        m.put("hanging_roots", "cave_air");
        m.put("glow_lichen", "cave_air");
        return Map.copyOf(m);
    }

    /** Un jardin de cerisiers : feuilles roses, pétales au sol, tulipes, une petite mare. */
    private static Map<String, String> cherry() {
        Map<String, String> m = new HashMap<>();
        m.put("moss_block", "grass_block");
        m.put("clay", "pink_terracotta");
        m.put("rooted_dirt", "dirt");
        m.put("azalea_leaves", "cherry_leaves");
        m.put("flowering_azalea_leaves", "cherry_leaves");
        m.put("moss_carpet", "pink_petals[flower_amount=4]");
        m.put("azalea", "pink_tulip");
        m.put("flowering_azalea", "allium");
        m.put("small_dripleaf", "pink_petals[flower_amount=2]");
        m.put("big_dripleaf", "cherry_sapling");
        m.put("cave_vines", "cave_air");
        m.put("cave_vines_plant", "cave_air");
        m.put("hanging_roots", "cave_air");
        m.put("glow_lichen", "cave_air");
        return Map.copyOf(m);
    }

    /** Un temple sous-marin : prismarine, lanternes aquatiques, sable, coraux et cornichons de mer (sans eau). */
    private static Map<String, String> ocean() {
        Map<String, String> m = new HashMap<>();
        m.put("stone", "prismarine_bricks");
        m.put("moss_block", "sand");
        m.put("clay", "dark_prismarine");
        m.put("rooted_dirt", "gravel");
        m.put("tuff", "prismarine");
        m.put("azalea_leaves", "prismarine");
        m.put("flowering_azalea_leaves", "sea_lantern");
        m.put("moss_carpet", "cave_air");
        m.put("short_grass", "cave_air");
        m.put("azalea", "tube_coral[waterlogged=false]");
        m.put("flowering_azalea", "brain_coral_block");
        m.put("small_dripleaf", "sea_pickle[pickles=3,waterlogged=false]");
        m.put("big_dripleaf", "fire_coral[waterlogged=false]");
        m.put("cave_vines", "cave_air");
        m.put("cave_vines_plant", "cave_air");
        m.put("spore_blossom", "sea_lantern");
        m.put("hanging_roots", "cave_air");
        m.put("glow_lichen", "cave_air");
        return Map.copyOf(m);
    }

    private static Map<String, String> end() {
        Map<String, String> m = new HashMap<>();
        m.put("stone", "end_stone");
        m.put("moss_block", "end_stone");
        m.put("clay", "purpur_block");
        m.put("rooted_dirt", "obsidian");
        m.put("tuff", "end_stone_bricks");
        m.put("azalea_leaves", "purpur_block");
        m.put("flowering_azalea_leaves", "pearlescent_froglight");
        m.put("water", "crying_obsidian");
        m.put("moss_carpet", "cave_air");
        m.put("short_grass", "cave_air");
        m.put("azalea", "chorus_flower");
        m.put("flowering_azalea", "chorus_flower");
        m.put("small_dripleaf", "end_rod");
        m.put("big_dripleaf", "chorus_flower");
        m.put("cave_vines", "end_rod[facing=down]");
        m.put("cave_vines_plant", "cave_air");
        m.put("spore_blossom", "end_rod[facing=down]");
        m.put("hanging_roots", "cave_air");
        m.put("glow_lichen", "cave_air");
        return Map.copyOf(m);
    }
}
