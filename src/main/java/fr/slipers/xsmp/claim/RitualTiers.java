package fr.slipers.xsmp.claim;

import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Ce que l'autel demande à chaque stade d'un territoire : l'Étoile au départ (stade 0), puis des paliers d'objets
 * de plus en plus chers (1 crédit chacun par défaut). Au-delà de la liste, la quantité du dernier palier double.
 */
public final class RitualTiers {

    /** Paliers par défaut (claims.ritual.tiers). */
    public static final List<String> DEFAULT = List.of("IRON_INGOT:32", "GOLD_INGOT:32", "DIAMOND:16", "DIAMOND:32",
            "NETHERITE_INGOT:4", "NETHERITE_INGOT:8", "NETHERITE_INGOT:16");
    /** Quantité maximale d'un palier (au-delà, plus de doublement). */
    public static final int MAX_AMOUNT = 9999;

    /** L'offrande d'un stade : {@code stage} 0 = l'Étoile, n ≥ 1 = palier n. */
    public record Offering(int stage, Material item, int amount, int credits) {

        public boolean star() {
            return stage == 0;
        }

        /** « 32 × Lingot de fer » */
        public String label() {
            return amount + " × " + ClaimManager.itemName(item);
        }

        /** « Étoile » ou « Palier 3 » */
        public String stageName() {
            return star() ? "Étoile" : "Palier " + stage;
        }
    }

    private RitualTiers() {
    }

    /** Lit la liste « MATIÈRE:quantité » (lignes invalides ignorées ; liste vide = paliers par défaut). */
    public static List<Offering> parse(List<String> lines, int creditsPerTier) {
        List<Offering> list = new ArrayList<>();
        for (String line : lines) {
            Offering o = parseLine(line, list.size() + 1, creditsPerTier);
            if (o != null) {
                list.add(o);
            }
        }
        if (list.isEmpty() && lines != DEFAULT) {
            return parse(DEFAULT, creditsPerTier);
        }
        return list;
    }

    /** Une ligne « MATIÈRE:quantité » (null si invalide). */
    public static Offering parseLine(String line, int stage, int credits) {
        if (line == null) {
            return null;
        }
        String[] p = line.strip().split("[:x×* ]+");
        if (p.length != 2) {
            return null;
        }
        Material m = Material.matchMaterial(p[0].toUpperCase(Locale.ROOT));
        if (m == null || !m.isItem() || m.isAir()) {
            return null;
        }
        try {
            int amount = Integer.parseInt(p[1]);
            return amount < 1 ? null : new Offering(stage, m, Math.min(MAX_AMOUNT, amount), credits);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** L'offrande demandée au stade {@code stage} (0 = l'Étoile). */
    public static Offering at(int stage, List<Offering> tiers, Material star, int starCredits) {
        if (stage <= 0) {
            return new Offering(0, star, 1, starCredits);
        }
        if (stage <= tiers.size()) {
            return tiers.get(stage - 1);
        }
        Offering last = tiers.getLast();
        long amount = last.amount();
        for (int i = tiers.size(); i < stage && amount < MAX_AMOUNT; i++) {
            amount *= 2;
        }
        return new Offering(stage, last.item(), (int) Math.min(MAX_AMOUNT, amount), last.credits());
    }
}
