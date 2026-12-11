package gg.guab.core;

import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;

import java.util.Optional;

/**
 * The single custom-click listener for the core hub. Only {@code guab:hub}
 * belongs here; feature plugins listen for their own keys.
 */
final class HubClickListener implements Listener {

    private final GuabCorePlugin plugin;
    private final HubService hub;
    private final PlayerWarningLimiter warnings = new PlayerWarningLimiter();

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
        // Paper fires this event for any client-sent guab:* click, so the
        // permission is re-checked here as well as in HubService.activate.
        if (!player.hasPermission(HubService.PERMISSION)) {
            warn(player, "Ignored a hub click for " + player.getUniqueId()
                    + " without " + HubService.PERMISSION + ".");
            return;
        }
        Optional<HubPayload.Data> payload = HubPayload.decode(event.getTag());
        if (payload.isEmpty()) {
            warn(player, "Ignored a malformed hub click.");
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
        if (!player.hasPermission(HubService.PERMISSION)) {
            warn(player, "Ignored a hub click for " + player.getUniqueId()
                    + " without " + HubService.PERMISSION + ".");
            return;
        }
        if (data.action() != null && !data.action().equals("open")) {
            warn(player, "Ignored a hub click with unknown action '" + data.action() + "'.");
            return;
        }
        Optional<HubTile> tile = hub.tile(player, data.tile());
        if (tile.isEmpty()) {
            warn(player, "Ignored a hub click for unavailable tile '" + data.tile() + "'.");
            return;
        }
        if (!(tile.get().action() instanceof HubAction.Core)) {
            warn(player, "Ignored a hub click for feature tile '" + data.tile() + "'.");
            return;
        }
        hub.activate(player, tile.get());
    }

    private Player player(PlayerCustomClickEvent event) {
        return event.getCommonConnection() instanceof PlayerGameConnection connection
                ? connection.getPlayer() : null;
    }

    /**
     * One WARNING per player per minute; repeats go to FINE so a forged-click
     * loop cannot flood the server log.
     */
    private void warn(Player player, String message) {
        if (warnings.shouldWarn(player.getUniqueId(), System.currentTimeMillis())) {
            plugin.getLogger().warning(message);
        } else {
            plugin.getLogger().fine(message);
        }
    }
}
