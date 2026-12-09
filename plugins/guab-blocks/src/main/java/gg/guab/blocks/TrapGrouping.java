package gg.guab.blocks;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure helpers for grouping adjacent fake blocks into one trap.
 *
 * <p>A trap is a connected run of tagged {@link PrankType#FAKE} blocks on the
 * same Y layer. Diagonal neighbours count, so a hand-tagged 2x2 floor opens as
 * one. Radius is the user-facing value from {@code /guabblocks add fake [radius]}:
 * 1 means "just this block", 2 a 3x3 slab, 3 a 5x5 slab.</p>
 */
public final class TrapGrouping {

    public record Pos(String world, int x, int y, int z) {

        public String key() {
            return BlockStore.normalizeWorld(world) + ";" + x + ";" + y + ";" + z;
        }
    }

    private TrapGrouping() {
    }

    /** Clamps the command radius and converts it to blocks of expansion. */
    public static int expansion(int radius) {
        return Math.clamp(radius, 1, 8) - 1;
    }

    /** Square slab of positions centred on the block; radius 1 is the block alone. */
    public static List<Pos> expand(String world, int x, int y, int z, int radius) {
        int reach = expansion(radius);
        List<Pos> out = new ArrayList<>((2 * reach + 1) * (2 * reach + 1));
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                out.add(new Pos(world, x + dx, y, z + dz));
            }
        }
        return out;
    }

    /**
     * Breadth-first walk over the tagged positions, staying on the start's Y
     * layer and stopping at {@code maxBlocks}. The start is always first when it
     * is present in {@code tagged}.
     */
    public static List<Pos> connected(Collection<Pos> tagged, Pos start, int maxBlocks) {
        if (tagged == null || start == null || maxBlocks <= 0) {
            return List.of();
        }
        Set<String> taggedKeys = new LinkedHashSet<>();
        for (Pos pos : tagged) {
            taggedKeys.add(pos.key());
        }
        if (!taggedKeys.contains(start.key())) {
            return List.of();
        }

        Set<String> seen = new LinkedHashSet<>();
        List<Pos> out = new ArrayList<>();
        Deque<Pos> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(start.key());

        while (!queue.isEmpty() && out.size() < maxBlocks) {
            Pos current = queue.removeFirst();
            out.add(current);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) {
                        continue;
                    }
                    Pos next = new Pos(current.world(), current.x() + dx, current.y(), current.z() + dz);
                    if (taggedKeys.contains(next.key()) && seen.add(next.key())) {
                        queue.addLast(next);
                    }
                }
            }
        }
        return out;
    }

    /** Convenience overload using an already-built key set. */
    public static boolean adjacent(Pos first, Pos second) {
        return first != null && second != null
                && BlockStore.normalizeWorld(first.world()).equals(BlockStore.normalizeWorld(second.world()))
                && first.y() == second.y()
                && Math.abs(first.x() - second.x()) <= 1
                && Math.abs(first.z() - second.z()) <= 1
                && !(first.x() == second.x() && first.z() == second.z());
    }
}
