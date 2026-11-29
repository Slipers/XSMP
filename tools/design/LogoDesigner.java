import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Logos XSMP illustrés : un grand logo (1024 px, pour Discord, le site...) et l'icône du serveur (64 × 64 px,
 * affichée dans la liste des serveurs à côté du MOTD). Tout est dessiné ici, rien n'est copié.
 * Usage, depuis la racine du projet : java -Dfile.encoding=UTF-8 tools/design/LogoDesigner.java design/logos
 */
public class LogoDesigner {

    static final int S = 1024;
    static final Color INK = new Color(0x1c0b14);

    // ───────────────────────── Outils de dessin ─────────────────────────

    static Graphics2D g(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        return g;
    }

    static Color c(int rgb) {
        return new Color(rgb);
    }

    static Color a(Color c, int alpha) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), alpha);
    }

    static Color mix(Color x, Color y, double t) {
        t = Math.max(0, Math.min(1, t));
        return new Color((int) (x.getRed() + (y.getRed() - x.getRed()) * t), (int) (x.getGreen() + (y.getGreen() - x.getGreen()) * t),
                (int) (x.getBlue() + (y.getBlue() - x.getBlue()) * t), (int) (x.getAlpha() + (y.getAlpha() - x.getAlpha()) * t));
    }

    static Path2D poly(double... p) {
        Path2D path = new Path2D.Double();
        path.moveTo(p[0], p[1]);
        for (int i = 2; i < p.length; i += 2) {
            path.lineTo(p[i], p[i + 1]);
        }
        path.closePath();
        return path;
    }

    static AffineTransform move(double x, double y) {
        return AffineTransform.getTranslateInstance(x, y);
    }

    /** Flou (3 passes de flou boîte) d'une image ARGB. */
    static BufferedImage blur(BufferedImage src, int r) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = src.getRGB(0, 0, w, h, null, 0, w);
        int[] tmp = new int[px.length];
        for (int pass = 0; pass < 3; pass++) {
            box(px, tmp, w, h, r, true);
            box(tmp, px, w, h, r, false);
        }
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, w, h, px, 0, w);
        return out;
    }

    static void box(int[] in, int[] out, int w, int h, int r, boolean horizontal) {
        int lines = horizontal ? h : w, len = horizontal ? w : h, win = 2 * r + 1;
        for (int l = 0; l < lines; l++) {
            long sa = 0, sr = 0, sg = 0, sb = 0;
            for (int i = -r; i <= r; i++) {
                int p = in[idx(l, Math.max(0, Math.min(len - 1, i)), w, horizontal)];
                int al = p >>> 24;
                sa += al;
                sr += ((p >> 16) & 255) * al;
                sg += ((p >> 8) & 255) * al;
                sb += (p & 255) * al;
            }
            for (int i = 0; i < len; i++) {
                int A = (int) (sa / win);
                int R = sa == 0 ? 0 : (int) (sr / sa), G = sa == 0 ? 0 : (int) (sg / sa), B = sa == 0 ? 0 : (int) (sb / sa);
                out[idx(l, i, w, horizontal)] = (A << 24) | (R << 16) | (G << 8) | B;
                int pOut = in[idx(l, Math.max(0, i - r), w, horizontal)];
                int pIn = in[idx(l, Math.min(len - 1, i + r + 1), w, horizontal)];
                int ao = pOut >>> 24, ai = pIn >>> 24;
                sa += ai - ao;
                sr += ((pIn >> 16) & 255) * ai - ((pOut >> 16) & 255) * ao;
                sg += ((pIn >> 8) & 255) * ai - ((pOut >> 8) & 255) * ao;
                sb += (pIn & 255) * ai - (pOut & 255) * ao;
            }
        }
    }

    static int idx(int line, int i, int w, boolean horizontal) {
        return horizontal ? line * w + i : i * w + line;
    }

    /** Halo lumineux (ou ombre) autour d'une forme. */
    static void glow(Graphics2D g, Shape s, Color color, int radius) {
        BufferedImage layer = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
        Graphics2D lg = g(layer);
        lg.setColor(color);
        lg.fill(s);
        lg.dispose();
        g.drawImage(blur(layer, radius), 0, 0, null);
    }

    static Shape sparkle(double x, double y, double r) {
        return poly(x, y - r, x + r * 0.22, y - r * 0.22, x + r, y, x + r * 0.22, y + r * 0.22, x, y + r, x - r * 0.22, y + r * 0.22, x - r, y, x - r * 0.22, y - r * 0.22);
    }

    // ───────────────────────── Texte en blocs 3D ─────────────────────────

    static final Map<Character, String[]> GLYPHS = Map.of(
            'X', new String[]{"##..##", "##..##", ".####.", "..##..", ".####.", "##..##", "##..##"},
            'S', new String[]{".####", "##...", "##...", ".###.", "...##", "...##", "####."},
            'M', new String[]{"##...##", "###.###", "#######", "##.#.##", "##...##", "##...##", "##...##"},
            'P', new String[]{"####.", "##.##", "##.##", "####.", "##...", "##...", "##..."});

    static double wordWidth(String text, double cell, double gap) {
        double w = 0;
        for (char ch : text.toCharArray()) {
            w += GLYPHS.get(ch)[0].length() * cell + gap;
        }
        return w - gap;
    }

    /** Lettres en blocs aux coins arrondis, centrées horizontalement en cx, haut en y. Légère pente pour le dynamisme. */
    static List<Area> word(String text, double cx, double y, double cell, double gap, double tilt) {
        List<Area> letters = new ArrayList<>();
        double x = cx - wordWidth(text, cell, gap) / 2;
        int i = 0;
        for (char ch : text.toCharArray()) {
            String[] rows = GLYPHS.get(ch);
            Area a = new Area();
            for (int r = 0; r < rows.length; r++) {
                for (int col = 0; col < rows[r].length(); col++) {
                    if (rows[r].charAt(col) == '#') {
                        a.add(new Area(new Rectangle2D.Double(x + col * cell, y + r * cell, cell + 0.6, cell + 0.6)));
                    }
                }
            }
            Area round = new Area(new BasicStroke((float) (cell * 0.32), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(a));
            round.add(a);
            // chaque lettre un peu décalée en hauteur et inclinée : effet "logo de jeu"
            double w = rows[0].length() * cell;
            double lift = (i % 2 == 0 ? -1 : 1) * cell * 0.18;
            AffineTransform t = AffineTransform.getRotateInstance(Math.toRadians(tilt * (i % 2 == 0 ? -1 : 1)), x + w / 2, y + 3.5 * cell);
            t.preConcatenate(move(0, lift));
            letters.add(round.createTransformedArea(t));
            x += w + gap;
            i++;
        }
        return letters;
    }

    record Style(Paint[] faces, Color side, Color sideDark, Color outline, double depth, double outlineWidth) {
    }

    static void text3D(Graphics2D g, List<Area> letters, Style st, boolean shadow) {
        Area all = new Area();
        letters.forEach(all::add);
        int steps = (int) st.depth;
        double dx = 0.28;
        Area body = new Area(all);
        for (int i = 2; i <= steps; i += 2) {
            body.add(all.createTransformedArea(move(i * dx, i)));
        }
        if (shadow) {
            glow(g, body.createTransformedArea(move(10, 26)), new Color(0, 0, 0, 150), 18);
        }
        g.setColor(st.outline);
        g.setStroke(new BasicStroke((float) (st.outlineWidth * 2), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(body);
        g.fill(body);
        for (int i = steps; i >= 1; i--) {
            g.setColor(mix(st.side, st.sideDark, i / (double) steps));
            g.fill(all.createTransformedArea(move(i * dx, i)));
        }
        // fine ligne sombre entre la face et l'épaisseur
        g.setColor(a(st.outline, 160));
        g.setStroke(new BasicStroke((float) (st.outlineWidth * 0.45), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(all);
        for (int k = 0; k < letters.size(); k++) {
            Area letter = letters.get(k);
            g.setPaint(st.faces[k % st.faces.length]);
            g.fill(letter);
            Rectangle2D bb = letter.getBounds2D();
            Area gloss = new Area(letter);
            Path2D cut = poly(bb.getX() - 20, bb.getY() - 20, bb.getMaxX() + 20, bb.getY() - 20, bb.getMaxX() + 20, bb.getY() + bb.getHeight() * 0.32,
                    bb.getX() - 20, bb.getY() + bb.getHeight() * 0.46);
            gloss.intersect(new Area(cut));
            g.setColor(new Color(255, 255, 255, 75));
            g.fill(gloss);
            g.setColor(new Color(255, 255, 255, 150));
            g.setStroke(new BasicStroke((float) (st.outlineWidth * 0.32), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            Shape oldClip = g.getClip();
            g.setClip(letter);
            g.draw(letter.createTransformedArea(move(st.outlineWidth * 0.3, st.outlineWidth * 0.35)));
            g.setClip(oldClip);
        }
    }

    // ───────────────────────── Décors ─────────────────────────

    static void rays(Graphics2D g, double cx, double cy, int count, Color color) {
        g.setColor(color);
        double step = Math.PI * 2 / count;
        for (int i = 0; i < count; i += 2) {
            double a1 = i * step, a2 = (i + 1) * step;
            g.fill(poly(cx, cy, cx + Math.cos(a1) * 1600, cy + Math.sin(a1) * 1600, cx + Math.cos(a2) * 1600, cy + Math.sin(a2) * 1600));
        }
    }

    /** Île flottante en blocs (vue de face) avec herbe, terre, pierres et racines. */
    static Area island(Graphics2D g, double cx, double top, int width, double p, long seed, Color grass, Color grassDark, Color dirt, Color dirtDark) {
        Random r = new Random(seed);
        List<double[]> blocks = new ArrayList<>();
        int left = -width / 2, w = width, row = 0;
        Area shape = new Area();
        while (w > 1) {
            for (int col = left; col < left + w; col++) {
                double x = cx + col * p, y = top + row * p;
                double shade = (col - (-width / 2.0)) / width; // 0 à gauche, 1 à droite
                Color base;
                if (row == 0) {
                    base = mix(mix(grass, grassDark, shade * 0.6), r.nextInt(5) == 0 ? grassDark : grass, 0.25);
                } else if (row == 1 && r.nextInt(3) > 0) {
                    base = mix(grassDark, dirtDark, 0.15 + shade * 0.3);
                } else if (r.nextInt(9) == 0) {
                    base = mix(c(0x8a8a92), c(0x55555e), shade);
                } else {
                    base = mix(mix(dirt, dirtDark, shade * 0.7 + row * 0.04), r.nextBoolean() ? dirtDark : dirt, 0.3);
                }
                g.setColor(base);
                g.fill(new Rectangle2D.Double(x, y, p + 0.8, p + 0.8));
                if (row == 0) {
                    g.setColor(a(Color.WHITE, 60));
                    g.fill(new Rectangle2D.Double(x, y, p + 0.8, p * 0.25));
                }
                shape.add(new Area(new Rectangle2D.Double(x, y, p, p)));
                blocks.add(new double[]{x, y});
            }
            int cutL = r.nextInt(3) == 0 ? 2 : 1, cutR = r.nextInt(3) == 0 ? 2 : 1;
            if (row == 0) {
                cutL = 0;
                cutR = 0;
            }
            left += cutL;
            w -= cutL + cutR;
            row++;
        }
        // racines
        g.setColor(a(dirtDark.darker(), 220));
        for (int i = 0; i < width / 3; i++) {
            double[] b = blocks.get(blocks.size() - 1 - r.nextInt(Math.min(blocks.size(), width)));
            g.fill(new Rectangle2D.Double(b[0] + p * 0.4, b[1] + p, p * 0.22, p * (0.6 + r.nextDouble() * 1.4)));
        }
        g.setColor(INK);
        g.setStroke(new BasicStroke((float) (p * 0.28), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(shape);
        return shape;
    }

    /** Arbre en blocs posé en (x, groundY). */
    static void tree(Graphics2D g, double x, double groundY, double p, long seed, Color leaf, Color leafDark) {
        Random r = new Random(seed);
        Area outline = new Area();
        g.setColor(c(0x6b4423));
        Rectangle2D trunk = new Rectangle2D.Double(x, groundY - 4 * p, p, 4 * p);
        g.fill(trunk);
        outline.add(new Area(trunk));
        int[][] leaves = {{-2, -7}, {-1, -7}, {0, -7}, {1, -7}, {2, -7}, {-2, -6}, {-1, -6}, {0, -6}, {1, -6}, {2, -6}, {-2, -5}, {-1, -5}, {1, -5}, {2, -5},
                {-1, -8}, {0, -8}, {1, -8}, {0, -9}};
        for (int[] l : leaves) {
            Rectangle2D rect = new Rectangle2D.Double(x + l[0] * p, groundY + l[1] * p, p + 0.8, p + 0.8);
            g.setColor(mix(leaf, leafDark, r.nextDouble() * 0.8 + (l[0] + 2) * 0.05));
            g.fill(rect);
            outline.add(new Area(rect));
        }
        g.setColor(INK);
        g.setStroke(new BasicStroke((float) (p * 0.25), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(outline);
    }

    /** Cube "gemme" en perspective, avec reflets en pixels. */
    static void gem(Graphics2D g, double cx, double cy, double s, double angle, Color base, boolean halo) {
        AffineTransform old = g.getTransform();
        g.rotate(Math.toRadians(angle), cx, cy);
        double k = 0.87;
        Path2D top = poly(cx, cy - s, cx + s * k, cy - s / 2, cx, cy, cx - s * k, cy - s / 2);
        Path2D left = poly(cx - s * k, cy - s / 2, cx, cy, cx, cy + s, cx - s * k, cy + s / 2);
        Path2D right = poly(cx, cy, cx + s * k, cy - s / 2, cx + s * k, cy + s / 2, cx, cy + s);
        Area all = new Area(top);
        all.add(new Area(left));
        all.add(new Area(right));
        if (halo) {
            g.setTransform(old);
            glow(g, AffineTransform.getRotateInstance(Math.toRadians(angle), cx, cy).createTransformedShape(all), a(base, 200), (int) (s * 0.35));
            g.rotate(Math.toRadians(angle), cx, cy);
        }
        g.setColor(INK);
        g.setStroke(new BasicStroke((float) (s * 0.16), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(all);
        g.setPaint(new GradientPaint((float) cx, (float) (cy - s), mix(base, Color.WHITE, 0.55), (float) cx, (float) cy, mix(base, Color.WHITE, 0.2)));
        g.fill(top);
        g.setPaint(new GradientPaint((float) (cx - s), (float) cy, base, (float) cx, (float) (cy + s), mix(base, Color.BLACK, 0.2)));
        g.fill(left);
        g.setPaint(new GradientPaint((float) cx, (float) cy, mix(base, Color.BLACK, 0.3), (float) (cx + s), (float) (cy + s), mix(base, Color.BLACK, 0.5)));
        g.fill(right);
        g.setColor(new Color(255, 255, 255, 170));
        double px = s * 0.16;
        g.fill(new Rectangle2D.Double(cx - s * 0.55, cy - s * 0.05, px, px));
        g.fill(new Rectangle2D.Double(cx - s * 0.55 + px, cy - s * 0.05 + px, px, px));
        g.fill(new Rectangle2D.Double(cx - px / 2, cy - s * 0.62, px, px));
        g.setTransform(old);
    }

    static void sword(Graphics2D g, AffineTransform t, double cx, double top, double len) {
        double w = len * 0.085;
        Path2D blade = poly(cx, top, cx + w, top + w * 1.4, cx + w, top + len * 0.68, cx - w, top + len * 0.68, cx - w, top + w * 1.4);
        tool(g, t.createTransformedShape(blade), new GradientPaint((float) (cx - w), 0, Color.WHITE, (float) (cx + w), 0, c(0x9fdcff)), len);
        tool(g, t.createTransformedShape(new RoundRectangle2D.Double(cx - w * 3.2, top + len * 0.67, w * 6.4, w * 1.2, w, w)),
                new GradientPaint(0, (float) (top + len * 0.67), c(0xffe27a), 0, (float) (top + len * 0.72), c(0xe09a10)), len);
        tool(g, t.createTransformedShape(new Rectangle2D.Double(cx - w * 0.55, top + len * 0.72, w * 1.1, len * 0.22)), c(0x7a4a24), len);
        tool(g, t.createTransformedShape(new Ellipse2D.Double(cx - w * 0.9, top + len * 0.92, w * 1.8, w * 1.8)), c(0xffd23f), len);
        Shape old = g.getClip();
        g.setClip(t.createTransformedShape(blade));
        g.setColor(new Color(255, 255, 255, 140));
        g.fill(t.createTransformedShape(new Rectangle2D.Double(cx - w, top, w * 0.7, len)));
        g.setClip(old);
    }

    static void pickaxe(Graphics2D g, AffineTransform t, double cx, double top, double len, Color head, Color headDark) {
        pickaxe(g, t, cx, top, len, head, headDark, 0.46);
    }

    static void pickaxe(Graphics2D g, AffineTransform t, double cx, double top, double len, Color head, Color headDark, double spanFactor) {
        double w = len * 0.05;
        tool(g, t.createTransformedShape(new RoundRectangle2D.Double(cx - w, top + len * 0.08, w * 2, len * 0.92, w, w)),
                new GradientPaint((float) (cx - w), 0, c(0xb8844a), (float) (cx + w), 0, c(0x7a4a24)), len);
        Path2D h = new Path2D.Double();
        double span = len * spanFactor;
        h.moveTo(cx - span, top + len * 0.2);
        h.curveTo(cx - span * 0.6, top - len * 0.02, cx + span * 0.6, top - len * 0.02, cx + span, top + len * 0.2);
        h.lineTo(cx + span * 0.86, top + len * 0.24);
        h.curveTo(cx + span * 0.5, top + len * 0.1, cx - span * 0.5, top + len * 0.1, cx - span * 0.86, top + len * 0.24);
        h.closePath();
        tool(g, t.createTransformedShape(h), new GradientPaint(0, (float) top, head, 0, (float) (top + len * 0.24), headDark), len);
    }

    static void tool(Graphics2D g, Shape s, Paint fill, double len) {
        g.setColor(INK);
        g.setStroke(new BasicStroke((float) (len * 0.035), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(s);
        g.setPaint(fill);
        g.fill(s);
    }

    /** Fond rond (comme une pastille) pour que le logo tienne dans un carré. */
    static void disc(Graphics2D g, Paint paint, double inset) {
        Ellipse2D d = new Ellipse2D.Double(inset, inset, S - 2 * inset, S - 2 * inset);
        g.setPaint(paint);
        g.fill(d);
    }

    // ───────────────────────── A : Île au soleil ─────────────────────────

    static BufferedImage sunIsland(boolean icon) {
        BufferedImage img = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = g(img);
        RoundRectangle2D frame = new RoundRectangle2D.Double(0, 0, S, S, icon ? 180 : 0, icon ? 180 : 0);
        g.setClip(frame);
        g.setPaint(new RadialGradientPaint(512, 430, 720, new float[]{0f, 0.45f, 1f}, new Color[]{c(0xffe38a), c(0xff9a3c), c(0xd9356a)}));
        g.fill(frame);
        rays(g, 512, 430, 28, new Color(255, 255, 255, 34));
        Random r = new Random(11);
        for (int i = 0; i < 9; i++) {
            g.setColor(new Color(255, 255, 255, 18 + r.nextInt(20)));
            double d = 60 + r.nextInt(140);
            g.fill(new Ellipse2D.Double(r.nextInt(S), r.nextInt(S), d, d));
        }
        // nuages en blocs
        cloud(g, 120, 210, 26, 7);
        cloud(g, 760, 150, 22, 6);
        g.setClip(null);

        double p = icon ? 34 : 28;
        glow(g, new Ellipse2D.Double(220, 640, 600, 120), new Color(120, 20, 40, 120), 30);
        island(g, 512, icon ? 650 : 610, icon ? 22 : 26, p, 5, c(0x7ed957), c(0x3f9a37), c(0x9a6234), c(0x5c3618));
        if (!icon) {
            gem(g, 150, 740, 62, -12, c(0x38d6ff), true);
            gem(g, 885, 760, 52, 14, c(0x5be37d), true);
            gem(g, 770, 880, 34, -8, c(0xc77dff), true);
            gem(g, 290, 890, 30, 10, c(0xffd23f), true);
            gem(g, 170, 190, 28, 8, c(0xff6a8a), true);
        }

        double cell = icon ? 38 : 34;
        List<Area> letters = word("XSMP", 512, icon ? 330 : 360, cell, cell * 0.55, 4);
        Paint gold = new GradientPaint(0, 360, c(0xfff6b8), 0, 600, c(0xffa21a));
        Paint white = new GradientPaint(0, 360, Color.WHITE, 0, 600, c(0xffd7a8));
        text3D(g, letters, new Style(new Paint[]{gold, white, white, white}, c(0xd8541c), c(0x7a1a10), INK, cell * 1.1, cell * 0.42), true);
        if (!icon) {
            sparkles(g, new double[][]{{330, 330, 26}, {780, 330, 34}, {700, 640, 18}, {140, 600, 20}, {900, 560, 16}}, Color.WHITE);
        }
        g.dispose();
        return img;
    }

    static void cloud(Graphics2D g, double x, double y, double p, int w) {
        g.setColor(new Color(255, 255, 255, 150));
        for (int i = 0; i < w; i++) {
            g.fill(new Rectangle2D.Double(x + i * p, y, p + 0.5, p + 0.5));
            if (i > 0 && i < w - 1) {
                g.fill(new Rectangle2D.Double(x + i * p, y - p, p + 0.5, p + 0.5));
            }
            if (i > 1 && i < w - 3) {
                g.fill(new Rectangle2D.Double(x + i * p, y - 2 * p, p + 0.5, p + 0.5));
            }
        }
    }

    static void sparkles(Graphics2D g, double[][] list, Color color) {
        for (double[] s : list) {
            glow(g, sparkle(s[0], s[1], s[2] * 1.3), a(color, 180), 10);
            g.setColor(color);
            g.fill(sparkle(s[0], s[1], s[2]));
        }
    }

    // ───────────────────────── B : Nuit étoilée ─────────────────────────

    static BufferedImage night(boolean icon) {
        BufferedImage img = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = g(img);
        RoundRectangle2D frame = new RoundRectangle2D.Double(0, 0, S, S, icon ? 180 : 0, icon ? 180 : 0);
        g.setClip(frame);
        g.setPaint(new RadialGradientPaint(512, 520, 760, new float[]{0f, 0.5f, 1f}, new Color[]{c(0x4b2aa8), c(0x24125e), c(0x0b0624)}));
        g.fill(frame);
        // nébuleuses
        glow(g, new Ellipse2D.Double(80, 120, 420, 260), new Color(255, 80, 200, 90), 60);
        glow(g, new Ellipse2D.Double(560, 600, 420, 300), new Color(60, 200, 255, 80), 60);
        Random r = new Random(4);
        for (int i = 0; i < 90; i++) {
            int s = 3 + r.nextInt(6);
            g.setColor(new Color(255, 255, 255, 120 + r.nextInt(135)));
            g.fill(new Rectangle2D.Double(r.nextInt(S), r.nextInt(S), s, s));
        }
        // lune en pixels
        double mx = icon ? 790 : 800, my = 210, mr = icon ? 120 : 110;
        glow(g, new Ellipse2D.Double(mx - mr * 1.2, my - mr * 1.2, mr * 2.4, mr * 2.4), new Color(255, 240, 200, 150), 40);
        g.setColor(c(0xfff1c9));
        g.fill(new Ellipse2D.Double(mx - mr, my - mr, mr * 2, mr * 2));
        g.setColor(c(0xe8d3a0));
        g.fill(new Rectangle2D.Double(mx - mr * 0.5, my - mr * 0.3, mr * 0.36, mr * 0.36));
        g.fill(new Rectangle2D.Double(mx + mr * 0.2, my + mr * 0.25, mr * 0.28, mr * 0.28));
        g.fill(new Rectangle2D.Double(mx - mr * 0.1, my - mr * 0.7, mr * 0.2, mr * 0.2));
        g.setClip(null);

        // épée et pioche croisées derrière le texte, avec halo
        double len = icon ? 760 : 700;
        AffineTransform ts = AffineTransform.getRotateInstance(Math.toRadians(40), 512, 520);
        AffineTransform tp = AffineTransform.getRotateInstance(Math.toRadians(-40), 512, 520);
        glow(g, new Ellipse2D.Double(212, 220, 600, 600), new Color(120, 220, 255, 90), 50);
        pickaxe(g, tp, 512, 520 - len / 2, len, c(0xd7a6ff), c(0x7a3fd1));
        sword(g, ts, 512, 520 - len / 2, len);
        if (!icon) {
            gem(g, 150, 760, 58, 12, c(0xc77dff), true);
            gem(g, 880, 790, 46, -14, c(0x38d6ff), true);
            gem(g, 210, 250, 34, 8, c(0xff6ad5), true);
        }

        double cell = icon ? 38 : 34;
        List<Area> letters = word("XSMP", 512, icon ? 400 : 420, cell, cell * 0.55, 4);
        Paint pink = new GradientPaint(0, 400, c(0xffd1f3), 0, 650, c(0xff3fb4));
        Paint ice = new GradientPaint(0, 400, Color.WHITE, 0, 650, c(0x7fe7ff));
        text3D(g, letters, new Style(new Paint[]{pink, ice, ice, ice}, c(0x3653d8), c(0x140b4a), c(0x0a0620), cell * 1.1, cell * 0.42), true);
        if (!icon) {
            sparkles(g, new double[][]{{300, 400, 26}, {760, 690, 30}, {640, 330, 18}, {430, 720, 16}}, c(0xf2fbff));
        }
        g.dispose();
        return img;
    }

    // ───────────────────────── C : Blason ─────────────────────────

    static BufferedImage crest(boolean icon) {
        BufferedImage img = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = g(img);
        double sc = icon ? 1.08 : 1;
        AffineTransform base = g.getTransform();
        g.translate(512, 512);
        g.scale(sc, sc);
        g.translate(-512, -512);

        // outils croisés derrière le blason
        double len = 900;
        pickaxe(g, AffineTransform.getRotateInstance(Math.toRadians(-45), 512, 470), 512, 470 - len / 2, len, c(0xffe27a), c(0xe08a10), 0.3);
        sword(g, AffineTransform.getRotateInstance(Math.toRadians(45), 512, 470), 512, 470 - len / 2, len);

        Path2D shield = new Path2D.Double();
        shield.moveTo(512, 120);
        shield.curveTo(620, 170, 730, 180, 820, 170);
        shield.curveTo(830, 480, 740, 720, 512, 880);
        shield.curveTo(284, 720, 194, 480, 204, 170);
        shield.curveTo(294, 180, 404, 170, 512, 120);
        shield.closePath();
        glow(g, AffineTransform.getTranslateInstance(0, 24).createTransformedShape(shield), new Color(0, 0, 0, 140), 22);
        g.setColor(INK);
        g.setStroke(new BasicStroke(30, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(shield);
        // bordure en pierre (pixels)
        Random r = new Random(9);
        Shape oldClip = g.getClip();
        g.setClip(shield);
        for (int y = 100; y < 900; y += 22) {
            for (int x = 180; x < 850; x += 22) {
                g.setColor(mix(c(0xb7b7c2), c(0x6e6e7a), r.nextDouble()));
                g.fillRect(x, y, 23, 23);
            }
        }
        g.setClip(oldClip);
        Shape inner = AffineTransform.getTranslateInstance(512 * 0.16, 512 * 0.16 + 12).createTransformedShape(
                AffineTransform.getScaleInstance(0.84, 0.84).createTransformedShape(shield));
        g.setColor(INK);
        g.setStroke(new BasicStroke(14));
        g.draw(inner);
        g.setClip(inner);
        g.setPaint(new LinearGradientPaint(0, 180, 0, 800, new float[]{0f, 0.6f, 1f}, new Color[]{c(0x3ec6ff), c(0xa8f0ff), c(0xffe0a3)}));
        g.fill(inner);
        rays(g, 512, 560, 22, new Color(255, 255, 255, 40));
        g.setColor(c(0xffe066));
        g.fill(new Ellipse2D.Double(430, 420, 164, 164));
        // montagnes en escalier avec neige
        double[][] peaks = {{230, 560, 0x4f6d8a}, {420, 470, 0x5d7fa0}, {640, 520, 0x4a6684}, {820, 600, 0x58789a}};
        for (double[] pk : peaks) {
            g.setColor(new Color((int) pk[2]));
            for (int i = 0; i < 14; i++) {
                double w = 24 + i * 34;
                g.fill(new Rectangle2D.Double(pk[0] - w / 2, pk[1] + i * 22, w, 23));
            }
            g.setColor(Color.WHITE);
            for (int i = 0; i < 3; i++) {
                double w = 24 + i * 34;
                g.fill(new Rectangle2D.Double(pk[0] - w / 2, pk[1] + i * 22, w, 23));
            }
        }
        // herbe et sapins
        g.setColor(c(0x46b04a));
        g.fill(new Rectangle2D.Double(150, 700, 760, 300));
        g.setColor(c(0x2f8a3a));
        for (int i = 0; i < 40; i++) {
            g.fill(new Rectangle2D.Double(150 + i * 20, 700 - (i % 3 == 0 ? 10 : 0), 21, 12));
        }
        for (double tx : new double[]{290, 360, 690, 760}) {
            g.setColor(c(0x1f6b34));
            for (int i = 0; i < 5; i++) {
                double w = 14 + i * 14;
                g.fill(new Rectangle2D.Double(tx - w / 2, 610 + i * 18, w, 19));
            }
            g.setColor(c(0x6b4423));
            g.fill(new Rectangle2D.Double(tx - 6, 700, 12, 20));
        }
        g.setClip(oldClip);

        // bandeau
        Path2D ribbon = poly(170, 700, 854, 700, 900, 752, 854, 804, 170, 804, 124, 752);
        Path2D foldL = poly(170, 804, 214, 804, 214, 836);
        Path2D foldR = poly(854, 804, 810, 804, 810, 836);
        g.setColor(INK);
        g.setStroke(new BasicStroke(22, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(ribbon);
        g.draw(foldL);
        g.draw(foldR);
        g.setColor(c(0x8c1426));
        g.fill(foldL);
        g.fill(foldR);
        g.setPaint(new GradientPaint(0, 700, c(0xff4d5e), 0, 804, c(0xb3132b)));
        g.fill(ribbon);
        g.setColor(new Color(255, 255, 255, 60));
        g.fill(new Rectangle2D.Double(170, 710, 684, 18));
        g.setFont(new Font("Arial Black", Font.PLAIN, 52));
        String sub = "ENTRE POTES";
        int sw = g.getFontMetrics().stringWidth(sub);
        g.setColor(new Color(0x5a0a16));
        g.drawString(sub, 512 - sw / 2 + 3, 774);
        g.setColor(Color.WHITE);
        g.drawString(sub, 512 - sw / 2, 770);

        double cell = 30;
        List<Area> letters = word("XSMP", 512, 430, cell, cell * 0.55, 3);
        Paint gold = new GradientPaint(0, 540, c(0xfff6b8), 0, 760, c(0xffae1a));
        text3D(g, letters, new Style(new Paint[]{gold}, c(0xb5531a), c(0x5a1a08), INK, cell * 0.9, cell * 0.4), false);

        // gemme au sommet
        gem(g, 512, 118, 52, 0, c(0x4be38a), true);
        g.setTransform(base);
        if (!icon) {
            sparkles(g, new double[][]{{240, 200, 22}, {800, 230, 28}, {880, 860, 18}}, Color.WHITE);
        }
        g.dispose();
        return img;
    }

    // ───────────────────────── Réduction et planche ─────────────────────────

    static BufferedImage shrink(BufferedImage src, int size) {
        BufferedImage cur = src;
        int s = src.getWidth();
        while (s > size) {
            s = Math.max(size, s / 2);
            BufferedImage next = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = next.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(cur, 0, 0, s, s, null);
            g.dispose();
            cur = next;
        }
        return cur;
    }

    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : "design/logos");
        out.mkdirs();
        String[] names = {"A · Île au soleil", "B · Nuit étoilée", "C · Blason"};
        String[] files = {"logo-a-ile", "logo-b-nuit", "logo-c-blason"};
        BufferedImage[] full = {sunIsland(false), night(false), crest(false)};
        BufferedImage[] icons = {shrink(sunIsland(true), 64), shrink(night(true), 64), shrink(crest(true), 64)};
        for (int i = 0; i < 3; i++) {
            ImageIO.write(full[i], "png", new File(out, files[i] + ".png"));
            ImageIO.write(icons[i], "png", new File(out, files[i] + "-icone.png"));
        }

        int col = 460, width = col * 3 + 40, height = 760;
        BufferedImage sheet = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = g(sheet);
        g.setColor(c(0x26262b));
        g.fillRect(0, 0, width, height);
        for (int i = 0; i < 3; i++) {
            int x = 20 + i * col;
            g.setColor(Color.WHITE);
            g.setFont(new Font("Segoe UI", Font.BOLD, 26));
            g.drawString(names[i], x + 14, 42);
            g.drawImage(full[i], x + 14, 60, 420, 420, null);
            // liste des serveurs
            int ly = 510;
            g.setColor(c(0x0f0f11));
            g.fillRect(x + 14, ly, 420, 150);
            g.setColor(c(0x7a7a7a));
            g.drawRect(x + 14, ly, 420, 150);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(icons[i], x + 24, ly + 11, 128, 128, null);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 19));
            g.setColor(Color.WHITE);
            g.drawString("Serveur XSMP", x + 166, ly + 32);
            g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 15));
            g.setPaint(new GradientPaint(x + 166, 0, c(0xffb347), x + 210, 0, c(0xff5e62)));
            g.drawString("XSMP", x + 166, ly + 62);
            g.setColor(c(0x555555));
            g.drawString("|", x + 210, ly + 62);
            g.setColor(c(0xaaaaaa));
            g.drawString("SMP entre potes", x + 228, ly + 62);
            g.setColor(c(0x55ff55));
            g.drawString("● Ouvert", x + 166, ly + 86);
            g.setColor(c(0xaaaaaa));
            g.drawString("jusqu'à 23:00", x + 250, ly + 86);
            g.drawString("3/20", x + 384, ly + 32);
            g.drawImage(icons[i], x + 166, ly + 102, 32, 32, null);
            g.setFont(new Font("Segoe UI", Font.PLAIN, 13));
            g.drawString("← icône à taille réelle", x + 206, ly + 124);
        }
        g.setColor(c(0xa0a0aa));
        g.setFont(new Font("Segoe UI", Font.PLAIN, 16));
        g.drawString("En haut : le logo complet (1024 px, pour Discord, annonces...). En bas : l'icône 64 × 64 px dans la liste des serveurs Minecraft,", 24, 700);
        g.drawString("à côté du MOTD (Minecraft n'affiche qu'une icône carrée de 64 px : c'est une version simplifiée du logo).", 24, 724);
        g.dispose();
        ImageIO.write(sheet, "png", new File(out, "apercu-logos.png"));
        System.out.println("OK : " + out.getAbsolutePath());
    }
}
