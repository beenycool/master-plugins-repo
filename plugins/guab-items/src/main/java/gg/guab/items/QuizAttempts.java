package gg.guab.items;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Guess budget for a single pub-quiz question. Every player gets exactly two
 * attempts; the second is marked {@link Result#FINAL} so the caller can send
 * one "no more guesses" line, and later messages are silently ignored. A new
 * instance is created for every question, so the counts reset when the next
 * question is asked.
 */
final class QuizAttempts {

    static final int MAX_ATTEMPTS = 2;

    enum Result {
        /** The first of the player's two guesses. */
        ACCEPTED,
        /** The second and last guess. */
        FINAL,
        /** Both guesses were already used; ignore the message. */
        EXHAUSTED
    }

    private final Map<UUID, Integer> used = new ConcurrentHashMap<>();

    /**
     * Records one guess. The count is incremented before the answer is
     * compared, so a wrong second guess is still the player's last chance.
     */
    Result record(UUID player) {
        if (player == null) {
            return Result.EXHAUSTED;
        }
        Integer previous = used.get(player);
        if (previous != null && previous >= MAX_ATTEMPTS) {
            return Result.EXHAUSTED;
        }
        int attempt = used.merge(player, 1, Integer::sum);
        if (attempt > MAX_ATTEMPTS) {
            return Result.EXHAUSTED;
        }
        return attempt >= MAX_ATTEMPTS ? Result.FINAL : Result.ACCEPTED;
    }

    int used(UUID player) {
        return player == null ? 0 : used.getOrDefault(player, 0);
    }

    boolean exhausted(UUID player) {
        return used(player) >= MAX_ATTEMPTS;
    }

    /** Clears every count; normally a fresh instance is used per question. */
    void reset() {
        used.clear();
    }
}
