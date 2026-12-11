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
import static org.junit.jupiter.api.Assertions.assertNotSame;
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

    @Test
    void legacyEntriesWithoutGridOrVitalsGetSafeDefaults(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("saved-inventories.yml");
        UUID id = UUID.randomUUID();
        Files.writeString(file, "players:\n"
                + "  " + id + ":\n"
                + "    held-slot: 0\n"
                + "    level: 0\n"
                + "    exp: 0.0\n");
        SavedInventory saved = new SavedInventoryStore(file.toFile(), LOGGER).get(id);
        assertNotNull(saved);
        assertEquals(SavedInventory.GRID_SIZE, saved.grid().length);
        for (var item : saved.grid()) {
            assertNull(item, "legacy grid slots must start empty");
        }
        assertEquals(SavedInventory.DEFAULT_HEALTH, saved.health());
        assertEquals(SavedInventory.DEFAULT_FOOD, saved.foodLevel());
        assertEquals(SavedInventory.DEFAULT_SATURATION, saved.saturation());
        assertEquals(0, saved.fireTicks());
        assertTrue(saved.effects().isEmpty());
    }

    @Test
    void roundTripsGridSizeVitalsAndTrackedEffects(@TempDir Path dir) {
        Path file = dir.resolve("saved-inventories.yml");
        SavedInventoryStore store = new SavedInventoryStore(file.toFile(), LOGGER);
        UUID id = UUID.randomUUID();
        store.put(id, new SavedInventory(new ItemStack[36], new ItemStack[4], null, null,
                2, 12, 0.5f, GameMode.SURVIVAL, false, false,
                SavedInventory.emptyGrid(), 6.5, 11, 2.5f, 40,
                java.util.List.of(new SavedInventory.SavedEffect("speed", 600, 1)),
                1_700_000_000_000L));

        SavedInventory saved = new SavedInventoryStore(file.toFile(), LOGGER).get(id);
        assertNotNull(saved);
        assertEquals(SavedInventory.GRID_SIZE, saved.grid().length);
        assertEquals(2, saved.heldSlot());
        assertEquals(12, saved.level());
        assertEquals(0.5f, saved.exp());
        assertEquals(6.5, saved.health());
        assertEquals(11, saved.foodLevel());
        assertEquals(2.5f, saved.saturation());
        assertEquals(40, saved.fireTicks());
        assertEquals(1_700_000_000_000L, saved.savedAt());
        assertEquals(1, saved.effects().size());
        assertEquals("speed", saved.effects().getFirst().key());
        assertEquals(600, saved.effects().getFirst().duration());
        assertEquals(1, saved.effects().getFirst().amplifier());
    }

    @Test
    void snapshotCopyDoesNotShareTheGridOrEffects() {
        SavedInventory original = new SavedInventory(new ItemStack[36], new ItemStack[4],
                null, null, 0, 0, 0.0f, null, false, false,
                SavedInventory.emptyGrid(), 4.0, 6, 1.0f, 0,
                java.util.List.of(new SavedInventory.SavedEffect("Resistance", 200, 2)),
                123L);
        SavedInventory copy = original.copy();
        assertNotSame(original.grid(), copy.grid(), "a snapshot copy must own its grid array");
        assertNotSame(original.contents(), copy.contents());
        assertEquals("resistance", copy.effects().getFirst().key());
        assertEquals(4.0, copy.health());
        assertEquals(6, copy.foodLevel());
        assertEquals(2, copy.effects().getFirst().amplifier());
        assertEquals(123L, copy.savedAt());
    }

    @Test
    void snapshotNormalisesMissingArraysAndClampsFoodAndFire() {
        SavedInventory snapshot = new SavedInventory(null, null, null, null,
                0, 0, 0.0f, null, false, false, null,
                5.0, 99, 9.0f, -5, null, 0L);
        assertEquals(SavedInventory.INVENTORY_SLOTS, snapshot.contents().length);
        assertEquals(SavedInventory.ARMOR_SLOTS, snapshot.armor().length);
        assertEquals(SavedInventory.GRID_SIZE, snapshot.grid().length);
        assertEquals(SavedInventory.MAX_FOOD, snapshot.foodLevel());
        assertEquals(0, snapshot.fireTicks());
        assertTrue(snapshot.effects().isEmpty());
    }

    @Test
    void savedEffectKeysAreNormalisedAndAmplifiersNeverNegative() {
        SavedInventory.SavedEffect effect = new SavedInventory.SavedEffect("  SPEED ", -1, -3);
        assertEquals("speed", effect.key());
        assertEquals(-1, effect.duration(), "infinite durations survive the round trip");
        assertEquals(0, effect.amplifier());
    }
}
