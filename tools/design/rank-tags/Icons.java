import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;

/**
 * Icônes 7x7 des tags, agrandies en 16x16 pour le site (qui les réduit en 7x7 en lisant les colonnes 0,2,4,6,10,12,14).
 * '#' = couleur principale, 'x' = couleur secondaire, '.' = transparent.
 */
public class Icons {
    static final int[][] CELLS = {{0, 1}, {2, 3}, {4, 5}, {6, 9}, {10, 11}, {12, 13}, {14, 15}};

    static String icon(String name, String[] p, int main, int second) throws IOException {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 7; y++)
            for (int x = 0; x < 7; x++) {
                char ch = p[y].charAt(x);
                if (ch == '.') continue;
                int rgb = 0xff000000 | (ch == '#' ? main : second);
                for (int sy = CELLS[y][0]; sy <= CELLS[y][1]; sy++)
                    for (int sx = CELLS[x][0]; sx <= CELLS[x][1]; sx++) img.setRGB(sx, sy, rgb);
            }
        ImageIO.write(img, "png", new File(name + ".png"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    public static void main(String[] a) throws Exception {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("pi", icon("icon_pi", new String[]{
                ".......",
                "#######",
                ".#...#.",
                ".#...#.",
                ".#...#.",
                ".#...#.",
                "#....##"}, 0xfef08a, 0));
        m.put("hourglass", icon("icon_hourglass", new String[]{
                "#######",
                ".#...#.",
                "..#x#..",
                "...#...",
                "..#x#..",
                ".#xxx#.",
                "#######"}, 0xe4e4e7, 0xfbbf24));
        m.put("skull", icon("icon_skull", new String[]{
                ".#####.",
                "#######",
                "#xx#xx#",
                "#xx#xx#",
                "###x###",
                ".#####.",
                ".#.#.#."}, 0xffffff, 0x3a1263));
        m.put("void", icon("icon_void", new String[]{
                "......#",
                "..####.",
                ".#..##.",
                ".#.#.#.",
                ".##..#.",
                ".####..",
                "#......"}, 0xc4b5fd, 0));
        StringBuilder js = new StringBuilder("{");
        for (var e : m.entrySet()) js.append('"').append(e.getKey()).append("\":\"").append(e.getValue()).append("\",");
        js.setLength(js.length() - 1);
        System.out.println(js.append('}'));
    }
}
