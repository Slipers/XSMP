import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Le double animé d'un joueur (émotes) : bras et jambes coupés au coude et au genou, buste en deux. Chaque pixel du skin est
 * une facette blanche, que le serveur colore ({@code custom_model_data}) : rien à ajouter au pack pour un nouveau joueur.
 * À lancer depuis la racine du projet : java tools/design/AvatarDesigner.java . — écrit les modèles du pack, les squelettes
 * {@code rigs/joueur.json} (bras de 4 pixels) et {@code rigs/joueur_fin.json} (3 pixels), et {@code rigs/joueur_pixels.json} :
 * pour chaque morceau, d'où vient la couleur de chaque facette (décalage dans le patron du skin).
 * <p>
 * Repère : 1 pixel = 1 unité, +Y en haut, -Z devant, +X à droite du personnage.
 */
public class AvatarDesigner {

    /** Une facette : la case du modèle, le côté, et le pixel du patron d'où vient sa couleur. */
    record Facet(double x0, double y0, double z0, double x1, double y1, double z1, String side, int du, int dv) {
    }

    /** Une boîte du patron : largeur, profondeur ; {@code top} : la moitié du haut ; {@code y1} : où est son dessus par rapport au pivot. */
    static List<Facet> half(int w, int d, boolean top, double y1) {
        List<Facet> out = new ArrayList<>();
        double x0 = -w / 2.0, x1 = w / 2.0, z0 = -d / 2.0, z1 = d / 2.0;
        int h = 6, from = top ? 0 : 6;
        double y0 = y1 - h;
        for (int v = 0; v < h; v++) {
            double b = y1 - v - 1, t = y1 - v;
            int dv = d + from + v;
            for (int u = 0; u < w; u++) {
                out.add(new Facet(x1 - u - 1, b, z0, x1 - u, t, z1, "north", d + u, dv));
                out.add(new Facet(x0 + u, b, z0, x0 + u + 1, t, z1, "south", d + w + d + u, dv));
            }
            for (int u = 0; u < d; u++) {
                out.add(new Facet(x0, b, z1 - u - 1, x1, t, z1 - u, "east", u, dv));
                out.add(new Facet(x0, b, z0 + u, x1, t, z0 + u + 1, "west", d + w + u, dv));
            }
        }
        for (int v = 0; v < d; v++) {
            for (int u = 0; u < w; u++) {
                double a = x1 - u - 1, c = z1 - v - 1;
                // Le bout : dans le patron ; la coupe (coude, genou, taille) : le pixel du bord le plus proche
                boolean front = v >= d / 2;
                int cutU = front ? d + u : d + w + d + (w - 1 - u), cutV = d + (top ? 5 : 6);
                out.add(new Facet(a, y0, c, a + 1, y1, c + 1, "up", top ? d + u : cutU, top ? v : cutV));
                out.add(new Facet(a, y0, c, a + 1, y1, c + 1, "down", top ? cutU : d + w + u, top ? cutV : v));
            }
        }
        return out;
    }

