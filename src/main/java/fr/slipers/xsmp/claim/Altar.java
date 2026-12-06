package fr.slipers.xsmp.claim;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;

/**
 * Un Observatoire du Géomètre. Un seul est intact à la fois : lui seul accepte l'Étoile et les boussoles pointent vers lui.
 * Chaque rituel (étoile ou palier, réussi ou raté) et chaque Passage du Compas l'use d'un cran, à la fin de la cérémonie :
 * <ol>
 *   <li>brisé : il n'accepte plus d'étoile (une météorite fait tomber un nouvel autel intact) ;</li>
 *   <li>usé : il accepte encore les paliers et le Passage du Compas ;</li>
 *   <li>épuisé : il n'accepte plus que le Passage du Compas ;</li>
 *   <li>mort : la magnétite se brise, les ruines ne sont plus qu'un décor sans protection (l'autel est oublié).</li>
 * </ol>
 */
public final class Altar {

    /** Demi-largeur de la zone protégée autour du centre. */
    static final int ZONE = AltarStructure.RADIUS + 1;
    /** À partir de cette usure, il n'accepte plus les paliers (seulement le Passage du Compas). */
    public static final int SPENT = 3;
    /** Usure finale : l'autel meurt et n'est plus qu'un décor. */
    public static final int DEAD = 4;

    private final int id;
    private final String world;
    private final int x;
    private final int y;
    private final int z;
    private final long created;
    private final String origin;
    /** Le terrain d'origine a été noté avant la construction (l'autel peut être supprimé proprement). */
    final boolean terrain;
    /** 0 = intact, 1 = brisé, 2 = usé, 3 = épuisé (à 4, il meurt et n'est plus gardé). */
    int wear;
    long brokenAt;
    String brokenBy;
    /** Dernière usure après la brisure : quand et pourquoi. */
    long wornAt;
    String wornBy;

    Altar(int id, String world, int x, int y, int z, long created, String origin, boolean terrain) {
        this.id = id;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.created = created;
        this.origin = origin;
        this.terrain = terrain;
    }

    static Altar read(int id, ConfigurationSection s) {
        Altar a = new Altar(id, s.getString("monde"), s.getInt("x"), s.getInt("y"), s.getInt("z"), s.getLong("cree"),
                s.getString("origine", "admin"), s.getBoolean("terrain"));
        // Avant l'usure par crans, un autel était intact ou brisé : un autel déjà brisé reprend au premier cran
        a.wear = Math.max(0, Math.min(DEAD, s.isSet("usure") ? s.getInt("usure") : s.getBoolean("brise") ? 1 : 0));
        a.brokenAt = s.getLong("brise-le");
        a.brokenBy = s.getString("brise-par");
        a.wornAt = s.getLong("use-le");
        a.wornBy = s.getString("use-par");
        return a;
    }

    void write(ConfigurationSection s) {
        s.set("monde", world);
        s.set("x", x);
        s.set("y", y);
        s.set("z", z);
        s.set("cree", created);
        s.set("origine", origin);
        s.set("terrain", terrain);
        s.set("usure", wear);
        s.set("brise", wear > 0);
        if (wear > 0) {
            s.set("brise-le", brokenAt);
            s.set("brise-par", brokenBy);
        }
        if (wear > 1) {
            s.set("use-le", wornAt);
            s.set("use-par", wornBy);
        }
    }

    public int id() {
        return id;
    }

    public String worldName() {
        return world;
    }

    public int x() {
        return x;
    }

    /** Hauteur du sol de l'autel (la magnétite est un bloc au-dessus). */
    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    public long created() {
        return created;
    }

    /** « admin » (bâti à la main) ou « météorite ». */
    public String origin() {
        return origin;
    }

    public boolean meteor() {
        return "météorite".equals(origin);
    }

    /** Brisé ou plus usé encore : il n'accepte plus d'étoile. */
    public boolean broken() {
        return wear > 0;
    }

    /** 0 = intact, 1 = brisé, 2 = usé, 3 = épuisé. */
    public int wear() {
        return wear;
    }

    /** Accepte-t-il encore les paliers ? */
    public boolean acceptsTiers() {
        return wear < SPENT;
    }

