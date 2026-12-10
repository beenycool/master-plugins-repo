package gg.guab.gambling;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Assigns every live hand to exactly one seat on the felt. Pure Java: the hand
 * start, the bet dialog and the physical table all consult the same registry,
 * so two players can never share a seat owner and a fourth concurrent hand is
 * refused instead of overwriting the third player's position.
 */
final class TableSeats {

    /** Returned by {@link #seatFor(UUID)} when every seat already has an owner. */
    static final int NO_SEAT = -1;

    private final int capacity;
    private final Map<UUID, Integer> seats = new HashMap<>();

    TableSeats(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        this.capacity = capacity;
    }

    /**
     * The player's seat, allocating the lowest free one. Repeating the call for
     * the same player is idempotent; a new player gets {@link #NO_SEAT} when
     * all seats are already owned.
     */
    int seatFor(UUID player) {
        if (player == null) {
            return NO_SEAT;
        }
        Integer existing = seats.get(player);
        if (existing != null) {
            return existing;
        }
        for (int seat = 0; seat < capacity; seat++) {
            if (!seats.containsValue(seat)) {
                seats.put(player, seat);
                return seat;
            }
        }
        return NO_SEAT;
    }

    /** Reserves a seat for a new hand; false when every seat belongs to someone else. */
    boolean reserve(UUID player) {
        return seatFor(player) != NO_SEAT;
    }

    void release(UUID player) {
        if (player != null) {
            seats.remove(player);
        }
    }

    boolean isSeated(UUID player) {
        return player != null && seats.containsKey(player);
    }

    int taken() {
        return seats.size();
    }

    void clear() {
        seats.clear();
    }
}
