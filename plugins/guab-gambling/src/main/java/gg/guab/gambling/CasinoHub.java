package gg.guab.gambling;

import gg.guab.core.HubAction;
import gg.guab.core.HubService;
import gg.guab.core.HubTile;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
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

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * The casino hub tile and its compact dialog. The tile routes through the
 * {@code guab:casino} custom click, so GuabCore never has to reference gambling
 * classes. Everything here reads the existing config and table state; payouts,
 * leases and the felt table itself are untouched.
 */
final class CasinoHub implements Listener {

    static final Key KEY = Key.key(HubService.NAMESPACE, "casino");
    private static final String CARD_MODEL = "guab:card_as";

    private final GuabGamblingPlugin plugin;
    private HubService hub;

    CasinoHub(GuabGamblingPlugin plugin) {
        this.plugin = plugin;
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
        if (hub == null) {
            return;
        }
        hub.unregister(plugin);
        hub = null;
    }

    private HubTile tile() {
        return HubTile.builder("casino")
                .order(20)
                .icon(icon())
                .label(player -> Component.text(CasinoHubStatus.LABEL, NamedTextColor.GOLD))
                .tooltip(player -> Component.text(
                        "Blackjack, chips and the felt table. Right-click the dealer to sit.",
                        NamedTextColor.GRAY))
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
        if (!Bukkit.isPrimaryThread()) {
            plugin.getServer().getScheduler().runTask(plugin, () -> openDialog(player));
            return;
        }
        openDialog(player);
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

        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.item(icon())
                .description(DialogBody.plainMessage(
                        Component.text("Every chip is a Guab point.", NamedTextColor.GRAY), 160))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());
        body.add(DialogBody.plainMessage(Component.text(
                CasinoHubStatus.dialogStatus(open, hands, dealerPresent),
                open ? NamedTextColor.WHITE : NamedTextColor.GRAY), 300));
        body.add(DialogBody.plainMessage(Component.text(
                "Blackjack pays 3:2. Dealer stands on 17.", NamedTextColor.GRAY), 300));

        List<ActionButton> actions = new ArrayList<>();
        if (atTable) {
            String label = liveHand ? "Resume hand" : "Open bet dialog";
            String tooltip = liveHand
                    ? "Show the felt table for your current hand"
                    : "Choose a stake and deal";
            actions.add(ActionButton.builder(Component.text(label, NamedTextColor.GREEN))
                    .width(150)
                    .tooltip(Component.text(tooltip, NamedTextColor.GRAY))
                    .action(DialogAction.customClick(
                            (DialogResponseView response, Audience audience) -> {
                                if (audience instanceof Player clicker) {
                                    runFor(clicker, () -> activate(clicker));
                                }
                            }, options()))
                    .build());
        } else {
            actions.add(ActionButton.builder(Component.text("Go to the table", NamedTextColor.GOLD))
                    .width(150)
                    .tooltip(Component.text(open
                            ? "Walk into the casino" : "The casino is closed", NamedTextColor.GRAY))
                    .action(DialogAction.customClick(
                            (DialogResponseView response, Audience audience) -> {
                                if (audience instanceof Player clicker) {
                                    runFor(clicker, () -> {
                                        if (!clicker.performCommand("casino")) {
                                            error(clicker, "The casino entrance is unavailable.");
                                        }
                                    });
                                }
                            }, options()))
                    .build());
        }

        ActionButton close = ActionButton.builder(Component.text("Not now", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick(
                        (DialogResponseView response, Audience audience) -> audience.closeDialog(),
                        options()))
                .build();

        Component title = Component.text(CasinoHubStatus.LABEL, NamedTextColor.GOLD);
        DialogBase base = DialogBase.builder(title)
                .externalTitle(title)
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .body(body)
                .build();

        player.showDialog(Dialog.create(factory -> factory.empty()
                .base(base)
                .type(DialogType.multiAction(actions, close, 2))));
    }

    /**
     * Re-checks the table and the hand at click time: a dialog can outlive the
     * hand it was opened with, so the button label alone is never trusted.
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
        Blackjack blackjack = plugin.blackjack();
        if (blackjack != null && blackjack.hasHand(clicker)) {
            openTableView(clicker, blackjack);
            return;
        }
        dealer.open(clicker);
    }

    /** Show a live hand without touching the stake or starting a new bet. */
    private void openTableView(Player player, Blackjack blackjack) {
        BlackjackGui gui = plugin.gui();
        if (gui != null && plugin.getConfig().getBoolean("blackjack.gui.enabled", true)) {
            // Same public entry point as /bj gui: with a live hand it opens
            // the table screen rather than the bet builder.
            gui.open(player);
            return;
        }
        // The chest table is off, so fall back to the dealer's text hand view.
        blackjack.showHand(player);
    }

    /** Run one tick later so the hub dialog closes before the next screen opens. */
    private void runFor(Player player, Runnable action) {
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                action.run();
            }
        });
    }

    private ClickCallback.Options options() {
        return ClickCallback.Options.builder()
                .uses(1)
                .lifetime(Duration.ofMinutes(10))
                .build();
    }

    private void error(Player player, String message) {
        player.sendMessage(Component.text("[Casino] ", NamedTextColor.RED)
                .append(Component.text(message, NamedTextColor.GRAY)));
    }
}
