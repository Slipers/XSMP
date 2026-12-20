package fr.slipers.xsmp.gui;

import io.papermc.paper.math.Position;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Décor du menu plein écran : une grotte luxuriante faite de <b>faux blocs</b>, envoyés au seul joueur du menu (le
 * monde et les autres joueurs ne changent pas), avec un tunnel moussu par lequel la caméra y glisse. Elle est creusée
 * sous lui, un peu devant, et la caméra part de ses yeux ; trop près du fond du monde (ou au-dessus du vide), elle se
 * fait autour de lui et la caméra glisse depuis le haut du tunnel, après un fondu au noir qui cache sa construction.
 * Les vrais blocs lui sont renvoyés à la fermeture.
 */
final class LushCave {

    private static final String[] DIRECTIONS = {"north", "south", "east", "west"};
    private static final int[][] SIDES = {{0, -1}, {0, 1}, {1, 0}, {-1, 0}};

    /** Descente minimale, de ses yeux à ceux du menu. */
    private static final int DROP = 13;
    /** Descente maximale (plus bas : grotte autour de lui). */
    private static final int MAX_DROP = 30;
    /** Distance parcourue vers l'avant pendant la glissade. */
    private static final int AHEAD = 10;
    /** Sous les yeux du menu : de quoi loger le plus grand menu. */
    private static final double FLOOR_DEPTH = 3.2;
    private static final double RX = 9.5;
    private static final double CY = 0.0;
    private static final double RY = 5.5;
    private static final double CZ = 4.5;
    private static final double RZ = 8.5;
    /** Rayon du tunnel, puis de ses parois. */
    private static final double TUNNEL = 1.3;
    private static final double LINING = 2.4;

    private static BlockData data(String s) {
        return Bukkit.createBlockData("minecraft:" + s);
    }

    private final World world;
    private final Location eye;
    private final Location start;
    private final boolean fromEyes;
    private final Map<Position, BlockData> fake;
    private final MenuScene.Theme theme;
    private final int minX;
    private final int maxX;
    private final int minZ;
    private final int maxZ;
    private boolean shown;

    private LushCave(World world, Location eye, Location start, boolean fromEyes, Map<Position, BlockData> fake, MenuScene.Theme theme) {
        this.theme = theme;
        this.world = world;
        this.eye = eye;
        this.start = start;
        this.fromEyes = fromEyes;
        this.fake = fake;
        int x0 = Integer.MAX_VALUE;
        int x1 = Integer.MIN_VALUE;
        int z0 = Integer.MAX_VALUE;
        int z1 = Integer.MIN_VALUE;
        for (Position p : fake.keySet()) {
            x0 = Math.min(x0, p.blockX());
            x1 = Math.max(x1, p.blockX());
            z0 = Math.min(z0, p.blockZ());
            z1 = Math.max(z1, p.blockZ());
        }
        this.minX = x0;
        this.maxX = x1;
        this.minZ = z0;
        this.maxZ = z1;
    }

    /** Les yeux du menu dans la grotte (regard horizontal, vers le menu). */
    Location eye() {
        return eye.clone();
    }

    /** Départ de la glissade : ses yeux, ou le haut du tunnel (grotte autour de lui). */
    Location start() {
        return start.clone();
    }

    /** Vrai si la glissade part de ses yeux (sinon : fondu au noir, puis départ du haut du tunnel). */
    boolean fromEyes() {
        return fromEyes;
    }


    /** Envoie la grotte et le tunnel au joueur. */
    void show(Player p) {
        if (p.getWorld().equals(world)) {
            shown = true;
            p.sendMultiBlockChange(fake);
        }
    }

    /** La grotte est montrée, et elle passe par ce tronçon ? */
    boolean covers(int cx, int cz) {
        return shown && cx >= minX >> 4 && cx <= maxX >> 4 && cz >= minZ >> 4 && cz <= maxZ >> 4;
    }

