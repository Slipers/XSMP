package fr.slipers.xsmp.minigame;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Les mini-jeux du lobby, à plusieurs (Duels) ou pour s'entraîner (Training). */
public enum Game {
    SPLEEF("spleef", "Spleef", "i_pelle", "#9edcff", "Creuse le sol sous les autres. Le dernier debout gagne.", true),
    TNT_RUN("tnt", "TNT Run", "i_tnt", "#ff6b81", "Le sol disparaît sous tes pas : ne t'arrête jamais.", true),
    PARKOUR("parkour", "Parkour", "i_marches", "#7bed9f", "De saut en saut jusqu'au sommet, contre la montre.", false),
    ELYTRA("elytres", "Élytres", "i_elytres", "#ffb35c", "Traverse les anneaux à toute vitesse.", false);

    public final String key;
    public final String label;
    public final String icon;
    public final String color;
    public final String about;
    /** Un sol qui se casse, en manches (sinon : une course, au temps). */
    public final boolean floor;

    Game(String key, String label, String icon, String color, String about, boolean floor) {
        this.key = key;
        this.label = label;
        this.icon = icon;
        this.color = color;
        this.about = about;
        this.floor = floor;
    }

    public List<Stage> stages() {
        return Arrays.stream(Stage.values()).filter(s -> s.game == this).toList();
    }

    public String colored() {
        return "<" + color + ">" + label + "</" + color + ">";
    }

    public static Game parse(String s) {
        String n = s == null ? "" : s.toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(g -> g.key.equals(n) || g.name().equalsIgnoreCase(n)).findFirst().orElse(null);
    }
}
