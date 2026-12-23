package fr.slipers.xsmp.cosmetic;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

/** Les émotes : gratuites, pour tous. {@code loop} : elle dure jusqu'à ce que le joueur bouge ; {@code party} : son compagnon danse avec lui. */
public enum Emote {

    ASSEOIR("S'asseoir", "i_emote", true, false, "assis", "sasseoir", "sit"),
    SALUER("Saluer", "i_profil", false, true, "salut", "coucou", "wave"),
    APPLAUDIR("Applaudir", "i_etincelles", true, false, "clap", "bravo"),
    DANSER("Danser", "i_flamme", true, true, "danse", "dance"),
    ROBOT("Robot", "i_engrenage", true, true),
    COSAQUE("Cosaque", "i_eclair", true, true, "kazotsky");

    public final String label;
    public final String icon;
    final boolean loop;
    final boolean party;
    private final List<String> names;

    Emote(String label, String icon, boolean loop, boolean party, String... names) {
        this.label = label;
        this.icon = icon;
        this.loop = loop;
        this.party = party;
        this.names = List.of(names);
    }

    /** Le nom du geste (voir {@code rig/EmoteAnims}) et de la commande. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Emote parse(String text) {
        String t = Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("[^a-z]", "");
        for (Emote e : values()) {
            if (e.id().equals(t) || e.names.contains(t)) {
                return e;
            }
        }
        return null;
    }
}
