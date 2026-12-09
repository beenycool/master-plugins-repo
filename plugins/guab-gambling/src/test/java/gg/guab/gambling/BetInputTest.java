package gg.guab.gambling;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BetInputTest {

    @Test
    void theCeilingIsTheSmallerOfTheConfigCapAndTheBalance() {
        assertEquals(500, BetInput.ceiling(1000, 500));
        assertEquals(250, BetInput.ceiling(-1, 250));
        assertEquals(1000, BetInput.ceiling(1000, 5000));
        assertEquals(0, BetInput.ceiling(-1, 0));
    }

    @Test
    void aPlayerMustCoverTheMinimum() {
        assertFalse(BetInput.canBet(10, -1, 9));
        assertTrue(BetInput.canBet(10, -1, 10));
        assertFalse(BetInput.canBet(10, 100, 5));
        assertTrue(BetInput.canBet(10, 100, 50));
    }

    @Test
    void sliderValuesClampToTheTableAndTheBalance() {
        assertEquals(10, BetInput.fromFloat(1.0f, 10, -1, 500));
        assertEquals(500, BetInput.fromFloat(999.0f, 10, -1, 500));
        assertEquals(100, BetInput.fromFloat(140.0f, 10, 100, 500));
        assertEquals(10, BetInput.fromFloat(null, 10, -1, 500));
        assertEquals(250, BetInput.fromFloat(250.4f, 10, -1, 1000));
    }

    @Test
    void theSliderIsCappedAtTheFloatExactCeiling() {
        assertEquals((float) BetInput.SLIDER_CEILING, BetInput.sliderMax(10, -1, Long.MAX_VALUE));
        assertEquals(100.0f, BetInput.sliderMax(10, 100, 5000));
        assertEquals(11.0f, BetInput.sliderMax(10, -1, 10));
    }

    @Test
    void theInitialValueAlwaysLandsInsideTheRange() {
        assertEquals(10.0f, BetInput.initial(1, 10, -1, 500));
        assertEquals(500.0f, BetInput.initial(900, 10, -1, 500));
        assertEquals(80.0f, BetInput.initial(80, 10, 100, 500));
        assertEquals((float) BetInput.SLIDER_CEILING,
                BetInput.initial(Long.MAX_VALUE, 10, -1, Long.MAX_VALUE));
    }
}
