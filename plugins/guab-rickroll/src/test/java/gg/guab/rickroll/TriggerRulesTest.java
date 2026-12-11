package gg.guab.rickroll;

import gg.guab.core.ActivityLease;
import gg.guab.core.ActivityService;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TriggerRulesTest {

    @Test
    void cinemaIsAlwaysSuppressedEvenWithoutTheFlag() {
        assertTrue(TriggerRules.suppressed(
                ActivityService.Activity.CINEMA, false, "world", List.of()));
    }

    @Test
    void suppressRickrollFlagBlocksOtherActivities() {
        assertTrue(TriggerRules.suppressed(
                ActivityService.Activity.DARTS, true, "world", List.of()));
    }

    @Test
    void idlePlayerWithNoFlagAndNoLegacyWorldIsAllowed() {
        assertFalse(TriggerRules.suppressed(null, false, "world", List.of()));
        assertFalse(TriggerRules.suppressed(
                ActivityService.Activity.CASINO_TABLE, false, "world", List.of()));
        assertFalse(TriggerRules.suppressed(
                ActivityService.Activity.WEDDING, false, null, null));
    }

    @Test
    void legacyWorldFallbackIsCaseInsensitiveAndTrimmed() {
        List<String> legacy = List.of("guab_cinema", " GUAB_LEGACY ", " ");
        assertTrue(TriggerRules.suppressed(null, false, "guab_cinema", legacy));
        assertTrue(TriggerRules.suppressed(null, false, "GUAB_LEGACY", legacy));
        assertFalse(TriggerRules.suppressed(null, false, "world", legacy));
    }

    @Test
    void emptyOrNullLegacyListNeverMatches() {
        assertFalse(TriggerRules.inWorlds("world", List.of()));
        assertFalse(TriggerRules.inWorlds("world", null));
        assertFalse(TriggerRules.inWorlds(null, List.of("world")));
    }

    /** Minimal Plugin stand-in; ActivityService only compares the owner reference. */
    private static Plugin dummyPlugin() {
        return (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
                new Class<?>[] { Plugin.class },
                (proxy, method, args) -> null);
    }

    @Test
    void anyLiveLeaseBlocksTheCinema() {
        ActivityService service = new ActivityService();
        Plugin owner = dummyPlugin();
        UUID player = UUID.randomUUID();

        assertFalse(TriggerRules.heldByAnotherActivity(null, player));
        assertFalse(TriggerRules.heldByAnotherActivity(service, player));

        for (ActivityService.Activity activity : List.of(
                ActivityService.Activity.BATTLE_PIT,
                ActivityService.Activity.CASINO_TABLE,
                ActivityService.Activity.WEDDING)) {
            try (ActivityLease ignored = service.lease(owner, player, activity,
                    ActivityService.ActivityFlags.NONE)) {
                assertTrue(TriggerRules.heldByAnotherActivity(service, player), activity.name());
            }
        }

        // Even a quiet CINEMA lease is never replaced by a second show.
        try (ActivityLease ignored = service.lease(owner, player,
                ActivityService.Activity.CINEMA, TriggerRules.cinemaFlags())) {
            assertTrue(TriggerRules.heldByAnotherActivity(service, player));
        }
        assertFalse(TriggerRules.heldByAnotherActivity(service, player));
    }
}
