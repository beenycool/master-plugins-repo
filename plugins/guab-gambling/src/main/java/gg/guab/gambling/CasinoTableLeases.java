package gg.guab.gambling;

import gg.guab.core.ActivityLease;
import gg.guab.core.ActivityService;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Holds the {@link ActivityService.Activity#CASINO_TABLE} lease for players at
 * the felt table. A lease starts when a player sits down (right-clicks the
 * dealer or seat, opens the chest table) or starts a hand, and is closed when
 * the hand settles, the table screen closes, they leave the casino without a
 * live hand, quit or the plugin disables.
 *
 * <p>Holding is idempotent: re-seating or starting another hand reuses the
 * existing lease instead of stacking a new one, so a player can never leak one
 * lease per interaction. The service is resolved through Bukkit's services
 * manager on every call and is treated as optional, so an older core jar
 * without {@code ActivityService} simply leaves pranks alone.</p>
 */
public final class CasinoTableLeases implements Listener {

    /** What the casino table asks the rest of the server to suppress. */
    static final ActivityService.ActivityFlags FLAGS = new ActivityService.ActivityFlags(
            true, true, false, false, false, false, "Casino table");

    private final Plugin owner;
    private final Supplier<ActivityService> activities;
    private final Predicate<UUID> liveHand;
    private final Map<UUID, ActivityLease> leases = new HashMap<>();

    CasinoTableLeases(Plugin owner) {
        this(owner, () -> Bukkit.getServicesManager().load(ActivityService.class), player -> false);
    }

    CasinoTableLeases(Plugin owner, Predicate<UUID> liveHand) {
        this(owner, () -> Bukkit.getServicesManager().load(ActivityService.class), liveHand);
    }

    /** Test seam: lets a unit test supply its own service without a server. */
    CasinoTableLeases(Plugin owner, Supplier<ActivityService> activities) {
        this(owner, activities, player -> false);
    }

    CasinoTableLeases(Plugin owner, Supplier<ActivityService> activities, Predicate<UUID> liveHand) {
        this.owner = Objects.requireNonNull(owner, "owner");
        this.activities = Objects.requireNonNull(activities, "activities");
        this.liveHand = liveHand == null ? player -> false : liveHand;
    }

    /**
     * Claims the player for the casino table. Returns {@code true} when this
     * call created the lease; a second call while it is already live returns
     * {@code false} and leaves the original lease untouched. A player owned by
     * another activity (cinema, battle pit, darts, wedding) is never stolen.
     */
    boolean hold(UUID player) {
        if (player == null) {
            return false;
        }
        ActivityService service = activityService();
        if (service == null || foreignActivity(service, player) != null) {
            return false;
        }
        ActivityLease existing = leases.get(player);
        if (existing != null) {
            if (existing.isActive()) {
                return false;
            }
            // The service dropped or replaced it (core reload, another
            // activity); forget the stale reference before leasing again.
            leases.remove(player);
        }
        leases.put(player, service.lease(owner, player,
                ActivityService.Activity.CASINO_TABLE, FLAGS));
        return true;
    }

    /** Closes the player's lease, if any. Safe to call repeatedly. */
    void release(UUID player) {
        if (player == null) {
            return;
        }
        ActivityLease lease = leases.remove(player);
        if (lease != null) {
            lease.close();
        }
    }

    void releaseAll() {
        for (ActivityLease lease : leases.values()) {
            lease.close();
        }
        leases.clear();
    }

    /** Whether this plugin currently holds a live casino lease for the player. */
    boolean holds(UUID player) {
        ActivityLease lease = player == null ? null : leases.get(player);
        if (lease == null) {
            return false;
        }
        if (!lease.isActive()) {
            leases.remove(player);
            return false;
        }
        return true;
    }

    /** Players this plugin believes are seated, for the physical-table prune. */
    Set<UUID> held() {
        return Set.copyOf(leases.keySet());
    }

    /**
     * The live activity that owns the player when it is not the casino table,
     * or {@code null} when they are idle, at the table, or core does not
     * provide the service. A new hand must never take over another activity.
     */
    ActivityService.Activity foreignActivity(UUID player) {
        return foreignActivity(activityService(), player);
    }

    private ActivityService.Activity foreignActivity(ActivityService service, UUID player) {
        if (service == null || player == null) {
            return null;
        }
        return service.active(player)
                .filter(ActivityLease::isActive)
                .map(ActivityLease::activity)
                .filter(activity -> activity != ActivityService.Activity.CASINO_TABLE)
                .orElse(null);
    }

    /**
     * Drops every table lease and clears any backed-up lease this plugin owns.
     * Called from {@code onDisable} and safe when the core service is absent.
     */
    public void stop() {
        releaseAll();
        ActivityService service = activityService();
        if (service != null) {
            service.clear(owner);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        release(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        if (player == null) {
            return;
        }
        if (player.isOnline() && liveHand.test(player.getUniqueId())) {
            // A live hand keeps the table lease across a world change so
            // pranks, rickroll and the HUD stay suppressed until it settles.
            return;
        }
        // Walking out of the casino without a hand ends the table activity.
        release(player.getUniqueId());
    }

    @EventHandler
    public void onWorldUnload(WorldUnloadEvent event) {
        World world = event.getWorld();
        for (UUID player : new ArrayList<>(leases.keySet())) {
            Player online = Bukkit.getPlayer(player);
            if (online == null || online.getWorld().equals(world)) {
                release(player);
            }
        }
    }

    private ActivityService activityService() {
        try {
            return activities.get();
        } catch (RuntimeException exception) {
            // An older or half-disabled core must not break casino cleanup.
            return null;
        }
    }
}
