package fr.slipers.xsmp.duel;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.DyeColor;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Banner;
import org.bukkit.block.Block;
import org.bukkit.block.banner.Pattern;
import org.bukkit.block.banner.PatternType;
import org.bukkit.block.data.BlockData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Une arène, générée par le code : un sol de 41 × 41 blocs (ou la plateforme ronde du sumo) au thème choisi, un muret
 * tout autour, des décors, et de chaque côté trois puits d'ascenseur en bois (un au milieu pour le 1 contre 1, deux
 * pour le 2 contre 2). Les cabines (des blocs d'affichage) montent du fond des puits jusqu'au sol.
 * <p>
 * Le plan complet est gardé : remettre l'arène à neuf, c'est enlever ce que les joueurs ont ajouté (blocs, eau, lave)
 * puis reposer le plan.
 */
public final class Arena {

    public static final int R = 20;
    /** Couche du dessus du sol ; on marche sur y = SURFACE. */
    public static final int FLOOR = 63;
    public static final int SURFACE = 64;
    /** Plancher des cabines au fond des puits. */
    public static final int BOTTOM = 50;
    private static final int PAD = 15;
    private static final int SUMO_PAD = 4;
    private static final double SUMO_R = 7.5;

    final ArenaTheme theme;
    /** Modèle embarqué utilisé (null : arène générée par le code, ou plateforme de sumo). */
    private final ArenaTheme.Model map;
    /** Zone de combat, de part et d'autre du centre. */
    final int halfX;
    final int halfZ;
    /** Motifs des bannières du modèle. */
    private final Map<Pos, List<Pattern>> banners = new HashMap<>();
    final boolean sumo;
    final World world;
    final int cx;
    final int cz;
    /** Rayon et hauteur du tour de présentation (calculés une fois, voir Cinematic). */
    double[] tour;
    boolean busy;
    boolean ready;
    /** Dernière fois qu'elle a servi. */
    long used;
    /** Blocs posés et à poser pendant sa construction (0 : le plan se prépare encore). */
    int built;
    int toBuild;
    /** Blocs changés par les joueurs pendant le duel (à vider en fin de duel). */
    final Set<Pos> touched = new HashSet<>();
    private Map<Pos, BlockData> plan;

    record Pos(int x, int y, int z) {
    }

    Arena(ArenaTheme theme, boolean sumo, World world, int cx, int cz) {
        this.theme = theme;
        ArenaTheme.Model m = theme.model(sumo);
        this.map = m != null && m.sumo() == sumo ? m : null;
        this.halfX = map == null ? R : map.halfX();
        this.halfZ = map == null ? R : map.halfZ();
        this.sumo = sumo;
        this.world = world;
        this.cx = cx;
        this.cz = cz;
    }

    public ArenaTheme theme() {
        return theme;
    }

    /** Où en est sa construction, de 0 à 1. */
    double progress() {
        return ready ? 1 : toBuild == 0 ? 0 : Math.min(1, built / (double) toBuild);
    }

    public boolean sumo() {
        return sumo;
    }

    public World world() {
        return world;
    }

    // ───────────────────────────── Géométrie ─────────────────────────────

    private int padDist() {
        return map != null ? map.pad() : sumo ? SUMO_PAD : PAD;
    }

    /** Demi-côté de tout ce qui est construit (décor compris). */
    int reach() {
        return map == null ? R : map.reach();
    }

    /** Ampleur du survol de la caméra (voir {@link ArenaTheme.Model}). */
    double camera() {
        return map == null ? 1 : map.camera();
    }

    /** Couloirs (décalage en x) des joueurs d'une équipe. Au Canyon, un échafaudage occupe un des côtés de chaque départ. */
    public int[] lanes(int side, int teamSize) {
        if (teamSize < 2) {
            return new int[]{0};
        }
        return theme == ArenaTheme.CANYON ? new int[]{-4 * facing(side), 0} : new int[]{-4, 4};
    }

    /** Tous les couloirs de ce côté (un ascenseur chacun). */
    private int[] allLanes(int side) {
        return sumo ? new int[]{0} : theme == ArenaTheme.CANYON ? lanes(side, 2) : new int[]{-4, 0, 4};
    }

    public int padX(int lane) {
        return cx + lane;
    }

    public int padZ(int side) {
        return cz + (side == 0 ? -padDist() : padDist());
    }

    /** Regard vers le centre : le côté 0 regarde vers +z (sud), le côté 1 vers -z. */
    public static float yaw(int side) {
        return side == 0 ? 0f : 180f;
    }

    /** Sens vers le centre, en z. */
    public static int facing(int side) {
        return side == 0 ? 1 : -1;
    }

    public Location spawn(int side, int lane) {
        return new Location(world, padX(lane) + 0.5, SURFACE, padZ(side) + 0.5, yaw(side), 0);
    }

    public Location cabinBottom(int side, int lane) {
        return new Location(world, padX(lane) + 0.5, BOTTOM, padZ(side) + 0.5, yaw(side), 0);
    }

    public Location center() {
        return new Location(world, cx + 0.5, SURFACE, cz + 0.5);
    }

    /** Les 9 blocs de la trappe (le dessus de la cabine, une fois en haut). */
    public List<Block> pad(int side, int lane) {
        List<Block> list = new ArrayList<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                list.add(world.getBlockAt(padX(lane) + dx, FLOOR, padZ(side) + dz));
            }
        }
        return list;
    }

    public boolean inside(Location l) {
        return l.getWorld() == world && Math.abs(l.getX() - (cx + 0.5)) < halfX + 6 && Math.abs(l.getZ() - (cz + 0.5)) < halfZ + 6;
    }

    public boolean insideBlock(int x, int z) {
        return Math.abs(x - cx) <= halfX + 4 && Math.abs(z - cz) <= halfZ + 4;
    }

    /** Hors de la zone de combat (avec cette marge) ? */
    boolean beyond(Location l, double margin) {
        return Math.abs(l.getX() - (cx + 0.5)) > halfX + margin || Math.abs(l.getZ() - (cz + 0.5)) > halfZ + margin;
    }

    /** Sous cette hauteur, on est tombé (sumo : de la plateforme ; sinon : du monde). */
    public double fallY() {
        return sumo ? SURFACE - 2.2 : 30;
    }

    /** Bord du monde du duel (pour chaque joueur) : on ne sort pas du sol. Sumo : aucun (il faut pouvoir tomber). */
    public WorldBorder border() {
        if (sumo) {
            return null;
        }
        WorldBorder b = Bukkit.createWorldBorder();
        b.setCenter(cx + 0.5, cz + 0.5);
        // Les cartes ont leurs propres barrières : le mur bleu reste hors de vue
        b.setSize(map != null && map.caged() ? 2 * Math.max(halfX, halfZ) + 33 : 2 * R + 1);
        b.setWarningDistance(0);
        b.setDamageAmount(0);
        return b;
    }

    /** Motifs des bannières, une fois les blocs posés. */
    void dress() {
        banners.forEach((pos, patterns) -> {
            if (world.getBlockAt(pos.x(), pos.y(), pos.z()).getState() instanceof Banner b) {
                b.setPatterns(patterns);
                b.update(false, false);
            }
        });
    }

    // ───────────────────────────── Plan ─────────────────────────────

    synchronized Map<Pos, BlockData> plan() {
        if (plan == null) {
            plan = new Draft(this).build();
        }
        return plan;
    }

    /** Dessin de l'arène, bloc par bloc (déterministe : le même à chaque remise à neuf). */
    private static final class Draft {
        private final Arena a;
        private final Map<Pos, BlockData> out = new LinkedHashMap<>();
        private final Random random;
        /** Thème dont on prend les blocs générés. */
        private final ArenaTheme look;
        private static final Map<String, BlockData> CACHE = new HashMap<>();

        Draft(Arena a) {
            this.a = a;
            this.look = a.theme.style();
            this.random = new Random(a.theme.ordinal() * 7919L + a.cx * 31L + (a.sumo ? 17 : 0));
        }

        static BlockData data(String s) {
            synchronized (CACHE) {
                return CACHE.computeIfAbsent(s, k -> Bukkit.createBlockData(k.contains(":") ? k : "minecraft:" + k));
            }
        }

        void set(int x, int y, int z, String block) {
            out.put(new Pos(a.cx + x, y, a.cz + z), data(block));
        }

        boolean has(int x, int y, int z) {
            BlockData d = out.get(new Pos(a.cx + x, y, a.cz + z));
            return d != null && !d.getMaterial().isAir();
        }

        /** Hasard fixe par position (pour les sols). */
        static double noise(int x, int z, int salt) {
            long h = x * 73856093L ^ z * 19349663L ^ salt * 83492791L;
            h ^= h >>> 33;
            h *= 0xff51afd7ed558ccdL;
            h ^= h >>> 33;
            h *= 0xc4ceb9fe1a85ec53L;
            h ^= h >>> 33;
            return (h >>> 11) / (double) (1L << 53);
        }

        /** Tache plus large que le bloc (sols par plaques). */
        static double patch(int x, int z, int salt) {
            return noise(Math.floorDiv(x, 3), Math.floorDiv(z, 3), salt) * 0.7 + noise(x, z, salt + 1) * 0.3;
        }

        String pick(String... blocks) {
            return blocks[random.nextInt(blocks.length)];
        }

        Map<Pos, BlockData> build() {
            boolean model = a.map != null && model(a.map);
            if (model) {
                if (!a.map.caged()) {
                    modelCage();
                }
            } else if (a.sumo) {
                sumoPlatform();
            } else {
                floor();
                rim();
                props();
                clearLanes();
                cage();
            }
            for (int side = 0; side <= 1; side++) {
                for (int lane : a.allLanes(side)) {
                    shaft(lane, side == 0 ? -a.padDist() : a.padDist());
                }
            }
            if (model) {
                clearPads();
            } else if (!a.sumo) {
                decor();
            }
            return out;
        }

        // ───────── Modèle embarqué ─────────

        /** Colonnes des murs du modèle (pour poser la cage au-dessus). */
        private final List<int[]> walls = new ArrayList<>();
        private int wallTop;

        /**
         * Pose le modèle {@code arenes/<nom>.txt}. La ligne « origin » donne son bloc posé au centre du sol de l'arène ; sans
         * elle, son 2e étage est le sol (posé sur y = FLOOR) et son milieu va au centre de l'arène. Faux s'il manque ou s'il est illisible (l'arène est alors générée comme les autres).
         */
        private boolean model(ArenaTheme.Model source) {
            String res = source.file();
            try (java.io.InputStream in = source.open()) {
                if (in == null) {
                    Bukkit.getLogger().warning("[XSMP] Arène : modèle introuvable (" + res + ").");
                    return false;
                }
                List<String> lines = new java.io.BufferedReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).lines().toList();
                int i = 0;
                while (lines.get(i).startsWith("#")) {
                    i++;
                }
                String[] size = lines.get(i++).split(" ");
                int sx = Integer.parseInt(size[1]);
                int sy = Integer.parseInt(size[2]);
                int sz = Integer.parseInt(size[3]);
                int ox = sx / 2;
                int oy = 1;
                int oz = sz / 2;
                if (lines.get(i).startsWith("origin ")) {
                    String[] o = lines.get(i++).split(" ");
                    ox = Integer.parseInt(o[1]);
                    oy = Integer.parseInt(o[2]);
                    oz = Integer.parseInt(o[3]);
                }
                for (; lines.get(i).startsWith("banner "); i++) {
                    String[] b = lines.get(i).split(" ");
                    a.banners.put(new Pos(a.cx + Integer.parseInt(b[1]) - ox, FLOOR + Integer.parseInt(b[2]) - oy, a.cz + Integer.parseInt(b[3]) - oz),
                            patterns(b[4]));
                }
                int n = Integer.parseInt(lines.get(i++).split(" ")[1]);
                List<String> palette = new ArrayList<>();
                for (int k = 0; k < n; k++) {
                    palette.add(known(lines.get(i++).trim(), source.pack() != null));
                }
                i++; // « data »
                int cell = 0;
                for (; i < lines.size(); i++) {
                    for (String run : lines.get(i).trim().split(" ")) {
                        if (run.isEmpty()) {
                            continue;
                        }
                        int star = run.indexOf('*');
                        int id = Integer.parseInt(star < 0 ? run : run.substring(0, star));
                        int count = star < 0 ? 1 : Integer.parseInt(run.substring(star + 1));
                        String block = palette.get(id);
                        for (int c = 0; c < count; c++, cell++) {
                            int rx = cell % sx;
                            int rz = (cell / sx) % sz;
                            int ry = cell / (sx * sz);
                            boolean wall = rx == 0 || rx == sx - 1 || rz == 0 || rz == sz - 1;
                            if (block.equals("minecraft:air")) {
                                continue;
                            }
                            int y = FLOOR + ry - oy;
                            set(rx - ox, y, rz - oz, block);
                            if (wall && ry >= 2) {
                                wallTop = Math.max(wallTop, y);
                            }
                        }
                    }
                }
                for (int rx = 0; rx < sx; rx++) {
                    for (int rz = 0; rz < sz; rz++) {
                        if (rx == 0 || rx == sx - 1 || rz == 0 || rz == sz - 1) {
                            walls.add(new int[]{rx - ox, rz - oz});
                        }
                    }
                }
                return cell == sx * sy * sz;
            } catch (Exception e) {
                Bukkit.getLogger().warning("[XSMP] Arène : modèle " + res + " illisible (" + e.getMessage() + ").");
                out.clear();
                walls.clear();
                a.banners.clear();
                return false;
            }
        }

        /** Un bloc d'une map ajoutée que cette version du jeu ne connaît pas (ou plus) : de l'air, plutôt que pas de map du tout. */
        private static String known(String block, boolean added) {
            if (added) {
                try {
                    data(block);
                } catch (IllegalArgumentException e) {
                    Bukkit.getLogger().warning("[XSMP] Arène : bloc inconnu « " + block + " », laissé vide.");
                    return "minecraft:air";
                }
            }
            return block;
        }

        /** « motif:couleur,motif:couleur ». */
        private static List<Pattern> patterns(String s) {
            List<Pattern> list = new ArrayList<>();
            for (String one : s.split(",")) {
                String[] kv = one.split(":");
                PatternType type = RegistryAccess.registryAccess().getRegistry(RegistryKey.BANNER_PATTERN).get(NamespacedKey.minecraft(kv[0]));
                if (type != null) {
                    list.add(new Pattern(DyeColor.valueOf(kv[1].toUpperCase(java.util.Locale.ROOT)), type));
                }
            }
            return list;
        }

        /** Mur invisible au-dessus des murs du modèle : on ne passe pas par-dessus, même d'un bond ou d'une charge de vent. */
        private void modelCage() {
            for (int[] w : walls) {
                for (int y = Math.max(wallTop + 1, SURFACE + 1); y <= SURFACE + 24; y++) {
                    if (!has(w[0], y, w[1])) {
                        set(w[0], y, w[1], "barrier");
                    }
                }
            }
        }

        /** Rien au-dessus des trappes (cactus, toiles, buissons du modèle) : on n'arrive jamais dans un bloc. */
        private void clearPads() {
            for (int side = 0; side <= 1; side++) {
                int pz = side == 0 ? -a.padDist() : a.padDist();
                for (int lane : a.allLanes(side)) {
                    for (int dx = -2; dx <= 2; dx++) {
                        for (int dz = -2; dz <= 2; dz++) {
                            for (int y = SURFACE; y <= SURFACE + 3; y++) {
                                if (has(lane + dx, y, pz + dz)) {
                                    set(lane + dx, y, pz + dz, "air");
                                }
                            }
                        }
                    }
                }
            }
        }

        // ───────── Sol ─────────

        private void floor() {
            for (int x = -R; x <= R; x++) {
                for (int z = -R; z <= R; z++) {
                    set(x, FLOOR, z, top(x, z));
                    set(x, FLOOR - 1, z, sub(x, z));
                    set(x, FLOOR - 2, z, base());
                }
            }
        }

        private String top(int x, int z) {
            double p = patch(a.cx + x, a.cz + z, a.theme.ordinal());
            double n = noise(a.cx + x, a.cz + z, 99);
            return switch (look.toString()) {
                default -> p < 0.08 ? "coarse_dirt" : p < 0.16 ? "moss_block" : n < 0.03 ? "rooted_dirt" : "grass_block";
                case "DESERT", "OASIS", "COLOSSEUM" -> p < 0.12 ? "sandstone" : p < 0.22 ? "smooth_sandstone" : n < 0.04 ? "cut_sandstone" : "sand";
                case "MESA", "CANYON" -> p < 0.2 ? "terracotta" : p < 0.35 ? "orange_terracotta" : p < 0.45 ? "coarse_dirt" : "red_sand";
                case "OCEAN" -> (Math.floorMod(x, 6) == 3 && Math.floorMod(z, 6) == 3) ? "sea_lantern"
                        : p < 0.2 ? "dark_prismarine" : p < 0.6 ? "prismarine_bricks" : "prismarine";
                case "ICE" -> p < 0.12 ? "blue_ice" : p < 0.45 ? "packed_ice" : n < 0.05 ? "ice" : "snow_block";
                case "MUSHROOM" -> p < 0.12 ? "podzol" : n < 0.03 ? "moss_block" : "mycelium";
                case "NETHER" -> n < 0.02 ? "glowstone" : p < 0.18 ? "blackstone" : p < 0.4 ? "crimson_nylium" : p < 0.5 ? "soul_soil" : n < 0.06 ? "nether_wart_block" : "netherrack";
                case "END" -> (Math.abs(x) <= 1 || Math.abs(z) <= 1) ? "purpur_block" : p < 0.35 ? "end_stone_bricks" : "end_stone";
            };
        }

        private String sub(int x, int z) {
            return switch (look.toString()) {
                default -> "dirt";
                case "DESERT", "OASIS", "COLOSSEUM" -> "sandstone";
                case "MESA", "CANYON" -> "terracotta";
                case "OCEAN" -> "prismarine";
                case "ICE" -> "packed_ice";
                case "NETHER" -> "netherrack";
                case "END" -> "end_stone";
            };
        }

        private String base() {
            return switch (look.toString()) {
                default -> "stone";
                case "DESERT", "OASIS", "COLOSSEUM" -> "sandstone";
                case "MESA", "CANYON" -> "red_sandstone";
                case "OCEAN" -> "dark_prismarine";
                case "ICE" -> "packed_ice";
                case "NETHER" -> "blackstone";
                case "END" -> "end_stone";
            };
        }

        /** Muret autour (hors du bord du monde du duel), poteaux aux coins et tous les 8 blocs. */
        private void rim() {
            int r = R + 1;
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) {
                    if (Math.abs(x) != r && Math.abs(z) != r) {
                        continue;
                    }
                    boolean post = Math.floorMod(x, 8) == 5 && Math.abs(z) == r || Math.floorMod(z, 8) == 5 && Math.abs(x) == r
                            || Math.abs(x) == r && Math.abs(z) == r;
                    for (int y = FLOOR - 2; y <= SURFACE; y++) {
                        set(x, y, z, rimBlock(y, x, z));
                    }
                    if (post) {
                        set(x, SURFACE + 1, z, rimPost());
                        set(x, SURFACE + 2, z, rimCap());
                    }
                }
            }
        }

        private String rimBlock(int y, int x, int z) {
            double n = noise(a.cx + x, a.cz + z + y * 7, 5);
            return switch (look.toString()) {
                default -> n < 0.35 ? "mossy_stone_bricks" : n < 0.45 ? "cracked_stone_bricks" : "stone_bricks";
                case "DESERT", "OASIS", "COLOSSEUM" -> y == SURFACE ? "cut_sandstone" : "sandstone";
                case "MESA", "CANYON" -> y == SURFACE ? "cut_red_sandstone" : (y % 2 == 0 ? "orange_terracotta" : "red_terracotta");
                case "OCEAN" -> y == SURFACE ? "dark_prismarine" : "prismarine_bricks";
                case "ICE" -> n < 0.5 ? "packed_ice" : "snow_block";
                case "MUSHROOM" -> y == SURFACE ? "mushroom_stem" : "stone_bricks";
                case "NETHER" -> n < 0.08 ? "gilded_blackstone" : n < 0.4 ? "cracked_polished_blackstone_bricks" : "polished_blackstone_bricks";
                case "END" -> y == SURFACE ? "purpur_block" : "end_stone_bricks";
            };
        }

        private String rimPost() {
            return switch (look.toString()) {
                default -> "oak_log";
                case "DESERT", "OASIS", "COLOSSEUM" -> "chiseled_sandstone";
                case "MESA", "CANYON" -> "chiseled_red_sandstone";
                case "OCEAN" -> "prismarine_bricks";
                case "ICE" -> "blue_ice";
                case "MUSHROOM" -> "mushroom_stem";
                case "NETHER" -> "crimson_stem";
                case "END" -> "purpur_pillar";
            };
        }

        private String rimCap() {
            return switch (look.toString()) {
                default -> "lantern";
                case "DESERT", "MESA", "OASIS", "COLOSSEUM", "CANYON" -> "torch";
                case "OCEAN" -> "sea_lantern";
                case "ICE" -> "snow[layers=2]";
                case "MUSHROOM" -> "red_mushroom_block";
                case "NETHER" -> "shroomlight";
                case "END" -> "end_rod[facing=up]";
            };
        }

        // ───────── Décors ─────────

        /** Zones gardées libres : autour des trappes, les couloirs jusqu'au centre, et le centre. */
        private static boolean clear(int x, int z) {
            return Math.abs(x) <= 7 && Math.abs(z) >= 9 || Math.abs(x) <= 3 && Math.abs(z) <= 3;
        }

        /**
         * Un décor posé à côté d'un couloir peut déborder dedans (ruine, tas de sable, arbre) : on y retire tout ce qui
         * dépasse du sol, et les trous d'eau. On n'apparaît jamais dans un bloc, ni devant un mur.
         */
        private void clearLanes() {
            for (Pos pos : List.copyOf(out.keySet())) {
                int x = pos.x() - a.cx;
                int z = pos.z() - a.cz;
                if (Math.abs(x) > R || Math.abs(z) > R || !clear(x, z)) {
                    continue;
                }
                if (pos.y() >= SURFACE && pos.y() <= SURFACE + 12) {
                    out.put(pos, data("air"));
                } else if (pos.y() == FLOOR && !out.get(pos).getMaterial().isSolid()) {
                    out.put(pos, data(top(x, z)));
                }
            }
        }

        /** Mur invisible (barrières) au-dessus du muret : on ne sort pas de l'arène, même d'un bond ou d'une charge de vent. */
        private void cage() {
            int r = R + 1;
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) {
                    if (Math.abs(x) != r && Math.abs(z) != r) {
                        continue;
                    }
                    for (int y = SURFACE + 1; y <= SURFACE + 24; y++) {
                        if (!has(x, y, z)) {
                            set(x, y, z, "barrier");
                        }
                    }
                }
            }
        }

        private void props() {
            for (int ax = -16; ax <= 16; ax += 8) {
                for (int az = -16; az <= 16; az += 8) {
                    int x = ax + random.nextInt(3) - 1;
                    int z = az + random.nextInt(3) - 1;
                    if (clear(x, z) || random.nextDouble() > 0.62) {
                        continue;
                    }
                    prop(x, z);
                }
            }
        }

        private void prop(int x, int z) {
            int kind = random.nextInt(3);
            int y = SURFACE;
            switch (look.toString()) {
                case "PLAINS", "DOJO" -> {
                    if (kind == 0) {
                        tree(x, z, random.nextBoolean() ? "oak" : "birch");
                    } else if (kind == 1) {
                        blob(x, y, z, 1.7, "mossy_cobblestone", "cobblestone", "stone", "andesite");
                    } else {
                        blob(x, y, z, 1.4, "azalea_leaves[persistent=true]", "flowering_azalea_leaves[persistent=true]");
                    }
                }
                case "DESERT", "OASIS", "COLOSSEUM" -> {
                    if (kind == 0) {
                        pillar(x, z, 4 + random.nextInt(3), "sandstone", "chiseled_sandstone", "cut_sandstone");
                    } else if (kind == 1) {
                        ruin(x, z);
                    } else {
                        blob(x, y - 1, z, 2.3, "sand");
                    }
                }
                case "MESA", "CANYON" -> {
                    if (kind == 2) {
                        blob(x, y, z, 1.6, "terracotta", "red_terracotta", "brown_terracotta");
                    } else {
                        hoodoo(x, z, 4 + random.nextInt(4));
                    }
                }
                case "OCEAN" -> {
                    if (kind == 0) {
                        pillar(x, z, 3 + random.nextInt(3), "prismarine_bricks", "dark_prismarine", "sea_lantern");
                    } else if (kind == 1) {
                        basin(x, z);
                    } else {
                        coral(x, z);
                    }
                }
                case "ICE" -> {
                    if (kind == 2) {
                        blob(x, y, z, 1.6, "snow_block");
                    } else {
                        spike(x, z, 5 + random.nextInt(4));
                    }
                }
                case "MUSHROOM" -> {
                    if (kind == 0) {
                        redMushroom(x, z);
                    } else if (kind == 1) {
                        brownMushroom(x, z);
                    } else {
                        blob(x, y, z, 1.3, "brown_mushroom_block", "mushroom_stem");
                    }
                }
                case "NETHER" -> {
                    if (kind == 0) {
                        pillar(x, z, 4 + random.nextInt(4), "basalt[axis=y]", "polished_basalt[axis=y]", "basalt[axis=y]");
                    } else if (kind == 1) {
                        fungus(x, z);
                    } else {
                        blob(x, y, z, 1.5, "blackstone", "blackstone", "glowstone");
                    }
                }
                case "END" -> {
                    if (kind == 0) {
                        obsidianPillar(x, z);
                    } else if (kind == 1) {
                        pillar(x, z, 3 + random.nextInt(3), "purpur_pillar[axis=y]", "purpur_block", "purpur_pillar[axis=y]");
                        set(x, SURFACE + 6, z, "end_rod[facing=up]");
                    } else {
                        chorus(x, z);
                    }
                }
            }
        }

        private void blob(int cx, int cy, int cz, double r, String... blocks) {
            int ri = (int) Math.ceil(r);
            for (int x = -ri; x <= ri; x++) {
                for (int y = 0; y <= ri; y++) {
                    for (int z = -ri; z <= ri; z++) {
                        double d = x * x + (y * 1.4) * (y * 1.4) + z * z;
                        if (d <= r * r + random.nextDouble() * 0.8) {
                            set(cx + x, cy + y, cz + z, pick(blocks));
                        }
                    }
                }
            }
        }

        private void pillar(int x, int z, int h, String body, String ends, String top) {
            for (int y = 0; y < h; y++) {
                set(x, SURFACE + y, z, y == 0 ? ends : body);
            }
            set(x, SURFACE + h, z, top);
        }

        private void tree(int x, int z, String wood) {
            int h = 4 + random.nextInt(2);
            for (int dy = h - 2; dy <= h + 1; dy++) {
                int r = dy <= h - 1 ? 2 : 1;
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.abs(dx) == r && Math.abs(dz) == r && (dy > h || random.nextBoolean())) {
                            continue;
                        }
                        set(x + dx, SURFACE + dy, z + dz, wood + "_leaves[persistent=true]");
                    }
                }
            }
            for (int y = 0; y < h; y++) {
                set(x, SURFACE + y, z, wood + "_log[axis=y]");
            }
        }

        private void ruin(int x, int z) {
            boolean alongX = random.nextBoolean();
            int len = 3 + random.nextInt(3);
            for (int i = 0; i < len; i++) {
                int h = 1 + random.nextInt(3);
                for (int y = 0; y < h; y++) {
                    set(alongX ? x + i - len / 2 : x, SURFACE + y, alongX ? z : z + i - len / 2, pick("sandstone", "cut_sandstone", "smooth_sandstone"));
                }
            }
        }

        private void hoodoo(int x, int z, int h) {
            String[] colors = {"terracotta", "orange_terracotta", "yellow_terracotta", "white_terracotta", "red_terracotta", "light_gray_terracotta", "brown_terracotta"};
            int shift = random.nextInt(colors.length);
            for (int y = 0; y < h; y++) {
                int r = y < 2 ? 1 : 0;
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (r == 1 && Math.abs(dx) + Math.abs(dz) == 2 && random.nextBoolean()) {
                            continue;
                        }
                        set(x + dx, SURFACE + y, z + dz, colors[(y + shift) % colors.length]);
                    }
                }
            }
            set(x, SURFACE + h, z, "red_sandstone_slab[type=bottom]");
        }

        private void basin(int x, int z) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    set(x + dx, FLOOR, z + dz, dx == 0 && dz == 0 ? "sea_pickle[pickles=4,waterlogged=true]" : random.nextDouble() < 0.4 ? "seagrass" : "water");
                }
            }
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (Math.abs(dx) == 2 || Math.abs(dz) == 2) {
                        set(x + dx, FLOOR, z + dz, "dark_prismarine");
                    }
                }
            }
        }

        private void coral(int x, int z) {
            String[] kinds = {"tube", "brain", "bubble", "fire", "horn"};
            for (int i = 0; i < 4; i++) {
                int dx = random.nextInt(3) - 1;
                int dz = random.nextInt(3) - 1;
                int h = 1 + random.nextInt(2);
                String k = kinds[random.nextInt(kinds.length)];
                for (int y = 0; y < h; y++) {
                    set(x + dx, SURFACE + y, z + dz, k + "_coral_block");
                }
                set(x + dx, SURFACE + h, z + dz, k + "_coral_fan[waterlogged=false]");
            }
        }

        private void spike(int x, int z, int h) {
            for (int y = 0; y < h; y++) {
                int r = y < 2 ? 1 : 0;
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (r == 1 && Math.abs(dx) + Math.abs(dz) == 2) {
                            continue;
                        }
                        set(x + dx, SURFACE + y, z + dz, "packed_ice");
                    }
                }
            }
            set(x, SURFACE + h, z, "blue_ice");
        }

        private void redMushroom(int x, int z) {
            int h = 4;
            for (int y = 0; y < h; y++) {
                set(x, SURFACE + y, z, "mushroom_stem");
            }
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    boolean edge = Math.abs(dx) == 2 || Math.abs(dz) == 2;
                    if (Math.abs(dx) == 2 && Math.abs(dz) == 2) {
                        continue;
                    }
                    if (edge) {
                        set(x + dx, SURFACE + h - 1, z + dz, "red_mushroom_block");
                        set(x + dx, SURFACE + h - 2, z + dz, "red_mushroom_block");
                    } else {
                        set(x + dx, SURFACE + h, z + dz, "red_mushroom_block");
                    }
                }
            }
        }

        private void brownMushroom(int x, int z) {
            int h = 4;
            for (int y = 0; y < h; y++) {
                set(x, SURFACE + y, z, "mushroom_stem");
            }
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (Math.abs(dx) == 2 && Math.abs(dz) == 2) {
                        continue;
                    }
                    set(x + dx, SURFACE + h, z + dz, "brown_mushroom_block");
                }
            }
        }

        private void fungus(int x, int z) {
            int h = 4;
            for (int y = 0; y < h; y++) {
                set(x, SURFACE + y, z, "crimson_stem[axis=y]");
            }
            for (int dy = h - 1; dy <= h; dy++) {
                int r = dy == h ? 1 : 2;
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (dx == 0 && dz == 0 && dy < h) {
                            continue;
                        }
                        if (Math.abs(dx) == r && Math.abs(dz) == r && r == 2) {
                            continue;
                        }
                        set(x + dx, SURFACE + dy, z + dz, random.nextDouble() < 0.15 ? "shroomlight" : "nether_wart_block");
                    }
                }
            }
        }

        private void obsidianPillar(int x, int z) {
            int h = 4 + random.nextInt(3);
            for (int y = 0; y < h; y++) {
                set(x, SURFACE + y, z, random.nextDouble() < 0.25 ? "crying_obsidian" : "obsidian");
            }
            set(x, SURFACE + h, z, "end_rod[facing=up]");
        }

        private void chorus(int x, int z) {
            int h = 3 + random.nextInt(2);
            for (int y = 0; y < h; y++) {
                set(x, SURFACE + y, z, "chorus_plant[up=true,down=true]");
            }
            set(x, SURFACE + h, z, "chorus_flower[age=5]");
        }

        /** Petites plantes posées sur le sol, hors des couloirs et des décors. */
        private void decor() {
            for (int x = -R; x <= R; x++) {
                for (int z = -R; z <= R; z++) {
                    if (clear(x, z) || has(x, SURFACE, z)) {
                        continue;
                    }
                    double n = noise(a.cx + x, a.cz + z, 1234);
                    String d = switch (look.toString()) {
                        case "PLAINS", "DOJO" -> n < 0.12 ? "short_grass" : n < 0.135 ? "poppy" : n < 0.15 ? "dandelion" : n < 0.16 ? "cornflower" : n < 0.17 ? "oxeye_daisy" : null;
                        case "DESERT", "MESA", "OASIS", "COLOSSEUM", "CANYON" -> n < 0.035 ? "dead_bush" : null;
                        case "ICE" -> n < 0.15 ? "snow[layers=1]" : null;
                        case "MUSHROOM" -> n < 0.04 ? "red_mushroom" : n < 0.08 ? "brown_mushroom" : null;
                        case "NETHER" -> n < 0.05 ? "crimson_roots" : n < 0.07 ? "crimson_fungus" : n < 0.1 ? "nether_sprouts" : null;
                        default -> null;
                    };
                    BlockData below = out.get(new Pos(a.cx + x, FLOOR, a.cz + z));
                    if (d != null && below != null && below.getMaterial().isSolid() && below.getMaterial().isOccluding()) {
                        set(x, SURFACE, z, d);
                    }
                }
            }
        }

        // ───────── Sumo ─────────

        private void sumoPlatform() {
            int r = (int) Math.ceil(SUMO_R);
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) {
                    double d = Math.sqrt(x * x + z * z);
                    if (d > SUMO_R) {
                        continue;
                    }
                    set(x, FLOOR, z, d > SUMO_R - 1 ? rimBlock(SURFACE, x, z) : top(x, z));
                    set(x, FLOOR - 1, z, sub(x, z));
                    if (d <= 5) {
                        set(x, FLOOR - 2, z, base());
                    }
                    if (d <= 3) {
                        set(x, FLOOR - 3, z, base());
                    }
                }
            }
            // Îlots flottants autour, avec leur décor
            for (int i = 0; i < 6; i++) {
                double angle = Math.toRadians(30 + i * 60);
                int x = (int) Math.round(Math.cos(angle) * 14);
                int z = (int) Math.round(Math.sin(angle) * 14);
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        int d2 = dx * dx + dz * dz;
                        if (d2 <= 5) {
                            set(x + dx, FLOOR, z + dz, top(x + dx, z + dz));
                            set(x + dx, FLOOR - 1, z + dz, sub(x, z));
                        }
                        if (d2 <= 2) {
                            set(x + dx, FLOOR - 2, z + dz, base());
                        }
                    }
                }
                prop(x, z);
            }
        }

        // ───────── Puits d'ascenseur ─────────

        /** Puits de 3 × 3 sous la trappe (en bois), du plancher du fond jusqu'au sol de l'arène. */
        private void shaft(int px, int pz) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    boolean inner = Math.abs(dx) <= 1 && Math.abs(dz) <= 1;
                    boolean corner = Math.abs(dx) == 2 && Math.abs(dz) == 2;
                    int x = px + dx;
                    int z = pz + dz;
                    set(x, BOTTOM - 2, z, "spruce_planks");
                    set(x, BOTTOM - 1, z, inner ? "spruce_planks" : "stripped_spruce_log[axis=y]");
                    for (int y = BOTTOM; y < FLOOR; y++) {
                        if (inner) {
                            boolean light = dx == 0 && dz == 0 && (y - BOTTOM) % 4 == 2;
                            set(x, y, z, light ? "light[level=13]" : "air");
                        } else if (corner) {
                            set(x, y, z, "stripped_spruce_log[axis=y]");
                        } else {
                            set(x, y, z, (y - BOTTOM) % 4 == 3 ? "dark_oak_planks" : "spruce_planks");
                        }
                    }
                    // Trappe en chêne, cadre en bois écorcé : les « portes » de l'ascenseur, posées sur le sol
                    set(x, FLOOR, z, inner ? "oak_planks" : "stripped_spruce_wood");
                    if (inner && has(x, SURFACE, z)) {
                        set(x, SURFACE, z, "air");
                    }
                }
            }
        }
    }
}
