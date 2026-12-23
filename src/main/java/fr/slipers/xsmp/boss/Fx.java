package fr.slipers.xsmp.boss;

import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** Effets communs aux créatures : traits, cercles, ondes de particules. */
public final class Fx {

    private Fx() {
    }

    public static Particle.DustOptions dust(int rgb, double size) {
        return new Particle.DustOptions(Color.fromRGB(rgb), (float) size);
    }

    public static void line(World w, Vector from, Vector to, Particle.DustOptions dust, double step) {
        Vector d = to.clone().subtract(from);
        double len = d.length();
        if (len < 0.01) {
            return;
        }
        d.multiply(1 / len);
        for (double t = 0; t <= len; t += step) {
            w.spawnParticle(Particle.DUST, from.getX() + d.getX() * t, from.getY() + d.getY() * t, from.getZ() + d.getZ() * t, 1, 0, 0, 0, 0, dust);
        }
    }

    /** Un cercle au sol. */
    public static void ring(Location c, double r, Particle.DustOptions dust, double step) {
        int n = (int) Math.max(8, Math.min(160, 2 * Math.PI * r / step));
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            c.getWorld().spawnParticle(Particle.DUST, c.getX() + Math.cos(a) * r, c.getY() + 0.12, c.getZ() + Math.sin(a) * r, 1, 0, 0, 0, 0, dust);
        }
    }

    /** Un cercle de colonnes de poussière (le front d'une onde). */
    public static void wave(Location c, double r, BlockData block) {
        int n = (int) Math.min(90, r * 6);
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            c.getWorld().spawnParticle(Particle.DUST_PILLAR, c.getX() + Math.cos(a) * r, c.getY() + 0.1, c.getZ() + Math.sin(a) * r, 2, 0.1, 0, 0.1, 0, block);
        }
    }

    /** Un joueur qui peut recevoir un coup. */
    public static boolean vulnerable(Player p) {
        return !p.isDead() && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE);
    }

    /** Direction à plat de {@code from} vers {@code to} (nulle s'ils se touchent). */
    public static Vector flat(Location from, Location to) {
        Vector v = to.toVector().subtract(from.toVector()).setY(0);
        return v.lengthSquared() > 0.0001 ? v.normalize() : new Vector();
    }

    /** Orientation (yaw) pour regarder de {@code from} vers {@code to}. */
    public static float yaw(Location from, Location to) {
        return (float) Math.toDegrees(Math.atan2(-(to.getX() - from.getX()), to.getZ() - from.getZ()));
    }
}
