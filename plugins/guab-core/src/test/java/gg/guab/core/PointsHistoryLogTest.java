package gg.guab.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PointsHistoryLogTest {

    @Test
    void newestChangesComeFirst() {
        PointsHistoryLog log = new PointsHistoryLog();
        UUID player = UUID.randomUUID();
        Instant base = Instant.parse("2026-01-01T00:00:00Z");

        log.record(player, 0, 10, base);
        log.record(player, 10, 7, base.plusSeconds(1));
        log.record(player, 7, 27, base.plusSeconds(2));

        List<PointsHistoryLog.Change> recent = log.recent(player);
        assertEquals(3, recent.size());
        assertEquals(20L, recent.get(0).delta());
        assertEquals(-3L, recent.get(1).delta());
        assertEquals(10L, recent.get(2).delta());
        assertEquals(7L, recent.get(0).before());
        assertEquals(27L, recent.get(0).after());
    }

    @Test
    void zeroDeltaIsIgnoredAndOldEntriesAreTrimmed() {
        PointsHistoryLog log = new PointsHistoryLog(2);
        UUID player = UUID.randomUUID();
        Instant base = Instant.now();

        log.record(player, 5, 5, base);
        log.record(player, 0, 1, base);
        log.record(player, 1, 3, base.plusSeconds(1));
        log.record(player, 3, 6, base.plusSeconds(2));

        List<PointsHistoryLog.Change> recent = log.recent(player);
        assertEquals(2, recent.size());
        assertEquals(3L, recent.get(0).delta());
        assertEquals(2L, recent.get(1).delta());
    }

    @Test
    void reasonsAreKeptAndBlankReasonsBecomeNull() {
        PointsHistoryLog log = new PointsHistoryLog();
        UUID player = UUID.randomUUID();
        Instant base = Instant.now();

        log.record(player, 0, 50, base, "Battle Pit (kill)");
        log.record(player, 50, 20, base.plusSeconds(1), "  ");

        List<PointsHistoryLog.Change> recent = log.recent(player);
        assertEquals("Battle Pit (kill)", recent.get(1).reason());
        assertNull(recent.get(0).reason());
    }

    @Test
    void historyRoundTripsThroughPlayerYamlFiles(@TempDir Path temp) {
        UUID player = UUID.randomUUID();
        Instant base = Instant.parse("2026-01-01T00:00:00Z");
        PointsHistoryLog original = new PointsHistoryLog(temp);
        original.record(player, 0, 50, base, "Battle Pit (kill)");
        original.record(player, 50, 20, base.plusSeconds(1), "Casino bet");
        original.flush();

        PointsHistoryLog reloaded = new PointsHistoryLog(temp);
        List<PointsHistoryLog.Change> recent = reloaded.recent(player);

        assertEquals(2, recent.size());
        assertEquals(-30L, recent.get(0).delta());
        assertEquals(50L, recent.get(0).before());
        assertEquals(20L, recent.get(0).after());
        assertEquals("Casino bet", recent.get(0).reason());
        assertEquals(base.plusSeconds(1), recent.get(0).at());
        assertEquals(50L, recent.get(1).delta());
        assertEquals("Battle Pit (kill)", recent.get(1).reason());
    }

    @Test
    void persistedHistoryRespectsTheLimit(@TempDir Path temp) {
        UUID player = UUID.randomUUID();
        Instant base = Instant.now();
        PointsHistoryLog original = new PointsHistoryLog(temp, 2);
        original.record(player, 0, 1, base, "first");
        original.record(player, 1, 3, base.plusSeconds(1), "second");
        original.record(player, 3, 6, base.plusSeconds(2), "third");
        original.flush();

        PointsHistoryLog reloaded = new PointsHistoryLog(temp, 2);
        List<PointsHistoryLog.Change> recent = reloaded.recent(player);

        assertEquals(2, recent.size());
        assertEquals("third", recent.get(0).reason());
        assertEquals("second", recent.get(1).reason());
    }

    @Test
    void recordsAreCoalescedIntoOneScheduledWrite(@TempDir Path temp) {
        List<Runnable> tasks = new ArrayList<>();
        AtomicInteger scheduled = new AtomicInteger();
        PointsHistoryLog log = new PointsHistoryLog(temp, PointsHistoryLog.DEFAULT_LIMIT,
                runnable -> {
                    scheduled.incrementAndGet();
                    tasks.add(runnable);
                });
        UUID player = UUID.randomUUID();
        Instant base = Instant.parse("2026-01-01T00:00:00Z");

        log.record(player, 0, 10, base, "first");
        log.record(player, 10, 20, base.plusSeconds(1), "second");
        log.record(player, 20, 30, base.plusSeconds(2), "third");

        assertEquals(1, scheduled.get(), "one write per coalescing window");
        assertFalse(Files.exists(temp.resolve(player + ".yml")),
                "record must not touch the disk");
        assertEquals(3, log.recent(player).size());

        tasks.remove(0).run();

        assertTrue(Files.exists(temp.resolve(player + ".yml")));
        PointsHistoryLog reloaded = new PointsHistoryLog(temp);
        List<PointsHistoryLog.Change> recent = reloaded.recent(player);
        assertEquals(3, recent.size());
        assertEquals("third", recent.get(0).reason());
        assertEquals(30L, recent.get(0).after());
    }

    @Test
    void flushWritesPendingEntriesWithoutWaitingForTheScheduler(@TempDir Path temp) {
        List<Runnable> tasks = new ArrayList<>();
        PointsHistoryLog log = new PointsHistoryLog(temp, PointsHistoryLog.DEFAULT_LIMIT,
                tasks::add);
        UUID player = UUID.randomUUID();

        log.record(player, 0, 50, Instant.now(), "Casino bet");
        assertEquals(1, tasks.size());

        log.flush();

        PointsHistoryLog reloaded = new PointsHistoryLog(temp);
        assertEquals(1, reloaded.recent(player).size());
        assertEquals("Casino bet", reloaded.recent(player).get(0).reason());

        // The late scheduled task is a harmless no-op.
        tasks.remove(0).run();
        assertEquals(1, reloaded.recent(player).size());
    }

    @Test
    void aRecordAfterAFlushSchedulesTheNextWrite(@TempDir Path temp) {
        List<Runnable> tasks = new ArrayList<>();
        AtomicInteger scheduled = new AtomicInteger();
        PointsHistoryLog log = new PointsHistoryLog(temp, PointsHistoryLog.DEFAULT_LIMIT,
                runnable -> {
                    scheduled.incrementAndGet();
                    tasks.add(runnable);
                });
        UUID player = UUID.randomUUID();
        Instant base = Instant.now();

        log.record(player, 0, 10, base, "first");
        assertEquals(1, scheduled.get());
        tasks.remove(0).run();

        log.record(player, 10, 20, base.plusSeconds(1), "second");
        assertEquals(2, scheduled.get(), "a new record opens a new window");

        tasks.remove(0).run();
        PointsHistoryLog reloaded = new PointsHistoryLog(temp);
        assertEquals(2, reloaded.recent(player).size());
        assertEquals("second", reloaded.recent(player).get(0).reason());
    }

    @Test
    void clearDropsPendingWrites(@TempDir Path temp) throws Exception {
        PointsHistoryLog log = new PointsHistoryLog(temp, PointsHistoryLog.DEFAULT_LIMIT,
                runnable -> {
                });
        UUID player = UUID.randomUUID();

        log.record(player, 0, 10, Instant.now(), "first");
        log.clear(player);
        log.flush();

        assertFalse(Files.exists(temp.resolve(player + ".yml")));
        assertTrue(log.recent(player).isEmpty());
    }

    @Test
    void historyIsReadLazilyOnFirstAccess(@TempDir Path temp) throws Exception {
        UUID player = UUID.randomUUID();
        Instant base = Instant.parse("2026-01-01T00:00:00Z");
        PointsHistoryLog original = new PointsHistoryLog(temp);
        original.record(player, 0, 50, base, "Battle Pit (kill)");
        original.flush();

        Path file = temp.resolve(player + ".yml");
        byte[] stored = Files.readAllBytes(file);

        // Constructing the log must not walk the history directory. Removing the
        // file before the first access proves nothing was cached eagerly.
        PointsHistoryLog lazy = new PointsHistoryLog(temp);
        Files.delete(file);
        assertTrue(lazy.recent(player).isEmpty(),
                "construction must not have loaded the history file");

        // Reading the file back in restores the row for a fresh instance.
        Files.write(file, stored);
        PointsHistoryLog reloaded = new PointsHistoryLog(temp);
        List<PointsHistoryLog.Change> recent = reloaded.recent(player);
        assertEquals(1, recent.size());
        assertEquals(50L, recent.get(0).delta());
        assertEquals("Battle Pit (kill)", recent.get(0).reason());
        assertEquals(base, recent.get(0).at());
    }

    @Test
    void theFirstRecordAfterAReopenAppendsToTheStoredHistory(@TempDir Path temp) {
        UUID player = UUID.randomUUID();
        Instant base = Instant.parse("2026-01-01T00:00:00Z");
        PointsHistoryLog original = new PointsHistoryLog(temp);
        original.record(player, 0, 50, base, "Battle Pit (kill)");
        original.flush();

        // No read first: the record itself triggers the lazy load, and the new
        // row must land on top of the persisted ones rather than replace them.
        PointsHistoryLog reopened = new PointsHistoryLog(temp);
        reopened.record(player, 50, 20, base.plusSeconds(1), "Casino bet");

        List<PointsHistoryLog.Change> recent = reopened.recent(player);
        assertEquals(2, recent.size());
        assertEquals("Casino bet", recent.get(0).reason());
        assertEquals(20L, recent.get(0).after());
        assertEquals("Battle Pit (kill)", recent.get(1).reason());

        reopened.flush();

        PointsHistoryLog reloaded = new PointsHistoryLog(temp);
        assertEquals(2, reloaded.recent(player).size());
        assertEquals("Casino bet", reloaded.recent(player).get(0).reason());
    }

    @Test
    void aRecordThatLandsWhileAnOlderSnapshotIsWrittenIsNotLost(@TempDir Path temp) {
        List<Runnable> tasks = new ArrayList<>();
        UUID player = UUID.randomUUID();
        Instant base = Instant.parse("2026-01-01T00:00:00Z");
        AtomicBoolean injected = new AtomicBoolean();
        AtomicReference<PointsHistoryLog> reference = new AtomicReference<>();

        PointsHistoryLog log = new PointsHistoryLog(temp, PointsHistoryLog.DEFAULT_LIMIT,
                tasks::add,
                (file, snapshot) -> {
                    if (injected.compareAndSet(false, true)) {
                        // A balance change arrives after this snapshot was captured...
                        reference.get().record(player, 20, 25, base.plusSeconds(2),
                                "during write");
                        // ...and an overlapping flush writes the newer snapshot first.
                        reference.get().flush();
                    }
                    PointsHistoryLog.writeSnapshot(file, snapshot);
                });
        reference.set(log);

        log.record(player, 0, 10, base, "first");
        log.record(player, 10, 20, base.plusSeconds(1), "second");
        log.flush();

        // The outer flush wrote its older snapshot last. The player must have been
        // marked dirty again, so the queued flush repairs the file.
        while (!tasks.isEmpty()) {
            tasks.remove(0).run();
        }

        PointsHistoryLog reloaded = new PointsHistoryLog(temp);
        List<PointsHistoryLog.Change> recent = reloaded.recent(player);
        assertEquals(3, recent.size(), "the change recorded during the write must survive");
        assertEquals("during write", recent.get(0).reason());
        assertEquals(25L, recent.get(0).after());
        assertEquals("second", recent.get(1).reason());
        assertEquals("first", recent.get(2).reason());
    }

    @Test
    void concurrentRecordsKeepTheInMemoryLimitAndFlushOnce(@TempDir Path temp) throws Exception {
        PointsHistoryLog log = new PointsHistoryLog(temp, 5, runnable -> {
        });
        UUID player = UUID.randomUUID();
        Instant base = Instant.now();

        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            for (int thread = 0; thread < 4; thread++) {
                pool.submit(() -> {
                    for (int i = 0; i < 100; i++) {
                        log.record(player, i, i + 1L, base, "record " + i);
                    }
                });
            }
        } finally {
            pool.shutdown();
        }
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        assertEquals(5, log.recent(player).size());

        log.flush();

        PointsHistoryLog reloaded = new PointsHistoryLog(temp, 5);
        assertEquals(5, reloaded.recent(player).size());
    }
}
