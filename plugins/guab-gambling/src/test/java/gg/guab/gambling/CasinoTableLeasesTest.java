package gg.guab.gambling;

import gg.guab.core.ActivityLease;
import gg.guab.core.ActivityService;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CasinoTableLeasesTest {

    /** Minimal Plugin stand-in; the service only compares the owner reference. */
    private static Plugin plugin() {
        return (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
                new Class<?>[] { Plugin.class },
                (proxy, method, args) -> null);
    }

    /** Minimal Player stand-in for the world-change handler. */
    private static Player player(UUID id, boolean online) {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(),
                new Class<?>[] { Player.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> id;
                    case "isOnline" -> online;
                    case "hashCode" -> id.hashCode();
                    case "equals" -> proxy == args[0];
                    case "toString" -> "Player[" + id + "]";
                    default -> null;
                });
    }

    @Test
    void holdingLeasesTheCasinoTableWithTheReviewFlags() {
        ActivityService service = new ActivityService();
        CasinoTableLeases leases = new CasinoTableLeases(plugin(), () -> service);
        UUID player = UUID.randomUUID();

        assertTrue(leases.hold(player));
        assertTrue(service.isActive(player, ActivityService.Activity.CASINO_TABLE));

        ActivityService.ActivityFlags flags = service.flags(player);
        assertTrue(flags.suppressPranks());
        assertTrue(flags.suppressRickroll());
        assertFalse(flags.suppressKillPlane());
        assertFalse(flags.overrideSpousePvp());
        assertFalse(flags.hideHudSidebar());
        assertFalse(flags.hideNametagPoints());
        assertEquals("Casino table", flags.areaLabel());
        assertTrue(leases.holds(player));
    }

    @Test
    void reseatingReusesTheLiveLease() {
        ActivityService service = new ActivityService();
        CasinoTableLeases leases = new CasinoTableLeases(plugin(), () -> service);
        UUID player = UUID.randomUUID();

        assertTrue(leases.hold(player));
        ActivityLease first = service.active(player).orElseThrow();

        assertFalse(leases.hold(player), "a second seat claim must not stack a lease");
        assertSame(first, service.active(player).orElseThrow());
    }

    @Test
    void releaseClosesTheLeaseAndIsIdempotent() {
        ActivityService service = new ActivityService();
        CasinoTableLeases leases = new CasinoTableLeases(plugin(), () -> service);
        UUID player = UUID.randomUUID();

        leases.hold(player);
        leases.release(player);

        assertTrue(service.active(player).isEmpty());
        assertFalse(leases.holds(player));
        leases.release(player);
        assertTrue(service.active(player).isEmpty());
    }

    @Test
    void anotherActivityIsNeverStolen() {
        ActivityService service = new ActivityService();
        CasinoTableLeases leases = new CasinoTableLeases(plugin(), () -> service);
        Plugin owner = plugin();
        UUID player = UUID.randomUUID();

        for (ActivityService.Activity activity : List.of(
                ActivityService.Activity.BATTLE_PIT,
                ActivityService.Activity.DARTS,
                ActivityService.Activity.CINEMA,
                ActivityService.Activity.WEDDING)) {
            service.lease(owner, player, activity, ActivityService.ActivityFlags.NONE);

            assertSame(activity, leases.foreignActivity(player));
            assertFalse(leases.hold(player), "the table must not steal a live " + activity);
            assertTrue(service.isActive(player, activity), activity + " must keep ownership");
        }

        service.lease(owner, player, ActivityService.Activity.CASINO_TABLE,
                ActivityService.ActivityFlags.NONE);
        assertNull(leases.foreignActivity(player));
        assertTrue(leases.hold(player), "a live casino lease can be adopted");
        assertTrue(service.isActive(player, ActivityService.Activity.CASINO_TABLE));
    }

    @Test
    void aReplacedLeaseIsReclaimedOnceTheOtherActivityEnds() {
        ActivityService service = new ActivityService();
        CasinoTableLeases leases = new CasinoTableLeases(plugin(), () -> service);
        UUID player = UUID.randomUUID();

        leases.hold(player);
        ActivityLease cinema = service.lease(plugin(), player, ActivityService.Activity.CINEMA,
                ActivityService.ActivityFlags.NONE);
        assertFalse(leases.holds(player), "a replaced lease must be treated as stale");
        assertFalse(leases.hold(player), "a live cinema lease is not ours to take");

        cinema.close();
        assertTrue(leases.hold(player));
        assertTrue(service.isActive(player, ActivityService.Activity.CASINO_TABLE));
    }

    @Test
    void aLiveHandKeepsTheLeaseAcrossAWorldChange() {
        ActivityService service = new ActivityService();
        Set<UUID> hands = new HashSet<>();
        CasinoTableLeases leases = new CasinoTableLeases(plugin(), () -> service, hands::contains);
        UUID id = UUID.randomUUID();
        Player player = player(id, true);

        leases.hold(id);
        hands.add(id);
        leases.onWorldChange(new PlayerChangedWorldEvent(player, null));

        assertTrue(leases.holds(id), "a live hand must stay leased after a world change");
        assertTrue(service.isActive(id, ActivityService.Activity.CASINO_TABLE));

        hands.remove(id);
        leases.onWorldChange(new PlayerChangedWorldEvent(player, null));
        assertFalse(leases.holds(id));
        assertTrue(service.active(id).isEmpty());
    }

    @Test
    void anOfflinePlayerDropsTheLeaseEvenWithALiveHand() {
        ActivityService service = new ActivityService();
        Set<UUID> hands = new HashSet<>();
        CasinoTableLeases leases = new CasinoTableLeases(plugin(), () -> service, hands::contains);
        UUID id = UUID.randomUUID();

        leases.hold(id);
        hands.add(id);
        leases.onWorldChange(new PlayerChangedWorldEvent(player(id, false), null));

        assertFalse(leases.holds(id));
        assertTrue(service.active(id).isEmpty());
    }

    @Test
    void stopClearsOnlyThisPluginsLeases() {
        ActivityService service = new ActivityService();
        CasinoTableLeases leases = new CasinoTableLeases(plugin(), () -> service);
        Plugin other = plugin();
        UUID player = UUID.randomUUID();
        UUID otherPlayer = UUID.randomUUID();

        service.lease(other, otherPlayer, ActivityService.Activity.CINEMA,
                ActivityService.ActivityFlags.NONE);
        leases.hold(player);
        leases.stop();

        assertTrue(service.active(player).isEmpty());
        assertFalse(leases.holds(player));
        assertTrue(service.isActive(otherPlayer, ActivityService.Activity.CINEMA));
    }

    @Test
    void aMissingActivityServiceIsHarmless() {
        CasinoTableLeases leases = new CasinoTableLeases(plugin(), () -> null);
        UUID player = UUID.randomUUID();

        assertFalse(leases.hold(player));
        assertNull(leases.foreignActivity(player));
        assertFalse(leases.holds(player));
        leases.release(player);
        leases.stop();
    }
}
