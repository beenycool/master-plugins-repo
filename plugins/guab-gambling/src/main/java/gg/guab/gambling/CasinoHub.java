package gg.guab.gambling;

import gg.guab.core.ActivityService;
import gg.guab.core.GuabDialogs;
import gg.guab.core.HubAction;
import gg.guab.core.HubService;
import gg.guab.core.HubTile;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * The casino hub tile and its compact dialog. The tile routes through the
 * {@code guab:casino} custom click, so GuabCore never has to reference gambling
 * classes. Clicking it walks the player into the casino and opens the local
 * menu; payouts, leases and the felt table itself are untouched.
 */
final class CasinoHub implements Listener {

    static final Key KEY = Key.key(HubService.NAMESPACE, "casino");
    private static final String CARD_MODEL = "guab:card_as";
    private static final String RULES = "Blackjack pays 3:2. Dealer stands on 17.";
    private static final String TABLE_HINT =
            "The felt table is in the middle of the hall; right-click the dealer or a seat.";

    private final GuabGamblingPlugin plugin;
    private final CasinoCommand casino;
    private HubService hub;

    CasinoHub(GuabGamblingPlugin plugin, CasinoCommand casino) {
        this.plugin = plugin;
        this.casino = casino;
    }

    void register() {
        if (hub != null) {
            return;
        }
        HubService service = plugin.getServer().getServicesManager().load(HubService.class);
        if (service == null) {
            plugin.getLogger().info("GuabCore hub service unavailable; casino tile not registered.");
            return;
        }
        try {
            service.register(plugin, tile());
        } catch (RuntimeException exception) {
            plugin.getLogger().warning("Could not register the /guab casino tile: "
                    + exception.getMessage());
            return;
        }
        this.hub = service;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    void unregister() {
        if (hub != null) {
            hub.unregister(plugin);
            hub = null;
        }
        // Drop the custom-click listener too, so turning hub.tile off on a
        // reload leaves no casino handling behind in the /guab flow.
        HandlerList.unregisterAll(this);
    }

    private HubTile tile() {
        return HubTile.builder("casino")
                .order(20)
                .icon(icon())
                .label(player -> Component.text(CasinoHubStatus.LABEL, NamedTextColor.GOLD))
                .tooltip(player -> Component.text(
                                "Blackjack, chips and the felt table. Click to walk in.",
                                NamedTextColor.GRAY)
                        .append(Component.newline())
                        .append(statusLine()))
                .visible(player -> true)
                .status(player -> statusLine())
                .action(HubAction.custom(KEY, CasinoHubPayload.open()))
                .build();
    }

    private Component statusLine() {
        int hands = plugin.blackjack() == null ? 0 : plugin.blackjack().activeHands();
        BlackjackDealer dealer = plugin.dealer();
        boolean dealerPresent = dealer != null && dealer.origin() != null;
        boolean open = plugin.config().enabled();
        return Component.text(CasinoHubStatus.status(open, hands, dealerPresent),
                open ? NamedTextColor.GREEN : NamedTextColor.GRAY);
    }

    private ItemStack icon() {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text(CasinoHubStatus.LABEL, NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false));
        NamespacedKey model = NamespacedKey.fromString(CARD_MODEL);
        if (model != null) {
            meta.setItemModel(model);
        }
        stack.setItemMeta(meta);
        return stack;
    }

    @EventHandler
    public void onCustomClick(PlayerCustomClickEvent event) {
        if (event == null || !KEY.equals(event.getIdentifier())) {
            return;
        }
        if (!CasinoHubPayload.isOpen(event.getTag())) {
            return;
        }
        Player player = player(event);
        if (player == null || !player.isOnline() || !plugin.isEnabled()) {
            return;
        }
        // A guab:* custom click is client-forgeable, so the tile re-checks the
        // hub permission and death state instead of trusting that it was
        // opened from a real /guab screen.
        if (!mayUseHub(player)) {
            return;
        }
        // The hub dialog's afterAction(CLOSE) runs after this callback, so the
        // teleport/menu is deferred a tick; opening a screen inline would let
        // the closing hub take the new dialog with it.
        plugin.getServer().getScheduler().runTask(plugin, () -> handleTileClick(player));
    }

