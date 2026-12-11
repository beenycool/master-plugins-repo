package gg.guab.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Allows one {@code WARNING} per player per window and reports repeat offences
 * so the caller can log them at {@code FINE}. Forged hub clicks can arrive as
 * fast as the client can send them, so the old global clear-at-256 cache could
 * be emptied by one player and used to flood the log again.
 *
 * <p>The map is an access-ordered LRU capped at {@link #MAX_PLAYERS}, so a click
 * storm cannot grow it without bound.</p>
 */
final class PlayerWarningLimiter {

    static final long DEFAULT_WINDOW_MILLIS = 60_000L;
    static final int MAX_PLAYERS = 1024;

    private final long windowMillis;
    private final Map<UUID, Long> lastWarning = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Long> eldest) {
            return size() > MAX_PLAYERS;
        }
    };

    PlayerWarningLimiter() {
        this(DEFAULT_WINDOW_MILLIS);
    }

    PlayerWarningLimiter(long windowMillis) {
        this.windowMillis = Math.max(0L, windowMillis);
    }

    /**
     * Records an offence.
     *
     * @return true when it should be logged at {@code WARNING}; false when the
     *         player has already had a warning inside the window and the line
     *         belongs at {@code FINE}
     */
    synchronized boolean shouldWarn(UUID player, long now) {
        if (player == null) {
            return true;
        }
        Long last = lastWarning.get(player);
        if (last != null && now - last < windowMillis) {
            return false;
        }
        lastWarning.put(player, now);
        return true;
    }

    synchronized int size() {
        return lastWarning.size();
    }
}
