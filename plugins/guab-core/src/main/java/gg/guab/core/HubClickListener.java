package gg.guab.core;

import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The single custom-click listener for the core hub. Only {@code guab:hub}
 * belongs here; feature plugins listen for their own keys.
 */
final class HubClickListener implements Listener {

    private static final int WARN_LIMIT = 256;

    private final GuabCorePlugin plugin;
    private final HubService hub;
    private final Set<String> warned = ConcurrentHashMap.newKeySet();

    HubClickListener(GuabCorePlugin plugin, HubService hub) {
        this.plugin = plugin;
        this.hub = hub;
    }

    @EventHandler
    public void onCustomClick(PlayerCustomClickEvent event) {
        // Every core hub key lives under guab; only guab:hub belongs to this
        // listener, feature plugins own their own keys.
        if (!HubService.NAMESPACE.equals(event.getIdentifier().namespace())
                || !HubService.HUB_KEY.equals(event.getIdentifier())) {
            return;
        }
        Player player = player(event);
        if (player == null) {
            return;
        }
        Optional<HubPayload.Data> payload = HubPayload.decode(event.getTag());
        if (payload.isEmpty()) {
            warnOnce("malformed:" + rawTag(event), "Ignored a malformed hub click.");
            return;
        }
        HubPayload.Data data = payload.get();
        if (!Bukkit.isPrimaryThread()) {
            plugin.getServer().getScheduler().runTask(plugin,
                    () -> dispatch(player, data));
            return;
        }
        dispatch(player, data);
    }

    @EventHandler
    public void onPluginDisable(PluginDisableEvent event) {
        hub.unregister(event.getPlugin());
    }

    private void dispatch(Player player, HubPayload.Data data) {
        if (!player.isOnline()) {
            return;
        }
        if (data.action() != null && !data.action().equals("open")) {
            warnOnce("action:" + data.action(),
                    "Ignored a hub click with unknown action '" + data.action() + "'.");
            return;
        }
        Optional<HubTile> tile = hub.tile(player, data.tile());
        if (tile.isEmpty()) {
            warnOnce("tile:" + data.tile(),
                    "Ignored a hub click for unavailable tile '" + data.tile() + "'.");
            return;
        }
        if (!(tile.get().action() instanceof HubAction.Core)) {
            warnOnce("route:" + data.tile(),
                    "Ignored a hub click for feature tile '" + data.tile() + "'.");
            return;
        }
        hub.activate(player, tile.get());
    }

    private Player player(PlayerCustomClickEvent event) {
        return event.getCommonConnection() instanceof PlayerGameConnection connection
                ? connection.getPlayer() : null;
    }

    private void warnOnce(String key, String message) {
        if (warned.size() >= WARN_LIMIT) {
            warned.clear();
        }
        if (warned.add(key)) {
            plugin.getLogger().warning(message);
        }
    }

    private static String rawTag(PlayerCustomClickEvent event) {
        try {
            String raw = event.getTag() == null ? "<none>" : event.getTag().string();
            return raw.length() > 120 ? raw.substring(0, 120) : raw;
        } catch (RuntimeException exception) {
            return "<unreadable>";
        }
    }
}
