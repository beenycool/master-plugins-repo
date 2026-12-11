package gg.guab.gambling;

/**
 * The bounds the blackjack config is clamped to. A bad edit must not create an
 * impossible table: a dealer that stands below 17 or above 21, an empty shoe,
 * a sub-one-point minimum, a maximum below the minimum or a timeout that is
 * either instant or effectively forever.
 */
final class BlackjackRules {

    static final int MIN_STANDS_ON = 17;
    static final int MAX_STANDS_ON = 21;
    static final int MIN_DECKS = 1;
    static final int MAX_DECKS = 8;
    static final int MIN_TIMEOUT_SECONDS = 10;
    static final int MAX_TIMEOUT_SECONDS = 600;

    private BlackjackRules() {
    }

    /** The table minimum, never below one point. */
    static long minBet(long configured) {
        return Math.max(1L, configured);
    }

    /**
     * The table maximum. A negative value keeps the documented "no upper
     * limit" meaning ({@code -1}); anything else is never below the minimum.
     */
    static long maxBet(long configuredMin, long configuredMax) {
        long min = minBet(configuredMin);
        return configuredMax < 0L ? -1L : Math.max(min, configuredMax);
    }

    /** The dealer draws until this total; 17-21 only. */
    static int dealerStandsOn(int configured) {
        return Math.clamp(configured, MIN_STANDS_ON, MAX_STANDS_ON);
    }

    /** The shoe size in decks, 1-8. */
    static int decks(int configured) {
        return Math.clamp(configured, MIN_DECKS, MAX_DECKS);
    }

    /** The action clock, 10 seconds to 10 minutes. */
    static int timeoutSeconds(int configured) {
        return Math.clamp(configured, MIN_TIMEOUT_SECONDS, MAX_TIMEOUT_SECONDS);
    }

    static long timeoutMillis(int configuredSeconds) {
        return timeoutSeconds(configuredSeconds) * 1000L;
    }
}
