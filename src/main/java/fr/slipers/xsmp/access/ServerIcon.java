package fr.slipers.xsmp.access;

import fr.slipers.xsmp.XSMPPlugin;
import org.bukkit.Bukkit;
import org.bukkit.util.CachedServerIcon;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;

/**
 * Icône du serveur dans la liste des serveurs Minecraft (à côté du MOTD) : le logo XSMP intégré au plugin,
 * ou plugins/XSMP/server-icon.png s'il existe (n'importe quelle image carrée, réduite en 64 × 64).
 */
public final class ServerIcon {

    public static final String CUSTOM_FILE = "server-icon.png";

    private final XSMPPlugin plugin;
    private CachedServerIcon icon;
    private String source = "aucune";

    public ServerIcon(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean enabled() {
        return plugin.getConfig().getBoolean("access.motd.icon", true);
    }

    /** null si désactivée ou illisible. */
    public CachedServerIcon icon() {
        return enabled() ? icon : null;
    }

    /** "logo XSMP" ou "plugins/XSMP/server-icon.png". */
    public String source() {
        return source;
    }

    public void load() {
        icon = null;
        source = "aucune";
        File custom = new File(plugin.getDataFolder(), CUSTOM_FILE);
        try {
            BufferedImage image;
            if (custom.isFile()) {
                image = ImageIO.read(custom);
                source = "plugins/XSMP/" + CUSTOM_FILE;
            } else {
                boolean noel = plugin.christmas() != null && plugin.christmas().active();
                try (InputStream in = plugin.getResource(noel ? "server-icon-noel.png" : CUSTOM_FILE)) {
                    image = in == null ? null : ImageIO.read(in);
                }
                source = noel ? "logo XSMP de Noël" : "logo XSMP";
            }
            if (image == null) {
                throw new IllegalStateException("image illisible");
            }
            icon = Bukkit.loadServerIcon(to64(image));
        } catch (Exception e) {
            plugin.getLogger().warning("Icône du serveur impossible à charger (" + source + ") : " + e.getMessage());
            source = "aucune";
        }
    }

    /** Minecraft n'accepte que du 64 × 64. */
    static BufferedImage to64(BufferedImage src) {
        if (src.getWidth() == 64 && src.getHeight() == 64) {
            return src;
        }
        BufferedImage cur = src;
        int w = src.getWidth(), h = src.getHeight();
        while (w > 64 || h > 64 || w < 64 || h < 64) {
            int nw = w > 128 ? w / 2 : 64, nh = h > 128 ? h / 2 : 64;
            BufferedImage next = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = next.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(cur, 0, 0, nw, nh, null);
            g.dispose();
            cur = next;
            w = nw;
            h = nh;
        }
        return cur;
    }
}
