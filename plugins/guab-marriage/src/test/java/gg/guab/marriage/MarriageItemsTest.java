package gg.guab.marriage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The PDC keys are a public contract with SShop and the resource pack, and the
 * ring classification plus the auto-repair presence rule are the whole
 * item-state table, so both are tested without a running server.
 */
class MarriageItemsTest {

    @Test
    void pdcKeysUseTheGuabMarriageNamespace() {
        assertEquals("guabmarriage", MarriageItems.NAMESPACE);
        assertEquals("guabmarriage:engagement_ring",
                MarriageItems.NAMESPACE + ":" + MarriageItems.ENGAGEMENT_KEY);
        assertEquals("guabmarriage:wedding_ring",
                MarriageItems.NAMESPACE + ":" + MarriageItems.WEDDING_KEY);
        assertEquals("guabmarriage:wedding_partner",
                MarriageItems.NAMESPACE + ":" + MarriageItems.PARTNER_KEY);
    }

    @Test
    void engagementWinsWhenBothTagsAreSomehowPresent() {
        assertEquals(MarriageItems.RingKind.ENGAGEMENT, MarriageItems.classify(true, false));
        assertEquals(MarriageItems.RingKind.WEDDING, MarriageItems.classify(false, true));
        assertEquals(MarriageItems.RingKind.ENGAGEMENT, MarriageItems.classify(true, true));
        assertEquals(MarriageItems.RingKind.NONE, MarriageItems.classify(false, false));
    }

    @Test
    void enderChestRingCountsAsPresentForAutoRepair() {
        // Inventory empty, one bound ring in the ender chest: do not issue a
        // replacement, or the same ring exists twice.
        assertFalse(MarriageItems.needsReplacement(0, 1, true));
        // No ring anywhere: repair.
        assertTrue(MarriageItems.needsReplacement(0, 0, true));
        // A ring that is bound to someone else does not count.
        assertTrue(MarriageItems.needsReplacement(0, 1, false));
        // One ring in the inventory is the normal case.
        assertFalse(MarriageItems.needsReplacement(1, 0, true));
        // Duplicates are still repaired.
        assertTrue(MarriageItems.needsReplacement(1, 1, true));
    }

    @Test
    void battlePitSessionNeverAutoRepairsTheRing() {
        // The pit saved inventory owns the ring: even with nothing in the live
        // kit, do not give a replacement that the next kit reset would wipe.
        assertFalse(MarriageItems.shouldAutoRepair(true, 0, 0, true));
        assertFalse(MarriageItems.shouldAutoRepair(true, 0, 1, true));
        assertFalse(MarriageItems.shouldAutoRepair(true, 1, 1, true));
        // A wrong-bound ring is stripped separately, never repaired.
        assertFalse(MarriageItems.shouldAutoRepair(true, 0, 0, false));

        // Outside the pit the existing presence rule is unchanged.
        assertTrue(MarriageItems.shouldAutoRepair(false, 0, 0, true));
        assertFalse(MarriageItems.shouldAutoRepair(false, 0, 1, true));
        assertFalse(MarriageItems.shouldAutoRepair(false, 1, 0, true));
        assertTrue(MarriageItems.shouldAutoRepair(false, 1, 1, true));
        assertTrue(MarriageItems.shouldAutoRepair(false, 0, 1, false));
    }
}
