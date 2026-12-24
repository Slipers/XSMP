package fr.slipers.xsmp.dungeon;

import org.bukkit.Material;
import org.bukkit.block.data.BlockData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Le plan d'un lieu : ses blocs, ses décors 3D, ses salles et ses portes, en coordonnées locales (x = 0 au milieu, y = 0
 * au-dessus du sol, z vers le fond). Se prépare hors du fil principal ; ensuite, le monde le peint en créant ses tronçons
 * (un donjon), ou il se pose en plusieurs ticks (une salle à visiter).
 */
public final class Blueprint {

    /** Un décor 3D : {@code yaw} comme pour un joueur (0 : tourné vers +Z). {@code room} : la salle où il est montré. */
    public record Prop(String model, double x, double y, double z, float yaw, float scale, int room) {
    }

    /** Une salle : son milieu, son rayon utile, son début et sa fin (z), et où peuvent apparaître les créatures. */
    public record Room(int index, double cx, double cz, double radius, int z0, int z1, List<double[]> spots) {
    }

    /** La porte au bout de la salle {@code room}, dans le mur qui commence à {@code z}. */
    public record Gate(int room, int z) {
    }

    /** Un bloc du plan. */
    public record Cell(int x, int y, int z, BlockData data) {
    }

    /** Pose un bloc du plan. */
    interface Brush {
        void set(int x, int y, int z, BlockData data);
    }

    private static final Map<Material, BlockData> DATA = new HashMap<>();

    private final Map<Long, BlockData> blocks = new LinkedHashMap<>();
    public final List<Prop> props = new ArrayList<>();
    public final List<Room> rooms = new ArrayList<>();
    public final List<Gate> gates = new ArrayList<>();
    /** Où peuvent se cacher les sceaux de Doom : x, y, z, orientation, salle. */
    public final List<double[]> seals = new ArrayList<>();
    int minX = 0;
    int maxX = 0;
    int minZ = 0;
    int maxZ = 0;
    /** Ses blocs, rangés par tronçon (voir {@link #split}). */
    private Map<Long, List<Cell>> tiles = Map.of();

    static synchronized BlockData data(Material m) {
        return DATA.computeIfAbsent(m, Material::createBlockData);
    }

    private static long key(int x, int y, int z) {
        return ((long) (x + 512) << 40) | ((long) (y + 64) << 24) | (z + 512);
    }

    void set(int x, int y, int z, BlockData d) {
        blocks.put(key(x, y, z), d);
        minX = Math.min(minX, x);
        maxX = Math.max(maxX, x);
        minZ = Math.min(minZ, z);
        maxZ = Math.max(maxZ, z);
    }

    void set(int x, int y, int z, Material m) {
        if (m == Material.AIR) {
            blocks.remove(key(x, y, z));
        } else {
            set(x, y, z, data(m));
        }
    }

    BlockData get(int x, int y, int z) {
        return blocks.get(key(x, y, z));
    }

    boolean empty(int x, int y, int z) {
        BlockData d = get(x, y, z);
        return d == null || d.getMaterial() == Material.LIGHT;
    }

    void fill(int x0, int y0, int z0, int x1, int y1, int z1, Material m) {
        for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++) {
            for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++) {
                for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) {
                    set(x, y, z, m);
                }
            }
        }
    }

    /** Des blocs invisibles là où un décor 3D doit arrêter les joueurs (jamais à la place d'un vrai bloc). */
    void solid(int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++) {
            for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++) {
                for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) {
                    if (empty(x, y, z)) {
                        set(x, y, z, Material.BARRIER);
                    }
                }
            }
        }
    }

    void prop(String model, double x, double y, double z, float yaw, float scale, int room) {
        props.add(new Prop(model, x, y, z, yaw, scale, room));
    }

    public int size() {
        return blocks.size();
    }

    /** Tous les blocs, dans l'ordre où ils ont été dessinés. */
    public List<Cell> cells() {
        List<Cell> out = new ArrayList<>(blocks.size());
        blocks.forEach((k, d) -> out.add(new Cell((int) (k >> 40) - 512, (int) (k >> 24 & 0xFFFF) - 64, (int) (k & 0xFFFFFF) - 512, d)));
        return out;
    }

    /** Le dessin est fini : range ses blocs par tronçon. */
    Blueprint split() {
        Map<Long, List<Cell>> by = new HashMap<>();
        for (Cell c : cells()) {
            by.computeIfAbsent(tile(c.x() >> 4, c.z() >> 4), k -> new ArrayList<>()).add(c);
        }
        tiles = by;
        return this;
    }

    private static long tile(int cx, int cz) {
        return (long) cx << 32 | cz & 0xFFFFFFFFL;
    }

    /** Peint ce tronçon-là (en coordonnées locales). */
    void paint(int cx, int cz, Brush brush) {
        for (Cell c : tiles.getOrDefault(tile(cx, cz), List.of())) {
            brush.set(c.x(), c.y(), c.z(), c.data());
        }
    }
}
