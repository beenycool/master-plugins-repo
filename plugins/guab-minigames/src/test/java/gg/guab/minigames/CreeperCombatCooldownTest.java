package gg.guab.minigames;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CreeperCombatCooldownTest {

    @Test
    void pluginSideCooldownsAreClampedAndNegativeFallsBack() {
        assertEquals(250L, CreeperCombat.cooldownMillis(-1L, 250L));
        assertEquals(0L, CreeperCombat.cooldownMillis(0L, 250L));
        assertEquals(750L, CreeperCombat.cooldownMillis(750L, 250L));
        assertEquals(5_000L, CreeperCombat.cooldownMillis(99_999L, 250L));
        assertEquals(5_000L, CreeperCombat.cooldownMillis(5_000L, 250L));
    }
}
