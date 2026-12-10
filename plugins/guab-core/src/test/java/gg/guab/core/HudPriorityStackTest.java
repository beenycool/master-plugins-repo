package gg.guab.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HudPriorityStackTest {

    @Test
    void higherPriorityWinsEvenWhenItArrivesFirst() {
        HudPriorityStack<String> stack = new HudPriorityStack<>();
        long now = 1_000L;
        HudPriorityStack.Entry<String> hint = stack.put(10, "venue hint", now + 5_000);
        HudPriorityStack.Entry<String> points = stack.put(30, "+50 pts", now + 500);

        assertEquals(points, stack.top(now));
        assertEquals("+50 pts", stack.top(now).payload());
        assertEquals(hint, stack.top(now + 600),
                "after the flash expires the hint becomes the top slot");
    }

    @Test
    void removingTheTopFallsBackToTheNextLiveSlot() {
        HudPriorityStack<String> stack = new HudPriorityStack<>();
        long now = 1_000L;
        HudPriorityStack.Entry<String> hint = stack.put(10, "hint", now + 5_000);
        HudPriorityStack.Entry<String> points = stack.put(30, "points", now + 500);

        stack.remove(points);

        assertEquals(hint, stack.top(now));
        assertEquals("hint", stack.top(now).payload());
    }

    @Test
    void expiredEntriesAreSkippedAndEverythingExpiresToEmpty() {
        HudPriorityStack<String> stack = new HudPriorityStack<>();
        long now = 1_000L;
        stack.put(10, "hint", now + 100);
        stack.put(30, "points", now + 50);

        assertNull(stack.top(now + 200));
        assertFalse(stack.isEmpty(), "slots stay bookkept until their task runs");
    }

    @Test
    void samePriorityReplacesTheOldSlot() {
        HudPriorityStack<String> stack = new HudPriorityStack<>();
        long now = 1_000L;
        stack.put(30, "first", now + 500);
        HudPriorityStack.Entry<String> second = stack.put(30, "second", now + 900);

        assertEquals(second, stack.top(now));
        assertEquals("second", stack.top(now).payload());
    }
}
