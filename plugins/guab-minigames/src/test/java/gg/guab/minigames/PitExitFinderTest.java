package gg.guab.minigames;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PitExitFinderTest {

    private static final double BORDER = 96.0;
    private static final double RADIUS = BORDER / 2.0;

    @Test
    void nearestEdgeUsesTheDominantAxisAndIsDeterministicOnTies() {
        assertEquals(PitExitFinder.Edge.EAST,
                PitExitFinder.nearestEdge(40.0, 0.0, 0.0, 0.0, BORDER));
        assertEquals(PitExitFinder.Edge.WEST,
                PitExitFinder.nearestEdge(-40.0, 0.0, 0.0, 0.0, BORDER));
        assertEquals(PitExitFinder.Edge.SOUTH,
                PitExitFinder.nearestEdge(0.0, 40.0, 0.0, 0.0, BORDER));
        assertEquals(PitExitFinder.Edge.NORTH,
                PitExitFinder.nearestEdge(0.0, -40.0, 0.0, 0.0, BORDER));
        // Ties prefer the x axis, so the centre and a diagonal are stable.
        assertEquals(PitExitFinder.Edge.EAST,
                PitExitFinder.nearestEdge(10.0, 10.0, 0.0, 0.0, BORDER));
        assertEquals(PitExitFinder.Edge.EAST,
                PitExitFinder.nearestEdge(0.0, 0.0, 0.0, 0.0, BORDER));
        assertEquals(PitExitFinder.Edge.WEST,
                PitExitFinder.nearestEdge(-10.0, -10.0, 0.0, 0.0, BORDER));
    }

    @Test
    void nearestEdgeUsesTheCrossedEdgeWhenThePlayerIsOutside() {
        // One axis outside: that edge is the one that was crossed.
        assertEquals(PitExitFinder.Edge.EAST,
                PitExitFinder.nearestEdge(100.0, 10.0, 0.0, 0.0, BORDER));
        assertEquals(PitExitFinder.Edge.WEST,
                PitExitFinder.nearestEdge(-100.0, -10.0, 0.0, 0.0, BORDER));
        assertEquals(PitExitFinder.Edge.SOUTH,
                PitExitFinder.nearestEdge(10.0, 100.0, 0.0, 0.0, BORDER));
        assertEquals(PitExitFinder.Edge.NORTH,
                PitExitFinder.nearestEdge(-10.0, -100.0, 0.0, 0.0, BORDER));
        // Beyond two edges (a corner): the edge least crossed is nearest.
        assertEquals(PitExitFinder.Edge.SOUTH,
                PitExitFinder.nearestEdge(100.0, 49.0, 0.0, 0.0, BORDER));
        assertEquals(PitExitFinder.Edge.EAST,
                PitExitFinder.nearestEdge(49.0, 100.0, 0.0, 0.0, BORDER));
        assertEquals(PitExitFinder.Edge.NORTH,
                PitExitFinder.nearestEdge(-100.0, -49.0, 0.0, 0.0, BORDER));
        assertEquals(PitExitFinder.Edge.WEST,
                PitExitFinder.nearestEdge(-49.0, -100.0, 0.0, 0.0, BORDER));
        // Equal beyond-distance on both axes ties to x.
        assertEquals(PitExitFinder.Edge.EAST,
                PitExitFinder.nearestEdge(100.0, 100.0, 0.0, 0.0, BORDER));
        assertEquals(PitExitFinder.Edge.WEST,
                PitExitFinder.nearestEdge(-100.0, -100.0, 0.0, 0.0, BORDER));
    }

    @Test
    void candidatesScanOutwardFromTheNearestEdgeInDistanceOrder() {
        List<PitExitFinder.Point> points =
                PitExitFinder.candidates(40.0, 0.0, 0.0, 0.0, BORDER);
        assertEquals(new PitExitFinder.Point(50.5, 0.5), points.get(0));
        assertEquals(new PitExitFinder.Point(50.5, -1.5), points.get(1));
        assertEquals(new PitExitFinder.Point(50.5, 2.5), points.get(2));
        assertEquals(new PitExitFinder.Point(50.5, -3.5), points.get(3));
        assertEquals(new PitExitFinder.Point(50.5, 4.5), points.get(4));
        assertEquals(new PitExitFinder.Point(51.5, 0.5), points.get(5));
        // 5 outward distances x 5 spread offsets, all unique.
        assertEquals(25, points.size());
        // Everything is on the east side, outside the 48-block radius.
        for (PitExitFinder.Point point : points) {
            assertTrue(point.x() > RADIUS, point.toString());
        }
    }

    @Test
    void spreadClampsToTheEdgeSpanAtACorner() {
        // 49 is just outside the east edge, 47 is near the south corner; the
        // +4 spread would leave the edge span and must clamp to the corner.
        List<PitExitFinder.Point> points =
                PitExitFinder.candidates(49.0, 47.0, 0.0, 0.0, BORDER);
        assertTrue(points.contains(new PitExitFinder.Point(50.5, 48.5)));
        assertFalse(points.contains(new PitExitFinder.Point(50.5, 51.5)));
    }

    @Test
    void returnsTheFirstSafeSpotOnTheNearestEdge() {
        Map<PitExitFinder.Point, Integer> safe = new HashMap<>();
        // First candidate (50.5, 0.5) is deliberately missing: ocean or a void.
        safe.put(new PitExitFinder.Point(50.5, -1.5), 70);
        PitExitFinder.Spot spot = PitExitFinder.find(40.0, 0.0, 0.0, 0.0, BORDER,
                (x, z) -> safe.get(new PitExitFinder.Point(x, z)),
                new PitExitFinder.YBand(60, 80));
        assertEquals(new PitExitFinder.Spot(50.5, -1.5, 70), spot);
    }

    @Test
    void oceanVoidAndLavaRingFallBackToNull() {
        assertNull(PitExitFinder.find(40.0, 0.0, 0.0, 0.0, BORDER,
                (x, z) -> null, new PitExitFinder.YBand(0, 320)));
    }

    @Test
    void heightOutsideTheArenaBandIsRejectedThenTheNextCandidateWins() {
        Map<PitExitFinder.Point, Integer> safe = new HashMap<>();
        safe.put(new PitExitFinder.Point(50.5, 0.5), 40);
        safe.put(new PitExitFinder.Point(50.5, -1.5), 70);
        PitExitFinder.Spot spot = PitExitFinder.find(40.0, 0.0, 0.0, 0.0, BORDER,
                (x, z) -> safe.get(new PitExitFinder.Point(x, z)),
                new PitExitFinder.YBand(60, 80));
        assertEquals(new PitExitFinder.Spot(50.5, -1.5, 70), spot);
    }

    @Test
    void everyCandidateOutsideTheBandReturnsNull() {
        assertNull(PitExitFinder.find(40.0, 0.0, 0.0, 0.0, BORDER,
                (x, z) -> 40, new PitExitFinder.YBand(60, 80)));
    }

    @Test
    void aSafeSpotOnAnotherEdgeIsNotUsed() {
        Map<PitExitFinder.Point, Integer> safe = new HashMap<>();
        safe.put(new PitExitFinder.Point(-50.5, 0.5), 70);
        assertNull(PitExitFinder.find(40.0, 0.0, 0.0, 0.0, BORDER,
                (x, z) -> safe.get(new PitExitFinder.Point(x, z)),
                new PitExitFinder.YBand(60, 80)));
    }

    @Test
    void closerOutwardDistanceWinsOverAFurtherOne() {
        Map<PitExitFinder.Point, Integer> safe = new HashMap<>();
        safe.put(new PitExitFinder.Point(51.5, 0.5), 70);
        safe.put(new PitExitFinder.Point(53.5, 0.5), 70);
        PitExitFinder.Spot spot = PitExitFinder.find(40.0, 0.0, 0.0, 0.0, BORDER,
                (x, z) -> safe.get(new PitExitFinder.Point(x, z)),
                new PitExitFinder.YBand(60, 80));
        assertEquals(new PitExitFinder.Point(51.5, 0.5),
                new PitExitFinder.Point(spot.x(), spot.z()));
    }

    @Test
    void theSpreadOrderPrefersZeroThenNegativeThenPositiveOffsets() {
        Map<PitExitFinder.Point, Integer> safe = new HashMap<>();
        safe.put(new PitExitFinder.Point(50.5, -1.5), 70);
        safe.put(new PitExitFinder.Point(50.5, 2.5), 70);
        PitExitFinder.Spot spot = PitExitFinder.find(40.0, 0.0, 0.0, 0.0, BORDER,
                (x, z) -> safe.get(new PitExitFinder.Point(x, z)),
                new PitExitFinder.YBand(60, 80));
        assertEquals(new PitExitFinder.Spot(50.5, -1.5, 70), spot);
    }

    @Test
    void invalidInputsAreRejectedWithoutProbing() {
        assertTrue(PitExitFinder.candidates(0.0, 0.0, 0.0, 0.0, 0.0).isEmpty());
        assertTrue(PitExitFinder.candidates(Double.NaN, 0.0, 0.0, 0.0, BORDER).isEmpty());
        assertTrue(PitExitFinder.candidates(0.0, 0.0, 0.0, 0.0, Double.POSITIVE_INFINITY).isEmpty());
        assertNull(PitExitFinder.find(0.0, 0.0, 0.0, 0.0, BORDER, null,
                new PitExitFinder.YBand(0, 320)));
    }

    @Test
    void heightBandIsInclusive() {
        PitExitFinder.YBand band = new PitExitFinder.YBand(60, 80);
        assertTrue(band.contains(60));
        assertTrue(band.contains(80));
        assertFalse(band.contains(59));
        assertFalse(band.contains(81));
    }
}
