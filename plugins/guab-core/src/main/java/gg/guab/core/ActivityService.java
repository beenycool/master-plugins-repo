package gg.guab.core;

import org.bukkit.plugin.Plugin;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Tracks which gameplay activity currently owns a player, so pranks, the kill
 * plane, spouse PvP and HUD sections can be suppressed while a minigame,
 * casino table, cinema showing or wedding is running.
 *
 * <p>Every activity holds a lease. Leasing again for the same player replaces
 * the previous lease, and closing a lease is idempotent — a stale lease can
 * never clear the activity that replaced it. The service is pure Java apart
 * from the {@link Plugin} owner reference, so it is safe to unit-test.</p>
 */
public final class ActivityService {

    /** The activities that can own a player. */
    public enum Activity {
        BATTLE_PIT,
        DARTS,
        CASINO_TABLE,
        CINEMA,
        WEDDING
    }

    /**
     * What an activity asks the rest of the server to stop doing while it is
     * active. {@link #NONE} is the idle value returned for players outside any
     * activity.
     */
    public record ActivityFlags(
            boolean suppressPranks,
            boolean suppressRickroll,
            boolean suppressKillPlane,
            boolean overrideSpousePvp,
            boolean hideHudSidebar,
            boolean hideNametagPoints,
            String areaLabel) {

        public static final ActivityFlags NONE =
                new ActivityFlags(false, false, false, false, false, false, null);

        public ActivityFlags {
            areaLabel = areaLabel == null || areaLabel.isBlank() ? null : areaLabel.trim();
        }
    }

    private final Map<UUID, ActivityLease> leases = new ConcurrentHashMap<>();

    /**
     * Starts (or replaces) the player's activity lease.
     *
     * @param owner  the plugin that owns the lease; used by {@link #clear(Plugin)}
     * @param player the player entering the activity
     * @param activity the activity taking ownership
     * @param flags  what to suppress while the lease is live
     * @return a closeable lease; closing it twice is harmless
     */
    public ActivityLease lease(Plugin owner, UUID player, Activity activity, ActivityFlags flags) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(activity, "activity");
        ActivityFlags effective = flags == null ? ActivityFlags.NONE : flags;
        ActivityLease lease = new ActivityLease(this, owner, player, activity, effective);
        ActivityLease previous = leases.put(player, lease);
        if (previous != null) {
            previous.close();
        }
        return lease;
    }

    /** The player's live lease, or empty when they are not in an activity. */
    public Optional<ActivityLease> active(UUID player) {
        if (player == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(leases.get(player));
    }

    /** Whether the player is currently in the given activity. */
    public boolean isActive(UUID player, Activity activity) {
        if (player == null || activity == null) {
            return false;
        }
        ActivityLease lease = leases.get(player);
        return lease != null && lease.activity() == activity;
    }

    /**
     * Whether any live lease currently holds the player. Used by commands that
     * must not yank a player out of a running game, such as {@code /spawn}.
     */
    public boolean engaged(UUID player) {
        return player != null && leases.containsKey(player);
    }

    /**
     * Whether a live lease currently holds the player in an activity other than
     * the one given. Owners use this to refuse entry while another venue (or
     * minigame) has the player. A null player is never busy.
     */
    public boolean busyElsewhere(UUID player, Activity activity) {
        if (player == null) {
            return false;
        }
        ActivityLease lease = leases.get(player);
        return lease != null && lease.activity() != activity;
    }

    /** The active flags, or {@link ActivityFlags#NONE} when idle. */
    public ActivityFlags flags(UUID player) {
        if (player == null) {
            return ActivityFlags.NONE;
        }
        ActivityLease lease = leases.get(player);
        return lease == null ? ActivityFlags.NONE : lease.flags();
    }

    /** Tests the active flags; a predicate is never called for an idle player. */
    public boolean suppresses(UUID player, Predicate<ActivityFlags> flag) {
        if (player == null || flag == null) {
            return false;
        }
        ActivityLease lease = leases.get(player);
        return lease != null && flag.test(lease.flags());
    }

    /** Drops every lease owned by the given plugin (call from its {@code onDisable}). */
    public void clear(Plugin owner) {
        if (owner == null) {
            return;
        }
        for (Map.Entry<UUID, ActivityLease> entry : leases.entrySet()) {
            ActivityLease lease = entry.getValue();
            if (lease.owner() == owner && leases.remove(entry.getKey(), lease)) {
                lease.close();
            }
        }
    }

    /** Drops every lease; used when the core plugin shuts down. */
    public void clearAll() {
        for (ActivityLease lease : leases.values().toArray(ActivityLease[]::new)) {
            lease.close();
        }
        leases.clear();
    }

    ActivityLease currentLease(UUID player) {
        return leases.get(player);
    }

    void release(ActivityLease lease) {
        if (lease != null) {
            leases.remove(lease.player(), lease);
        }
    }
}
