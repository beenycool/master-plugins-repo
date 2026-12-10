package gg.guab.items;

import net.kyori.adventure.nbt.api.BinaryTagHolder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The custom-click payload is a small, stable contract with GuabCore's hub. */
class ItemsHubPayloadTest {

    @Test
    void openPayloadUsesTheDocumentedShape() {
        assertEquals("{action:\"open\"}", ItemsHubPayload.open().string());
        assertTrue(ItemsHubPayload.isOpen(ItemsHubPayload.open()));
    }

    @Test
    void acceptsWhitespaceAndEitherQuoteStyle() {
        assertTrue(ItemsHubPayload.isOpen("{ action : \"open\" }"));
        assertTrue(ItemsHubPayload.isOpen("{action:'open'}"));
    }

    @Test
    void rejectsOtherActionsAndExtraFields() {
        assertFalse(ItemsHubPayload.isOpen((BinaryTagHolder) null));
        assertFalse(ItemsHubPayload.isOpen((String) null));
        assertFalse(ItemsHubPayload.isOpen(""));
        assertFalse(ItemsHubPayload.isOpen("{}"));
        assertFalse(ItemsHubPayload.isOpen("{action:\"status\"}"));
        assertFalse(ItemsHubPayload.isOpen("{tile:\"pub\",action:\"open\"}"));
    }
}
