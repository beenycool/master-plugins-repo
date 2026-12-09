package gg.guab.gambling;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class BlackjackControlsTest {

    @Test
    void defaultKeysMapToTheThreeActions() {
        assertEquals(BlackjackControls.Action.HIT,
                BlackjackControls.actionFor(1, 1, 2, 3, 9));
        assertEquals(BlackjackControls.Action.STAND,
                BlackjackControls.actionFor(2, 1, 2, 3, 9));
        assertEquals(BlackjackControls.Action.DOUBLE,
                BlackjackControls.actionFor(3, 1, 2, 3, 9));
        assertEquals(BlackjackControls.Action.AGAIN,
                BlackjackControls.actionFor(9, 1, 2, 3, 9));
    }

    @Test
    void unboundKeysAreIgnored() {
        assertNull(BlackjackControls.actionFor(4, 1, 2, 3, 9));
        assertNull(BlackjackControls.actionFor(0, 0, 2, 3, 9));
        assertNull(BlackjackControls.actionFor(10, 1, 2, 3, 9));
    }

    @Test
    void keysAreConfigurable() {
        assertEquals(BlackjackControls.Action.HIT,
                BlackjackControls.actionFor(5, 5, 6, 7, 8));
        assertEquals(BlackjackControls.Action.DOUBLE,
                BlackjackControls.actionFor(7, 5, 6, 7, 8));
        assertEquals(BlackjackControls.Action.AGAIN,
                BlackjackControls.actionFor(8, 5, 6, 7, 8));
    }

    @Test
    void theFirstMatchingBindingWins() {
        assertEquals(BlackjackControls.Action.HIT,
                BlackjackControls.actionFor(4, 4, 4, 4, 4));
    }

    @Test
    void hotbarNumbersConvertToZeroBasedSlots() {
        assertEquals(0, BlackjackControls.toSlot(1));
        assertEquals(8, BlackjackControls.toSlot(9));
        assertEquals(-1, BlackjackControls.toSlot(0));
        assertEquals(-1, BlackjackControls.toSlot(10));
    }

    @Test
    void labelsShowTheBoundKey() {
        assertEquals("HIT 1", BlackjackControls.label(BlackjackControls.Action.HIT, 1));
        assertEquals("DEAL", BlackjackControls.label(BlackjackControls.Action.AGAIN, 0));
    }
}
