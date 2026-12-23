package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.cosmetic.Cosmetic;
import fr.slipers.xsmp.cosmetic.Emote;
import fr.slipers.xsmp.cosmetic.Emotes;
import fr.slipers.xsmp.rig.Anims;
import fr.slipers.xsmp.rig.Avatar;
import fr.slipers.xsmp.rig.EmoteAnims;
import fr.slipers.xsmp.rig.Frame;
import fr.slipers.xsmp.rig.Rig;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;

import java.util.EnumMap;
import java.util.Map;

/** Le choix d'une émote (SMP) : six cartes, et dans chacune le joueur lui-même, avec son skin, en train de la faire. */
final class EmotePage {

    private static final Color LIT = Color.fromRGB(0x18244a);
    private static final double W = 0.55;
    private static final double STEP = 0.595;
    private static final double Y = -0.02;
    private static final double H = 1.12;
    private static final double FEET = -0.38;
    private static final double TALL = 0.6;
    private static final double Z = 0.24;

    private final WorldHub hub;
    private final XSMPPlugin plugin;
    private final Player viewer;
    private final Map<Emote, Rig> doubles = new EnumMap<>(Emote.class);
    private int tick;
    private boolean fresh = true;

    EmotePage(WorldHub hub, XSMPPlugin plugin, Player viewer) {
        this.hub = hub;
        this.plugin = plugin;
        this.viewer = viewer;
    }

    void draw(Runnable exit) {
        hub.pageTitle(0.69, "Émotes");
        Emote[] all = Emote.values();
        for (int i = 0; i < all.length; i++) {
            Emote e = all[i];
            double x = (i - (all.length - 1) / 2.0) * STEP;
            int first = hub.drawn();
            hub.hot(x, Y, W, H, WorldHub.PANEL, LIT, WorldHub.LINE, "<gray>Directement : <white>/emote " + e.id(), () -> {
                hub.sound(Sound.UI_BUTTON_CLICK, 0.4f, 1.4f);
                plugin.worldMenus().forceClose(viewer);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (viewer.isOnline()) {
                        String no = plugin.emotes().play(viewer, e);
                        if (no != null) {
                            viewer.sendActionBar(fr.slipers.xsmp.util.Text.mm("<gray>" + no));
                        }
                    }
                }, 5L);
            });
            hub.sprite(x, FEET - 0.01, 0.012, "anneau", i % 2 == 0 ? Holo.PINK : Holo.ICE, 0.68, 0.2);
            hub.fitText(x, -0.5, 0.02, Holo.tech("<white>" + e.label), 0.24, W - 0.08);
            if (fresh) {
                hub.appear(first, x, Y, 0, -0.08, 0.95, i);
            }
            Rig r = doubles.get(e);
            if (r == null || !r.valid()) {
                doubles.put(e, spawn(e, x));
            }
        }
        hub.button(-1.46, -0.755, 0.46, 0.11, 0.225, "« Retour", null, exit);
        hub.text(0, -0.755, 0.02, "<gray>Bouge pour arrêter. Un clic main vide sur un escalier : tu t'y assois.", 0.19);
        fresh = false;
    }

    private Rig spawn(Emote e, double x) {
        // Assis, ses jambes partent devant lui : un peu de biais, pour qu'on les voie sans qu'elles sortent de la carte
        boolean sit = e == Emote.ASSEOIR;
        Location at = hub.place(sit ? x + 0.01 : e == Emote.SALUER ? x + 0.03 : x, FEET, Z);
        at.setYaw(hub.toward(at) + (sit ? 28 : 0));
        float scale = (float) ((sit ? TALL * 0.94 : TALL) * hub.blocks(Z) / 1.8 * Avatar.SCALE);
        Rig r = Avatar.spawn(plugin, viewer, at, at.getYaw(), scale, 3, null, d -> {
            d.setVisibleByDefault(false);
            d.addScoreboardTag("xsmp_cosmetic");
            d.setBrightness(new Display.Brightness(13, 15));
        });
        Cosmetic head = plugin.cosmetics().shownHead(viewer.getUniqueId());
        Emotes.hat(r, head);
        r.displays().forEach(d -> viewer.showEntity(plugin, d));
        return r;
    }

    /** Chaque tick : ils dansent ; ceux dont l'émote est courte la recommencent. */
    void animate() {
        if (++tick % 2 != 0) {
            return;
        }
        doubles.forEach((e, r) -> {
            if (!r.valid()) {
                return;
            }
            double t = tick / 20.0;
            double at = e == Emote.SALUER ? t % (EmoteAnims.WAVE + 1.2) : t;
            Frame f = new Frame(t, 0, 0, e == Emote.SALUER && at > EmoteAnims.WAVE ? "" : e.id(), at, 0, 0, false, -1);
            r.frame(r.yaw() + (float) (10 * Math.sin(t * 0.7 + e.ordinal())), p -> Anims.of(r.name()).pose(p, f));
        });
    }

    void clear() {
        doubles.values().forEach(Rig::remove);
        doubles.clear();
    }
}
