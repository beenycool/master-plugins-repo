package gg.guab.items;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CloudStepTest {

    private final UUID player = UUID.randomUUID();

    @Test
    void chargesAreBankedAndSpentOneAtATime() {
        CloudStep step = new CloudStep();
        step.grant(player, 3);
        assertEquals(3, step.charges(player));

        assertTrue(step.consume(player));
        assertTrue(step.consume(player));
        assertTrue(step.consume(player));
        assertFalse(step.consume(player));
        assertEquals(0, step.charges(player));
    }

    @Test
    void bankingIsCappedSoFeathersDoNotBecomeFlight() {
        CloudStep step = new CloudStep();
        step.grant(player, CloudStep.MAX_CHARGES);
        step.grant(player, 5);
        assertEquals(CloudStep.MAX_CHARGES, step.charges(player));
    }

    @Test
    void oneHeldPressSpendsAtMostOneCharge() {
        CloudStep step = new CloudStep();
        step.grant(player, 3);

        // Standing on the ground with jump held: no mid-air jump.
        assertFalse(step.jumpPressed(player, true, true));
        // Still airborne with the key held: still no fresh press.
        assertFalse(step.jumpPressed(player, true, false));
        // Released, then pressed again in the air: that is a cloud step.
        assertFalse(step.jumpPressed(player, false, false));
        assertTrue(step.jumpPressed(player, true, false));
        // Holding it does not spend a second charge.
        assertFalse(step.jumpPressed(player, true, false));
    }

    @Test
    void clearForgetsChargesAndKeyState() {
        CloudStep step = new CloudStep();
        step.grant(player, 2);
        step.jumpPressed(player, true, false);
        step.clear(player);
        assertEquals(0, step.charges(player));
        // After a clear the stored "held" edge is gone, so a press is fresh.
        assertTrue(step.jumpPressed(player, true, false));
    }
}
