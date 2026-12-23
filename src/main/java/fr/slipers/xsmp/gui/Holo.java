package fr.slipers.xsmp.gui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ObjectComponent;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Le kit graphique des menus plein écran : cadres de verre, boutons, icônes, affiches et polices anguleuses, dessinés par
 * {@code tools/design/UiDesigner.java}. Chaque image est faite de caractères du pack : un seul texte affiché suffit.
 */
public final class Holo {

    /** Une image : sa taille (256 points = 1 unité de menu) et les caractères qui la dessinent. */
    record Sprite(int w, int h, String text) {
        double width() {
            return w / DENSITY;
        }

        double height() {
            return h / DENSITY;
        }
    }

    /** Une bande de largeur libre : hauteur, largeur d'un bout, marge du halo, et ses morceaux (fond, trait). */
    private record Bar(int h, int cap, int pad, String fill, String edge) {
    }

    static final double DENSITY = 256;
    /** Échelle du texte à laquelle un point d'image vaut 1/256 d'unité (un pixel de police : 8 points). */
    static final double SCALE = 1.25;
    /** Un pixel de police, en unités de menu, à cette échelle. */
    private static final double PIXEL = 8 / DENSITY;

    static final Color PINK = Color.fromRGB(0xff5c9e);
    static final Color ICE = Color.fromRGB(0x9edcff);

