package gg.guab.marriage;

import net.kyori.adventure.nbt.api.BinaryTagHolder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The custom-click payload is a small, stable contract with GuabCore's hub. */
class MarriageHubPayloadTest {

    @Test
    void statusPayloadUsesTheDocumentedShape() {
        assertEquals("{action:\"status\"}", MarriageHubPayload.status().string());
        assertTrue(MarriageHubPayload.isStatus(MarriageHubPayload.status()));
    }

    @Test
    void acceptsWhitespaceAndEitherQuoteStyle() {
        assertTrue(MarriageHubPayload.isStatus("{ action : \"status\" }"));
        assertTrue(MarriageHubPayload.isStatus("{action:'status'}"));
    }

    @Test
    void rejectsOtherActionsAndExtraFields() {
        assertFalse(MarriageHubPayload.isStatus((BinaryTagHolder) null));
        assertFalse(MarriageHubPayload.isStatus((String) null));
        assertFalse(MarriageHubPayload.isStatus(""));
        assertFalse(MarriageHubPayload.isStatus("{}"));
        assertFalse(MarriageHubPayload.isStatus("{action:\"open\"}"));
        assertFalse(MarriageHubPayload.isStatus("{tile:\"marriage\",action:\"status\"}"));
    }
}
