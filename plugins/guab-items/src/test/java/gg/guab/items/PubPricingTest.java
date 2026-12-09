package gg.guab.items;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class PubPricingTest {

    @Test
    void happyHourAppliesToTheBasePriceExactlyOnce() {
        // /beer buy passes BeerStyle.price(); BeerService applies pubPrice once,
        // so 10 points becomes 5 during happy hour, not 2.
        int base = 10;
        int charged = PubManager.discountedPrice(base, true, 2);

        assertEquals(5, charged);
        assertEquals(base, PubManager.discountedPrice(base, false, 2));
    }

    @Test
    void discountNeverGoesBelowOnePointAndKeepsFreePintsFree() {
        assertEquals(1, PubManager.discountedPrice(1, true, 2));
        assertEquals(2, PubManager.discountedPrice(5, true, 2));
        assertEquals(3, PubManager.discountedPrice(7, true, 2));
        assertEquals(0, PubManager.discountedPrice(0, true, 2));
        assertEquals(0, PubManager.discountedPrice(-4, false, 2));
    }

    @Test
    void aSecondApplicationWouldChangeThePriceSoCallersMustPassTheBase() {
        // Documents the /beer buy bug: feeding pubPrice(pubPrice(base)) into the
        // till halves twice. Call sites must pass BeerStyle.price() instead.
        int base = 10;
        int once = PubManager.discountedPrice(base, true, 2);
        int twice = PubManager.discountedPrice(once, true, 2);

        assertEquals(5, once);
        assertEquals(2, twice);
        assertNotEquals(once, twice);
    }

    @Test
    void aCustomDivisorIsRespectedAndClampedToAtLeastTwo() {
        assertEquals(3, PubManager.discountedPrice(10, true, 3));
        assertEquals(2, PubManager.discountedPrice(10, true, 4));
        // Divisor 1 (or a broken 0) would mean no discount at all, so it clamps
        // to the configured minimum of 2.
        assertEquals(5, PubManager.discountedPrice(10, true, 1));
        assertEquals(5, PubManager.discountedPrice(10, true, 0));
    }
}
