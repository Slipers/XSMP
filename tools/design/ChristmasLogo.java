import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;
import java.util.Random;

/**
 * Logo XSMP de Noël : la « Nuit étoilée » sous la neige (bonnet sur le X, neige sur les lettres, sucre d'orge,
 * boules de Noël). Utilise les outils de dessin de LogoDesigner (même dossier).
 * Usage, depuis la racine du projet : java -Dfile.encoding=UTF-8 tools/design/ChristmasLogo.java design/logos
 */
public class ChristmasLogo {

    static final int S = LogoDesigner.S;
    static final Color INK = LogoDesigner.INK;

    static Color c(int rgb) {
        return new Color(rgb);
    }

    static BufferedImage christmas(boolean icon) {
        BufferedImage img = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = LogoDesigner.g(img);
        RoundRectangle2D frame = new RoundRectangle2D.Double(0, 0, S, S, icon ? 180 : 0, icon ? 180 : 0);
        g.setClip(frame);
        g.setPaint(new RadialGradientPaint(512, 480, 780, new float[]{0f, 0.5f, 1f}, new Color[]{c(0x1f5f8b), c(0x0e2a52), c(0x040a1c)}));
        g.fill(frame);
        // aurores rouge et verte
        LogoDesigner.glow(g, new Ellipse2D.Double(40, 80, 480, 260), new Color(255, 60, 70, 85), 70);
        LogoDesigner.glow(g, new Ellipse2D.Double(520, 560, 460, 300), new Color(60, 230, 120, 80), 70);
        // flocons du fond (petits carrés)
        Random r = new Random(25);
        for (int i = 0; i < 140; i++) {
            int s = 3 + r.nextInt(7);
            g.setColor(new Color(255, 255, 255, 110 + r.nextInt(145)));
            g.fill(new Ellipse2D.Double(r.nextInt(S), r.nextInt(S), s, s));
        }
        // lune
        double mx = icon ? 800 : 805, my = 200, mr = icon ? 115 : 100;
        LogoDesigner.glow(g, new Ellipse2D.Double(mx - mr * 1.25, my - mr * 1.25, mr * 2.5, mr * 2.5), new Color(220, 240, 255, 150), 40);
        g.setColor(c(0xf4fbff));
        g.fill(new Ellipse2D.Double(mx - mr, my - mr, mr * 2, mr * 2));
        g.setColor(c(0xcfe2f0));
        g.fill(new Rectangle2D.Double(mx - mr * 0.5, my - mr * 0.3, mr * 0.36, mr * 0.36));
        g.fill(new Rectangle2D.Double(mx + mr * 0.2, my + mr * 0.25, mr * 0.28, mr * 0.28));
        g.fill(new Rectangle2D.Double(mx - mr * 0.1, my - mr * 0.7, mr * 0.2, mr * 0.2));
        // collines enneigées et sapins
        Path2D hills = new Path2D.Double();
        hills.moveTo(0, icon ? 880 : 860);
        hills.curveTo(220, icon ? 820 : 800, 380, 930, 560, 880);
        hills.curveTo(720, 836, 860, 860, S, icon ? 830 : 820);
        hills.lineTo(S, S);
        hills.lineTo(0, S);
        hills.closePath();
        g.setPaint(new GradientPaint(0, 820, Color.WHITE, 0, S, c(0xb9d9f2)));
        g.fill(hills);
        g.setColor(new Color(150, 190, 225, 160));
        g.setStroke(new BasicStroke(6, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(hills);
        if (!icon) {
            tree(g, 60, 990, 0.9);
            tree(g, 960, 975, 0.8);
            tree(g, 850, 1000, 0.5);
        }
        g.setClip(null);

        // sucre d'orge et épée de glace croisés derrière le texte
        double len = icon ? 760 : 700;
        AffineTransform ts = AffineTransform.getRotateInstance(Math.toRadians(40), 512, 520);
        AffineTransform tc = AffineTransform.getRotateInstance(Math.toRadians(-40), 512, 520);
        LogoDesigner.glow(g, new Ellipse2D.Double(212, 220, 600, 600), new Color(255, 120, 130, 70), 50);
        candyCane(g, tc, 512, 520 - len / 2, len);
        LogoDesigner.sword(g, ts, 512, 520 - len / 2, len);
        if (!icon) {
            ornament(g, 150, 760, 56, c(0xe5262f));
            ornament(g, 885, 780, 46, c(0xf2b632));
            ornament(g, 205, 250, 34, c(0x2fbf5f));
        }

        double cell = icon ? 38 : 34;
        double top = icon ? 400 : 420;
        List<Area> letters = LogoDesigner.word("XSMP", 512, top, cell, cell * 0.55, 4);
        Paint red = new GradientPaint(0, 400, c(0xffd6d6), 0, 650, c(0xe0242c));
        Paint snow = new GradientPaint(0, 400, Color.WHITE, 0, 650, c(0xbff5d2));
        LogoDesigner.text3D(g, letters, new LogoDesigner.Style(new Paint[]{red, snow, snow, snow}, c(0x1f8a4c), c(0x07331b), c(0x061a10), cell * 1.1, cell * 0.42), true);
        for (Area letter : letters) {
            snowCap(g, letter, cell);
        }
        Rectangle2D x = letters.get(0).getBounds2D();
        hat(g, x.getX() + x.getWidth() * 0.5, x.getY() + cell * 0.25, cell);
        if (!icon) {
            flake(g, 90, 600, 18);
            flake(g, 965, 520, 22);
            flake(g, 770, 700, 28);
            flake(g, 650, 330, 16);
            flake(g, 440, 730, 15);
            flake(g, 470, 140, 20);
        }
        g.dispose();
        return img;
    }

    /** Sucre d'orge rayé rouge et blanc (le crochet en haut). */
    static void candyCane(Graphics2D g, AffineTransform t, double cx, double top, double len) {
        double w = len * 0.075;
        double hook = len * 0.16;
        Path2D path = new Path2D.Double();
        path.moveTo(cx, top + len);
        path.lineTo(cx, top + hook);
        path.curveTo(cx, top - hook * 0.35, cx - hook * 2, top - hook * 0.35, cx - hook * 2, top + hook);
        path.lineTo(cx - hook * 2, top + hook * 1.3);
        Shape body = t.createTransformedShape(new BasicStroke((float) w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(path));
        g.setColor(INK);
        g.setStroke(new BasicStroke((float) (len * 0.035), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(body);
        g.setColor(Color.WHITE);
        g.fill(body);
        Shape old = g.getClip();
        g.setClip(body);
        g.setColor(c(0xe5262f));
        AffineTransform rot = new AffineTransform(t);
        rot.rotate(Math.toRadians(35), cx, top + len / 2);
        for (double y = top - len * 0.6; y < top + len * 1.6; y += w * 1.6) {
            g.fill(rot.createTransformedShape(new Rectangle2D.Double(cx - len, y, len * 2, w * 0.7)));
        }
        g.setColor(new Color(255, 255, 255, 90));
        g.fill(t.createTransformedShape(new Rectangle2D.Double(cx - w / 2, top, w * 0.3, len)));
        g.setClip(old);
    }

    /** Neige posée sur le haut d'une lettre. */
    static void snowCap(Graphics2D g, Area letter, double cell) {
        Rectangle2D bb = letter.getBounds2D();
        Area cap = new Area(letter);
        cap.intersect(new Area(new Rectangle2D.Double(bb.getX() - 20, bb.getY() - 20, bb.getWidth() + 40, cell * 0.55 + 20)));
        Area puffy = new Area(cap);
        for (int i = 1; i <= 4; i++) {
            puffy.add(cap.createTransformedArea(AffineTransform.getTranslateInstance(0, -i * cell * 0.06)));
        }
        puffy.add(new Area(new BasicStroke((float) (cell * 0.28), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(puffy)));
        // gouttes qui pendent
        Random r = new Random((long) (bb.getX() * 31));
        Rectangle2D pb = puffy.getBounds2D();
        for (int i = 0; i < 3; i++) {
            double dx = pb.getX() + cell * 0.3 + r.nextDouble() * (pb.getWidth() - cell * 0.6);
            double rr = cell * (0.16 + r.nextDouble() * 0.1);
            Area drop = new Area(new Ellipse2D.Double(dx - rr, pb.getMaxY() - rr * 1.2, rr * 2, rr * 2.2));
            Area under = new Area(letter);
            under.intersect(drop);
            if (!under.isEmpty()) {
                puffy.add(drop);
            }
        }
        g.setColor(INK);
        g.setStroke(new BasicStroke((float) (cell * 0.16), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(puffy);
        g.setPaint(new GradientPaint(0, (float) pb.getY(), Color.WHITE, 0, (float) pb.getMaxY(), c(0xcfe6f7)));
        g.fill(puffy);
        g.setColor(new Color(255, 255, 255, 200));
        g.fill(new Ellipse2D.Double(pb.getX() + cell * 0.35, pb.getY() + cell * 0.12, cell * 0.5, cell * 0.18));
    }

    /** Bonnet de Noël posé de travers sur le X. */
    static void hat(Graphics2D g, double cx, double baseY, double cell) {
        AffineTransform old = g.getTransform();
        g.rotate(Math.toRadians(-14), cx, baseY);
        double w = cell * 5.2, h = cell * 4.4;
        Path2D cone = new Path2D.Double();
        cone.moveTo(cx - w / 2, baseY);
        cone.curveTo(cx - w * 0.35, baseY - h * 0.7, cx + w * 0.1, baseY - h * 1.05, cx + w * 0.62, baseY - h * 0.55);
        cone.curveTo(cx + w * 0.45, baseY - h * 0.45, cx + w * 0.42, baseY - h * 0.2, cx + w / 2, baseY);
        cone.closePath();
        RoundRectangle2D fur = new RoundRectangle2D.Double(cx - w * 0.6, baseY - cell * 0.55, w * 1.2, cell * 1.3, cell, cell);
        Ellipse2D pom = new Ellipse2D.Double(cx + w * 0.62 - cell * 0.85, baseY - h * 0.55 - cell * 0.85, cell * 1.7, cell * 1.7);
        g.setColor(INK);
        g.setStroke(new BasicStroke((float) (cell * 0.38), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(cone);
        g.draw(fur);
        g.draw(pom);
        g.setPaint(new GradientPaint((float) (cx - w / 2), (float) (baseY - h), c(0xff5a5f), (float) (cx + w / 2), (float) baseY, c(0xb3121b)));
        g.fill(cone);
        g.setColor(new Color(255, 255, 255, 60));
        Shape clip = g.getClip();
        g.setClip(cone);
        g.fill(new Ellipse2D.Double(cx - w * 0.5, baseY - h * 0.75, w * 0.45, h * 0.9));
        g.setClip(clip);
        g.setPaint(new GradientPaint(0, (float) (baseY - cell * 0.55), Color.WHITE, 0, (float) (baseY + cell * 0.75), c(0xd5e8f5)));
        g.fill(fur);
        g.fill(pom);
        g.setColor(c(0xd5e8f5));
        g.fill(new Ellipse2D.Double(pom.getX() + cell * 0.7, pom.getY() + cell * 0.8, cell * 0.6, cell * 0.6));
        g.setTransform(old);
    }

    /** Boule de Noël. */
    static void ornament(Graphics2D g, double cx, double cy, double r, Color base) {
        Ellipse2D ball = new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2);
        LogoDesigner.glow(g, ball, new Color(base.getRed(), base.getGreen(), base.getBlue(), 170), (int) (r * 0.4));
        Rectangle2D capShape = new Rectangle2D.Double(cx - r * 0.32, cy - r * 1.2, r * 0.64, r * 0.36);
        g.setColor(INK);
        g.setStroke(new BasicStroke((float) (r * 0.18), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Ellipse2D.Double(cx - r * 0.18, cy - r * 1.5, r * 0.36, r * 0.36));
        g.draw(ball);
        g.draw(capShape);
        g.setPaint(new RadialGradientPaint((float) (cx - r * 0.35), (float) (cy - r * 0.35), (float) (r * 1.6), new float[]{0f, 1f},
                new Color[]{LogoDesigner.mix(base, Color.WHITE, 0.45), LogoDesigner.mix(base, Color.BLACK, 0.45)}));
        g.fill(ball);
        g.setColor(c(0xf2c94c));
        g.fill(capShape);
        g.setColor(new Color(255, 255, 255, 190));
        g.fill(new Ellipse2D.Double(cx - r * 0.55, cy - r * 0.6, r * 0.35, r * 0.25));
        g.setColor(new Color(255, 255, 255, 120));
        g.setStroke(new BasicStroke((float) (r * 0.1)));
        g.draw(new Arc2D.Double(cx - r * 0.95, cy - r * 0.25, r * 1.9, r * 0.7, 190, 160, Arc2D.OPEN));
    }

    /** Flocon à six branches. */
    static void flake(Graphics2D g, double cx, double cy, double r) {
        Path2D p = new Path2D.Double();
        for (int i = 0; i < 6; i++) {
            double a = Math.toRadians(i * 60 - 90);
            double ex = cx + Math.cos(a) * r, ey = cy + Math.sin(a) * r;
            p.moveTo(cx, cy);
            p.lineTo(ex, ey);
            double bx = cx + Math.cos(a) * r * 0.55, by = cy + Math.sin(a) * r * 0.55;
            for (int s = -1; s <= 1; s += 2) {
                double b = a + s * Math.toRadians(45);
                p.moveTo(bx, by);
                p.lineTo(bx + Math.cos(b) * r * 0.35, by + Math.sin(b) * r * 0.35);
            }
        }
        g.setColor(new Color(10, 30, 60, 150));
        g.setStroke(new BasicStroke((float) (r * 0.32), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(p);
        g.setColor(c(0xf4fbff));
        g.setStroke(new BasicStroke((float) (r * 0.15), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(p);
    }

    /** Petit sapin enneigé en blocs. */
    static void tree(Graphics2D g, double x, double groundY, double scale) {
        double p = 26 * scale;
        Area all = new Area();
        g.setColor(c(0x6b4423));
        Rectangle2D trunk = new Rectangle2D.Double(x - p / 2, groundY - p * 1.5, p, p * 1.5);
        all.add(new Area(trunk));
        int[][] rows = {{-3, 3}, {-2, 2}, {-2, 2}, {-1, 1}, {-1, 1}, {0, 0}};
        Area leaves = new Area();
        Area snowArea = new Area();
        for (int i = 0; i < rows.length; i++) {
            double y = groundY - p * 1.5 - (i + 1) * p;
            Rectangle2D row = new Rectangle2D.Double(x - p / 2 + rows[i][0] * p, y, (rows[i][1] - rows[i][0] + 1) * p, p + 0.8);
            leaves.add(new Area(row));
            if (i % 2 == 1 || i == rows.length - 1) {
                snowArea.add(new Area(new Rectangle2D.Double(row.getX(), y, row.getWidth(), p * 0.35)));
            }
        }
        all.add(leaves);
        g.setColor(INK);
        g.setStroke(new BasicStroke((float) (p * 0.3), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(all);
        g.setColor(c(0x6b4423));
        g.fill(trunk);
        g.setPaint(new GradientPaint((float) (x - 3 * p), 0, c(0x2f9e5a), (float) (x + 3 * p), 0, c(0x14592f)));
        g.fill(leaves);
        g.setColor(c(0xeef7ff));
        g.fill(snowArea);
        g.setColor(c(0xffd54a));
        g.fill(LogoDesigner.sparkle(x, groundY - p * 1.5 - rows.length * p - p * 0.2, p * 0.7));
    }

    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : "design/logos");
        out.mkdirs();
        BufferedImage full = christmas(false);
        BufferedImage icon = LogoDesigner.shrink(christmas(true), 64);
        ImageIO.write(full, "png", new File(out, "logo-noel.png"));
        ImageIO.write(icon, "png", new File(out, "logo-noel-icone.png"));
        if (args.length > 1) {
            ImageIO.write(icon, "png", new File(args[1]));
        }
        // aperçu : grand logo + icône agrandie et à taille réelle
        BufferedImage sheet = new BufferedImage(1100, 560, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = LogoDesigner.g(sheet);
        g.setColor(c(0x26262b));
        g.fillRect(0, 0, 1100, 560);
        g.drawImage(full, 20, 20, 520, 520, null);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.drawImage(icon, 570, 20, 256, 256, null);
        g.drawImage(icon, 570, 300, 64, 64, null);
        g.setColor(Color.WHITE);
        g.setFont(new Font("Segoe UI", Font.PLAIN, 16));
        g.drawString("← icône 64 × 64 à taille réelle", 650, 338);
        g.dispose();
        ImageIO.write(sheet, "png", new File(out, "apercu-noel.png"));
        System.out.println("OK : " + out.getAbsolutePath());
    }
}
