package gg.guab.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Live labels for the hub header: {@code %area%} and prefixed tile states. */
final class HubStatus {

    private HubStatus() {
    }

    static String area(Plugin plugin, ActivityService activity, Player player) {
        if (player == null) {
            return "Guab";
        }
        String activityLabel = null;
        if (activity != null) {
            ActivityService.ActivityFlags flags = activity.flags(player.getUniqueId());
            activityLabel = flags.areaLabel();
        }
        String providerLabel = providerArea(plugin, player);
        String configured = plugin == null ? null
                : plugin.getConfig().getString("hud.areas." + player.getWorld().getName());
        String fallback = plugin == null ? "Guab"
                : plugin.getConfig().getString("hud.area.default", "Guab");
        return HudRules.areaName(activityLabel, providerLabel, configured, fallback);
    }

    static Component status(HubTile tile, Player player) {
        if (tile == null || player == null) {
            return null;
        }
        try {
            return tile.status(player);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    /** A tile's display label, falling back to its id when the supplier breaks. */
    static Component label(HubTile tile, Player player) {
        if (tile == null) {
            return Component.empty();
        }
        try {
            Component label = tile.label(player);
            if (label != null && !label.equals(Component.empty())) {
                return label;
            }
        } catch (RuntimeException exception) {
            // Fall through to the stable id.
        }
        return Component.text(tile.id());
    }

    /**
     * One prefixed live-state entry, e.g. {@code Darts: In a leg}. Returns
     * {@code null} when the tile has nothing to say.
     */
    static Component liveState(HubTile tile, Player player) {
        Component status = status(tile, player);
        if (status == null || status.equals(Component.empty())) {
            return null;
        }
        return Component.text()
                .append(label(tile, player))
                .append(Component.text(": ", NamedTextColor.DARK_GRAY))
                .append(status)
                .build();
    }

    /**
     * Every non-empty tile status, prefixed with its tile label. The hub shows
     * all of them (not just the first two) so Pub, Casino, Creeper, Darts and
     * Marriage all report their live state.
     */
    static List<Component> liveStates(List<HubTile> tiles, Player player) {
        List<Component> states = new ArrayList<>();
        if (tiles == null) {
            return states;
        }
        for (HubTile tile : tiles) {
            Component state = liveState(tile, player);
            if (state != null) {
                states.add(state);
            }
        }
        return states;
    }

    private static String providerArea(Plugin plugin, Player player) {
        if (plugin == null) {
            return null;
        }
        List<HudContextService> providers = new ArrayList<>();
        for (var registration : plugin.getServer().getServicesManager()
                .getRegistrations(HudContextService.class)) {
            try {
                providers.add(registration.getProvider());
            } catch (RuntimeException ignored) {
                // A broken registration should not stop the hub from opening.
            }
        }
        providers.sort(Comparator.comparingInt(HubStatus::priority).reversed());
        for (HudContextService provider : providers) {
            try {
                String area = provider.area(player);
                if (area != null && !area.isBlank()) {
                    return area.trim();
                }
            } catch (RuntimeException ignored) {
                // Try the next provider.
            }
        }
        return null;
    }

    private static int priority(HudContextService provider) {
        try {
            return provider.priority();
        } catch (RuntimeException exception) {
            return Integer.MIN_VALUE;
        }
    }
}
