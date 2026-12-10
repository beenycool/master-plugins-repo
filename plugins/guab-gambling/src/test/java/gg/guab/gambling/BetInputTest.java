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
        assertEquals(10.0f, BetInput.sliderMax(10, -1, 10));
    }

    @Test
    void theSliderHandlesAMinimumAboveTheFloatCeiling() {
        long floor = BetInput.SLIDER_CEILING + 100L;
        assertEquals((float) floor, BetInput.sliderMax(floor, -1, Long.MAX_VALUE), 1.0f);
    }

    @Test
    void theInitialValueAlwaysLandsInsideTheRange() {
        assertEquals(10.0f, BetInput.initial(1, 10, -1, 500));
        assertEquals(500.0f, BetInput.initial(900, 10, -1, 500));
        assertEquals(80.0f, BetInput.initial(80, 10, 100, 500));
        assertEquals((float) BetInput.SLIDER_CEILING,
                BetInput.initial(Long.MAX_VALUE, 10, -1, Long.MAX_VALUE));
    }

    @Test
    void aNonBlankExactBetOverridesTheSlider() {
        BetInput.Choice choice = BetInput.choose("250", 100.0f, 10, -1, 500);
        assertTrue(choice.exact());
        assertTrue(choice.valid());
        assertEquals(250, choice.bet());
    }

    @Test
    void aBlankExactBetFallsBackToTheClampedSlider() {
        BetInput.Choice choice = BetInput.choose("   ", 999.0f, 10, 100, 500);
        assertFalse(choice.exact());
        assertTrue(choice.valid());
        assertEquals(100, choice.bet());
    }

    @Test
    void exactBetsCanExceedTheFloatSliderCeiling() {
        long large = BetInput.SLIDER_CEILING + 50_000;
        BetInput.Choice choice = BetInput.choose(Long.toString(large), 10.0f, 10, -1, Long.MAX_VALUE);
        assertTrue(choice.valid());
        assertTrue(choice.exact());
        assertEquals(large, choice.bet());
    }

    @Test
    void exactBetsAcceptThousandsSeparators() {
        BetInput.Choice choice = BetInput.choose("1,250", 10.0f, 10, -1, 5000);
        assertTrue(choice.valid());
        assertEquals(1250, choice.bet());
    }

    @Test
    void exactBetsCanUseTheWholeLongLedger() {
        BetInput.Choice choice = BetInput.choose(
                "9,223,372,036,854,775,807", 10.0f, 10, -1, Long.MAX_VALUE);
        assertTrue(choice.valid());
        assertEquals(Long.MAX_VALUE, choice.bet());
    }

    @Test
    void invalidExactBetsReturnOneLineErrors() {
        assertError("abc", "Enter a whole number of points, e.g. 10.");
        assertError("0", "Bet at least 10 points.");
        assertError("999", "Bet at most 500 points.", 10, 500, 5000);
        assertError("600", "You only have 500 points.", 10, -1, 500);
        assertError("9,99", "Enter a whole number of points, e.g. 10.");
    }

    @Test
    void aPlayerBelowTheMinimumIsRejectedBeforeReadingTheSlider() {
        BetInput.Choice choice = BetInput.choose("", 50.0f, 10, -1, 9);
        assertFalse(choice.valid());
        assertEquals("You need at least 10 points (balance 9).", choice.error());
    }

    @Test
    void limitsBelowTheMinimumCannotOpenTheTable() {
        assertFalse(BetInput.limitsUsable(10, 5));
        assertFalse(BetInput.canBet(10, 5, 1000));
        assertTrue(BetInput.limitsUsable(10, 10));
        assertTrue(BetInput.limitsUsable(10, -1));
        assertEquals("The table limits are unusable. Tell an admin.",
                BetInput.choose("", 10.0f, 10, 5, 1000).error());
    }

    @Test
    void lastBetsAboveTheBalanceAreClampedNotCarriedOver() {
        assertEquals(500, BetInput.clamp(9000, 10, -1, 500));
        assertEquals(10, BetInput.clamp(9000, 10, 500, 0));
    }

    private static void assertError(String exact, String expected) {
        assertError(exact, expected, 10, -1, 500);
    }

    private static void assertError(String exact, String expected, long min, long max, long balance) {
        BetInput.Choice choice = BetInput.choose(exact, 10.0f, min, max, balance);
        assertFalse(choice.valid());
        assertEquals(expected, choice.error());
        assertFalse(choice.error().contains("\n"), "the dialog error must stay one line");
    }
}
