package gg.guab.minigames;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KitCarryOverTest {

    private static final int[] ESSENTIAL_SLOTS = {0, 6, 8, 30, 31, 33};

    @Test
    void aCarriedStackGoesBackToItsOwnSlotWhenItIsFree() {
        boolean[] occupied = new boolean[36];
        occupied[0] = true;
        occupied[1] = true;
        assertArrayEquals(new int[]{13}, KitCarryOver.planSlots(new int[]{13}, occupied));
    }

    @Test
    void aCarriedStackTakesTheFirstFreeSlotWhenItsOwnSlotIsTaken() {
        boolean[] occupied = new boolean[36];
        occupied[0] = true;
        occupied[1] = true;
        occupied[5] = true;
        assertArrayEquals(new int[]{2}, KitCarryOver.planSlots(new int[]{5}, occupied));
    }

    @Test
    void ringsFromEssentialKitSlotsAreNeverRestoredIntoAFullKit() {
        // The blocker: a ring from slot 0 used to be written over the sword,
        // and the same happened for shield, bow, pickaxe, crossbow and axe.
        boolean[] occupied = new boolean[36];
        Arrays.fill(occupied, true);
        for (int origin : ESSENTIAL_SLOTS) {
            assertArrayEquals(new int[]{-1},
                    KitCarryOver.planSlots(new int[]{origin}, occupied),
                    "ring from slot " + origin);
        }
    }

    @Test
    void aFullKitLeavesEvenANonEssentialRingOut() {
        boolean[] occupied = new boolean[36];
        Arrays.fill(occupied, true);
        assertArrayEquals(new int[]{-1, -1},
                KitCarryOver.planSlots(new int[]{13, 20}, occupied));
    }

    @Test
    void essentialSlotsAreSkippedEvenWhenTheyAreEmpty() {
        for (int essential : ESSENTIAL_SLOTS) {
            boolean[] occupied = new boolean[36];
            Arrays.fill(occupied, true);
            occupied[essential] = false;
            assertArrayEquals(new int[]{-1},
                    KitCarryOver.planSlots(new int[]{essential}, occupied),
                    "free essential slot " + essential);
        }
        boolean[] onlySwordFree = new boolean[36];
        Arrays.fill(onlySwordFree, true);
        onlySwordFree[0] = false;
        assertEquals(0, KitCarryOver.firstFree(onlySwordFree));
        assertEquals(-1, KitCarryOver.firstRestorable(onlySwordFree));
        assertFalse(KitCarryOver.isEssentialSlot(13));
    }

    @Test
    void theEssentialSetIsExactlySwordShieldBowPickaxeCrossbowAxe() {
        assertEquals(Set.of(0, 6, 8, 30, 31, 33), KitCarryOver.ESSENTIAL_SLOTS);
        for (int slot : ESSENTIAL_SLOTS) {
            assertTrue(KitCarryOver.isEssentialSlot(slot), "slot " + slot);
        }
        assertFalse(KitCarryOver.isEssentialSlot(1));
        assertFalse(KitCarryOver.isEssentialSlot(27));
    }

    @Test
    void eachFreeSlotIsPlannedOnlyOnce() {
        boolean[] occupied = new boolean[6];
        occupied[2] = true;
        assertArrayEquals(new int[]{1, 3, 4},
                KitCarryOver.planSlots(new int[]{1, 1, 1}, occupied));
    }

    @Test
    void missingInputsPlanNothingButStillReportNoHome() {
        assertEquals(0, KitCarryOver.planSlots(null, new boolean[36]).length);
        assertArrayEquals(new int[]{-1}, KitCarryOver.planSlots(new int[]{1}, null));
        assertEquals(0, KitCarryOver.planSlots(null, null).length);
        assertEquals(-1, KitCarryOver.firstFree(null));
        assertEquals(-1, KitCarryOver.firstFree(new boolean[0]));
        assertEquals(-1, KitCarryOver.firstRestorable(null));
        assertEquals(-1, KitCarryOver.firstRestorable(new boolean[0]));
        assertFalse(KitCarryOver.restorable(1, null));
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
