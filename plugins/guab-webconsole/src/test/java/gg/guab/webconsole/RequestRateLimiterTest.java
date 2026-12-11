package gg.guab.webconsole;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RequestRateLimiterTest {

    @Test
    void perRemoteWindowExpires() {
        RequestRateLimiter limiter = new RequestRateLimiter(2, 100, 16, 60_000L);

        assertTrue(limiter.allow("10.0.0.1", 0L));
        assertTrue(limiter.allow("10.0.0.1", 1L));
        assertFalse(limiter.allow("10.0.0.1", 2L), "third hit in the window is refused");
        assertTrue(limiter.allow("10.0.0.1", 60_000L), "the window slides");
    }

    @Test
    void otherRemotesHaveTheirOwnBucket() {
        RequestRateLimiter limiter = new RequestRateLimiter(1, 100, 16, 60_000L);

        assertTrue(limiter.allow("10.0.0.1", 0L));
        assertFalse(limiter.allow("10.0.0.1", 0L));
        assertTrue(limiter.allow("10.0.0.2", 0L));
    }

    @Test
    void globalBucketCapsEveryCaller() {
        RequestRateLimiter limiter = new RequestRateLimiter(10, 3, 16, 60_000L);

        assertTrue(limiter.allow("10.0.0.1", 0L));
        assertTrue(limiter.allow("10.0.0.2", 0L));
        assertTrue(limiter.allow("10.0.0.3", 0L));
        assertFalse(limiter.allow("10.0.0.4", 0L), "the global bucket is full");
        assertTrue(limiter.allow("10.0.0.4", 60_000L));
    }

    @Test
    void trackedRemotesAreCapped() {
        RequestRateLimiter limiter = new RequestRateLimiter(1, 10_000, 8, 60_000L);

        for (int index = 0; index < 100; index++) {
            limiter.allow("10.0.0." + index, index);
        }

        assertTrue(limiter.trackedRemotes() <= 8);
        assertEquals(8, limiter.trackedRemotes());
    }
}