    /** Lui renvoie les vrais blocs (et le contenu des panneaux, coffres... de la zone). */
    void hide(Player p) {
        if (!p.isOnline() || !p.getWorld().equals(world)) {
            return;
        }
        Map<Position, BlockData> real = new HashMap<>(fake.size() * 2);
        for (Position pos : fake.keySet()) {
            real.put(pos, world.getBlockData(pos.blockX(), pos.blockY(), pos.blockZ()));
        }
        p.sendMultiBlockChange(real);
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                if (!world.isChunkLoaded(cx, cz)) {
                    continue;
                }
                Chunk chunk = world.getChunkAt(cx, cz);
                for (BlockState state : chunk.getTileEntities()) {
                    if (state instanceof TileState tile && fake.containsKey(Position.block(state.getX(), state.getY(), state.getZ()))) {
                        p.sendBlockUpdate(state.getLocation(), tile);
                    }
                }
            }
        }
    }

    /** Un petit bruit de la grotte : goutte, feuilles, bulles de la mare. */
    void ambient(Player p) {
        Random r = new Random();
        double side = r.nextBoolean() ? 1 : -1;
        Location at = eye.clone().add(side * (3 + r.nextDouble() * 4), 2 + r.nextDouble() * 2, 0).add(eye.getDirection().multiply(3 + r.nextDouble() * 5));
        Sound sound = theme.ambient[r.nextInt(theme.ambient.length)];
        p.playSound(at, sound, 0.35f + r.nextFloat() * 0.2f, 0.8f + r.nextFloat() * 0.4f);
    }

    // ───────────────────────────── La glissade ─────────────────────────────

    /** Part de la descente faite au temps t (0 → 1) : surtout au début, vitesse nulle aux deux bouts. */
    static double down(double t) {
        double u = Math.max(0, Math.min(1, t));
        return u * u * (6 - 8 * u + 3 * u * u);
    }

    /** Part de l'avancée faite au temps t : surtout à la fin (on s'enfonce, puis on glisse vers le menu). */
    static double ahead(double t) {
        return 1 - down(1 - t);
    }

    /** Point de la glissade au temps t, de {@code from} à {@code to}. */
    static Vector slide(Vector from, Vector to, double t) {
        double v = down(t);
        double h = ahead(t);
        return new Vector(from.getX() + (to.getX() - from.getX()) * h, from.getY() + (to.getY() - from.getY()) * v,
                from.getZ() + (to.getZ() - from.getZ()) * h);
    }

    // ───────────────────────────── Construction ─────────────────────────────

    private static long key(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    private static int kx(long k) {
        return (int) (k >> 38);
    }

    private static int ky(long k) {
        return (int) (k << 52 >> 52);
    }

    private static int kz(long k) {
        return (int) (k << 26 >> 38);
    }

    private static double sq(double v) {
        return v * v;
    }

    /** Prépare la grotte pour un joueur dont les yeux sont en {@code surfaceEye}, tourné vers {@code yaw}. */
    static LushCave plan(Location surfaceEye, float yaw) {
        return plan(surfaceEye, yaw, MenuScene.Theme.LUSH);
    }

    /** La grotte, habillée selon le décor (voir {@link MenuScene}). */
    static LushCave plan(Location surfaceEye, float yaw, MenuScene.Theme theme) {
        World w = surfaceEye.getWorld();
        double rad = Math.toRadians(yaw);
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        double rxv = -Math.cos(rad);
        double rzv = -Math.sin(rad);
        int reach = (int) Math.ceil(Math.max(RX, RZ + CZ) * 1.12) + 3;

        // Sous lui, un peu devant, et toujours sous le sol tout autour (flanc de colline, falaise)
        double ax = surfaceEye.getX() + fx * AHEAD;
        double az = surfaceEye.getZ() + fz * AHEAD;
        double caveY = surfaceEye.getY() - DROP;
        int abx = (int) Math.floor(ax);
        int abz = (int) Math.floor(az);
        for (int dx = -reach; dx <= reach; dx += 3) {
            for (int dz = -reach; dz <= reach; dz += 3) {
                int x = abx + dx;
                int z = abz + dz;
                if (dx * dx + dz * dz <= reach * reach && w.isChunkLoaded(x >> 4, z >> 4)) {
                    caveY = Math.min(caveY, w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES) - 9.5);
                }
            }
        }
        boolean fromEyes = caveY - FLOOR_DEPTH - 4 >= w.getMinHeight() && surfaceEye.getY() - caveY <= MAX_DROP;
        Location eye;
        Location start;
        if (fromEyes) {
            eye = new Location(w, ax, caveY, az, yaw, 0);
            start = surfaceEye.clone();
        } else {
            // Autour de lui ; la caméra réapparaît en haut d'un tunnel, derrière, et y glisse
            eye = surfaceEye.clone();
            eye.setYaw(yaw);
            eye.setPitch(0);
            double up = Math.max(2, Math.min(5, w.getMaxHeight() - 4 - eye.getY()));
            start = new Location(w, eye.getX() - fx * 4.5, eye.getY() + up, eye.getZ() - fz * 4.5, yaw, 25);
        }
        double ex = eye.getX();
        double ey = eye.getY();
        double ez = eye.getZ();
        int floorTop = Math.max((int) Math.floor(ey - FLOOR_DEPTH), w.getMinHeight() + 2);
        int bx = eye.getBlockX();
        int bz = eye.getBlockZ();
        int yMin = Math.max(w.getMinHeight(), floorTop - 3);
        int yMax = Math.min(w.getMaxHeight() - 1, (int) Math.ceil(ey + CY + RY * 1.12) + 3);
        Random rnd = new Random(bx * 341873128712L + bz * 132897987541L);
        double s1 = rnd.nextDouble() * 6.28;
        double s2 = rnd.nextDouble() * 6.28;
        double s3 = rnd.nextDouble() * 6.28;

        // Intérieur : un ellipsoïde bosselé, coupé par le sol
        Set<Long> inside = new HashSet<>();
        for (int x = bx - reach; x <= bx + reach; x++) {
            for (int z = bz - reach; z <= bz + reach; z++) {
                double dx = x + 0.5 - ex;
                double dz = z + 0.5 - ez;
                double lx = dx * rxv + dz * rzv;
                double lz = dx * fx + dz * fz;
                int bump = Math.abs(lx) > 5.5 && Math.sin(x * 0.7 + s1) + Math.sin(z * 0.6 + s2) > 1.1 ? 1 : 0;
                for (int y = Math.max(yMin, floorTop + bump); y <= yMax; y++) {
                    double dy = y + 0.5 - ey;
                    double noise = 0.10 * Math.sin(x * 0.55 + z * 0.31 + s1) + 0.08 * Math.sin(y * 0.9 + x * 0.27 + s2)
                            + 0.07 * Math.sin(z * 0.63 - y * 0.45 + s3);
                    if (sq(lx / RX) + sq((dy - CY) / RY) + sq((lz - CZ) / RZ) + noise < 1) {
                        inside.add(key(x, y, z));
                    }
                }
            }
        }

        // Le tunnel de la glissade, ses parois moussues et ses lumières ; partant de ses yeux, rien ne change
        // au-dessus du sol où il se tient
        int feetY = (int) Math.floor(surfaceEye.getY() - 1.62);
        Vector from = start.toVector();
        Vector to = eye.toVector();
        Set<Long> tunnel = new HashSet<>();
        Set<Long> lining = new HashSet<>();
        Set<Long> lamps = new HashSet<>();
        int steps = (int) Math.ceil((from.distance(to) + 4) * 4);
        for (int i = 0; i <= steps; i++) {
            Vector p = slide(from, to, i / (double) steps);
            int px = (int) Math.floor(p.getX());
            int py = (int) Math.floor(p.getY());
            int pz = (int) Math.floor(p.getZ());
            for (int x = px - 3; x <= px + 3; x++) {
                for (int y = py - 3; y <= py + 3; y++) {
                    if (y < w.getMinHeight() || y >= w.getMaxHeight()) {
                        continue;
                    }
                    for (int z = pz - 3; z <= pz + 3; z++) {
                        double d = sq(x + 0.5 - p.getX()) + sq(y + 0.5 - p.getY()) + sq(z + 0.5 - p.getZ());
                        if (d < TUNNEL * TUNNEL && (!fromEyes || y < feetY)) {
                            tunnel.add(key(x, y, z));
                        } else if (d < LINING * LINING && (!fromEyes || y < feetY - 1)) {
                            lining.add(key(x, y, z));
                        }
                    }
                }
            }
            if (i % 10 == 5 && (!fromEyes || py < feetY - 1)) {
                lamps.add(key(px, py, pz));
            }
        }
        lining.removeAll(tunnel);
        lining.removeAll(inside);
        lamps.retainAll(tunnel);
        lamps.removeAll(inside);

        // Parois de la grotte sur 2 blocs d'épaisseur : rien de l'extérieur ne se voit
        Set<Long> shell = new HashSet<>();
        for (int pass = 0; pass < 2; pass++) {
            Set<Long> around = pass == 0 ? inside : new HashSet<>(shell);
            for (long c : around) {
                int x = kx(c);
                int y = ky(c);
                int z = kz(c);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            int ny = y + dy;
                            if (ny < w.getMinHeight() || ny >= w.getMaxHeight()) {
                                continue;
                            }
                            long n = key(x + dx, ny, z + dz);
                            if (!inside.contains(n)) {
                                shell.add(n);
                            }
                        }
                    }
                }
            }
        }
        shell.removeAll(tunnel);
        lining.removeAll(shell);

        Map<Long, BlockData> blocks = new LinkedHashMap<>();
        BlockData stone = data("stone");
        BlockData moss = data("moss_block");
        BlockData clay = data("clay");
        BlockData rooted = data("rooted_dirt");
        BlockData tuff = data("tuff");
        BlockData leaves = data("azalea_leaves[persistent=true]");
        BlockData flowering = data("flowering_azalea_leaves[persistent=true]");
        BlockData water = data("water");

        // Une petite mare d'un côté, un peu en retrait
        double side = rnd.nextBoolean() ? 1 : -1;
        double pondX = ex + rxv * side * 4.5 + fx * (CZ + 2);
        double pondZ = ez + rzv * side * 4.5 + fz * (CZ + 2);

        for (long c : shell) {
            int x = kx(c);
            int y = ky(c);
            int z = kz(c);
            boolean floor = inside.contains(key(x, y + 1, z));
            boolean roof = inside.contains(key(x, y - 1, z));
            boolean wall = false;
            for (int[] s : SIDES) {
                wall |= inside.contains(key(x + s[0], y, z + s[1]));
            }
            double r = rnd.nextDouble();
            BlockData d;
            if (floor) {
                if (y == floorTop - 1 && sq(x + 0.5 - pondX) + sq(z + 0.5 - pondZ) < 3.2) {
                    d = water;
                    blocks.put(key(x, y - 1, z), clay);
                } else {
                    d = r < 0.84 ? moss : r < 0.92 ? clay : rooted;
                }
            } else if (roof) {
                d = r < 0.4 ? moss : r < 0.6 ? stone : r < 0.72 ? leaves : r < 0.84 ? flowering : rooted;
            } else if (wall) {
                d = r < 0.42 ? stone : r < 0.8 ? moss : r < 0.9 ? tuff : clay;
            } else {
                d = stone;
            }
            blocks.putIfAbsent(c, d);
        }
        for (long c : lining) {
            double r = rnd.nextDouble();
            blocks.putIfAbsent(c, r < 0.5 ? moss : r < 0.7 ? rooted : r < 0.85 ? stone : clay);
        }

        // Décor : tapis de mousse, herbe, azalées, petites feuilles tombantes, lianes à baies, fleurs de spores,
        // racines, lichen ; rien entre la caméra et le menu
        for (long c : inside) {
            if (tunnel.contains(c) || blocks.containsKey(c)) {
                continue;
            }
            int x = kx(c);
            int y = ky(c);
            int z = kz(c);
            double dx = x + 0.5 - ex;
            double dz = z + 0.5 - ez;
            double lx = dx * rxv + dz * rzv;
            double lz = dx * fx + dz * fz;
            // Rien entre la caméra et le plus grand menu
            boolean clear = lz < WorldMenu.DISTANCE + 1 && Math.abs(lx) < WorldMenu.WIDTH * WorldMenu.MAX_SIZE / 2 + 1;
            long below = key(x, y - 1, z);
            long above = key(x, y + 1, z);
            double r = rnd.nextDouble();
            if (shell.contains(below) && blocks.get(below) != water) {
                if (clear) {
                    if (r < 0.3) {
                        blocks.put(c, data("moss_carpet"));
                    }
                } else if (r < 0.22) {
                    blocks.put(c, data("moss_carpet"));
                } else if (r < 0.34) {
                    blocks.put(c, data("short_grass"));
                } else if (r < 0.37) {
                    blocks.put(c, data("azalea"));
                } else if (r < 0.40) {
                    blocks.put(c, data("flowering_azalea"));
                } else if (r < 0.44 && inside.contains(above) && !blocks.containsKey(above)) {
                    String facing = DIRECTIONS[rnd.nextInt(4)];
                    blocks.put(c, data("small_dripleaf[half=lower,facing=" + facing + "]"));
                    blocks.put(above, data("small_dripleaf[half=upper,facing=" + facing + "]"));
                } else if (r < 0.46) {
                    blocks.put(c, data("big_dripleaf[facing=" + DIRECTIONS[rnd.nextInt(4)] + "]"));
                }
            } else if (shell.contains(above)) {
                if (r < 0.17) {
                    int length = clear ? 1 : 1 + rnd.nextInt(3);
                    long at = c;
                    for (int i = 0; i < length; i++) {
                        long next = key(x, y - i - 1, z);
                        boolean tip = i == length - 1 || !inside.contains(next) || tunnel.contains(next) || blocks.containsKey(next);
                        String berries = rnd.nextDouble() < 0.55 ? "true" : "false";
                        blocks.put(at, data((tip ? "cave_vines" : "cave_vines_plant") + "[berries=" + berries + "]"));
                        if (tip) {
                            break;
                        }
                        at = next;
                    }
                } else if (r < 0.2 && !clear) {
                    blocks.put(c, data("spore_blossom"));
                } else if (r < 0.28) {
                    blocks.put(c, data("hanging_roots"));
                }
            } else if (r < 0.07) {
                for (int i = 0; i < 4; i++) {
                    if (shell.contains(key(x + SIDES[i][0], y, z + SIDES[i][1]))) {
                        blocks.put(c, data("glow_lichen[" + DIRECTIONS[i] + "=true]"));
                        break;
                    }
                }
            }
        }

        // Lumière douce partout (blocs de lumière invisibles), puis l'air de la grotte et du tunnel
        BlockData light = data("light[level=10]");
        BlockData lamp = data("light[level=12]");
        BlockData air = data("cave_air");
        for (long c : inside) {
            int x = kx(c);
            int y = ky(c);
            int z = kz(c);
            if (!blocks.containsKey(c) && !tunnel.contains(c) && (x & 3) == 0 && (z & 3) == 0 && (y == floorTop + 2 || y == floorTop + 6)) {
                blocks.put(c, light);
            }
            blocks.putIfAbsent(c, air);
        }
        for (long c : lamps) {
            blocks.put(c, lamp);
        }
        for (long c : tunnel) {
            blocks.putIfAbsent(c, air);
        }
        // Grand jour là où se trouve la caméra (et lui) : le jeu n'assombrit plus les bords de l'écran
        BlockData bright = data("light[level=15]");
        for (int dy = -1; dy <= 1; dy++) {
            long c = key((int) Math.floor(ex), (int) Math.floor(ey) + dy, (int) Math.floor(ez));
            if (inside.contains(c) && !blocks.containsKey(c) || blocks.get(c) == air || blocks.get(c) == light) {
                blocks.put(c, bright);
            }
        }

        Map<Position, BlockData> fake = new HashMap<>(blocks.size() * 2);
        for (Map.Entry<Long, BlockData> e : blocks.entrySet()) {
            long c = e.getKey();
            fake.put(Position.block(kx(c), ky(c), kz(c)), theme.dress(e.getValue()));
        }
        return new LushCave(w, eye, start, fromEyes, fake, theme);
    }
}
