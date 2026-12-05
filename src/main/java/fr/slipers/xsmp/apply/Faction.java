package fr.slipers.xsmp.apply;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Faction attribuée à un joueur accepté : tag coloré (optionnel), point d'apparition, chat de faction.
 */
public final class Faction {

    /** Couleurs proposées dans le menu (clic pour passer à la suivante) et leur laine pour l'icône. */
    public static final List<String> COLORS = List.of("#ff5e62", "#ffb347", "#ffe066", "#7bed9f", "#2ed573", "#7fe7ff",
            "#1e90ff", "#a29bfe", "#b87dff", "#ff7aa8", "#ffffff", "#a4b0be");
    private static final List<Material> WOOLS = List.of(Material.RED_WOOL, Material.ORANGE_WOOL, Material.YELLOW_WOOL, Material.LIME_WOOL,
            Material.GREEN_WOOL, Material.LIGHT_BLUE_WOOL, Material.BLUE_WOOL, Material.PURPLE_WOOL, Material.MAGENTA_WOOL,
            Material.PINK_WOOL, Material.WHITE_WOOL, Material.LIGHT_GRAY_WOOL);
    private static final List<Material> BANNERS = List.of(Material.RED_BANNER, Material.ORANGE_BANNER, Material.YELLOW_BANNER, Material.LIME_BANNER,
            Material.GREEN_BANNER, Material.LIGHT_BLUE_BANNER, Material.BLUE_BANNER, Material.PURPLE_BANNER, Material.MAGENTA_BANNER,
            Material.PINK_BANNER, Material.WHITE_BANNER, Material.LIGHT_GRAY_BANNER);

    /** Faction spéciale des joueurs solo : pas de chat de faction, pas de claims. */
    public static final String WILDERNESS = "wilderness";

    private final String id;
    private String name;
    private String color;
    private boolean tagVisible = true;
    private boolean chat = true;
    private String spawnWorld;
    private double x;
    private double y;
    private double z;
    private float yaw;
    private float pitch;

    public Faction(String id, String name, String color) {
        this.id = id;
        this.name = name;
        this.color = COLORS.contains(color) ? color : COLORS.getFirst();
    }

    public boolean isWilderness() {
        return WILDERNESS.equals(id);
    }

    public String id() {
        return id;
    }

    public String name() {
        return name;
    }

    public void name(String name) {
        this.name = name;
    }

    public String color() {
        return color;
    }

    public void color(String value) {
        if (COLORS.contains(value)) {
            color = value;
        }
    }

    public void nextColor(boolean backwards) {
        int i = COLORS.indexOf(color);
        color = COLORS.get(Math.floorMod(i + (backwards ? -1 : 1), COLORS.size()));
    }

    public Material wool() {
        return WOOLS.get(Math.max(0, COLORS.indexOf(color)));
    }

    public Material banner() {
        return BANNERS.get(Math.max(0, COLORS.indexOf(color)));
    }

    public boolean tagVisible() {
        return tagVisible;
    }

    public void tagVisible(boolean value) {
        this.tagVisible = value;
    }

    public boolean chat() {
        return chat;
    }

    public void chat(boolean value) {
        this.chat = value;
    }

    /** "[Nom]" en couleur (MiniMessage). */
    public String tag() {
        return "<" + color + ">[" + net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().escapeTags(name) + "]</" + color + ">";
    }

    public Location spawn() {
        if (spawnWorld == null) {
            return null;
        }
        World world = Bukkit.getWorld(spawnWorld);
        return world == null ? null : new Location(world, x, y, z, yaw, pitch);
    }

    public String spawnLabel() {
        return spawnWorld == null ? null : spawnWorld + " " + Math.round(x) + " " + Math.round(y) + " " + Math.round(z);
    }

    public void spawn(Location location) {
        if (location == null) {
            spawnWorld = null;
            return;
        }
        spawnWorld = location.getWorld().getName();
        x = location.getX();
        y = location.getY();
        z = location.getZ();
        yaw = location.getYaw();
        pitch = location.getPitch();
    }

    public Map<String, Object> serialize() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", name);
        map.put("color", color);
        map.put("tag", tagVisible);
        map.put("chat", chat);
        if (spawnWorld != null) {
            map.put("spawn", spawnWorld + ";" + x + ";" + y + ";" + z + ";" + yaw + ";" + pitch);
        }
        return map;
    }

    public static Faction deserialize(String id, Map<?, ?> map) {
        Object name = map.get("name");
        Object color = map.get("color");
        Faction f = new Faction(id, name == null ? id : name.toString(), color == null ? COLORS.getFirst() : color.toString());
        f.tagVisible = !Boolean.FALSE.equals(map.get("tag"));
        f.chat = !Boolean.FALSE.equals(map.get("chat"));
        if (map.get("spawn") instanceof String s) {
            String[] p = s.split(";");
            try {
                f.spawnWorld = p[0];
                f.x = Double.parseDouble(p[1]);
                f.y = Double.parseDouble(p[2]);
                f.z = Double.parseDouble(p[3]);
                f.yaw = Float.parseFloat(p[4]);
                f.pitch = Float.parseFloat(p[5]);
            } catch (RuntimeException e) {
                f.spawnWorld = null;
            }
        }
        return f;
    }
}
