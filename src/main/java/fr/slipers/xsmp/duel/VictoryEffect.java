package fr.slipers.xsmp.duel;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.text.Normalizer;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * L'effet joué sur le perdant quand on le met à terre, au choix de celui qui frappe. Les premiers se débloquent avec
 * les victoires (duels contre des joueurs), les derniers avec les défis du jour réussis.
 */
public enum VictoryEffect {
    LIGHTNING("eclair", "Éclair", Material.LIGHTNING_ROD, 0, 0, "La foudre tombe sur le perdant."),
    HEARTS("coeurs", "Pluie de cœurs", Material.POPPY, 5, 0, "Des cœurs jaillissent du perdant."),
    SMOKE("fumee", "Fumée", Material.CAMPFIRE, 10, 0, "Le perdant part en fumée."),
    FEATHERS("plumes", "Explosion de plumes", Material.FEATHER, 20, 0, "Une explosion de plumes."),
    SOULS("ames", "Âmes", Material.SOUL_LANTERN, 35, 0, "Des âmes bleues s'envolent."),
    STARS("etoiles", "Étoiles", Material.NETHER_STAR, 0, 3, "Une gerbe d'étoiles."),
    NOTES("notes", "Notes de musique", Material.NOTE_BLOCK, 0, 10, "Un petit air de victoire.");

    public final String key;
    public final String label;
    public final Material icon;
    /** Victoires, puis défis du jour réussis, qu'il faut pour le débloquer. */
    public final int wins;
    public final int daily;
    public final String about;

    VictoryEffect(String key, String label, Material icon, int wins, int daily, String about) {
        this.key = key;
        this.label = label;
        this.icon = icon;
        this.wins = wins;
        this.daily = daily;
        this.about = about;
    }

    public boolean unlocked(Duels.Stats s) {
        return s.wins >= wins && s.dailyDone >= daily;
    }

    /** « 5 victoires », « 3 défis du jour », « Dès le début ». */
    public String requirement() {
        if (wins > 0) {
            return wins + " victoires";
        }
        return daily > 0 ? daily + " défis du jour réussis" : "Dès le début";
    }

    public static VictoryEffect parse(String s) {
        if (s == null) {
            return LIGHTNING;
        }
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        for (VictoryEffect e : values()) {
            if (e.key.equals(n) || e.name().toLowerCase(Locale.ROOT).equals(n)) {
                return e;
            }
        }
        return LIGHTNING;
    }

    /** Joué là où le perdant est tombé. */
    public void play(Plugin plugin, Location at) {
        World w = at.getWorld();
        if (w == null) {
            return;
        }
        Location c = at.clone().add(0, 0.9, 0);
        switch (this) {
            case LIGHTNING -> w.strikeLightningEffect(at);
            case HEARTS -> {
                w.playSound(at, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
                w.playSound(at, Sound.ENTITY_PLAYER_LEVELUP, 0.5f, 1.8f);
                for (int i = 0; i < 4; i++) {
                    int step = i;
                    later(plugin, i * 4L, () -> w.spawnParticle(Particle.HEART, c.clone().add(0, step * 0.45, 0), 10, 0.55, 0.35, 0.55, 0.1));
                }
            }
            case SMOKE -> {
                w.playSound(at, Sound.BLOCK_FIRE_EXTINGUISH, 1f, 0.8f);
                w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, c, 25, 0.35, 0.6, 0.35, 0.03);
                w.spawnParticle(Particle.LARGE_SMOKE, c, 40, 0.5, 0.6, 0.5, 0.05);
                w.spawnParticle(Particle.POOF, c, 30, 0.4, 0.5, 0.4, 0.06);
            }
            case FEATHERS -> {
                w.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.5f, 1.4f);
                w.playSound(at, Sound.ENTITY_CHICKEN_HURT, 1f, 0.8f);
                w.spawnParticle(Particle.EXPLOSION, c, 1);
                w.spawnParticle(Particle.ITEM, c, 80, 0.3, 0.4, 0.3, 0.35, new ItemStack(Material.FEATHER));
            }
            case SOULS -> {
                w.playSound(at, Sound.PARTICLE_SOUL_ESCAPE, 1f, 0.9f);
                w.playSound(at, Sound.BLOCK_SOUL_SAND_BREAK, 1f, 0.7f);
                for (int i = 0; i < 3; i++) {
                    int step = i;
                    later(plugin, i * 5L, () -> {
                        Location l = c.clone().add(0, step * 0.5, 0);
                        w.spawnParticle(Particle.SOUL, l, 12, 0.45, 0.5, 0.45, 0.04);
                        w.spawnParticle(Particle.SCULK_SOUL, l, 8, 0.4, 0.4, 0.4, 0.03);
                        w.spawnParticle(Particle.SOUL_FIRE_FLAME, l, 14, 0.4, 0.3, 0.4, 0.03);
                    });
                }
            }
            case STARS -> {
                w.playSound(at, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1f, 1f);
                w.playSound(at, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 0.8f, 1.6f);
                w.spawnParticle(Particle.END_ROD, c, 50, 0.3, 0.4, 0.3, 0.22);
                w.spawnParticle(Particle.FIREWORK, c, 60, 0.3, 0.4, 0.3, 0.3);
            }
            case NOTES -> {
                float[] tune = {1f, 1.26f, 1.5f, 2f};
                for (int i = 0; i < tune.length; i++) {
                    float pitch = tune[i];
                    later(plugin, i * 3L, () -> {
                        w.playSound(at, Sound.BLOCK_NOTE_BLOCK_HARP, 1f, pitch);
                        ThreadLocalRandom r = ThreadLocalRandom.current();
                        for (int k = 0; k < 6; k++) {
                            Location l = c.clone().add(r.nextDouble(-0.7, 0.7), r.nextDouble(0, 1.2), r.nextDouble(-0.7, 0.7));
                            // Particule de note : le décalage x donne la couleur
                            w.spawnParticle(Particle.NOTE, l, 0, r.nextDouble(), 0, 0, 1);
                        }
                    });
                }
            }
        }
    }

    private static void later(Plugin plugin, long delay, Runnable run) {
        if (delay <= 0) {
            run.run();
        } else {
            Bukkit.getScheduler().runTaskLater(plugin, run, delay);
        }
    }
}
