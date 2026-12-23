package fr.slipers.xsmp.rig;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.profile.PlayerTextures;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Le double animé d'un joueur, avec son vrai skin : chaque pixel est une facette du modèle, colorée ici (voir
 * {@code tools/design/AvatarDesigner.java}). Le skin est lu une fois chez Mojang, en arrière-plan ; en attendant (ou sans
 * skin), le double est un hologramme bleu.
 */
public final class Avatar {

    /** Un pixel du personnage, en blocs : le jeu dessine un joueur à 15/16 de sa taille. */
    public static final float SCALE = 0.9375f;

    /** Les morceaux habillés d'un skin : l'os, et son objet coloré. */
    private record Suit(Map<String, ItemStack> parts) {
    }

    /** Où est un membre dans le skin : couche du dessous, couche du dessus. */
    private record Net(int u, int v, int overU, int overV) {
    }

    private static final Map<String, Net> NETS = Map.of("belly", new Net(16, 16, 16, 32), "chest", new Net(16, 16, 16, 32),
            "arm_r", new Net(40, 16, 40, 32), "fore_r", new Net(40, 16, 40, 32), "arm_l", new Net(32, 48, 48, 48), "fore_l", new Net(32, 48, 48, 48),
            "leg_r", new Net(0, 16, 0, 32), "shin_r", new Net(0, 16, 0, 32), "leg_l", new Net(16, 48, 0, 48), "shin_l", new Net(16, 48, 0, 48));

    private static final Map<String, int[]> PIXELS = new HashMap<>();
    private static final Map<String, Suit> SUITS = new ConcurrentHashMap<>(new LinkedHashMap<>());
    /** Skins en cours de lecture : ce qu'il faudra habiller une fois arrivés. */
    private static final Map<String, List<Consumer<Suit>>> WAITING = new HashMap<>();

