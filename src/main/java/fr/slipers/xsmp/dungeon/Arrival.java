package fr.slipers.xsmp.dungeon;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.gui.Camera;
import fr.slipers.xsmp.gui.CameraFlight;
import fr.slipers.xsmp.gui.LoadingBar;
import fr.slipers.xsmp.gui.Reception;
import fr.slipers.xsmp.util.BossBars;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * L'arrivée d'un joueur dans un donjon : l'écran devient noir, une barre va jusqu'à 100 % pendant que le lieu se crée et
 * que son jeu le reçoit, puis il ouvre les yeux à l'entrée.
 * <p>
 * En attendant, il est suspendu très haut au-dessus de cette entrée : au-delà de la limite du monde, son jeu affiche l'écran
 * de chargement sans attendre le terrain, et rien ne peut lui arriver.
 */
final class Arrival {

    /** Au-dessus de la limite du monde (320). */
    private static final double HIGH = 336;
    /** Lui-même est plus haut que sa caméra, qui regarde vers le bas : ni lui ni ce qu'il porte ne passent devant l'écran. */
    private static final double ABOVE = 8;
    /** Au moins ce temps-là (en ticks) : un écran qui clignote se lit comme un bug. */
    private static final int MIN = 25;
    private static final double STEP = 4;
    /** Le donjon est prêt : au-delà, on n'attend plus son jeu. */
    private static final int MAX = 240;
    /** Sans réponse de son jeu (voir {@link Reception#follows}). */
    private static final int PATIENCE = 20;
    /** Quelques images à 100 %. */
    private static final int FULL = 5;
    /** Le noir, remis à temps tant qu'on charge ; il s'en va seul si plus rien ne le remet (plantage). */
    private static final int DARK = 60;
    /** À l'entrée : encore noir, le temps que son jeu dessine ce qui l'entoure, puis la vue s'ouvre pendant la dernière seconde. */
    private static final int REVEAL = 28;

    private final XSMPPlugin plugin;
    private final Dungeons dungeons;
    private final Player p;
    private final DungeonRun run;
    private final Location entrance;
    private ItemDisplay camera;
    private TextDisplay curtain;
    private LoadingBar bar;
    private Reception reception;
    private int age;
    /** Depuis quand son écran l'attend là-haut ; depuis quand le donjon est prêt. */
    private int shownAt;
    private int openAt = -1;
    private double percent;
    private boolean ready;
    private int full;
    private boolean over;

    Arrival(XSMPPlugin plugin, Dungeons dungeons, Player p, DungeonRun run, Location entrance) {
        this.plugin = plugin;
        this.dungeons = dungeons;
        this.p = p;
        this.run = run;
        this.entrance = entrance;
    }

    boolean over() {
        return over;
    }

    /** Tout devient noir chez lui, tout de suite. */
    void dark() {
        dark(p, DARK);
    }

    static void dark(Player p, int ticks) {
        p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, ticks, 0, true, false, false));
    }

    /** L'emmène là-haut, dans le noir. */
    void start() {
        p.setGameMode(GameMode.ADVENTURE);
        p.setGliding(false);
        hang();
        BossBars.mute(p, true);
        veil();
        dungeons.move(p, eye().add(0, ABOVE, 0), ok -> {
            if (over) {
                return;
            }
            if (ok) {
                screen();
            } else {
                dungeons.stranded(p);
            }
        });
    }

    /** Le point de vue pendant le chargement : il regarde vers le bas, et son jeu prépare déjà les murs du donjon. */
    private Location eye() {
        Location l = entrance.clone();
        l.setY(HIGH);
        l.setYaw(0);
        l.setPitch(90);
        return l;
    }

    private void hang() {
        p.setAllowFlight(true);
        p.setFlying(true);
        p.setFlySpeed(0f);
        p.setFallDistance(0);
    }

    /** Ni mains, ni barre d'objets, ni viseur (un changement de monde les lui rend). */
    private void veil() {
        Camera.hideHands(p, true);
        Camera.fakeSpectator(p, true);
    }

    private void screen() {
        clear();
        Location eye = eye();
        camera = CameraFlight.eye(plugin, p, eye);
        curtain = CameraFlight.curtain(plugin, p, eye);
        bar = new LoadingBar(plugin, p, CameraFlight.curtainAt(eye), "Chargement du donjon", run.lair.label, percent);
        shownAt = age;
        veil();
    }

    void tick() {
        age++;
        if (over || camera == null) {
            return; // encore en route
        }
        if (age % 20 == 0) {
            dark();
            Camera.hideHands(p, true);
        }
        if (reception == null) {
            if (!camera.isValid() || !curtain.isValid()) {
                screen();
                return;
            }
            // On ne lui donne la caméra que quand son jeu la connaît, sinon il l'ignore
            if (!camera.getTrackedBy().contains(p) && age - shownAt < 60) {
                return;
            }
            Camera.set(p, camera);
            veil();
            reception = new Reception(plugin, p, run.doorstep());
        }
        boolean open = run.state() != DungeonRun.State.BUILDING;
        if (open && openAt < 0) {
            openAt = age;
        }
        double received = reception.received();
        if (open && !ready && age >= MIN && (received >= 1 && reception.follows(age, PATIENCE) || age - Math.max(openAt, shownAt) > MAX)) {
            ready = true;
        }
        // Le donjon d'abord, puis ce que son jeu en a reçu ; les derniers % quand il suit
        percent = LoadingBar.towards(percent, ready ? 100 : 35 * run.progress() + 60 * received, STEP);
        bar.show(percent);
        if (percent >= 100 && ++full > FULL) {
            land();
        }
    }

    /** Il ouvre les yeux à l'entrée. */
    private void land() {
        over = true;
        dungeons.dress(p, run);
        // Sa vue passe encore par la caméra : ce noir-là ne se verra que quand il aura retrouvé ses yeux
        p.removePotionEffect(PotionEffectType.BLINDNESS);
        dark(p, REVEAL);
        boolean there = p.teleport(entrance);
        release();
        if (!there) {
            dungeons.stranded(p); // un autre plugin s'y est opposé
        }
    }

    /** Il retrouve ses yeux, ses mains et ses barres. */
    private void release() {
        p.setFlying(false);
        p.setAllowFlight(false);
        p.setFlySpeed(0.1f);
        p.setFallDistance(0);
        Camera.set(p, p);
        Camera.fakeSpectator(p, false);
        Camera.hideHands(p, false);
        BossBars.mute(p, false);
        clear();
    }

    /** Arrêté en route (déconnexion, donjon annulé, il s'en va). */
    void stop() {
        if (over) {
            return;
        }
        over = true;
        p.removePotionEffect(PotionEffectType.BLINDNESS);
        release();
    }

    private void clear() {
        if (camera != null) {
            camera.remove();
            curtain.remove();
            bar.remove();
            camera = null;
        }
    }
}
