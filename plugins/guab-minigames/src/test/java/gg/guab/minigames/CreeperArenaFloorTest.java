package gg.guab.minigames;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CreeperArenaFloorTest {

    @Test
    void floorSitsBelowTheAnchorByTheConfiguredDepth() {
        assertEquals(41, CreeperArena.floorY(73, 32, -64));
        assertEquals(72, CreeperArena.floorY(73, 1, -64));
        assertEquals(41, CreeperArena.floorY(73, 32, 0));
    }

    @Test
    void floorIsClampedToTheWorldMinimumPlusOne() {
        assertEquals(-63, CreeperArena.floorY(-50, 32, -64));
        assertEquals(-63, CreeperArena.floorY(-64, 32, -64));
        assertEquals(1, CreeperArena.floorY(0, 32, 0));
    }

    @Test
    void extremeAndNonPositiveDepthsCannotOverflowOrPutTheFloorAtTheSurface() {
        assertEquals(-63, CreeperArena.floorY(73, Integer.MAX_VALUE, -64));
        assertEquals(72, CreeperArena.floorY(73, 0, -64));
        assertEquals(72, CreeperArena.floorY(73, -12, -64));
        assertEquals(101, CreeperArena.floorY(0, 32, 100));
    }

    @Test
    void depthParserFallsBackForMissingNonFiniteZeroAndNonNumericInput() {
        assertEquals(32, CreeperArena.floorDepthLimit(null, 32));
        assertEquals(32, CreeperArena.floorDepthLimit(Double.NaN, 32));
        assertEquals(32, CreeperArena.floorDepthLimit(Double.POSITIVE_INFINITY, 32));
        assertEquals(32, CreeperArena.floorDepthLimit(Double.NEGATIVE_INFINITY, 32));
        assertEquals(32, CreeperArena.floorDepthLimit(0, 32));
        assertEquals(32, CreeperArena.floorDepthLimit(-5, 32));
        assertEquals(32, CreeperArena.floorDepthLimit("abc", 32));
        assertEquals(32, CreeperArena.floorDepthLimit("", 32));
    }

    @Test
    void depthParserAcceptsNumbersAndNumericStrings() {
        assertEquals(12, CreeperArena.floorDepthLimit(12, 32));
        assertEquals(12, CreeperArena.floorDepthLimit(12.9, 32));
        assertEquals(12, CreeperArena.floorDepthLimit("12", 32));
        assertEquals(12, CreeperArena.floorDepthLimit(" 12.9 ", 32));
        assertEquals(Integer.MAX_VALUE, CreeperArena.floorDepthLimit(1e30, 32));
        assertEquals(1, CreeperArena.floorDepthLimit(0.5, 32));
    }
}
