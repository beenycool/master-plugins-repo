package gg.guab.core;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared action-bar channel with priorities and durations. Higher priorities beat
 * lower ones, but lower messages are kept queued: when a short high-priority flash
 * ("+50 pts") expires, the bar falls back to the next live slot (a darts checkout
 * hint, the drunk meter) instead of going blank. The bar is only cleared once every
 * slot has expired.
 *
 * <p>Other plugins can fetch this through Bukkit's services manager:
 * {@code getServer().getServicesManager().load(HudChannel.class)}.</p>
 */
public final class HudChannel implements Listener {

    /** Ambient background text, safely overwritten by almost anything. */
    public static final int PRIORITY_AMBIENT = 0;
    /** Navigation/darts hints. */
    public static final int PRIORITY_HINT = 10;
    /** Drunk meter and other passive meters. */
    public static final int PRIORITY_METER = 20;
    /** Points gains/losses. */
    public static final int PRIORITY_POINTS = 30;
    /** Blackjack and other countdown timers. */
    public static final int PRIORITY_TIMER = 40;
    /** Streaks, eliminations and other must-see messages. */
    public static final int PRIORITY_CRITICAL = 50;

    private static final int DEFAULT_DURATION_TICKS = 40;
    private static final long MILLIS_PER_TICK = 50L;

    private final JavaPlugin plugin;
    private final PlayerPreferencesStore preferences;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    public HudChannel(JavaPlugin plugin, PlayerPreferencesStore preferences) {
        this.plugin = plugin;
        this.preferences = preferences;
    }

    /**
     * Queues an action-bar message. It is shown immediately when it outranks the
     * current slot; otherwise it waits until the higher slot expires.
     *
     * @param priority     higher wins, see the {@code PRIORITY_*} constants
     * @param durationTicks how long the message owns the bar
     */
    public void send(Player player, Component message, int priority, int durationTicks) {
        if (player == null || message == null || !player.isOnline()) {
            return;
        }
        if (!Bukkit.isPrimaryThread()) {
            plugin.getServer().getScheduler().runTask(plugin,
                    () -> send(player, message, priority, durationTicks));
            return;
        }
        if (preferences != null && !preferences.actionbar(player.getUniqueId())) {
            return;
        }
        int duration = Math.max(1, durationTicks <= 0 ? DEFAULT_DURATION_TICKS : durationTicks);
        UUID id = player.getUniqueId();
        Session session = sessions.computeIfAbsent(id, key -> new Session());

        // One slot per priority: cancel the previous slot's expiry before replacing it.
        BukkitTask previousTask = session.tasks.remove(priority);
        if (previousTask != null) {
            previousTask.cancel();
        }

        long now = System.currentTimeMillis();
        HudPriorityStack.Entry<Component> entry =
                session.stack.put(priority, message, now + duration * MILLIS_PER_TICK);
        if (session.stack.isTop(entry, now)) {
            session.displayed = entry;
            player.sendActionBar(message);
        }
        session.tasks.put(priority, plugin.getServer().getScheduler().runTaskLater(plugin,
                () -> expire(player, session, entry), duration));
    }

    /** Convenience overload used by points feedback and other short messages. */
    public void send(Player player, Component message, int priority) {
        send(player, message, priority, DEFAULT_DURATION_TICKS);
    }

    /** Removes all tracking and cancels pending expiry tasks. */
    public void stop() {
        for (Session session : sessions.values()) {
            session.cancelTasks();
        }
        sessions.clear();
    }

    private void expire(Player player, Session session,
                        HudPriorityStack.Entry<Component> entry) {
        session.tasks.remove(entry.priority());
        session.stack.remove(entry);
        if (session.displayed != entry) {
            return;
        }
        HudPriorityStack.Entry<Component> next =
                session.stack.top(System.currentTimeMillis());
        session.displayed = next;
        if (!player.isOnline()) {
            return;
        }
        player.sendActionBar(next == null ? Component.empty() : next.payload());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Session session = sessions.remove(event.getPlayer().getUniqueId());
        if (session != null) {
            session.cancelTasks();
        }
    }

    private static final class Session {

        private final HudPriorityStack<Component> stack = new HudPriorityStack<>();
        private final Map<Integer, BukkitTask> tasks = new HashMap<>();
        private HudPriorityStack.Entry<Component> displayed;

        private void cancelTasks() {
            for (BukkitTask task : tasks.values()) {
                task.cancel();
            }
            tasks.clear();
        }
    }
}
