package gg.guab.minigames;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure geometry and selection for the smart arena exit.
 *
 * <p>When a player leaves the pit, the primary destination is a safe spot a few
 * blocks outside the square world border rather than the configured exit. The
 * scan starts at the edge nearest the player, tries 2, 3, then 4-6 blocks out,
 * and for each distance tries a small spread along the edge (0, ±2, ±4). The
 * first candidate that the supplied probe accepts and whose surface height is
 * inside the arena's band wins.</p>
 *
 * <p>This class is deliberately free of Bukkit types so the edge choice,
 * candidate order, height rejection and ocean/void fallback can be unit-tested
 * with a fake probe.</p>
 */
final class PitExitFinder {

    /** Outward distances from the border line, in the order they are tried. */
    static final int[] OUTWARD_DISTANCES = {2, 3, 4, 5, 6};

    /** Offsets along the edge, in the order they are tried. */
    static final int[] ALONG_OFFSETS = {0, -2, 2, -4, 4};

    enum Edge {
        NORTH,
        SOUTH,
        WEST,
        EAST
    }

    /** A candidate column, already snapped to a block centre. */
    record Point(double x, double z) {
    }

    /** A safe exit: a block centre at the supplied feet Y. */
    record Spot(double x, double z, int feetY) {
    }

    /** Inclusive surface-height window for a sane exit. */
    record YBand(int minY, int maxY) {

        boolean contains(int y) {
            return y >= minY && y <= maxY;
        }
    }

    /**
     * Probes one column. Returns the block's feet Y when the column is dry
     * solid ground with two passable blocks above, or {@code null} otherwise.
     */
    @FunctionalInterface
    interface SurfaceProbe {

        Integer feetYAt(double x, double z);
    }

    private PitExitFinder() {
    }

    /**
     * The nearest of the four border edges. Inside the square the axis with the
     * larger absolute offset owns the nearest edge. Outside the square the edge
     * the player has crossed wins; if they are beyond two edges (a corner), the
     * edge they are least beyond is nearest. A tie prefers the x axis, so the
     * result is deterministic for a player standing exactly at the centre or on
     * a diagonal.
     */
    static Edge nearestEdge(double x, double z, double cx, double cz, double borderSize) {
        double radius = borderSize / 2.0;
        double dx = x - cx;
        double dz = z - cz;
        boolean outsideX = Math.abs(dx) > radius;
        boolean outsideZ = Math.abs(dz) > radius;
        if (outsideX && !outsideZ) {
            return dx >= 0.0 ? Edge.EAST : Edge.WEST;
        }
        if (outsideZ && !outsideX) {
            return dz >= 0.0 ? Edge.SOUTH : Edge.NORTH;
        }
        if (outsideX) {
            double beyondX = Math.abs(dx) - radius;
            double beyondZ = Math.abs(dz) - radius;
            if (beyondX <= beyondZ) {
                return dx >= 0.0 ? Edge.EAST : Edge.WEST;
            }
            return dz >= 0.0 ? Edge.SOUTH : Edge.NORTH;
        }
        if (Math.abs(dx) >= Math.abs(dz)) {
            return dx >= 0.0 ? Edge.EAST : Edge.WEST;
        }
        return dz >= 0.0 ? Edge.SOUTH : Edge.NORTH;
    }

    /**
     * The ordered candidate list for the nearest edge. Coordinates are snapped
     * to block centres and deduplicated after clamping the spread to the edge
     * span, so a corner does not probe the same block twice.
     */
    static List<Point> candidates(double x, double z, double cx, double cz, double borderSize) {
        if (!finite(x, z, cx, cz, borderSize) || borderSize <= 0.0) {
            return List.of();
        }
        double radius = borderSize / 2.0;
        if (!(radius > 0.0)) {
            return List.of();
        }
        Edge edge = nearestEdge(x, z, cx, cz, borderSize);
        boolean horizontalEdge = edge == Edge.NORTH || edge == Edge.SOUTH;
        double along = horizontalEdge ? x : z;
        double alongMin = (horizontalEdge ? cx : cz) - radius;
        double alongMax = (horizontalEdge ? cx : cz) + radius;
        double base = clamp(along, alongMin, alongMax);
        double fixed = switch (edge) {
            case NORTH -> cz - radius;
            case SOUTH -> cz + radius;
            case WEST -> cx - radius;
            case EAST -> cx + radius;
        };
        Set<Point> points = new LinkedHashSet<>();
        for (int distance : OUTWARD_DISTANCES) {
            double outward = switch (edge) {
                case NORTH, WEST -> fixed - distance;
                case SOUTH, EAST -> fixed + distance;
            };
            for (int offset : ALONG_OFFSETS) {
                double tangent = clamp(base + offset, alongMin, alongMax);
                double pointX = horizontalEdge ? tangent : outward;
                double pointZ = horizontalEdge ? outward : tangent;
                points.add(new Point(blockCentre(pointX), blockCentre(pointZ)));
            }
        }
        return List.copyOf(points);
    }

    /**
     * Returns the first candidate whose probe is safe and whose feet Y is
     * inside {@code band}, or {@code null} when the ring is ocean, void, lava
     * or simply not at a sane height. A {@code null} band accepts any probed Y.
     */
    static Spot find(double x, double z, double cx, double cz, double borderSize,
                     SurfaceProbe probe, YBand band) {
        if (probe == null) {
            return null;
        }
        for (Point point : candidates(x, z, cx, cz, borderSize)) {
            Integer feetY = probe.feetYAt(point.x(), point.z());
            if (feetY == null) {
                continue;
            }
            if (band != null && !band.contains(feetY)) {
                continue;
            }
            return new Spot(point.x(), point.z(), feetY);
        }
        return null;
    }

    /** True when every value is finite; used by the geometry guards. */
    static boolean finite(double... values) {
        if (values == null) {
            return false;
        }
        for (double value : values) {
            if (!Double.isFinite(value)) {
                return false;
            }
        }
        return true;
    }

    private static double clamp(double value, double min, double max) {
        if (value < min) {
            return min;
        }
        if (value > max) {
            return max;
        }
        return value;
    }

    private static double blockCentre(double value) {
        return Math.floor(value) + 0.5;
    }
}
