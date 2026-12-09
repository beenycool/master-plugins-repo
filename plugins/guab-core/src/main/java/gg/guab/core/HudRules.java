package gg.guab.core;

/**
 * Pure decisions behind the sidebar, nametag and {@code %area%} label.
 *
 * <p>Kept out of {@link HudManager} so the activity-flag rules can be unit
 * tested without a server or a scoreboard. A {@code null} flag set is treated
 * as {@link ActivityService.ActivityFlags#NONE}.</p>
 */
final class HudRules {

    private HudRules() {
    }

    /** Sidebar visibility after spectator mode, the player's preference and the activity flags. */
    static boolean showSidebar(boolean preference, boolean spectator,
                               ActivityService.ActivityFlags flags) {
        return !spectator && preference
                && (flags == null || !flags.hideHudSidebar());
    }

    /** Nametag points visibility after spectator mode, the preference and the activity flags. */
    static boolean showNametag(boolean preference, boolean spectator,
                               ActivityService.ActivityFlags flags) {
        return !spectator && preference
                && (flags == null || !flags.hideNametagPoints());
    }

    /**
     * Resolves the {@code %area%} label: a live activity label wins, then a
     * context provider, then the configured world label, and finally the
     * caller's fallback (the world key for arrivals, {@code hud.area.default}
     * for the HUD).
     */
    static String areaName(String activityLabel, String providerLabel,
                           String configuredLabel, String fallback) {
        String label = firstNonBlank(activityLabel, providerLabel, configuredLabel);
        if (label != null) {
            return label;
        }
        String safeFallback = firstNonBlank(fallback);
        return safeFallback == null ? "Guab" : safeFallback;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }
}
