package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.ChunkLimit;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Mobs par chunk (menu vanilla) : la limite, et les chunks les plus peuplés du serveur (clic : y aller). */
public final class ChunkLimitMenu extends Screen {

    public ChunkLimitMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return "<#ff7a59><bold>Mobs par chunk";
    }

    @Override
    protected Screen back() {
        return new PerformanceMenu(plugin, viewer);
    }

    @Override
    protected void build() {
        ChunkLimit cl = plugin.chunkLimit();
        int limit = cl.limit();
        text("<gray>Un chunk plein de mobs fait tomber les TPS de tout le serveur.",
                "<gray>Avec une limite, plus aucun mob n'y apparaît une fois atteinte",
                "<gray>(naissances, spawners, œufs, golems...), et le surplus disparaît.");

        List<String> tip = new ArrayList<>(List.of(
                "<gray>Mobs maximum dans un chunk (animaux,", "<gray>monstres, villageois, golems, poissons).",
                "<dark_gray>Pas bloqués : rituel, commandes, raids,", "<dark_gray>épreuves, ruches, seaux, transformations.", ""));
        tip.add(limit == 0 ? "<gray>Limite : <red>aucune" : "<gray>Limite : <white>" + limit + " mobs");
        tip.add("<gray>Apparitions refusées : <white>" + cl.blocked());
        if (cl.lastBlockedAt() > 0) {
            tip.add("<dark_gray>Dernière il y a " + Durations.formatLong(Math.max(1, (System.currentTimeMillis() - cl.lastBlockedAt()) / 1000))
                    + ", " + cl.lastBlockedWhere());
        }
        tip.add("");
        tip.add("<yellow>▸ Clic pour régler <dark_gray>(0 = pas de limite)");
        button(Icon.of(Material.COW_SPAWN_EGG), limit == 0 ? "<white>Limite : <red>aucune" : "<white>Limite : <aqua>" + limit + " mobs", tip,
                () -> askNumber("Mobs par chunk", List.of("<gray>Mobs maximum dans un chunk.",
                                "<dark_gray>0 = pas de limite. Conseillé : 50 à 80."),
                        0, ChunkLimit.MAX, 5, limit == 0 ? 60 : limit, " mobs", value -> cl.setLimit(value)));

        // ── Surplus déjà là ──
        List<String> removeTip = new ArrayList<>(List.of(
                "<gray>Un chunk au-dessus de la limite perd ses", "<gray>mobs en trop (les plus nombreux et les",
                "<gray>plus récents d'abord). Les joueurs autour", "<gray>sont prévenus avant.", "",
                "<dark_gray>Jamais retirés : nommés, apprivoisés, en", "<dark_gray>laisse, montés, d'aquarium, villageois",
                "<dark_gray>avec qui on a commercé, boss, raids,", "<dark_gray>gardiens du rituel, mobs qui portent un", "<dark_gray>objet ramassé.",
                "", "<gray>Mobs retirés : <white>" + cl.removed()));
        if (cl.lastRemovedAt() > 0) {
            removeTip.add("<dark_gray>Derniers il y a " + Durations.formatLong(Math.max(1, (System.currentTimeMillis() - cl.lastRemovedAt()) / 1000))
                    + ", " + cl.lastRemovedWhere());
        }
        if (cl.waiting() > 0) {
            removeTip.add("<gold>" + cl.waiting() + " chunk(s) en sursis");
        }
        configToggle(Icon.of(Material.BRUSH), "<white>Retirer le surplus", "performance.chunk-limit.remove-excess", true, removeTip, null);
        configNumber(Icon.of(Material.CLOCK), "<white>Délai de grâce", List.of("<gray>Temps laissé aux joueurs pour déplacer", "<gray>leurs mobs (0 = tout de suite)."),
                "performance.chunk-limit.grace-seconds", 60, 0, 600, 10, " s", null);
        if (limit > 0) {
            button(Icon.of(Material.LAVA_BUCKET), "<#ff7a59>Retirer le surplus maintenant", List.of(
                    "<gray>Retire tout de suite les mobs en trop", "<gray>de tous les chunks chargés, sans", "<gray>délai de grâce."),
                    () -> confirm("Retirer le surplus maintenant ?", List.of("<gray>Les mobs en trop (au-delà de <white>" + limit + "</white> par chunk)",
                            "<gray>disparaissent tout de suite, sauf les protégés."), "<red>Retirer", () -> {
                        int n = cl.trimAll();
                        new ChunkLimitMenu(plugin, viewer).done(n == 0 ? "Aucun mob en trop à retirer." : n + " mob(s) en trop retiré(s).");
                    }));
        }

        List<ChunkLimit.Crowded> crowded = ChunkLimit.crowded(7);
        if (crowded.isEmpty()) {
            text("<dark_gray>Aucun mob chargé en ce moment.");
            return;
        }
        text("<gray>Chunks les plus peuplés <dark_gray>(clic : y aller)</dark_gray> :");
        for (ChunkLimit.Crowded c : crowded) {
            String color = limit > 0 && c.mobs() >= limit ? "<red>" : c.mobs() >= 60 ? "<gold>" : "<green>";
            String type = c.main().getKey().getKey().toLowerCase(Locale.ROOT);
            Material egg = Material.matchMaterial(type + "_spawn_egg");
            List<String> lines = List.of(
                    "<gray>Monde : <white>" + Text.escape(c.world()),
                    "<gray>Chunk : <white>" + c.chunkX() + ", " + c.chunkZ() + " <dark_gray>(blocs " + (c.chunkX() << 4) + " / " + (c.chunkZ() << 4) + ")",
                    "<gray>Surtout : <white>" + c.mainCount() + " × " + Text.escape(type.replace('_', ' ')),
                    "", "<yellow>▸ Clic pour y aller");
            button(Icon.of(egg != null ? egg : Material.SPAWNER), color + c.mobs() + " mobs <gray>— " + Text.escape(c.world()) + " "
                    + (c.chunkX() << 4) + " / " + (c.chunkZ() << 4), lines, () -> {
                close();
                viewer.teleport(c.sample());
            });
        }
    }
}
