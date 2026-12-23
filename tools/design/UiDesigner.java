import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/**
 * Le kit « Holo » des menus plein écran : cadres de verre à coins coupés, boutons, cartes, icônes, anneaux et deux polices
 * anguleuses. Tout devient des caractères du pack ({@code xsmp:ui}, {@code xsmp:tech}, {@code xsmp:titre}) : une image ne
 * coûte qu'un seul texte affiché. {@code ui.json} dit au plugin quels caractères dessinent quoi (voir gui/Holo).
 * <p>
 * 256 points d'image par unité de menu ; un pixel de police en fait 8. Ce qui est blanc prend la couleur du texte.
 * Usage, depuis la racine du projet : java -Dfile.encoding=UTF-8 tools/design/UiDesigner.java . [aperçu.png]
 */
public class UiDesigner {

    static final int SS = 4;
    static final Color WHITE = Color.WHITE;
    static final int PINK = 0xff5c9e, ICE = 0x9edcff, NAVY = 0x0b1020;

    interface Painter { void paint(Graphics2D g); }

    // ───────────────────────────── Dessin ─────────────────────────────

    static BufferedImage paint(int w, int h, Painter p) {
        BufferedImage big = new BufferedImage(w * SS, h * SS, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = big.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.scale(SS, SS);
        p.paint(g);
        g.dispose();
        return shrink(big, SS);
    }

    static BufferedImage shrink(BufferedImage b, int k) {
        int w = b.getWidth() / k, h = b.getHeight() / k;
        BufferedImage o = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            long a = 0, r = 0, gr = 0, bl = 0;
            for (int j = 0; j < k; j++) for (int i = 0; i < k; i++) {
                int p = b.getRGB(x * k + i, y * k + j), al = p >>> 24;
                a += al;
                r += (long) (p >> 16 & 255) * al;
                gr += (long) (p >> 8 & 255) * al;
                bl += (long) (p & 255) * al;
            }
            if (a == 0) continue;
            int al = (int) Math.round(a / (double) (k * k));
            o.setRGB(x, y, al << 24 | (int) (r / a) << 16 | (int) (gr / a) << 8 | (int) (bl / a));
        }
        return o;
    }

