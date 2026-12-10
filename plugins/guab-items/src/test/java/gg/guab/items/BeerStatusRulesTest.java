package gg.guab.items;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BeerStatusRulesTest {

    @Test
    void theMeterIsVisibleEverywhereWhileUnitsRemain() {
        assertTrue(BeerStatusRules.visible(true, 3.4, false, false, false));
        assertTrue(BeerStatusRules.visible(true, 0.05, false, false, false));
        assertFalse(BeerStatusRules.visible(true, 0.0, false, false, false));
        assertFalse(BeerStatusRules.visible(true, 0.04, false, false, false));
    }

    @Test
    void activitiesThatOwnTheBarKeepTheMeterOut() {
        assertFalse(BeerStatusRules.visible(true, 3.4, true, true, true));
    }

    @Test
    void disablingTheStatusBarKeepsTheOldTierAndPubRules() {
        assertFalse(BeerStatusRules.visible(false, 3.4, false, false, false));
        assertTrue(BeerStatusRules.visible(false, 3.4, true, false, false));
        assertTrue(BeerStatusRules.visible(false, 3.4, false, true, false));
        assertFalse(BeerStatusRules.visible(false, 3.4, true, true, true));
    }

    @Test
    void theFirstPintBuzzesBeforeItReachesTipsy() {
        assertEquals("Buzz", BeerStatusRules.label(2.4, "Sober"));
        assertEquals("Buzz", BeerStatusRules.label(0.5, "Sober"));
        assertEquals("Sober", BeerStatusRules.label(0.49, "Sober"));
        assertEquals("Sober", BeerStatusRules.label(0.0, "Sober"));
        assertEquals("Tipsy", BeerStatusRules.label(3.0, "Tipsy"));
        assertTrue(BeerStatusRules.buzzing(2.4));
        assertFalse(BeerStatusRules.buzzing(0.49));
        assertFalse(BeerStatusRules.buzzing(3.0));
    }
}
