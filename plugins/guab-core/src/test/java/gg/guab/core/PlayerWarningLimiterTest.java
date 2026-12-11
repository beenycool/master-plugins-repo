package gg.guab.core;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerWarningLimiterTest {

    @Test
    void firstOffenceWarnsAndRepeatsInsideTheWindowAreFine() {
        PlayerWarningLimiter limiter = new PlayerWarningLimiter(60_000L);
        UUID player = UUID.randomUUID();

        assertTrue(limiter.shouldWarn(player, 1_000L));
        assertFalse(limiter.shouldWarn(player, 1_001L));
        assertFalse(limiter.shouldWarn(player, 60_999L));
        assertTrue(limiter.shouldWarn(player, 61_000L),
                "a new window earns a fresh warning");
    }

    @Test
    void eachPlayerGetsItsOwnWarning() {
        PlayerWarningLimiter limiter = new PlayerWarningLimiter(60_000L);
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();

        assertTrue(limiter.shouldWarn(alice, 0L));
        assertTrue(limiter.shouldWarn(bob, 0L));
        assertFalse(limiter.shouldWarn(alice, 1L));
    }

    @Test
    void theMapIsCapped() {
        PlayerWarningLimiter limiter = new PlayerWarningLimiter(60_000L);

        for (int index = 0; index <= PlayerWarningLimiter.MAX_PLAYERS; index++) {
            limiter.shouldWarn(UUID.randomUUID(), index);
        }

        assertTrue(limiter.size() <= PlayerWarningLimiter.MAX_PLAYERS);
    }

    @Test
    void nullPlayerAlwaysWarnsAndZeroWindowNeverThrottles() {
        PlayerWarningLimiter limiter = new PlayerWarningLimiter(0L);
        UUID player = UUID.randomUUID();

        assertTrue(limiter.shouldWarn(null, 0L));
        assertTrue(limiter.shouldWarn(player, 0L));
        assertTrue(limiter.shouldWarn(player, 0L));
    }
}
