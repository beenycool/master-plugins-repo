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
    void theDartsStatusReadsTheLiveLeg() {
        assertEquals("In a leg", ItemsHubText.dartsStatus(true));
        assertEquals("Free", ItemsHubText.dartsStatus(false));
        assertTrue(ItemsHubText.dartsTooltip(true).contains("In a leg"));
        assertTrue(ItemsHubText.dartsTooltip(false).contains("Free"));
    }

    @Test
    void theTileCopyMatchesTheHubWording() {
        assertEquals("Pub", ItemsHubText.PUB_LABEL);
        assertEquals("Beer, rounds, milk and the drunk meter.", ItemsHubText.PUB_TOOLTIP);
        assertEquals("Darts", ItemsHubText.DARTS_LABEL);
        assertEquals("101, 1v1 and the oche.", ItemsHubText.DARTS_TOOLTIP);
        assertFalse(ItemsHubText.PUB_TOOLTIP.isBlank());
        assertFalse(ItemsHubText.DARTS_TOOLTIP.isBlank());
        assertTrue(ItemsHubText.PUB_TOOLTIP.endsWith("."));
    }
}
