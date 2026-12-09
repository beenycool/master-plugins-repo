package gg.guab.core;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Small recent-change log for {@code /points history}. The in-memory ring is the
 * single source of truth; when a directory is supplied a dirty player is written
 * to {@code history/<uuid>.yml} by a coalesced async flush, so a busy Vault
 * caller does not do disk I/O on every balance change. Call {@link #flush()} for
 * a synchronous final write (plugin disable, {@code /guabcore save}).
 *
 * <p>History files are read lazily the first time a player is touched, so
 * enabling the plugin never walks one file per known player. Each record bumps a
 * per-player version; a flush captures the version with its snapshot and marks
 * the player dirty again if a record landed while the snapshot was being
 * written, so an overlapping flush can never drop a change.</p>
 *
 * <p>Kept separate so ordering, trimming, coalescing and the YAML round-trip are
 * easy to unit-test without a running server.</p>
 */
final class PointsHistoryLog {

    static final int DEFAULT_LIMIT = 20;

    /**
     * Schedules one coalesced flush. Production supplies the Paper scheduler;
     * a plain {@code Runnable} list keeps the tests deterministic.
     */
    @FunctionalInterface
    interface FlushScheduler {
        void schedule(Runnable flush);
    }

    /**
     * Writes one player snapshot. Production uses {@link #writeSnapshot};
     * tests replace it to simulate a slow disk and record during the write.
     */
    @FunctionalInterface
    interface SnapshotWriter {
        void write(Path file, List<Change> snapshot) throws IOException;
    }

    record Change(long delta, long before, long after, Instant at, String reason) {
    }

    private final int limit;
    private final Path directory;
    private final FlushScheduler scheduler;
    private final SnapshotWriter writer;
    private final Map<UUID, Deque<Change>> histories = new ConcurrentHashMap<>();
    /** Players whose latest in-memory state has not reached disk yet. */
    private final Set<UUID> dirty = ConcurrentHashMap.newKeySet();
    /** Bumped by every record; a flush uses it to detect changes it did not write. */
    private final Map<UUID, AtomicLong> versions = new ConcurrentHashMap<>();
    private final AtomicBoolean flushScheduled = new AtomicBoolean();
    /**
     * Serialises snapshot capture and the file write. Keeping both under one
     * lock means an older snapshot can never be written after a newer one.
     */
    private final Object writeLock = new Object();

    PointsHistoryLog() {
        this(null, DEFAULT_LIMIT, null);
    }

    PointsHistoryLog(int limit) {
        this(null, limit, null);
    }

    PointsHistoryLog(Path directory) {
        this(directory, DEFAULT_LIMIT, null);
    }

    PointsHistoryLog(Path directory, int limit) {
        this(directory, limit, null);
    }

    PointsHistoryLog(Path directory, int limit, FlushScheduler scheduler) {
        this(directory, limit, scheduler, PointsHistoryLog::writeSnapshot);
    }

    PointsHistoryLog(Path directory, int limit, FlushScheduler scheduler,
            SnapshotWriter writer) {
        this.limit = Math.max(1, limit);
        this.directory = directory;
        // No directory means nothing to persist, so do not leave tasks scheduled.
        this.scheduler = directory == null ? null : scheduler;
        this.writer = writer == null ? PointsHistoryLog::writeSnapshot : writer;
        // No bulk load here: each history file is read on first access for that
        // player, which keeps onEnable off the disk for every known player.
    }

    void record(UUID player, long before, long after, Instant at) {
        record(player, before, after, at, null);
    }

    void record(UUID player, long before, long after, Instant at, String reason) {
        if (player == null || before == after) {
            return;
        }
        String detail = reason == null || reason.isBlank() ? null : reason.trim();
        AtomicLong version = versions.computeIfAbsent(player, key -> new AtomicLong());
        Deque<Change> changes = changesFor(player);
        synchronized (changes) {
            changes.addFirst(new Change(after - before, before, after,
                    at == null ? Instant.now() : at, detail));
            while (changes.size() > limit) {
                changes.removeLast();
            }
            version.incrementAndGet();
        }
        if (directory == null) {
            return;
        }
        dirty.add(player);
        requestFlush();
    }

    /**
     * Newest first. Reads {@code history/<uuid>.yml} on first access for the
     * player; the deque is complete by the time this returns.
     */
    List<Change> recent(UUID player) {
        if (player == null) {
            return List.of();
        }
        Deque<Change> changes = changesFor(player);
        synchronized (changes) {
            return new ArrayList<>(changes);
        }
    }

    /**
     * Writes every dirty player now. Safe from any thread; concurrent callers
     * serialise on the write lock. A record that lands while its snapshot is
     * being written bumps the player's version, so the player is marked dirty
     * again and the next flush picks the change up.
     */
    void flush() {
        if (directory == null) {
            return;
        }
        for (UUID player : new ArrayList<>(dirty)) {
            flushPlayer(player);
        }
    }

    void clear(UUID player) {
        if (player == null) {
            return;
        }
        synchronized (writeLock) {
            histories.remove(player);
            dirty.remove(player);
            versions.remove(player);
            if (directory == null) {
                return;
            }
            try {
                Files.deleteIfExists(fileFor(player));
            } catch (IOException ignored) {
                // The in-memory entry is gone; a stale file is harmless.
            }
        }
    }

    private void flushPlayer(UUID player) {
        synchronized (writeLock) {
            if (!dirty.remove(player)) {
                // Another flush already claimed this player.
                return;
            }
            Deque<Change> changes = histories.get(player);
            if (changes == null) {
                // Cleared while queued: nothing in memory to write.
                return;
            }
            long version;
            List<Change> snapshot;
            synchronized (changes) {
                version = versionOf(player);
                snapshot = new ArrayList<>(changes);
            }
            persist(player, snapshot);
            if (versionOf(player) != version) {
                // A record arrived after the snapshot was captured. The file now
                // holds the older snapshot, so keep the player dirty for the next
                // pass instead of losing the change.
                dirty.add(player);
            }
        }
    }

    /**
     * Coalesces every record in a short window into a single async write. A
     * record that lands while the write is running schedules the next one.
     */
    private void requestFlush() {
        if (directory == null) {
            return;
        }
        if (scheduler == null) {
            // No plugin scheduler (for example a plain unit test): write inline.
            flush();
            return;
        }
        if (!flushScheduled.compareAndSet(false, true)) {
            return;
        }
        try {
            scheduler.schedule(this::runScheduledFlush);
        } catch (RuntimeException exception) {
            // The scheduler is gone (plugin disabling); the final flush still wins.
            flushScheduled.set(false);
            flush();
        }
    }

    private void runScheduledFlush() {
        try {
            flush();
        } finally {
            flushScheduled.set(false);
        }
        if (!dirty.isEmpty()) {
            requestFlush();
        }
    }

    /**
     * The player's in-memory deque, reading their history file the first time
     * they are touched. The read runs inside the map's per-key lock, so a
     * concurrent record waits for it and then appends on top of the loaded rows
     * instead of replacing them.
     */
    private Deque<Change> changesFor(UUID player) {
        Deque<Change> changes = histories.get(player);
        if (changes != null) {
            return changes;
        }
        return histories.computeIfAbsent(player, key -> directory == null
                ? new ArrayDeque<>()
                : readHistory(key));
    }

    private long versionOf(UUID player) {
        AtomicLong version = versions.get(player);
        return version == null ? 0L : version.get();
    }

    /** Reads one player's rows, newest first; empty when absent or unreadable. */
    private Deque<Change> readHistory(UUID player) {
        Deque<Change> changes = new ArrayDeque<>();
        Path file = fileFor(player);
        if (!Files.isRegularFile(file)) {
            return changes;
        }
        try {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file.toFile());
            for (Map<?, ?> row : yaml.getMapList("entries")) {
                if (changes.size() >= limit) {
                    break;
                }
                Long delta = asLong(row.get("delta"));
                Long before = asLong(row.get("before"));
                Long after = asLong(row.get("after"));
                if (delta == null || before == null || after == null) {
                    continue;
                }
                String reason = row.get("reason") == null ? null
                        : String.valueOf(row.get("reason"));
                if (reason != null && reason.isBlank()) {
                    reason = null;
                }
                changes.addLast(new Change(delta, before, after,
                        parseInstant(row.get("time")), reason));
            }
        } catch (RuntimeException ignored) {
            // A single broken history file must not stop the server or hide the rest.
        }
        return changes;
    }

    /** Caller holds {@link #writeLock}. */
    private void persist(UUID player, List<Change> snapshot) {
        if (directory == null) {
            return;
        }
        try {
            if (snapshot.isEmpty()) {
                Files.deleteIfExists(fileFor(player));
            } else {
                writer.write(fileFor(player), snapshot);
            }
        } catch (IOException | RuntimeException ignored) {
            // Keep the in-memory log usable even when the disk write fails.
        }
    }

    /** Default {@link SnapshotWriter}: atomic YAML write of the given rows. */
    static void writeSnapshot(Path file, List<Change> snapshot) throws IOException {
        YamlConfiguration yaml = new YamlConfiguration();
        List<Map<String, Object>> rows = new ArrayList<>(snapshot.size());
        for (Change change : snapshot) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("time", change.at().toString());
            row.put("delta", change.delta());
            row.put("before", change.before());
            row.put("after", change.after());
            if (change.reason() != null) {
                row.put("reason", change.reason());
            }
            rows.add(row);
        }
        yaml.set("entries", rows);
        YamlFiles.writeAtomic(file, yaml);
    }

    private Path fileFor(UUID player) {
        return directory.resolve(player + ".yml");
    }

    private static Long asLong(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }

    private static Instant parseInstant(Object value) {
        if (value == null) {
            return Instant.EPOCH;
        }
        try {
            return Instant.parse(String.valueOf(value));
        } catch (RuntimeException ignored) {
            return Instant.EPOCH;
        }
    }
}
