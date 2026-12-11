package gg.guab.gambling;

/**
 * Pure bet and payout arithmetic shared by the table and its tests. Keeping the
 * guards here means the chat flow and the bet dialog cannot disagree, and
 * payouts use the 64-bit points ledger rather than the old 32-bit ceiling.
 */
final class BetMath {

    private BetMath() {
    }

    /** True when {@code bet} is positive and inside the configured table limits. */
    static boolean validBet(long bet, long min, long max) {
        long floor = Math.max(1L, min);
        return bet >= floor && (max <= 0L || bet <= max);
    }

    /** Doubling is only safe while the doubled stake still fits in a {@code long}. */
    static boolean canDouble(long bet) {
        return bet > 0L && bet <= Long.MAX_VALUE / 2L;
    }

    /** Clamp a payout to a non-negative ledger value. */
    static long payout(long amount) {
        return Math.max(0L, amount);
    }

    /** A normal or dealer-bust win returns the stake plus the stake. */
    static long winPayout(long bet) {
        if (!canDouble(bet)) {
            return Long.MAX_VALUE;
        }
        return payout(bet * 2L);
    }

    /**
     * A natural blackjack returns the stake plus the configured bonus multiple.
     * The bonus is floored, not rounded: an odd stake at the usual 3:2 must not
     * gain an extra half-point (11 points pays 27, not 28).
     */
    static long naturalPayout(long bet, double multiplier) {
        if (Double.isNaN(multiplier) || multiplier <= 0.0) {
            return payout(bet);
        }
        if (Double.isInfinite(multiplier)) {
            return Long.MAX_VALUE;
        }
        double scaled = (double) bet * multiplier;
        if (scaled >= (double) Long.MAX_VALUE) {
            return Long.MAX_VALUE;
        }
        long bonus = scaled <= 0.0 ? 0L : (long) Math.floor(scaled);
        long total = bet + bonus;
        if (total < bet) {
            return Long.MAX_VALUE;
        }
        return payout(total);
    }
}
