package gg.guab.items;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemsHubTextTest {

    @Test
    void thePubStatusShowsPintsAndUnitsWhileDrinking() {
        assertEquals("3 pints · 2.3u", ItemsHubText.pubStatus(3, 2.34));
        assertEquals("12 pints · 0.1u", ItemsHubText.pubStatus(12, 0.06));
    }

    @Test
    void onePintIsSingularInThePubStatus() {
        assertEquals("1 pint · 2.4u", ItemsHubText.pubStatus(1, 2.4));
        assertEquals("1 pint · 0.1u", ItemsHubText.pubStatus(1, 0.06));
    }

    @Test
    void thePubStatusReadsSoberBelowTheMeterThreshold() {
        assertEquals("Sober", ItemsHubText.pubStatus(0, 0.0));
        assertEquals("Sober", ItemsHubText.pubStatus(7, 0.04));
    }

    @Test
    void negativePintsAndUnitsDoNotLeakIntoTheStatus() {
        assertEquals("Sober", ItemsHubText.pubStatus(-2, -1.0));
        assertEquals("0 pints · 0.2u", ItemsHubText.pubStatus(-2, 0.2));
    }

    @Test
    void thePubTooltipCarriesTheTravelActionAndLiveState() {
        assertEquals("Teleport to the bar · 3 pints · 2.4u",
                ItemsHubText.pubTooltip(false, 3, 2.4));
        assertEquals("Teleport to the bar · 1 pint · Sober",
                ItemsHubText.pubTooltip(1, 0.0));
        assertEquals("Open the shop · 0 pints · Sober",
                ItemsHubText.pubTooltip(true, 0, 0.0));
    }

    @Test
    void teleportOnlyHappensWhenOutsideThePubAndTheDestinationExists() {
        assertTrue(ItemsHubText.needsTeleport(false, true));
        assertFalse(ItemsHubText.needsTeleport(true, true));
        assertFalse(ItemsHubText.needsTeleport(false, false));
        assertFalse(ItemsHubText.needsTeleport(true, false));
    }

    @Test
    void theTileCopyMatchesTheTravelMenuWording() {
        assertEquals("Pub", ItemsHubText.PUB_LABEL);
        assertEquals("Finish your current game first.", ItemsHubText.BUSY);
        assertFalse(ItemsHubText.BUSY.isBlank());
    }
}
