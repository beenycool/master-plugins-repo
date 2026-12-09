package gg.guab.core;

import org.bukkit.plugin.Plugin;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One player's hold on an {@link ActivityService.Activity}. Close it (directly
 * or with try-with-resources) when the activity ends or the owning plugin
 * disables.
 */
public final class ActivityLease implements AutoCloseable {

    private final ActivityService service;
    private final Plugin owner;
    private final UUID player;
    private final ActivityService.Activity activity;
    private final ActivityService.ActivityFlags flags;
    private final AtomicBoolean closed = new AtomicBoolean();

    ActivityLease(ActivityService service, Plugin owner, UUID player,
                  ActivityService.Activity activity, ActivityService.ActivityFlags flags) {
        this.service = service;
        this.owner = owner;
        this.player = player;
        this.activity = activity;
        this.flags = flags;
    }

    public Plugin owner() {
        return owner;
    }

    public UUID player() {
        return player;
    }

    public ActivityService.Activity activity() {
        return activity;
    }

    public ActivityService.ActivityFlags flags() {
        return flags;
    }

    /** Whether this lease is still the player's current one. */
    public boolean isActive() {
        return !closed.get() && service.currentLease(player) == this;
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            service.release(this);
        }
    }
}
