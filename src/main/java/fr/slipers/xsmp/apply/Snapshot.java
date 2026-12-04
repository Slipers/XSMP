package fr.slipers.xsmp.apply;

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
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * Ce qu'un joueur avait avant d'entrer en salle d'attente (stuff, XP, vie, position, mode de jeu, effets).
 * Rendu tel quel quand sa candidature est acceptée : il reprend là où il s'était arrêté.
 */
public final class Snapshot {

    private String inventory;
    private String world;
    private double x;
    private double y;
    private double z;
    private float yaw;
    private float pitch;
    private String gameMode;
    private int level;
    private float exp;
    private double health;
    private int food;
    private float saturation;
    private int fireTicks;
    private final List<PotionEffect> effects = new ArrayList<>();
    /** Jamais venu avant : à l'acceptation il apparaît au point de sa faction (ou au spawn). */
    private boolean newPlayer;

    public static Snapshot of(Player p, boolean newPlayer) {
        Snapshot s = new Snapshot();
        ItemStack[] contents = p.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            if (contents[i] == null) {
                contents[i] = ItemStack.empty();
            }
        }
        s.inventory = Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(contents));
        Location l = p.getLocation();
        s.world = l.getWorld().getName();
        s.x = l.getX();
        s.y = l.getY();
        s.z = l.getZ();
        s.yaw = l.getYaw();
        s.pitch = l.getPitch();
        s.gameMode = p.getGameMode().name();
        s.level = p.getLevel();
        s.exp = p.getExp();
        s.health = p.getHealth();
        s.food = p.getFoodLevel();
        s.saturation = p.getSaturation();
        s.fireTicks = Math.max(0, p.getFireTicks());
        s.effects.addAll(p.getActivePotionEffects());
        s.newPlayer = newPlayer;
        return s;
    }

    public boolean newPlayer() {
        return newPlayer;
    }

    /** Position sauvegardée (null si le monde n'existe plus). */
    public Location location() {
        World w = world == null ? null : Bukkit.getWorld(world);
        return w == null ? null : new Location(w, x, y, z, yaw, pitch);
    }

    public GameMode gameMode() {
        try {
            return GameMode.valueOf(gameMode);
        } catch (RuntimeException e) {
            return GameMode.SURVIVAL;
        }
    }

    /** Rend le stuff, l'XP, la vie, la faim et les effets (la position et le mode sont gérés à part). */
    public void restoreState(Player p) {
        if (inventory != null) {
            try {
                ItemStack[] items = ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(inventory));
                ItemStack[] target = new ItemStack[p.getInventory().getSize()];
                System.arraycopy(items, 0, target, 0, Math.min(items.length, target.length));
                p.getInventory().setContents(target);
            } catch (RuntimeException e) {
                Bukkit.getLogger().warning("[XSMP] Stuff de " + p.getName() + " illisible : " + e.getMessage());
            }
        }
        p.setLevel(level);
        p.setExp(Math.max(0f, Math.min(0.9999f, exp)));
        AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
        double maxHealth = max == null ? 20 : max.getValue();
        p.setHealth(Math.max(1, Math.min(maxHealth, health)));
        p.setFoodLevel(food);
        p.setSaturation(saturation);
        p.setFireTicks(fireTicks);
        for (PotionEffect e : effects) {
            p.addPotionEffect(e);
        }
    }

    public void save(ConfigurationSection s) {
        s.set("inventory", inventory);
        s.set("location", world + ";" + x + ";" + y + ";" + z + ";" + yaw + ";" + pitch);
        s.set("gamemode", gameMode.toLowerCase(Locale.ROOT));
        s.set("level", level);
        s.set("exp", (double) exp);
        s.set("health", health);
        s.set("food", food);
        s.set("saturation", (double) saturation);
        s.set("fire", fireTicks == 0 ? null : fireTicks);
        s.set("effects", effects.isEmpty() ? null : new ArrayList<>(effects));
        s.set("new-player", newPlayer);
    }

    public static Snapshot load(ConfigurationSection s) {
        Snapshot snap = new Snapshot();
        snap.inventory = s.getString("inventory");
        String[] p = s.getString("location", "").split(";");
        if (p.length == 6) {
            try {
                snap.world = p[0];
                snap.x = Double.parseDouble(p[1]);
                snap.y = Double.parseDouble(p[2]);
                snap.z = Double.parseDouble(p[3]);
                snap.yaw = Float.parseFloat(p[4]);
                snap.pitch = Float.parseFloat(p[5]);
            } catch (NumberFormatException e) {
                snap.world = null;
            }
        }
        snap.gameMode = s.getString("gamemode", "survival").toUpperCase(Locale.ROOT);
        snap.level = s.getInt("level");
        snap.exp = (float) s.getDouble("exp");
        snap.health = s.getDouble("health", 20);
        snap.food = s.getInt("food", 20);
        snap.saturation = (float) s.getDouble("saturation", 5);
        snap.fireTicks = s.getInt("fire");
        List<?> list = s.getList("effects");
        if (list != null) {
            for (Object o : list) {
                if (o instanceof PotionEffect e) {
                    snap.effects.add(e);
                }
            }
        }
        snap.newPlayer = s.getBoolean("new-player");
        return snap;
    }

    static boolean hasItems(Collection<ItemStack> items) {
        return items.stream().anyMatch(i -> i != null && !i.isEmpty());
    }
}
