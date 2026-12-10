package gg.guab.gambling;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlackjackActionDialogTest {

    @Test
    void aLiveHandOffersHitStandAndDouble() {
        BlackjackActionDialog.Decision decision =
                BlackjackActionDialog.decide(true, true, false, false);

        assertEquals(BlackjackActionDialog.Screen.LIVE, decision.screen());
        assertTrue(decision.hit());
        assertTrue(decision.stand());
        assertTrue(decision.doubleDown());
        assertFalse(decision.dealAgain());
        assertFalse(decision.changeBet());
    }

    @Test
    void doubleIsHiddenWhenTheStakeCannotBeDoubled() {
        BlackjackActionDialog.Decision decision =
                BlackjackActionDialog.decide(true, false, false, false);

        assertEquals(BlackjackActionDialog.Screen.LIVE, decision.screen());
        assertTrue(decision.hit());
        assertTrue(decision.stand());
        assertFalse(decision.doubleDown());
    }

    @Test
    void doubleIsHiddenWhileTheDealerIsRevealing() {
        BlackjackActionDialog.Decision decision =
                BlackjackActionDialog.decide(true, true, true, false);

        assertEquals(BlackjackActionDialog.Screen.LIVE, decision.screen());
        assertFalse(decision.hit());
        assertFalse(decision.stand());
        assertFalse(decision.doubleDown());
    }

    @Test
    void aStoredResultOffersDealAgainAndChangeBet() {
        BlackjackActionDialog.Decision decision =
                BlackjackActionDialog.decide(false, false, false, true);

        assertEquals(BlackjackActionDialog.Screen.RESULT, decision.screen());
        assertTrue(decision.dealAgain());
        assertTrue(decision.changeBet());
        assertFalse(decision.hit());
        assertFalse(decision.stand());
        assertFalse(decision.doubleDown());
    }

    @Test
    void noHandAndNoResultFallsBackToTheBetDialog() {
        BlackjackActionDialog.Decision decision =
                BlackjackActionDialog.decide(false, false, false, false);

        assertEquals(BlackjackActionDialog.Screen.BET, decision.screen());
        assertFalse(decision.hit());
        assertFalse(decision.stand());
        assertFalse(decision.doubleDown());
        assertFalse(decision.dealAgain());
        assertFalse(decision.changeBet());
    }

    @Test
    void aLiveHandWinsOverAStaleResult() {
        BlackjackActionDialog.Decision decision =
                BlackjackActionDialog.decide(true, true, false, true);

        assertEquals(BlackjackActionDialog.Screen.LIVE, decision.screen());
        assertFalse(decision.dealAgain());
        assertFalse(decision.changeBet());
    }

    @Test
    void theActionClockCountsWholeSecondsLeft() {
        assertEquals(0L, BlackjackActionDialog.secondsLeft(0L, 1_000L));
        assertEquals(0L, BlackjackActionDialog.secondsLeft(1_000L, 1_000L));
        assertEquals(1L, BlackjackActionDialog.secondsLeft(1_001L, 1_000L));
        assertEquals(12L, BlackjackActionDialog.secondsLeft(12_000L, 0L));
    }
}
