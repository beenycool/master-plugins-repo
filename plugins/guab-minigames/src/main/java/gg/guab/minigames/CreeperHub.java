package gg.guab.minigames;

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
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * The feature-owned {@code creeper} tile on the native {@code /guab} hub.
 *
 * <p>The tile routes through {@link PlayerCustomClickEvent} with the
 * {@code guab:creeper} key, so GuabCore never references a minigames class.
 * Joining and leaving reuse {@link BattlePit#join(Player)} and
 * {@link BattlePit#leave(Player)}; the arena, kit, fuse and command surface
 * stay untouched.</p>
 */
final class CreeperHub implements Listener {

    static final String TILE_ID = "creeper";
    static final Key KEY = Key.key(HubService.NAMESPACE, TILE_ID);

    private final GuabMinigamesPlugin plugin;
    private HubService hub;

    CreeperHub(GuabMinigamesPlugin plugin) {
        this.plugin = plugin;
    }

    void register() {
        if (hub != null) {
            return;
        }
        HubService service = plugin.getServer().getServicesManager().load(HubService.class);
        if (service == null) {
            plugin.getLogger().info("GuabCore has no HubService; the /guab creeper tile is unavailable.");
            return;
        }
        try {
            service.register(plugin, tile());
        } catch (RuntimeException exception) {
            plugin.getLogger().warning("Could not register the /guab creeper tile: "
                    + exception.getMessage());
            return;
        }
        this.hub = service;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    void unregister() {
        if (hub == null) {
            return;
        }
        hub.unregister(plugin);
        hub = null;
    }

    private HubTile tile() {
        return HubTile.builder(TILE_ID)
                .order(30)
                .icon(player -> icon())
                .label(player -> {
                    boolean inPit = inPit(player);
                    return Component.text(CreeperHubStatus.labelText(inPit),
                            inPit ? NamedTextColor.RED : NamedTextColor.GREEN);
                })
                .tooltip(player -> Component.text(
                                CreeperHubStatus.tooltipText(inPit(player)), NamedTextColor.GRAY)
                        .append(Component.newline())
                        .append(statusLine()))
                .visible(true)
                .status(player -> statusLine())
                .action(HubAction.custom(KEY, CreeperHubPayload.join()))
                .build();
    }

    private Component statusLine() {
        boolean open = plugin.getConfig().getBoolean("battlepit.enabled", true);
        BattlePit pit = plugin.pit();
        int fighters = pit == null ? 0 : pit.fighterCount();
        CreeperArena arena = plugin.creeperArena();
        String biome = arena == null ? null : arena.centerBiomeName();
        double centreX = arena == null ? Double.NaN : arena.centerX();
        double centreZ = arena == null ? Double.NaN : arena.centerZ();
        return Component.text(CreeperHubStatus.status(open, fighters, biome, centreX, centreZ),
                open ? NamedTextColor.GREEN : NamedTextColor.GRAY);
    }

    private boolean inPit(Player player) {
        BattlePit pit = plugin.pit();
        return pit != null && (pit.inPit(player) || pit.isWatching(player));
    }

    private static ItemStack icon() {
        ItemStack stack = new ItemStack(Material.CREEPER_SPAWN_EGG);
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return stack;
        }
        meta.displayName(Component.text(CreeperHubStatus.LABEL, NamedTextColor.GREEN)
                .decoration(TextDecoration.ITALIC, false));
        stack.setItemMeta(meta);
        return stack;
    }

    @EventHandler
    public void onCustomClick(PlayerCustomClickEvent event) {
        if (event == null || !KEY.equals(event.getIdentifier())) {
            return;
        }
        String action = CreeperHubPayload.action(event.getTag());
        if (action == null) {
            return;
        }
        Player player = player(event);
        if (player == null || !player.isOnline() || !plugin.isEnabled()) {
            return;
        }
        if (!Bukkit.isPrimaryThread()) {
            plugin.getServer().getScheduler().runTask(plugin, () -> handle(player, action));
            return;
        }
        handle(player, action);
    }

    private void handle(Player player, String action) {
        if (player == null || !player.isOnline() || !plugin.isEnabled()) {
            return;
        }
        BattlePit pit = plugin.pit();
        if (pit == null) {
            return;
        }
        if (CreeperHubPayload.LEAVE.equals(action)) {
            pit.leave(player);
            return;
        }
        // The button payload is static, so the live state decides whether this
        // is the first join or the click that leaves an active session.
        if (inPit(player)) {
            pit.leave(player);
            return;
        }
        pit.join(player);
    }

    private static Player player(PlayerCustomClickEvent event) {
        try {
            return event.getCommonConnection() instanceof PlayerGameConnection connection
                    ? connection.getPlayer() : null;
        } catch (RuntimeException exception) {
            return null;
        }
    }
}
