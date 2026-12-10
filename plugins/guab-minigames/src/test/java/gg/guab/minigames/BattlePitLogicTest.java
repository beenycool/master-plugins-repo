package gg.guab.minigames;

import org.bukkit.event.EventHandler;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BattlePitLogicTest {

    @Test
    void arenaIsTheSquareBorderNotAnInscribedCircle() {
        // A 180 block border centred on 0.5 spans -89.5..90.5 on both axes.
        assertTrue(BattlePit.withinArena(0.5, 0.5, 0.5, 0.5, 90.0));
        assertTrue(BattlePit.withinArena(80.0, 80.0, 0.5, 0.5, 90.0));
        assertTrue(BattlePit.withinArena(-80.0, 80.0, 0.5, 0.5, 90.0));
        assertTrue(BattlePit.withinArena(90.5, 90.5, 0.5, 0.5, 90.0));
        assertFalse(BattlePit.withinArena(90.51, 0.5, 0.5, 0.5, 90.0));
        assertFalse(BattlePit.withinArena(0.5, 90.51, 0.5, 0.5, 90.0));
        assertFalse(BattlePit.withinArena(95.0, 95.0, 0.5, 0.5, 90.0));
    }

    @Test
    void arenaKeepsTheExactEdgeAndRejectsJustOutsideIt() {
        assertTrue(BattlePit.withinArena(0.0, 0.0, 0.0, 0.0, 24.0));
        assertTrue(BattlePit.withinArena(24.0, 0.0, 0.0, 0.0, 24.0));
        assertTrue(BattlePit.withinArena(0.0, -24.0, 0.0, 0.0, 24.0));
        assertTrue(BattlePit.withinArena(17.0, 17.0, 0.0, 0.0, 24.0));
        assertFalse(BattlePit.withinArena(24.01, 0.0, 0.0, 0.0, 24.0));
    }

    @Test
    void arenaRejectsInvalidCoordinates() {
        assertFalse(BattlePit.withinArena(Double.NaN, 0.0, 0.0, 0.0, 24.0));
        assertFalse(BattlePit.withinArena(0.0, 0.0, 0.0, 0.0, -1.0));
        assertFalse(BattlePit.withinArena(0.0, 0.0, 0.0, 0.0, Double.POSITIVE_INFINITY));
    }

    @Test
    void streakAnnouncementIsDisabledForZeroOrNegativeIntervals() {
        assertFalse(BattlePit.shouldAnnounceStreak(5, 0));
        assertFalse(BattlePit.shouldAnnounceStreak(5, -1));
        assertTrue(BattlePit.shouldAnnounceStreak(5, 5));
        assertTrue(BattlePit.shouldAnnounceStreak(10, 5));
        assertFalse(BattlePit.shouldAnnounceStreak(6, 5));
        assertFalse(BattlePit.shouldAnnounceStreak(0, 5));
    }

    @Test
    void joiningClearsKitEffectsOnlyForFormerFighters() {
        assertTrue(BattlePit.shouldClearKitEffects(true, false, false));
        assertTrue(BattlePit.shouldClearKitEffects(false, true, false));
        assertTrue(BattlePit.shouldClearKitEffects(false, false, true));
        assertFalse(BattlePit.shouldClearKitEffects(false, false, false));
    }

    @Test
    void spawnProtectionBlocksEveryDamageCause() throws Exception {
        for (EntityDamageEvent.DamageCause cause : EntityDamageEvent.DamageCause.values()) {
            assertTrue(BattlePit.blocksSpawnDamage(true, true, cause), cause.name());
            assertFalse(BattlePit.blocksSpawnDamage(true, false, cause), cause.name());
            assertFalse(BattlePit.blocksSpawnDamage(false, true, cause), cause.name());
        }
        Method handler = BattlePit.class.getMethod("onSpawnProtectionDamage", EntityDamageEvent.class);
        assertNotNull(handler.getAnnotation(EventHandler.class),
                "all-cause protection must stay registered");
    }

    @Test
    void publicStatusIsOnePitOpenFighterBiomeLine() {
        assertEquals("Creeper Pit: OPEN · 3 fighting · Desert",
                BattlePitCommand.summary(true, 3, "minecraft:desert"));
        assertEquals("Creeper Pit: CLOSED · 0 fighting",
                BattlePitCommand.summary(false, 0, null));
        assertEquals("Creeper Pit: OPEN · 0 fighting",
                BattlePitCommand.summary(true, -4, "unknown"));
    }

    @Test
    void cancelledDeathsAreIgnoredByThePit() throws Exception {
        EventHandler handler = BattlePit.class
                .getMethod("onDeath", PlayerDeathEvent.class)
                .getAnnotation(EventHandler.class);
        assertNotNull(handler);
        assertTrue(handler.ignoreCancelled());
    }
}
