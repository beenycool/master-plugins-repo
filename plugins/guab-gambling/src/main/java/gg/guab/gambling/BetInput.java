package gg.guab.gambling;

/**
 * Bet arithmetic for the dialog's float slider. The ledger stays 64-bit; the
 * slider is only clamped because Minecraft's number-range input is a float.
 * Anything above {@link #SLIDER_CEILING} can still be bet exactly with
 * {@code /bj <bet>}.
 */
final class BetInput {

    /** 2^24: the largest integer a float can represent exactly. */
    static final long SLIDER_CEILING = 1L << 24;

    private BetInput() {
    }

    /** The highest bet this player could actually cover, honouring the config cap. */
    static long ceiling(long maxBet, long balance) {
        long affordable = Math.max(0L, balance);
        return maxBet > 0 ? Math.min(maxBet, affordable) : affordable;
    }

    static boolean canBet(long minBet, long maxBet, long balance) {
        return ceiling(maxBet, balance) >= Math.max(1L, minBet);
    }

    static long clamp(long value, long minBet, long maxBet, long balance) {
        long floor = Math.max(1L, minBet);
        long top = Math.max(floor, ceiling(maxBet, balance));
        return Math.max(floor, Math.min(value, top));
    }

    /** The number of points a submitted slider position means. */
    static long fromFloat(Float value, long minBet, long maxBet, long balance) {
        long floor = Math.max(1L, minBet);
        if (value == null || value.isNaN()) {
            return floor;
        }
        return clamp(Math.round(value.doubleValue()), minBet, maxBet, balance);
    }

    static float sliderMax(long minBet, long maxBet, long balance) {
        long floor = Math.max(1L, minBet);
        long top = Math.max(floor, Math.min(SLIDER_CEILING, ceiling(maxBet, balance)));
        // Vanilla sliders need a non-empty range; a player who can only afford the
        // minimum still gets a one-point range that clamps back to the minimum.
        return top > floor ? (float) top : (float) (floor + 1L);
    }

    static float initial(long preferred, long minBet, long maxBet, long balance) {
        return (float) Math.min(SLIDER_CEILING, clamp(preferred, minBet, maxBet, balance));
    }
}
