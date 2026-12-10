package gg.guab.rickroll;

import java.util.Locale;

/**
 * Pure decisions and wording for the show-pack handshake. Kept free of Bukkit so the reminder rate limit and the
 * bounded decline retries can be unit tested without a server.
 */
final class PackPolicy {

    static final long REMIND_INTERVAL_MILLIS = 30_000L;

    static final String REMINDER_TEXT = "The show pack was declined. Download it to watch the screen.";
    static final String REMINDER_BUTTON = "[Download show pack]";
    static final String REMINDER_HOVER = "Download the cinema pack";

    /** Fallback-screen subtitle; the title and Pigstep sting still carry the reveal. */
    static final String FALLBACK_SUBTITLE = "show pack declined";

    private PackPolicy() {
    }

    /** At most one chat reminder per player per interval, and none when the reminder is switched off. */
    static boolean shouldRemind(long lastReminderAt, long now, boolean enabled) {
        return enabled && (lastReminderAt <= 0L || now - lastReminderAt >= REMIND_INTERVAL_MILLIS);
    }

    static boolean canRetry(int retriesUsed, int maxRetries) {
        return Math.max(0, retriesUsed) < Math.max(0, maxRetries);
    }

    static boolean shouldFallback(int retriesUsed, int maxRetries) {
        return !canRetry(retriesUsed, maxRetries);
    }

    /** Plain-text mirror of the chat reminder, used by tests to keep the wording spoiler-free. */
    static String reminderLine() {
        return "[Cinema] " + REMINDER_TEXT + " " + REMINDER_BUTTON;
    }

    /** True when player-facing reminder/title text would give away the joke. */
    static boolean spoilsJoke(String text) {
        if (text == null) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        return lower.contains("rickroll") || lower.contains("rick roll")
                || lower.contains("rickrolling") || lower.contains("rick rolling");
    }
}
