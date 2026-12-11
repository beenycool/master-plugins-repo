package gg.guab.minigames;

import org.bukkit.GameMode;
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
        // A 180-block border centred on 0.5 has radius 90 and spans -89.5..90.5
        // on both axes; the default is now 96, but the square math is unchanged.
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
    void onlySpectatorStaffWatchInsteadOfFighting() {
        assertTrue(BattlePit.shouldWatch(GameMode.SPECTATOR, true));
        assertFalse(BattlePit.shouldWatch(GameMode.SPECTATOR, false));
        assertFalse(BattlePit.shouldWatch(GameMode.SURVIVAL, true));
        assertFalse(BattlePit.shouldWatch(GameMode.SURVIVAL, false));
        assertFalse(BattlePit.shouldWatch(GameMode.CREATIVE, true));
        assertFalse(BattlePit.shouldWatch(GameMode.ADVENTURE, false));
    }

    @Test
    void spectatorStaffMidFightConvertInsteadOfBeingEjected() {
        assertTrue(BattlePit.shouldConvertToWatcher(GameMode.SPECTATOR, true));
        assertFalse(BattlePit.shouldConvertToWatcher(GameMode.SPECTATOR, false));
        assertFalse(BattlePit.shouldConvertToWatcher(GameMode.CREATIVE, true));
        assertFalse(BattlePit.shouldConvertToWatcher(GameMode.SURVIVAL, true));
    }

    @Test
    void aWatcherMustStayInSpectator() {
        assertFalse(BattlePit.shouldEndWatch(GameMode.SPECTATOR));
        assertTrue(BattlePit.shouldEndWatch(GameMode.SURVIVAL));
        assertTrue(BattlePit.shouldEndWatch(GameMode.CREATIVE));
        assertTrue(BattlePit.shouldEndWatch(GameMode.ADVENTURE));
        assertTrue(BattlePit.shouldEndWatch(null));
    }

    @Test
    void spectateOnlyPermissionMayWatchButNotFight() {
        assertTrue(BattlePit.mayJoin(false, true, GameMode.SPECTATOR));
        assertFalse(BattlePit.mayJoin(false, true, GameMode.SURVIVAL));
        assertFalse(BattlePit.mayJoin(false, false, GameMode.SPECTATOR));
        assertTrue(BattlePit.mayJoin(true, false, GameMode.SURVIVAL));
        assertTrue(BattlePit.mayJoin(true, false, GameMode.SPECTATOR));
    }

    @Test
    void purgeSummaryCountsFightersAndWatchers() {
        assertEquals("Purged 3 from the pit: 2 fighters, 1 watcher.",
                BattlePitCommand.purgeSummary(2, 1));
        assertEquals("Purged 1 from the pit: 1 fighter, 0 watchers.",
                BattlePitCommand.purgeSummary(1, 0));
        assertEquals("Purged 2 from the pit: 0 fighters, 2 watchers.",
                BattlePitCommand.purgeSummary(0, 2));
        assertEquals("The battle pit was already empty.",
                BattlePitCommand.purgeSummary(0, 0));
        assertEquals("Purged 2 from the pit: 0 fighters, 2 watchers.",
                BattlePitCommand.purgeSummary(-1, 2));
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

    @Test
    void killRewardOnlyPaysWhatTheVictimActuallyLost() {
        assertEquals(25L, BattlePit.killReward(25L, 50L));
        assertEquals(50L, BattlePit.killReward(50L, 50L));
        assertEquals(50L, BattlePit.killReward(500L, 50L));
        assertEquals(7L, BattlePit.killReward(7L, Long.MAX_VALUE));
        assertEquals(0L, BattlePit.killReward(0L, 50L));
        assertEquals(0L, BattlePit.killReward(-10L, 50L));
        assertEquals(0L, BattlePit.killReward(25L, 0L));
        assertEquals(0L, BattlePit.killReward(25L, -5L));
    }

    @Test
    void kitGearIsOnlyStrippedWhenTheSessionEndsOutsideTheArena() {
        assertTrue(BattlePit.shouldStripKit(true, true));
        assertFalse(BattlePit.shouldStripKit(true, false));
        assertFalse(BattlePit.shouldStripKit(false, true));
        assertFalse(BattlePit.shouldStripKit(false, false));
    }

    @Test
    void spawnProtectionEndsForTheAttackerNotJustTheVictim() {
        assertTrue(BattlePit.endsSpawnProtection(true, true, true));
        assertFalse(BattlePit.endsSpawnProtection(true, true, false));
        assertFalse(BattlePit.endsSpawnProtection(true, false, true));
        assertFalse(BattlePit.endsSpawnProtection(false, true, true));
    }

    @Test
    void joinCooldownIsClampedAndMeasuredInMillis() {
        assertEquals(0L, BattlePit.joinCooldownMillis(-10L));
        assertEquals(0L, BattlePit.joinCooldownMillis(0L));
        assertEquals(5_000L, BattlePit.joinCooldownMillis(5L));
        assertEquals(3_600_000L, BattlePit.joinCooldownMillis(99_999L));
    }
}
