package gg.guab.core;

import java.util.Comparator;
import java.util.Map;
import java.util.TreeMap;

/**
 * A tiny priority stack of action-bar slots for one player. Priority decides
 * which slot owns the bar; the expiry timestamp lets an incoming lower-priority
 * hint stay queued while a points flash finishes, so the bar falls back to it
 * instead of going blank.
 *
 * <p>Pure Java so the ordering and expiry rules can be unit-tested without a
 * running server. One slot per priority: a newer message at the same priority
 * replaces the old one.</p>
 */
final class HudPriorityStack<T> {

    /** One queued action-bar message and the moment it stops owning the bar. */
    static final class Entry<T> {

        private final int priority;
        private final T payload;
        private final long expiresAt;

        private Entry(int priority, T payload, long expiresAt) {
            this.priority = priority;
            this.payload = payload;
            this.expiresAt = expiresAt;
        }

        int priority() {
            return priority;
        }

        T payload() {
            return payload;
        }

        long expiresAt() {
            return expiresAt;
        }
    }

    private final Map<Integer, Entry<T>> slots =
            new TreeMap<>(Comparator.reverseOrder());

    /** Adds or replaces the slot at this priority and returns the new entry. */
    synchronized Entry<T> put(int priority, T payload, long expiresAt) {
        Entry<T> entry = new Entry<>(priority, payload, expiresAt);
        slots.put(priority, entry);
        return entry;
    }

    /** The highest-priority slot that has not expired at {@code now}, or null. */
    synchronized Entry<T> top(long now) {
        for (Entry<T> entry : slots.values()) {
            if (entry.expiresAt() > now) {
                return entry;
            }
        }
        return null;
    }

    /** Whether this exact entry is currently the highest live slot. */
    synchronized boolean isTop(Entry<T> entry, long now) {
        return entry != null && top(now) == entry;
    }

    /** Removes an entry only while it still owns its priority slot. */
    synchronized void remove(Entry<T> entry) {
        if (entry == null) {
            return;
        }
        Entry<T> current = slots.get(entry.priority());
        if (current == entry) {
            slots.remove(entry.priority());
        }
    }

    synchronized boolean isEmpty() {
        return slots.isEmpty();
    }

    synchronized void clear() {
        slots.clear();
    }
}
