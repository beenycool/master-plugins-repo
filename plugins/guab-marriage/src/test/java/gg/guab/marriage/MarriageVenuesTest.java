package gg.guab.marriage;

import gg.guab.core.ActivityLease;
import gg.guab.core.ActivityService;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarriageVenuesTest {

    private static Plugin dummyPlugin() {
        return (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
                new Class<?>[] { Plugin.class },
                (proxy, method, args) -> null);
    }

    @Test
    void venueWorldsAreRestrictedRegardlessOfCaseOrPadding() {
        assertTrue(MarriageVenues.isVenueWorld("guab_creeper"));
        assertTrue(MarriageVenues.isVenueWorld(" GUAB_CINEMA "));
        assertTrue(MarriageVenues.isVenueWorld("Guab_Casino"));
        assertFalse(MarriageVenues.isVenueWorld("world"));
        assertFalse(MarriageVenues.isVenueWorld(null));
        assertFalse(MarriageVenues.isVenueWorld(""));
    }

    @Test
    void coupleHomeIsOnlyAllowedInOrdinaryWorlds() {
        assertTrue(MarriageVenues.homeAllowed("world"));
        assertTrue(MarriageVenues.homeAllowed("world_nether"));
        assertFalse(MarriageVenues.homeAllowed(MarriageVenues.CREEPER_WORLD));
        assertFalse(MarriageVenues.homeAllowed(MarriageVenues.CINEMA_WORLD));
        assertFalse(MarriageVenues.homeAllowed(MarriageVenues.CASINO_WORLD));
        assertFalse(MarriageVenues.homeAllowed(null));
        assertFalse(MarriageVenues.homeAllowed("   "));
    }

    @Test
    void ordinaryWorldsNeedNoParticipation() {
        assertTrue(MarriageVenues.travelIntoAllowed(null, UUID.randomUUID(), "world"));
        assertTrue(MarriageVenues.travelIntoAllowed(new ActivityService(),
                UUID.randomUUID(), "world_nether"));
    }

    @Test
    void venueTravelRequiresTheMatchingLiveLease() {
        ActivityService service = new ActivityService();
        Plugin owner = dummyPlugin();
        UUID player = UUID.randomUUID();

        assertFalse(MarriageVenues.travelIntoAllowed(service, player,
                MarriageVenues.CREEPER_WORLD));

        try (ActivityLease ignored = service.lease(owner, player,
                ActivityService.Activity.BATTLE_PIT, ActivityService.ActivityFlags.NONE)) {
            assertTrue(MarriageVenues.travelIntoAllowed(service, player,
                    MarriageVenues.CREEPER_WORLD));
            // A pit lease does not authorise the cinema or casino.
            assertFalse(MarriageVenues.travelIntoAllowed(service, player,
                    MarriageVenues.CINEMA_WORLD));
            assertFalse(MarriageVenues.travelIntoAllowed(service, player,
                    MarriageVenues.CASINO_WORLD));
        }

        try (ActivityLease ignored = service.lease(owner, player,
                ActivityService.Activity.CASINO_TABLE, ActivityService.ActivityFlags.NONE)) {
            assertTrue(MarriageVenues.travelIntoAllowed(service, player,
                    MarriageVenues.CASINO_WORLD));
        }

        // A missing service is safe: an unowned venue is never entered.
        assertFalse(MarriageVenues.travelIntoAllowed(null, player,
                MarriageVenues.CASINO_WORLD));
    }

    @Test
    void anyLiveLeaseBlocksHomeButtons() {
        ActivityService service = new ActivityService();
        UUID player = UUID.randomUUID();
        assertFalse(MarriageVenues.hasLiveActivity(null, player));
        assertFalse(MarriageVenues.hasLiveActivity(service, player));

        try (ActivityLease ignored = service.lease(dummyPlugin(), player,
                ActivityService.Activity.WEDDING, ActivityService.ActivityFlags.NONE)) {
            assertTrue(MarriageVenues.hasLiveActivity(service, player));
            assertEquals(ActivityService.Activity.WEDDING,
                    service.active(player).orElseThrow().activity());
        }
        assertFalse(MarriageVenues.hasLiveActivity(service, player));
    }

    @Test
    void venueActivityMappingIsExplicit() {
        assertEquals(ActivityService.Activity.BATTLE_PIT,
                MarriageVenues.activityFor(MarriageVenues.CREEPER_WORLD));
        assertEquals(ActivityService.Activity.CINEMA,
                MarriageVenues.activityFor(MarriageVenues.CINEMA_WORLD));
        assertEquals(ActivityService.Activity.CASINO_TABLE,
                MarriageVenues.activityFor(MarriageVenues.CASINO_WORLD));
        assertNull(MarriageVenues.activityFor("world"));
        assertNull(MarriageVenues.activityFor(null));
    }
}