    /** Copie floue (halo), d'opacité multipliée par {@code gain}. */
    static BufferedImage blur(BufferedImage s, double radius, double gain) {
        int w = s.getWidth(), h = s.getHeight();
        float[][] c = new float[4][w * h];
        for (int i = 0; i < w * h; i++) {
            int p = s.getRGB(i % w, i / w);
            float a = (p >>> 24) / 255f;
            c[0][i] = a;
            c[1][i] = (p >> 16 & 255) * a;
            c[2][i] = (p >> 8 & 255) * a;
            c[3][i] = (p & 255) * a;
        }
        int r = Math.max(1, (int) Math.round(radius / 1.7));
        for (float[] ch : c) for (int n = 0; n < 3; n++) {
            box(ch, w, h, r, true);
            box(ch, w, h, r, false);
        }
        BufferedImage o = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < w * h; i++) {
            float a = c[0][i];
            if (a < 0.002f) continue;
            int al = (int) Math.min(255, Math.round(a * gain * 255));
            o.setRGB(i % w, i / w, al << 24 | clamp(c[1][i] / a) << 16 | clamp(c[2][i] / a) << 8 | clamp(c[3][i] / a));
        }
        return o;
    }

    static int clamp(double v) { return (int) Math.max(0, Math.min(255, Math.round(v))); }

    static void box(float[] v, int w, int h, int r, boolean across) {
        int n = across ? w : h, lines = across ? h : w, step = across ? 1 : w;
        float[] t = new float[n];
        for (int l = 0; l < lines; l++) {
            int o = across ? l * w : l;
            float sum = 0;
            for (int i = -r; i <= r; i++) if (i >= 0 && i < n) sum += v[o + i * step];
            for (int i = 0; i < n; i++) {
                t[i] = sum / (2 * r + 1);
                if (i - r >= 0) sum -= v[o + (i - r) * step];
                if (i + r + 1 < n) sum += v[o + (i + r + 1) * step];
            }
            for (int i = 0; i < n; i++) v[o + i * step] = t[i];
        }
    }

    static BufferedImage over(BufferedImage... layers) {
        BufferedImage o = new BufferedImage(layers[0].getWidth(), layers[0].getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = o.createGraphics();
        for (BufferedImage l : layers) g.drawImage(l, 0, 0, null);
        g.dispose();
        return o;
    }

    static Color c(int rgb, double alpha) { return new Color(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, clamp(alpha * 255)); }

    static Color w(double alpha) { return c(0xffffff, alpha); }

    /** Rectangle à coins coupés (haut gauche, haut droit, bas droit, bas gauche). */
    static Path2D cut(double x, double y, double w, double h, double tl, double tr, double br, double bl) {
        Path2D p = new Path2D.Double();
        p.moveTo(x + tl, y);
        p.lineTo(x + w - tr, y);
        p.lineTo(x + w, y + tr);
        p.lineTo(x + w, y + h - br);
        p.lineTo(x + w - br, y + h);
        p.lineTo(x + bl, y + h);
        p.lineTo(x, y + h - bl);
        p.lineTo(x, y + tl);
        p.closePath();
        return p;
    }

    static Path2D poly(double... v) {
        Path2D p = new Path2D.Double();
        p.moveTo(v[0], v[1]);
        for (int i = 2; i < v.length; i += 2) p.lineTo(v[i], v[i + 1]);
        return p;
    }

    static void line(Graphics2D g, double width, Color c, Shape s) {
        g.setColor(c);
        g.setStroke(new BasicStroke((float) width, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 6));
        g.draw(s);
    }

    /** Nid d'abeilles, plus ou moins visible selon la hauteur ({@code top} en haut, {@code bottom} en bas). */
    static void hexes(Graphics2D g, int w, int h, double r, double top, double bottom) {
        double dx = r * Math.sqrt(3), dy = r * 1.5;
        for (int j = -1; j * dy < h + r; j++) for (int i = -1; i * dx < w + dx; i++) {
            double cx = i * dx + (j & 1) * dx / 2, cy = j * dy;
            Path2D p = new Path2D.Double();
            for (int k = 0; k < 6; k++) {
                double a = Math.toRadians(60 * k - 90), px = cx + (r - 0.7) * Math.cos(a), py = cy + (r - 0.7) * Math.sin(a);
                if (k == 0) p.moveTo(px, py);
                else p.lineTo(px, py);
            }
            p.closePath();
            double f = Math.max(0, Math.min(1, cy / h));
            // Quelques cases plus claires, toujours les mêmes
            int seed = Math.floorMod(i * 73856093 ^ j * 19349663, 11);
            double a = top + (bottom - top) * f;
            if (seed == 0) {
                g.setColor(w(a * 0.8));
                g.fill(p);
            }
            line(g, 0.6, w(a), p);
        }
    }

    // ───────────────────────────── Caractères ─────────────────────────────

    record Cell(int code, BufferedImage img, int from) {}

    /** Les caractères de {@code xsmp:ui}, par taille de case et hauteur sur la ligne : une image du pack chacun. */
    static final Map<String, List<Cell>> CELLS = new LinkedHashMap<>();
    static int next = 0xE000;

    static int cell(BufferedImage img, int down) {
        int w = img.getWidth(), h = img.getHeight();
        if (w % 8 != 0 || h % 8 != 0 || w > 256 || h > 256) throw new IllegalArgumentException(w + "x" + h);
        // Le jeu mesure un caractère à sa dernière colonne non vide : un point invisible la garde
        boolean empty = true;
        for (int y = 0; y < h && empty; y++) empty = img.getRGB(w - 1, y) >>> 24 == 0;
        if (empty) img.setRGB(w - 1, 0, 0x01ffffff);
        int code = next++;
        if (code >= 0xF800) throw new IllegalStateException("trop de caractères");
        // Le jeu refuse toute la police si un caractère monte plus haut que sa propre case : du vide complète la case, en bas
        int asc = 7 - down / 8, tall = Math.max(h, asc * 8);
        if (tall > h) {
            BufferedImage t = new BufferedImage(w, tall, BufferedImage.TYPE_INT_ARGB);
            t.createGraphics().drawImage(img, 0, 0, null);
            img = t;
        }
        CELLS.computeIfAbsent(w + "x" + tall + "x" + asc, k -> new ArrayList<>()).add(new Cell(code, img, down));
        return code;
    }

    /** Recule de {@code px} pixels de police. */
    static String back(int px) {
        StringBuilder s = new StringBuilder();
        for (int k = 7; k >= 0; k--) if ((px >> k & 1) != 0) s.append((char) (0xF800 + k));
        return s.toString();
    }

    static int up8(int v) { return (v + 7) / 8 * 8; }

    static final StringBuilder SPRITES = new StringBuilder();
    static final StringBuilder BARS = new StringBuilder();
    static final List<Object[]> SHEET = new ArrayList<>();

    /** Une image quelconque : découpée en cases, écrite avec les caractères qui la redessinent. */
    static void sprite(String name, BufferedImage src) {
        int w = up8(src.getWidth()), h = up8(src.getHeight());
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        img.createGraphics().drawImage(src, (w - src.getWidth()) / 2, (h - src.getHeight()) / 2, null);
        int cw = up8((int) Math.ceil(w / Math.ceil(w / 256.0))), ch = up8((int) Math.ceil(h / Math.ceil(h / 256.0)));
        StringBuilder s = new StringBuilder();
        for (int y = 0; y < h; y += ch) {
            if (y > 0) s.append(back(w / 8));
            for (int x = 0; x < w; x += cw) {
                int tw = Math.min(cw, w - x), th = Math.min(ch, h - y);
                BufferedImage t = new BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB);
                t.createGraphics().drawImage(img, -x, -y, null);
                s.append((char) cell(t, y)).append(back(1));
            }
        }
        if (!SPRITES.isEmpty()) SPRITES.append(",\n");
        SPRITES.append("    \"").append(name).append("\": [").append(w).append(", ").append(h).append(", \"").append(esc(s.toString())).append("\"]");
        SHEET.add(new Object[]{name, img});
    }

    static String esc(String s) {
        StringBuilder o = new StringBuilder();
        for (char ch : s.toCharArray()) o.append(ch == '"' || ch == '\\' ? "\\" + ch : ch < 127 ? "" + ch : String.format("\\u%04x", (int) ch));
        return o.toString();
    }

    /**
     * Une bande de hauteur fixe et de largeur libre : deux bouts, et des milieux de 1, 2, 4… 32 pixels. Le fond et le trait
     * sont séparés (chacun sa couleur). {@code pad} : marge du halo, en haut et en bas.
     */
    static void bar(String name, int h, int cap, int pad, java.util.function.BiConsumer<Graphics2D, Integer> fill, java.util.function.BiConsumer<Graphics2D, Integer> edge) {
        int wide = cap * 2 + 256;
        StringBuilder s = new StringBuilder();
        for (int layer = 0; layer < 2; layer++) {
            var p = layer == 0 ? fill : edge;
            BufferedImage all = p == null ? new BufferedImage(wide, h, BufferedImage.TYPE_INT_ARGB) : paint(wide, h, g -> p.accept(g, wide));
            StringBuilder t = new StringBuilder();
            t.append((char) cell(part(all, 0, cap), 0)).append((char) cell(part(all, wide - cap, cap), 0));
            for (int k = 0; k < 6; k++) t.append((char) cell(part(all, cap, 8 << k), 0));
            s.append(layer == 0 ? "" : ", ").append('"').append(esc(t.toString())).append('"');
            if (layer == 0) SHEET.add(new Object[]{name, all});
            else SHEET.add(new Object[]{name + " trait", all});
        }
        if (!BARS.isEmpty()) BARS.append(",\n");
        BARS.append("    \"").append(name).append("\": [").append(h).append(", ").append(cap / 8).append(", ").append(pad).append(", ").append(s).append("]");
    }

    static BufferedImage part(BufferedImage i, int x, int w) {
        BufferedImage o = new BufferedImage(w, i.getHeight(), BufferedImage.TYPE_INT_ARGB);
        o.createGraphics().drawImage(i, -x, 0, null);
        return o;
    }

    // ───────────────────────────── Bandes : boutons, lignes, cadres ─────────────────────────────

    static void bars() {
        for (int h : new int[]{24, 32, 40, 48, 64}) {
            double k = h <= 24 ? 6 : h <= 32 ? 8 : 10;
            // Bouton ou ligne cliquable : verre, coins coupés, deux équerres
            bar("btn" + h, h, 16, 0, (g, w) -> {
                Shape s = cut(0, 0, w, h, k, 0, k, 0);
                g.setPaint(new GradientPaint(0, 0, c(0xffffff, 0.97), 0, h, c(0xb4b4b4, 0.97)));
                g.fill(s);
                g.clip(s);
                g.setColor(c(0x000000, 0.10));
                for (int y = 3; y < h; y += 4) g.fill(new Rectangle2D.Double(0, y, w, 1));
            }, (g, w) -> {
                line(g, 1, w(0.72), cut(0.5, 0.5, w - 1, h - 1, k, 0, k, 0));
                line(g, 2, w(1), poly(1, h * 0.62, 1, k + 0.4, k + 0.4, 1, 15, 1));
                line(g, 2, w(1), poly(w - 1, h * 0.38, w - 1, h - k - 0.4, w - k - 0.4, h - 1, w - 15, h - 1));
            });
            // Choisi : le trait est plein et doublé d'une lueur intérieure
            bar("sel" + h, h, 16, 0, (g, w) -> {
                Shape s = cut(0, 0, w, h, k, 0, k, 0);
                g.setPaint(new GradientPaint(0, 0, c(0xe0e0e0, 0.97), 0, h, c(0xffffff, 0.97)));
                g.fill(s);
            }, (g, w) -> {
                Shape s = cut(0, 0, w, h, k, 0, k, 0);
                Shape old = g.getClip();
                g.clip(s);
                for (int i = 1; i <= 6; i++) line(g, i * 2.2, w(0.07), cut(0.5, 0.5, w - 1, h - 1, k, 0, k, 0));
                g.setClip(old);
                line(g, 1.6, w(1), cut(0.8, 0.8, w - 1.6, h - 1.6, k, 0, k, 0));
            });
            // Une information (pas cliquable) : pas de cadre, un liseré à gauche et un trait dessous
            bar("info" + h, h, 16, 0, (g, w) -> {
                g.setPaint(new GradientPaint(0, 0, c(0xffffff, 0.80), 0, h, c(0xc8c8c8, 0.86)));
                g.fill(new Rectangle2D.Double(0, 0, w, h));
            }, (g, w) -> {
                g.setColor(w(1));
                g.fill(new Rectangle2D.Double(0, 0, 2, h));
                g.setColor(w(0.35));
                g.fill(new Rectangle2D.Double(2, h - 1, w - 2, 1));
            });
        }
        // Bouton principal : penché, plein, avec un second trait autour et un halo (posé sur le décor seulement)
        for (int h : new int[]{32, 40}) {
            int pad = 12, th = h + pad * 2, cap = 40;
            double t = h * 0.34;
            bar("main" + h, th, cap, pad, (g, w) -> {
                Shape s = poly(pad + t + 3, pad + 3, w - pad - 3, pad + 3, w - pad - t - 3, pad + h - 3, pad + 3, pad + h - 3);
                g.setPaint(new GradientPaint(0, pad, c(0xffffff, 1), 0, pad + h, c(0xc4c4c4, 1)));
                g.fill(s);
                g.clip(s);
                g.setColor(c(0xffffff, 0.35));
                g.fill(new Rectangle2D.Double(0, pad + 3, w, 1.4));
                g.setColor(c(0x000000, 0.16));
                for (int i = 0; i < 3; i++) {
                    double x = pad + 13 + i * 6;
                    g.fill(poly(x + t * 0.72, pad, x + t * 0.72 + 3, pad, x + 3 - t * 0.28, pad + h, x - t * 0.28, pad + h));
                }
            }, (g, w) -> {
                Path2D s = poly(pad + t, pad + 0.5, w - pad - 0.5, pad + 0.5, w - pad - t, pad + h - 0.5, pad + 0.5, pad + h - 0.5);
                s.closePath();
                Area out = new Area(new Rectangle2D.Double(0, 0, w, th));
                out.subtract(new Area(s));
                Shape old = g.getClip();
                g.clip(out);
                for (int i = 1; i <= 11; i++) line(g, i * 2, w(0.028 + 0.002 * (11 - i)), s);
                g.setClip(old);
                line(g, 1, w(0.95), s);
            });
        }
        // Grand cadre : le haut, une tranche étirée, le bas
        double k = 18;
        bar("cadreh", 32, 32, 0, (g, w) -> {
            g.setColor(c(0xffffff, 0.90));
            g.fill(cut(0, 0, w, 60, k, 0, 0, 0));
        }, (g, w) -> {
            Shape s = cut(0.5, 0.5, w - 1, 80, k, 0, 0, 0);
            line(g, 1, w(0.60), s);
            line(g, 2.4, w(1), poly(1.2, 32, 1.2, k + 0.5, k + 0.5, 1.2, 32, 1.2));
            line(g, 2.4, w(1), poly(w - 16, 1.2, w - 1.2, 1.2, w - 1.2, 16));
        });
        bar("cadrem", 8, 32, 0, (g, w) -> {
            g.setColor(c(0xffffff, 0.90));
            g.fill(new Rectangle2D.Double(0, 0, w, 8));
        }, (g, w) -> {
            g.setColor(w(0.60));
            g.fill(new Rectangle2D.Double(0, 0, 1, 8));
            g.fill(new Rectangle2D.Double(w - 1, 0, 1, 8));
        });
        bar("cadreb", 32, 32, 0, (g, w) -> {
            g.setColor(c(0xffffff, 0.90));
            g.fill(cut(0, -28, w, 60, 0, 0, k, 0));
        }, (g, w) -> {
            line(g, 1, w(0.60), cut(0.5, -48.5, w - 1, 80, 0, 0, k, 0));
            line(g, 2.4, w(1), poly(1.2, 16, 1.2, 30.8, 16, 30.8));
            line(g, 2.4, w(1), poly(w - 1.2, 0, w - 1.2, 31 - k, w - k - 0.5, 30.8, w - 32, 30.8));
        });
    }

    // ───────────────────────────── Images ─────────────────────────────

    /** Carte de verre ({@code w} × {@code h}, plus 12 de marge pour le halo), blanche : elle prend la couleur du texte. */
    static BufferedImage card(int w, int h, boolean on) {
        int m = 12;
        double k = 18;
        Shape s = cut(m + 0.5, m + 0.5, w - 1, h - 1, k, 0, k, 0);
        BufferedImage glass = paint(w + 2 * m, h + 2 * m, g -> {
            g.setPaint(new GradientPaint(0, m, c(on ? 0x2c3a58 : 0x161e33, 0.93), 0, m + h, c(0x0a0f1d, 0.95)));
            g.fill(s);
            g.clip(s);
            g.translate(m, m);
            hexes(g, w, h, 11, on ? 0.16 : 0.08, 0);
            g.setPaint(new GradientPaint(0, h * 0.55f, w(0), 0, h, w(on ? 0.26 : 0.10)));
            g.fill(new Rectangle2D.Double(0, 0, w, h));
            g.setColor(c(0x000000, 0.10));
            for (int y = 2; y < h; y += 4) g.fill(new Rectangle2D.Double(0, y, w, 1));
        });
        BufferedImage edge = paint(w + 2 * m, h + 2 * m, g -> {
            line(g, on ? 1.6 : 1, w(on ? 1 : 0.62), s);
            double x0 = m + 1.4, y0 = m + 1.4, x1 = m + w - 1.4, y1 = m + h - 1.4;
            double b = on ? 3.4 : 2.8;
            line(g, b, w(1), poly(x0, y0 + 40, x0, y0 + k - 0.6, x0 + k - 0.6, y0, x0 + 40, y0));
            line(g, b, w(1), poly(x1, y1 - 40, x1, y1 - k + 0.6, x1 - k + 0.6, y1, x1 - 40, y1));
            line(g, b, w(1), poly(x1 - 14, y0, x1, y0, x1, y0 + 14));
            line(g, b, w(1), poly(x0 + 14, y1, x0, y1, x0, y1 - 14));
            // Crans du bas
            g.setColor(w(0.85));
            for (int i = 0; i < 5; i++) g.fill(new Rectangle2D.Double(m + w / 2.0 - 14 + i * 6, m + h - 5, 4, 2));
        });
        return on ? over(outside(blur(edge, 9, 1.5), s), glass, blur(edge, 3, 0.55), edge) : over(glass, edge);
    }

    /** Ne garde que ce qui est hors de la forme. */
    static BufferedImage outside(BufferedImage i, Shape s) {
        int w = i.getWidth(), h = i.getHeight();
        BufferedImage mask = paint(w, h, g -> {
            g.setColor(WHITE);
            g.fill(s);
        });
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int p = i.getRGB(x, y);
            i.setRGB(x, y, (p & 0xffffff) | (p >>> 24) * (255 - (mask.getRGB(x, y) >>> 24)) / 255 << 24);
        }
        return i;
    }

    /** Le cadre d'une affiche (rien au milieu). */
    static BufferedImage posterFrame(int w, int h, boolean on) {
        int m = 14;
        double k = 24;
        Shape s = cut(m + 0.5, m + 0.5, w - 1, h - 1, k, 0, k, 0);
        BufferedImage edge = paint(w + 2 * m, h + 2 * m, g -> {
            line(g, on ? 2 : 1, w(on ? 1 : 0.65), s);
            double x0 = m + 1.6, y0 = m + 1.6, x1 = m + w - 1.6, y1 = m + h - 1.6, b = on ? 4 : 3;
            line(g, b, w(1), poly(x0, y0 + 62, x0, y0 + k - 0.6, x0 + k - 0.6, y0, x0 + 62, y0));
            line(g, b, w(1), poly(x1, y1 - 62, x1, y1 - k + 0.6, x1 - k + 0.6, y1, x1 - 62, y1));
            line(g, b, w(1), poly(x1 - 20, y0, x1, y0, x1, y0 + 20));
            line(g, b, w(1), poly(x0 + 20, y1, x0, y1, x0, y1 - 20));
            g.setColor(w(0.9));
            for (int i = 0; i < 4; i++) g.fill(poly(x1 - 34 - i * 7, y0 + 5, x1 - 30 - i * 7, y0 + 5, x1 - 34 - i * 7, y0 + 11, x1 - 38 - i * 7, y0 + 11));
            for (int i = 0; i < 6; i++) g.fill(new Rectangle2D.Double(x0 + 5, y1 - 40 - i * 7, 2, 4));
        });
        return on ? over(blur(edge, 10, 1.6), blur(edge, 3, 0.6), edge) : edge;
    }

    /** L'image d'un donjon ou d'une map : la photo du lieu, contrastée, avec ses lumières qui bavent et le bas assombri pour le texte. */
    static BufferedImage poster(File f, int w, int h, int accent) throws Exception {
        BufferedImage src = ImageIO.read(f);
        int k = src.getWidth() / w;
        return grade(expose(shrink(src.getSubimage(0, 0, w * k, Math.min(src.getHeight(), h * k)), k), f), accent, 24, 1);
    }

    /** Les lieux clairs (neige, sable, quartz) sont assombris d'abord : ils ne doivent pas éblouir comme une lumière. */
    static final Map<String, Double> EXPOSURE = Map.ofEntries(Map.entry("glacier", 0.62), Map.entry("temple", 0.62), Map.entry("station", 0.72), Map.entry("iles", 0.8), Map.entry("volcan", 0.78),
            Map.entry("neon", 1.12), Map.entry("canyon", 0.86), Map.entry("archipel", 0.86), Map.entry("glace", 0.6), Map.entry("colisee", 0.64), Map.entry("desert", 0.64), Map.entry("oasis", 0.64),
            Map.entry("end", 0.68), Map.entry("nether", 1.25), Map.entry("plaine", 0.8), Map.entry("mesa", 0.8), Map.entry("dojo", 0.8), Map.entry("aquatique", 0.76), Map.entry("champignons", 1.05));

    /** La photo d'une arène, en largeur : cartes du choix de la map, fiche d'un duel, compte à rebours. */
    static BufferedImage arena(File f, int w, int h, int accent) throws Exception {
        BufferedImage src = ImageIO.read(f);
        double k = Math.min(src.getWidth() / (double) w, src.getHeight() / (double) h);
        int cw = (int) (w * k), ch = (int) (h * k);
        return grade(expose(resize(src.getSubimage((src.getWidth() - cw) / 2, (src.getHeight() - ch) / 2, cw, ch), w, h), f), accent, 18, 0.96, 0.62);
    }

    /** Réduit à la taille voulue : chaque point est la moyenne de ce qu'il recouvre. */
    static BufferedImage resize(BufferedImage a, int w, int h) {
        BufferedImage o = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        double kx = a.getWidth() / (double) w, ky = a.getHeight() / (double) h;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            double r = 0, g = 0, b = 0, n = 0;
            for (int j = (int) (y * ky); j < Math.min(a.getHeight(), Math.ceil((y + 1) * ky)); j++) {
                double wy = Math.min(j + 1, (y + 1) * ky) - Math.max(j, y * ky);
                for (int i = (int) (x * kx); i < Math.min(a.getWidth(), Math.ceil((x + 1) * kx)); i++) {
                    double q = wy * (Math.min(i + 1, (x + 1) * kx) - Math.max(i, x * kx));
                    int p = a.getRGB(i, j);
                    r += (p >> 16 & 255) * q;
                    g += (p >> 8 & 255) * q;
                    b += (p & 255) * q;
                    n += q;
                }
            }
            o.setRGB(x, y, 255 << 24 | clamp(r / n) << 16 | clamp(g / n) << 8 | clamp(b / n));
        }
        return o;
    }

    /** Fond de verre d'une fiche : hexagones et lumière au milieu ; {@code beams} : deux lames qui se croisent, rose et bleue. Le bas est sombre. */
    static BufferedImage backdrop(int w, int h, double k, boolean beams, double from) {
        double cx = w / 2.0, cy = h * (beams ? 0.36 : 0.42);
        Shape s = cut(0.5, 0.5, w - 1, h - 1, k, 0, k, 0);
        BufferedImage base = paint(w, h, g -> {
            g.setPaint(new GradientPaint(0, 0, c(0x1c2745, 1), 0, h, c(0x0a0f1d, 1)));
            g.fill(s);
            g.clip(s);
            g.setPaint(new RadialGradientPaint(new Point2D.Double(cx, cy), w * 0.62f, new float[]{0, 0.5f, 1}, new Color[]{c(0x5a78b8, 0.75), c(0x33487a, 0.4), c(0x1c2745, 0)}));
            g.fill(new Rectangle2D.Double(0, 0, w, h));
            hexes(g, w, h, 13, 0.10, 0.10);
        });
        BufferedImage out = base;
        if (beams) {
            double x = w * 0.62, y = x * 0.72;
            BufferedImage wide = paint(w, h, g -> {
                g.clip(s);
                line(g, 26, c(PINK, 0.30), poly(cx - x, cy - y, cx + x, cy + y));
                line(g, 26, c(ICE, 0.30), poly(cx + x, cy - y, cx - x, cy + y));
            });
            BufferedImage thin = paint(w, h, g -> {
                g.clip(s);
                for (int i = -1; i <= 1; i += 2) {
                    line(g, 1.6, c(PINK, 0.95), poly(cx - x, cy - y + i * 13, cx + x, cy + y + i * 13));
                    line(g, 1.6, c(ICE, 0.95), poly(cx + x, cy - y + i * 13, cx - x, cy + y + i * 13));
                }
            });
            out = over(base, blur(wide, 8, 1.1), wide, blur(thin, 6, 1.4), thin);
        }
        BufferedImage o = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            double low = Math.max(0, Math.min(1, ((y + 0.5) / h - from) / 0.26));
            low = low * low * (3 - 2 * low) * 0.9;
            for (int x = 0; x < w; x++) {
                int p = out.getRGB(x, y), v = 0;
                for (int i = 16; i >= 0; i -= 8) v = v << 8 | clamp((p >> i & 255) * (1 - low) + (NAVY >> i & 255) * 0.85 * low);
                o.setRGB(x, y, base.getRGB(x, y) & 0xff000000 | v);
            }
        }
        return o;
    }

    /** Le radar de la file d'attente : sa grille, et la lumière qui balaye (elle tourne). */
    static void radar(int d) {
        double m = d / 2.0, r = m - 4;
        BufferedImage grid = paint(d, d, g -> {
            g.setPaint(new RadialGradientPaint(new Point2D.Double(m, m), (float) r, new float[]{0, 1}, new Color[]{w(0.16), w(0.04)}));
            g.fill(new Ellipse2D.Double(m - r, m - r, 2 * r, 2 * r));
            for (int i = 1; i <= 3; i++) {
                double q = r * i / 3;
                line(g, i == 3 ? 2 : 1, w(i == 3 ? 0.9 : 0.35), new Ellipse2D.Double(m - q, m - q, 2 * q, 2 * q));
            }
            line(g, 1, w(0.25), poly(m - r, m, m + r, m));
            line(g, 1, w(0.25), poly(m, m - r, m, m + r));
            for (int i = 0; i < 72; i++) {
                double a = Math.toRadians(i * 5), l = i % 18 == 0 ? 11 : i % 6 == 0 ? 7 : 4;
                line(g, i % 18 == 0 ? 2 : 1, w(i % 6 == 0 ? 0.9 : 0.5), new Line2D.Double(m + (r - 3) * Math.cos(a), m + (r - 3) * Math.sin(a), m + (r - 3 - l) * Math.cos(a), m + (r - 3 - l) * Math.sin(a)));
            }
        });
        sprite("radar", grid);
        BufferedImage sweep = new BufferedImage(d, d, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < d; y++) for (int x = 0; x < d; x++) {
            double dx = x + 0.5 - m, dy = y + 0.5 - m, q = Math.hypot(dx, dy);
            double a = Math.toDegrees(Math.atan2(dy, dx)) + 180, t = Math.max(0, 1 - a / 120);
            double v = Math.pow(t, 1.6) * 0.6 * Math.max(0, Math.min(1, r - 3 - q));
            // Le bord d'attaque, plus vif
            v = Math.max(v, a < 90 && Math.abs(dy) < 1.3 && dx < 0 && q < r - 3 ? 0.95 : 0);
            sweep.setRGB(x, y, clamp(v * 255) << 24 | 0xffffff);
        }
        sprite("radar_onde", sweep);
    }

    static BufferedImage expose(BufferedImage a, File f) {
        String n = f.getName().replace(".png", "");
        double k = EXPOSURE.getOrDefault(n.substring(n.indexOf('-') + 1), 1.0);
        if (k == 1) return a;
        BufferedImage o = new BufferedImage(a.getWidth(), a.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < a.getHeight(); y++) for (int x = 0; x < a.getWidth(); x++) {
            int p = a.getRGB(x, y);
            o.setRGB(x, y, p >>> 24 << 24 | clamp((p >> 16 & 255) * k) << 16 | clamp((p >> 8 & 255) * k) << 8 | clamp((p & 255) * k));
        }
        return o;
    }

    /** Plusieurs lieux en tranches penchées, séparées par des traits de néon. {@code shift} : quel morceau de chaque photo (−1 à 1). */
    static BufferedImage slices(File[] all, double[] shift, int w, int h, int accent) throws Exception {
        int n = all.length;
        double lean = 34, step = (w + lean) / n;
        BufferedImage a = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < n; i++) {
            BufferedImage src = ImageIO.read(all[i]);
            int k = Math.max(1, src.getHeight() / h);
            BufferedImage b = expose(shrink(src.getSubimage(0, 0, src.getWidth() / k * k, h * k), k), all[i]);
            double x0 = i * step, room = b.getWidth() - step - lean;
            Graphics2D g = a.createGraphics();
            g.clip(poly(x0, 0, x0 + step, 0, x0 + step - lean, h, x0 - lean, h));
            g.drawImage(b, (int) Math.round(x0 - lean - room / 2 * (1 + shift[i])), 0, null);
            g.dispose();
        }
        BufferedImage o = grade(a, accent, 24, 1);
        BufferedImage lines = paint(w, h, g -> {
            g.clip(cut(0.5, 0.5, w - 1, h - 1, 24, 0, 24, 0));
            for (int i = 1; i < n; i++) line(g, 2.2, w(1), poly(i * step, 0, i * step - lean, h));
        });
        // Les traits s'éteignent vers le bas, où le nom s'écrit
        for (BufferedImage l : new BufferedImage[]{lines}) {
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int p = l.getRGB(x, y);
                double keep = 1 - Math.max(0, Math.min(1, (y / (double) h - 0.5) / 0.22)) * 0.85;
                l.setRGB(x, y, clamp((p >>> 24) * keep) << 24 | p & 0xffffff);
            }
        }
        BufferedImage glow = paint(w, h, g -> {
            g.clip(cut(0.5, 0.5, w - 1, h - 1, 24, 0, 24, 0));
            for (int i = 1; i < n; i++) line(g, 5, c(accent, 0.9), poly(i * step, 0, i * step - lean * 0.6, h * 0.6));
        });
        BufferedImage halo = blur(glow, 9, 1.3), out = over(o, halo, lines);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) out.setRGB(x, y, Math.min(out.getRGB(x, y) >>> 24, o.getRGB(x, y) >>> 24) << 24 | out.getRGB(x, y) & 0xffffff);
        return out;
    }

    /** Contraste, halo des lumières, bords et bas assombris ({@code floor} : force du bas) ; coins coupés de {@code k}. */
    static BufferedImage grade(BufferedImage a, int accent, double k, double floor) {
        return grade(a, accent, k, floor, 0.56);
    }

    /** {@code from} : où le bas commence à s'assombrir (part de la hauteur). */
    static BufferedImage grade(BufferedImage a, int accent, double k, double floor, double from) {
        int w = a.getWidth(), h = a.getHeight();
        BufferedImage light = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB), out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        int ar = accent >> 16 & 255, ag = accent >> 8 & 255, ab = accent & 255;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int p = a.getRGB(x, y);
            double r = p >> 16 & 255, g = p >> 8 & 255, b = p & 255, lum = Math.max(r, Math.max(g, b));
            double t = Math.max(0, Math.min(1, (lum - 150) / 90));
            light.setRGB(x, y, clamp(t * 255) << 24 | (int) r << 16 | (int) g << 8 | (int) b);
        }
        BufferedImage near = blur(light, 5, 1), far = blur(light, 22, 1);
        BufferedImage mask = paint(w, h, g -> {
            g.setColor(WHITE);
            g.fill(cut(0.5, 0.5, w - 1, h - 1, k, 0, k, 0));
        });
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int p = a.getRGB(x, y);
            double[] v = {p >> 16 & 255, p >> 8 & 255, p & 255};
            double[] ac = {ar, ag, ab};
            int n = near.getRGB(x, y), q = far.getRGB(x, y);
            double fx = (x + 0.5) / w * 2 - 1, fy = (y + 0.5) / h;
            double vig = 1 - 0.42 * Math.pow(Math.abs(fx), 2.4) - 0.25 * Math.pow(1 - fy, 3);
            double low = Math.max(0, Math.min(1, (fy - from) / 0.26));
            low = low * low * (3 - 2 * low) * floor;
            int o = 0;
            for (int i = 0; i < 3; i++) {
                int s = 16 - 8 * i;
                double z = 255 * Math.pow(v[i] / 255, 0.78) * 1.12 + 6 + ac[i] * 0.05;
                z += (n >> s & 255) * (n >>> 24) / 255.0 * 0.55 + (q >> s & 255) * (q >>> 24) / 255.0 * 1.5;
                z *= vig;
                double dark = (NAVY >> s & 255) * 0.8 + ac[i] * 0.07;
                z = z * (1 - low * 0.93) + dark * low * 0.93;
                o = o << 8 | clamp(z);
            }
            out.setRGB(x, y, mask.getRGB(x, y) >>> 24 << 24 | o);
        }
        return out;
    }

    /** Anneau d'interface : cercles, graduations et arcs épais. */
    static BufferedImage ring(int d, int arcs, boolean ticks) {
        return paint(d, d, g -> {
            double m = d / 2.0, r = m - 3;
            line(g, 1, w(0.55), new Ellipse2D.Double(m - r, m - r, 2 * r, 2 * r));
            double r2 = r - d * 0.045;
            for (int i = 0; i < arcs; i++) line(g, d * 0.022, w(0.95), new Arc2D.Double(m - r2, m - r2, 2 * r2, 2 * r2, i * 360.0 / arcs + 12, 360.0 / arcs * 0.42, Arc2D.OPEN));
            double r3 = r - d * 0.10;
            if (ticks) for (int i = 0; i < 48; i++) {
                double a = Math.toRadians(i * 7.5), l = i % 4 == 0 ? d * 0.045 : d * 0.022;
                line(g, 1, w(i % 4 == 0 ? 0.8 : 0.4), new Line2D.Double(m + r3 * Math.cos(a), m + r3 * Math.sin(a), m + (r3 - l) * Math.cos(a), m + (r3 - l) * Math.sin(a)));
            }
            double r4 = r - d * 0.165;
            g.setColor(w(0.35));
            g.setStroke(new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 6, new float[]{5, 4}, 0));
            g.draw(new Ellipse2D.Double(m - r4, m - r4, 2 * r4, 2 * r4));
        });
    }

    /** Plaque en losange du carrousel : verre sombre, trait de couleur, halo si elle est choisie. */
    static BufferedImage plate(int d, boolean on) {
        int m = 14, s = d + 2 * m;
        double c = s / 2.0, r = d / 2.0;
        Path2D out = poly(c, c - r, c + r, c, c, c + r, c - r, c);
        out.closePath();
        double q = r - 9;
        Path2D in = poly(c, c - q, c + q, c, c, c + q, c - q, c);
        in.closePath();
        BufferedImage glass = paint(s, s, g -> {
            g.setPaint(new GradientPaint(0, (float) (c - r), c(on ? 0x3c4a6c : 0x1a2338, 0.96), 0, (float) (c + r), c(0x0b1020, 0.97)));
            g.fill(out);
            g.clip(in);
            hexes(g, s, s, 10, on ? 0.20 : 0.10, 0.02);
            g.setPaint(new RadialGradientPaint(new Point2D.Double(c, c), (float) r, new float[]{0, 1}, new Color[]{w(on ? 0.34 : 0.16), w(0)}));
            g.fill(in);
        });
        BufferedImage edge = paint(s, s, g -> {
            line(g, on ? 3 : 2, w(1), out);
            line(g, 1, w(0.5), in);
            for (int i = 0; i < 4; i++) {
                AffineTransform t = g.getTransform();
                g.rotate(i * Math.PI / 2, c, c);
                g.setColor(w(1));
                g.fill(poly(c, c - r - 3, c + 13, c - r + 10, c + 6, c - r + 10, c, c - r + 4, c - 6, c - r + 10, c - 13, c - r + 10));
                g.setTransform(t);
            }
        });
        return on ? over(outside(blur(edge, 9, 1.6), out), glass, edge) : over(glass, edge);
    }

    static void wide(File root, String name, int accent, String[] photos, double... shift) throws Exception {
        File[] all = new File[photos.length];
        for (int i = 0; i < all.length; i++) {
            all[i] = new File(root, "tools/design/ui/" + photos[i] + ".png");
            if (!all[i].exists()) return;
        }
        sprite("affiche_" + name, slices(all, shift, 424, 304, accent));
    }

    static void images(File root) throws Exception {
        int[] accents = {0xc77dff, 0x43e0d4, 0xff8a3c};
        String[] lairs = {"carriere", "crypte", "fonderie"};
        for (int i = 0; i < 3; i++) {
            File f = new File(root, "tools/design/ui/affiche-" + lairs[i] + ".png");
            if (f.exists()) sprite("affiche_" + lairs[i], poster(f, 276, 304, accents[i]));
        }
        // Les maps des mini-jeux, et les deux grandes affiches « Combat » et « Mini-jeux »
        String[] maps = {"glacier", "volcan", "temple", "station", "iles", "neon", "canyon", "archipel"};
        int[] tints = {0x9edcff, 0xff7a3c, 0x7bed9f, 0xc79bff, 0x7bed9f, 0xff5cf0, 0xff9d5c, 0x43e0d4};
        for (int i = 0; i < maps.length; i++) {
            File f = new File(root, "tools/design/ui/affiche-" + maps[i] + ".png");
            if (f.exists()) sprite("affiche_" + maps[i], poster(f, 276, 304, tints[i]));
        }
        wide(root, "combat", 0xff5c9e, new String[]{"arene-nether", "arene-colisee", "arene-glace", "arene-end"}, 0, 0, 0, 0);
        wide(root, "minijeux", 0x9edcff, new String[]{"affiche-glacier", "affiche-temple", "affiche-neon", "affiche-canyon"}, 0, 0, 0, 0);
        // Les arènes des duels (celles du plugin seulement : une map ajoutée par un fichier garde son objet)
        String[] arenas = {"plaine", "desert", "mesa", "aquatique", "glace", "champignons", "nether", "end", "oasis", "dojo", "colisee", "canyon"};
        int[] lights = {0x8be37a, 0xffd27a, 0xff8a4c, 0x43e0d4, 0x9edcff, 0xff7b7b, 0xff5a3c, 0xc79bff, 0x6fe3b4, 0xff9ecf, 0xffc46b, 0xff9d5c};
        for (int i = 0; i < arenas.length; i++) {
            File f = new File(root, "tools/design/ui/arene-" + arenas[i] + ".png");
            if (f.exists()) sprite("arene_" + arenas[i], arena(f, 276, 200, lights[i]));
        }
        sprite("arene_vide", backdrop(276, 200, 18, false, 0.62));
        sprite("cadre_a", posterFrame(276, 200, false));
        sprite("cadre_a_on", posterFrame(276, 200, true));
        sprite("affiche_duel", backdrop(276, 304, 24, true, 0.5));
        sprite("kit", card(108, 126, false));
        sprite("kit_on", card(108, 126, true));
        sprite("lueur", paint(96, 96, g -> {
            g.setPaint(new RadialGradientPaint(new Point2D.Double(48, 48), 48, new float[]{0, 0.45f, 1}, new Color[]{w(0.5), w(0.2), w(0)}));
            g.fill(new Rectangle2D.Double(0, 0, 96, 96));
        }));
        radar(240);
        sprite("cadre_l", posterFrame(424, 304, false));
        sprite("cadre_l_on", posterFrame(424, 304, true));
        sprite("cadre", posterFrame(276, 304, false));
        sprite("cadre_on", posterFrame(276, 304, true));
        sprite("carte", card(148, 232, false));
        sprite("carte_on", card(148, 232, true));
        sprite("anneau", ring(176, 3, true));
        sprite("anneau_fin", ring(128, 2, false));
        sprite("plaque", plate(152, false));
        sprite("plaque_on", plate(152, true));

        // Étapes : faite, en cours, à venir
        sprite("pas_fait", paint(24, 24, g -> {
            g.setColor(w(1));
            g.fill(poly(12, 3, 21, 12, 12, 21, 3, 12));
            line(g, 2.2, c(NAVY, 1), poly(8, 12, 11, 15, 16.2, 9.4));
        }));
        BufferedImage now = paint(40, 40, g -> {
            Path2D p = poly(20, 7, 33, 20, 20, 33, 7, 20);
            p.closePath();
            line(g, 2, w(1), p);
            g.setColor(w(1));
            g.fill(poly(20, 13, 27, 20, 20, 27, 13, 20));
        });
        sprite("pas_ici", over(blur(now, 5, 1.3), now));
        sprite("pas_apres", paint(24, 24, g -> {
            Path2D p = poly(12, 5, 19, 12, 12, 19, 5, 12);
            p.closePath();
            g.setColor(c(NAVY, 0.9));
            g.fill(p);
            line(g, 1.2, w(0.55), p);
        }));

        // Décor d'un titre : trait qui s'efface, barres penchées
        for (int side = 0; side < 2; side++) {
            int s = side;
            sprite(side == 0 ? "titre_g" : "titre_d", paint(168, 16, g -> {
                if (s == 1) {
                    g.translate(168, 0);
                    g.scale(-1, 1);
                }
                g.setPaint(new GradientPaint(0, 0, w(0), 130, 0, w(0.9)));
                g.fill(new Rectangle2D.Double(0, 7, 132, 1.4));
                g.setColor(w(1));
                for (int i = 0; i < 3; i++) g.fill(poly(142 + i * 8, 3, 146 + i * 8, 3, 141 + i * 8, 13, 137 + i * 8, 13));
            }));
        }

        // Barre du haut : verre, ligne rose vers bleu, encoche au milieu
        BufferedImage neon = paint(960, 64, g -> {
            g.setPaint(new LinearGradientPaint(0, 0, 960, 0, new float[]{0, 0.5f, 1}, new Color[]{c(PINK, 1), c(0xc9a4ff, 1), c(ICE, 1)}));
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            g.draw(poly(0, 48, 330, 48, 338, 54, 622, 54, 630, 48, 960, 48));
        });
        sprite("barre", over(blur(neon, 5, 1.1), paint(960, 64, g -> {
            g.setPaint(new GradientPaint(0, 0, c(0x0a0f1c, 0.97), 0, 54, c(0x141c31, 0.95)));
            g.fill(poly(0, 0, 960, 0, 960, 48, 630, 48, 622, 54, 338, 54, 330, 48, 0, 48));
            g.setColor(w(0.03));
            for (int x = -40; x < 960; x += 14) g.fill(poly(x + 30, 0, x + 34, 0, x + 4, 48, x, 48));
        }), neon));

        // Interrupteur : éteint, allumé
        for (int i = 0; i < 2; i++) {
            boolean on = i == 1;
            sprite(on ? "inter_on" : "inter_off", paint(48, 24, g -> {
                Path2D p = poly(11, 3.5, 46.5, 3.5, 37, 20.5, 1.5, 20.5);
                p.closePath();
                g.setColor(on ? w(0.30) : c(0x05080f, 0.75));
                g.fill(p);
                line(g, 1, w(on ? 1 : 0.8), p);
                double x = on ? 26 : 6;
                g.setColor(w(1));
                g.fill(poly(x + 6, 6, x + 17, 6, x + 10, 18, x - 1, 18));
            }));
        }

        // Pied de l'écran : la ligne d'aide
        sprite("pied", paint(960, 48, g -> {
            g.setPaint(new GradientPaint(0, 0, c(0x0d1426, 0.86), 0, 48, c(0x080c17, 0.94)));
            g.fill(poly(0, 8, 300, 8, 308, 1, 652, 1, 660, 8, 960, 8, 960, 48, 0, 48));
            g.setPaint(new LinearGradientPaint(0, 0, 960, 0, new float[]{0, 0.5f, 1}, new Color[]{c(0x35507c, 0.9), c(ICE, 0.95), c(0x35507c, 0.9)}));
            g.setStroke(new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            g.draw(poly(0, 8.5, 300, 8.5, 308, 1.5, 652, 1.5, 660, 8.5, 960, 8.5));
        }));

        // Onglet choisi : une lueur sous le mot (étirée à sa largeur)
        sprite("onglet", paint(64, 40, g -> {
            g.setPaint(new GradientPaint(0, 0, w(0), 0, 40, w(0.34)));
            g.fill(poly(6, 0, 58, 0, 64, 40, 0, 40));
            g.setColor(w(1));
            g.fill(new Rectangle2D.Double(0, 37, 64, 3));
        }));

        // Logo : X rose, SMP bleu glacé, en néon
        sprite("logo", logo(4.4, 10));
        sprite("logo_petit", logo(1.5, 4));
    }

    static BufferedImage logo(double k, int m) {
        double[] x = {0, 5.9, 11.6, 18.3};
        String t = "XSMP";
        int w = (int) Math.ceil((23.4 + 1.6) * k + 2 * m), h = (int) Math.ceil(7.6 * k + 2 * m);
        BufferedImage[] l = new BufferedImage[2];
        for (int layer = 0; layer < 2; layer++) {
            int n = layer;
            l[layer] = paint(w, h, g -> {
                g.translate(m + 1.6 * k, m + 0.3 * k);
                g.scale(k, k);
                g.shear(-0.2, 0);
                g.translate(0.5, 0.5);
                for (int i = 0; i < 4; i++) {
                    AffineTransform a = g.getTransform();
                    g.translate(x[i], 0);
                    letter(g, t.charAt(i), n == 0 ? 1.5 : 0.42, n == 0 ? c(i == 0 ? PINK : ICE, 1) : c(0xffffff, 0.85));
                    g.setTransform(a);
                }
            });
        }
        return over(blur(l[0], m * 0.8, 1.25), l[0], l[1]);
    }

    // ───────────────────────────── Icônes ─────────────────────────────

    static final Map<String, String> ICONS = new LinkedHashMap<>();
    static {
        ICONS.put("jouer", "F M7 3.5 L20 12 L7 20.5 Z");
        ICONS.put("trophee", "S M7 3 H17 V9 L14.5 13 H9.5 L7 9 Z M7 5 H3.2 V8 L6.6 10.6 M17 5 H20.8 V8 L17.4 10.6 M12 13 V17.5 M8.5 17.5 H15.5 M6.5 21 H17.5");
        ICONS.put("chapeau", "S M6.5 15.5 V4 H17.5 V15.5 M2 18 H22 M6.5 11.5 H17.5");
        ICONS.put("profil", "S O12 7.6 4.2 M3.6 21.4 V18 L7.4 14.8 H16.6 L20.4 18 V21.4");
        ICONS.put("donjon", "S M4 21 V9 L9 3 H15 L20 9 V21 M8.6 21 V12.4 L12 9 L15.4 12.4 V21 M1.5 21 H22.5");
        ICONS.put("amis", "S O9 7.6 3.7 M2 20.8 V17.8 L5.2 15 H12.8 L16 17.8 V20.8 M15 4 L18.4 5.6 V9.6 L15.4 11.4 M17.8 14.8 L22 17.8 V20.8");
        ICONS.put("coffre", "S M3 10.5 L5.4 5 H18.6 L21 10.5 V20 H3 Z M3 11.5 H9.4 M14.6 11.5 H21 M9.4 9.4 H14.6 V14.4 H9.4 Z");
        ICONS.put("flocon", "S M12 2 V22 M3.4 7 L20.6 17 M20.6 7 L3.4 17 M9 3.8 L12 6.6 L15 3.8 M9 20.2 L12 17.4 L15 20.2 M3.6 11 L7.6 9.4 L7 5.2 M20.4 13 L16.4 14.6 L17 18.8 M20.4 11 L16.4 9.4 L17 5.2 M3.6 13 L7.6 14.6 L7 18.8");
        ICONS.put("reglages", "G");
        ICONS.put("drapeau", "S M5 22.5 V2.5 M5 3.5 H20 L16 8.5 L20 13.5 H5");
        ICONS.put("musee", "S M2.5 9 L12 2.8 L21.5 9 Z M5.4 9.5 V18 M9.8 9.5 V18 M14.2 9.5 V18 M18.6 9.5 V18 M2.5 20.8 H21.5");
        ICONS.put("duel", "S M4 2.8 L17 15.8 M20 2.8 L7 15.8 M13.4 19 L20 12.4 M10.6 19 L4 12.4 M17.4 16.4 L21.4 20.8 M6.6 16.4 L2.6 20.8");
        ICONS.put("cible", "S O12 12 9.2 O12 12 5 F O12 12 1.9");
        ICONS.put("manette", "S M6.4 6.5 H17.6 L22 12 V18 L18.6 19.5 L15.4 15.8 H8.6 L5.4 19.5 L2 18 V12 Z M8 9.2 V13.2 M6 11.2 H10 F O15.4 12.4 1.2 O18 10 1.2");
        ICONS.put("patte", "F O4.8 11 2.3 O9 6 2.4 O15 6 2.4 O19.2 11 2.3 M12 10.6 L16.4 14 L18 18.4 L15.6 20.8 L12 19.4 L8.4 20.8 L6 18.4 L7.6 14 Z");
        ICONS.put("emote", "S O12 12 9.2 M7.4 14 L9.8 16.8 H14.2 L16.6 14 F O8.8 9.4 1.4 O15.2 9.4 1.4");
        ICONS.put("etincelles", "F M10 3 L12 10 L19 12 L12 14 L10 21 L8 14 L1 12 L8 10 Z M19 1.5 L20 5 L23.5 6 L20 7 L19 10.5 L18 7 L14.5 6 L18 5 Z");
        ICONS.put("crane", "S M4.6 11.4 L7.6 4 H16.4 L19.4 11.4 V15.4 L16.4 17.2 V21 H7.6 V17.2 L4.6 15.4 Z M12 17.8 V21 F O8.9 11.8 1.9 O15.1 11.8 1.9");
        ICONS.put("coeur", "F M12 21 L2.8 12 V7.4 L6.6 3.8 H9 L12 6.8 L15 3.8 H17.4 L21.2 7.4 V12 Z");
        ICONS.put("bouclier", "S M12 2.2 L20.4 5.6 V12 L17.2 17.8 L12 21.8 L6.8 17.8 L3.6 12 V5.6 Z M12 6 V17.4 M7.4 9.6 H16.6");
        ICONS.put("casque", "S M3.6 20.4 V10.6 L7 5 H17 L20.4 10.6 V20.4 H15.4 V14.8 H8.6 V20.4 Z");
        ICONS.put("plastron", "S M7.4 3.2 L2.2 6.2 V11.8 H6 V21 H18 V11.8 H21.8 V6.2 L16.6 3.2 L14.4 6.6 H9.6 Z");
        ICONS.put("jambieres", "S M5 3 H19 V21 H14.2 V10.4 H9.8 V21 H5 Z M5 7 H19");
        ICONS.put("bottes", "S M3.4 3.6 H9.6 V20.4 H1.8 V16.6 L3.4 14.4 Z M20.6 3.6 H14.4 V20.4 H22.2 V16.6 L20.6 14.4 Z");
        ICONS.put("epee", "S M21 3 L9 15 M21 3 L15.6 3.8 L6.8 12.6 M21 3 L20.2 8.4 L11.4 17.2 M4.6 11.4 L12.6 19.4 M7.8 16.2 L3 21");
        ICONS.put("arc", "S M4.5 3.5 L13 5 L19 11 L20.5 19.5 M4.5 3.5 L20.5 19.5 M3 21 L14.6 9.4 M3 21 L3.6 16.6 M3 21 L7.4 20.4 M14.6 9.4 L19.8 4.2");
        ICONS.put("baton", "S M4 21 L14.2 10.2 M16.6 2.4 L21.6 7.4 L16.6 12.4 L11.6 7.4 Z M4.4 5.4 V9.4 M2.4 7.4 H6.4 M19 15.6 V19.6 M17 17.6 H21");
        ICONS.put("sac", "S M5.4 10 L8 5.4 H16 L18.6 10 V21 H5.4 Z M9.2 5.4 V2.8 H14.8 V5.4 M8.6 13.4 H15.4 V17.4 H8.6 Z");
        ICONS.put("horloge", "S O12 12 9.2 M12 6 V12.4 L16.2 15");
        ICONS.put("sablier", "S M5.4 2.8 H18.6 M5.4 21.2 H18.6 M7.4 3 V7.2 L12 12 L7.4 16.8 V21 M16.6 3 V7.2 L12 12 L16.6 16.8 V21");
        ICONS.put("cadenas", "S M4.8 11 H19.2 V21 H4.8 Z M8 11 V7.2 L10 4 H14 L16 7.2 V11 M12 14.4 V17.6");
        ICONS.put("coche", "B M3.4 12.6 L9.6 18.8 L20.6 5.6");
        ICONS.put("croix", "B M5 5 L19 19 M19 5 L5 19");
        ICONS.put("plus", "B M12 4 V20 M4 12 H20");
        ICONS.put("moins", "B M4 12 H20");
        ICONS.put("gauche", "B M15.6 3.6 L7.2 12 L15.6 20.4");
        ICONS.put("droite", "B M8.4 3.6 L16.8 12 L8.4 20.4");
        ICONS.put("haut", "B M3.6 15.6 L12 7.2 L20.4 15.6");
        ICONS.put("bas", "B M3.6 8.4 L12 16.8 L20.4 8.4");
        ICONS.put("etoile", "*");
        ICONS.put("etoile_vide", "+");
        ICONS.put("infini", "B M12 12 L8.6 7.6 H4.8 L2 10.4 V13.6 L4.8 16.4 H8.6 L15.4 7.6 H19.2 L22 10.4 V13.6 L19.2 16.4 H15.4 Z");
        ICONS.put("eclair", "F M13.8 1.8 L4.6 13.8 H10.6 L9 22.2 L19.4 9.6 H12.8 Z");
        ICONS.put("flamme", "S M12.4 2 L16.4 7.6 L18.4 6.8 L20 13.8 L17 19.4 L12 21.8 L7 19.4 L4 13.8 L6.4 9 L9.2 10.8 Z M12 21.4 L9.4 17.6 L12 13.6 L14.6 17.6 Z");
        ICONS.put("feuille", "S M2.8 21.2 L15 9 M5.6 18.2 V9.4 L11.4 3.6 H20.4 V12.6 L14.6 18.4 H5.8");
        ICONS.put("masque", "S M4.4 3 H19.6 L20.6 11.6 L17 18.4 L12 21.8 L7 18.4 L3.4 11.6 Z M9.4 15.4 H14.6 M10.2 18 H13.8 M12 9.6 V12.6 F M6.6 8 L10.8 9.6 L10.4 11.6 L7.4 11 Z M17.4 8 L13.2 9.6 L13.6 11.6 L16.6 11 Z");
        ICONS.put("marches", "S M2.5 20.5 H8 V15.4 H13.4 V10.2 H18.8 V5 H22");
        ICONS.put("pelle", "S M20.8 3.2 L11.4 12.6 M17.6 2.4 L21.6 6.4 M8 9.4 L14.6 16 L10.4 20.2 L3 21 L3.8 13.6 Z");
        ICONS.put("tnt", "S M4 8.4 H20 V21 H4 Z M4 12.4 H20 M4 17 H20 M12 8.4 V5.4 L15 2.6 F O16.4 2.6 1.4");
        ICONS.put("elytres", "S M12 4.4 L5.2 6.6 L2.4 15.8 L6 21.6 L10.4 14.6 L12 8 L13.6 14.6 L18 21.6 L21.6 15.8 L18.8 6.6 Z");
        ICONS.put("carte", "S M2.6 6 L9 3.4 L15 6 L21.4 3.4 V18 L15 20.6 L9 18 L2.6 20.6 Z M9 3.4 V18 M15 6 V20.6");
        ICONS.put("quete", "S M5 2.8 H15.6 L19 6.2 V21.2 H5 Z M8.4 9 H15.6 M8.4 13 H15.6 M8.4 17 H12.6");
        ICONS.put("maison", "S M2.4 11.6 L12 3 L21.6 11.6 M5 9.6 V20.8 H19 V9.6 M9.6 20.8 V14 H14.4 V20.8");
        ICONS.put("cadeau", "S M3.4 8.4 H20.6 V12.4 H3.4 Z M5 12.4 V21 H19 V12.4 M12 8.4 V21 M12 8.4 L8 3.4 L5.8 6 L8 8.4 M12 8.4 L16 3.4 L18.2 6 L16 8.4");
        ICONS.put("crayon", "S M3.4 20.6 L4.6 15.6 L15.8 4.4 L19.6 8.2 L8.4 19.4 Z M13 7.2 L16.8 11");
        ICONS.put("corbeille", "S M3.6 6.4 H20.4 M9 6.4 V3 H15 V6.4 M5.6 6.4 L6.8 21.2 H17.2 L18.4 6.4 M10 10.4 V17.4 M14 10.4 V17.4");
        ICONS.put("oeil", "S M1.8 12 L7.4 6 H16.6 L22.2 12 L16.6 18 H7.4 Z O12 12 3");
        ICONS.put("enclume", "S M3 6 H20.6 V9.6 L15.6 12 V15.4 L18.4 19.8 H5.6 L8.4 15.4 V12.8 L3 9.4 Z");
        ICONS.put("cristal", "S M12 1.8 L16 8 L14.6 21 H9.4 L8 8 Z M8.4 11.6 L3 13.4 L5.8 21 H9.4 M15.6 11.6 L21 13.4 L18.2 21 H14.6 M8 8 L12 10.4 L16 8 M12 10.4 V21");
        ICONS.put("eclipse", "S O12 12 9.2 F M12 2.8 L15.4 4.6 L17 9 L15.6 14 L12 16.6 L7.6 16 L4.4 12.6 L3.4 15 L7 20 L12 21.4 L17.6 19.4 L21 14.6 L21 9 L17.6 4.6 Z");
        ICONS.put("engrenage", "G");
        ICONS.put("monde", "S O12 12 9.2 M2.8 12 H21.2 M12 2.8 L7.8 8 V16 L12 21.2 L16.2 16 V8 Z");
        ICONS.put("groupe", "S O12 6.8 3.6 M5.4 19.6 V16.8 L8.4 14 H15.6 L18.6 16.8 V19.6 M4.4 5.4 L2 7.4 V10.6 L4.4 12.4 M19.6 5.4 L22 7.4 V10.6 L19.6 12.4");
        ICONS.put("info", "S O12 12 9.2 M12 11 V17 F O12 7.4 1.4");
        ICONS.put("retour", "B M9.6 5 L3.4 11.2 L9.6 17.4 M3.8 11.2 H16.4 L20.6 15.4 V20");
        ICONS.put("signal", "S M4 20.4 V15.6 M9.4 20.4 V11.4 M14.8 20.4 V7.2 M20.2 20.4 V3");
        ICONS.put("goutte", "F M12 2.4 L19 12.2 V16.6 L15 21.2 H9 L5 16.6 V12.2 Z");
        ICONS.put("souffle", "S M2.8 9 H14.6 L17.6 6.2 L14.8 3.2 L11.8 5.6 M2.8 13.2 H18.4 L21.2 16 L18.2 19 L15.4 16.6 M2.8 17.4 H9.6 L11.6 19.4 L9.6 21.4");
        ICONS.put("epines", "F M12 1.6 L14 8 L19.4 4.6 L16 10 L22.4 12 L16 14 L19.4 19.4 L14 16 L12 22.4 L10 16 L4.6 19.4 L8 14 L1.6 12 L8 10 L4.6 4.6 L10 8 Z");
        ICONS.put("de", "S M4 4 H20 V20 H4 Z F O8.4 8.4 1.6 O15.6 8.4 1.6 O12 12 1.6 O8.4 15.6 1.6 O15.6 15.6 1.6");
        ICONS.put("urne", "S M2.8 13.4 H21.2 V21.4 H2.8 Z M8.4 17.2 H15.6 M6.8 13 V2.8 H17.2 V13 M9.4 7.8 L11.4 9.8 L14.8 5.8");
        ICONS.put("phenix", "S M12 21.4 V9.4 L8.4 5 M12 9.4 L15.6 5 M12 14 L2.8 6.4 V12.8 L12 20 M12 14 L21.2 6.4 V12.8 L12 20");
    }

    static void icons() {
        ICONS.forEach((name, d) -> sprite("i_" + name, paint(48, 48, g -> {
            g.scale(2, 2);
            icon(g, d);
        })));
    }

    static void icon(Graphics2D g, String d) {
        if (d.equals("G")) {
            Path2D p = new Path2D.Double();
            for (int i = 0; i < 8; i++) {
                double a = Math.toRadians(i * 45), s = Math.toRadians(8), b = Math.toRadians(14.5);
                double[][] q = {{a - b, 7.2}, {a - s, 10.4}, {a + s, 10.4}, {a + b, 7.2}};
                for (double[] v : q) {
                    double x = 12 + v[1] * Math.sin(v[0]), y = 12 - v[1] * Math.cos(v[0]);
                    if (i == 0 && v == q[0]) p.moveTo(x, y);
                    else p.lineTo(x, y);
                }
            }
            p.closePath();
            line(g, 1.9, WHITE, p);
            line(g, 1.9, WHITE, new Ellipse2D.Double(8.9, 8.9, 6.2, 6.2));
            return;
        }
        if (d.equals("*") || d.equals("+")) {
            Path2D p = new Path2D.Double();
            for (int i = 0; i < 10; i++) {
                double a = Math.toRadians(i * 36), r = i % 2 == 0 ? 10.6 : 4.9;
                double x = 12 + r * Math.sin(a), y = 12.6 - r * Math.cos(a);
                if (i == 0) p.moveTo(x, y);
                else p.lineTo(x, y);
            }
            p.closePath();
            g.setColor(WHITE);
            if (d.equals("*")) g.fill(p);
            else line(g, 1.7, WHITE, p);
            return;
        }
        boolean fill = false;
        double width = 1.9;
        Path2D p = null;
        double x = 0, y = 0;
        String[] t = d.split(" ");
        for (int i = 0; i < t.length; i++) {
            char op = t[i].charAt(0);
            String rest = t[i].substring(1);
            if (op == 'M' || op == 'O' || op == 'S' || op == 'F' || op == 'B') {
                if (p != null) flush(g, p, fill, width);
                p = null;
            }
            switch (op) {
                case 'S' -> { fill = false; width = 1.9; }
                case 'B' -> { fill = false; width = 2.8; }
                case 'F' -> fill = true;
                case 'M' -> { p = new Path2D.Double(); x = Double.parseDouble(rest); y = Double.parseDouble(t[++i]); p.moveTo(x, y); }
                case 'L' -> { x = Double.parseDouble(rest); y = Double.parseDouble(t[++i]); p.lineTo(x, y); }
                case 'H' -> { x = Double.parseDouble(rest); p.lineTo(x, y); }
                case 'V' -> { y = Double.parseDouble(rest); p.lineTo(x, y); }
                case 'Z' -> p.closePath();
                case 'O' -> {
                    double cx = Double.parseDouble(rest), cy = Double.parseDouble(t[++i]), r = Double.parseDouble(t[++i]);
                    Ellipse2D e = new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r);
                    g.setColor(WHITE);
                    if (fill) g.fill(e);
                    else line(g, width, WHITE, e);
                }
                default -> throw new IllegalArgumentException(d);
            }
        }
        if (p != null) flush(g, p, fill, width);
    }

    static void flush(Graphics2D g, Path2D p, boolean fill, double width) {
        g.setColor(WHITE);
        if (fill) g.fill(p);
        else line(g, width, WHITE, p);
    }

    // ───────────────────────────── Polices ─────────────────────────────

    /** Lettres sur une grille de 4 × 6 : largeur, puis des traits « x,y x,y … » séparés par « ; » (z ferme, # remplit). */
    static final Map<Character, Object[]> LETTERS = new LinkedHashMap<>();

    static void let(String ch, double w, String d) { for (char k : ch.toCharArray()) LETTERS.put(k, new Object[]{w, d}); }

    static final String O = "1,0 3,0 4,1 4,5 3,6 1,6 0,5 0,1 z";
    static {
        let("A", 4, "0,7 0,1.4 1.4,0 2.6,0 4,1.4 4,7; 0,3.9 4,3.9");
        let("B", 4, "0,0 3.2,0 4,.8 4,2.2 3.3,2.9 0,2.9; 3.3,2.9 4,3.6 4,5.2 3.2,6 0,6 0,0");
        let("C", 3.8, "4.4,0 1,0 0,1 0,5 1,6 4.4,6");
        let("D", 4, "0,0 2.7,0 4,1.3 4,4.7 2.7,6 0,6 z");
        let("E", 3.6, "4.1,0 0,0 0,6 4.1,6; 0,3 3.4,3");
        let("F", 3.6, "4.1,0 0,0 0,7; 0,3 3.4,3");
        let("G", 4, "4,0 1,0 0,1 0,5 1,6 4,6 4,3.2 2.2,3.2");
        let("H", 4, "0,-1 0,7; 4,-1 4,7; 0,3 4,3");
        let("I", 0, "0,-1 0,7");
        let("J", 3.4, "3.4,-1 3.4,5 2.4,6 -.6,6");
        let("K", 4, "0,-1 0,7; 5,-1 1,3 5,7; 0,3 1,3");
        let("L", 3.5, "0,-1 0,6 4,6");
        let("M", 5, "0,7 0,0 .5,0 2.5,2.9 4.5,0 5,0 5,7");
        let("N", 4, "0,7 0,0 .3,0 3.7,6 4,6 4,-1");
        let("O", 4, O);
        let("P", 4, "0,7 0,0 3,0 4,1 4,2.7 3,3.7 0,3.7");
        let("Q", 4, O + "; 2.3,4.1 4.6,6.9");
        let("R", 4, "0,7 0,0 3,0 4,1 4,2.4 3,3.4 0,3.4; 1.9,3.4 4.4,7");
        let("S", 4, "4.4,0 1,0 0,1 0,2.1 .9,3 3.1,3 4,3.9 4,5 3,6 -.4,6");
        let("T", 4, "-.5,0 4.5,0; 2,0 2,7");
        let("U", 4, "0,-1 0,5 1,6 3,6 4,5 4,-1");
        let("V", 4.2, "-.3,-1 2.1,6.2 4.5,-1");
        let("W", 6, "-.2,-1 1.4,6.4 3,1.4 4.6,6.4 6.2,-1");
        let("X", 4.2, "-.6,-1 4.8,7; 4.8,-1 -.6,7");
        let("Y", 4.2, "-.6,-1 2.1,3 4.8,-1; 2.1,3 2.1,7");
        let("Z", 4, "-.4,0 4,0 0,6 4.4,6");
        let("0", 4, O);
        let("1", 2, "-.4,1.5 1.2,0 1.2,7");
        let("2", 4, "-.4,0 3,0 4,1 4,2.1 3.1,3 .9,3 0,3.9 0,6 4.4,6");
        let("3", 4, "-.4,0 3,0 4,1 4,2.2 3.2,3 1,3; 3.2,3 4,3.8 4,5 3,6 -.4,6");
        let("4", 4.2, "3.2,7 3.2,0 2.7,0 0,3.8 0,4.4 4.7,4.4");
        let("5", 4, "4.3,0 0,0 0,2.6 3,2.6 4,3.6 4,5 3,6 -.4,6");
        let("6", 4, "3.9,0 1,0 0,1 0,5 1,6 3,6 4,5 4,3.7 3,2.7 0,2.7");
        let("7", 3.9, "-.4,0 3.9,0 3.9,.7 1.2,7");
        let("8", 4, "1,0 3,0 4,1 4,2.1 3.1,3 .9,3 0,2.1 0,1 z; .9,3 0,3.9 0,5 1,6 3,6 4,5 4,3.9 3.1,3");
        let("9", 4, "4,3.3 1,3.3 0,2.3 0,1 1,0 3,0 4,1 4,5 3,6 .1,6");
        let(".", 0.1, "#-.5,5.4 .6,5.4 .6,6.5 -.5,6.5");
        let(",", 0.2, "#-.3,5.4 .8,5.4 .8,6.4 -.1,7.8 -.6,7.8");
        let(":", 0.1, "#-.5,1.4 .6,1.4 .6,2.5 -.5,2.5; #-.5,4.6 .6,4.6 .6,5.7 -.5,5.7");
        let("!", 0.1, "0,-.5 0,4.2; #-.5,5.4 .6,5.4 .6,6.5 -.5,6.5");
        let("?", 3.6, "-.4,0 2.6,0 3.6,1 3.6,2.1 2.7,3 1.8,3 1.8,4.2; #1.3,5.4 2.4,5.4 2.4,6.5 1.3,6.5");
        let("'’", 0, "0,-.5 0,1.8");
        let("\"", 1.8, "0,-.5 0,1.8; 1.8,-.5 1.8,1.8");
        let("-", 2.2, "-.4,3 2.6,3");
        let("–—", 3.6, "-.4,3 4,3");
        let("+", 3.4, "-.4,3 3.8,3; 1.7,.9 1.7,5.1");
        let("/", 2.6, "-.1,7 2.7,-1");
        let("(", 1, "1.4,-.5 0,1 0,5 1.4,6.5");
        let(")", 1, "-.4,-.5 1,1 1,5 -.4,6.5");
        let("[", 1.2, "1.7,0 0,0 0,6 1.7,6");
        let("]", 1.2, "-.5,0 1.2,0 1.2,6 -.5,6");
        let("%", 4.4, ".6,6.6 3.8,-.6; #-.5,-.5 1.3,-.5 1.3,1.3 -.5,1.3; #3.1,4.7 4.9,4.7 4.9,6.5 3.1,6.5");
        let("×", 2.8, "-.2,1.8 3,5; 3,1.8 -.2,5");
        let("°", 1.6, "0,0 1.6,0 1.6,1.6 0,1.6 z");
        let("·•", 0.3, "#-.5,2.4 .8,2.4 .8,3.7 -.5,3.7");
        let("<‹", 2, "2.4,.8 .2,3 2.4,5.2");
        let(">›", 2, "-.4,.8 1.8,3 -.4,5.2");
        let("»", 4, "-.4,.8 1.8,3 -.4,5.2; 1.9,.8 4.1,3 1.9,5.2");
        let("«", 4, "2.1,.8 -.1,3 2.1,5.2; 4.4,.8 2.2,3 4.4,5.2");
        let("◀", 3.4, "#3.9,-.2 3.9,6.2 -.5,3");
        let("▶►", 3.4, "#-.5,-.2 -.5,6.2 3.9,3");
        let("▲", 4.4, "#-.5,5 2.2,1 4.9,5");
        let("▼", 4.4, "#-.5,1 2.2,5 4.9,1");
        let("=", 3, "-.4,1.9 3.4,1.9; -.4,4.1 3.4,4.1");
        let("_", 3.6, "-.4,6 4,6");
        let("*", 2.8, "1.4,0 1.4,3.6; -.2,.9 3,2.7; 3,.9 -.2,2.7");
        let("…", 4.2, "#-.5,5.4 .6,5.4 .6,6.5 -.5,6.5; #1.5,5.4 2.6,5.4 2.6,6.5 1.5,6.5; #3.5,5.4 4.6,5.4 4.6,6.5 3.5,6.5");
        let("✔", 5, "-.3,2.9 1.7,4.9 5.3,.7");
        let("✖✗", 4, "0,1 4,5; 4,1 0,5");
        let("∞", 7, "3.5,3 2.3,1.4 1,1.4 0,2.4 0,3.6 1,4.6 2.3,4.6 4.7,1.4 6,1.4 7,2.4 7,3.6 6,4.6 4.7,4.6 3.5,3");
        let("●", 3, "#1.5,.8 4,3.2 1.5,5.6 -1,3.2");
        let("&", 4.4, "4.8,6.4 1,2.4 1,.9 1.9,0 2.7,0 3.5,.9 3.5,1.7 0,4.2 0,5.1 .9,6 2.4,6 4.4,3.8");
        let("#", 4.2, ".9,-.5 .9,6.5; 3.3,-.5 3.3,6.5; -.4,1.8 4.6,1.8; -.4,4.2 4.6,4.2");
        let("€", 4, "4.4,0 1.9,0 .9,1 .9,5 1.9,6 4.4,6; -.4,2.2 3.2,2.2; -.4,3.8 3.2,3.8");
        // Accents
        for (String s : new String[]{"ÉE'", "ÈE`", "ÊE^", "ËE:", "ÀA`", "ÂA^", "ÔO^", "ÛU^", "ÙU`", "ÜU:", "ÎI^", "ÏI:", "ÇC,", "ÖO:", "ÄA:", "ÑN~"}) {
            Object[] b = LETTERS.get(s.charAt(1));
            double w = (double) b[0], m = w / 2;
            String a = switch (s.charAt(2)) {
                case '\'' -> "!" + (m - .9) + ",-1.4 " + (m + 1.3) + ",-2.7";
                case '`' -> "!" + (m + .9) + ",-1.4 " + (m - 1.3) + ",-2.7";
                case '^' -> "!" + (m - 1.7) + ",-1.3 " + m + ",-2.4 " + (m + 1.7) + ",-1.3";
                case ':' -> "!#" + (m - 1.5) + ",-2.6 " + (m - .5) + ",-2.6 " + (m - .5) + ",-1.6 " + (m - 1.5) + ",-1.6; !#" + (m + .5) + ",-2.6 " + (m + 1.5) + ",-2.6 " + (m + 1.5) + ",-1.6 " + (m + .5) + ",-1.6";
                case ',' -> "!" + m + ",6.4 " + m + ",7.6 " + (m - 1.1) + ",7.6";
                default -> "!" + (m - 1.4) + ",-1.5 " + (m - .5) + ",-2.2 " + (m + .5) + ",-1.5 " + (m + 1.4) + ",-2.2";
            };
            LETTERS.put(s.charAt(0), new Object[]{Math.max(w, s.charAt(1) == 'I' ? 1.6 : w), s.charAt(1) == 'I' ? "@" + b[1] + "; @" + a : b[1] + "; " + a});
        }
        let("Œ", 6.6, "3.4,0 1,0 0,1 0,5 1,6 3.4,6; 7.1,0 3.4,0 3.4,6 7.1,6; 3.4,3 6.4,3");
        let("Æ", 6.4, "0,7 0,1.4 1.4,0 6.9,0; 3.2,0 3.2,6 6.9,6; 0,3.9 3.2,3.9; 3.2,3 6.2,3");
    }

    static void letter(Graphics2D g, char ch, double width, Color c) {
        Object[] l = LETTERS.get(ch);
        double w = (double) l[0];
        for (String part : ((String) l[1]).split(";")) {
            String s = part.trim();
            double shift = 0;
            if (s.startsWith("@")) {
                shift = 0.8;
                s = s.substring(1);
            }
            boolean free = s.startsWith("!");
            if (free) s = s.substring(1);
            boolean fill = s.startsWith("#");
            if (fill) s = s.substring(1);
            boolean close = s.endsWith("z");
            if (close) s = s.substring(0, s.length() - 1).trim();
            Path2D p = new Path2D.Double();
            boolean first = true;
            for (String pt : s.split(" ")) {
                String[] v = pt.split(",");
                double x = Double.parseDouble(v[0]) + shift, y = Double.parseDouble(v[1]);
                if (first) p.moveTo(x, y);
                else p.lineTo(x, y);
                first = false;
            }
            if (close) p.closePath();
            Shape old = g.getClip();
            double e = width / 2;
            if (!free && !fill) g.clip(new Rectangle2D.Double(-e, -e, w + 2 * e, 6 + 2 * e));
            g.setColor(c);
            if (fill) g.fill(p);
            else {
                // Un accent reste fin, même sur une lettre épaisse
                g.setStroke(new BasicStroke((float) (free ? Math.min(width, 1) : width), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 8));
                g.draw(p);
            }
            g.setClip(old);
        }
    }

    /**
     * Une police : cases de {@code cw} × 12 pixels, {@code k} points d'image par pixel. Les minuscules montrent les
     * majuscules ; ce qui manque vient de la police du jeu.
     */
    static String font(File pack, String name, double width, double slant, int k, int cw) throws Exception {
        List<Character> all = new ArrayList<>(LETTERS.keySet());
        int cols = 16, rows = (all.size() + cols - 1) / cols;
        BufferedImage img = new BufferedImage(cols * cw * k, rows * 12 * k, BufferedImage.TYPE_INT_ARGB);
        Graphics2D out = img.createGraphics();
        StringBuilder up = new StringBuilder(), low = new StringBuilder(), wd = new StringBuilder("\" \": 3");
        for (int r = 0; r < rows; r++) {
            StringBuilder a = new StringBuilder(), b = new StringBuilder();
            for (int i = 0; i < cols; i++) {
                int n = r * cols + i;
                if (n >= all.size()) {
                    a.append('\0');
                    b.append('\0');
                    continue;
                }
                char ch = all.get(n);
                BufferedImage one = paint(cw * k, 12 * k, g -> {
                    g.scale(k, k);
                    g.translate(width / 2, 3.5);
                    if (slant != 0) {
                        g.translate(slant * 6.5, 0);
                        g.shear(-slant, 0);
                    }
                    letter(g, ch, width, WHITE);
                });
                // Les points presque invisibles du bord ne doivent pas élargir la lettre
                int last = 0;
                for (int y = 0; y < one.getHeight(); y++) for (int x = 0; x < one.getWidth(); x++) {
                    if (one.getRGB(x, y) >>> 24 < 24) one.setRGB(x, y, 0);
                    else last = Math.max(last, x + 1);
                }
                out.drawImage(one, i * cw * k, r * 12 * k, null);
                a.append(ch);
                char lo = Character.toLowerCase(ch);
                b.append(lo == ch ? '\0' : lo);
                int adv = (int) (0.5 + last / (double) k) + 1;
                wd.append(", \"").append(esc("" + ch)).append("\": ").append(adv);
                if (lo != ch) wd.append(", \"").append(esc("" + lo)).append("\": ").append(adv);
            }
            up.append(r == 0 ? "" : ", ").append('"').append(esc(a.toString()).replace("\0", "\\u0000")).append('"');
            low.append(r == 0 ? "" : ", ").append('"').append(esc(b.toString()).replace("\0", "\\u0000")).append('"');
        }
        write(pack, "textures/font/ui/" + name + ".png", img);
        String file = "\"file\": \"xsmp:font/ui/" + name + ".png\", \"height\": 12, \"ascent\": 10";
        text(new File(pack, "font/" + name + ".json"), "{\n  \"providers\": [\n    {\"type\": \"space\", \"advances\": {\" \": 3}},\n    {\"type\": \"bitmap\", " + file + ", \"chars\": [" + up
                + "]},\n    {\"type\": \"bitmap\", " + file + ", \"chars\": [" + low + "]},\n    {\"type\": \"reference\", \"id\": \"minecraft:default\"}\n  ]\n}\n");
        return "    \"" + name + "\": {" + wd + "}";
    }

    // ───────────────────────────── Sortie ─────────────────────────────

    static void write(File pack, String path, BufferedImage img) throws Exception {
        File f = new File(pack, path);
        f.getParentFile().mkdirs();
        ImageIO.write(img, "png", f);
    }

    static void text(File f, String s) throws Exception {
        f.getParentFile().mkdirs();
        Files.writeString(f.toPath(), s, StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        File root = new File(args[0]), pack = new File(root, "src/main/resources/pack/assets/xsmp");
        bars();
        images(root);
        icons();
        File dir = new File(pack, "textures/font/holo");
        if (dir.exists()) for (File f : dir.listFiles()) f.delete();
        StringBuilder p = new StringBuilder("{\n  \"providers\": [\n    {\"type\": \"space\", \"advances\": {");
        for (int k = 0; k < 8; k++) p.append(k == 0 ? "" : ", ").append(String.format("\"\\u%04x\": %d", 0xF800 + k, -(1 << k)));
        p.append("}}");
        long area = 0;
        for (var e : CELLS.entrySet()) {
            String[] k = e.getKey().split("x");
            int w = Integer.parseInt(k[0]), h = Integer.parseInt(k[1]), asc = Integer.parseInt(k[2]);
            List<Cell> l = e.getValue();
            int cols = Math.min(l.size(), Math.max(1, 1024 / w)), rows = (l.size() + cols - 1) / cols;
            BufferedImage sheet = new BufferedImage(cols * w, rows * h, BufferedImage.TYPE_INT_ARGB);
            StringBuilder chars = new StringBuilder();
            for (int r = 0; r < rows; r++) {
                chars.append(r == 0 ? "\"" : ", \"");
                for (int i = 0; i < cols; i++) {
                    int n = r * cols + i;
                    chars.append(n < l.size() ? String.format("\\u%04x", l.get(n).code) : "\\u0000");
                    if (n < l.size()) sheet.createGraphics().drawImage(l.get(n).img, i * w, r * h, null);
                }
                chars.append('"');
            }
            area += (long) sheet.getWidth() * sheet.getHeight();
            String file = w + "x" + h + (asc == 7 ? "" : "_" + (7 - asc));
            write(pack, "textures/font/holo/" + file + ".png", sheet);
            p.append(",\n    {\"type\": \"bitmap\", \"file\": \"xsmp:font/holo/").append(file).append(".png\", \"height\": ").append(h / 8).append(", \"ascent\": ").append(asc).append(", \"chars\": [").append(chars).append("]}");
        }
        text(new File(pack, "font/ui.json"), p + "\n  ]\n}\n");
        String fonts = font(pack, "tech", 1, 0, 4, 10) + ",\n" + font(pack, "titre", 1.55, 0.19, 5, 11);
        text(new File(root, "src/main/resources/ui.json"), "{\n  \"sprites\": {\n" + SPRITES + "\n  },\n  \"bars\": {\n" + BARS + "\n  },\n  \"fonts\": {\n" + fonts + "\n  }\n}\n");
        System.out.println((next - 0xE000) + " caractères, " + CELLS.size() + " images, " + area / 1000 + " k points");
        if (args.length > 1) preview(new File(args[1]), pack);
    }

    /** Planche de contrôle : tout le kit sur un fond sombre. */
    static void preview(File out, File pack) throws Exception {
        int W = 1500, x = 10, y = 10, row = 0;
        BufferedImage o = new BufferedImage(W, 2600, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = o.createGraphics();
        g.setColor(new Color(0x34402e));
        g.fillRect(0, 0, W, 2600);
        g.setFont(new Font("SansSerif", Font.PLAIN, 10));
        for (Object[] s : SHEET) {
            BufferedImage i = (BufferedImage) s[1];
            if (x + i.getWidth() + 10 > W) {
                x = 10;
                y += row + 16;
                row = 0;
            }
            g.drawImage(i, x, y, null);
            g.setColor(Color.YELLOW);
            g.drawString((String) s[0], x, y + i.getHeight() + 10);
            x += Math.max(i.getWidth(), 56) + 10;
            row = Math.max(row, i.getHeight());
        }
        y += row + 24;
        for (String f : new String[]{"tech", "titre"}) {
            BufferedImage i = ImageIO.read(new File(pack, "textures/font/ui/" + f + ".png"));
            g.drawImage(i, 10, y, null);
            y += i.getHeight() + 10;
        }
        ImageIO.write(o.getSubimage(0, 0, W, Math.min(2600, y)), "png", out);
    }
}
