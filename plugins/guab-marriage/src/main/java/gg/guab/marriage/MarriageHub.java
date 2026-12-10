package gg.guab.marriage;

import gg.guab.core.HubAction;
import gg.guab.core.HubService;
import gg.guab.core.HubTile;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.time.ZoneId;

/**
 * The feature-owned {@code marriage} tile on the native {@code /guab} hub.
 *
 * <p>The tile routes through {@link PlayerCustomClickEvent} with the
 * {@code guab:marriage} key and an {@code {action:"status"}} payload, so
 * GuabCore never references a marriage class. The tile only opens the read-only
 * status dialog; rings and fees keep their existing item-only entry points.</p>
 */
final class MarriageHub implements Listener {

    static final String TILE_ID = "marriage";
    static final Key KEY = Key.key(HubService.NAMESPACE, TILE_ID);

    private final GuabMarriagePlugin plugin;
    private final MarriageService service;
    private HubService hub;

    MarriageHub(GuabMarriagePlugin plugin, MarriageService service) {
        this.plugin = plugin;
        this.service = service;
    }

    void register() {
        HubService hubService = plugin.getServer().getServicesManager().load(HubService.class);
        if (hubService == null) {
            plugin.getLogger().info("GuabCore has no HubService; the /guab marriage tile is unavailable.");
            return;
        }
        this.hub = hubService;
        try {
            hubService.register(plugin, HubTile.builder(TILE_ID)
                    .order(50)
                    .icon(player -> icon())
                    .label(player -> MarriageHubText.label(record(player), player.getUniqueId()))
                    .tooltip(player -> MarriageHubText.tooltip(record(player),
                            System.currentTimeMillis(), ZoneId.systemDefault()))
                    .visible(true)
                    .status(player -> MarriageHubText.status(record(player),
                            System.currentTimeMillis()))
                    .action(HubAction.custom(KEY, MarriageHubPayload.status()))
                    .build());
        } catch (RuntimeException exception) {
            this.hub = null;
            plugin.getLogger().warning("Could not register the /guab marriage tile: "
                    + exception.getMessage());
            return;
        }
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    void unregister() {
        if (hub == null) {
            return;
        }
        hub.unregister(plugin);
        hub = null;
    }

    @EventHandler
    public void onCustomClick(PlayerCustomClickEvent event) {
        if (event == null || !KEY.equals(event.getIdentifier())) {
            return;
        }
        if (!MarriageHubPayload.isStatus(event.getTag())) {
            return;
        }
        Player player = player(event);
        if (player == null || !player.isOnline() || !plugin.isEnabled()) {
            return;
        }
        if (!Bukkit.isPrimaryThread()) {
            plugin.getServer().getScheduler().runTask(plugin, () -> openStatus(player));
            return;
        }
        openStatus(player);
    }

    private void openStatus(Player player) {
        if (!plugin.isEnabled() || player == null || !player.isOnline()) {
            return;
        }
        if (service != null) {
            service.openStatus(player);
        }
    }

    private MarriageRecord record(Player player) {
        if (player == null || plugin.store() == null) {
            return null;
        }
        return plugin.store().find(player.getUniqueId());
    }

    private static Player player(PlayerCustomClickEvent event) {
        try {
            return event.getCommonConnection() instanceof PlayerGameConnection connection
                    ? connection.getPlayer() : null;
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static ItemStack icon() {
        ItemStack stack = new ItemStack(Material.GOLD_NUGGET);
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return stack;
        }
        meta.displayName(Component.text(MarriageHubText.LABEL, NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false));
        NamespacedKey model = NamespacedKey.fromString(MarriageItems.WEDDING_MODEL);
        if (model != null) {
            meta.setItemModel(model);
        }
        stack.setItemMeta(meta);
        return stack;
    }
}
