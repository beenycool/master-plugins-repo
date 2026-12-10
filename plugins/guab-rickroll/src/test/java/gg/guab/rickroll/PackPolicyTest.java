package gg.guab.rickroll;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackPolicyTest {

    @Test
    void reminderTextDoesNotRevealTheJoke() {
        assertEquals("[Cinema] The show pack was declined. Download it to watch the screen. [Download show pack]",
                PackPolicy.reminderLine());
        assertFalse(PackPolicy.spoilsJoke(PackPolicy.reminderLine()),
                "reminder must not mention the rickroll: " + PackPolicy.reminderLine());
        assertFalse(PackPolicy.spoilsJoke(PackPolicy.REMINDER_HOVER));
        assertTrue(PackPolicy.reminderLine().contains("show pack"));
        assertTrue(PackPolicy.reminderLine().contains("[Download show pack]"));
    }

    @Test
    void fallbackSubtitleDoesNotRevealTheJoke() {
        assertFalse(PackPolicy.FALLBACK_SUBTITLE.isBlank());
        assertTrue(PackPolicy.FALLBACK_SUBTITLE.contains("show pack"));
        assertFalse(PackPolicy.spoilsJoke(PackPolicy.FALLBACK_SUBTITLE));
    }

    @Test
    void spoilerCheckCatchesEveryWording() {
        assertTrue(PackPolicy.spoilsJoke("rickroll"));
        assertTrue(PackPolicy.spoilsJoke("Rick Roll"));
        assertTrue(PackPolicy.spoilsJoke("RICKROLLING"));
        assertTrue(PackPolicy.spoilsJoke("rick rolling"));
        assertFalse(PackPolicy.spoilsJoke("show pack declined"));
        assertFalse(PackPolicy.spoilsJoke(null));
    }

    @Test
    void reminderIsRateLimitedAndCanBeDisabled() {
        assertTrue(PackPolicy.shouldRemind(0L, 1_000L, true));
        assertFalse(PackPolicy.shouldRemind(0L, 1_000L, false));
        assertFalse(PackPolicy.shouldRemind(1_000L, 1_000L + PackPolicy.REMIND_INTERVAL_MILLIS - 1L, true));
        assertTrue(PackPolicy.shouldRemind(1_000L, 1_000L + PackPolicy.REMIND_INTERVAL_MILLIS, true));
        assertFalse(PackPolicy.shouldRemind(1_000L, 500L, true), "a backwards clock must not bypass the limit");
    }

    @Test
    void retriesAreBoundedBeforeFallback() {
        assertTrue(PackPolicy.canRetry(0, 2));
        assertTrue(PackPolicy.canRetry(1, 2));
        assertFalse(PackPolicy.canRetry(2, 2));
        assertFalse(PackPolicy.shouldFallback(1, 2));
        assertTrue(PackPolicy.shouldFallback(2, 2));

        assertTrue(PackPolicy.shouldFallback(0, 0), "decline-retries: 0 falls back on the first decline");
        assertFalse(PackPolicy.canRetry(0, -1));
        assertFalse(PackPolicy.canRetry(-1, 0));
    }

    @Test
    void twoRetriesThenFallbackFollowsTheDeclineCycle() {
        int maxRetries = 2;
        int retriesUsed = 0;
        for (int attempt = 0; attempt < maxRetries; attempt++) {
            assertTrue(PackPolicy.canRetry(retriesUsed, maxRetries));
            retriesUsed++;
        }
        assertTrue(PackPolicy.shouldFallback(retriesUsed, maxRetries));
    }
}
