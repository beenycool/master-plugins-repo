package gg.guab.items;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Banked Cloud Step charges and the jump-key edge detector that spends them.
 *
 * <p>Pure state: the input event only asks whether a fresh press happened while
 * airborne, and the charge count is a plain map, so both are unit-testable
 * without a server.</p>
 */
final class CloudStep {

    /** A stack of feathers should not turn into unlimited flight. */
    static final int MAX_CHARGES = 9;

    private final Map<UUID, Integer> charges = new HashMap<>();
    private final Map<UUID, Boolean> held = new HashMap<>();

    int charges(UUID player) {
        return charges.getOrDefault(player, 0);
    }

    void grant(UUID player, int amount) {
        if (amount <= 0) {
            return;
        }
        charges.merge(player, amount, (current, extra) -> Math.min(MAX_CHARGES, current + extra));
    }

    /** Spends one charge; false when the player has none banked. */
    boolean consume(UUID player) {
        int current = charges.getOrDefault(player, 0);
        if (current <= 0) {
            return false;
        }
        if (current == 1) {
            charges.remove(player);
        } else {
            charges.put(player, current - 1);
        }
        return true;
    }

    void clear(UUID player) {
        charges.remove(player);
        held.remove(player);
    }

    /**
     * Tracks the jump key so one held press cannot burn the whole stash.
     *
     * @return true only on a fresh press made while airborne
     */
    boolean jumpPressed(UUID player, boolean jump, boolean onGround) {
        boolean wasHeld = Boolean.TRUE.equals(held.get(player));
        held.put(player, jump);
        if (onGround) {
            return false;
        }
        return jump && !wasHeld;
    }
}
