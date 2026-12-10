package gg.guab.items;

import gg.guab.core.ActivityService;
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
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.UUID;

/**
 * The feature-owned {@code pub} tile on the native {@code /guab} travel menu.
 *
 * <p>The tile routes through a {@link PlayerCustomClickEvent} with its own
 * {@code guab:} key and an {@code {action:"open"}} payload, so GuabCore never
 * references an items class. It travels to the bar and then runs the player's
 * {@code /shop}: SShop exposes no API, so this is the deliberate third-party
 * command bridge. A live activity blocks the trip so a pit, blackjack hand,
 * cinema show or wedding is never yanked apart.</p>
 */
final class ItemsHub implements Listener {

    static final String PUB_ID = "pub";
    static final Key PUB_KEY = Key.key(HubService.NAMESPACE, PUB_ID);

    private static final String PUB_MODEL = "guab:beer_stella";
    private static final String SHOP_COMMAND = "shop";

    private final GuabItemsPlugin plugin;
    private HubService hub;

    ItemsHub(GuabItemsPlugin plugin) {
        this.plugin = plugin;
    }

    /** Registers the tile and this listener; safe to call once from onEnable. */
    void register() {
        if (hub != null) {
            return;
        }
        HubService service = plugin.getServer().getServicesManager().load(HubService.class);
        if (service == null) {
            plugin.getLogger().info("GuabCore hub service unavailable; pub tile not registered.");
            return;
        }
        try {
            service.register(plugin, pubTile());
        } catch (RuntimeException exception) {
            service.unregister(plugin);
            plugin.getLogger().warning("Could not register the /guab pub tile: "
                    + exception.getMessage());
            return;
        }
        this.hub = service;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    /** Drops the tile; safe to call more than once. */
    void unregister() {
        if (hub == null) {
            return;
        }
        hub.unregister(plugin);
        hub = null;
    }

    private HubTile pubTile() {
        return HubTile.builder(PUB_ID)
                .order(10)
                .icon(player -> icon(PUB_MODEL, ItemsHubText.PUB_LABEL, NamedTextColor.GOLD))
                .label(player -> Component.text(ItemsHubText.PUB_LABEL, NamedTextColor.GOLD))
                .tooltip(player -> Component.text(pubTooltip(player), NamedTextColor.GRAY))
                .visible(player -> true)
                .status(this::pubStatus)
                .action(HubAction.custom(PUB_KEY, ItemsHubPayload.open()))
                .build();
    }

    private String pubTooltip(Player player) {
        PubManager pub = plugin.pub();
        UUID id = player == null ? null : player.getUniqueId();
        int pints = pub == null || id == null ? 0 : pub.pints(id);
        double units = pub == null || id == null ? 0.0 : pub.drunkUnits(id);
        return ItemsHubText.pubTooltip(inPub(player), pints, units);
    }

    private Component pubStatus(Player player) {
        PubManager pub = plugin.pub();
        UUID id = player == null ? null : player.getUniqueId();
        int pints = pub == null || id == null ? 0 : pub.pints(id);
        double units = pub == null || id == null ? 0.0 : pub.drunkUnits(id);
        String status = ItemsHubText.pubStatus(pints, units);
        return Component.text(status, status.equals(ItemsHubText.SOBER)
                ? NamedTextColor.GRAY : NamedTextColor.GREEN);
    }

    private boolean inPub(Player player) {
        PubManager pub = plugin.pub();
        return pub != null && player != null && pub.inPub(player);
    }

    @EventHandler
    public void onCustomClick(PlayerCustomClickEvent event) {
        if (event == null || !PUB_KEY.equals(event.getIdentifier())) {
            return;
        }
        if (!ItemsHubPayload.isOpen(event.getTag())) {
            return;
        }
        Player player = player(event);
        if (player == null || !player.isOnline() || !plugin.isEnabled()) {
            return;
        }
        if (!Bukkit.isPrimaryThread()) {
            plugin.getServer().getScheduler().runTask(plugin, () -> open(player));
            return;
        }
        open(player);
    }

    private void open(Player player) {
        if (!plugin.isEnabled() || player == null || !player.isOnline()) {
            return;
        }
        if (busyElsewhere(player)) {
            player.sendMessage(Component.text(ItemsHubText.BUSY, NamedTextColor.YELLOW));
            return;
        }
        if (ItemsHubText.needsTeleport(inPub(player), pubCentreAvailable())) {
            teleportToPub(player);
        }
        later(player);
    }

    /** The shop must never pull a player out of another live activity. */
    private boolean busyElsewhere(Player player) {
        ActivityService activity = plugin.getServer().getServicesManager()
                .load(ActivityService.class);
        if (activity == null || player == null) {
            return false;
        }
        UUID id = player.getUniqueId();
        for (ActivityService.Activity type : ActivityService.Activity.values()) {
            if (activity.isActive(id, type)) {
                return true;
            }
        }
        return false;
    }

    private boolean pubCentreAvailable() {
        Location centre = plugin.pub() == null ? null : plugin.pub().centre();
        return centre != null && centre.getWorld() != null;
    }

    /** Null-safe travel to the bar; a missing world simply leaves the shop local. */
    private void teleportToPub(Player player) {
        PubManager pub = plugin.pub();
        Location centre = pub == null ? null : pub.centre();
        if (centre == null || centre.getWorld() == null) {
            return;
        }
        if (player.teleport(centre)) {
            player.setFallDistance(0.0f);
        }
    }

    private void later(Player player) {
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!plugin.isEnabled() || !player.isOnline()) {
                return;
            }
            // Deliberate third-party bridge: SShop has no public API, so the
            // tile runs the player's own /shop after the teleport lands.
            if (!player.performCommand(SHOP_COMMAND)) {
                player.sendMessage(Component.text("[Spoons] ", NamedTextColor.GOLD)
                        .append(Component.text("The shop is unavailable right now.",
                                NamedTextColor.RED)));
            }
        });
    }

    private Player player(PlayerCustomClickEvent event) {
        try {
            return event.getCommonConnection() instanceof PlayerGameConnection connection
                    ? connection.getPlayer() : null;
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static ItemStack icon(String modelId, String label, NamedTextColor colour) {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return stack;
        }
        meta.displayName(Component.text(label, colour)
                .decoration(TextDecoration.ITALIC, false));
        NamespacedKey model = NamespacedKey.fromString(modelId);
        if (model != null) {
            meta.setItemModel(model);
        }
        stack.setItemMeta(meta);
        return stack;
    }
}
