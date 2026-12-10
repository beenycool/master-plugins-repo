package gg.guab.minigames;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure tests for the height-variation path: config parsing/clamping, the
 * inclusive 15-block boundary, and the bounded full-arena sample grid.
 */
class CreeperArenaHeightTest {

    @Test
    void heightLimitIsInclusiveAtFifteen() {
        assertTrue(CreeperArena.withinHeightLimit(0, 15));
        assertTrue(CreeperArena.withinHeightLimit(14, 15));
        assertTrue(CreeperArena.withinHeightLimit(15, 15), "exactly 15 must pass");
        assertFalse(CreeperArena.withinHeightLimit(16, 15), "16 must fail");
        assertFalse(CreeperArena.withinHeightLimit(-1, 15));
        assertTrue(CreeperArena.withinHeightLimit(64, 64));
        assertFalse(CreeperArena.withinHeightLimit(65, 64));
    }

    @Test
    void heightLimitParsesAndClampsConfigValues() {
        assertEquals(15, CreeperArena.heightVariationLimit(null, 15));
        assertEquals(15, CreeperArena.heightVariationLimit(15, 15));
        assertEquals(16, CreeperArena.heightVariationLimit(16, 15));

        // Zero and negative values become the strictest sane limit.
        assertEquals(1, CreeperArena.heightVariationLimit(0, 15));
        assertEquals(1, CreeperArena.heightVariationLimit(-4, 15));

        // Overflow and very large values cannot silently disable the preference.
        assertEquals(64, CreeperArena.heightVariationLimit(65, 15));
        assertEquals(64, CreeperArena.heightVariationLimit(1_000_000, 15));
        assertEquals(64, CreeperArena.heightVariationLimit(Integer.MAX_VALUE, 15));
        assertEquals(64, CreeperArena.heightVariationLimit(Long.MAX_VALUE, 15));
        assertEquals(64, CreeperArena.heightVariationLimit("1e9", 15));

        // Non-numeric and non-finite values fall back to the default.
        assertEquals(15, CreeperArena.heightVariationLimit(Double.NaN, 15));
        assertEquals(15, CreeperArena.heightVariationLimit(Double.POSITIVE_INFINITY, 15));
        assertEquals(15, CreeperArena.heightVariationLimit("nope", 15));
        assertEquals(15, CreeperArena.heightVariationLimit(List.of(), 15));

        // Fractions truncate like Bukkit's old getInt did, then clamp.
        assertEquals(15, CreeperArena.heightVariationLimit(15.9, 15));
        assertEquals(1, CreeperArena.heightVariationLimit(0.5, 15));

        // Quoted YAML numbers are accepted rather than silently defaulted.
        assertEquals(15, CreeperArena.heightVariationLimit("15", 15));
        assertEquals(15, CreeperArena.heightVariationLimit(" 15 ", 15));

        // The fallback itself is clamped too.
        assertEquals(1, CreeperArena.heightVariationLimit(null, 0));
        assertEquals(64, CreeperArena.heightVariationLimit(null, 100));
    }

    @Test
    void clampHeightVariationStaysInsideTheSaneRange() {
        assertEquals(1, CreeperArena.clampHeightVariation(Integer.MIN_VALUE));
        assertEquals(1, CreeperArena.clampHeightVariation(-1));
        assertEquals(1, CreeperArena.clampHeightVariation(0));
        assertEquals(15, CreeperArena.clampHeightVariation(15));
        assertEquals(64, CreeperArena.clampHeightVariation(64));
        assertEquals(64, CreeperArena.clampHeightVariation(65));
        assertEquals(64, CreeperArena.clampHeightVariation(Integer.MAX_VALUE));
    }

    @Test
    void fullArenaGridCoversTheWholeBorderWithABoundedPointCount() {
        assertGrid(16.0, 81, 7.0);
        assertGrid(180.0, 81, 89.0);
        assertGrid(256.0, 81, 127.0);
        assertGrid(257.0, 121, 127.5);
        assertGrid(1024.0, 121, 511.0);
    }

    @Test
    void fullArenaGridIsDeterministicAndIncludesTheCentre() {
        List<CreeperArena.ScanPoint> first = CreeperArena.fullArenaGrid(180.0);
        List<CreeperArena.ScanPoint> second = CreeperArena.fullArenaGrid(180.0);
        assertEquals(first, second);
        assertTrue(first.contains(new CreeperArena.ScanPoint(0.0, 0.0)));
        assertEquals(first.size(), new HashSet<>(first).size(), "sample points must be unique");
    }

    @Test
    void fullArenaGridRejectsMalformedBorders() {
        assertTrue(CreeperArena.fullArenaGrid(0.0).isEmpty());
        assertTrue(CreeperArena.fullArenaGrid(-16.0).isEmpty());
        assertTrue(CreeperArena.fullArenaGrid(Double.NaN).isEmpty());
        assertTrue(CreeperArena.fullArenaGrid(Double.POSITIVE_INFINITY).isEmpty());
    }

    @Test
    void safeSampleThresholdsPreserveTheOldCentreRule() {
        assertEquals(21, CreeperArena.requiredSafeSamples(25, 84));
        assertEquals(69, CreeperArena.requiredSafeSamples(81, 84));
        assertEquals(41, CreeperArena.requiredSafeSamples(81, 50));
        assertEquals(61, CreeperArena.requiredSafeSamples(121, 50));
        assertEquals(81, CreeperArena.requiredSafeSamples(81, 100));
        assertEquals(81, CreeperArena.requiredSafeSamples(81, 150));
        assertEquals(1, CreeperArena.requiredSafeSamples(0, 50));
        assertEquals(1, CreeperArena.requiredSafeSamples(81, -10));
        assertEquals(Integer.MAX_VALUE,
                CreeperArena.requiredSafeSamples(Integer.MAX_VALUE, 100));
    }

    @Test
    void markerCentreParsingRejectsBrokenValues() {
        assertEquals(new CreeperArena.ScanPoint(1912.5, -399.5),
                CreeperArena.parseCentre("1912.5/-399.5"));
        assertEquals(new CreeperArena.ScanPoint(-1.5, 2.5),
                CreeperArena.parseCentre(" -1.5 / 2.5 "));
        assertNull(CreeperArena.parseCentre(null));
        assertNull(CreeperArena.parseCentre(""));
        assertNull(CreeperArena.parseCentre("nope"));
        assertNull(CreeperArena.parseCentre("1/"));
        assertNull(CreeperArena.parseCentre("/2"));
        assertNull(CreeperArena.parseCentre("1/2/3"));
        assertNull(CreeperArena.parseCentre("NaN/2"));
        assertNull(CreeperArena.parseCentre("1/Infinity"));
    }

    private static void assertGrid(double borderSize, int expectedSize, double expectedMax) {
        List<CreeperArena.ScanPoint> grid = CreeperArena.fullArenaGrid(borderSize);
        assertEquals(expectedSize, grid.size());
        double max = 0.0;
        for (CreeperArena.ScanPoint point : grid) {
            assertTrue(Math.abs(point.x()) <= borderSize / 2.0 + 1e-9,
                    "x outside the border: " + point);
            assertTrue(Math.abs(point.z()) <= borderSize / 2.0 + 1e-9,
                    "z outside the border: " + point);
            max = Math.max(max, Math.max(Math.abs(point.x()), Math.abs(point.z())));
        }
        assertEquals(expectedMax, max, 1e-9, "grid should reach the inset border edge");
    }
}
