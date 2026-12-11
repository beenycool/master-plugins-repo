package gg.guab.items;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuizAttemptsTest {

    private final UUID player = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();

    @Test
    void eachPlayerGetsExactlyTwoGuesses() {
        QuizAttempts attempts = new QuizAttempts();

        assertEquals(QuizAttempts.Result.ACCEPTED, attempts.record(player));
        assertEquals(QuizAttempts.Result.FINAL, attempts.record(player));
        assertEquals(QuizAttempts.Result.EXHAUSTED, attempts.record(player));
        assertEquals(QuizAttempts.Result.EXHAUSTED, attempts.record(player));

        assertEquals(QuizAttempts.MAX_ATTEMPTS, attempts.used(player));
        assertTrue(attempts.exhausted(player));
    }

    @Test
    void theBudgetIsPerPlayer() {
        QuizAttempts attempts = new QuizAttempts();

        assertEquals(QuizAttempts.Result.ACCEPTED, attempts.record(player));
        assertEquals(QuizAttempts.Result.FINAL, attempts.record(player));
        assertTrue(attempts.exhausted(player));

        assertEquals(QuizAttempts.Result.ACCEPTED, attempts.record(other));
        assertEquals(QuizAttempts.Result.FINAL, attempts.record(other));
        assertTrue(attempts.exhausted(other));
    }

    @Test
    void aFreshQuestionStartsWithANewBudget() {
        QuizAttempts attempts = new QuizAttempts();
        attempts.record(player);
        attempts.record(player);
        assertTrue(attempts.exhausted(player));

        attempts.reset();

        assertFalse(attempts.exhausted(player));
        assertEquals(0, attempts.used(player));
        assertEquals(QuizAttempts.Result.ACCEPTED, attempts.record(player));
    }

    @Test
    void aNullPlayerIsIgnored() {
        QuizAttempts attempts = new QuizAttempts();

        assertEquals(QuizAttempts.Result.EXHAUSTED, attempts.record(null));
        assertEquals(0, attempts.used(null));
    }
}
