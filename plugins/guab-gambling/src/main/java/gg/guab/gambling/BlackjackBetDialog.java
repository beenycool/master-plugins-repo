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
import java.util.ArrayList;
import java.util.List;

/**
 * The compact bet dialog behind the default right-click on the dealer or seat.
 * A labelled number-range slider, an optional exact text field for stakes above
 * the float slider's ceiling, three quick bets and Deal.
 */
public final class BlackjackBetDialog {

    private static final Component TITLE = Component.text("Blackjack · Table", NamedTextColor.GOLD);
    private static final String SLIDER_INPUT = "bet";
    private static final String EXACT_INPUT = "exact";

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
        open(player, preferred, "");
    }

    private void open(Player player, long preferred, String exactText) {
        long min = minBet();
        long max = maxBet();
        long balance = blackjack.balance(player);
        long floor = BetInput.floor(min);
        if (!BetInput.limitsUsable(min, max)) {
            error(player, "The table limits are unusable. Tell an admin.");
            return;
        }
        if (balance < floor) {
            error(player, "You need at least " + BetInput.format(floor)
                    + " points to sit down (balance " + BetInput.format(balance) + ").");
            return;
        }
        long sliderTop = Math.min(BetInput.SLIDER_CEILING, BetInput.ceiling(max, balance));
        long initial = BetInput.clamp(preferred, min, max, balance);
        boolean sliderAvailable = floor <= BetInput.SLIDER_CEILING;
        String exactInitial = exactText != null && !exactText.isBlank()
                ? exactText
                : (!sliderAvailable || initial > sliderTop ? Long.toString(initial) : "");
        String limit = max > 0
                ? BetInput.format(floor) + "–" + BetInput.format(max)
                : BetInput.format(floor) + "+";

        ActionButton last = quickBet("Last bet", blackjack.lastBet(player), min, max, balance);
        ActionButton smallest = quickBet("Min", floor, min, max, balance);
        ActionButton allIn = quickBet("All in", balance, min, max, balance);

        ActionButton deal = ActionButton.builder(Component.text("Deal", NamedTextColor.GREEN))
                .width(110)
                .tooltip(Component.text("Start the hand at the slider or exact bet", NamedTextColor.GRAY))
                .action(DialogAction.customClick(
                        (DialogResponseView response, Audience audience) -> {
                            if (!(audience instanceof Player clicker)) {
                                return;
                            }
                            Float slider = response.getFloat(SLIDER_INPUT);
                            String exact = response.getText(EXACT_INPUT);
                            // Read the limits and balance again at click time: the
                            // dialog can sit open while the ledger or config moves.
                            long clickMin = minBet();
                            long clickMax = maxBet();
                            long clickBalance = blackjack.balance(clicker);
                            BetInput.Choice choice = BetInput.choose(
                                    exact, slider, clickMin, clickMax, clickBalance);
                            if (!choice.valid()) {
                                error(clicker, choice.error());
                                long fallback = BetInput.fromFloat(slider, clickMin, clickMax, clickBalance);
                                plugin.getServer().getScheduler().runTask(plugin, () -> {
                                    // Keep the table screen close at hand and keep
                                    // the mistyped exact bet so it can be corrected.
                                    if (readyAtTable(clicker)) {
                                        open(clicker, fallback, exact);
                                    }
                                });
                                return;
                            }
                            long bet = choice.bet();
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

        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.item(chipItem())
                .description(DialogBody.plainMessage(
                        Component.text("Every chip is a Guab point.", NamedTextColor.GRAY)))
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());
        body.add(DialogBody.plainMessage(Component.text(
                "Blackjack pays 3:2. Dealer stands on 17.", NamedTextColor.GRAY), 260));
        body.add(DialogBody.plainMessage(Component.text(
                "Bet " + limit + " points · balance " + BetInput.format(balance) + " points.",
                NamedTextColor.WHITE), 260));
        if (!sliderAvailable) {
            body.add(DialogBody.plainMessage(Component.text(
                    "The minimum is above the slider limit — type the exact bet.",
                    NamedTextColor.YELLOW), 260));
        } else if (BetInput.ceiling(max, balance) > BetInput.SLIDER_CEILING) {
            body.add(DialogBody.plainMessage(Component.text(
                    "The slider stops at " + BetInput.format(BetInput.SLIDER_CEILING)
                            + " — type a bigger exact bet below.",
                    NamedTextColor.GRAY), 260));
        }
        body.add(DialogBody.plainMessage(Component.text(
                "An exact bet overrides the slider. Leave it blank to use the slider.",
                NamedTextColor.DARK_GRAY), 260));

        List<DialogInput> inputs = new ArrayList<>();
        if (sliderAvailable) {
            inputs.add(DialogInput.numberRange(SLIDER_INPUT, Component.text("Bet"), (float) floor,
                            BetInput.sliderMax(min, max, balance))
                    .width(220)
                    .initial(BetInput.initial(preferred, min, max, balance))
                    .step(1.0f)
                    // The first %s is the label, the second is the value.
                    .labelFormat("%s: %s points")
                    .build());
        }
        inputs.add(DialogInput.text(EXACT_INPUT, Component.text("Exact bet (optional)"))
                .width(220)
                // 19 digits plus the six commas of a grouped Long.MAX_VALUE.
                .maxLength(25)
                .initial(exactInitial)
                .build());

        DialogBase base = DialogBase.builder(TITLE)
                .externalTitle(Component.text("Blackjack", NamedTextColor.GOLD))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .body(body)
                .inputs(inputs)
                .build();

        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(base)
                .type(DialogType.multiAction(List.of(last, smallest, allIn, deal), close, 2)));
        player.showDialog(dialog);
    }

    private ActionButton quickBet(String label, long preferred, long min, long max, long balance) {
        long target = BetInput.clamp(preferred, min, max, balance);
        return ActionButton.builder(Component.text(label, NamedTextColor.GOLD))
                .width(110)
                .tooltip(Component.text("Bet " + BetInput.format(target) + " points", NamedTextColor.GRAY))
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
            error(player, "Sit at the blackjack table in the casino to play.");
            return false;
        }
        if (!blackjack.canStartAtTable(player)) {
            error(player, "Finish what you are doing first.");
            return false;
        }
        return true;
    }

    private void error(Player player, String message) {
        player.sendMessage(Component.text("[Blackjack] ", NamedTextColor.RED)
                .append(Component.text(message, NamedTextColor.GRAY)));
    }

    private long minBet() {
        return Math.max(1L, plugin.getConfig().getLong("blackjack.min-bet", 10L));
    }

    private long maxBet() {
        return plugin.getConfig().getLong("blackjack.max-bet", -1L);
    }
}
