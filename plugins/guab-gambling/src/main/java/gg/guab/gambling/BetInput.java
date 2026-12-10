package gg.guab.gambling;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Bet arithmetic for the dialog's float slider. The ledger stays 64-bit; the
 * slider is only clamped because Minecraft's number-range input is a float.
 * Anything above {@link #SLIDER_CEILING} can be bet exactly with the dialog's
 * text field or {@code /bj <bet>}.
 */
final class BetInput {

    /** 2^24: the largest integer a float can represent exactly. */
    static final long SLIDER_CEILING = 1L << 24;

    /** Accepts {@code 1,000} but not {@code 1,2,3}. */
    private static final Pattern GROUPED = Pattern.compile("\\d{1,3}(,\\d{3})+");

    private BetInput() {
    }

    /** A selected stake, or a one-line reason the exact field was rejected. */
    record Choice(long bet, boolean exact, String error) {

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

    /** The number of points a submitted slider position means. */
    static long fromFloat(Float value, long minBet, long maxBet, long balance) {
        long floor = floor(minBet);
        if (value == null || value.isNaN()) {
            return floor;
        }
        return clamp(Math.round(value.doubleValue()), minBet, maxBet, balance);
    }

    static float sliderMax(long minBet, long maxBet, long balance) {
        long floor = floor(minBet);
        long top = Math.max(floor, Math.min(SLIDER_CEILING, ceiling(maxBet, balance)));
        // The slider must never show a value the player cannot actually bet.
        return (float) top;
    }

    static float initial(long preferred, long minBet, long maxBet, long balance) {
        return (float) Math.min(SLIDER_CEILING, clamp(preferred, minBet, maxBet, balance));
    }

    /**
     * Resolves the Deal button. A non-blank exact field wins over the slider and
     * is validated rather than silently clamped, so a typo never stakes a
     * different amount. A blank exact field keeps the old slider behaviour.
     */
    static Choice choose(String exactText, Float slider, long minBet, long maxBet, long balance) {
        long floor = floor(minBet);
        if (!limitsUsable(minBet, maxBet)) {
            return new Choice(0L, false, "The table limits are unusable. Tell an admin.");
        }
        if (balance < floor) {
            return new Choice(0L, false,
                    "You need at least " + format(floor) + " points (balance " + format(balance) + ").");
        }
        if (exactText != null && !exactText.isBlank()) {
            String typed = exactText.trim();
            String cleaned = GROUPED.matcher(typed).matches() ? typed.replace(",", "") : typed;
            long exact;
            try {
                exact = Long.parseLong(cleaned);
            } catch (NumberFormatException exception) {
                return new Choice(0L, true, "Enter a whole number of points, e.g. " + format(floor) + ".");
            }
            if (exact < floor) {
                return new Choice(0L, true, "Bet at least " + format(floor) + " points.");
            }
            if (maxBet > 0L && exact > maxBet) {
                return new Choice(0L, true, "Bet at most " + format(maxBet) + " points.");
            }
            if (exact > balance) {
                return new Choice(0L, true, "You only have " + format(balance) + " points.");
            }
            return new Choice(exact, true, null);
        }
        return new Choice(fromFloat(slider, minBet, maxBet, balance), false, null);
    }

    /** Group large stakes so the dialog and tooltips are easy to read. */
    static String format(long points) {
        return String.format(Locale.US, "%,d", points);
    }
}
