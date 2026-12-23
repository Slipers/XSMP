package fr.slipers.xsmp.minigame;

import org.bukkit.block.Biome;

import java.util.Arrays;
import java.util.Locale;
import java.util.function.Function;

/** Les maps des mini-jeux, dessinées par le plugin : deux par jeu. */
public enum Stage {
    GLACIER(Game.SPLEEF, "glacier", "Glacier", "#9edcff", Biome.FROZEN_PEAKS, 12780, "Trois plateaux de neige au creux de la glace", 6, FloorMaps::glacier),
    VOLCAN(Game.SPLEEF, "volcan", "Volcan", "#ff7a3c", Biome.BASALT_DELTAS, 12400, "Une croûte fine au-dessus du lac de lave", 6, FloorMaps::volcano),
    TEMPLE(Game.TNT_RUN, "temple", "Temple", "#7bed9f", Biome.JUNGLE, 1500, "Un gouffre oublié au milieu de la jungle", 6, FloorMaps::temple),
    STATION(Game.TNT_RUN, "station", "Station", "#c79bff", Biome.THE_VOID, 18000, "En orbite, juste au-dessus d'un trou noir", 9, FloorMaps::station),
    ILES(Game.PARKOUR, "iles", "Îles célestes", "#7bed9f", Biome.MEADOW, 1000, "D'île en île jusqu'à la cime de l'arbre géant", 8, RunMaps::islands),
    NEON(Game.PARKOUR, "neon", "Néon", "#ff5cf0", Biome.THE_VOID, 18000, "Les toits d'une ville qui ne dort jamais", 8, RunMaps::neon),
    CANYON(Game.ELYTRA, "canyon", "Canyon", "#ff9d5c", Biome.BADLANDS, 1200, "Sous les arches, au ras de la rivière", 6, SkyMaps::canyon),
    ARCHIPEL(Game.ELYTRA, "archipel", "Archipel", "#43e0d4", Biome.WARM_OCEAN, 12200, "Entre les îles, au coucher du soleil", 12, SkyMaps::archipelago);

    /** Écart entre deux maps, et entre deux exemplaires de la même (sols qui se cassent). */
    static final int SPACING = 4096;
    static final int COPIES_SPACING = 640;

    public final Game game;
    public final String key;
    public final String label;
    public final String color;
    final Biome biome;
    final int time;
    public final String about;
    /** Rayon de la map en tronçons, autour de son chemin. */
    final int reach;
    private final Function<Canvas, Plan> art;

    Stage(Game game, String key, String label, String color, Biome biome, int time, String about, int reach, Function<Canvas, Plan> art) {
        this.game = game;
        this.key = key;
        this.label = label;
        this.color = color;
        this.biome = biome;
        this.time = time;
        this.about = about;
        this.reach = reach;
        this.art = art;
    }

    /** Dessine la map : à appeler hors du fil principal. */
    Plan draw(Canvas c) {
        return art.apply(c);
    }

    int ox() {
        return SPACING * (ordinal() + 1);
    }

    /** La map à cet endroit du monde. */
    static Stage at(int x) {
        int i = Math.floorDiv(x + SPACING / 2, SPACING) - 1;
        return i >= 0 && i < values().length ? values()[i] : null;
    }

    public String colored() {
        return "<" + color + ">" + label + "</" + color + ">";
    }

    public static Stage parse(String s) {
        String n = s == null ? "" : s.toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(g -> g.key.equals(n)).findFirst().orElse(null);
    }
}
