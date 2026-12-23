import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Random;

/**
 * Peint l'armure de Doom telle qu'elle est portée (plastron, jambières, bottes, cape), au format des armures du jeu, en 4
 * fois plus fin. À lancer depuis la racine du projet : java tools/design/DoomSkin.java . — écrit les textures du pack et
 * les fichiers equipment/doom.json et doom_inerte.json (la même, sans lumière). Dessin original.
 */
public class DoomSkin {

    static final int K = 4;
    static final int CLOTH = 0x1e7a43, CLOTH_DARK = 0x0f4427, STEEL = 0x9aa6a8, STEEL_DARK = 0x4b5552, GOLD = 0xcfa44a, LEATHER = 0x5a3a22, GLOW = 0x3dff8e, VOID = 0x0a120e;

    final BufferedImage img = new BufferedImage(64 * K, 32 * K, BufferedImage.TYPE_INT_ARGB);
    final Random r = new Random(12);
    final boolean lit;

    DoomSkin(boolean lit) {
        this.lit = lit;
    }

    static int mul(int rgb, double k) {
        int a = (int) Math.max(0, Math.min(255, (rgb >> 16 & 255) * k)), b = (int) Math.max(0, Math.min(255, (rgb >> 8 & 255) * k)), c = (int) Math.max(0, Math.min(255, (rgb & 255) * k));
        return a << 16 | b << 8 | c;
    }

    void px(int x, int y, int rgb, double k) {
        if (x >= 0 && y >= 0 && x < img.getWidth() && y < img.getHeight()) {
            img.setRGB(x, y, 0xFF000000 | mul(rgb, k));
        }
    }

    /** Une face de la boîte, en texels : x, y, largeur, hauteur. */
    record F(int x, int y, int w, int h) {
        F in(int dx, int dy, int w, int h) {
            return new F(x + dx, y + dy, w, h);
        }
    }

    static F face(int u, int v, int w, int h) {
        return new F(u * K, v * K, w * K, h * K);
    }

    /** Tissu : plis qui tombent, grain. */
    void cloth(F f, int rgb, double folds, double phase) {
        for (int y = 0; y < f.h; y++) {
            for (int x = 0; x < f.w; x++) {
                double u = (x + 0.5) / f.w;
                double k = 1 + 0.17 * Math.sin((u * folds + phase + 0.02 * Math.sin(y * 0.22)) * Math.PI * 2) + 0.05 * Math.sin((u * folds * 2.3 + phase) * Math.PI * 2);
                k *= 1.05 - 0.16 * y / f.h;
                k += (r.nextDouble() - 0.5) * 0.09;
                px(f.x + x, f.y + y, rgb, k);
            }
        }
    }

    /** Plaque de métal : biseau clair en haut et à gauche, sombre en bas et à droite, reflet au milieu. */
    void plate(F f, int rgb) {
        for (int y = 0; y < f.h; y++) {
            for (int x = 0; x < f.w; x++) {
                double u = (x + 0.5) / f.w;
                double k = 0.90 + 0.22 * Math.exp(-Math.pow((u - 0.38) / 0.2, 2)) - 0.10 * y / f.h + (r.nextDouble() - 0.5) * 0.07;
                if (y == 0 || x == 0) {
                    k += 0.16;
                }
                if (y == f.h - 1 || x == f.w - 1) {
                    k -= 0.28;
                }
                px(f.x + x, f.y + y, rgb, k);
            }
        }
    }

    void rect(F f, int rgb, double k) {
        for (int y = 0; y < f.h; y++) {
            for (int x = 0; x < f.w; x++) {
                px(f.x + x, f.y + y, rgb, k + (r.nextDouble() - 0.5) * 0.05);
            }
        }
    }

    void rivet(F f, int x, int y) {
        px(f.x + x, f.y + y, GOLD, 1.2);
        px(f.x + x + 1, f.y + y, GOLD, 0.95);
        px(f.x + x, f.y + y + 1, GOLD, 0.8);
        px(f.x + x + 1, f.y + y + 1, GOLD, 0.6);
    }

