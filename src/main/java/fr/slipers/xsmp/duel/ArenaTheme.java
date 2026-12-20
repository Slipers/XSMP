package fr.slipers.xsmp.duel;

import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Biome;

/**
 * Thèmes des arènes : générées par le code, ou construites d'après un modèle embarqué (« Oasis »). Chaque thème a sa
 * zone dans son monde (x = rang × 4000), ce qui permet de lui donner son biome : couleur du ciel, de l'herbe, de l'eau,
 * brume et particules.
 */
public enum ArenaTheme {
    PLAINS("Plaine", World.Environment.NORMAL, 6000, Biome.PLAINS, Sound.BLOCK_GRASS_PLACE),
    DESERT("Désert", World.Environment.NORMAL, 6000, Biome.DESERT, Sound.BLOCK_SAND_PLACE),
    MESA("Mesa", World.Environment.NORMAL, 11600, Biome.BADLANDS, Sound.BLOCK_DECORATED_POT_PLACE),
    OCEAN("Aquatique", World.Environment.NORMAL, 6000, Biome.WARM_OCEAN, Sound.BLOCK_CONDUIT_ACTIVATE),
    ICE("Glace", World.Environment.NORMAL, 1500, Biome.ICE_SPIKES, Sound.BLOCK_GLASS_PLACE),
    MUSHROOM("Champignons", World.Environment.NORMAL, 12800, Biome.MUSHROOM_FIELDS, Sound.BLOCK_FUNGUS_PLACE),
    NETHER("Nether", World.Environment.NETHER, 0, Biome.CRIMSON_FOREST, Sound.BLOCK_NETHERRACK_PLACE),
    END("End", World.Environment.THE_END, 0, Biome.THE_END, Sound.BLOCK_END_PORTAL_FRAME_FILL),
    /** Modèle embarqué : « AxePVP Arena » de NoobGamerz125 (licence MIT, voir arenes/LICENCE-oasis.txt). */
    OASIS("Oasis", World.Environment.NORMAL, 6000, Biome.DESERT, Sound.BLOCK_SAND_PLACE);

    public final String label;
    public final World.Environment environment;
    /** Heure du jour (pour chaque joueur) dans les arènes du monde normal. */
    public final long time;
    public final Biome biome;
    public final Sound arrival;

    ArenaTheme(String label, World.Environment environment, long time, Biome biome, Sound arrival) {
        this.label = label;
        this.environment = environment;
        this.time = time;
        this.biome = biome;
        this.arrival = arrival;
    }

    /** Modèle embarqué (ressource {@code arenes/<nom>.txt}), ou null pour une arène générée par le code. */
    public String model() {
        return this == OASIS ? "oasis" : null;
    }

    /** Style des blocs générés (sol du sumo...) : celui d'un thème généré proche pour les modèles. */
    public ArenaTheme style() {
        return this == OASIS ? DESERT : this;
    }

    /** Nom court pour la configuration (« plaine », « desert », « aquatique »...). */
    public String key() {
        return java.text.Normalizer.normalize(label, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT);
    }

    /** Le thème de ce nom (nom court, nom affiché ou nom anglais), ou null. */
    public static ArenaTheme parse(String s) {
        if (s == null) {
            return null;
        }
        String k = java.text.Normalizer.normalize(s.trim(), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT);
        for (ArenaTheme t : values()) {
            if (t.key().equals(k) || t.name().equalsIgnoreCase(k)) {
                return t;
            }
        }
        return null;
    }

    public String worldName() {
        return switch (environment) {
            case NETHER -> "xsmp_arenes_nether";
            case THE_END -> "xsmp_arenes_end";
            default -> "xsmp_arenes";
        };
    }

    /** Début de la zone de ce thème dans son monde. */
    public int baseX() {
        return ordinal() * 4000;
    }

    /** Thème de cette colonne du monde (pour le biome). */
    public static ArenaTheme at(World.Environment env, int x) {
        int i = Math.floorDiv(x + 1000, 4000);
        if (i >= 0 && i < values().length && values()[i].environment == env) {
            return values()[i];
        }
        for (ArenaTheme t : values()) {
            if (t.environment == env) {
                return t;
            }
        }
        return PLAINS;
    }
}
