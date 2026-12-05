import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;

/** Agrandit des PNG (pixels nets) sur un fond façon chat Minecraft, l'un sous l'autre : Zoom out.png scale in1.png in2.png ... */
public class Zoom {
    public static void main(String[] a) throws Exception {
        int scale = Integer.parseInt(a[1]);
        BufferedImage[] imgs = new BufferedImage[a.length - 2];
        int w = 0, h = 0;
        for (int i = 2; i < a.length; i++) {
            imgs[i - 2] = ImageIO.read(new File(a[i]));
            w = Math.max(w, imgs[i - 2].getWidth());
            h += imgs[i - 2].getHeight() + 4;
        }
        BufferedImage out = new BufferedImage((w + 8) * scale, (h + 4) * scale, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setColor(new Color(0x2b2b30));
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        int y = 4;
        for (BufferedImage img : imgs) {
            g.drawImage(img, 4 * scale, y * scale, img.getWidth() * scale, img.getHeight() * scale, null);
            y += img.getHeight() + 4;
        }
        g.dispose();
        ImageIO.write(out, "png", new File(a[0]));
    }
}
