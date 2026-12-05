import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Retouches des tags du site (tools.lamico.net/rank-gen, style « Rounded Tag ») :
 * coins arrondis, ombre du texte teintée par le fond, icône remplacée si besoin (7x7 en (2,2)).
 * Usage : Retouch in.png out.png [icône]
 */
public class Retouch {
    static final String[] SHIELD = {
            "#######",
            "#xxxxx#",
            "#xxxxx#",
            "#xxxxx#",
            ".#xxx#.",
            "..#x#..",
            "...#..."};

    static int darken(int rgb, double f) {
        int r = (int) (((rgb >> 16) & 255) * f), g = (int) (((rgb >> 8) & 255) * f), b = (int) ((rgb & 255) * f);
        return 0xff000000 | r << 16 | g << 8 | b;
    }

    public static void main(String[] a) throws Exception {
        BufferedImage img = ImageIO.read(new File(a[0]));
        int w = img.getWidth(), h = img.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) out.setRGB(x, y, img.getRGB(x, y));
        // Fond de chaque colonne (dégradé horizontal) : la ligne juste sous la bordure
        int[] bg = new int[w];
        for (int x = 0; x < w; x++) bg[x] = img.getRGB(x, 1);
        // Icône remplacée
        if (a.length > 2 && a[2].equals("shield")) {
            for (int y = 2; y <= 8; y++) for (int x = 2; x <= 8; x++) out.setRGB(x, y, bg[x]);
            for (int y = 0; y < 7; y++)
                for (int x = 0; x < 7; x++) {
                    char ch = SHIELD[y].charAt(x);
                    if (ch == '.') continue;
                    out.setRGB(2 + x, 2 + y, ch == '#' ? 0xffe0f2fe : 0xff38bdf8);
                }
        }
        // Ombre du texte : noir pur -> fond assombri
        for (int y = 1; y < h - 1; y++)
            for (int x = 1; x < w - 1; x++) {
                int p = out.getRGB(x, y);
                if ((p >>> 24) == 255 && (p & 0xffffff) == 0 && (bg[x] & 0xffffff) != 0) out.setRGB(x, y, darken(bg[x], 0.32));
            }
        // Coins arrondis
        out.setRGB(0, 0, 0);
        out.setRGB(w - 1, 0, 0);
        out.setRGB(0, h - 1, 0);
        out.setRGB(w - 1, h - 1, 0);
        ImageIO.write(out, "png", new File(a[1]));
    }
}
