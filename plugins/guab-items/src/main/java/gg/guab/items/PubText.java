package gg.guab.items;

import java.util.Locale;

/**
 * Small, Bukkit-free formatting helpers for pub counters. Keeping "1 pint" in
 * one place stops the hub tile, the chat counter and the leaderboard hologram
 * from disagreeing.
 */
final class PubText {

    private PubText() {
    }

    /** {@code 0 pints}, {@code 1 pint}, {@code 3 pints}. */
    static String pints(int count) {
        int safe = Math.max(0, count);
        return safe + (safe == 1 ? " pint" : " pints");
    }

    /** The one-decimal alcohol unit label, e.g. {@code 2.4u}. */
    static String units(double units) {
        return String.format(Locale.ROOT, "%.1f", Math.max(0.0, units)) + "u";
    }
}