    void glow(F f, int x, int y, int w, int h) {
        for (int j = -1; j <= h; j++) {
            for (int i = -1; i <= w; i++) {
                boolean edge = i < 0 || j < 0 || i == w || j == h;
                px(f.x + x + i, f.y + y + j, edge ? VOID : lit ? GLOW : 0x24362d, edge ? 1 : i == w / 2 && lit ? 1.25 : 1);
            }
        }
    }

    void clasp(F f, int cx, int cy, double rad) {
        for (int y = (int) -rad - 1; y <= rad + 1; y++) {
            for (int x = (int) -rad - 1; x <= rad + 1; x++) {
                double d = Math.hypot(x + 0.5, y + 0.5);
                if (d <= rad + 0.6) {
                    double k = d > rad - 0.5 ? 0.55 : 1.05 - (x + y) * 0.05;
                    px(f.x + cx + x, f.y + cy + y, GOLD, d < rad * 0.35 ? 0.7 : k);
                }
            }
        }
    }

    void belt(F f, int y, boolean front) {
        rect(f.in(0, y, f.w, 5), LEATHER, 1);
        rect(f.in(0, y, f.w, 1), LEATHER, 1.35);
        rect(f.in(0, y + 4, f.w, 1), LEATHER, 0.6);
        if (front) {
            plate(f.in(f.w / 2 - 5, y - 1, 10, 7), GOLD);
            rect(f.in(f.w / 2 - 3, y + 1, 6, 3), GOLD, 0.6);
            glow(f, f.w / 2 - 1, y + 2, 2, 1);
        } else {
            for (int x = 3; x < f.w - 3; x += 9) {
                plate(f.in(x, y + 1, 6, 6), LEATHER);
                rect(f.in(x + 2, y + 2, 2, 1), GOLD, 1);
            }
        }
    }

    // ───────────────────────────── Corps ─────────────────────────────

    void body() {
        F front = face(20, 20, 8, 12), back = face(32, 20, 8, 12), right = face(16, 20, 4, 12), left = face(28, 20, 4, 12), top = face(20, 16, 8, 4), bottom = face(28, 16, 8, 4);
        cloth(front, CLOTH, 2.5, 0.1);
        cloth(back, CLOTH, 3, 0.4);
        cloth(right, CLOTH, 1.4, 0.2);
        cloth(left, CLOTH, 1.4, 0.7);
        plate(top, STEEL);
        cloth(bottom, CLOTH_DARK, 2, 0);
        // Col d'acier, rabats de la cape, deux agrafes d'or et leur chaîne
        plate(front.in(11, 0, 10, 5), STEEL);
        rect(front.in(13, 5, 6, 1), VOID, 1);
        for (int y = 0; y < 13; y++) {
            int w = Math.max(0, 9 - y * y / 16);
            for (int x = 0; x < w; x++) {
                double k = x == w - 1 ? 0.6 : 1.12 - x * 0.03 + (r.nextDouble() - 0.5) * 0.08;
                px(front.x + x, front.y + y, CLOTH, k);
                px(front.x + front.w - 1 - x, front.y + y, CLOTH, k);
            }
        }
        for (int x = 7; x <= 24; x++) {
            int y = 8 + (int) Math.round(2.6 * Math.sin((x - 7) / 17.0 * Math.PI));
            px(front.x + x, front.y + y, GOLD, x % 2 == 0 ? 1.15 : 0.75);
        }
        clasp(front, 6, 7, 3.2);
        clasp(front, 26, 7, 3.2);
        // Plis tirés vers la ceinture
        for (int s = 0; s < 2; s++) {
            for (int i = 0; i < 16; i++) {
                int x = s == 0 ? 9 + i / 4 : front.w - 10 - i / 4;
                px(front.x + x, front.y + 15 + i, CLOTH, 0.62);
                px(front.x + x + 1, front.y + 15 + i, CLOTH, 1.24);
            }
        }
        belt(front, 33, true);
        belt(back, 33, false);
        belt(right, 33, false);
        belt(left, 33, false);
        for (F f : new F[]{front, back, right, left}) {
            rect(f.in(0, f.h - 2, f.w, 1), GOLD, 1);
            rect(f.in(0, f.h - 1, f.w, 1), GOLD, 0.6);
        }
        rect(front.in(15, 39, 2, 7), CLOTH_DARK, 0.7);
    }

    // ───────────────────────────── Bras ─────────────────────────────

