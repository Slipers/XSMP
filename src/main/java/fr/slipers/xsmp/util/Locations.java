package fr.slipers.xsmp.util;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * Affichage des positions : coordonnées, dimension, conversion Nether, flèche de direction.
 */
public final class Locations {

    private static final String[] ARROWS = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};

    private Locations() {
    }

    public static String coords(Location loc) {
        return loc.getBlockX() + " " + loc.getBlockY() + " " + loc.getBlockZ();
    }

    public static String dimension(World world) {
        if (world == null) {
            return "?";
        }
        return switch (world.getEnvironment()) {
            case NORMAL -> "Overworld";
            case NETHER -> "Nether";
            case THE_END -> "End";
            default -> world.getName();
        };
    }

    /** Couleur MiniMessage associée à la dimension. */
    public static String dimensionColor(World world) {
        if (world == null) {
            return "gray";
        }
        return switch (world.getEnvironment()) {
            case NETHER -> "red";
            case THE_END -> "light_purple";
            default -> "green";
        };
    }

    /** Équivalent dans l'autre dimension (Overworld ↔ Nether), ou null. */
    public static String netherEquivalent(Location loc) {
        if (loc.getWorld() == null) {
            return null;
        }
        return switch (loc.getWorld().getEnvironment()) {
            case NORMAL -> "Nether : " + Math.floorDiv(loc.getBlockX(), 8) + " " + loc.getBlockY() + " " + Math.floorDiv(loc.getBlockZ(), 8);
            case NETHER -> "Overworld : " + loc.getBlockX() * 8 + " " + loc.getBlockY() + " " + loc.getBlockZ() * 8;
            default -> null;
        };
    }

    /** Flèche indiquant la direction de la cible par rapport à l'endroit où regarde le joueur. */
    public static String arrow(Player player, Location target) {
        Location from = player.getLocation();
        double dx = target.getX() - from.getX();
        double dz = target.getZ() - from.getZ();
        double targetYaw = Math.toDegrees(Math.atan2(-dx, dz));
        double relative = targetYaw - from.getYaw();
        int index = (int) Math.floorMod(Math.round(relative / 45.0), 8L);
        return ARROWS[index];
    }

    /** Commande de copie (presse-papier) au format MiniMessage. */
    public static String copyButton(String text) {
        return "<click:copy_to_clipboard:'" + text + "'><hover:show_text:'<gray>Clique pour copier <white>" + text + "</white>'>"
                + "<aqua>[Copier]</aqua></hover></click>";
    }
}
