package gg.guab.gambling;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The pure seating decision behind /blackjack, with no Bukkit state involved. */
class BlackjackSeatDecisionTest {

    @Test
    void walksAnOnlineIdlePlayerWhoIsAwayFromTheTable() {
        assertEquals(BlackjackCommand.SeatDecision.SEAT,
                BlackjackCommand.decideSeat(true, false, false, false, false));
    }

    @Test
    void leavesAPlayerAlreadyAtTheTableAlone() {
        assertEquals(BlackjackCommand.SeatDecision.ALREADY_THERE,
                BlackjackCommand.decideSeat(true, true, false, false, false));
    }

    @Test
    void neverMovesALiveHand() {
        assertEquals(BlackjackCommand.SeatDecision.MID_HAND,
                BlackjackCommand.decideSeat(true, false, true, false, false));
        assertEquals(BlackjackCommand.SeatDecision.MID_HAND,
                BlackjackCommand.decideSeat(true, true, true, false, false));
    }

    @Test
    void refusesPlayersWhoAreOfflineDeadOrBusy() {
        assertEquals(BlackjackCommand.SeatDecision.OFFLINE,
                BlackjackCommand.decideSeat(false, false, false, false, false));
        assertEquals(BlackjackCommand.SeatDecision.DEAD,
                BlackjackCommand.decideSeat(true, false, false, true, false));
        assertEquals(BlackjackCommand.SeatDecision.BUSY,
                BlackjackCommand.decideSeat(true, false, false, false, true));
    }
}
