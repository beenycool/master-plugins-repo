package gg.guab.minigames;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreeperArenaScanTest {

    @Test
    void borderSpiralWalksTheOuterRingClockwiseThenMovesInward() {
        List<CreeperArena.ScanPoint> expected = List.of(
                // Outer ring: a 24-block square, 8 blocks inside the border.
                new CreeperArena.ScanPoint(-11.5, -11.5),
                new CreeperArena.ScanPoint(-3.5, -11.5),
                new CreeperArena.ScanPoint(4.5, -11.5),
                new CreeperArena.ScanPoint(12.5, -11.5),
                new CreeperArena.ScanPoint(12.5, -3.5),
                new CreeperArena.ScanPoint(12.5, 4.5),
                new CreeperArena.ScanPoint(12.5, 12.5),
                new CreeperArena.ScanPoint(4.5, 12.5),
                new CreeperArena.ScanPoint(-3.5, 12.5),
                new CreeperArena.ScanPoint(-11.5, 12.5),
                new CreeperArena.ScanPoint(-11.5, 4.5),
                new CreeperArena.ScanPoint(-11.5, -3.5),
                // Inner ring: 8 blocks further in.
                new CreeperArena.ScanPoint(-3.5, -3.5),
                new CreeperArena.ScanPoint(4.5, -3.5),
                new CreeperArena.ScanPoint(4.5, 4.5),
                new CreeperArena.ScanPoint(-3.5, 4.5),
                // A spiral always ends at the centre.
                new CreeperArena.ScanPoint(0.5, 0.5));
        assertEquals(expected, CreeperArena.borderSpiral(40.0, 8.0, 0.5, 0.5));
    }

    @Test
    void borderSpiralStartsOneStepInsideTheBorderAndIsDeterministic() {
        List<CreeperArena.ScanPoint> path = CreeperArena.borderSpiral(180.0, 8.0, 0.5, 0.5);
        assertFalse(path.isEmpty());
        CreeperArena.ScanPoint first = path.get(0);
        // A 180 border spans -89.5..90.5; the first ring is 8 blocks in.
        assertEquals(-81.5, first.x(), 1e-9);
        assertEquals(-81.5, first.z(), 1e-9);
        assertEquals(8.0, first.x() - (-89.5), 1e-9);
        assertEquals(new CreeperArena.ScanPoint(0.5, 0.5), path.get(path.size() - 1));
        assertEquals(path, CreeperArena.borderSpiral(180.0, 8.0, 0.5, 0.5));
        for (CreeperArena.ScanPoint point : path) {
            assertTrue(Math.abs(point.x() - 0.5) <= 90.0, "x outside the border: " + point);
            assertTrue(Math.abs(point.z() - 0.5) <= 90.0, "z outside the border: " + point);
        }
    }

    @Test
    void borderSpiralFollowsARelocatedArenaCentre() {
        List<CreeperArena.ScanPoint> path = CreeperArena.borderSpiral(40.0, 8.0, 100.5, -50.5);
        assertEquals(new CreeperArena.ScanPoint(88.5, -62.5), path.get(0));
        assertEquals(new CreeperArena.ScanPoint(100.5, -50.5), path.get(path.size() - 1));
        for (CreeperArena.ScanPoint point : path) {
            assertTrue(Math.abs(point.x() - 100.5) <= 20.0, "x outside the border: " + point);
            assertTrue(Math.abs(point.z() - (-50.5)) <= 20.0, "z outside the border: " + point);
        }
    }

    @Test
    void borderSpiralRejectsMalformedInputAndStillEndsAtTheCentre() {
        assertTrue(CreeperArena.borderSpiral(0.0, 8.0, 0.5, 0.5).isEmpty());
        assertTrue(CreeperArena.borderSpiral(-180.0, 8.0, 0.5, 0.5).isEmpty());
        assertTrue(CreeperArena.borderSpiral(Double.NaN, 8.0, 0.5, 0.5).isEmpty());
        assertTrue(CreeperArena.borderSpiral(180.0, 0.0, 0.5, 0.5).isEmpty());
        assertTrue(CreeperArena.borderSpiral(180.0, -8.0, 0.5, 0.5).isEmpty());
        assertTrue(CreeperArena.borderSpiral(180.0, 8.0, Double.NaN, 0.5).isEmpty());
        assertEquals(List.of(new CreeperArena.ScanPoint(0.5, 0.5)),
                CreeperArena.borderSpiral(16.0, 8.0, 0.5, 0.5));
    }

    @Test
    void borderSpiralCapsPointsForMalformedBorderSizes() {
        assertTrue(CreeperArena.borderSpiral(1.0e9, 0.001, 0.5, 0.5).size() <= 65_536);
    }

    @Test
    void centreSpiralStartsAtTheDesertPointAndMovesOutward() {
        List<CreeperArena.ScanPoint> path = CreeperArena.centreSpiral(16.0, 8.0);
        assertEquals(new CreeperArena.ScanPoint(0.0, 0.0), path.get(0));
        assertEquals(new CreeperArena.ScanPoint(-8.0, -8.0), path.get(1));
        assertEquals(new CreeperArena.ScanPoint(8.0, 8.0), path.get(5));
        assertEquals(new CreeperArena.ScanPoint(-8.0, 0.0), path.get(8));
        assertEquals(new CreeperArena.ScanPoint(-16.0, -16.0), path.get(9));
        assertEquals(25, path.size());
        for (CreeperArena.ScanPoint point : path) {
            assertTrue(Math.abs(point.x()) <= 16.0, "x outside the radius: " + point);
            assertTrue(Math.abs(point.z()) <= 16.0, "z outside the radius: " + point);
        }
    }

    @Test
    void centreSpiralRejectsMalformedInput() {
        assertTrue(CreeperArena.centreSpiral(-1.0, 8.0).isEmpty());
        assertTrue(CreeperArena.centreSpiral(Double.NaN, 8.0).isEmpty());
        assertTrue(CreeperArena.centreSpiral(16.0, 0.0).isEmpty());
        assertTrue(CreeperArena.centreSpiral(16.0, -8.0).isEmpty());
        assertEquals(List.of(new CreeperArena.ScanPoint(0.0, 0.0)),
                CreeperArena.centreSpiral(0.0, 8.0));
    }

    @Test
    void safeSurfaceNeedsSolidNonLiquidGround() {
        assertTrue(CreeperArena.isSafeSurface(Material.SAND, true, false, true, true, false, false));
        assertTrue(CreeperArena.isSafeSurface(Material.GRASS_BLOCK, true, false,
                true, true, false, false));
        assertFalse(CreeperArena.isSafeSurface(Material.WATER, true, false,
                true, true, false, false));
        assertFalse(CreeperArena.isSafeSurface(Material.WATER, false, true,
                true, true, false, false));
        assertFalse(CreeperArena.isSafeSurface(Material.LAVA, true, false,
                true, true, false, false));
        assertFalse(CreeperArena.isSafeSurface(Material.AIR, true, false,
                true, true, false, false));
        assertFalse(CreeperArena.isSafeSurface(Material.SAND, false, false,
                true, true, false, false));
        assertFalse(CreeperArena.isSafeSurface(null, true, false,
                true, true, false, false));
    }

    @Test
    void safeSurfaceRejectsHazardousGround() {
        for (Material hazard : List.of(
                Material.MAGMA_BLOCK,
                Material.CACTUS,
                Material.POWDER_SNOW,
                Material.FIRE,
                Material.SWEET_BERRY_BUSH,
                Material.CAMPFIRE,
                Material.SOUL_CAMPFIRE)) {
            assertFalse(CreeperArena.isSafeSurface(hazard, true, false,
                    true, true, false, false), hazard.name());
        }
    }

    @Test
    void safeSurfaceNeedsPassableNonLiquidFeetAndHead() {
        assertFalse(CreeperArena.isSafeSurface(Material.SAND, true, false,
                false, true, false, false), "blocked feet");
        assertFalse(CreeperArena.isSafeSurface(Material.SAND, true, false,
                true, false, false, false), "blocked head");
        assertFalse(CreeperArena.isSafeSurface(Material.SAND, true, false,
                true, true, true, false), "liquid feet");
        assertFalse(CreeperArena.isSafeSurface(Material.SAND, true, false,
                true, true, false, true), "liquid head");
    }
}
