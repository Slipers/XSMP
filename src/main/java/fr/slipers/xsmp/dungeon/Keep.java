package fr.slipers.xsmp.dungeon;

import fr.slipers.xsmp.profile.ProfileState;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Ce qu'on garde d'un joueur pendant qu'il est dans un monde à part (donjon, salle du trône, musée) : d'où il vient, son
 * inventaire s'il joue avec un équipement prêté, et le butin qui l'attend à la sortie. Toujours écrit sur le disque avant
 * de toucher à quoi que ce soit : après un plantage, il retrouve tout à sa connexion.
 */
final class Keep {

    static File folder;

    final UUID id;
    private String world;
    private double x;
    private double y;
    private double z;
    private float yaw;
    private float pitch;
    GameMode mode = GameMode.SURVIVAL;
    /** Null : il garde son propre équipement. */
    ProfileState state;
    final List<ItemStack> loot = new ArrayList<>();
    int xp;

    private Keep(UUID id) {
        this.id = id;
    }

    static Keep of(Player p, boolean lent) {
        return of(p, lent, p.getLocation());
    }

    /** {@code l} : là où il faudra le ramener. */
    static Keep of(Player p, boolean lent, Location l) {
        Keep k = new Keep(p.getUniqueId());
        k.world = l.getWorld().getName();
        k.x = l.getX();
        k.y = l.getY();
        k.z = l.getZ();
        k.yaw = l.getYaw();
        k.pitch = l.getPitch();
        k.mode = p.getGameMode();
        k.state = lent ? ProfileState.capture(p) : null;
        return k;
    }

    /** Il vient d'une salle du même monde : c'est de plus loin qu'il faudra le ramener. */
    void from(Keep first) {
        world = first.world;
        x = first.x;
        y = first.y;
        z = first.z;
        yaw = first.yaw;
        pitch = first.pitch;
        mode = first.mode;
    }

    /** D'où il vient (null si ce monde n'existe plus). */
    Location back() {
        World w = world == null ? null : Bukkit.getWorld(world);
        return w == null ? null : new Location(w, x, y, z, yaw, pitch);
    }

    private static File file(UUID id) {
        return new File(folder, id + ".yml");
    }

    static boolean exists(UUID id) {
        return file(id).isFile();
    }

    /** Faux si l'écriture a échoué : on ne touche alors à rien. */
    boolean save() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("monde", world);
        y.set("x", x);
        y.set("y", this.y);
        y.set("z", z);
        y.set("yaw", (double) yaw);
        y.set("pitch", (double) pitch);
        y.set("mode", mode.name());
        if (state != null) {
            state.save(y.createSection("etat"));
        }
        if (!loot.isEmpty()) {
            y.set("butin", ProfileState.encode(loot.toArray(ItemStack[]::new)));
            y.set("butin-taille", loot.size());
        }
        y.set("xp", xp);
        try {
            folder.mkdirs();
            y.save(file(id));
            return true;
        } catch (IOException e) {
            Bukkit.getLogger().severe("[XSMP] Donjons : impossible d'enregistrer l'état de " + id + " : " + e.getMessage());
            return false;
        }
    }

    static Keep load(UUID id) {
        File f = file(id);
        if (!f.isFile()) {
            return null;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        Keep k = new Keep(id);
        k.world = y.getString("monde");
        k.x = y.getDouble("x");
        k.y = y.getDouble("y");
        k.z = y.getDouble("z");
        k.yaw = (float) y.getDouble("yaw");
        k.pitch = (float) y.getDouble("pitch");
        try {
            k.mode = GameMode.valueOf(y.getString("mode", "SURVIVAL"));
        } catch (IllegalArgumentException e) {
            k.mode = GameMode.SURVIVAL;
        }
        k.state = y.isConfigurationSection("etat") ? ProfileState.load(y.getConfigurationSection("etat")) : null;
        String loot = y.getString("butin");
        if (loot != null) {
            for (ItemStack i : ProfileState.decode(loot, y.getInt("butin-taille", 54))) {
                if (i != null && !i.isEmpty()) {
                    k.loot.add(i);
                }
            }
        }
        k.xp = y.getInt("xp");
        return k;
    }

    void delete() {
        File f = file(id);
        if (f.exists() && !f.delete()) {
            f.deleteOnExit();
        }
    }
}
