package gg.guab.rickroll;

import gg.guab.core.ActivityLease;
import gg.guab.core.ActivityService;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CinemaActivityLeaseTest {

    /** Minimal Plugin stand-in; ActivityService only compares the owner reference. */
    private static Plugin plugin() {
        return (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
                new Class<?>[] { Plugin.class },
                (proxy, method, args) -> null);
    }

    @Test
    void cinemaFlagsHoldAQuietLeaseUntilClosed() {
        ActivityService service = new ActivityService();
        UUID player = UUID.randomUUID();

        try (ActivityLease lease = service.lease(plugin(), player,
                ActivityService.Activity.CINEMA, TriggerRules.cinemaFlags())) {
            assertTrue(lease.isActive());
            assertTrue(service.isActive(player, ActivityService.Activity.CINEMA));

            ActivityService.ActivityFlags flags = service.flags(player);
            assertTrue(flags.suppressPranks());
            assertTrue(flags.suppressRickroll());
            assertTrue(flags.suppressKillPlane());
            assertFalse(flags.overrideSpousePvp());
            assertTrue(flags.hideHudSidebar());
            assertTrue(flags.hideNametagPoints());
            assertEquals(TriggerRules.CINEMA_LABEL, flags.areaLabel());

            assertTrue(service.suppresses(player, ActivityService.ActivityFlags::suppressRickroll));
            assertTrue(TriggerRules.suppressed(lease.activity(),
                    service.suppresses(player, ActivityService.ActivityFlags::suppressRickroll),
                    "world", List.of()));
        }

        assertTrue(service.active(player).isEmpty());
        assertFalse(service.suppresses(player, ActivityService.ActivityFlags::suppressRickroll));
        assertFalse(TriggerRules.suppressed(null,
                service.suppresses(player, ActivityService.ActivityFlags::suppressRickroll),
                "world", List.of()));
    }
}
