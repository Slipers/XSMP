package fr.slipers.xsmp.duel;

import java.text.Normalizer;
import java.util.Locale;

/** Map choisie pour un duel : une map précise, une au hasard, ou celle que les joueurs votent juste avant le duel. */
public record MapPick(ArenaTheme theme, boolean vote, String awayKey, String awayLabel) {

    public static final MapPick RANDOM = new MapPick(null, false, null, null);
    public static final MapPick VOTE = new MapPick(null, true, null, null);

    public static MapPick of(ArenaTheme theme) {
        return new MapPick(theme, false, null, null);
    }

    /** Une map que seul le lobby connaît (ajoutée à côté de son jar) : ici, juste son nom et sa clé. */
    public static MapPick away(String key, String label) {
        return new MapPick(null, false, key, label);
    }

    /** Nom court (commande, réseau). */
    public String key() {
        return theme != null ? theme.key() : awayKey != null ? awayKey : vote ? "vote" : "aleatoire";
    }

    public String label() {
        return theme != null ? theme.label : awayLabel != null ? awayLabel : vote ? "map au vote" : "map aléatoire";
    }

    /** Le choix de ce nom, ou null s'il n'existe pas. */
    public static MapPick parse(String s) {
        if (s == null) {
            return null;
        }
        String n = Normalizer.normalize(s.trim(), Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        if (n.equals("vote") || n.equals("voter")) {
            return VOTE;
        }
        if (n.equals("aleatoire") || n.equals("random")) {
            return RANDOM;
        }
        ArenaTheme t = ArenaTheme.parse(n);
        return t == null ? null : of(t);
    }
}
