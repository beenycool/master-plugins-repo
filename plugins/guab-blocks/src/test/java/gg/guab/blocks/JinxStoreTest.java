package gg.guab.blocks;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JinxStoreTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Test
    void trackingTheSameModifierTwiceKeepsOneEntry() {
        JinxStore store = new JinxStore();

        assertTrue(store.track(PLAYER, "scale", "guabblocks:jinx_scale"));
        assertFalse(store.track(PLAYER, "scale", "guabblocks:jinx_scale"));
        assertEquals(1, store.trackedModifiers());
    }

    @Test
    void takeRemovesTheRestoreListSoItCannotLeak() {
        JinxStore store = new JinxStore();
        store.track(PLAYER, "scale", "guabblocks:jinx_scale");
        store.track(PLAYER, "step_height", "guabblocks:jinx_step_height");

        List<JinxStore.Tracked> taken = store.take(PLAYER);

        assertEquals(2, taken.size());
        assertEquals("scale", taken.get(0).attribute());
        assertTrue(store.peek(PLAYER).isEmpty());
        assertTrue(store.isEmpty());
    }

    @Test
    void peekDoesNotRemoveAndTracksPlayersSeparately() {
        JinxStore store = new JinxStore();
        UUID other = UUID.fromString("00000000-0000-0000-0000-000000000002");
        store.track(PLAYER, "friction_modifier", "guabblocks:jinx_friction");
        store.track(other, "scale", "guabblocks:jinx_scale");

        assertEquals(1, store.peek(PLAYER).size());
        assertEquals(2, store.trackedPlayers());
        assertEquals(2, store.trackedModifiers());

        store.clear();
        assertTrue(store.isEmpty());
        assertEquals(0, store.trackedModifiers());
    }

    @Test
    void modifierKeysAreStablePerAttribute() {
        assertEquals("guabblocks:jinx_scale", JinxManager.modifierKey("scale").asString());
        assertEquals("guabblocks:jinx_friction", JinxManager.modifierKey("friction_modifier").asString());
        assertEquals("guabblocks:jinx_step_height", JinxManager.modifierKey("step_height").asString());
    }
}
