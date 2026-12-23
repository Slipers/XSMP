package fr.slipers.xsmp.profile;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Tout ce qu'un profil garde d'un joueur : inventaire (armure et main gauche comprises), coffre de l'Ender,
 * XP, vie, faim, effets, mode de jeu et position.
 */
public final class ProfileState {

    String inventory;
    String ender;
    int level;
    float exp;
    double health = 20;
    int food = 20;
    float saturation = 5;
    String gameMode = "SURVIVAL";
    final List<PotionEffect> effects = new ArrayList<>();
    UUID worldId;
    String world;
    double x;
    double y;
    double z;
    float yaw;
    float pitch;
    int items;

    /** Photo de l'état actuel du joueur. */
    public static ProfileState capture(Player p) {
        ProfileState s = new ProfileState();
        ItemStack[] contents = p.getInventory().getContents();
        s.items = count(contents);
        s.inventory = encode(contents);
        s.ender = encode(p.getEnderChest().getContents());
        s.level = p.getLevel();
        s.exp = p.getExp();
        s.health = p.getHealth();
        s.food = p.getFoodLevel();
        s.saturation = p.getSaturation();
        s.gameMode = p.getGameMode().name();
        s.effects.addAll(p.getActivePotionEffects());
        Location l = p.getLocation();
        s.worldId = l.getWorld().getUID();
        s.world = l.getWorld().getName();
        s.x = l.getX();
        s.y = l.getY();
        s.z = l.getZ();
        s.yaw = l.getYaw();
        s.pitch = l.getPitch();
        return s;
    }

    /** Profil tout neuf : rien dans les poches, vie et faim pleines, même mode de jeu, sans position. */
    public static ProfileState fresh(Player p) {
        ProfileState s = new ProfileState();
        s.gameMode = p.getGameMode().name();
        return s;
    }

    /** Met le joueur dans cet état (la position est gérée à part, voir {@link #location()}). */
    public void apply(Player p) {
        p.getInventory().setContents(decode(inventory, p.getInventory().getSize()));
        p.getEnderChest().setContents(decode(ender, p.getEnderChest().getSize()));
        p.setLevel(Math.max(0, level));
        p.setExp(Math.max(0f, Math.min(0.9999f, exp)));
        for (PotionEffect e : p.getActivePotionEffects()) {
            p.removePotionEffect(e.getType());
        }
        for (PotionEffect e : effects) {
            p.addPotionEffect(e);
        }
        AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
        double maxHealth = max == null ? 20 : max.getValue();
        p.setHealth(Math.max(1, Math.min(maxHealth, health)));
        p.setFoodLevel(Math.max(0, Math.min(20, food)));
        p.setSaturation(Math.max(0, saturation));
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.setGameMode(gameMode());
        p.updateInventory();
    }

    public GameMode gameMode() {
        try {
            return GameMode.valueOf(gameMode);
        } catch (RuntimeException e) {
            return GameMode.SURVIVAL;
        }
    }

    /** Position gardée (null si aucune ou si le monde n'existe plus). */
    public Location location() {
        World w = worldId == null ? null : Bukkit.getWorld(worldId);
        if (w == null && world != null) {
            w = Bukkit.getWorld(world);
        }
        return w == null ? null : new Location(w, x, y, z, yaw, pitch);
    }

    public int itemCount() {
        return items;
    }

    public int level() {
        return level;
    }

    public String worldName() {
        return world;
    }

    // ───────────────────────────── Fichier ─────────────────────────────

    public void save(ConfigurationSection s) {
        s.set("inventory", inventory);
        s.set("ender", ender);
        s.set("items", items);
        s.set("level", level);
        s.set("exp", (double) exp);
        s.set("health", health);
        s.set("food", food);
        s.set("saturation", (double) saturation);
        s.set("gamemode", gameMode.toLowerCase(Locale.ROOT));
        s.set("effects", effects.isEmpty() ? null : new ArrayList<>(effects));
        if (world != null) {
            s.set("location.world", world);
            s.set("location.world-id", worldId == null ? null : worldId.toString());
            s.set("location.x", x);
            s.set("location.y", y);
            s.set("location.z", z);
            s.set("location.yaw", (double) yaw);
            s.set("location.pitch", (double) pitch);
        } else {
            s.set("location", null);
        }
    }

    public static ProfileState load(ConfigurationSection s) {
        ProfileState st = new ProfileState();
        if (s == null) {
            return st;
        }
        st.inventory = s.getString("inventory");
        st.ender = s.getString("ender");
        st.items = s.getInt("items");
        st.level = s.getInt("level");
        st.exp = (float) s.getDouble("exp");
        st.health = s.getDouble("health", 20);
        st.food = s.getInt("food", 20);
        st.saturation = (float) s.getDouble("saturation", 5);
        st.gameMode = s.getString("gamemode", "survival").toUpperCase(Locale.ROOT);
        List<?> list = s.getList("effects");
        if (list != null) {
            for (Object o : list) {
                if (o instanceof PotionEffect e) {
                    st.effects.add(e);
                }
            }
        }
        if (s.isConfigurationSection("location")) {
            st.world = s.getString("location.world");
            String id = s.getString("location.world-id");
            try {
                st.worldId = id == null ? null : UUID.fromString(id);
            } catch (IllegalArgumentException e) {
                st.worldId = null;
            }
            st.x = s.getDouble("location.x");
            st.y = s.getDouble("location.y");
            st.z = s.getDouble("location.z");
            st.yaw = (float) s.getDouble("location.yaw");
            st.pitch = (float) s.getDouble("location.pitch");
        }
        return st;
    }

    private static int count(ItemStack[] items) {
        int n = 0;
        for (ItemStack i : items) {
            if (i != null && !i.isEmpty()) {
                n++;
            }
        }
        return n;
    }

    public static String encode(ItemStack[] contents) {
        ItemStack[] copy = new ItemStack[contents.length];
        for (int i = 0; i < contents.length; i++) {
            copy[i] = contents[i] == null ? ItemStack.empty() : contents[i];
        }
        return Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(copy));
    }

    public static ItemStack[] decode(String data, int size) {
        ItemStack[] target = new ItemStack[size];
        if (data == null || data.isEmpty()) {
            return target;
        }
        ItemStack[] items = ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(data));
        System.arraycopy(items, 0, target, 0, Math.min(items.length, size));
        return target;
    }
}
