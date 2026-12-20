package fr.slipers.xsmp.duel;

import org.bukkit.Material;

/**
 * Les niveaux des duels classés, un par kit : huit minerais, chacun en trois divisions (III, la plus basse, puis II
 * et I). Le niveau se lit sur l'ELO du kit : 50 points par division, à partir de 700 (Charbon III) ; on commence à
 * 1000 (Fer III). Les premières parties d'un kit sont des parties de placement (l'ELO y bouge plus vite).
 */
public enum Tier {
    CHARBON("Charbon", "#9a9a9a", Material.COAL),
    CUIVRE("Cuivre", "#e8875a", Material.COPPER_INGOT),
    FER("Fer", "#e6e6e6", Material.IRON_INGOT),
    OR("Or", "#ffd23f", Material.GOLD_INGOT),
    LAPIS("Lapis", "#5b86ff", Material.LAPIS_LAZULI),
    EMERAUDE("Émeraude", "#3ddc84", Material.EMERALD),
    DIAMANT("Diamant", "#5ff2f2", Material.DIAMOND),
    NETHERITE("Netherite", "#c9a6a6", Material.NETHERITE_INGOT);

    public static final int START = 1000;
    public static final int BASE = 700;
    public static final int STEP = 50;
    /** Parties de placement par kit. */
    public static final int PLACEMENT = 5;

    public final String label;
    public final String color;
    public final Material icon;

    Tier(String label, String color, Material icon) {
        this.label = label;
        this.color = color;
        this.icon = icon;
    }

    /** Un niveau précis : le minerai et la division (3 = III, la plus basse ; 1 = I). */
    public record Rank(Tier tier, int division) {

        public String label() {
            return tier.label + " " + (division == 3 ? "III" : division == 2 ? "II" : "I");
        }

        public String colored() {
            return "<" + tier.color + ">" + label() + "</" + tier.color + ">";
        }
    }

    public static Rank of(int elo) {
        int step = Math.max(0, Math.min(values().length * 3 - 1, Math.floorDiv(elo - BASE, STEP)));
        return new Rank(values()[step / 3], 3 - step % 3);
    }

    /** Le niveau d'un kit, ou « Placement 2/5 » tant que les parties de placement ne sont pas finies. */
    public static String describe(int elo, int games) {
        if (games < PLACEMENT) {
            return "<gray>Placement " + games + "/" + PLACEMENT;
        }
        return of(elo).colored();
    }
}
