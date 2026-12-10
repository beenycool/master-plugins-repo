package gg.guab.minigames;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreeperKitNerfTest {

    @Test
    void onlySwordAndShieldStayUnbreakable() {
        assertTrue(CreeperKit.unbreakableSlot(0), "sword");
        assertTrue(CreeperKit.unbreakableSlot(6), "shield");
        assertFalse(CreeperKit.unbreakableSlot(8), "bow");
        assertFalse(CreeperKit.unbreakableSlot(30), "pickaxe");
        assertFalse(CreeperKit.unbreakableSlot(31), "crossbow");
        assertFalse(CreeperKit.unbreakableSlot(33), "axe");
    }
}
