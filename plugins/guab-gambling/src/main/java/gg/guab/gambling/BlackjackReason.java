package gg.guab.gambling;

/**
 * Ledger reasons attached to every blackjack movement. They appear on
 * {@code /points history} and {@code GuabPointsChangeEvent}, so the label is
 * the player-facing text and must stay stable.
 */
enum BlackjackReason {

    /** The opening stake, taken when a hand starts. */
    BET("Blackjack (bet)"),
    /** A settled win, including a natural blackjack. */
    WIN("Blackjack (win)"),
    /** A push: the stake is returned, so the hand is not a win or a loss. */
    PUSH("Blackjack (push)"),
    /** The second stake taken by a double down. */
    DOUBLE("Blackjack (double)"),
    /**
     * Reserved for the insurance side bet. The table does not offer insurance
     * yet, but the reason exists so a future implementation does not invent a
     * second spelling.
     */
    INSURANCE("Blackjack (insurance)");

    private final String reason;

    BlackjackReason(String reason) {
        this.reason = reason;
    }

    /** The exact reason string written to the points ledger. */
    String reason() {
        return reason;
    }

    /**
     * The reason for a settled payout: a push returns the stake, every other
     * paid outcome (win or natural) is a win. Losses move no points.
     */
    static BlackjackReason forOutcome(String outcome) {
        return "Push".equals(outcome) ? PUSH : WIN;
    }
}
