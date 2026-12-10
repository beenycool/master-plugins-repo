package gg.guab.minigames;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreeperArenaPathGuardTest {

    @Test
    void worldNamesMustBeASingleFolderComponent() {
        assertTrue(CreeperArena.isSafeWorldName("guab_creeper"));
        assertTrue(CreeperArena.isSafeWorldName("guab-creeper_2"));

        assertFalse(CreeperArena.isSafeWorldName(null));
        assertFalse(CreeperArena.isSafeWorldName(""));
        assertFalse(CreeperArena.isSafeWorldName("   "));
        assertFalse(CreeperArena.isSafeWorldName("."));
        assertFalse(CreeperArena.isSafeWorldName(".."));
        assertFalse(CreeperArena.isSafeWorldName("../guab_creeper"));
        assertFalse(CreeperArena.isSafeWorldName("../../etc"));
        assertFalse(CreeperArena.isSafeWorldName("world/guab_creeper"));
        assertFalse(CreeperArena.isSafeWorldName("world\\guab_creeper"));
        assertFalse(CreeperArena.isSafeWorldName("guab..creeper"));
        assertFalse(CreeperArena.isSafeWorldName("guab\0creeper"));
    }

    @Test
    void loadedWorldFoldersAndTheLevelRootAreProtected() {
        Path server = Path.of("/srv/minecraft");
        List<Path> protectedFolders = List.of(
                server,
                server.resolve("world"),
                server.resolve("world").resolve("dimensions"),
                server.resolve("guab_casino"),
                server.resolve("guab_cinema"),
                server.resolve("world_nether"));

        assertTrue(CreeperArena.isProtectedWorldPath(server, protectedFolders));
        assertTrue(CreeperArena.isProtectedWorldPath(server.resolve("guab_casino"),
                protectedFolders));
        assertTrue(CreeperArena.isProtectedWorldPath(
                server.resolve("guab_casino").resolve("."), protectedFolders));
        assertTrue(CreeperArena.isProtectedWorldPath(
                server.resolve("world").resolve("dimensions"), protectedFolders));

        assertFalse(CreeperArena.isProtectedWorldPath(
                server.resolve("world").resolve("dimensions").resolve("minecraft")
                        .resolve("guab_creeper"), protectedFolders));
        assertFalse(CreeperArena.isProtectedWorldPath(server.resolve("guab_creeper"),
                protectedFolders));
    }

    @Test
    void missingTargetsAndDenySetsAreRefused() {
        assertTrue(CreeperArena.isProtectedWorldPath(null, Set.of()));
        assertFalse(CreeperArena.isProtectedWorldPath(Path.of("/srv/minecraft/guab_creeper"),
                null));
    }

    @Test
    void arenaMarkerParsesKeysAndIgnoresBrokenLines() {
        String marker = "world=guab_creeper\n"
                + "centre=1912.5/-399.5\n"
                + "biome=desert\n"
                + "broken\n"
                + "=missing-key\n";
        assertEquals("guab_creeper", CreeperArena.markerValue(marker, "world"));
        assertEquals("1912.5/-399.5", CreeperArena.markerValue(marker, "centre"));
        assertEquals("desert", CreeperArena.markerValue(marker, "biome"));
        assertNull(CreeperArena.markerValue(marker, "missing"));
        assertNull(CreeperArena.markerValue(null, "biome"));
        assertNull(CreeperArena.markerValue(marker, null));
    }

    @Test
    void onlyTheConfiguredArenaFolderMayBeDeleted() {
        Path server = Path.of("/srv/minecraft");
        Path legacy = server.resolve("guab_creeper");
        Path dimension = server.resolve("world").resolve("dimensions")
                .resolve("minecraft").resolve("guab_creeper");

        assertTrue(CreeperArena.isExpectedArenaFolder(legacy, legacy, dimension, false));
        assertTrue(CreeperArena.isExpectedArenaFolder(dimension, legacy, dimension, false));
        assertFalse(CreeperArena.isExpectedArenaFolder(server.resolve("guab_casino"),
                legacy, dimension, false));
        assertFalse(CreeperArena.isExpectedArenaFolder(server.resolve("world"),
                legacy, dimension, false));
        assertFalse(CreeperArena.isExpectedArenaFolder(null, legacy, dimension, false));
        assertTrue(CreeperArena.isExpectedArenaFolder(server.resolve("custom-arena-folder"),
                legacy, dimension, true));
    }
}
