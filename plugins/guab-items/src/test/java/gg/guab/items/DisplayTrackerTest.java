package gg.guab.items;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DisplayTrackerTest {

    @Test
    void dropRemovesTheExactDisplayAndLeavesItsTwinAlone() {
        DisplayTracker<String> tracker = new DisplayTracker<>();
        UUID owner = UUID.randomUUID();
        String first = new String("pint");
        String second = new String("pint");

        tracker.track(owner, first);
        tracker.track(owner, second);

        assertTrue(tracker.drop(owner, second));
        assertEquals(1, tracker.count(owner));
        assertSame(first, tracker.removeAll(owner).get(0));
        assertFalse(tracker.drop(owner, second));
    }

    @Test
    void removeAllOnlyClearsOneOwner() {
        DisplayTracker<String> tracker = new DisplayTracker<>();
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        tracker.track(alice, "alice-dart");
        tracker.track(bob, "bob-label");

        List<String> removed = tracker.removeAll(alice);

        assertEquals(List.of("alice-dart"), removed);
        assertEquals(0, tracker.count(alice));
        assertEquals(1, tracker.count(bob));
        assertEquals(1, tracker.size());
    }

    @Test
    void drainReturnsEverythingAndEmptiesTheTracker() {
        DisplayTracker<String> tracker = new DisplayTracker<>();
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        tracker.track(alice, "pint");
        tracker.track(bob, "label");
        tracker.track(alice, "wall-dart");

        List<String> drained = tracker.drain();

        assertEquals(3, drained.size());
        assertEquals(0, tracker.size());
        assertEquals(0, tracker.count(alice));
        assertEquals(0, tracker.count(bob));
        assertTrue(tracker.removeAll(bob).isEmpty());
    }

    @Test
    void nullOwnersAndDisplaysAreIgnored() {
        DisplayTracker<String> tracker = new DisplayTracker<>();
        tracker.track(null, "orphan");
        tracker.track(UUID.randomUUID(), null);

        assertEquals(0, tracker.size());
        assertFalse(tracker.drop(null, "orphan"));
    }
}