    static {
        try (InputStream in = Avatar.class.getResourceAsStream("/rigs/joueur_pixels.json")) {
            JsonObject root = JsonParser.parseReader(new InputStreamReader(java.util.Objects.requireNonNull(in), StandardCharsets.UTF_8)).getAsJsonObject();
            for (String k : root.keySet()) {
                JsonArray a = root.getAsJsonArray(k);
                int[] px = new int[a.size()];
                for (int i = 0; i < px.length; i++) {
                    px[i] = a.get(i).getAsInt();
                }
                PIXELS.put(k, px);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Avatar() {
    }

    private static boolean slim(Player p) {
        PlayerTextures t = p.getPlayerProfile().getTextures();
        return t.getSkin() != null && t.getSkinModel() == PlayerTextures.SkinModel.SLIM;
    }

    /** Le double de ce joueur, posé ici (pieds), habillé tout de suite ou dès que son skin est arrivé. */
    public static Rig spawn(Plugin plugin, Player p, Location at, float yaw, float scale, int smooth, Consumer<Pose> start, Consumer<ItemDisplay> setup) {
        boolean slim = slim(p);
        Rig rig = new Rig(slim ? "joueur_fin" : "joueur", at, yaw, scale, smooth, start, setup);
        rig.dress("head", head(p.getPlayerProfile()));
        URL url = p.getPlayerProfile().getTextures().getSkin();
        if (url == null) {
            return rig;
        }
        String key = url + (slim ? "#fin" : "");
        Consumer<Suit> dress = s -> {
            if (rig.valid()) {
                s.parts().forEach(rig::dress);
            }
        };
        Suit known = SUITS.get(key);
        if (known != null) {
            dress.accept(known);
            return rig;
        }
        List<Consumer<Suit>> queue = WAITING.get(key);
        if (queue != null) {
            queue.add(dress);
            return rig;
        }
        WAITING.put(key, new ArrayList<>(List.of(dress)));
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Suit suit = null;
            try {
                suit = tailor(read(url), slim);
            } catch (IOException | RuntimeException e) {
                plugin.getLogger().info("[Émotes] Skin illisible (" + e.getMessage() + ") : hologramme à la place.");
            }
            Suit ready = suit;
            Bukkit.getScheduler().runTask(plugin, () -> {
                List<Consumer<Suit>> all = WAITING.remove(key);
                if (ready == null || all == null) {
                    return;
                }
                if (SUITS.size() > 60) {
                    SUITS.clear();
                }
                SUITS.put(key, ready);
                all.forEach(c -> c.accept(ready));
            });
        });
        return rig;
    }

    private static BufferedImage read(URL url) throws IOException {
        URI uri = URI.create(url.toString().replaceFirst("^http:", "https:"));
        URLConnection c = uri.toURL().openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(5000);
        try (InputStream in = c.getInputStream()) {
            BufferedImage img = ImageIO.read(in);
            if (img == null || img.getWidth() != 64 || img.getHeight() != 64 && img.getHeight() != 32) {
                throw new IOException("format inconnu");
            }
            return img;
        }
    }

    private static ItemStack head(PlayerProfile profile) {
        ItemStack stack = new ItemStack(Material.PLAYER_HEAD);
        stack.editMeta(SkullMeta.class, m -> m.setPlayerProfile(profile));
        return stack;
    }

    /** Coupe le costume de ce skin : une couleur par facette, la couche du dessus cousue sur celle du dessous. */
    static Suit tailor(BufferedImage img, boolean slim) {
        BufferedImage skin = img.getHeight() == 32 ? modern(img) : img;
        Map<String, ItemStack> parts = new HashMap<>();
        String rig = slim ? "joueur_fin" : "joueur";
        NETS.forEach((bone, net) -> {
            List<Color> colors = java.util.Arrays.stream(colors(skin, slim, bone)).mapToObj(Color::fromRGB).toList();
            ItemStack stack = new ItemStack(Material.PAPER);
            stack.editMeta(m -> {
                m.setItemModel(new NamespacedKey("xsmp", "rig/" + rig + "/" + bone));
                var data = m.getCustomModelDataComponent();
                data.setColors(colors);
                m.setCustomModelDataComponent(data);
            });
            parts.put(bone, stack);
        });
        return new Suit(parts);
    }

    /** Le modèle de ce membre. */
    static String geo(String bone, boolean slim) {
        return switch (bone) {
            case "belly" -> "ventre";
            case "chest" -> "torse";
            case "arm_r", "arm_l" -> slim ? "bras3" : "bras4";
            case "fore_r", "fore_l" -> slim ? "main3" : "main4";
            case "leg_r", "leg_l" -> "cuisse";
            default -> "pied";
        };
    }

    /** La couleur de chaque facette de ce membre, dans ce skin (64 × 64). */
    static int[] colors(BufferedImage skin, boolean slim, String bone) {
        Net net = NETS.get(bone);
        int[] px = PIXELS.get(geo(bone, slim));
        int[] out = new int[px.length / 2];
        for (int i = 0; i < out.length; i++) {
            int over = skin.getRGB(net.overU + px[2 * i], net.overV + px[2 * i + 1]);
            out[i] = (over >>> 24 >= 128 ? over : skin.getRGB(net.u + px[2 * i], net.v + px[2 * i + 1])) & 0xffffff;
        }
        return out;
    }

    /** Un skin d'avant 2014 (64 × 32) : le bras et la jambe gauches sont ceux de droite, vus dans un miroir. */
    static BufferedImage modern(BufferedImage old) {
        BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 64; x++) {
                img.setRGB(x, y, old.getRGB(x, y));
            }
        }
        // Faces du patron (x, y, largeur, hauteur), et où va leur reflet : les côtés intérieur et extérieur s'échangent
        int[][] faces = {{4, 0, 4, 4, 4, 0}, {8, 0, 4, 4, 8, 0}, {0, 4, 4, 12, 8, 4}, {4, 4, 4, 12, 4, 4}, {8, 4, 4, 12, 0, 4}, {12, 4, 4, 12, 12, 4}};
        for (int[] limb : new int[][]{{0, 16, 16, 48}, {40, 16, 32, 48}}) {
            for (int[] f : faces) {
                for (int y = 0; y < f[3]; y++) {
                    for (int x = 0; x < f[2]; x++) {
                        img.setRGB(limb[2] + f[4] + f[2] - 1 - x, limb[3] + f[5] + y, old.getRGB(limb[0] + f[0] + x, limb[1] + f[1] + y));
                    }
                }
            }
        }
        return img;
    }
}
