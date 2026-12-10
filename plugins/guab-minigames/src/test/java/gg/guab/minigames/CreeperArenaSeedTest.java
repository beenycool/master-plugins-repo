package gg.guab.minigames;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreeperArenaSeedTest {

    private static CreeperArena.SeedCandidate seed(long seed, int variation) {
        return new CreeperArena.SeedCandidate(seed, 100.5 + seed, -50.5 - seed,
                variation, 60, 60 + variation, true);
    }

    @Test
    void fallbackRanksEveryRejectedSeedFlattestFirst() {
        CreeperArena.SeedCandidate uneven = seed(1L, 20);
        CreeperArena.SeedCandidate flattest = seed(2L, 5);
        CreeperArena.SeedCandidate middle = seed(3L, 18);
        CreeperArena.SeedCandidate atLimit = seed(4L, 15);

        List<CreeperArena.SeedCandidate> ranked = CreeperArena.rankFallbacks(
                List.of(uneven, flattest, atLimit, middle));

        assertEquals(List.of(flattest, atLimit, middle, uneven), ranked);
        assertEquals(5, ranked.getFirst().variation());
        assertEquals(2L, ranked.getFirst().seed());
    }

    @Test
    void fallbackHandlesEmptyAndNullLists() {
        assertTrue(CreeperArena.rankFallbacks(null).isEmpty());
        assertTrue(CreeperArena.rankFallbacks(List.of()).isEmpty());
        assertEquals(List.of(seed(7L, 30)), CreeperArena.rankFallbacks(
                Arrays.asList(null, seed(7L, 30), null)));
    }

    @Test
    void fallbackIsStableForEqualVariations() {
        CreeperArena.SeedCandidate first = seed(10L, 17);
        CreeperArena.SeedCandidate second = seed(11L, 17);
        assertEquals(List.of(first, second),
                CreeperArena.rankFallbacks(List.of(first, second)));
    }
}
