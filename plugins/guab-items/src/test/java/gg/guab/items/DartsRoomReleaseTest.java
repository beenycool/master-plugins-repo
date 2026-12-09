package gg.guab.items;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DartsRoomReleaseTest {

    @Test
    void releaseAllCoversLeaseOnlyPlayersLeftByAWorldChange() {
        UUID seatedOnly = UUID.randomUUID();
        UUID returnOnly = UUID.randomUUID();
        UUID leaseOnly = UUID.randomUUID();

        // A world change calls release(player), but the disable backstop must
        // still find anyone who only appears in one of the three maps.
        Set<UUID> tracked = DartsRoom.trackedPlayers(
                Set.of(seatedOnly), Set.of(returnOnly), Set.of(leaseOnly));

        assertEquals(Set.of(seatedOnly, returnOnly, leaseOnly), tracked);
    }

    @Test
    void releaseAllDeduplicatesPlayersHoldingAWholeSetOfRoomState() {
        UUID player = UUID.randomUUID();

        assertEquals(Set.of(player), DartsRoom.trackedPlayers(
                Set.of(player), Set.of(player), Set.of(player)));
    }
}
