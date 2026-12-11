package gg.guab.webconsole;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Sliding-window limits for the web console: one bucket per source IP and one
 * global bucket across every caller, including {@code /health}. The per-IP map
 * is an access-ordered LRU with a hard size cap, so spoofed or rotating source
 * addresses cannot grow it without bound.
 */
final class RequestRateLimiter {

    private final int perRemoteLimit;
    private final int globalLimit;
    private final int maxRemotes;
    private final long windowMillis;
    private final Deque<Long> globalHits = new ArrayDeque<>();
    private final Map<String, Deque<Long>> remoteHits =
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Deque<Long>> eldest) {
                    return size() > maxRemotes;
                }
            };

    RequestRateLimiter(int perRemoteLimit, int globalLimit, int maxRemotes, long windowMillis) {
        this.perRemoteLimit = Math.max(1, perRemoteLimit);
        this.globalLimit = Math.max(1, globalLimit);
        this.maxRemotes = Math.max(1, maxRemotes);
        this.windowMillis = Math.max(1L, windowMillis);
    }

    /** Records the request when both buckets have room; otherwise rejects it. */
    synchronized boolean allow(String remote, long now) {
        prune(globalHits, now);
        if (globalHits.size() >= globalLimit) {
            return false;
        }
        String key = remote == null ? "" : remote;
        Deque<Long> hits = remoteHits.get(key);
        if (hits == null) {
            hits = new ArrayDeque<>();
            remoteHits.put(key, hits);
        }
        prune(hits, now);
        if (hits.size() >= perRemoteLimit) {
            return false;
        }
        hits.addLast(now);
        globalHits.addLast(now);
        return true;
    }

    /** Number of tracked source addresses; used by the unit tests and status logging. */
    synchronized int trackedRemotes() {
        return remoteHits.size();
    }

    private void prune(Deque<Long> hits, long now) {
        while (!hits.isEmpty() && now - hits.peekFirst() >= windowMillis) {
            hits.pollFirst();
        }
    }
}
