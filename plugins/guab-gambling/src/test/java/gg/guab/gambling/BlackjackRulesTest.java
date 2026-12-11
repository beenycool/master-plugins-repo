package gg.guab.gambling;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BlackjackRulesTest {

    @Test
    void theMinimumBetNeverDropsBelowOne() {
        assertEquals(1L, BlackjackRules.minBet(0L));
        assertEquals(1L, BlackjackRules.minBet(-50L));
        assertEquals(10L, BlackjackRules.minBet(10L));
    }

    @Test
    void theMaximumIsNoLimitOnlyForANegativeValue() {
        assertEquals(-1L, BlackjackRules.maxBet(10L, -1L));
        assertEquals(-1L, BlackjackRules.maxBet(10L, -50L));
        assertEquals(10L, BlackjackRules.maxBet(10L, 0L));
        assertEquals(10L, BlackjackRules.maxBet(10L, 5L));
        assertEquals(50L, BlackjackRules.maxBet(10L, 50L));
        assertEquals(1L, BlackjackRules.maxBet(0L, 0L));
    }

    @Test
    void theDealerStandsBetweenSeventeenAndTwentyOne() {
        assertEquals(17, BlackjackRules.dealerStandsOn(0));
        assertEquals(17, BlackjackRules.dealerStandsOn(16));
        assertEquals(17, BlackjackRules.dealerStandsOn(17));
        assertEquals(21, BlackjackRules.dealerStandsOn(21));
        assertEquals(21, BlackjackRules.dealerStandsOn(22));
    }

    @Test
    void theShoeHasOneToEightDecks() {
        assertEquals(1, BlackjackRules.decks(-4));
        assertEquals(1, BlackjackRules.decks(0));
        assertEquals(1, BlackjackRules.decks(1));
        assertEquals(8, BlackjackRules.decks(8));
        assertEquals(8, BlackjackRules.decks(9));
    }

    @Test
    void theActionClockIsTenSecondsToTenMinutes() {
        assertEquals(10, BlackjackRules.timeoutSeconds(0));
        assertEquals(10, BlackjackRules.timeoutSeconds(9));
        assertEquals(120, BlackjackRules.timeoutSeconds(120));
        assertEquals(600, BlackjackRules.timeoutSeconds(601));
        assertEquals(10_000L, BlackjackRules.timeoutMillis(1));
        assertEquals(600_000L, BlackjackRules.timeoutMillis(99_999));
    }
}
