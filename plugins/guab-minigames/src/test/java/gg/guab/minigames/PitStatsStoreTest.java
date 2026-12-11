package gg.guab.minigames;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PitStatsStoreTest {

    @Test
    void aKillerCannotClaimTheirOwnBounty() {
        UUID killer = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        assertFalse(PitStatsStore.claimableBy(killer, killer));
        assertTrue(PitStatsStore.claimableBy(other, killer));
        // Legacy records written before the placer was stored stay claimable.
        assertTrue(PitStatsStore.claimableBy(null, killer));
        assertTrue(PitStatsStore.claimableBy(killer, null));
    }

    @Test
    void legacyBountyRecordsHaveNoPlacer() {
        PitStatsStore.Bounty bounty = new PitStatsStore.Bounty(UUID.randomUUID());
        assertNull(bounty.placer());
        assertEquals(0L, bounty.amount());
        assertEquals("unknown", bounty.name());
    }
}
