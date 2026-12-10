package gg.guab.gambling;

import net.kyori.adventure.nbt.api.BinaryTagHolder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The custom-click payload is a small, stable contract with GuabCore's hub. */
class CasinoHubPayloadTest {

    @Test
    void openPayloadUsesTheDocumentedShape() {
        assertEquals("{action:\"open\"}", CasinoHubPayload.open().string());
        assertTrue(CasinoHubPayload.isOpen(CasinoHubPayload.open()));
    }

    @Test
    void acceptsWhitespaceAndEitherQuoteStyle() {
        assertTrue(CasinoHubPayload.isOpen("{ action : \"open\" }"));
        assertTrue(CasinoHubPayload.isOpen("{action:'open'}"));
    }

    @Test
    void rejectsOtherActionsAndExtraFields() {
        assertFalse(CasinoHubPayload.isOpen((BinaryTagHolder) null));
        assertFalse(CasinoHubPayload.isOpen((String) null));
        assertFalse(CasinoHubPayload.isOpen(""));
        assertFalse(CasinoHubPayload.isOpen("{}"));
        assertFalse(CasinoHubPayload.isOpen("{action:\"status\"}"));
        assertFalse(CasinoHubPayload.isOpen("{tile:\"casino\",action:\"open\"}"));
    }
}
