package gg.guab.items;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BeerUseTest {

    @Test
    void onlyTaggedPintsTakeOverTheClick() {
        assertEquals(BeerUse.Path.NOT_BEER, BeerUse.pathFor(false, false));
        assertEquals(BeerUse.Path.NOT_BEER, BeerUse.pathFor(false, true));
    }

    @Test
    void consumablePintsUseVanillaAndBareBottlesDrinkManually() {
        assertEquals(BeerUse.Path.VANILLA, BeerUse.pathFor(true, true));
        assertEquals(BeerUse.Path.MANUAL, BeerUse.pathFor(true, false));
    }

    @Test
    void oldPintsNeedUpgradingForAnyMissingOrLegacyComponent() {
        assertTrue(BeerUse.needsUpgrade(false, false, false, false));
        assertTrue(BeerUse.needsUpgrade(true, false, false, true));
        assertTrue(BeerUse.needsUpgrade(true, true, true, true));
        assertFalse(BeerUse.needsUpgrade(true, true, false, true));
    }

    @Test
    void cooldownTicksRoundUpAndCap() {
        assertEquals(0, BeerUse.cooldownTicks(0L));
        assertEquals(0, BeerUse.cooldownTicks(-1L));
        assertEquals(1, BeerUse.cooldownTicks(1L));
        assertEquals(1, BeerUse.cooldownTicks(50L));
        assertEquals(2, BeerUse.cooldownTicks(51L));
        assertEquals(40, BeerUse.cooldownTicks(2_000L));
        assertEquals(Integer.MAX_VALUE, BeerUse.cooldownTicks(Long.MAX_VALUE));
    }
}