    private static final Key UI = Key.key("xsmp", "ui");
    private static final Map<String, Sprite> SPRITES = new HashMap<>();
    private static final Map<String, Bar> BARS = new HashMap<>();
    /** Largeur de chaque caractère des polices du kit, en pixels de police. */
    private static final Map<String, Map<Integer, Integer>> FONTS = new HashMap<>();
    private static final Map<String, Integer> WIDTHS = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Integer> eldest) {
            return size() > 600;
        }
    };

    static {
        try (InputStream in = Holo.class.getResourceAsStream("/ui.json")) {
            JsonObject root = JsonParser.parseReader(new InputStreamReader(java.util.Objects.requireNonNull(in, "ui.json"), StandardCharsets.UTF_8)).getAsJsonObject();
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("sprites").entrySet()) {
                JsonArray a = e.getValue().getAsJsonArray();
                SPRITES.put(e.getKey(), new Sprite(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsString()));
            }
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("bars").entrySet()) {
                JsonArray a = e.getValue().getAsJsonArray();
                BARS.put(e.getKey(), new Bar(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt(), a.get(3).getAsString(), a.get(4).getAsString()));
            }
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("fonts").entrySet()) {
                Map<Integer, Integer> w = new HashMap<>();
                e.getValue().getAsJsonObject().entrySet().forEach(c -> w.put(c.getKey().codePointAt(0), c.getValue().getAsInt()));
                FONTS.put("xsmp:" + e.getKey(), w);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Holo() {
    }

    static Sprite sprite(String name) {
        Sprite s = SPRITES.get(name);
        if (s == null) {
            throw new IllegalArgumentException("Image inconnue : " + name);
        }
        return s;
    }

    static boolean has(String name) {
        return SPRITES.containsKey(name);
    }

    /** Ce qui a de grands bords translucides (lueurs, cadres ajourés, icônes) : à dessiner après les fonds. */
    static boolean over(String name) {
        return OVER.stream().anyMatch(name::startsWith);
    }

    private static final java.util.List<String> OVER = java.util.List.of("i_", "lueur", "radar_onde", "cadre", "anneau", "onglet", "pas_", "logo", "titre_", "inter_");

    static Component image(String name, Color tint) {
        return Component.text(sprite(name).text()).font(UI).color(color(tint));
    }

    static TextColor color(Color c) {
        return TextColor.color(c.getRed(), c.getGreen(), c.getBlue());
    }

    // ───────────────────────────── Bandes ─────────────────────────────

    /** Une bande dessinée : son texte, sa taille en pixels de police, et l'étirement pour tomber juste. */
    record Strip(String inside, String line, double height, double sx, double sy) {
        Component fill(Color c) {
            return Component.text(inside).font(UI).color(color(c));
        }

        Component edge(Color c) {
            return Component.text(line).font(UI).color(color(c));
        }
    }

    /** La bande {@code style} (btn, sel, info, main) la plus proche de cette taille. */
    static Strip strip(String style, double w, double h) {
        Bar best = null;
        double gap = Double.MAX_VALUE;
        for (int v : new int[]{24, 32, 40, 48, 64}) {
            Bar b = BARS.get(style + v);
            if (b == null) {
                continue;
            }
            double g = Math.abs(Math.log(h * DENSITY / v));
            if (g < gap) {
                gap = g;
                best = b;
            }
        }
        if (best == null) {
            throw new IllegalArgumentException("Bande inconnue : " + style);
        }
        return strip(best, w, h);
    }

    /** Un morceau de grand cadre (cadreh, cadrem, cadreb), étiré à cette taille. */
    static Strip piece(String name, double w, double h) {
        return strip(BARS.get(name), w, h);
    }

    private static Strip strip(Bar b, double w, double h) {
        double margin = 2 * b.pad / DENSITY;
        double wide = (w + margin) / PIXEL;
        int px = Math.max(2 * b.cap, (int) Math.round(wide));
        int middle = px - 2 * b.cap;
        return new Strip(run(b.fill, middle), run(b.edge, middle), b.h / 8.0, wide / px, h * DENSITY / (b.h - 2 * b.pad));
    }

    /** Bout gauche, milieux de 32, 16… 1 pixels, bout droit (chaque caractère recule d'un pixel pour toucher le suivant). */
    private static String run(String codes, int middle) {
        StringBuilder s = new StringBuilder();
        String step = back(1);
        s.append(codes.charAt(0)).append(step);
        int left = middle;
        for (int k = 5; k >= 0; k--) {
            while (left >= 1 << k) {
                s.append(codes.charAt(2 + k)).append(step);
                left -= 1 << k;
            }
        }
        return s.append(codes.charAt(1)).append(step).toString();
    }

    private static String back(int px) {
        StringBuilder s = new StringBuilder();
        for (int k = 7; k >= 0; k--) {
            while (px >= 1 << k) {
                s.append((char) (0xF800 + k));
                px -= 1 << k;
            }
        }
        return s.toString();
    }

    // ───────────────────────────── Textes ─────────────────────────────

    /** Texte en police anguleuse fine (boutons, étiquettes, chiffres). */
    public static String tech(String mm) {
        return "<font:xsmp:tech>" + mm + "</font>";
    }

    /** Texte en police de titre (épaisse et penchée). */
    public static String title(String mm) {
        return "<font:xsmp:titre>" + mm + "</font>";
    }

    /** Les gris du jeu, en bleuté : lisibles sur le verre sombre. */
    static String theme(String mm) {
        return mm.replace("<gray>", "<#a8b9d6>").replace("</gray>", "</#a8b9d6>").replace("<dark_gray>", "<#7587a8>").replace("</dark_gray>", "</#7587a8>");
    }

    /** Largeur d'un texte MiniMessage (la plus longue ligne), en pixels de police. */
    static int width(String mm) {
        Integer known = WIDTHS.get(mm);
        if (known == null) {
            int[] w = new int[2];
            measure(Text.mm(mm), Style.empty(), w);
            known = Math.max(w[0], w[1]);
            WIDTHS.put(mm, known);
        }
        return known;
    }

    /** {@code w} : la ligne en cours, puis la plus longue déjà finie. */
    private static void measure(Component c, Style from, int[] w) {
        Style s = from.merge(c.style());
        if (c instanceof TextComponent t) {
            Map<Integer, Integer> font = s.font() == null ? null : FONTS.get(s.font().asString());
            boolean bold = s.decoration(TextDecoration.BOLD) == TextDecoration.State.TRUE;
            t.content().codePoints().forEach(cp -> {
                if (cp == '\n') {
                    w[1] = Math.max(w[1], w[0]);
                    w[0] = 0;
                    return;
                }
                Integer known = font == null ? null : font.get(cp);
                w[0] += known != null ? known + (bold ? 1 : 0) : WorldMenu.width(cp, bold);
            });
        } else if (c instanceof ObjectComponent) {
            w[0] += 9;
        }
        for (Component k : c.children()) {
            measure(k, s, w);
        }
    }
}
