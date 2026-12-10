package gg.guab.core;

import net.kyori.adventure.nbt.api.BinaryTagHolder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HubPayloadTest {

    @Test
    void encodedPayloadRoundTrips() {
        HubPayload.Data decoded = HubPayload.decode(
                HubPayload.encode("points", "open")).orElseThrow();

        assertEquals("points", decoded.tile());
        assertEquals("open", decoded.action());
    }

    @Test
    void theActionIsOptional() {
        HubPayload.Data decoded = HubPayload.decode(
                HubPayload.encode("settings", null)).orElseThrow();

        assertEquals("settings", decoded.tile());
        assertNull(decoded.action());
    }

    @Test
    void theDecodedPayloadAppearsAsSnbt() {
        BinaryTagHolder holder = HubPayload.encode("casino", "open");

        assertTrue(holder.string().contains("tile:\"casino\""));
        assertTrue(holder.string().contains("action:\"open\""));
    }

    @Test
    void malformedPayloadsAreRejected() {
        assertTrue(HubPayload.decode((String) null).isEmpty());
        assertTrue(HubPayload.decode((BinaryTagHolder) null).isEmpty());
        assertTrue(HubPayload.decode("").isEmpty());
        assertTrue(HubPayload.decode("points").isEmpty());
        assertTrue(HubPayload.decode("{tile:points}").isEmpty());
        assertTrue(HubPayload.decode("{tile:\"points\"}").isPresent());
        assertTrue(HubPayload.decode("{\"tile\":\"points\"}").isPresent());
        assertTrue(HubPayload.decode("{tile:\"points\",action:\"open\"}").isPresent());
        assertTrue(HubPayload.decode("{tile:\"points\",action:\"bad action\"}").isEmpty());
        assertTrue(HubPayload.decode("{tile:\"Bad ID!\"}").isEmpty());
        assertTrue(HubPayload.decode("{tile:\"points\"").isEmpty());
        assertTrue(HubPayload.decode("{tile:\"points\",tile:\"stats\"}").isEmpty());
        assertTrue(HubPayload.decode("{tile:\"points\",}").isPresent());
    }

    @Test
    void unknownFieldsAreIgnored() {
        HubPayload.Data decoded = HubPayload.decode(
                "{tile:\"points\", colour:\"gold\", action:\"open\"}").orElseThrow();

        assertEquals("points", decoded.tile());
        assertEquals("open", decoded.action());
    }

    @Test
    void minecraftMayReorderCompoundKeys() {
        HubPayload.Data decoded = HubPayload.decode(
                "{action:\"open\",tile:\"points\"}").orElseThrow();

        assertEquals("points", decoded.tile());
        assertEquals("open", decoded.action());
    }

    @Test
    void idsAreNormalisedAndValidatedOnEncode() {
        assertEquals("points", HubPayload.decode(
                HubPayload.encode(" Points ", "OPEN")).orElseThrow().tile());
        assertEquals("open", HubPayload.decode(
                HubPayload.encode("points", "OPEN")).orElseThrow().action());

        assertThrows(IllegalArgumentException.class,
                () -> HubPayload.encode("bad id", null));
        assertThrows(IllegalArgumentException.class,
                () -> HubPayload.encode("points", "bad action"));
        assertFalse(HubPayload.decode("{}").isPresent());
    }
}
