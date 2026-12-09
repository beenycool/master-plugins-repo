package gg.guab.gambling;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.time.Duration;
import java.util.List;

/**
 * The compact bet dialog behind the default right-click on the dealer or seat.
 * No chest filler: a single number-range slider, three quick bets and Deal.
 */
public final class BlackjackBetDialog {

    private static final Component TITLE = Component.text("Blackjack · Table", NamedTextColor.GOLD);

    private final GuabGamblingPlugin plugin;
    private final Blackjack blackjack;

    public BlackjackBetDialog(GuabGamblingPlugin plugin, Blackjack blackjack) {
        this.plugin = plugin;
        this.blackjack = blackjack;
    }

    public void open(Player player) {
        open(player, blackjack.lastBet(player));
    }

    private void open(Player player, long preferred) {
        long min = minBet();
        long max = maxBet();
        long balance = blackjack.balance(player);
        if (!BetInput.canBet(min, max, balance)) {
            player.sendMessage(Component.text("[Blackjack] ", NamedTextColor.RED)
                    .append(Component.text("You need at least " + min + " points to sit down.",
                            NamedTextColor.GRAY)));
            return;
        }
        String limit = max > 0 ? min + "–" + max : min + "+";

        ActionButton last = quickBet("Last bet", blackjack.lastBet(player), min, max, balance);
        ActionButton floor = quickBet("Min", min, min, max, balance);
        ActionButton allIn = quickBet("All in", balance, min, max, balance);

        ActionButton deal = ActionButton.builder(Component.text("Deal", NamedTextColor.GREEN))
                .width(110)
                .tooltip(Component.text("Start the hand at the slider amount", NamedTextColor.GRAY))
                .action(DialogAction.customClick(
                        (DialogResponseView response, Audience audience) -> {
                            if (!(audience instanceof Player clicker)) {
                                return;
                            }
                            long bet = BetInput.fromFloat(response.getFloat("bet"), min, max, balance);
                            plugin.getServer().getScheduler().runTask(plugin, () -> {
                                // The dialog can outlive the walk back to spawn:
                                // re-check the table before taking the stake.
                                if (!readyAtTable(clicker)) {
                                    return;
                                }
                                blackjack.start(clicker, bet);
                            });
                        },
                        options()))
                .build();

        ActionButton close = ActionButton.builder(Component.text("Walk away", NamedTextColor.GRAY))
                .width(110)
                .action(DialogAction.customClick(
                        (DialogResponseView response, Audience audience) -> audience.closeDialog(),
                        options()))
                .build();

        DialogBase base = DialogBase.builder(TITLE)
                .externalTitle(Component.text("Blackjack", NamedTextColor.GOLD))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .body(List.of(
                        DialogBody.item(chipItem())
                                .description(DialogBody.plainMessage(
                                        Component.text("Every chip is a Guab point.", NamedTextColor.GRAY)))
                                .showTooltip(false)
                                .width(20)
                                .height(20)
                                .build(),
                        DialogBody.plainMessage(Component.text(
                                "Blackjack pays 3:2. Dealer stands on 17.", NamedTextColor.GRAY), 260),
                        DialogBody.plainMessage(Component.text(
                                "Bet " + limit + " · balance " + balance + " points.",
                                NamedTextColor.WHITE), 260)))
                .inputs(List.of(
                        DialogInput.numberRange("bet", Component.text("Your bet"), (float) min,
                                        BetInput.sliderMax(min, max, balance))
                                .width(220)
                                .initial(BetInput.initial(preferred, min, max, balance))
                                .step(1.0f)
                                .labelFormat("Bet: %s")
                                .build()))
                .build();

        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(base)
                .type(DialogType.multiAction(List.of(last, floor, allIn, deal), close, 2)));
        player.showDialog(dialog);
    }

    private ActionButton quickBet(String label, long preferred, long min, long max, long balance) {
        long target = Math.min(BetInput.SLIDER_CEILING,
                BetInput.clamp(preferred, min, max, balance));
        return ActionButton.builder(Component.text(label, NamedTextColor.GOLD))
                .width(110)
                .tooltip(Component.text("Bet " + target + " points", NamedTextColor.GRAY))
                .action(DialogAction.customClick(
                        (DialogResponseView response, Audience audience) -> {
                            if (audience instanceof Player clicker) {
                                plugin.getServer().getScheduler().runTask(plugin, () -> {
                                    // Never reopen the bet screen for an offline
                                    // player or one who left the table.
                                    if (readyAtTable(clicker)) {
                                        open(clicker, target);
                                    }
                                });
                            }
                        },
                        options()))
                .build();
    }

    private ItemStack chipItem() {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text("Chips", NamedTextColor.GOLD));
        NamespacedKey model = NamespacedKey.fromString("guab:chip_500");
        if (model != null) {
            meta.setItemModel(model);
        }
        stack.setItemMeta(meta);
        return stack;
    }

    private ClickCallback.Options options() {
        return ClickCallback.Options.builder()
                .uses(1)
                .lifetime(Duration.ofMinutes(10))
                .build();
    }

    /**
     * Re-checks the table one tick after a dialog action, before reopening a
     * screen or charging a stake. The dialog can stay clickable after the
     * player has walked away, changed world or been claimed by another
     * activity, so the action alone is never trusted.
     */
    private boolean readyAtTable(Player player) {
        if (player == null || !player.isOnline()) {
            return false;
        }
        if (!blackjack.atTable(player)) {
            player.sendMessage(Component.text("[Blackjack] ", NamedTextColor.RED)
                    .append(Component.text("Sit at the blackjack table in the casino to play.",
                            NamedTextColor.GRAY)));
            return false;
        }
        if (!blackjack.canStartAtTable(player)) {
            player.sendMessage(Component.text("[Blackjack] ", NamedTextColor.RED)
                    .append(Component.text("Finish what you are doing first.", NamedTextColor.GRAY)));
            return false;
        }
        return true;
    }

    private long minBet() {
        return Math.max(1L, plugin.getConfig().getLong("blackjack.min-bet", 10L));
    }

    private long maxBet() {
        return plugin.getConfig().getLong("blackjack.max-bet", -1L);
    }
}
