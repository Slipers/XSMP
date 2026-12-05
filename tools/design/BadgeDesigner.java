import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;

/**
 * Badges de rang et emojis en "HD 2x" : textures 18 px de haut, affichées sur 9 px d'interface.
 * Génère l'aperçu (design/) ET le pack de ressources du plugin (src/main/resources/pack/).
 * Usage, depuis la racine du projet : java -Dfile.encoding=UTF-8 tools/design/BadgeDesigner.java .
 */
public class BadgeDesigner {

    record Palette(Color border, Color top, Color bottom, Color low, Color shadow, Color iconTop, Color iconBottom, Color name, Color accent) {}

    static Color c(int rgb) { return new Color(rgb); }

    static final Palette GRAY = new Palette(c(0x24242b), c(0xa3a3ae), c(0x666671), c(0x52525b), c(0x37373e), c(0x7c7c87), c(0x4b4b54), c(0xbdbdc6), c(0xffe08a));
    static final Palette RED = new Palette(c(0x420a0d), c(0xf5534a), c(0xb8221e), c(0x8f1816), c(0x5e0e0e), c(0xa91f1c), c(0x741212), c(0xff5b50), c(0xffd23f));
    static final Palette GOLD = new Palette(c(0x543700), c(0xffd23a), c(0xe89800), c(0xc27f00), c(0x7a4c00), c(0xd18f00), c(0xa06900), c(0xffd23f), c(0xff4a4a));
    static final Palette PURPLE = new Palette(c(0x2a0b3d), c(0xa45cf0), c(0x6a2bb8), c(0x55209a), c(0x3a1263), c(0x5e24a3), c(0x3f1673), c(0xb87dff), c(0x2a0b3d));
    static final Palette AQUA = new Palette(c(0x04323a), c(0x52e8f6), c(0x0fa5ba), c(0x0b8698), c(0x06505a), c(0x0d90a4), c(0x086a78), c(0x5ce9f5), c(0x2fb8d0));

    // Police 8 lignes, traits de 2 px (= 1 px d'interface), coins arrondis
    static final Map<Character, String[]> FONT = new HashMap<>();
    static void put(char ch, String... rows) { FONT.put(ch, rows); }
    static {
        put('A', ".#####.", "#######", "##...##", "##...##", "#######", "#######", "##...##", "##...##");
        put('E', "######", "######", "##....", "#####.", "#####.", "##....", "######", "######");
        put('É', "######", "######", "##....", "#####.", "#####.", "##....", "######", "######");
        put('I', "##", "##", "##", "##", "##", "##", "##", "##");
        put('J', "....##", "....##", "....##", "....##", "....##", "##..##", "######", ".####.");
        put('M', "##....##", "###..###", "########", "##.##.##", "##....##", "##....##", "##....##", "##....##");
        put('N', "##...##", "###..##", "####.##", "##.####", "##..###", "##...##", "##...##", "##...##");
        put('O', ".#####.", "#######", "##...##", "##...##", "##...##", "##...##", "#######", ".#####.");
        put('P', "######.", "#######", "##...##", "#######", "######.", "##.....", "##.....", "##.....");
        put('R', "######.", "#######", "##...##", "#######", "######.", "##.##..", "##..##.", "##...##");
        put('T', "######", "######", "..##..", "..##..", "..##..", "..##..", "..##..", "..##..");
        put('V', "##...##", "##...##", "##...##", "##...##", "###.###", ".#####.", "..###..", "...#...");
    }

    // Icônes 9x8 : '#' blanc, 'x' couleur d'accent
    static final String[] HOURGLASS = {"########", ".#....#.", "..#xx#..", "...##...", "...##...", "..#..#..", ".#.xx.#.", "########"};
    static final String[] STAR = {"....#....", "...###...", "#########", ".#######.", "..#####..", "..##.##..", ".##...##.", ".#.....#."};
    static final String[] CROWN = {"#...#...#", "##..#..##", "##.###.##", "#########", "#x##x##x#", "#########", "#########", "........."};
    static final String[] SKULL = {"..#####..", ".#######.", "#########", "##xx#xx##", "##xx#xx##", ".###x###.", "..#####..", "..#.#.#.."};
    static final String[] DIAMOND = {"..#####..", ".##x#x##.", "#########", ".#x###x#.", "..##x##..", "...###...", "....#....", "........."};

