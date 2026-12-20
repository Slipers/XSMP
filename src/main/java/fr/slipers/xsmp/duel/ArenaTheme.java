package fr.slipers.xsmp.duel;

import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Biome;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Thèmes des arènes : générées par le code, ou construites d'après un modèle embarqué (« Oasis »). Chaque thème a sa
 * zone dans son monde (x = rang × 4000), ce qui permet de lui donner son biome : couleur du ciel, de l'herbe, de l'eau,
 * brume et particules. D'autres maps peuvent s'ajouter depuis un fichier posé à côté du plugin (voir {@link ArenaPack}).
 */
public final class ArenaTheme {

    private static volatile List<ArenaTheme> all = List.of();

    public static final ArenaTheme PLAINS = new ArenaTheme("PLAINS", "Plaine", World.Environment.NORMAL, 6000, Biome.PLAINS, Sound.BLOCK_GRASS_PLACE);
    public static final ArenaTheme DESERT = new ArenaTheme("DESERT", "Désert", World.Environment.NORMAL, 6000, Biome.DESERT, Sound.BLOCK_SAND_PLACE);
    public static final ArenaTheme MESA = new ArenaTheme("MESA", "Mesa", World.Environment.NORMAL, 11600, Biome.BADLANDS, Sound.BLOCK_DECORATED_POT_PLACE);
    public static final ArenaTheme OCEAN = new ArenaTheme("OCEAN", "Aquatique", World.Environment.NORMAL, 6000, Biome.WARM_OCEAN, Sound.BLOCK_CONDUIT_ACTIVATE);
    public static final ArenaTheme ICE = new ArenaTheme("ICE", "Glace", World.Environment.NORMAL, 1500, Biome.ICE_SPIKES, Sound.BLOCK_GLASS_PLACE);
    public static final ArenaTheme MUSHROOM = new ArenaTheme("MUSHROOM", "Champignons", World.Environment.NORMAL, 12800, Biome.MUSHROOM_FIELDS, Sound.BLOCK_FUNGUS_PLACE);
    public static final ArenaTheme NETHER = new ArenaTheme("NETHER", "Nether", World.Environment.NETHER, 0, Biome.CRIMSON_FOREST, Sound.BLOCK_NETHERRACK_PLACE);
    public static final ArenaTheme END = new ArenaTheme("END", "End", World.Environment.THE_END, 0, Biome.THE_END, Sound.BLOCK_END_PORTAL_FRAME_FILL);
    /** Modèle embarqué : « AxePVP Arena » de NoobGamerz125 (licence MIT, voir arenes/LICENCE-oasis.txt). */
    public static final ArenaTheme OASIS = new ArenaTheme("OASIS", "Oasis", World.Environment.NORMAL, 6000, Biome.DESERT, Sound.BLOCK_SAND_PLACE);
    /** Cartes embarquées complètes, avec leur décor et leurs propres barrières. Le dojo : le ring au sumo, la cour avec les autres kits. */
    public static final ArenaTheme DOJO = new ArenaTheme("DOJO", "Dojo", World.Environment.NORMAL, 6000, Biome.CHERRY_GROVE, Sound.BLOCK_BAMBOO_WOOD_PLACE);
    public static final ArenaTheme COLOSSEUM = new ArenaTheme("COLOSSEUM", "Colisée", World.Environment.NORMAL, 6000, Biome.SAVANNA, Sound.BLOCK_SAND_PLACE);
    public static final ArenaTheme CANYON = new ArenaTheme("CANYON", "Canyon", World.Environment.NORMAL, 6000, Biome.SAVANNA_PLATEAU, Sound.BLOCK_DECORATED_POT_PLACE);

    /**
     * Arène construite d'après un modèle embarqué ({@code arenes/<nom>.txt}).
     *
     * @param sumo  jouée au sumo (et seulement là), ou avec tous les autres kits
     * @param pad   distance des trappes au centre
     * @param halfX demi-largeur de la zone de combat (et {@code halfZ} en longueur)
     * @param reach demi-côté de tout le décor (tronçons à garder chargés)
     * @param caged le modèle a déjà ses barrières
     * @param camera ampleur du survol (1 : en entier ; moins dans une arène fermée, pour rester entre ses murs)
     * @param pack  fichier .zip d'où il vient (null : dans le plugin)
     */
    record Model(String file, boolean sumo, int pad, int halfX, int halfZ, int reach, boolean caged, double camera, File pack) {

        Model(String file, boolean sumo, int pad, int halfX, int halfZ, int reach, boolean caged) {
            this(file, sumo, pad, halfX, halfZ, reach, caged, 1, null);
        }

        /** Son contenu, ou null s'il manque. */
        InputStream open() throws IOException {
            if (pack == null) {
                return ArenaTheme.class.getClassLoader().getResourceAsStream("arenes/" + file + ".txt");
            }
            try (ZipFile zip = new ZipFile(pack, java.nio.charset.StandardCharsets.UTF_8)) {
                ZipEntry e = zip.getEntry(file);
                return e == null ? null : new java.io.ByteArrayInputStream(zip.getInputStream(e).readAllBytes());
            }
        }
    }

    private final String name;
    private final int index;
    /** Nom court d'une map ajoutée, son icône et son modèle (null pour celles du plugin). */
    private final String extraKey;
    private final org.bukkit.Material extraIcon;
    private final Model extra;

    public final String label;
    public final World.Environment environment;
    /** Heure du jour (pour chaque joueur) dans les arènes du monde normal. */
    public final long time;
    public final Biome biome;
    public final Sound arrival;

    private ArenaTheme(String name, String label, World.Environment environment, long time, Biome biome, Sound arrival) {
        this(name, label, environment, time, biome, arrival, null, null, null);
    }

