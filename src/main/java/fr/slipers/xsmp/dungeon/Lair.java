package fr.slipers.xsmp.dungeon;

import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Biome;

import java.util.List;
import java.util.Locale;

/**
 * Les trois donjons, et la Citadelle de Doom, secrète : leur nom, leurs couleurs et leurs créatures. Le boss du bout est
 * toujours l'Arpenteur Spectral.
 */
public enum Lair {
    CARRIERE("La Carrière d'Améthyste", "Carrière", "#c77dff", Material.AMETHYST_CLUSTER, "Une mine où la pierre s'est réveillée.",
            Biome.LUSH_CAVES, List.of(Beast.ECLAT, Beast.GEODE, Beast.TAILLEUR), Particle.END_ROD, Sound.BLOCK_AMETHYST_BLOCK_RESONATE),
    CRYPTE("La Crypte des Arpenteurs", "Crypte", "#43e0d4", Material.SOUL_LANTERN, "Les anciens géomètres n'y dorment pas.",
            Biome.DEEP_DARK, List.of(Beast.LIMIER, Beast.SCRIBE, Beast.FOSSOYEUR), Particle.SOUL, Sound.PARTICLE_SOUL_ESCAPE),
    FONDERIE("La Fonderie Ardente", "Fonderie", "#ff8a3c", Material.BLAST_FURNACE, "Ses machines tournent encore, sans personne.",
            Biome.DRIPSTONE_CAVES, List.of(Beast.SCARABEE, Beast.VIGIE, Beast.AUTOMATE), Particle.SMALL_FLAME, Sound.BLOCK_BLASTFURNACE_FIRE_CRACKLE),
    /** L'épreuve de l'armure : les créatures des trois lieux y sont mêlées. Jamais proposée dans le choix des donjons. */
    CITADELLE("La Citadelle de Doom", "Citadelle", "#3dff8e", Material.NETHERITE_HELMET, "Il n'a jamais quitté son trône.",
            Biome.PALE_GARDEN, List.of(Beast.ECLAT, Beast.SCRIBE, Beast.AUTOMATE), Particle.HAPPY_VILLAGER, Sound.BLOCK_RESPAWN_ANCHOR_AMBIENT);

    /** Ceux que tout le monde peut choisir. */
    public static final List<Lair> OPEN = List.of(CARRIERE, CRYPTE, FONDERIE);

    public final String label;
    public final String shortLabel;
    /** Couleur MiniMessage (« #rrggbb »). */
    public final String color;
    public final Material icon;
    public final String description;
    final Biome biome;
    public final List<Beast> beasts;
    final Particle particle;
    final Sound ambience;

    Lair(String label, String shortLabel, String color, Material icon, String description, Biome biome, List<Beast> beasts, Particle particle, Sound ambience) {
        this.label = label;
        this.shortLabel = shortLabel;
        this.color = color;
        this.icon = icon;
        this.description = description;
        this.biome = biome;
        this.beasts = beasts;
        this.particle = particle;
        this.ambience = ambience;
    }

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String colored() {
        return "<" + color + ">" + label + "</" + color + ">";
    }

    public Color rgb() {
        return Color.fromRGB(Integer.parseInt(color.substring(1), 16));
    }

    int rgbInt() {
        return Integer.parseInt(color.substring(1), 16);
    }

    /** Un décor de ce lieu (« pilier », « arche »...). */
    String prop(String name) {
        return name + "_" + key();
    }

    public static Lair parse(String s) {
        for (Lair l : values()) {
            if (l.name().equalsIgnoreCase(s) || l.shortLabel.equalsIgnoreCase(s)) {
                return l;
            }
        }
        return null;
    }
}
