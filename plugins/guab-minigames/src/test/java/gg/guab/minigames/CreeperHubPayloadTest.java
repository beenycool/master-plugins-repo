package gg.guab.minigames;

import net.kyori.adventure.nbt.api.BinaryTagHolder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The custom-click payload is a small, stable contract with GuabCore's hub. */
class CreeperHubPayloadTest {

    @Test
    void joinAndLeaveUseTheDocumentedShape() {
        assertEquals("{action:\"join\"}", CreeperHubPayload.join().string());
        assertEquals("{action:\"leave\"}", CreeperHubPayload.leave().string());
        assertEquals(CreeperHubPayload.JOIN, CreeperHubPayload.action(CreeperHubPayload.join()));
        assertEquals(CreeperHubPayload.LEAVE, CreeperHubPayload.action(CreeperHubPayload.leave()));
    }

    @Test
    void acceptsWhitespaceAndEitherQuoteStyle() {
        assertEquals(CreeperHubPayload.JOIN, CreeperHubPayload.action("{ action : \"join\" }"));
        assertEquals(CreeperHubPayload.LEAVE, CreeperHubPayload.action("{action:'leave'}"));
    }

    @Test
    void rejectsOtherActionsAndExtraFields() {
        assertNull(CreeperHubPayload.action((BinaryTagHolder) null));
        assertNull(CreeperHubPayload.action((String) null));
        assertNull(CreeperHubPayload.action(""));
        assertNull(CreeperHubPayload.action("{}"));
        assertNull(CreeperHubPayload.action("{action:\"open\"}"));
        assertNull(CreeperHubPayload.action("{action:\"join\",tile:\"creeper\"}"));
        assertNull(CreeperHubPayload.action("{action:\"JOIN\"}"));
    }
}
