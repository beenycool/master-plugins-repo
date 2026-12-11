package gg.guab.rickroll;

import gg.guab.core.StatsService;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ShowManager {

    public enum RequestResult {
        STARTED,
        QUEUED,
        ALREADY_ACTIVE,
        BUSY_ELSEWHERE
    }

    private final GuabRickrollPlugin plugin;
    private final Map<UUID, Show> active = new HashMap<>();
    private final Deque<UUID> queue = new ArrayDeque<>();
    private boolean drainScheduled;

    public ShowManager(GuabRickrollPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isActive(Player player) {
        return active.containsKey(player.getUniqueId());
    }

    /** True only once the show has really entered the cinema (pack ready or fallback). */
    public boolean isWatching(Player player) {
        Show show = active.get(player.getUniqueId());
        return show != null && show.watching();
    }

    public int watchingSeconds(Player player) {
        Show show = active.get(player.getUniqueId());
        return show == null ? 0 : show.elapsedSeconds();
    }

    /**
     * Refuses a show while any other activity already owns the player. A lease
     * is never replaced, so the cinema cannot pull someone out of a pit match,
     * a casino seat or a wedding scene.
     */
    boolean canEnter(Player player) {
        return player != null
                && player.isOnline()
                && !TriggerRules.heldByAnotherActivity(plugin.activity(), player.getUniqueId());
    }

    public boolean isQueued(Player player) {
        return queue.contains(player.getUniqueId());
    }

    public boolean isBusy() {
        return !active.isEmpty();
    }

    public int activeCount() {
        return active.size();
    }

    public int queueSize() {
        return queue.size();
    }

    public String activeName() {
        Show show = active.values().stream().findFirst().orElse(null);
        return show == null ? null : show.playerName();
    }

    public int activeElapsedSeconds() {
        Show show = active.values().stream().findFirst().orElse(null);
        return show == null ? 0 : show.elapsedSeconds();
    }

    public List<String> queuedNames() {
        List<String> names = new ArrayList<>();
        for (UUID id : queue) {
            Player player = Bukkit.getPlayer(id);
            names.add(player == null ? id.toString() : player.getName());
        }
        return names;
    }

    /**
     * Explicit {@code /rickroll test} request: queues while the single cinema seat/screen is busy.
     */
    public RequestResult request(Player player) {
        if (isActive(player)) {
            return RequestResult.ALREADY_ACTIVE;
        }
        if (!canEnter(player)) {
            return RequestResult.BUSY_ELSEWHERE;
        }
        if (isBusy() || !queue.isEmpty()) {
            if (!queue.contains(player.getUniqueId())) {
                queue.addLast(player.getUniqueId());
            }
            return RequestResult.QUEUED;
        }
        return startNow(player) ? RequestResult.STARTED : RequestResult.BUSY_ELSEWHERE;
    }

    /**
     * Natural block trigger: never queues, and never stacks a second victim onto the one-seat cinema.
     */
    public boolean tryStartNatural(Player player) {
        if (isActive(player) || isBusy() || !queue.isEmpty() || !canEnter(player)) {
            return false;
        }
        return startNow(player);
    }

    private boolean startNow(Player player) {
        if (!canEnter(player)) {
            return false;
        }
        Show show = new Show(plugin, player);
        active.put(player.getUniqueId(), show);
        if (!show.begin()) {
            active.remove(player.getUniqueId(), show);
            return false;
        }
        countRickroll(player);
        return true;
    }

    private void countRickroll(Player player) {
        var registration = plugin.getServer().getServicesManager().getRegistration(StatsService.class);
        if (registration != null) {
            registration.getProvider().increment(player, StatsService.RICKROLLS, 1);
        }
    }

    public void stop(Player player) {
        Show show = active.get(player.getUniqueId());
        if (show != null) {
            show.finish();
            return;
        }
        queue.remove(player.getUniqueId());
    }

    public void quit(Player player) {
        queue.remove(player.getUniqueId());
        Show show = active.remove(player.getUniqueId());
        if (show != null) {
            show.quit();
        }
    }

    public void stopAll() {
        queue.clear();
        for (Show show : List.copyOf(active.values())) {
            show.finish();
        }
        active.clear();
    }

    public void reload() {
        for (Show show : List.copyOf(active.values())) {
            show.onReload();
        }
    }

    public void onPackReady(Player player) {
        Show show = active.get(player.getUniqueId());
        if (show != null) {
            show.onPackReady();
        }
    }

    public void onPackDenied(Player player) {
        Show show = active.get(player.getUniqueId());
        if (show != null) {
            show.onPackDenied();
        }
    }

    void remove(Show show) {
        active.remove(show.playerId());
        scheduleNext();
    }

    private void scheduleNext() {
        if (drainScheduled || queue.isEmpty() || !plugin.isEnabled()) {
            return;
        }
        drainScheduled = true;
        Bukkit.getScheduler().runTask(plugin, () -> {
            drainScheduled = false;
            startNext();
        });
    }

    private void startNext() {
        while (!queue.isEmpty()) {
            UUID id = queue.pollFirst();
            if (id == null || active.containsKey(id)) {
                continue;
            }
            Player player = Bukkit.getPlayer(id);
            if (player == null || !player.isOnline()) {
                continue;
            }
            // The player may have joined a pit, casino table or wedding while
            // waiting in the queue; skip rather than steal their lease.
            if (!canEnter(player)) {
                continue;
            }
            if (startNow(player)) {
                return;
            }
        }
    }
}
