package gg.guab.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The drunk meter lives at {@link HudChannel#PRIORITY_METER}. A points flash
 * at a higher priority must not permanently mask it: when the flash expires,
 * the stack falls back to the latest meter entry. Runs in the core package so
 * the pure priority stack can be tested from the pub's module without a server.
 */
class BeerMeterFallbackTest {

    private static final long NOW = 1_000L;

    @Test
    void aPointsFlashExpiresBackToTheDrunkMeter() {
        HudPriorityStack<String> stack = new HudPriorityStack<>();
        HudPriorityStack.Entry<String> meter = stack.put(
                HudChannel.PRIORITY_METER, "Tipsy · 3.4u", NOW + 1_500L);
        HudPriorityStack.Entry<String> points = stack.put(
                HudChannel.PRIORITY_POINTS, "+50 pts", NOW + 500L);

        assertEquals(points, stack.top(NOW));
        assertEquals(meter, stack.top(NOW + 600L));
    }

    @Test
    void refreshingTheMeterUnderAFlashKeepsTheLatestPill() {
        HudPriorityStack<String> stack = new HudPriorityStack<>();
        stack.put(HudChannel.PRIORITY_METER, "Tipsy · 3.4u", NOW + 1_500L);
        HudPriorityStack.Entry<String> points = stack.put(
                HudChannel.PRIORITY_POINTS, "+50 pts", NOW + 500L);
        HudPriorityStack.Entry<String> latest = stack.put(
                HudChannel.PRIORITY_METER, "Merry · 5.2u", NOW + 1_500L);

        assertEquals(points, stack.top(NOW));
        stack.remove(points);
        assertEquals(latest, stack.top(NOW + 600L));
    }
}
