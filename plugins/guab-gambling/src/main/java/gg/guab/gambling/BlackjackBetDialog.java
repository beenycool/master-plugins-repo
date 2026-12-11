package gg.guab.gambling;

import gg.guab.core.GuabDialogs;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * The compact bet dialog behind the default right-click on the dealer or seat.
 * Quick stakes sit on the main page; a second page takes an exact bet so the
 * whole 64-bit ledger range stays reachable without cluttering the table.
 */
public final class BlackjackBetDialog {

    private static final String BET_INPUT = "bet";
    private static final Component TABLE_TITLE = Component.text("Blackjack · Table", NamedTextColor.GOLD);
    private static final Component CUSTOM_TITLE = Component.text("Blackjack · Custom bet",
            NamedTextColor.GOLD);
    private static final String RULES = "Blackjack pays 3:2. Dealer stands on 17.";

    private final GuabGamblingPlugin plugin;
    private final Blackjack blackjack;

    public BlackjackBetDialog(GuabGamblingPlugin plugin, Blackjack blackjack) {
        this.plugin = plugin;
        this.blackjack = blackjack;
    }

    public void open(Player player) {
        openMain(player, blackjack.lastBet(player));
    }

    private void openMain(Player player, long preferred) {
        long min = minBet();
        long max = maxBet();
        long balance = blackjack.balance(player);
        if (!usable(player, min, max, balance)) {
            return;
        }
        long bet = BetInput.clamp(preferred, min, max, balance);
        String limit = limit(min, max);

        List<DialogBody> body = List.of(
                GuabDialogs.plain(Component.text(RULES, NamedTextColor.GRAY)),
                GuabDialogs.plain(Component.text("Stake: " + BetInput.format(bet)
                        + " points · balance " + BetInput.format(balance) + " points.",
                        NamedTextColor.WHITE)),
                GuabDialogs.plain(Component.text("Table limits: " + limit + " points.",
                        NamedTextColor.GRAY)));

        ActionButton last = quickBet("Last bet", blackjack.lastBet(player), min, max, balance);
        ActionButton smallest = quickBet("Min", BetInput.floor(min), min, max, balance);
        ActionButton allIn = quickBet("All in", balance, min, max, balance);
        ActionButton deal = GuabDialogs.button(plugin,
                Component.text("Deal", NamedTextColor.GREEN),
                Component.text("Start a hand with " + BetInput.format(bet) + " points.",
                        NamedTextColor.GRAY),
                110, clicker -> deal(clicker, bet));
        ActionButton custom = GuabDialogs.button(plugin,
                Component.text("Custom bet", NamedTextColor.YELLOW),
                Component.text("Type any whole number of points.", NamedTextColor.GRAY),
                110, clicker -> reopenCustom(clicker, bet));

        player.showDialog(GuabDialogs.build(TABLE_TITLE, body,
                List.of(last, smallest, allIn, deal, custom),
                GuabDialogs.closeButton("Walk away"), 2));
    }

    /**
     * The exact-bet page. The text field keeps the full long range and is
     * validated by {@link BetInput#choose} rather than silently clamped, so a
     * typo never stakes a different amount.
     */
    private void openCustom(Player player, long preferred, String exactText) {
        long min = minBet();
        long max = maxBet();
        long balance = blackjack.balance(player);
        if (!usable(player, min, max, balance)) {
            return;
        }
        long bet = BetInput.clamp(preferred, min, max, balance);
        String initial = exactText != null && !exactText.isBlank()
                ? exactText
                : Long.toString(bet);

        List<DialogBody> body = List.of(
                GuabDialogs.plain(Component.text(RULES, NamedTextColor.GRAY)),
                GuabDialogs.plain(Component.text("Stake: " + BetInput.format(bet)
                        + " points · balance " + BetInput.format(balance) + " points.",
                        NamedTextColor.WHITE)),
                GuabDialogs.plain(Component.text("Table limits: " + limit(min, max)
                        + " points. Grouped amounts like 1,000 work too.", NamedTextColor.GRAY)));

        List<DialogInput> inputs = List.of(DialogInput.text(BET_INPUT,
                        Component.text("Bet in points"))
                .width(220)
                // 19 digits plus the six commas of a grouped Long.MAX_VALUE.
                .maxLength(25)
                .initial(initial)
                .build());

        ActionButton deal = GuabDialogs.button(plugin,
                Component.text("Deal", NamedTextColor.GREEN),
                Component.text("Take the stake you typed.", NamedTextColor.GRAY),
                150, (clicker, response) -> customDeal(clicker, preferred,
                        response.getText(BET_INPUT)));
        ActionButton back = GuabDialogs.backButton(plugin,
                Component.text("Back", NamedTextColor.YELLOW),
                clicker -> {
                    if (readyAtTable(clicker)) {
                        openMain(clicker, preferred);
                    }
                });

        player.showDialog(GuabDialogs.build(CUSTOM_TITLE, body, inputs,
                List.of(deal, back), GuabDialogs.closeButton("Walk away"), 2));
    }

