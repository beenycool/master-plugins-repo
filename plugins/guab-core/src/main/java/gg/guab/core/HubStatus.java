package gg.guab.core;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Live labels for the hub header: {@code %area%} and safe tile labels. */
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
