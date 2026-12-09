package gg.guab.minigames;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KitCarryOverTest {

    @Test
    void carriedStacksTakeTheFirstFreeHotbarSlot() {
        boolean[] occupied = new boolean[36];
        occupied[0] = true;
        occupied[1] = true;
        assertArrayEquals(new int[]{2}, KitCarryOver.planSlots(new int[]{5}, occupied));
    }

    @Test
    void aFullKitPutsTheRingBackInItsOriginalSlot() {
        // The creeper kit fills all 36 slots, so the original slot is the only home.
        boolean[] occupied = new boolean[36];
        Arrays.fill(occupied, true);
        assertArrayEquals(new int[]{13, 18}, KitCarryOver.planSlots(new int[]{13, 18}, occupied));
    }

    @Test
    void aStackWithNoHomeIsReportedInsteadOfBeingOverwritten() {
        boolean[] occupied = new boolean[36];
        Arrays.fill(occupied, true);
        assertArrayEquals(new int[]{-1, -1}, KitCarryOver.planSlots(new int[]{-1, 36}, occupied));
    }

    @Test
    void eachFreeSlotIsPlannedOnlyOnce() {
        boolean[] occupied = new boolean[6];
        occupied[2] = true;
        assertArrayEquals(new int[]{0, 1, 3}, KitCarryOver.planSlots(new int[]{0, 0, 0}, occupied));
    }

    @Test
    void missingInputsPlanNothing() {
        assertEquals(0, KitCarryOver.planSlots(null, new boolean[36]).length);
        assertEquals(0, KitCarryOver.planSlots(new int[]{1}, null).length);
        assertEquals(0, KitCarryOver.planSlots(null, null).length);
        assertEquals(-1, KitCarryOver.firstFree(null));
        assertEquals(-1, KitCarryOver.firstFree(new boolean[0]));
    }

    @Test
    void mainStorageIsTheFullHotbarAndBackpack() {
        assertEquals(36, KitCarryOver.INVENTORY_SLOTS);
    }

    @Test
    void offHandStacksAreCarriedSeparatelyFromMainStorage() {
        KitCarryOver.Carried ring = new KitCarryOver.Carried(null, KitCarryOver.OFFHAND_SLOT);
        KitCarryOver.Carried backpack = new KitCarryOver.Carried(null, 13);
        List<KitCarryOver.Carried> carried = List.of(backpack, ring);
        assertEquals(List.of(ring), KitCarryOver.offHand(carried));
        assertEquals(List.of(backpack), KitCarryOver.mainStorage(carried));
    }

    @Test
    void theOffHandSentinelIsNeverAMainStorageSlot() {
        assertTrue(KitCarryOver.OFFHAND_SLOT < 0
                || KitCarryOver.OFFHAND_SLOT >= KitCarryOver.INVENTORY_SLOTS);
        boolean[] occupied = new boolean[36];
        Arrays.fill(occupied, true);
        assertArrayEquals(new int[]{-1},
                KitCarryOver.planSlots(new int[]{KitCarryOver.OFFHAND_SLOT}, occupied));
    }

    @Test
    void offHandPartitionToleratesNulls() {
        assertEquals(0, KitCarryOver.mainStorage(null).size());
        assertEquals(0, KitCarryOver.offHand(null).size());
        assertEquals(0, KitCarryOver.mainStorage(Arrays.asList((KitCarryOver.Carried) null)).size());
        assertEquals(0, KitCarryOver.offHand(Arrays.asList((KitCarryOver.Carried) null)).size());
    }
}