    private ActionButton quickBet(String label, long preferred, long min, long max, long balance) {
        long target = BetInput.clamp(preferred, min, max, balance);
        return GuabDialogs.button(plugin,
                Component.text(label, NamedTextColor.GOLD),
                Component.text("Bet " + BetInput.format(target) + " points", NamedTextColor.GRAY),
                110, clicker -> {
                    // Re-check at click time: the dialog can outlive the walk
                    // back to spawn or the player's place at the table.
                    if (readyAtTable(clicker)) {
                        openMain(clicker, target);
                    }
                });
    }

    private void reopenCustom(Player clicker, long preferred) {
        if (readyAtTable(clicker)) {
            openCustom(clicker, preferred, "");
        }
    }

    private void deal(Player clicker, long preferred) {
        if (!readyAtTable(clicker)) {
            return;
        }
        long min = minBet();
        long max = maxBet();
        long balance = blackjack.balance(clicker);
        if (!BetInput.limitsUsable(min, max)) {
            error(clicker, "The table limits are unusable. Tell an admin.");
            return;
        }
        long bet = BetInput.clamp(preferred, min, max, balance);
        if (!blackjack.start(clicker, bet)) {
            // The ledger or config moved while the dialog was open; show the
            // current stake instead of leaving a stale number on screen.
            openMain(clicker, bet);
        }
    }

    private void customDeal(Player clicker, long preferred, String exactText) {
        if (!readyAtTable(clicker)) {
            return;
        }
        long min = minBet();
        long max = maxBet();
        long balance = blackjack.balance(clicker);
        BetInput.Choice choice = BetInput.choose(exactText, min, max, balance);
        if (!choice.valid()) {
            error(clicker, choice.error());
            openCustom(clicker, preferred, exactText);
            return;
        }
        blackjack.start(clicker, choice.bet());
    }

    /** Validate the table limits and the player's floor before opening a page. */
    private boolean usable(Player player, long min, long max, long balance) {
        long floor = BetInput.floor(min);
        if (!BetInput.limitsUsable(min, max)) {
            error(player, "The table limits are unusable. Tell an admin.");
            return false;
        }
        if (balance < floor) {
            error(player, "You need at least " + BetInput.format(floor)
                    + " points to sit down (balance " + BetInput.format(balance) + ").");
            return false;
        }
        return true;
    }

    private String limit(long min, long max) {
        long floor = BetInput.floor(min);
        return max > 0
                ? BetInput.format(floor) + "–" + BetInput.format(max)
                : BetInput.format(floor) + "+";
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
        if (blackjack.hasHand(player)) {
            // A bet dialog can outlive the hand it was opened with; never let a
            // stale Deal reopen the bet builder over a live hand.
            error(player, "Finish this hand first.");
            return false;
        }
        return true;
    }

    private void error(Player player, String message) {
        player.sendMessage(Component.text("[Blackjack] ", NamedTextColor.RED)
                .append(Component.text(message, NamedTextColor.GRAY)));
    }

    private long minBet() {
        return BlackjackRules.minBet(plugin.getConfig().getLong("blackjack.min-bet", 10L));
    }

    private long maxBet() {
        return BlackjackRules.maxBet(
                plugin.getConfig().getLong("blackjack.min-bet", 10L),
                plugin.getConfig().getLong("blackjack.max-bet", -1L));
    }
}
