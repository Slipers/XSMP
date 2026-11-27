package fr.slipers.xsmp.chat;

import fr.slipers.xsmp.util.Glyphs;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Emojis du chat : ":sob:" devient l'image correspondante du pack de ressources.
 * L'ordre de {@link #NAMES} fixe les caractères (U+E100, U+E101...) : il doit suivre tools/design/BadgeDesigner.java.
 */
public final class Emojis {

    public static final List<String> NAMES = List.of(
            "smile", "joy", "sob", "heart_eyes", "sunglasses", "angry", "skull", "fire", "heart", "thumbsup", "eyes", "star");

    /** Raccourcis en français (et classiques) vers les noms officiels. */
    public static final Map<String, String> ALIASES = new LinkedHashMap<>();

    static {
        ALIASES.put("sourire", "smile");
        ALIASES.put("mdr", "joy");
        ALIASES.put("lol", "joy");
        ALIASES.put("pleure", "sob");
        ALIASES.put("cry", "sob");
        ALIASES.put("amour", "heart_eyes");
        ALIASES.put("cool", "sunglasses");
        ALIASES.put("colere", "angry");
        ALIASES.put("rage", "angry");
        ALIASES.put("mort", "skull");
        ALIASES.put("rip", "skull");
        ALIASES.put("feu", "fire");
        ALIASES.put("coeur", "heart");
        ALIASES.put("<3", "heart");
        ALIASES.put("+1", "thumbsup");
        ALIASES.put("ok", "thumbsup");
        ALIASES.put("yeux", "eyes");
        ALIASES.put("etoile", "star");
    }

    public static final int BASE = 0xE100;
    private static final Pattern PATTERN = Pattern.compile(":([a-zA-Z0-9_+<]{1,20}):");

    private static final TextReplacementConfig REPLACEMENT = TextReplacementConfig.builder()
            .match(PATTERN)
            .replacement((match, builder) -> {
                String name = resolve(match.group(1));
                if (name == null) {
                    return builder;
                }
                return Glyphs.glyph(glyphOf(name))
                        .hoverEvent(HoverEvent.showText(Component.text(":" + name + ":", NamedTextColor.GRAY)));
            })
            .build();

    private Emojis() {
    }

    /** Nom officiel d'un emoji (ou d'un alias), ou null. */
    public static String resolve(String input) {
        String s = input.toLowerCase(Locale.ROOT);
        if (NAMES.contains(s)) {
            return s;
        }
        return ALIASES.get(s);
    }

    public static char glyphOf(String name) {
        return (char) (BASE + NAMES.indexOf(name));
    }

    public static Component apply(Component input) {
        return input.replaceText(REPLACEMENT);
    }

    /** Suggestions de complétion dans le chat (":sob:"...). */
    public static List<String> completions() {
        List<String> out = new ArrayList<>();
        NAMES.forEach(n -> out.add(":" + n + ":"));
        ALIASES.keySet().forEach(a -> out.add(":" + a + ":"));
        return out;
    }

    /** Liste des alias d'un emoji, ex : "pleure, cry". */
    public static String aliasesOf(String name) {
        List<String> out = new ArrayList<>();
        ALIASES.forEach((alias, target) -> {
            if (target.equals(name)) {
                out.add(":" + alias + ":");
            }
        });
        return String.join(" ", out);
    }
}
