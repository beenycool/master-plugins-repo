package gg.guab.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HudRulesTest {

    private static ActivityService.ActivityFlags flags(boolean hideSidebar,
                                                       boolean hideNametag,
                                                       String areaLabel) {
        return new ActivityService.ActivityFlags(false, false, false, false,
                hideSidebar, hideNametag, areaLabel);
    }

    @Test
    void activityFlagsHideTheSidebarRegardlessOfPreference() {
        assertTrue(HudRules.showSidebar(true, false, ActivityService.ActivityFlags.NONE));
        assertTrue(HudRules.showSidebar(true, false, null));

        assertFalse(HudRules.showSidebar(true, false, flags(true, false, null)),
                "a live lease must beat the player's sidebar preference");
        assertFalse(HudRules.showSidebar(false, false, flags(false, false, null)));
        assertFalse(HudRules.showSidebar(true, true, flags(false, false, null)),
                "spectators keep the old HUD suppression");
    }

    @Test
    void activityFlagsHideTheNametagPointsLineRegardlessOfPreference() {
        assertTrue(HudRules.showNametag(true, false, ActivityService.ActivityFlags.NONE));

        assertFalse(HudRules.showNametag(true, false, flags(false, true, null)),
                "a live lease must beat the player's nametag preference");
        assertFalse(HudRules.showNametag(false, false, flags(false, false, null)));
        assertFalse(HudRules.showNametag(true, true, flags(false, false, null)));
    }

    @Test
    void areaLabelWinsOverProviderConfigAndFallback() {
        assertEquals("Cinema", HudRules.areaName("Cinema", "Pub", "Casino World", "Guab"));
        assertEquals("Pub", HudRules.areaName(null, "Pub", "Casino World", "Guab"));
        assertEquals("Casino World", HudRules.areaName(" ", "  ", "Casino World", "Guab"));
        assertEquals("world_arena", HudRules.areaName(null, null, null, "world_arena"));
        assertEquals("Guab", HudRules.areaName(null, null, null, null));
    }

    @Test
    void areaLabelsAreTrimmedAndBlankOnesIgnored() {
        assertEquals("Creeper Pit", HudRules.areaName("  Creeper Pit ", null, null, "Guab"));
        assertEquals("Guab", HudRules.areaName("   ", null, null, "  "));
    }
}
