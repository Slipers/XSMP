package fr.slipers.xsmp.minigame;

import fr.slipers.xsmp.duel.BotLevel;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

/** Un fantôme à battre : il refait une course déjà courue, vu seulement par celui qui s'entraîne contre lui. */
final class Ghost {

    static final String TAG = "xsmp_mini_fantome";

    final Trace trace;
    final String name;
    private final Plugin plugin;
    private final Player viewer;
    private final Mannequin body;
    private final Ground ground;
    private final boolean glide;
    private boolean shown;

    Ghost(Plugin plugin, Player viewer, Ground ground, Trace trace, String name, ResolvableProfile profile) {
        this.plugin = plugin;
        this.viewer = viewer;
        this.ground = ground;
        this.trace = trace;
        this.name = name;
        this.glide = ground.stage.game == Game.ELYTRA;
        this.body = ground.world.spawn(place(0), Mannequin.class, m -> {
            m.setPersistent(false);
            m.setVisibleByDefault(false);
            m.addScoreboardTag(TAG);
            m.setProfile(profile);
            m.setDescription(null);
            m.customName(Text.mm(name));
            m.setCustomNameVisible(true);
            m.setInvulnerable(true);
            m.setGravity(false);
            m.setCollidable(false);
            m.setSilent(true);
            m.setCanPickupItems(false);
            if (glide) {
                ItemStack wings = new ItemStack(Material.ELYTRA);
                ItemMeta meta = wings.getItemMeta();
                meta.setUnbreakable(true);
                wings.setItemMeta(meta);
                m.getEquipment().setChestplate(wings);
            }
        });
    }

    /** L'apparence du fantôme d'un niveau : un skin de base du jeu. */
    static ResolvableProfile skin(BotLevel level) {
        return level.profile();
    }

    private Location place(double tick) {
        Plan.Spot s = trace.at(tick);
        return new Location(ground.world, ground.ox + s.x(), s.y(), ground.oz + s.z(), s.yaw(), s.pitch());
    }

    /** Où il en est, {@code tick} ticks après le départ (avant : il attend). */
    void tick(int tick) {
        if (!body.isValid()) {
            return;
        }
        Location at = place(tick);
        body.teleport(at);
        body.setRotation(at.getYaw(), at.getPitch());
        if (glide && tick > 4 && tick < trace.time && !body.isGliding()) {
            body.setGliding(true);
        }
        // Collé au joueur, il lui boucherait la vue
        boolean near = viewer.getWorld() == ground.world && viewer.getLocation().distanceSquared(at) < (glide ? 9 : 2.2);
        boolean want = !near && tick >= 0;
        if (want != shown) {
            shown = want;
            if (want) {
                viewer.showEntity(plugin, body);
            } else {
                viewer.hideEntity(plugin, body);
            }
        }
    }

    Mannequin body() {
        return body;
    }

    void remove() {
        body.remove();
    }
}
