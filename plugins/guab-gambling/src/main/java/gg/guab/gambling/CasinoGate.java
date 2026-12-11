package gg.guab.gambling;

/**
 * Pure venue-entry and leave decisions for {@code /casino}. Keeping these out
 * of the command lets the permission, hand and activity gates be tested without
 * a server, and makes it obvious that an admin override only applies to an
 * actual {@code guab.casino.admin} holder.
 */
final class CasinoGate {

    /** Why {@code /casino leave} is allowed or refused. */
    enum LeaveDecision {
        ALLOWED,
        NO_PERMISSION,
        LIVE_HAND,
        NOT_IN_CASINO,
        BUSY
    }

    private CasinoGate() {
    }

    /**
     * The event gate stays closed to everyone except an explicit admin
     * override by a player who actually holds {@code guab.casino.admin}.
     */
    static boolean entryAllowed(boolean eventEnabled, boolean override) {
        return eventEnabled || override;
    }

    /** Neither a plain walk-in nor a non-admin override may pull a busy player. */
    static boolean activityBlocks(boolean override, boolean busyElsewhere) {
        return !override && busyElsewhere;
    }

    /**
     * {@code /casino leave} is only for a player using the venue: in the casino
     * world, or holding a live table lease. A live hand is refused rather than
     * refunded, so leaving can never turn a losing hand into a push. Leaving
     * uses the same activity gate as entry: another venue keeps its player.
     */
    static LeaveDecision decideLeave(boolean permitted, boolean liveHand,
                                     boolean inCasinoWorld, boolean leased,
                                     boolean busyElsewhere) {
        if (!permitted) {
            return LeaveDecision.NO_PERMISSION;
        }
        if (liveHand) {
            return LeaveDecision.LIVE_HAND;
        }
        if (!inCasinoWorld && !leased) {
            return LeaveDecision.NOT_IN_CASINO;
        }
        if (busyElsewhere) {
            return LeaveDecision.BUSY;
        }
        return LeaveDecision.ALLOWED;
    }
}