    static String n(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    static String model(List<Facet> facets) {
        // Deux facettes opposées de la même case tiennent dans un seul élément
        Map<String, StringBuilder> cells = new LinkedHashMap<>();
        for (int i = 0; i < facets.size(); i++) {
            Facet f = facets.get(i);
            String cell = "{\"from\":[" + n(f.x0 + 8) + "," + n(f.y0 + 8) + "," + n(f.z0 + 8) + "],\"to\":[" + n(f.x1 + 8) + "," + n(f.y1 + 8) + "," + n(f.z1 + 8) + "],\"faces\":{";
            StringBuilder b = cells.computeIfAbsent(cell, k -> new StringBuilder());
            b.append(b.isEmpty() ? "" : ",").append("\"").append(f.side).append("\":{\"uv\":[0,0,1,1],\"texture\":\"#0\",\"tintindex\":").append(i).append("}");
        }
        StringBuilder out = new StringBuilder("{\"textures\":{\"0\":\"xsmp:item/rig/blanc\",\"particle\":\"xsmp:item/rig/blanc\"},\"elements\":[");
        boolean first = true;
        for (var e : cells.entrySet()) {
            out.append(first ? "" : ",").append(e.getKey()).append(e.getValue()).append("}}");
            first = false;
        }
        return out.append("]}").toString();
    }

    /** Sans skin (pas encore reçu) : un hologramme bleu, plus clair en haut. */
    static String item(String geo, List<Facet> facets) {
        StringBuilder out = new StringBuilder("{\"model\":{\"type\":\"minecraft:model\",\"model\":\"xsmp:item/rig/joueur/" + geo + "\",\"tints\":[");
        for (int i = 0; i < facets.size(); i++) {
            Facet f = facets.get(i);
            double k = 0.72 + 0.05 * (f.dv % 6) / 5 + ((f.du + f.dv) % 2 == 0 ? 0.06 : 0);
            int c = (int) (0x7f * k) << 16 | (int) (0xd4 * k) << 8 | (int) (0xff * k);
            out.append(i == 0 ? "" : ",").append("{\"type\":\"minecraft:custom_model_data\",\"index\":").append(i).append(",\"default\":").append(c).append("}");
        }
        return out.append("]}}").toString();
    }

    static void write(Path p, String s) throws IOException {
        Files.createDirectories(p.getParent());
        Files.writeString(p, s);
    }

    static String bone(String name, String parent, double x, double y, double z, String kind) {
        return "{\"name\":\"" + name + "\",\"parent\":" + (parent == null ? "null" : "\"" + parent + "\"") + ",\"pos\":[" + n(x) + "," + n(y) + "," + n(z)
                + "],\"rot\":[0,0,0],\"scale\":" + (kind.equals("slot") ? "0.625" : "1") + ",\"model\":" + kind.equals("model") + (kind.equals("skull") || kind.equals("slot") ? ",\"" + kind + "\":true" : "") + "}";
    }

    public static void main(String[] args) throws IOException {
        Path root = Path.of(args.length > 0 ? args[0] : ".").resolve("src/main/resources");
        Path pack = root.resolve("pack/assets/xsmp");
        BufferedImage white = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
        for (int i = 0; i < 256; i++) {
            white.setRGB(i % 16, i / 16, 0xffffff);
        }
        File blank = pack.resolve("textures/item/rig/blanc.png").toFile();
        blank.getParentFile().mkdirs();
        ImageIO.write(white, "png", blank);

        Map<String, List<Facet>> geo = new LinkedHashMap<>();
        geo.put("ventre", half(8, 4, false, 6));
        geo.put("torse", half(8, 4, true, 6));
        geo.put("bras4", half(4, 4, true, 2));
        geo.put("main4", half(4, 4, false, 0));
        geo.put("bras3", half(3, 4, true, 2));
        geo.put("main3", half(3, 4, false, 0));
        geo.put("cuisse", half(4, 4, true, 0));
        geo.put("pied", half(4, 4, false, 0));
        StringBuilder px = new StringBuilder("{");
        for (var e : geo.entrySet()) {
            write(pack.resolve("models/item/rig/joueur/" + e.getKey() + ".json"), model(e.getValue()));
            px.append(px.length() > 1 ? "," : "").append("\"").append(e.getKey()).append("\":[");
            for (int i = 0; i < e.getValue().size(); i++) {
                Facet f = e.getValue().get(i);
                px.append(i == 0 ? "" : ",").append(f.du).append(",").append(f.dv);
            }
            px.append("]");
        }
        write(root.resolve("rigs/joueur_pixels.json"), px.append("}").toString());

        for (boolean slim : new boolean[]{false, true}) {
            String name = slim ? "joueur_fin" : "joueur", s = slim ? "3" : "4";
            double shoulder = slim ? 5.5 : 6;
            Map<String, String> skin = new LinkedHashMap<>();
            skin.put("belly", "ventre");
            skin.put("chest", "torse");
            for (String side : new String[]{"r", "l"}) {
                skin.put("arm_" + side, "bras" + s);
                skin.put("fore_" + side, "main" + s);
                skin.put("leg_" + side, "cuisse");
                skin.put("shin_" + side, "pied");
            }
            for (var e : skin.entrySet()) {
                write(pack.resolve("items/rig/" + name + "/" + e.getKey() + ".json"), item(e.getValue(), geo.get(e.getValue())));
            }
            List<String> bones = new ArrayList<>(List.of(bone("root", null, 0, 0, 0, ""), bone("hips", "root", 0, 12, 0, ""),
                    bone("belly", "hips", 0, 0, 0, "model"), bone("chest", "belly", 0, 6, 0, "model"), bone("head", "chest", 0, 6, 0, "skull"),
                    bone("hat", "head", 0, 4, 0, "slot")));
            for (int k = 1; k >= -1; k -= 2) {
                String side = k > 0 ? "_r" : "_l";
                bones.add(bone("arm" + side, "chest", k * shoulder, 4, 0, "model"));
                bones.add(bone("fore" + side, "arm" + side, 0, -4, 0, "model"));
                bones.add(bone("leg" + side, "hips", k * 2, 0, 0, "model"));
                bones.add(bone("shin" + side, "leg" + side, 0, -6, 0, "model"));
            }
            write(root.resolve("rigs/" + name + ".json"), "{\"name\":\"" + name + "\",\"path\":\"rig/" + name + "\",\"bones\":[" + String.join(",", bones) + "]}");
        }
        geo.forEach((k, v) -> System.out.println(k + " : " + v.size() + " facettes"));
    }
}
