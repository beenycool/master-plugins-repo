package gg.guab.gambling;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TableSeatsTest {

    @Test
    void seatsAreAllocatedOnceAndStayStable() {
        TableSeats seats = new TableSeats(TableGeometry.SEATS);
        UUID first = UUID.randomUUID();

        assertEquals(0, seats.seatFor(first));
        assertEquals(0, seats.seatFor(first), "a player keeps the same seat");
        assertEquals(1, seats.seatFor(UUID.randomUUID()));
        assertEquals(2, seats.seatFor(UUID.randomUUID()));
        assertEquals(3, seats.taken());
    }

    @Test
    void aFourthConcurrentHandIsRefusedInsteadOfSharingASeat() {
        TableSeats seats = new TableSeats(TableGeometry.SEATS);
        UUID[] owners = {
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()
        };

        assertTrue(seats.reserve(owners[0]));
        assertTrue(seats.reserve(owners[1]));
        assertTrue(seats.reserve(owners[2]));

        assertFalse(seats.reserve(owners[3]), "the table only has three seats");
        assertEquals(TableSeats.NO_SEAT, seats.seatFor(owners[3]));
        assertFalse(seats.isSeated(owners[3]));
        assertEquals(3, seats.taken());

        // Every original owner must still have their own seat.
        assertEquals(0, seats.seatFor(owners[0]));
        assertEquals(1, seats.seatFor(owners[1]));
        assertEquals(2, seats.seatFor(owners[2]));
    }

    @Test
    void releasingASeatLetsTheNextHandIn() {
        TableSeats seats = new TableSeats(TableGeometry.SEATS);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        UUID fourth = UUID.randomUUID();

        seats.reserve(first);
        seats.reserve(second);
        seats.reserve(third);
        assertFalse(seats.reserve(fourth));

        seats.release(second);
        assertFalse(seats.isSeated(second));

        assertTrue(seats.reserve(fourth));
        assertEquals(1, seats.seatFor(fourth), "the freed seat is reused");
        assertEquals(3, seats.taken());
    }

    @Test
    void clearFreesEverySeat() {
        TableSeats seats = new TableSeats(TableGeometry.SEATS);
        seats.reserve(UUID.randomUUID());
        seats.reserve(UUID.randomUUID());

        seats.clear();

        assertEquals(0, seats.taken());
    }
}
