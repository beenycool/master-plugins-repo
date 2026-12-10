package gg.guab.minigames;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CreeperHubStatusTest {

    @Test
    void theLabelAndTooltipSwitchToLeavingWhileThePlayerIsInThePit() {
        assertEquals("Creeper PvP", CreeperHubStatus.labelText(false));
        assertEquals("Leave Creeper PvP", CreeperHubStatus.labelText(true));
        assertEquals("Click to join the pit", CreeperHubStatus.tooltipText(false));
        assertEquals("Click to leave the pit", CreeperHubStatus.tooltipText(true));
    }

    @Test
    void theStateCountsFightersBeforeOpenOrClosed() {
        assertEquals("Open", CreeperHubStatus.state(true, 0));
        assertEquals("Closed", CreeperHubStatus.state(false, 0));
        assertEquals("1 fighting", CreeperHubStatus.state(true, 1));
        assertEquals("3 fighting", CreeperHubStatus.state(false, 3));
        assertEquals("Open", CreeperHubStatus.state(true, -2));
    }

    @Test
    void theStatusAddsTheArenaPlaceCompactly() {
        assertEquals("3 fighting · Desert · x 32 / z 480",
                CreeperHubStatus.status(true, 3, "minecraft:desert", 32.4, 480.4));
        assertEquals("Open · Desert · x 32 / z 480",
                CreeperHubStatus.status(true, 0, "minecraft:desert", 32.4, 480.4));
        assertEquals("Closed", CreeperHubStatus.status(false, 0, null, 0.5, 0.5));
        assertEquals("Desert · x -12 / z 7",
                CreeperHubStatus.place("minecraft:desert", -11.6, 7.2));
    }

    @Test
    void anUnknownBiomeOrInvalidCentreIsOmitted() {
        assertEquals("Open", CreeperHubStatus.status(true, 0, "unknown", 32.5, 480.5));
        assertEquals("Open", CreeperHubStatus.status(true, 0, "", 32.5, 480.5));
        assertEquals("Open", CreeperHubStatus.status(true, 0,
                "minecraft:desert", Double.NaN, 480.5));
        assertNull(CreeperHubStatus.place("minecraft:desert", Double.POSITIVE_INFINITY, 0.0));
    }

    @Test
    void biomeKeysBecomeReadableLabels() {
        assertEquals("Desert", CreeperHubStatus.biomeLabel("minecraft:desert"));
        assertEquals("Snowy plains", CreeperHubStatus.biomeLabel("minecraft:snowy_plains"));
        assertEquals("The void", CreeperHubStatus.biomeLabel("the_void"));
        assertNull(CreeperHubStatus.biomeLabel(null));
        assertNull(CreeperHubStatus.biomeLabel("  "));
    }
}
