package fr.slipers.xsmp.util;

import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Random;

/**
 * Monde vide : aucun bloc. Un {@link ChunkGenerator} qui ne génère rien devrait suffire, mais les premiers builds de
 * Paper 26.4.1 (avant le 79) posent quand même le terrain normal sans demander son avis au générateur : on l'enlève
 * ici, pendant la création du tronçon (hors du fil principal). Sur un Paper sans ce défaut, il n'y a rien à enlever.
 */
public class VoidGenerator extends ChunkGenerator {

    private static final BlockPopulator CLEAR = new BlockPopulator() {
        @Override
        public void populate(@NotNull WorldInfo info, @NotNull Random random, int chunkX, int chunkZ, @NotNull LimitedRegion region) {
            int min = info.getMinHeight();
            for (int x = chunkX << 4; x < (chunkX << 4) + 16; x++) {
                for (int z = chunkZ << 4; z < (chunkZ << 4) + 16; z++) {
                    for (int y = region.getHighestBlockYAt(x, z, HeightMap.WORLD_SURFACE); y >= min; y--) {
                        if (!region.getType(x, y, z).isAir()) {
                            region.setType(x, y, z, Material.AIR);
                        }
                    }
                }
            }
        }
    };

    @Override
    public @NotNull List<BlockPopulator> getDefaultPopulators(@NotNull World world) {
        return List.of(CLEAR);
    }
}
