package gg.guab.blocks;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JinxRegistryTest {

    @Test
    void everyJinxHasAPhysicalTwist() {
        for (JinxType type : JinxType.values()) {
            assertFalse(type.twists().isEmpty(), type + " must change at least one attribute");
            assertTrue(type.pitch() > 0.0f);
        }
    }

    @Test
    void shrinkAndGiantMoveScaleInOppositeDirections() {
        AttributeTwist shrink = JinxType.SHRINK.twists().get(0);
        AttributeTwist giant = JinxType.GIANT.twists().get(0);

        assertEquals("scale", shrink.attribute());
        assertEquals(-0.55, shrink.amount(), 0.0001);
        assertEquals(AttributeTwist.Operation.ADD_NUMBER, shrink.operation());

        assertEquals("scale", giant.attribute());
        assertEquals(0.55, giant.amount(), 0.0001);
    }

    @Test
    void frictionAndStepTwistsTargetTheirOwnAttributes() {
        assertEquals("friction_modifier", JinxType.FROST.twists().get(0).attribute());
        assertEquals("step_height", JinxType.TRIP.twists().get(0).attribute());
        assertTrue(JinxType.TRIP.slowness());
        assertFalse(JinxType.GIANT.slowness());
    }

    @Test
    void parseAcceptsIdsAndLegacyPotionNamesAreMapped() {
        assertSame(JinxType.SHRINK, JinxType.parse("SHRINK"));
        assertSame(JinxType.FROST, JinxType.parse("frost"));
        assertNull(JinxType.parse("nausea"));

        assertSame(JinxType.TRIP, JinxType.fromLegacyEffect("nausea"));
        assertSame(JinxType.TRIP, JinxType.fromLegacyEffect("slowness"));
        assertSame(JinxType.SHRINK, JinxType.fromLegacyEffect("weakness"));
        assertSame(JinxType.GIANT, JinxType.fromLegacyEffect("levitation"));
        assertNull(JinxType.fromLegacyEffect("does_not_exist"));
    }

    @Test
    void resolvePrefersCurrentIdsAndFallsBackToLegacyNames() {
        assertSame(JinxType.SHRINK, JinxType.resolve("shrink"));
        assertSame(JinxType.FROST, JinxType.resolve("blue_ice"));
        assertNull(JinxType.resolve("does_not_exist"));
        assertNull(JinxType.resolve(null));
    }

    @Test
    void configJinxTypeListIgnoresUnknownValuesAndDuplicates() {
        List<JinxType> types = BlocksConfig.parseJinxTypes(
                List.of("shrink", "nope", "frost", "shrink", "trip"));

        assertEquals(List.of(JinxType.SHRINK, JinxType.FROST, JinxType.TRIP), types);
        assertTrue(BlocksConfig.parseJinxTypes(List.of()).isEmpty());
        assertTrue(BlocksConfig.parseJinxTypes(null).isEmpty());
    }

    @Test
    void potionAliasStillParsesToJinx() {
        assertSame(PrankType.JINX, PrankType.parse("potion"));
        assertSame(PrankType.JINX, PrankType.parse("jinx"));
        assertEquals("jinx", PrankType.JINX.id());
        assertEquals("potion", PrankType.JINX.storageId());
        assertNull(PrankType.parse("bogus"));
    }
}
