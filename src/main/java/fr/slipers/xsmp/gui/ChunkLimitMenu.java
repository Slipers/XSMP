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
                "<gray>(naissances, spawners, œufs, golems...). Ceux déjà là restent.");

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
