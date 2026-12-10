package gg.guab.gambling;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CasinoHubStatusTest {

    @Test
    void theStateReadsOpenOrClosed() {
        assertEquals("Open", CasinoHubStatus.state(true));
        assertEquals("Closed", CasinoHubStatus.state(false));
    }

    @Test
    void theStatusCountsHandsAndTheDealer() {
        assertEquals("Open · no hands · dealer ready",
                CasinoHubStatus.status(true, 0, true));
        assertEquals("Open · 1 hand · dealer ready",
                CasinoHubStatus.status(true, 1, true));
        assertEquals("Closed · 3 hands · dealer away",
                CasinoHubStatus.status(false, 3, false));
    }

    @Test
    void aNegativeHandCountIsTreatedAsEmpty() {
        assertEquals("Open · no hands · dealer ready",
                CasinoHubStatus.status(true, -1, true));
    }

    @Test
    void theDialogStatusReadsAsALiveSentence() {
        assertEquals("Casino open · 2 hands · dealer ready.",
                CasinoHubStatus.dialogStatus(true, 2, true));
        assertEquals("Casino closed · no hands · dealer away.",
                CasinoHubStatus.dialogStatus(false, 0, false));
    }
}
