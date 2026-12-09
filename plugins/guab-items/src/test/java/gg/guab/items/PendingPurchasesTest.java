package gg.guab.items;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PendingPurchasesTest {

    private final BeerBrand brand = new BeerBrand("stella", "Stella", new BeerStyle(
            "lager", "Lager", 4.2, 568, 10,
            net.kyori.adventure.text.format.NamedTextColor.GOLD,
            List.of("Stella"), List.of("cheap"), List.of(), false),
            "guab:beer_stella", 4.2, 568);

    @Test
    void quittingDrainsEveryPendingPourSoEachCanBeRefunded() {
        PendingPurchases pending = new PendingPurchases();
        UUID player = UUID.randomUUID();
        UUID other = UUID.randomUUID();

        PendingPurchases.Purchase first = pending.hold(player, brand, 2, 20L);
        PendingPurchases.Purchase second = pending.hold(player, brand, 1, 10L);
        pending.hold(other, brand, 1, 10L);

        List<PendingPurchases.Purchase> refunded = pending.take(player);

        assertEquals(List.of(first, second), refunded);
        assertEquals(30L, refunded.stream().mapToLong(PendingPurchases.Purchase::paid).sum());
        assertEquals(0, pending.size(player));
        assertEquals(1, pending.size(other));
        // The delivery task still fires a couple of ticks later; it must find
        // the receipt gone and not hand out a pint that was already refunded.
        assertFalse(pending.release(first));
    }

    @Test
    void releaseOnlyRemovesTheExactPourThatFinished() {
        PendingPurchases pending = new PendingPurchases();
        UUID player = UUID.randomUUID();
        PendingPurchases.Purchase first = pending.hold(player, brand, 1, 10L);
        PendingPurchases.Purchase second = pending.hold(player, brand, 1, 10L);

        assertTrue(pending.release(first));
        assertFalse(pending.release(first));
        assertEquals(1, pending.size(player));

        List<PendingPurchases.Purchase> left = pending.drainAll();
        assertEquals(List.of(second), left);
        assertEquals(0, pending.size(player));
    }

    @Test
    void disableDrainsEveryPlayersOutstandingPour() {
        PendingPurchases pending = new PendingPurchases();
        pending.hold(UUID.randomUUID(), brand, 1, 10L);
        pending.hold(UUID.randomUUID(), brand, 3, 30L);

        assertEquals(2, pending.drainAll().size());
        assertTrue(pending.drainAll().isEmpty());
    }
}