    /**
     * Teleport first, then open the local menu one tick later. A live hand is
     * never yanked across worlds: the tile opens the menu where the player is
     * and the table button becomes a "find the table" hint instead.
     */
    private void handleTileClick(Player player) {
        if (player == null || !player.isOnline() || !plugin.isEnabled()) {
            return;
        }
        // Re-check after the one-tick defer: permission or life state may have
        // changed while the hub screen was closing.
        if (!mayUseHub(player)) {
            return;
        }
        if (!plugin.config().enabled()) {
            openDialog(player);
            return;
        }
        Blackjack blackjack = plugin.blackjack();
        if (blackjack != null && blackjack.hasHand(player)) {
            openDialog(player);
            return;
        }
        if (plugin.venue().isCasinoWorld(player.getWorld())) {
            openDialog(player);
            return;
        }
        if (busyElsewhere(player)) {
            player.sendMessage(Component.text("[Casino] ", NamedTextColor.GOLD)
                    .append(Component.text("Finish your current game first; the casino can wait.",
                            NamedTextColor.GRAY)));
            return;
        }
        if (casino == null || !casino.enter(player)) {
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && plugin.isEnabled()) {
                openDialog(player);
            }
        });
    }

    /**
     * The tile must not pull a player out of a battle pit, cinema show or
     * wedding. Null-safe so an older core without the service still lets
     * players into the casino.
     */
    private boolean busyElsewhere(Player player) {
        try {
            ActivityService activities = plugin.getServer().getServicesManager()
                    .load(ActivityService.class);
            return activities != null && activities.busyElsewhere(player.getUniqueId(),
                    ActivityService.Activity.CASINO_TABLE);
        } catch (RuntimeException exception) {
            return false;
        }
    }

    /** The tile uses the same permission as {@code /guab} and never moves a corpse. */
    private boolean mayUseHub(Player player) {
        if (!player.hasPermission("guab.menu.use")) {
            player.sendMessage(Component.text("[Casino] ", NamedTextColor.RED)
                    .append(Component.text("You need guab.menu.use to use the menu.",
                            NamedTextColor.GRAY)));
            return false;
        }
        if (player.isDead()) {
            player.sendMessage(Component.text("[Casino] ", NamedTextColor.GOLD)
                    .append(Component.text("Not while you're dead.", NamedTextColor.GRAY)));
            return false;
        }
        return true;
    }

    private Player player(PlayerCustomClickEvent event) {
        return event.getCommonConnection() instanceof PlayerGameConnection connection
                ? connection.getPlayer() : null;
    }

    private void openDialog(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        BlackjackDealer dealer = plugin.dealer();
        Blackjack blackjack = plugin.blackjack();
        boolean open = plugin.config().enabled();
        int hands = blackjack == null ? 0 : blackjack.activeHands();
        boolean dealerPresent = dealer != null && dealer.origin() != null;
        boolean atTable = dealer != null && dealer.isAtTable(player);
        boolean liveHand = blackjack != null && blackjack.hasHand(player);
        boolean hasResult = blackjack != null && blackjack.result(player) != null;

        List<DialogBody> body = new ArrayList<>();
        body.add(GuabDialogs.plain(Component.text(
                CasinoHubStatus.dialogStatus(open, hands, dealerPresent),
                open ? NamedTextColor.WHITE : NamedTextColor.GRAY)));
        body.add(GuabDialogs.plain(Component.text(RULES, NamedTextColor.GRAY)));

        Component title = Component.text(CasinoHubStatus.LABEL, NamedTextColor.GOLD);
        if (!open) {
            player.showDialog(GuabDialogs.notice(title, body,
                    GuabDialogs.closeButton("Close")));
            return;
        }

        List<ActionButton> actions = new ArrayList<>();
        if (atTable) {
            String label = liveHand ? "Resume hand"
                    : hasResult ? "Back to the table" : "Sit at the table";
            String tooltip = liveHand
                    ? "Read your cards at the felt table"
                    : hasResult ? "Deal again or change your bet"
                    : "Pick a stake and deal in";
            actions.add(GuabDialogs.button(plugin,
                    Component.text(label, NamedTextColor.GREEN),
                    Component.text(tooltip, NamedTextColor.GRAY), 150, this::activate));
        } else {
            actions.add(GuabDialogs.button(plugin,
                    Component.text("Find the table", NamedTextColor.GOLD),
                    Component.text("The felt table is in the middle of the hall.", NamedTextColor.GRAY),
                    150, this::hint));
        }

        player.showDialog(GuabDialogs.build(title, body, actions,
                GuabDialogs.closeButton("Close"), 2));
    }

    /**
     * Re-checks the table at click time: a dialog can outlive the hand it was
     * opened with, and a live hand is shown as text while the felt table stays
     * in place.
     */
    private void activate(Player clicker) {
        if (clicker == null || !clicker.isOnline() || !plugin.isEnabled()) {
            return;
        }
        BlackjackDealer dealer = plugin.dealer();
        if (dealer == null || !dealer.isAtTable(clicker)) {
            error(clicker, "Stand at the felt table to play.");
            return;
        }
        dealer.open(clicker);
    }

    private void hint(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        Blackjack blackjack = plugin.blackjack();
        String message = blackjack != null && blackjack.hasHand(player)
                ? "Your hand is still live; use /casino to return to the hall and walk to the felt table."
                : TABLE_HINT;
        player.sendMessage(Component.text("[Casino] ", NamedTextColor.GOLD)
                .append(Component.text(message, NamedTextColor.GRAY)));
    }

    private void error(Player player, String message) {
        player.sendMessage(Component.text("[Casino] ", NamedTextColor.RED)
                .append(Component.text(message, NamedTextColor.GRAY)));
    }
}
