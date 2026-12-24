package fr.slipers.xsmp.gui;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.Arrays;

/**
 * Ce que le jeu d'un joueur a déjà reçu du lieu où il arrive, et s'il l'a digéré : de quoi savoir quand un chargement est
 * vraiment fini.
 */
public final class Reception {

    /** Petite question sans effet posée à son jeu : il n'y répond qu'après avoir digéré tout ce qu'il a reçu. */
    private static final NamespacedKey PROBE = new NamespacedKey("xsmp", "pret");

    private final Plugin plugin;
    private final Player p;
    private final long[] chunks;
    private long asked;
    private int askedAt = -1;
    private int calm;
    private boolean answered;

    /** {@code area} : les tronçons du lieu ({@link Chunk#getChunkKey}) ; on attend ceux qui sont à portée de sa vue. */
    public Reception(Plugin plugin, Player p, long[] area) {
        this.plugin = plugin;
        this.p = p;
        this.chunks = near(area);
    }

    /** La part de ces tronçons que son jeu a reçue, de 0 à 1. */
    public double received() {
        int sent = 0;
        for (long c : chunks) {
            if (p.isChunkSent(c)) {
                sent++;
            }
        }
        return chunks.length == 0 ? 1 : sent / (double) chunks.length;
    }

    /**
     * Son jeu suit-il ? On lui pose une petite question : il n'y répond qu'une fois tout ce qui précède traité. Deux
     * réponses rapides de suite (à son ping près) : son PC a fini d'avaler la carte. Pas de réponse du tout (proxy,
     * version) : {@code patience} ticks de marge. {@code tick} : l'âge du chargement.
     */
    public boolean follows(int tick, int patience) {
        if (calm >= 2) {
            return true;
        }
        if (askedAt < 0) {
            askedAt = tick;
            long at = asked = System.nanoTime();
            try {
                p.retrieveCookie(PROBE).whenComplete((value, error) -> {
                    long ms = (System.nanoTime() - at) / 1_000_000;
                    Bukkit.getScheduler().runTask(plugin, () -> answer(at, ms, error == null));
                });
            } catch (RuntimeException e) {
                return true;
            }
            return false;
        }
        return !answered && tick - askedAt > patience;
    }

    private void answer(long at, long ms, boolean ok) {
        if (at != asked || !ok) {
            return;
        }
        answered = true;
        askedAt = -1; // question suivante au prochain tick
        calm = ms <= Math.min(300, Math.max(0, p.getPing())) + 120 ? calm + 1 : 0;
    }

    /** Ceux de ces tronçons que son jeu doit recevoir : dans sa distance de vue. */
    private long[] near(long[] all) {
        int view = Math.min(p.getSendViewDistance() > 0 ? p.getSendViewDistance() : p.getViewDistance(), Math.max(2, p.getClientViewDistance())) - 1;
        int px = p.getLocation().getBlockX() >> 4;
        int pz = p.getLocation().getBlockZ() >> 4;
        return Arrays.stream(all).filter(k -> {
            long x = (int) k - px;
            long z = (int) (k >> 32) - pz;
            return x * x + z * z < (long) view * view;
        }).toArray();
    }
}
