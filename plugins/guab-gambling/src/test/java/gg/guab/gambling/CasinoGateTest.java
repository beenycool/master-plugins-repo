package gg.guab.gambling;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure /casino enter and leave gates. */
class CasinoGateTest {

    @Test
    void aClosedVenueOnlyOpensForARealAdminOverride() {
        assertTrue(CasinoGate.entryAllowed(true, false));
        assertFalse(CasinoGate.entryAllowed(false, false));
        assertTrue(CasinoGate.entryAllowed(false, true), "admin override is enough");
    }

    @Test
    void nonAdminsAlwaysPassTheActivityGate() {
        assertTrue(CasinoGate.activityBlocks(false, true));
        assertFalse(CasinoGate.activityBlocks(false, false));
        assertFalse(CasinoGate.activityBlocks(true, true));
    }

    @Test
    void leaveRequiresTheVenuePermissionFirst() {
        assertEquals(CasinoGate.LeaveDecision.NO_PERMISSION,
                CasinoGate.decideLeave(false, true, true, true, true));
    }

    @Test
    void aLiveHandIsNeverTeleportedOutForARefund() {
        assertEquals(CasinoGate.LeaveDecision.LIVE_HAND,
                CasinoGate.decideLeave(true, true, true, true, false));
        assertEquals(CasinoGate.LeaveDecision.LIVE_HAND,
                CasinoGate.decideLeave(true, true, false, true, true));
    }

    @Test
    void leaveNeedsTheCasinoWorldOrATableLease() {
        assertEquals(CasinoGate.LeaveDecision.NOT_IN_CASINO,
                CasinoGate.decideLeave(true, false, false, false, false));
        assertEquals(CasinoGate.LeaveDecision.ALLOWED,
                CasinoGate.decideLeave(true, false, false, true, false));
        assertEquals(CasinoGate.LeaveDecision.ALLOWED,
                CasinoGate.decideLeave(true, false, true, false, false));
    }

    @Test
    void busyPlayersCannotUseLeaveToEscapeAnotherActivity() {
        assertEquals(CasinoGate.LeaveDecision.BUSY,
                CasinoGate.decideLeave(true, false, true, false, true));
    }
}