    void arms() {
        plate(face(44, 16, 4, 4), STEEL);
        rivet(face(44, 16, 4, 4), 3, 3);
        rivet(face(44, 16, 4, 4), 11, 11);
        rect(face(48, 16, 4, 4), STEEL_DARK, 0.8);
        for (int i = 0; i < 4; i++) {
            F f = face(40 + i * 4, 20, 4, 12);
            // Épaule : trois lames qui se recouvrent, filet d'or
            plate(f.in(0, 0, 16, 6), STEEL);
            plate(f.in(0, 6, 16, 4), STEEL);
            rect(f.in(0, 10, 16, 1), GOLD, 1.05);
            rect(f.in(0, 11, 16, 1), VOID, 1.2);
            // Haut du bras : mailles sombres puis deux plaques
            for (int y = 12; y < 20; y++) {
                for (int x = 0; x < 16; x++) {
                    px(f.x + x, f.y + y, STEEL_DARK, (x + y) % 3 == 0 ? 1.35 : (x + y) % 3 == 1 ? 0.95 : 0.6);
                }
            }
            plate(f.in(2, 13, 12, 6), STEEL);
            // Coude
            plate(f.in(0, 20, 16, 6), STEEL);
            clasp(f, 8, 23, 1.8);
            // Gantelet
            plate(f.in(0, 27, 16, 5), STEEL);
            rect(f.in(0, 26, 16, 1), VOID, 1.2);
            plate(f.in(1, 32, 14, 9), STEEL);
            rect(f.in(0, 32, 1, 9), STEEL_DARK, 0.7);
            rect(f.in(15, 32, 1, 9), STEEL_DARK, 0.7);
            if (i < 2) {
                glow(f, 7, 33, 2, 6);
            } else {
                rivet(f, 4, 35);
                rivet(f, 10, 35);
            }
            rect(f.in(0, 41, 16, 1), GOLD, 0.95);
            // Main : quatre doigts d'acier sombre
            for (int x = 0; x < 16; x++) {
                for (int y = 42; y < 48; y++) {
                    px(f.x + x, f.y + y, STEEL, (x % 4 == 3 ? 0.42 : 0.86) - (y - 42) * 0.03 + (y == 44 ? -0.18 : 0));
                }
            }
        }
    }

    // ───────────────────────────── Jambes ─────────────────────────────

    void boots() {
        rect(face(8, 16, 4, 4), STEEL_DARK, 0.6);
        glow(face(8, 16, 4, 4), 5, 4, 6, 8);
        for (int i = 0; i < 4; i++) {
            F f = face(i * 4, 20, 4, 12);
            plate(f.in(0, 25, 16, 4), STEEL);
            rect(f.in(0, 29, 16, 1), GOLD, 1);
            rect(f.in(0, 30, 16, 1), VOID, 1.1);
            plate(f.in(0, 31, 16, 9), STEEL);
            if (i == 1) {
                plate(f.in(5, 31, 6, 9), STEEL);
            }
            plate(f.in(0, 40, 16, 4), STEEL);
            rect(f.in(0, 44, 16, 4), STEEL_DARK, 0.75);
            rect(f.in(0, 44, 16, 1), STEEL_DARK, 1.2);
            rivet(f, 2, 41);
            rivet(f, 12, 41);
        }
    }

    void leggings() {
        F front = face(20, 20, 8, 12), back = face(32, 20, 8, 12), right = face(16, 20, 4, 12), left = face(28, 20, 4, 12);
        for (F f : new F[]{front, back, right, left}) {
            cloth(f.in(0, 26, f.w, 22), CLOTH, 2, 0.3);
            belt(f, 33, f == front);
        }
        rect(face(28, 16, 8, 4), CLOTH_DARK, 0.8);
        rect(face(8, 16, 4, 4), STEEL_DARK, 0.7);
        rect(face(4, 16, 4, 4), CLOTH_DARK, 1);
        for (int i = 0; i < 4; i++) {
            F f = face(i * 4, 20, 4, 12);
            // Cuisse d'acier sous le pan de la tunique
            plate(f.in(0, 0, 16, 22), STEEL);
            for (int y = 14; y < 22; y++) {
                for (int x = 0; x < 16; x++) {
                    if (y % 3 == 0) {
                        px(f.x + x, f.y + y, STEEL_DARK, 0.75);
                    }
                }
            }
            int hem = i == 2 ? 8 : 12;
            cloth(f.in(0, 0, 16, hem), CLOTH, 1.6, i * 0.27);
            rect(f.in(0, hem, 16, 1), GOLD, 1);
            rect(f.in(0, hem + 1, 16, 1), VOID, 1.1);
            if (i == 0) {
                glow(f, 7, 15, 2, 5);
            }
            // Genou
            plate(f.in(0, 22, 16, 7), STEEL);
            if (i == 1) {
                clasp(f, 8, 25, 2.4);
            }
            rect(f.in(0, 29, 16, 1), VOID, 1.1);
            plate(f.in(0, 30, 16, 12), STEEL);
            rect(f.in(0, 42, 16, 6), STEEL_DARK, 0.7);
        }
    }

