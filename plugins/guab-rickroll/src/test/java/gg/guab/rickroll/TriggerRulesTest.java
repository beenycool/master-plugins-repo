package gg.guab.rickroll;

import gg.guab.core.ActivityService;
import org.junit.jupiter.api.Test;

import java.util.List;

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
}
