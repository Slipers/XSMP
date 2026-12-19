package fr.slipers.xsmp.util;

import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Toutes les barres de boss du plugin (quiz, redémarrage, rituel, /sus) passent par ici : on sait ainsi lesquelles
 * chaque joueur doit voir, et on peut les cacher le temps d'un menu plein écran puis les remettre.
 */
public final class BossBars {

    private static final Map<UUID, Set<BossBar>> WANTED = new HashMap<>();
    private static final Set<UUID> MUTED = new HashSet<>();

    private BossBars() {
    }

    public static void show(Player p, BossBar bar) {
        WANTED.computeIfAbsent(p.getUniqueId(), k -> new LinkedHashSet<>()).add(bar);
        if (!MUTED.contains(p.getUniqueId())) {
            p.showBossBar(bar);
        }
    }

    public static void hide(Player p, BossBar bar) {
        Set<BossBar> bars = WANTED.get(p.getUniqueId());
        if (bars != null) {
            bars.remove(bar);
            if (bars.isEmpty()) {
                WANTED.remove(p.getUniqueId());
            }
        }
        p.hideBossBar(bar);
    }

    /** Retire la barre de tout le monde (fin du quiz, du compte à rebours...). */
    public static void hideEverywhere(BossBar bar) {
        for (Iterator<Set<BossBar>> it = WANTED.values().iterator(); it.hasNext(); ) {
            Set<BossBar> bars = it.next();
            bars.remove(bar);
            if (bars.isEmpty()) {
                it.remove();
            }
        }
        Bukkit.getServer().hideBossBar(bar);
    }

    /** Cache (true) ou remet (false) les barres du plugin chez ce joueur. */
    public static void mute(Player p, boolean mute) {
        Set<BossBar> bars = WANTED.getOrDefault(p.getUniqueId(), Set.of());
        if (mute) {
            if (MUTED.add(p.getUniqueId())) {
                for (BossBar bar : List.copyOf(bars)) {
                    p.hideBossBar(bar);
                }
            }
        } else if (MUTED.remove(p.getUniqueId())) {
            for (BossBar bar : List.copyOf(bars)) {
                p.showBossBar(bar);
            }
        }
    }

    /** Déconnexion : chaque fonction remontre ses barres à la reconnexion. */
    public static void forget(UUID id) {
        WANTED.remove(id);
        MUTED.remove(id);
    }
}