    // ───────────────────────────── Cape ─────────────────────────────

    /** La cape : les deux pans d'élytres du jeu, qui s'ouvrent en vol. Extérieur vert, doublure sombre, bas effrangé. */
    void cape() {
        F inner = face(24, 2, 10, 20), outer = face(36, 2, 10, 20), a = face(22, 2, 2, 20), b = face(34, 2, 2, 20), top = face(24, 0, 10, 2), bottom = face(34, 0, 10, 2);
        cloth(outer, CLOTH, 3.2, 0.15);
        cloth(inner, CLOTH_DARK, 3.2, 0.5);
        cloth(a, CLOTH, 0.6, 0.1);
        cloth(b, CLOTH, 0.6, 0.4);
        plate(top, STEEL);
        rect(top.in(0, 0, top.w, 2), GOLD, 1);
        cloth(bottom, CLOTH_DARK, 3, 0.2);
        for (F f : new F[]{outer, inner}) {
            boolean o = f == outer;
            rect(f.in(0, 0, f.w, 3), o ? CLOTH : CLOTH_DARK, 1.2);
            rect(f.in(0, 3, f.w, 1), GOLD, 0.95);
            for (int y = 4; y < f.h - 9; y++) {
                px(f.x + 1, f.y + y, GOLD, y % 4 == 0 ? 0.7 : 1.05);
                px(f.x + f.w - 2, f.y + y, GOLD, y % 4 == 2 ? 0.7 : 1.05);
            }
            // Frange : des pointes de longueurs différentes
            int[] cut = {2, 4, 1, 3, 6, 2, 0, 3, 5, 1};
            for (int x = 0; x < f.w; x++) {
                int c = cut[x / 4 % cut.length] + Math.abs(x % 4 - 1);
                for (int y = f.h - c; y < f.h; y++) {
                    img.setRGB(f.x + x, f.y + y, 0);
                }
                px(f.x + x, f.y + f.h - c - 1, o ? CLOTH : CLOTH_DARK, 0.5);
            }
        }
    }

    static void save(BufferedImage i, File f) throws Exception {
        f.getParentFile().mkdirs();
        ImageIO.write(i, "png", f);
    }

    public static void main(String[] args) throws Exception {
        File root = new File(args.length > 0 ? args[0] : ".", "src/main/resources/pack/assets/xsmp");
        for (boolean lit : new boolean[]{true, false}) {
            String name = lit ? "doom" : "doom_inerte";
            DoomSkin main = new DoomSkin(lit);
            main.body();
            main.arms();
            main.boots();
            save(main.img, new File(root, "textures/entity/equipment/humanoid/" + name + ".png"));
            DoomSkin legs = new DoomSkin(lit);
            legs.leggings();
            save(legs.img, new File(root, "textures/entity/equipment/humanoid_leggings/" + name + ".png"));
            DoomSkin cape = new DoomSkin(lit);
            cape.cape();
            save(cape.img, new File(root, "textures/entity/equipment/wings/" + name + ".png"));
            File json = new File(root, "equipment/" + name + ".json");
            json.getParentFile().mkdirs();
            String t = "[{\"texture\":\"xsmp:" + name + "\"}]";
            java.nio.file.Files.writeString(json.toPath(), "{\"layers\":{\"humanoid\":" + t + ",\"humanoid_leggings\":" + t + ",\"wings\":" + t + "}}\n");
        }
        System.out.println("Armure de Doom peinte.");
    }
}
