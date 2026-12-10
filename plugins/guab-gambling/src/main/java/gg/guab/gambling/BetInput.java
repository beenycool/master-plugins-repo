package gg.guab.gambling;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Bet arithmetic for the blackjack bet dialog. The ledger stays 64-bit; the
 * exact text field accepts every {@code long} stake and is validated rather
 * than silently clamped.
 */
final class BetInput {

    /** Accepts {@code 1,000} but not {@code 1,2,3}. */
    private static final Pattern GROUPED = Pattern.compile("\\d{1,3}(,\\d{3})+");

    private BetInput() {
    }

    /** A selected stake, or a one-line reason the exact field was rejected. */
    record Choice(long bet, String error) {

        boolean valid() {
            return error == null;
        }
    }

    /** The lowest allowed bet, never below one point. */
    static long floor(long minBet) {
        return Math.max(1L, minBet);
    }

    /** True when the configured limits can ever be satisfied. */
    static boolean limitsUsable(long minBet, long maxBet) {
        return maxBet <= 0L || maxBet >= floor(minBet);
    }

    /** The highest bet this player could actually cover, honouring the config cap. */
    static long ceiling(long maxBet, long balance) {
        long affordable = Math.max(0L, balance);
        return maxBet > 0 ? Math.min(maxBet, affordable) : affordable;
    }

    static boolean canBet(long minBet, long maxBet, long balance) {
        return limitsUsable(minBet, maxBet) && Math.max(0L, balance) >= floor(minBet);
    }

    static long clamp(long value, long minBet, long maxBet, long balance) {
        long floor = floor(minBet);
        long top = Math.max(floor, ceiling(maxBet, balance));
        return Math.max(floor, Math.min(value, top));
    }

    /**
     * Resolves the Deal button on the custom-bet page. A blank or non-numeric
     * field is rejected rather than treated as a default, so a typo never
     * stakes a different amount.
     */
    static Choice choose(String exactText, long minBet, long maxBet, long balance) {
        long floor = floor(minBet);
        if (!limitsUsable(minBet, maxBet)) {
            return new Choice(0L, "The table limits are unusable. Tell an admin.");
        }
        if (balance < floor) {
            return new Choice(0L,
                    "You need at least " + format(floor) + " points (balance " + format(balance) + ").");
        }
        String typed = exactText == null ? "" : exactText.trim();
        if (typed.isEmpty()) {
            return new Choice(0L, "Enter a whole number of points, e.g. " + format(floor) + ".");
        }
        String cleaned = GROUPED.matcher(typed).matches() ? typed.replace(",", "") : typed;
        long exact;
        try {
            exact = Long.parseLong(cleaned);
        } catch (NumberFormatException exception) {
            return new Choice(0L, "Enter a whole number of points, e.g. " + format(floor) + ".");
        }
        if (exact < floor) {
            return new Choice(0L, "Bet at least " + format(floor) + " points.");
        }
        if (maxBet > 0L && exact > maxBet) {
            return new Choice(0L, "Bet at most " + format(maxBet) + " points.");
        }
        if (exact > balance) {
            return new Choice(0L, "You only have " + format(balance) + " points.");
        }
        return new Choice(exact, null);
    }

    /** Group large stakes so the dialog and tooltips are easy to read. */
    static String format(long points) {
        return String.format(Locale.US, "%,d", points);
    }
}
