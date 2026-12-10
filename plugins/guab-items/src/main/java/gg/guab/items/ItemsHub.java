package gg.guab.items;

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

/**
 * The feature-owned {@code pub} and {@code darts} tiles on the native
 * {@code /guab} hub.
 *
 * <p>Each tile routes through a {@link PlayerCustomClickEvent} with its own
 * {@code guab:} key and an {@code {action:"open"}} payload, so GuabCore never
 * references an items class. Clicking a tile opens the same two-step beer menu
 * and dartboard dialog the pub and darts commands already use; the tiles never
 * run commands.</p>
 */
final class ItemsHub implements Listener {

    static final String PUB_ID = "pub";
    static final String DARTS_ID = "darts";

    static final Key PUB_KEY = Key.key(HubService.NAMESPACE, PUB_ID);
    static final Key DARTS_KEY = Key.key(HubService.NAMESPACE, DARTS_ID);

    private static final String PUB_MODEL = "guab:beer_stella";
    private static final String DARTS_MODEL = "guab:dart";

    private final GuabItemsPlugin plugin;
    private HubService hub;

    ItemsHub(GuabItemsPlugin plugin) {
        this.plugin = plugin;
    }

    /** Registers both tiles and this listener; safe to call once from onEnable. */
    void register() {
        if (hub != null) {
            return;
        }
        HubService service = plugin.getServer().getServicesManager().load(HubService.class);
        if (service == null) {
            plugin.getLogger().info(
                    "GuabCore hub service unavailable; pub and darts tiles not registered.");
            return;
        }
        try {
            service.register(plugin, pubTile());
            service.register(plugin, dartsTile());
        } catch (RuntimeException exception) {
            service.unregister(plugin);
            plugin.getLogger().warning("Could not register the /guab pub and darts tiles: "
                    + exception.getMessage());
            return;
        }
        this.hub = service;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    /** Drops both tiles; safe to call more than once. */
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
                .tooltip(player -> Component.text(ItemsHubText.PUB_TOOLTIP, NamedTextColor.GRAY))
                .visible(player -> true)
                .status(this::pubStatus)
                .action(HubAction.custom(PUB_KEY, ItemsHubPayload.open()))
                .build();
    }

    private HubTile dartsTile() {
        return HubTile.builder(DARTS_ID)
                .order(40)
                .icon(player -> icon(DARTS_MODEL, ItemsHubText.DARTS_LABEL, NamedTextColor.YELLOW))
                .label(player -> Component.text(ItemsHubText.DARTS_LABEL, NamedTextColor.YELLOW))
                .tooltip(player -> Component.text(ItemsHubText.dartsTooltip(inLeg(player)),
                        NamedTextColor.GRAY))
                .visible(player -> true)
                .status(this::dartsStatus)
                .action(HubAction.custom(DARTS_KEY, ItemsHubPayload.open()))
                .build();
    }

    private Component pubStatus(Player player) {
        PubManager pub = plugin.pub();
        int pints = pub == null || player == null ? 0 : pub.pints(player.getUniqueId());
        double units = pub == null || player == null
                ? 0.0 : pub.drunkUnits(player.getUniqueId());
        String status = ItemsHubText.pubStatus(pints, units);
        return Component.text(status, status.equals(ItemsHubText.SOBER)
                ? NamedTextColor.GRAY : NamedTextColor.GREEN);
    }

    private Component dartsStatus(Player player) {
        boolean inLeg = inLeg(player);
        return Component.text(ItemsHubText.dartsStatus(inLeg),
                inLeg ? NamedTextColor.GOLD : NamedTextColor.GREEN);
    }

    private boolean inLeg(Player player) {
        DartsManager darts = plugin.darts();
        return darts != null && player != null && darts.isPlaying(player.getUniqueId());
    }

    @EventHandler
    public void onCustomClick(PlayerCustomClickEvent event) {
        if (event == null) {
            return;
        }
        Key key = event.getIdentifier();
        boolean pub;
        if (PUB_KEY.equals(key)) {
            pub = true;
        } else if (DARTS_KEY.equals(key)) {
            pub = false;
        } else {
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
            plugin.getServer().getScheduler().runTask(plugin, () -> open(player, pub));
            return;
        }
        open(player, pub);
    }

    private void open(Player player, boolean pub) {
        if (!plugin.isEnabled() || player == null || !player.isOnline()) {
            return;
        }
        if (pub) {
            BeerMenuDialog menu = plugin.beerMenu();
            if (menu != null) {
                menu.open(player);
            }
            return;
        }
        DartsManager darts = plugin.darts();
        if (darts != null) {
            darts.openMenu(player);
        }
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
