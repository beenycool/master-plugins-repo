package gg.guab.minigames;

import org.bukkit.GameMode;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SavedInventoryStoreTest {

    private static final Logger LOGGER = Logger.getLogger("SavedInventoryStoreTest");

    @Test
    void parsesStoredGamemodesAndTreatsMissingAsUnknown() {
        assertEquals(GameMode.CREATIVE, SavedInventoryStore.parseGameMode("CREATIVE"));
        assertEquals(GameMode.SPECTATOR, SavedInventoryStore.parseGameMode("spectator"));
        assertEquals(GameMode.ADVENTURE, SavedInventoryStore.parseGameMode(" Adventure "));
        assertNull(SavedInventoryStore.parseGameMode(null));
        assertNull(SavedInventoryStore.parseGameMode("   "));
        assertNull(SavedInventoryStore.parseGameMode("not-a-mode"));
    }

    @Test
    void roundTripsModeAndFlight(@TempDir Path dir) {
        Path file = dir.resolve("saved-inventories.yml");
        SavedInventoryStore store = new SavedInventoryStore(file.toFile(), LOGGER);
        UUID id = UUID.randomUUID();
        store.put(id, new SavedInventory(new ItemStack[36], new ItemStack[4], null, null,
                0, 0, 0.0f, GameMode.CREATIVE, true, true));

        SavedInventory saved = new SavedInventoryStore(file.toFile(), LOGGER).get(id);
        assertNotNull(saved);
        assertEquals(GameMode.CREATIVE, saved.mode());
        assertTrue(saved.allowFlight());
        assertTrue(saved.flying());
    }

    @Test
    void legacyEntriesWithoutModeKeysRestoreNoGamemode(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("saved-inventories.yml");
        UUID id = UUID.randomUUID();
        Files.writeString(file, "players:\n"
                + "  " + id + ":\n"
                + "    held-slot: 0\n"
                + "    level: 0\n"
                + "    exp: 0.0\n");
        SavedInventory saved = new SavedInventoryStore(file.toFile(), LOGGER).get(id);
        assertNotNull(saved);
        assertNull(saved.mode());
        assertFalse(saved.allowFlight());
        assertFalse(saved.flying());
    }
}
