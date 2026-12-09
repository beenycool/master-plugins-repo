package gg.guab.blocks;

import gg.guab.core.ActivityLease;
import gg.guab.core.ActivityService;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrankSuppressionTest {

    /** Minimal Plugin stand-in; the service only compares the owner reference. */
    private static Plugin plugin() {
        return (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
                new Class<?>[] { Plugin.class },
                (proxy, method, args) -> null);
    }

    private static ActivityService.ActivityFlags flags(boolean suppressPranks) {
        return new ActivityService.ActivityFlags(
                suppressPranks, true, true, false, true, true, "Test");
    }

    @Test
    void activityLeaseSuppressesNormalFakeAndJinxTriggers() {
        ActivityService service = new ActivityService();
        UUID player = UUID.randomUUID();

        try (ActivityLease lease = service.lease(plugin(), player,
                ActivityService.Activity.BATTLE_PIT, flags(true))) {
            assertTrue(PrankManager.suppressesPranks(service, player));
            assertTrue(PrankManager.pranksBlocked(false, service, player),
                    "a suppressPranks lease must block fake and jinx triggers");
        }

        assertFalse(PrankManager.suppressesPranks(service, player));
        assertFalse(PrankManager.pranksBlocked(false, service, player),
                "closing the lease must re-arm the traps");
    }

    @Test
    void activitiesThatDoNotSuppressPranksLeaveTrapsArmed() {
        ActivityService service = new ActivityService();
        UUID player = UUID.randomUUID();

        try (ActivityLease lease = service.lease(plugin(), player,
                ActivityService.Activity.DARTS, flags(false))) {
            assertFalse(PrankManager.suppressesPranks(service, player),
                    "other activity flags must not suppress pranks");
            assertFalse(PrankManager.pranksBlocked(false, service, player));
        }
    }

    @Test
    void legacyBattlePitMetadataStillBlocksWithoutTheService() {
        ActivityService service = new ActivityService();
        UUID player = UUID.randomUUID();

        assertTrue(PrankManager.pranksBlocked(true, null, player),
                "the metadata fallback must keep working with an older core jar");
        assertFalse(PrankManager.suppressesPranks(null, player));
        assertFalse(PrankManager.pranksBlocked(false, null, player));
        assertFalse(PrankManager.suppressesPranks(service, null));
    }
}