    static final int H = 18;

    static int textWidth(String text) {
        int w = 0;
        for (char ch : text.toCharArray()) w += FONT.get(ch)[0].length() + 2;
        return w - 2;
    }

    static Color lerp(Color a, Color b, double t) {
        return new Color((int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    static boolean corner(int x, int y, int W) {
        int cx = Math.min(x, W - 1 - x), cy = Math.min(y, H - 1 - y);
        return cx + cy < 2;
    }

    static boolean border(int x, int y, int W) {
        int cx = Math.min(x, W - 1 - x), cy = Math.min(y, H - 1 - y);
        return !corner(x, y, W) && (cx == 0 || cy == 0 || (cx == 1 && cy == 1));
    }

    static BufferedImage badge(String text, Palette p, String[] icon, int fixedWidth) {
        int tw = textWidth(text);
        int iconSeg = icon == null ? 0 : 3 + 9 + 1 + 2 + 2;   // marge, icône, ombre, marge, séparateur (2 px)
        int natural = 1 + iconSeg + 4 + tw + 1 + 3 + 1;
        int W = Math.max(natural, fixedWidth);
        int textArea = W - 2 - iconSeg;
        int textX = 1 + iconSeg + (textArea - (tw + 1)) / 2;
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < W; x++) {
            for (int y = 0; y < H; y++) {
                if (corner(x, y, W)) continue;
                if (border(x, y, W)) { img.setRGB(x, y, p.border().getRGB()); continue; }
                boolean inIcon = icon != null && x < 1 + iconSeg - 2;
                boolean sepDark = icon != null && x == 1 + iconSeg - 2;
                boolean sepLight = icon != null && x == 1 + iconSeg - 1;
                Color col;
                if (sepDark) col = p.border();
                else if (sepLight) col = lerp(p.top(), Color.WHITE, 0.35);
                else {
                    Color t = inIcon ? p.iconTop() : p.top(), b = inIcon ? p.iconBottom() : p.bottom();
                    if (y == 1) col = lerp(t, Color.WHITE, 0.45);
                    else if (y == H - 2) col = inIcon ? b.darker() : p.low();
                    else col = lerp(t, b, (y - 2) / (double) (H - 5));
                }
                img.setRGB(x, y, col.getRGB());
            }
        }
        if (icon != null) drawGlyph(img, icon, 3 + (9 - icon[0].length()) / 2, 5, p.shadow(), p.accent());
        int x = textX;
        for (char ch : text.toCharArray()) {
            String[] g = FONT.get(ch);
            drawGlyph(img, g, x, 5, p.shadow(), null);
            if (ch == 'É') drawGlyph(img, new String[]{"...##", "..##."}, x, 2, p.shadow(), null);
            x += g[0].length() + 2;
        }
        return img;
    }

    static void drawGlyph(BufferedImage img, String[] glyph, int x0, int y0, Color shadow, Color accent) {
        for (int pass = 0; pass < 2; pass++) {
            for (int y = 0; y < glyph.length; y++)
                for (int x = 0; x < glyph[y].length(); x++) {
                    char ch = glyph[y].charAt(x);
                    if (ch == '.') continue;
                    if (pass == 0) {
                        int px = x0 + x + 1, py = y0 + y + 1;
                        if (px < img.getWidth() - 1 && py < img.getHeight() - 1) img.setRGB(px, py, shadow.getRGB());
                    } else {
                        img.setRGB(x0 + x, y0 + y, (ch == 'x' && accent != null ? accent : Color.WHITE).getRGB());
                    }
                }
        }
    }

    // ───────────── Emojis 18x18 (dessin vectoriel sans anticrénelage + contour automatique) ─────────────
    interface Painter { void paint(Graphics2D g); }

    static BufferedImage emoji(Color outline, Painter painter) {
        BufferedImage img = new BufferedImage(18, 18, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        painter.paint(g);
        g.dispose();
        BufferedImage out = new BufferedImage(18, 18, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 18; y++)
            for (int x = 0; x < 18; x++) {
                int argb = img.getRGB(x, y);
                if ((argb >>> 24) != 0) { out.setRGB(x, y, argb); continue; }
                if (outline != null && (opaque(img, x - 1, y) || opaque(img, x + 1, y) || opaque(img, x, y - 1) || opaque(img, x, y + 1)))
                    out.setRGB(x, y, outline.getRGB());
            }
        return out;
    }

    static boolean opaque(BufferedImage img, int x, int y) {
        return x >= 0 && y >= 0 && x < 18 && y < 18 && (img.getRGB(x, y) >>> 24) != 0;
    }

    static final Color FACE = c(0xffcf33), FACE_SHADE = c(0xf0a500), FACE_LIGHT = c(0xffe788), FACE_OUT = c(0x7a4e00), FEAT = c(0x4a2a00);

    static void face(Graphics2D g, Color fill, Color shade, Color light) {
        g.setColor(shade); g.fillOval(1, 1, 16, 16);
        g.setColor(fill); g.fillOval(1, 1, 15, 15);
        g.setColor(light); g.fillRect(4, 3, 3, 1); g.fillRect(3, 4, 1, 2);
    }

    static Shape star(double cx, double cy, double r1, double r2) {
        Path2D p = new Path2D.Double();
        for (int i = 0; i < 10; i++) {
            double r = i % 2 == 0 ? r1 : r2, a = -Math.PI / 2 + i * Math.PI / 5;
            double x = cx + r * Math.cos(a), y = cy + r * Math.sin(a);
            if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
        }
        p.closePath();
        return p;
    }

    static void px(Graphics2D g, Color col, int... xy) {
        g.setColor(col);
        for (int i = 0; i < xy.length; i += 2) g.fillRect(xy[i], xy[i + 1], 1, 1);
    }

    static LinkedHashMap<String, BufferedImage> emojis() {
        LinkedHashMap<String, BufferedImage> m = new LinkedHashMap<>();
        Color tear = c(0x4fc3ff), tearDark = c(0x2a8fd6), red = c(0xe8333a), white = Color.WHITE, black = c(0x1a1a1a);
        m.put("smile", emoji(FACE_OUT, g -> {
            face(g, FACE, FACE_SHADE, FACE_LIGHT);
            g.setColor(FEAT); g.fillRect(5, 5, 2, 4); g.fillRect(11, 5, 2, 4);
            g.fillArc(4, 7, 10, 8, 180, 180);
            g.setColor(white); g.fillRect(5, 11, 8, 1);
        }));
        m.put("joy", emoji(FACE_OUT, g -> {
            face(g, FACE, FACE_SHADE, FACE_LIGHT);
            g.setColor(FEAT);
            g.drawLine(4, 7, 5, 5); g.drawLine(6, 5, 7, 7);
            g.drawLine(10, 7, 11, 5); g.drawLine(12, 5, 13, 7);
            g.fillArc(4, 7, 10, 9, 180, 180);
            g.setColor(white); g.fillRect(5, 11, 8, 1);
            g.setColor(c(0xff6b81)); g.fillRect(7, 14, 4, 1);
            g.setColor(tear); g.fillRect(0, 7, 3, 3); g.fillRect(15, 7, 3, 3);
            g.setColor(tearDark); g.fillRect(0, 9, 2, 1); g.fillRect(16, 9, 2, 1);
        }));
        m.put("sob", emoji(FACE_OUT, g -> {
            face(g, FACE, FACE_SHADE, FACE_LIGHT);
            g.setColor(FEAT); g.drawLine(4, 6, 7, 7); g.drawLine(10, 7, 13, 6);
            g.fillArc(6, 11, 6, 7, 0, 180);
            g.setColor(tear); g.fillRect(4, 8, 3, 9); g.fillRect(11, 8, 3, 9);
            g.setColor(tearDark); g.fillRect(6, 8, 1, 9); g.fillRect(13, 8, 1, 9);
        }));
        m.put("heart_eyes", emoji(FACE_OUT, g -> {
            face(g, FACE, FACE_SHADE, FACE_LIGHT);
            for (int ox : new int[]{3, 10}) {
                g.setColor(red);
                g.fillRect(ox, 5, 2, 2); g.fillRect(ox + 3, 5, 2, 2); g.fillRect(ox, 6, 5, 2); g.fillRect(ox + 1, 8, 3, 1); g.fillRect(ox + 2, 9, 1, 1);
                px(g, c(0xff9aa8), ox, 5);
            }
            g.setColor(FEAT); g.fillArc(5, 9, 8, 6, 180, 180);
        }));
        m.put("sunglasses", emoji(FACE_OUT, g -> {
            face(g, FACE, FACE_SHADE, FACE_LIGHT);
            g.setColor(black); g.fillRect(2, 5, 14, 2); g.fillRoundRect(3, 5, 6, 5, 3, 3); g.fillRoundRect(10, 5, 6, 5, 3, 3);
            px(g, white, 4, 6, 5, 6, 11, 6, 12, 6);
            g.setColor(FEAT); g.drawLine(7, 13, 11, 13); g.drawLine(12, 12, 12, 12);
        }));
        m.put("angry", emoji(c(0x7a1608), g -> {
            face(g, c(0xff6a4d), c(0xd94a30), c(0xff9a80));
            g.setColor(FEAT); g.drawLine(3, 5, 7, 7); g.drawLine(14, 5, 10, 7);
            g.fillRect(5, 8, 2, 2); g.fillRect(11, 8, 2, 2);
            g.fillArc(5, 12, 8, 6, 0, 180);
        }));
        m.put("skull", emoji(c(0x5e5e66), g -> {
            g.setColor(c(0xe6e6ea)); g.fillOval(1, 1, 16, 13); g.fillRect(4, 11, 10, 5);
            g.setColor(white); g.fillOval(1, 1, 15, 12);
            g.setColor(black); g.fillOval(3, 5, 5, 5); g.fillOval(10, 5, 5, 5); g.fillRect(8, 10, 2, 2);
            g.setColor(c(0x9a9aa2)); g.drawLine(7, 13, 7, 15); g.drawLine(10, 13, 10, 15);
        }));
        m.put("fire", emoji(c(0x8a1c00), g -> {
            Path2D outer = new Path2D.Double();
            outer.moveTo(9, 0); outer.lineTo(12, 5); outer.lineTo(14, 3); outer.lineTo(16, 9); outer.lineTo(16, 13); outer.lineTo(13, 17);
            outer.lineTo(5, 17); outer.lineTo(2, 13); outer.lineTo(2, 8); outer.lineTo(5, 10); outer.lineTo(5, 5); outer.closePath();
            g.setColor(c(0xe8392a)); g.fill(outer);
            Path2D mid = new Path2D.Double();
            mid.moveTo(9, 5); mid.lineTo(12, 10); mid.lineTo(13, 13); mid.lineTo(11, 17); mid.lineTo(6, 17); mid.lineTo(4, 13); mid.lineTo(6, 10); mid.closePath();
            g.setColor(c(0xff8a1f)); g.fill(mid);
            g.setColor(c(0xffe14d)); g.fillOval(6, 11, 6, 7);
            g.setColor(c(0xfff6c0)); g.fillOval(8, 14, 2, 3);
        }));
        m.put("heart", emoji(c(0x6e0a18), g -> {
            g.setColor(red); g.fillOval(1, 2, 9, 9); g.fillOval(8, 2, 9, 9);
            g.fillPolygon(new int[]{1, 17, 9}, new int[]{7, 7, 16}, 3);
            g.setColor(c(0xb81e2a)); g.fillPolygon(new int[]{13, 16, 9}, new int[]{9, 8, 15}, 3);
            g.setColor(c(0xffb3bd)); g.fillRect(4, 4, 2, 1); g.fillRect(3, 5, 1, 2);
        }));
        m.put("thumbsup", emoji(FACE_OUT, g -> {
            g.setColor(FACE); g.fillRoundRect(7, 1, 5, 10, 4, 4); g.fillRoundRect(6, 8, 10, 9, 4, 4);
            g.setColor(c(0x3d7bd9)); g.fillRect(1, 8, 4, 9);
            g.setColor(c(0x2a5aa8)); g.fillRect(4, 8, 1, 9);
            g.setColor(FACE_SHADE); g.drawLine(10, 11, 15, 11); g.drawLine(10, 13, 15, 13); g.drawLine(10, 15, 14, 15);
            g.setColor(FACE_LIGHT); g.fillRect(8, 2, 1, 4);
        }));
        m.put("eyes", emoji(c(0x3a3a42), g -> {
            g.setColor(white); g.fillOval(1, 2, 7, 14); g.fillOval(10, 2, 7, 14);
            g.setColor(black); g.fillOval(1, 7, 4, 6); g.fillOval(10, 7, 4, 6);
            px(g, white, 2, 8, 11, 8);
        }));
        m.put("star", emoji(c(0x8a5200), g -> {
            g.setColor(c(0xffd23a)); g.fill(star(9, 9.6, 9, 4));
            g.setColor(c(0xf0a000)); g.fillPolygon(new int[]{9, 15, 12}, new int[]{11, 9, 16}, 3);
            g.setColor(c(0xfff3a0)); g.fillRect(8, 4, 1, 4);
        }));
        return m;
    }

    // ───────────── Aperçu ─────────────
    static Graphics2D g;
    static final Font SMALL = new Font("Segoe UI", Font.PLAIN, 20);
    static final Font LABEL = new Font("Segoe UI", Font.BOLD, 26);

    static void label(String s, int x, int y, Font f, Color col) { g.setFont(f); g.setColor(col); g.drawString(s, x, y); }

    static int mcText(String s, int x, int baseline, Color col, int sh, Font f) {
        g.setFont(f);
        g.setColor(new Color(col.getRed() / 4, col.getGreen() / 4, col.getBlue() / 4));
        g.drawString(s, x + sh, baseline + sh);
        g.setColor(col);
        g.drawString(s, x, baseline);
        return g.getFontMetrics().stringWidth(s);
    }

    static int img(BufferedImage im, int x, int y, int scale) {
        g.drawImage(im, x, y, im.getWidth() * scale, im.getHeight() * scale, null);
        return im.getWidth() * scale;
    }

    static BufferedImage head(int skin, int hair, int eyes) {
        BufferedImage h = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) h.setRGB(x, y, 0xff000000 | (y < 2 || (x == 0 || x == 7) && y < 4 ? hair : skin));
        h.setRGB(2, 4, 0xffffffff); h.setRGB(3, 4, 0xff000000 | eyes); h.setRGB(5, 4, 0xff000000 | eyes); h.setRGB(6, 4, 0xffffffff);
        h.setRGB(3, 6, 0xff7a4a3a); h.setRGB(4, 6, 0xff7a4a3a);
        return h;
    }

    // ───────────── Pack de ressources ─────────────
    // Ces caractères DOIVENT correspondre à fr.slipers.xsmp.rank.Rank et fr.slipers.xsmp.chat.Emojis
    // Tags de rang (11 px de haut, voir tools/design/rank-tags) : l'ordre et les caractères suivent fr.slipers.xsmp.rank.Rank
    static final Map<String, Character> RANK_TAGS = new LinkedHashMap<>();
    static {
        RANK_TAGS.put("admin", '');
        RANK_TAGS.put("matheux", '');
        RANK_TAGS.put("modo", '');
        RANK_TAGS.put("prepa", '');
        RANK_TAGS.put("minorant", '');
        RANK_TAGS.put("void", '');
    }
    static final char SPACE_CHAR = '';
    static final int EMOJI_BASE = 0xE100;

    static String esc(char ch) {
        return String.format("\\u%04x", (int) ch);
    }

    static void writePack(File root, Map<String, BufferedImage> emo) throws Exception {
        File pack = new File(root, "src/main/resources/pack");
        File tex = new File(pack, "assets/xsmp/textures/font");
        new File(tex, "badge").mkdirs();
        new File(tex, "emoji").mkdirs();
        new File(pack, "assets/xsmp/font").mkdirs();
        StringBuilder json = new StringBuilder("{\n  \"providers\": [\n");
        json.append("    {\"type\": \"space\", \"advances\": {\"").append(esc(SPACE_CHAR)).append("\": 2}}");
        // Tags de rang : dessinés avec tools.lamico.net/rank-gen puis retouchés (tools/design/rank-tags), pas générés ici.
        for (var e : RANK_TAGS.entrySet()) {
            json.append(",\n    {\"type\": \"bitmap\", \"file\": \"xsmp:font/badge/").append(e.getKey())
                    .append(".png\", \"height\": 11, \"ascent\": 8, \"chars\": [\"").append(esc(e.getValue())).append("\"]}");
        }
        int index = 0;
        for (var e : emo.entrySet()) {
            ImageIO.write(e.getValue(), "png", new File(tex, "emoji/" + e.getKey() + ".png"));
            json.append(",\n    {\"type\": \"bitmap\", \"file\": \"xsmp:font/emoji/").append(e.getKey())
                    .append(".png\", \"height\": 9, \"ascent\": 8, \"chars\": [\"").append(esc((char) (EMOJI_BASE + index++))).append("\"]}");
        }
        json.append("\n  ]\n}\n");
        java.nio.file.Files.writeString(new File(pack, "assets/xsmp/font/icons.json").toPath(), json.toString());
        java.nio.file.Files.writeString(new File(pack, "pack.mcmeta").toPath(), """
                {
                  "pack": {
                    "description": {"text": "XSMP · badges de rang et emojis", "color": "gold"},
                    "min_format": 69,
                    "max_format": 127
                  }
                }
                """);
        // Icône du pack : couronne sur fond doré
        BufferedImage icon = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D ig = icon.createGraphics();
        ig.setPaint(new GradientPaint(0, 0, GOLD.top(), 0, 64, GOLD.bottom()));
        ig.fillRoundRect(0, 0, 64, 64, 16, 16);
        ig.setColor(GOLD.border());
        ig.setStroke(new BasicStroke(3));
        ig.drawRoundRect(1, 1, 61, 61, 16, 16);
        for (int y = 0; y < CROWN.length; y++)
            for (int x = 0; x < CROWN[y].length(); x++) {
                char ch = CROWN[y].charAt(x);
                if (ch == '.') continue;
                ig.setColor(GOLD.shadow()); ig.fillRect(5 + x * 6 + 3, 10 + y * 6 + 3, 6, 6);
            }
        for (int y = 0; y < CROWN.length; y++)
            for (int x = 0; x < CROWN[y].length(); x++) {
                char ch = CROWN[y].charAt(x);
                if (ch == '.') continue;
                ig.setColor(ch == 'x' ? GOLD.accent() : Color.WHITE); ig.fillRect(5 + x * 6, 10 + y * 6, 6, 6);
            }
        ig.dispose();
        ImageIO.write(icon, "png", new File(pack, "pack.png"));
    }

    public static void main(String[] args) throws Exception {
        File root = new File(args.length > 0 ? args[0] : ".");
        File out = new File(root, "design");
        new File(out, "badges").mkdirs();
        new File(out, "emojis").mkdirs();

        Palette[] pals = {GRAY, RED, GOLD, PURPLE, AQUA};
        String[][] icons = {HOURGLASS, STAR, CROWN, SKULL, DIAMOND};
        String[] ids = {"preparationnaire", "majorant", "maire", "minorant", "mvp"};
        String[] full = {"PRÉPARATIONNAIRE", "MAJORANT", "MAIRE", "MINORANT", "MVP"};
        String[] shortN = {"PRÉPA", "MAJORANT", "MAIRE", "MINORANT", "MVP"};

        BufferedImage[] a = new BufferedImage[ids.length], b = new BufferedImage[ids.length], fixed = new BufferedImage[ids.length];
        int fixedW = 0;
        for (int i = 0; i < ids.length; i++) fixedW = Math.max(fixedW, badge(shortN[i], pals[i], icons[i], 0).getWidth());
        for (int i = 0; i < ids.length; i++) {
            a[i] = badge(full[i], pals[i], null, 0);
            b[i] = badge(full[i], pals[i], icons[i], 0);
            fixed[i] = badge(shortN[i], pals[i], icons[i], fixedW);
            ImageIO.write(a[i], "png", new File(out, "badges/" + ids[i] + "_A.png"));
            ImageIO.write(b[i], "png", new File(out, "badges/" + ids[i] + "_B.png"));
            ImageIO.write(fixed[i], "png", new File(out, "badges/" + ids[i] + "_fixe.png"));
        }
        LinkedHashMap<String, BufferedImage> emo = emojis();
        for (var e : emo.entrySet()) ImageIO.write(e.getValue(), "png", new File(out, "emojis/" + e.getKey() + ".png"));
        writePack(root, emo);

        int W = 1800, Hh = 1960;
        BufferedImage canvas = new BufferedImage(W, Hh, BufferedImage.TYPE_INT_ARGB);
        g = canvas.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(c(0x18191d));
        g.fillRect(0, 0, W, Hh);

        Color gold = c(0xffd23f), muted = c(0x9a9aa5);
        label("XSMP — Badges de rang (proposition HD)", 40, 60, new Font("Segoe UI", Font.BOLD, 36), Color.WHITE);
        label("Textures 2× plus fines que la grille Minecraft (18 px affichés sur 9). Agrandies ici ×3.", 40, 95, SMALL, muted);

        int y = 150;
        label("Style A · Classique", 40, y, LABEL, gold);
        y += 22;
        int x = 40;
        for (BufferedImage im : a) x += img(im, x, y, 3) + 36;

        y += 110;
        label("Style B · Avec icône (sablier, étoile, couronne)", 40, y, LABEL, gold);
        y += 22;
        x = 40;
        for (BufferedImage im : b) x += img(im, x, y, 3) + 36;

        y += 110;
        label("Style C · Avec icône, largeur identique, « PRÉPA » en court (noms alignés comme sur ton screen)", 40, y, LABEL, gold);
        y += 22;
        x = 40;
        for (BufferedImage im : fixed) x += img(im, x, y, 3) + 36;

        // ── Aperçu en jeu ──
        y += 115;
        label("Aperçu en jeu (échelle d'interface 4)", 40, y, LABEL, gold);
        y += 22;
        int S = 2;           // 1 texel = 2 px écran (GUI ×4)
        int line = 9 * 4;    // hauteur d'une ligne
        Font mc = new Font("Segoe UI Semibold", Font.PLAIN, 32);
        g.setPaint(new GradientPaint(0, y, c(0x6fa8e8), 0, y + 700, c(0x3d6b45)));
        g.fillRect(40, y, W - 80, 820);

        String[] players = {"Kiwi_", "Slipers", "Nova", "Bob", "Luna"};
        BufferedImage[] heads = {head(0xc98f6b, 0x3b2414, 0x2b5fd9), head(0xe0b08a, 0x8a5a2b, 0x2f8f3a), head(0xb5785a, 0x1e1e1e, 0x5a3a1e), head(0xd9a37e, 0xd8c060, 0x6a3fa0), head(0xf0c8a0, 0xf2f2f2, 0x1aa6b8)};
        int[] order = {1, 2, 4, 0, 3};
        BufferedImage[][] tabSets = {fixed, b};
        String[] tabLabels = {"Tab list · style C (recommandé)", "Tab list · style B"};
        for (int t = 0; t < 2; t++) {
            int tabX = 70 + t * 820, tabY = y + 30;
            g.setColor(new Color(0, 0, 0, 110));
            g.fillRect(tabX, tabY, 700, order.length * (line + 4) + 16);
            for (int r = 0; r < order.length; r++) {
                int i = order[r];
                int ry = tabY + 8 + r * (line + 4);
                img(heads[i], tabX + 8, ry + 2, 4);
                int bx = tabX + 8 + 32 + 10;
                bx += img(tabSets[t][i], bx, ry, S) + 4 * 3;
                mcText(players[i], bx, ry + 29, pals[i].name(), 3, mc);
            }
            label(tabLabels[t], tabX, tabY + order.length * (line + 4) + 50, SMALL, Color.WHITE);
        }

        // Nametag
        int ntY = y + 300;
        g.setFont(mc);
        int nameW = g.getFontMetrics().stringWidth("Slipers");
        int boxW = fixed[1].getWidth() * S + 12 + nameW + 20;
        int ntX = 1250;
        g.setColor(new Color(0, 0, 0, 70));
        g.fillRect(ntX, ntY, boxW, line + 8);
        int bx = ntX + 10;
        bx += img(fixed[1], bx, ntY + 4, S) + 12;
        mcText("Slipers", bx, ntY + 4 + 29, pals[1].name(), 3, mc);
        int pxX = ntX + boxW / 2 - 32;
        g.setColor(c(0xe0b08a)); g.fillRect(pxX + 12, ntY + 64, 40, 40);
        g.setColor(c(0x8a5a2b)); g.fillRect(pxX + 12, ntY + 64, 40, 10);
        g.setColor(c(0x2f6fbf)); g.fillRect(pxX, ntY + 104, 64, 60);
        g.setColor(c(0x2b2b55)); g.fillRect(pxX + 12, ntY + 164, 40, 60);
        label("Nametag au-dessus de la tête", ntX, ntY + 260, SMALL, Color.WHITE);

        // Chat
        int chY = y + 520;
        g.setColor(new Color(0, 0, 0, 120));
        g.fillRect(70, chY, 1000, 5 * (line + 4) + 16);
        String[][] lines = {
                {"1", "Slipers", "Le serveur ferme dans 1h ", "fire"},
                {"2", "Nova", "Réunion à la mairie ce soir ", "star"},
                {"0", "Kiwi_", "J'ai encore perdu mon stuff ", "sob"},
                {"3", "Bob", "Encore mort dans la lave ", "skull"},
                {"4", "Luna", "GG à tous pour le dragon ", "star"}};
        for (int r = 0; r < lines.length; r++) {
            int i = Integer.parseInt(lines[r][0]);
            int ly = chY + 8 + r * (line + 4);
            int lx = 80;
            lx += img(fixed[i], lx, ly, S) + 12;
            lx += mcText(lines[r][1], lx, ly + 29, pals[i].name(), 3, mc);
            lx += mcText(" » ", lx, ly + 29, c(0x777777), 3, mc);
            lx += mcText(lines[r][2], lx, ly + 29, Color.WHITE, 3, mc);
            img(emo.get(lines[r][3]), lx, ly, S);
        }
        label("Chat : badge + pseudo couleur du rang + emojis", 70, chY + 5 * (line + 4) + 50, SMALL, Color.WHITE);

        // ── Emojis ──
        y += 880;
        label("Emojis du chat (tape :nom: dans un message) — 18×18", 40, y, LABEL, gold);
        y += 28;
        int col = 0;
        for (var e : emo.entrySet()) {
            int ex = 40 + (col % 6) * 236, ey = y + (col / 6) * 170;
            g.setColor(c(0x26272d));
            g.fillRoundRect(ex, ey, 216, 150, 16, 16);
            img(e.getValue(), ex + 108 - 45, ey + 14, 5);
            String n = ":" + e.getKey() + ":";
            label(n, ex + 108 - g.getFontMetrics(SMALL).stringWidth(n) / 2, ey + 136, SMALL, c(0xcfcfd6));
            col++;
        }
        g.dispose();
        ImageIO.write(canvas, "png", new File(out, "apercu-rangs.png"));
        System.out.println("OK");
    }
}