    /** « intact », « brisé », « usé », « épuisé ». */
    public String stateName() {
        return stateName(wear);
    }

    public static String stateName(int wear) {
        return switch (wear) {
            case 0 -> "intact";
            case 1 -> "brisé";
            case 2 -> "usé";
            case 3 -> "épuisé";
            default -> "en ruines";
        };
    }

    /** Ce qu'il accepte encore (menus). */
    public String accepts() {
        return switch (wear) {
            case 0 -> "l'Étoile, les paliers et le Passage du Compas";
            case 1, 2 -> "les paliers et le Passage du Compas";
            default -> "le Passage du Compas seulement";
        };
    }

    public long wornAt() {
        return wornAt;
    }

    /** Pourquoi il s'est usé la dernière fois (après la brisure), ou null. */
    public String wornBy() {
        return wornBy;
    }

    public long brokenAt() {
        return brokenAt;
    }

    /** Pourquoi il s'est brisé (« pacte de Steve », « échec de Steve », « admin »...), ou null. */
    public String brokenBy() {
        return brokenBy;
    }

    /** Un admin peut-il le supprimer en rendant le terrain d'origine ? */
    public boolean removable() {
        return terrain;
    }

    public World world() {
        return Bukkit.getWorld(world);
    }

    public boolean chunkLoaded() {
        World w = world();
        return w != null && w.isChunkLoaded(x >> 4, z >> 4);
    }

    /** Au-dessus de la magnétite. */
    public Location location() {
        World w = world();
        return w == null ? null : new Location(w, x + 0.5, y + 2, z + 0.5);
    }

    /** Où téléporter un admin : à 3 blocs au sud, face à la magnétite. */
    public Location viewpoint() {
        Location l = location();
        if (l == null) {
            return null;
        }
        Location at = l.clone().add(0, -1, 3);
        return at.setDirection(l.toVector().subtract(at.toVector()));
    }

    /** « x, y, z (monde) » de la magnétite. */
    public String label() {
        return x + ", " + (y + 1) + ", " + z + " (" + world + ")";
    }

    boolean sameWorld(World w) {
        return w != null && w.getName().equals(world);
    }

    /** Ce bloc fait-il partie de la zone protégée ? */
    boolean inZone(Block b) {
        return sameWorld(b.getWorld()) && Math.abs(b.getX() - x) <= ZONE && Math.abs(b.getZ() - z) <= ZONE
                && b.getY() >= y - AltarStructure.FOUNDATION_DEPTH - 1 && b.getY() <= y + AltarStructure.CLEAR_HEIGHT + 2;
    }

    /** Ce chunk touche-t-il l'autel ? */
    boolean touchesChunk(String w, int cx, int cz) {
        return w.equals(world) && cx >= (x - ZONE) >> 4 && cx <= (x + ZONE) >> 4 && cz >= (z - ZONE) >> 4 && cz <= (z + ZONE) >> 4;
    }

    boolean isLodestone(Block b) {
        return sameWorld(b.getWorld()) && b.getX() == x && b.getY() == y + 1 && b.getZ() == z;
    }

    /** Sur la magnétite ou le socle d'améthyste autour. */
    boolean onDais(Location l) {
        return sameWorld(l.getWorld()) && Math.abs(l.getX() - (x + 0.5)) <= 1.6 && Math.abs(l.getZ() - (z + 0.5)) <= 1.6
                && l.getY() >= y + 0.9 && l.getY() <= y + 3.2;
    }

    /** Distance² horizontale et verticale jusqu'au-dessus de la magnétite (infini dans un autre monde). */
    double distanceSquared(Location l) {
        if (l == null || !sameWorld(l.getWorld())) {
            return Double.MAX_VALUE;
        }
        double dx = l.getX() - (x + 0.5);
        double dy = l.getY() - (y + 2);
        double dz = l.getZ() - (z + 0.5);
        return dx * dx + dy * dy + dz * dz;
    }

    /** Distance horizontale jusqu'à un point (infini dans un autre monde). */
    double flatDistance(String w, double px, double pz) {
        if (!world.equals(w)) {
            return Double.MAX_VALUE;
        }
        return Math.hypot(px - x, pz - z);
    }
}
