package gg.guab.core;

import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActivityServiceTest {

    /** Minimal Plugin stand-in; the service only compares the owner reference. */
    private static Plugin plugin() {
        return (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
                new Class<?>[] { Plugin.class },
                (proxy, method, args) -> null);
    }

    @Test
    void leaseIsActiveAndFlagsAreExposed() {
        ActivityService service = new ActivityService();
        Plugin owner = plugin();
        UUID player = UUID.randomUUID();
        ActivityService.ActivityFlags flags = new ActivityService.ActivityFlags(
                false, true, true, false, true, true, "Battle Pit");

        try (ActivityLease lease = service.lease(owner, player,
                ActivityService.Activity.BATTLE_PIT, flags)) {
            assertTrue(lease.isActive());
            assertTrue(service.isActive(player, ActivityService.Activity.BATTLE_PIT));
            assertEquals(flags, service.active(player).orElseThrow().flags());
            assertTrue(service.suppresses(player,
                    ActivityService.ActivityFlags::suppressKillPlane));
        }

        assertFalse(service.isActive(player, ActivityService.Activity.BATTLE_PIT));
        assertEquals(ActivityService.ActivityFlags.NONE, service.flags(player));
    }

    @Test
    void aNewLeaseReplacesTheOldOneAndStaleCloseIsHarmless() {
        ActivityService service = new ActivityService();
        Plugin owner = plugin();
        UUID player = UUID.randomUUID();

        ActivityLease first = service.lease(owner, player,
                ActivityService.Activity.DARTS, ActivityService.ActivityFlags.NONE);
        ActivityLease second = service.lease(owner, player,
                ActivityService.Activity.CINEMA, ActivityService.ActivityFlags.NONE);

        assertTrue(service.isActive(player, ActivityService.Activity.CINEMA));
        assertFalse(service.isActive(player, ActivityService.Activity.DARTS));

        first.close();
        assertTrue(service.isActive(player, ActivityService.Activity.CINEMA),
                "closing a replaced lease must not clear its successor");

        second.close();
        second.close();
        assertTrue(service.active(player).isEmpty());
        assertFalse(service.suppresses(player,
                ActivityService.ActivityFlags::suppressPranks));
    }

    @Test
    void queriesAreNullSafe() {
        ActivityService service = new ActivityService();

        assertFalse(service.isActive(null, ActivityService.Activity.BATTLE_PIT));
        assertFalse(service.isActive(UUID.randomUUID(), null));
        assertEquals(ActivityService.ActivityFlags.NONE, service.flags(null));
        assertFalse(service.suppresses(null, ActivityService.ActivityFlags::suppressPranks));
        assertFalse(service.suppresses(UUID.randomUUID(), null));
        assertFalse(service.busyElsewhere(null, ActivityService.Activity.DARTS));
        assertFalse(service.engaged(null));
        assertTrue(service.active(null).isEmpty());
    }

    @Test
    void engagedTracksAnyLiveLease() {
        ActivityService service = new ActivityService();
        Plugin owner = plugin();
        UUID player = UUID.randomUUID();

        assertFalse(service.engaged(player), "an idle player is not engaged");

        ActivityLease lease = service.lease(owner, player,
                ActivityService.Activity.CINEMA, ActivityService.ActivityFlags.NONE);
        assertTrue(service.engaged(player), "/spawn must refuse while a show is running");

        lease.close();
        assertFalse(service.engaged(player));
    }

    @Test
    void busyElsewhereOnlyWhenAnotherActivityHoldsThePlayer() {
        ActivityService service = new ActivityService();
        Plugin owner = plugin();
        UUID player = UUID.randomUUID();

        assertFalse(service.busyElsewhere(player, ActivityService.Activity.DARTS),
                "an idle player is never busy elsewhere");

        try (ActivityLease lease = service.lease(owner, player,
                ActivityService.Activity.DARTS, ActivityService.ActivityFlags.NONE)) {
            assertFalse(service.busyElsewhere(player, ActivityService.Activity.DARTS),
                    "the same activity does not block its own entry");
            assertTrue(service.busyElsewhere(player, ActivityService.Activity.CINEMA),
                    "a different activity blocks entry");
        }

        assertFalse(service.busyElsewhere(player, ActivityService.Activity.CINEMA));
    }

    @Test
    void clearOnlyDropsLeasesOwnedByThatPlugin() {
        ActivityService service = new ActivityService();
        Plugin first = plugin();
        Plugin second = plugin();
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();

        service.lease(first, alice, ActivityService.Activity.WEDDING,
                ActivityService.ActivityFlags.NONE);
        service.lease(second, bob, ActivityService.Activity.CASINO_TABLE,
                ActivityService.ActivityFlags.NONE);

        service.clear(first);

        assertTrue(service.active(alice).isEmpty());
        assertTrue(service.isActive(bob, ActivityService.Activity.CASINO_TABLE));
    }
}
