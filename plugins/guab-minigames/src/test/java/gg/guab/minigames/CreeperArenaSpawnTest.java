package gg.guab.minigames;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreeperArenaSpawnTest {

    @Test
    void spawnZoneIsTheInnerSixtyPercentOfTheBorder() {
        assertTrue(CreeperArena.insideSpawnZone(0.5, 0.5, 180.0, 0.5, 0.5));
        assertTrue(CreeperArena.insideSpawnZone(54.5, 0.5, 180.0, 0.5, 0.5));
        assertTrue(CreeperArena.insideSpawnZone(0.5, -53.5, 180.0, 0.5, 0.5));
        assertFalse(CreeperArena.insideSpawnZone(54.51, 0.5, 180.0, 0.5, 0.5));
        assertFalse(CreeperArena.insideSpawnZone(0.5, -54.51, 180.0, 0.5, 0.5));
    }

    @Test
    void spawnZoneFollowsARelocatedArenaCentre() {
        assertTrue(CreeperArena.insideSpawnZone(100.5, -50.5, 180.0, 100.5, -50.5));
        assertTrue(CreeperArena.insideSpawnZone(154.5, -50.5, 180.0, 100.5, -50.5));
        assertTrue(CreeperArena.insideSpawnZone(100.5, -104.5, 180.0, 100.5, -50.5));
        assertFalse(CreeperArena.insideSpawnZone(154.51, -50.5, 180.0, 100.5, -50.5));
        assertFalse(CreeperArena.insideSpawnZone(100.5, -104.51, 180.0, 100.5, -50.5));
    }

    @Test
    void spawnZoneRejectsMalformedInput() {
        assertFalse(CreeperArena.insideSpawnZone(Double.NaN, 0.5, 180.0, 0.5, 0.5));
        assertFalse(CreeperArena.insideSpawnZone(0.5, Double.POSITIVE_INFINITY, 180.0, 0.5, 0.5));
        assertFalse(CreeperArena.insideSpawnZone(0.5, 0.5, 0.0, 0.5, 0.5));
        assertFalse(CreeperArena.insideSpawnZone(0.5, 0.5, -10.0, 0.5, 0.5));
        assertFalse(CreeperArena.insideSpawnZone(0.5, 0.5, 180.0, Double.NaN, 0.5));
    }

    @Test
    void fightersBlockSpawnsInsideTheMinimumDistance() {
        List<CreeperArena.Fighter> fighters = List.of(new CreeperArena.Fighter(0.0, 0.0));
        assertTrue(CreeperArena.clearOfFighters(18.0, 0.0, fighters, 18.0));
        assertFalse(CreeperArena.clearOfFighters(17.99, 0.0, fighters, 18.0));
        assertFalse(CreeperArena.clearOfFighters(0.0, -17.99, fighters, 18.0));
        assertTrue(CreeperArena.clearOfFighters(12.73, 12.73, fighters, 18.0));
    }

    @Test
    void theNearestFighterWinsEvenWhenOthersAreFarAway() {
        List<CreeperArena.Fighter> fighters = List.of(
                new CreeperArena.Fighter(100.0, 100.0),
                new CreeperArena.Fighter(10.0, 0.5));
        assertFalse(CreeperArena.clearOfFighters(0.5, 0.5, fighters, 18.0));
        assertTrue(CreeperArena.clearOfFighters(-30.5, 0.5, fighters, 18.0));
    }

    @Test
    void malformedDistanceNeverAcceptsASpawn() {
        List<CreeperArena.Fighter> fighters = List.of(new CreeperArena.Fighter(0.0, 0.0));
        assertFalse(CreeperArena.clearOfFighters(0.5, 0.5, fighters, -1.0));
        assertFalse(CreeperArena.clearOfFighters(Double.NaN, 0.5, fighters, 18.0));
        assertTrue(CreeperArena.clearOfFighters(0.5, 0.5, List.of(), 18.0));
    }

    @Test
    void acceptableCombinesZoneAndDistanceRules() {
        List<CreeperArena.Fighter> fighters = List.of(new CreeperArena.Fighter(40.0, 0.5));
        assertTrue(CreeperArena.isAcceptable(-10.5, 0.5, 180.0, 0.5, 0.5, fighters, 18.0));
        assertFalse(CreeperArena.isAcceptable(40.5, 0.5, 180.0, 0.5, 0.5, fighters, 18.0));
        assertFalse(CreeperArena.isAcceptable(80.0, 0.5, 180.0, 0.5, 0.5, fighters, 18.0));
    }

    @Test
    void acceptableUsesTheRelocatedArenaCentre() {
        List<CreeperArena.Fighter> fighters = List.of(new CreeperArena.Fighter(140.5, -50.5));
        assertTrue(CreeperArena.isAcceptable(100.5, -50.5, 180.0,
                100.5, -50.5, fighters, 18.0));
        assertFalse(CreeperArena.isAcceptable(140.5, -50.5, 180.0,
                100.5, -50.5, fighters, 18.0));
        assertFalse(CreeperArena.isAcceptable(0.5, 0.5, 180.0,
                100.5, -50.5, fighters, 18.0));
    }
}
