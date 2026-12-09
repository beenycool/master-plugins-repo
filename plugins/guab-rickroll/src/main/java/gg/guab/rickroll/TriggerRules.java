package gg.guab.rickroll;

import gg.guab.core.ActivityService;

import java.util.List;

/**
 * Pure decision helpers for natural rickroll triggers.
 *
 * <p>GuabCore's {@link ActivityService} is authoritative: a live lease can ask
 * the rest of the server to leave the player alone, and the cinema activity is
 * always safe from further triggers. {@code trigger.ignore-worlds} survives for
 * one release as a legacy fallback for servers that still rely on it.</p>
 */
final class TriggerRules {

    static final String CINEMA_LABEL = "Cinema";

    private TriggerRules() {
    }

    /** The lease a showing holds for its audience: quiet, safe and HUD-free. */
    static ActivityService.ActivityFlags cinemaFlags() {
        return new ActivityService.ActivityFlags(
                true,   // suppressPranks
                true,   // suppressRickroll
                true,   // suppressKillPlane
                false,  // overrideSpousePvp
                true,   // hideHudSidebar
                true,   // hideNametagPoints
                CINEMA_LABEL);
    }

    /**
     * Decides whether a natural block trigger must be skipped.
     *
     * @param activity           the player's live activity, or {@code null} when idle
     * @param suppressRickroll   the result of {@code ActivityService.suppresses(..., ActivityFlags::suppressRickroll)}
     * @param world              the player's current world name
     * @param legacyIgnoreWorlds deprecated {@code trigger.ignore-worlds} entries
     */
    static boolean suppressed(ActivityService.Activity activity,
                              boolean suppressRickroll,
                              String world,
                              List<String> legacyIgnoreWorlds) {
        // The cinema is checked explicitly as well as through its flags: a show
        // must never be interrupted by a second block, even if a lease is ever
        // rewritten with quieter flags.
        if (activity == ActivityService.Activity.CINEMA) {
            return true;
        }
        if (suppressRickroll) {
            return true;
        }
        return inWorlds(world, legacyIgnoreWorlds);
    }

    /** Case-insensitive legacy world fallback; blank entries and nulls are ignored. */
    static boolean inWorlds(String world, List<String> worlds) {
        if (world == null || worlds == null) {
            return false;
        }
        for (String ignored : worlds) {
            if (ignored != null && !ignored.isBlank() && ignored.trim().equalsIgnoreCase(world)) {
                return true;
            }
        }
        return false;
    }
}
