package gg.guab.minigames;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreeperKitLayoutTest {

    private static final Material[] HOTBAR = {
            Material.NETHERITE_SWORD,
            Material.CREEPER_SPAWN_EGG,
            Material.TNT,
            Material.ENDER_PEARL,
            Material.GOLDEN_APPLE,
            Material.COBBLESTONE,
            Material.SHIELD,
            Material.COBWEB,
            Material.BOW
    };

    private static final int[] HOTBAR_AMOUNTS = {1, 64, 32, 16, 64, 64, 1, 32, 1};

    @Test
    void hotbarMatchesThePublishedLoadout() {
        for (int slot = 0; slot < HOTBAR.length; slot++) {
            assertEquals(HOTBAR[slot], CreeperKit.expectedMaterial(slot), "slot " + slot);
            assertEquals(HOTBAR_AMOUNTS[slot], CreeperKit.expectedAmount(slot), "slot " + slot);
            assertTrue(CreeperKit.isKitSlot(slot), "slot " + slot);
        }
    }

    @Test
    void backpackSlotsMatchThePublishedLoadout() {
        assertEquals(Material.TIPPED_ARROW, CreeperKit.expectedMaterial(9));
        assertEquals(10, CreeperKit.expectedAmount(9));
        assertEquals(Material.CREEPER_SPAWN_EGG, CreeperKit.expectedMaterial(10));
        assertEquals(Material.TOTEM_OF_UNDYING, CreeperKit.expectedMaterial(13));
        assertEquals(1, CreeperKit.expectedAmount(13));
        assertEquals(Material.TIPPED_ARROW, CreeperKit.expectedMaterial(18));
        assertEquals(9, CreeperKit.expectedAmount(18));
        assertEquals(Material.CREEPER_SPAWN_EGG, CreeperKit.expectedMaterial(19));
        assertEquals(Material.WATER_BUCKET, CreeperKit.expectedMaterial(27));
        assertEquals(Material.GOLDEN_PICKAXE, CreeperKit.expectedMaterial(30));
        assertEquals(Material.CROSSBOW, CreeperKit.expectedMaterial(31));
        assertEquals(Material.ENDER_PEARL, CreeperKit.expectedMaterial(32));
        assertEquals(16, CreeperKit.expectedAmount(32));
        assertEquals(Material.NETHERITE_AXE, CreeperKit.expectedMaterial(33));
        assertEquals(Material.COBBLESTONE, CreeperKit.expectedMaterial(35));
        assertEquals(64, CreeperKit.expectedAmount(35));
    }

    @Test
    void windPotionSlotsAreTheFifteenSpecified() {
        assertEquals(15, CreeperKit.WIND_SLOTS.size());
        for (int slot : CreeperKit.WIND_SLOTS) {
            assertEquals(Material.SPLASH_POTION, CreeperKit.expectedMaterial(slot), "slot " + slot);
            assertEquals(1, CreeperKit.expectedAmount(slot), "slot " + slot);
        }
        assertFalse(CreeperKit.WIND_SLOTS.contains(13));
        assertFalse(CreeperKit.WIND_SLOTS.contains(18));
    }

    @Test
    void slotsOutsideTheInventoryHaveNoSpec() {
        assertNull(CreeperKit.expectedMaterial(-1));
        assertNull(CreeperKit.expectedMaterial(36));
        assertEquals(0, CreeperKit.expectedAmount(36));
        assertFalse(CreeperKit.isKitSlot(36));
    }

    @Test
    void everyRestockSlotHasARealKitEntry() {
        for (int slot = 0; slot < 36; slot++) {
            if (!CreeperKit.isRestockSlot(slot)) {
                continue;
            }
            assertNotNull(CreeperKit.expectedMaterial(slot), "slot " + slot);
            assertTrue(CreeperKit.expectedAmount(slot) > 0, "slot " + slot);
        }
        assertTrue(CreeperKit.isRestockSlot(13));
        assertTrue(CreeperKit.isRestockSlot(18));
    }

    @Test
    void restockCoversConsumablesButNotPermanentGearOrPlaceables() {
        assertTrue(CreeperKit.isRestockSlot(1));
        assertTrue(CreeperKit.isRestockSlot(3));
        assertTrue(CreeperKit.isRestockSlot(4), "golden apples");
        assertTrue(CreeperKit.isRestockSlot(7));
        assertTrue(CreeperKit.isRestockSlot(9));
        assertTrue(CreeperKit.isRestockSlot(13));
        assertTrue(CreeperKit.isRestockSlot(18));
        assertTrue(CreeperKit.isRestockSlot(34));
        assertFalse(CreeperKit.isRestockSlot(0));
        assertFalse(CreeperKit.isRestockSlot(2), "tnt");
        assertFalse(CreeperKit.isRestockSlot(5), "cobblestone");
        assertFalse(CreeperKit.isRestockSlot(8));
        assertFalse(CreeperKit.isRestockSlot(27), "water bucket");
        assertFalse(CreeperKit.isRestockSlot(30));
        assertFalse(CreeperKit.isRestockSlot(35), "cobblestone");
    }

    @Test
    void nonClearingKitOnlyWritesEmptySlots() {
        // `kit.clear-inventory: false` must never overwrite owned gear or a ring.
        assertTrue(CreeperKit.canWriteSlot(false, false));
        assertFalse(CreeperKit.canWriteSlot(false, true));
        assertTrue(CreeperKit.canWriteSlot(true, false));
        assertTrue(CreeperKit.canWriteSlot(true, true));
    }

    @Test
    void restockKeepsTheLayoutTotalAndNeverInflatesAMovedStack() {
        int eggs = CreeperKit.intendedTotal(Material.CREEPER_SPAWN_EGG);
        // A moved/partial stack in a layout slot is left exactly as it is.
        assertEquals(0, CreeperKit.restockAmount(1, false, 1, eggs));
        assertEquals(0, CreeperKit.restockAmount(1, false, 63, eggs));
        // A genuinely empty layout slot is refilled to the table amount.
        assertEquals(64, CreeperKit.restockAmount(1, true, 0, eggs));
        // ...but only up to the layout's intended total across the inventory.
        assertEquals(6, CreeperKit.restockAmount(1, true, 250, eggs));
        assertEquals(0, CreeperKit.restockAmount(1, true, 256, eggs));
        assertEquals(0, CreeperKit.restockAmount(1, true, 300, eggs));
        // Slots with no layout spec never restock.
        assertEquals(0, CreeperKit.restockAmount(36, true, 0, 64));
        assertEquals(0, CreeperKit.restockAmount(2, true, 0, 64));
    }

    @Test
    void restockTotalsMatchTheKitLayout() {
        assertEquals(256, CreeperKit.intendedTotal(Material.CREEPER_SPAWN_EGG));
        assertEquals(32, CreeperKit.intendedTotal(Material.ENDER_PEARL));
        assertEquals(19, CreeperKit.intendedTotal(Material.TIPPED_ARROW));
        assertEquals(15, CreeperKit.intendedTotal(Material.SPLASH_POTION));
        assertEquals(64, CreeperKit.intendedTotal(Material.GOLDEN_APPLE));
        assertEquals(32, CreeperKit.intendedTotal(Material.COBWEB));
        assertEquals(1, CreeperKit.intendedTotal(Material.TOTEM_OF_UNDYING));
        // Permanent gear and placeables are not restocked at all.
        assertEquals(0, CreeperKit.intendedTotal(Material.BOW));
        assertEquals(0, CreeperKit.intendedTotal(Material.TNT));
        assertEquals(0, CreeperKit.intendedTotal(Material.COBBLESTONE));
        assertEquals(0, CreeperKit.intendedTotal(null));
    }
}