    private ArenaTheme(String name, String label, World.Environment environment, long time, Biome biome, Sound arrival,
                       String extraKey, org.bukkit.Material extraIcon, Model extra) {
        this.name = name;
        this.extraKey = extraKey;
        this.extraIcon = extraIcon;
        this.extra = extra;
        this.label = label;
        this.environment = environment;
        this.time = time;
        this.biome = biome;
        this.arrival = arrival;
        synchronized (ArenaTheme.class) {
            this.index = all.size();
            List<ArenaTheme> list = new ArrayList<>(all);
            list.add(this);
            all = List.copyOf(list);
        }
    }

    /** Une map de plus, venue d'un fichier. */
    static ArenaTheme add(String key, String label, org.bukkit.Material icon, long time, Biome biome, Model model) {
        return new ArenaTheme(key, label, World.Environment.NORMAL, time, biome, Sound.BLOCK_AMETHYST_BLOCK_CHIME, key, icon, model);
    }

    /** Oublie les maps venues d'un fichier (avant de les relire). */
    static synchronized void clearExtra() {
        all = all.stream().filter(t -> t.extra == null).toList();
    }

    public static List<ArenaTheme> values() {
        return all;
    }

    public int ordinal() {
        return index;
    }

    /** Venue d'un fichier posé à côté du plugin ? */
    public boolean added() {
        return extra != null;
    }

    @Override
    public String toString() {
        return name;
    }

    /** Modèle embarqué (celui du sumo ou celui des autres kits), ou null pour une arène générée par le code. */
    Model model(boolean sumo) {
        return extra != null ? extra : switch (name) {
            case "OASIS" -> new Model("oasis", false, 15, Arena.R, Arena.R, Arena.R, false);
            case "DOJO" -> sumo ? new Model("dojo", true, 3, Arena.R, Arena.R, 37, true) : new Model("dojo-cour", false, 11, 18, 18, 37, true);
            case "COLOSSEUM" -> new Model("colisee", false, 24, 19, 29, 59, true);
            case "CANYON" -> new Model("canyon", false, 28, 15, 36, 48, true);
            default -> null;
        };
    }

    /** Se joue-t-elle avec ce kit ? Le Colisée et le Canyon : tout sauf le sumo. */
    public boolean fits(Kit kit) {
        Model m = model(kit == Kit.SUMO);
        return m == null || this == OASIS || m.sumo() == (kit == Kit.SUMO);
    }

    /** L'objet qui la représente dans le menu. */
    public org.bukkit.Material icon() {
        return extraIcon != null ? extraIcon : switch (name) {
            case "PLAINS" -> org.bukkit.Material.GRASS_BLOCK;
            case "DESERT" -> org.bukkit.Material.SAND;
            case "MESA" -> org.bukkit.Material.RED_SAND;
            case "OCEAN" -> org.bukkit.Material.PRISMARINE;
            case "ICE" -> org.bukkit.Material.PACKED_ICE;
            case "MUSHROOM" -> org.bukkit.Material.RED_MUSHROOM_BLOCK;
            case "NETHER" -> org.bukkit.Material.NETHERRACK;
            case "END" -> org.bukkit.Material.END_STONE;
            case "OASIS" -> org.bukkit.Material.CACTUS;
            case "DOJO" -> org.bukkit.Material.LANTERN;
            case "COLOSSEUM" -> org.bukkit.Material.CHISELED_SANDSTONE;
            default -> org.bukkit.Material.ORANGE_TERRACOTTA;
        };
    }

    /** Style des blocs générés (sol du sumo...) : celui d'un thème généré proche pour les modèles. */
    public ArenaTheme style() {
        return switch (name) {
            case "OASIS", "COLOSSEUM" -> DESERT;
            case "DOJO" -> PLAINS;
            case "CANYON" -> MESA;
            default -> this;
        };
    }

    /** Nom court pour la configuration (« plaine », « desert », « aquatique »...). */
    public String key() {
        return extraKey != null ? extraKey : java.text.Normalizer.normalize(label, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT);
    }

    /** Le thème de ce nom (nom court, nom affiché ou nom anglais), ou null. */
    public static ArenaTheme parse(String s) {
        if (s == null) {
            return null;
        }
        String k = java.text.Normalizer.normalize(s.trim(), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT);
        for (ArenaTheme t : values()) {
            if (t.key().equals(k) || t.name.equalsIgnoreCase(k)) {
                return t;
            }
        }
        return null;
    }

    /** Les mondes des arènes, sans leur numéro de série (voir {@link fr.slipers.xsmp.util.VoidWorlds}). */
    static final List<String> WORLDS = List.of("xsmp_arenes", "xsmp_arenes_nether", "xsmp_arenes_end");
    /** Série en cours : choisie au démarrage, jamais celle d'un monde déjà ouvert. */
    static volatile int series = 2;

    public String worldName() {
        return fr.slipers.xsmp.util.VoidWorlds.name(WORLDS.get(switch (environment) {
            case NETHER -> 1;
            case THE_END -> 2;
            default -> 0;
        }), series);
    }

    /** Début de la zone de ce thème dans son monde. */
    public int baseX() {
        return index * 4000;
    }

    /** Thème de cette colonne du monde (pour le biome). */
    public static ArenaTheme at(World.Environment env, int x) {
        int i = Math.floorDiv(x + 1000, 4000);
        List<ArenaTheme> list = all;
        if (i >= 0 && i < list.size() && list.get(i).environment == env) {
            return list.get(i);
        }
        for (ArenaTheme t : list) {
            if (t.environment == env) {
                return t;
            }
        }
        return PLAINS;
    }
}
