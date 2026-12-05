import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Map;

/**
 * Texture 16×16 du Compas du Géomètre (pack XSMP) : un compas à pointes en laiton, une étoile à la charnière,
 * une pointe d'acier à gauche et une mine de graphite à droite.
 * Usage : java tools/design/CompassIcon.java src/main/resources/pack/assets/xsmp/textures/item/compas_geometre.png [aperçu.png]
 */
public class CompassIcon {

    static final String[] PIXELS = {
            ".......LY.......",
            ".......YY.......",
            "....LYYYYYYO....",
            ".....YYYYYO.....",
            "......YYYO......",
            ".....YO..YO.....",
            "......dbBd......",
            ".....dbBBBd.....",
            ".....bB..Bd.....",
            "....bB....Bd....",
            "....bBssssBd....",
            "...bB......Bd...",
            "...bB......Bd...",
            "..bB........Bd..",
            "..sS........gg..",
            "..s..........g..",
    };

    static final Map<Character, Integer> COLORS = Map.of(
            'L', 0xfff8c4, 'Y', 0xffd54f, 'O', 0xe09a1f,
            'b', 0xf6d27a, 'B', 0xd9a441, 'd', 0x9c6b22,
            's', 0xe3eaee, 'S', 0x8a9aa5, 'g', 0x3d3d46);

    public static void main(String[] args) throws Exception {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) {
            if (PIXELS[y].length() != 16) {
                throw new IllegalStateException("ligne " + y + " : " + PIXELS[y].length() + " pixels");
            }
            for (int x = 0; x < 16; x++) {
                Integer c = COLORS.get(PIXELS[y].charAt(x));
                img.setRGB(x, y, c == null ? 0 : 0xff000000 | c);
            }
        }
        File out = new File(args[0]);
        out.getParentFile().mkdirs();
        ImageIO.write(img, "png", out);
        if (args.length > 1) {
            int scale = 20;
            BufferedImage big = new BufferedImage(16 * scale, 16 * scale, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 16 * scale; y++) {
                for (int x = 0; x < 16 * scale; x++) {
                    int c = img.getRGB(x / scale, y / scale);
                    boolean checker = ((x / 10) + (y / 10)) % 2 == 0;
                    big.setRGB(x, y, (c >>> 24) == 0 ? (checker ? 0xff8b8b8b : 0xff9d9d9d) : c);
                }
            }
            ImageIO.write(big, "png", new File(args[1]));
        }
    }
}
