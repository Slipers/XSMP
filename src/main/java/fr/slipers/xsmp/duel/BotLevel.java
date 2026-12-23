package fr.slipers.xsmp.duel;

import org.bukkit.Material;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Difficulté d'un bot d'entraînement. Un bot n'a ni vie ni dégâts en plus : seuls ses réflexes, sa visée et ses
 * habitudes de combat changent.
 */
public enum BotLevel {
    EASY("facile", "Facile", "#7ee07e", Material.WOODEN_SWORD, "sunny", new String[]{"Lent, vise mal", "Pour débuter"},
            7, 0, 13, 10, 2.6, 14, 0, 40, 0.15, 0, 5, 60, 22, 4.5),
    MEDIUM("moyen", "Moyen", "#ffcf5c", Material.IRON_SWORD, "kai", new String[]{"Se défend, se soigne", "Quelques critiques"},
            5, 0.4, 22, 5, 2.8, 6, 0.15, 16, 0.5, 0.3, 8, 30, 13, 2.4),
    HARD("difficile", "Difficile", "#ff9d5c", Material.DIAMOND_SWORD, "ari", new String[]{"Précis, te tourne autour", "Garde ses distances"},
            3, 0.8, 38, 2.5, 3.0, 2, 0.45, 7, 0.8, 0.6, 11, 14, 7, 1.2),
    EXPERT("expert", "Expert", "#ff5c5c", Material.NETHERITE_SWORD, "makena", new String[]{"Enchaîne les critiques", "Ne laisse rien passer"},
            1, 1, 70, 0.8, 3.0, 0, 0.75, 3, 1, 0.9, 12, 8, 4, 0.5);

    public final String key;
    public final String label;
    public final String color;
    public final Material icon;
    /** Skin de base du jeu (aucun compte n'est imité). */
    final String skin;
    /** Deux courtes lignes pour le menu. */
    public final String[] about;
    /** Retard (ticks) avec lequel il voit bouger l'adversaire, et part de ce retard qu'il sait anticiper (0 à 1). */
    final int delay;
    final double lead;
    /** Vitesse à laquelle il tourne la tête (degrés par tick) et tremblement de sa visée (degrés). */
    final double turn;
    final double noise;
    final double reach;
    /** Ticks perdus, au plus, entre « coup rechargé » et le coup. */
    final int lazy;
    /** Part des coups qu'il prépare en critique (saut). */
    final double crit;
    /** Ticks avant de pouvoir redonner un coup en courant (recul plus fort). */
    final int sprintReset;
    final double strafe;
    final double shield;
    /** Points de vie sous lesquels il se soigne, et délai entre deux soins. */
    final double healAt;
    final int healDelay;
    /** Ticks entre deux gestes rapides (obsidienne, cristal, totem). */
    final int act;
    final double bowError;

    BotLevel(String key, String label, String color, Material icon, String skin, String[] about, int delay, double lead, double turn,
             double noise, double reach, int lazy, double crit, int sprintReset, double strafe, double shield, double healAt, int healDelay,
             int act, double bowError) {
        this.key = key;
        this.label = label;
        this.color = color;
        this.icon = icon;
        this.skin = skin;
        this.about = about;
        this.delay = delay;
        this.lead = lead;
        this.turn = turn;
        this.noise = noise;
        this.reach = reach;
        this.lazy = lazy;
        this.crit = crit;
        this.sprintReset = sprintReset;
        this.strafe = strafe;
        this.shield = shield;
        this.healAt = healAt;
        this.healDelay = healDelay;
        this.act = act;
        this.bowError = bowError;
    }

    /** Son apparence : un skin de base du jeu (aucun compte n'est imité). */
    public io.papermc.paper.datacomponent.item.ResolvableProfile profile() {
        return Bot.skin(this);
    }

    /** L'image de ce skin (pour sa tête dans un texte). */
    public net.kyori.adventure.key.Key face() {
        return net.kyori.adventure.key.Key.key("entity/player/wide/" + skin);
    }

    /** « Bot difficile ». */
    public String botName() {
        return "Bot " + label.toLowerCase(Locale.ROOT);
    }

    public String colored() {
        return "<" + color + ">" + label + "</" + color + ">";
    }

    boolean atLeast(BotLevel other) {
        return ordinal() >= other.ordinal();
    }

    public static BotLevel parse(String s) {
        if (s == null) {
            return null;
        }
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        for (BotLevel l : values()) {
            if (l.key.equals(n) || l.name().toLowerCase(Locale.ROOT).equals(n)) {
                return l;
            }
        }
        return null;
    }
}
