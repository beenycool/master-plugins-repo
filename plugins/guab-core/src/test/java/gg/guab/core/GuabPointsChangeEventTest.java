package gg.guab.core;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class GuabPointsChangeEventTest {

    @Test
    void threeArgumentConstructorHasNoReason() {
        UUID player = UUID.randomUUID();
        GuabPointsChangeEvent event = new GuabPointsChangeEvent(player, 10, 60);

        assertNull(event.reason());
        assertEquals(50L, event.delta());
    }

    @Test
    void reasonIsExposedAndTrimmed() {
        GuabPointsChangeEvent event = new GuabPointsChangeEvent(
                UUID.randomUUID(), 0, 50, "  Battle Pit (kill)  ");

        assertEquals("Battle Pit (kill)", event.reason());
        assertEquals(50L, event.delta());
    }

    @Test
    void blankReasonBecomesNull() {
        GuabPointsChangeEvent event = new GuabPointsChangeEvent(
                UUID.randomUUID(), 5, 1, "   ");

        assertNull(event.reason());
        assertEquals(-4L, event.delta());
    }
}
