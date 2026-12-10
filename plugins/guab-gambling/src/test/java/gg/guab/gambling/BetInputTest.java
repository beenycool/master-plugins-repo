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
    void stakesClampToTheTableAndTheBalance() {
        assertEquals(10, BetInput.clamp(1, 10, -1, 500));
        assertEquals(500, BetInput.clamp(999, 10, -1, 500));
        assertEquals(100, BetInput.clamp(140, 10, 100, 500));
        assertEquals(100, BetInput.clamp(500, 10, 100, 500));
        assertEquals(250, BetInput.clamp(250, 10, -1, 1000));
    }

    @Test
    void anExactBetIsTakenVerbatim() {
        BetInput.Choice choice = BetInput.choose("250", 10, -1, 500);
        assertTrue(choice.valid());
        assertEquals(250, choice.bet());
    }

    @Test
    void exactBetsCanUseTheWholeLongLedger() {
        BetInput.Choice choice = BetInput.choose(
                "9,223,372,036,854,775,807", 10, -1, Long.MAX_VALUE);
        assertTrue(choice.valid());
        assertEquals(Long.MAX_VALUE, choice.bet());
    }

    @Test
    void exactBetsAcceptThousandsSeparators() {
        BetInput.Choice choice = BetInput.choose("1,250", 10, -1, 5000);
        assertTrue(choice.valid());
        assertEquals(1250, choice.bet());
    }

    @Test
    void aBlankCustomBetIsRejectedRatherThanSilentlyStakingTheMinimum() {
        BetInput.Choice choice = BetInput.choose("   ", 10, 100, 500);
        assertFalse(choice.valid());
        assertEquals("Enter a whole number of points, e.g. 10.", choice.error());
    }

    @Test
    void invalidExactBetsReturnOneLineErrors() {
        assertError("abc", "Enter a whole number of points, e.g. 10.");
        assertError("", "Enter a whole number of points, e.g. 10.");
        assertError("0", "Bet at least 10 points.");
        assertError("999", "Bet at most 500 points.", 10, 500, 5000);
        assertError("600", "You only have 500 points.", 10, -1, 500);
        assertError("9,99", "Enter a whole number of points, e.g. 10.");
    }

    @Test
    void aPlayerBelowTheMinimumIsRejectedBeforeReadingTheField() {
        BetInput.Choice choice = BetInput.choose("", 10, -1, 9);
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
                BetInput.choose("", 10, 5, 1000).error());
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
        BetInput.Choice choice = BetInput.choose(exact, min, max, balance);
        assertFalse(choice.valid());
        assertEquals(expected, choice.error());
        assertFalse(choice.error().contains("\n"), "the dialog error must stay one line");
    }
}
