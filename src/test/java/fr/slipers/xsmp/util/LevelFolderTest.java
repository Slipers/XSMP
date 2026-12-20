package fr.slipers.xsmp.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LevelFolderTest {

    @Test
    void remonteJusquauMondePrincipal(@TempDir File dir) throws IOException {
        File world = new File(dir, "world");
        File overworld = new File(world, "dimensions/minecraft/overworld");
        assertTrue(overworld.mkdirs());
        assertNull(LevelFolder.above(overworld));
        assertTrue(new File(world, "level.dat").createNewFile());
        assertEquals(world.getAbsoluteFile(), LevelFolder.above(overworld)); // Paper 26
        assertEquals(world.getAbsoluteFile(), LevelFolder.above(world)); // avant
    }
}
