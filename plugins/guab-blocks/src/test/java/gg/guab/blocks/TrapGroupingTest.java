package gg.guab.blocks;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrapGroupingTest {

    @Test
    void radiusOneIsJustTheSteppedBlock() {
        List<TrapGrouping.Pos> slab = TrapGrouping.expand("world", 10, 64, -5, 1);

        assertEquals(1, slab.size());
        assertEquals(new TrapGrouping.Pos("world", 10, 64, -5), slab.get(0));
        assertEquals(0, TrapGrouping.expansion(1));
    }

    @Test
    void radiusTwoTagsA3x3SlabOnTheSameYLayer() {
        List<TrapGrouping.Pos> slab = TrapGrouping.expand("World", 0, 70, 0, 2);

        assertEquals(9, slab.size());
        assertTrue(slab.stream().allMatch(pos -> pos.y() == 70));
        assertTrue(slab.contains(new TrapGrouping.Pos("World", -1, 70, -1)));
        assertTrue(slab.contains(new TrapGrouping.Pos("World", 1, 70, 1)));
    }

    @Test
    void radiusIsClampedToTheCommandRange() {
        assertEquals(0, TrapGrouping.expansion(0));
        assertEquals(7, TrapGrouping.expansion(99));
    }

    @Test
    void touchingFakeBlocksFormOneTrap() {
        List<TrapGrouping.Pos> tagged = List.of(
                new TrapGrouping.Pos("world", 0, 64, 0),
                new TrapGrouping.Pos("world", 1, 64, 0),
                new TrapGrouping.Pos("world", 0, 64, 1),
                new TrapGrouping.Pos("world", 1, 64, 1),
                new TrapGrouping.Pos("world", 8, 64, 8));

        List<TrapGrouping.Pos> group = TrapGrouping.connected(tagged,
                new TrapGrouping.Pos("world", 1, 64, 1), 16);

        assertEquals(4, group.size());
        assertTrue(group.contains(new TrapGrouping.Pos("world", 0, 64, 0)));
        assertFalse(group.contains(new TrapGrouping.Pos("world", 8, 64, 8)));
    }

    @Test
    void groupStopsAtTheConfiguredMaximum() {
        List<TrapGrouping.Pos> tagged = TrapGrouping.expand("world", 0, 64, 0, 3);
        List<TrapGrouping.Pos> group = TrapGrouping.connected(tagged,
                new TrapGrouping.Pos("world", 0, 64, 0), 5);

        assertEquals(5, group.size());
    }

    @Test
    void differentYLayerIsNotPartOfTheTrap() {
        List<TrapGrouping.Pos> tagged = List.of(
                new TrapGrouping.Pos("world", 0, 64, 0),
                new TrapGrouping.Pos("world", 0, 65, 0));

        List<TrapGrouping.Pos> group = TrapGrouping.connected(tagged,
                new TrapGrouping.Pos("world", 0, 64, 0), 16);

        assertEquals(1, group.size());
        assertFalse(TrapGrouping.adjacent(
                new TrapGrouping.Pos("world", 0, 64, 0),
                new TrapGrouping.Pos("world", 0, 65, 0)));
    }

    @Test
    void unknownStartReturnsNoTrap() {
        assertTrue(TrapGrouping.connected(List.of(new TrapGrouping.Pos("world", 0, 64, 0)),
                new TrapGrouping.Pos("world", 5, 64, 5), 16).isEmpty());
    }
}
