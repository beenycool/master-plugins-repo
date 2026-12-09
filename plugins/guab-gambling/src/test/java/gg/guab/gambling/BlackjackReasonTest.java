package gg.guab.gambling;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BlackjackReasonTest {

    @Test
    void ledgerReasonsMatchTheHistoryText() {
        assertEquals("Blackjack (bet)", BlackjackReason.BET.reason());
        assertEquals("Blackjack (win)", BlackjackReason.WIN.reason());
        assertEquals("Blackjack (push)", BlackjackReason.PUSH.reason());
        assertEquals("Blackjack (double)", BlackjackReason.DOUBLE.reason());
        assertEquals("Blackjack (insurance)", BlackjackReason.INSURANCE.reason());
    }

    @Test
    void settledPayoutsAreWinsExceptForAPush() {
        assertEquals(BlackjackReason.PUSH, BlackjackReason.forOutcome("Push"));
        assertEquals(BlackjackReason.WIN, BlackjackReason.forOutcome("Win"));
        assertEquals(BlackjackReason.WIN, BlackjackReason.forOutcome("Blackjack"));
    }
}
