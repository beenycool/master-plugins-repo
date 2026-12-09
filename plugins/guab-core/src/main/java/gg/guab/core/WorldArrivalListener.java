package gg.guab.core;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * First-visit title and arrival sound for the venue worlds, so players get a
 * visual anchor when they step out of the hub.
 *
 * <p>The title comes from the player's live activity label, then the
 * {@code hud.areas.<world>} config entry, then the world key. Only worlds listed
 * in {@code hud.arrival.worlds} (or a world an activity has labelled) are
 * treated as venues, so ordinary world travel stays quiet.</p>
 */
final class WorldArrivalListener implements Listener {

    private final GuabCorePlugin plugin;
    private final PlayerPreferencesStore preferences;
    private final ActivityService activity;
    private final Map<UUID, Set<String>> seen = new HashMap<>();

    WorldArrivalListener(GuabCorePlugin plugin, PlayerPreferencesStore preferences,
                         ActivityService activity) {
        this.plugin = plugin;
        this.preferences = preferences;
        this.activity = activity;
    }

    @EventHandler
    public void onChangedWorld(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        String world = player.getWorld().getName();
        Set<String> visited = seen.computeIfAbsent(player.getUniqueId(), id -> new HashSet<>());
        if (!visited.add(world)) {
            return;
        }
        String configured = plugin.getConfig().getString("hud.areas." + world);
        String activityLabel = activityLabel(player);
        if (!isVenue(world, configured, activityLabel)) {
            return;
        }
        boolean titles = preferences.titles(player.getUniqueId());
        boolean sounds = preferences.sounds(player.getUniqueId());
        if (!titles && !sounds) {
            return;
        }
        String label = HudRules.areaName(activityLabel, null, configured, world);
        GuabFx.arrival(player, label.toUpperCase(Locale.ROOT), NamedTextColor.GOLD,
                Sound.BLOCK_NOTE_BLOCK_CHIME, 1.0f, titles, sounds);
    }

    private String activityLabel(Player player) {
        if (activity == null) {
            return null;
        }
        try {
            return activity.flags(player.getUniqueId()).areaLabel();
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private boolean isVenue(String world, String configured, String activityLabel) {
        if (activityLabel != null && !activityLabel.isBlank()) {
            return true;
        }
        if (configured != null && !configured.isBlank()) {
            return true;
        }
        for (String entry : plugin.getConfig().getStringList("hud.arrival.worlds")) {
            if (entry != null && entry.trim().equalsIgnoreCase(world)) {
                return true;
            }
        }
        return false;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        seen.remove(event.getPlayer().getUniqueId());
    }
}
