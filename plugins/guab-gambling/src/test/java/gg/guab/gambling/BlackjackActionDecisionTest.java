package gg.guab.gambling;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The shared /bj, felt-dialog and hotbar action gate. */
class BlackjackActionDecisionTest {

    @Test
    void aLiveHandAtTheTableIsReady() {
        assertEquals(Blackjack.ActionDecision.READY,
                Blackjack.decideAction(true, true, true, false, true, true, false));
    }

    @Test
    void everyGateRefusesBeforeTheActionRuns() {
        assertEquals(Blackjack.ActionDecision.OFFLINE,
                Blackjack.decideAction(false, true, true, false, true, true, false));
        assertEquals(Blackjack.ActionDecision.NO_PERMISSION,
                Blackjack.decideAction(true, false, true, false, true, true, false));
        assertEquals(Blackjack.ActionDecision.BLACKJACK_CLOSED,
                Blackjack.decideAction(true, true, false, false, true, true, false));
        assertEquals(Blackjack.ActionDecision.DEAD,
                Blackjack.decideAction(true, true, true, true, true, true, false));
        assertEquals(Blackjack.ActionDecision.NO_HAND,
                Blackjack.decideAction(true, true, true, false, false, true, false));
        assertEquals(Blackjack.ActionDecision.NOT_AT_TABLE,
                Blackjack.decideAction(true, true, true, false, true, false, false));
        assertEquals(Blackjack.ActionDecision.BUSY_ELSEWHERE,
                Blackjack.decideAction(true, true, true, false, true, true, true));
    }

    @Test
    void offlineWinsOverAMissingHandSoNoMessageIsSent() {
        assertEquals(Blackjack.ActionDecision.OFFLINE,
                Blackjack.decideAction(false, false, false, true, false, false, true));
    }
}
