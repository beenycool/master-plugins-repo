package gg.guab.gambling;

import gg.guab.core.GuabDialogs;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * The action screen at the felt table: a live hand's Hit/Stand/Double choices,
 * or the last result with Deal again/Change bet. The dialog owns the buttons;
 * the hotbar keys and {@code /bj} commands stay as shortcuts.
 */
public final class BlackjackActionDialog {

    /** Which page a right-click should open. */
    enum Screen {
        LIVE, RESULT, BET
    }

    /**
     * The buttons a page shows. Pure data so the visibility rules can be
     * unit-tested without a running server.
     */
    record Decision(Screen screen, boolean hit, boolean stand, boolean doubleDown,
                    boolean dealAgain, boolean changeBet) {
    }

    private static final Component LIVE_TITLE = Component.text("Blackjack · Your hand",
            NamedTextColor.GOLD);
    private static final Component RESULT_TITLE = Component.text("Blackjack · Result",
            NamedTextColor.GOLD);

    private final GuabGamblingPlugin plugin;
    private final Blackjack blackjack;
    private final BlackjackBetDialog betDialog;

    public BlackjackActionDialog(GuabGamblingPlugin plugin, Blackjack blackjack,
                                 BlackjackBetDialog betDialog) {
        this.plugin = plugin;
        this.blackjack = blackjack;
        this.betDialog = betDialog;
    }

    /**
     * Decide which screen to show and which actions belong on it. A live hand
     * always offers Hit and Stand; Double only while the stake can be doubled
     * and the dealer is not already revealing.
     */
    static Decision decide(boolean hasHand, boolean canDouble, boolean revealing, boolean hasResult) {
        if (hasHand) {
            boolean actionable = !revealing;
            return new Decision(Screen.LIVE, actionable, actionable,
                    actionable && canDouble, false, false);
        }
        if (hasResult) {
            return new Decision(Screen.RESULT, false, false, false, true, true);
        }
        return new Decision(Screen.BET, false, false, false, false, false);
    }

    /** Open the screen that fits the player's current hand, on the main thread. */
    public void open(Player player) {
        if (player == null) {
            return;
        }
        if (!Bukkit.isPrimaryThread()) {
            Bukkit.getScheduler().runTask(plugin, () -> open(player));
            return;
        }
        if (!player.isOnline()) {
            return;
        }
        if (blackjack.hasHand(player)) {
            openLive(player);
            return;
        }
        Blackjack.Result result = blackjack.result(player);
        if (result != null) {
            openResult(player, result);
            return;
        }
        betDialog.open(player);
    }

    private void openLive(Player player) {
        Blackjack.View view = blackjack.view(player);
        if (view == null) {
            // The hand settled between the click and this screen; show the
            // result or the bet page instead of a dead hand.
            open(player);
            return;
        }
        Decision decision = decide(true, view.canDouble(), view.revealing(), false);
        boolean bust = view.playerTotal() > 21;
        boolean hidden = view.dealer().stream().anyMatch(Blackjack.CardView::hidden);

        List<DialogBody> body = new ArrayList<>();
        body.add(GuabDialogs.plain(Component.text("You: " + view.playerTotal()
                        + (bust ? " (bust)" : ""),
                bust ? NamedTextColor.RED : NamedTextColor.WHITE)));
        body.add(GuabDialogs.plain(Component.text("Dealer shows: " + view.dealerTotal()
                + (hidden ? " + ?" : ""), NamedTextColor.GOLD)));
        body.add(GuabDialogs.plain(Component.text("Stake: " + BetInput.format(view.bet())
                + " points.", NamedTextColor.WHITE)));
        if (view.revealing()) {
            body.add(GuabDialogs.plain(Component.text("The dealer is turning the cards over.",
                    NamedTextColor.GRAY)));
        } else {
            long seconds = secondsLeft(view.expiresAt(), System.currentTimeMillis());
            if (seconds > 0) {
                body.add(GuabDialogs.plain(Component.text("Time left: " + seconds + "s.",
                        NamedTextColor.GRAY)));
            }
        }

        if (!decision.hit() && !decision.stand()) {
            // The dealer is revealing or the hand is settling; buttons would be
            // dead, so show the state as a read-only notice.
            player.showDialog(GuabDialogs.notice(LIVE_TITLE, body,
                    GuabDialogs.closeButton("Close")));
            return;
        }

        List<ActionButton> actions = new ArrayList<>();
        actions.add(GuabDialogs.button(plugin,
                Component.text("Hit", NamedTextColor.GREEN),
                Component.text("Take another card.", NamedTextColor.GRAY),
                100, this::hit));
        actions.add(GuabDialogs.button(plugin,
                Component.text("Stand", NamedTextColor.YELLOW),
                Component.text("Hold your total.", NamedTextColor.GRAY),
                100, this::stand));
        if (decision.doubleDown()) {
            actions.add(GuabDialogs.button(plugin,
                    Component.text("Double", NamedTextColor.AQUA),
                    Component.text("Double the stake for one more card.", NamedTextColor.GRAY),
                    100, this::doubleDown));
        }
        int columns = actions.size() > 2 ? 3 : 2;
        player.showDialog(GuabDialogs.build(LIVE_TITLE, body, actions,
                GuabDialogs.closeButton("Close"), columns));
    }

    private void openResult(Player player, Blackjack.Result result) {
        List<DialogBody> body = new ArrayList<>();
        if (result.message() != null && !result.message().isBlank()) {
            body.add(GuabDialogs.plain(LegacyComponentSerializer.legacyAmpersand()
                    .deserialize(result.message())));
        } else {
            body.add(GuabDialogs.plain(Component.text(result.outcome(), NamedTextColor.WHITE)));
        }
        body.add(GuabDialogs.plain(Component.text("Dealer " + cards(result.dealerCards())
                + " (" + result.dealerTotal() + ") · you " + cards(result.playerCards())
                + " (" + result.playerTotal() + ").", NamedTextColor.GRAY)));
        long net = result.payout() - result.bet();
        NamedTextColor netColour = net > 0 ? NamedTextColor.GREEN
                : net < 0 ? NamedTextColor.RED : NamedTextColor.GRAY;
        body.add(GuabDialogs.plain(Component.text("Stake " + BetInput.format(result.bet())
                        + " · returned " + BetInput.format(result.payout())
                        + " (" + signed(net) + ").", netColour)));

        // Repeat the base stake, not a doubled hand's total. A doubled stake can
        // exceed blackjack.max-bet, and the hotbar 9 / /bj again shortcuts both
        // repeat the base bet, so the dialog must match them.
        long againBet = blackjack.lastBet(player);
        ActionButton again = GuabDialogs.button(plugin,
                Component.text("Deal again", NamedTextColor.GREEN),
                Component.text("Same stake, fresh hand: " + BetInput.format(againBet)
                        + " points.", NamedTextColor.GRAY),
                140, this::dealAgain);
        ActionButton change = GuabDialogs.button(plugin,
                Component.text("Change bet", NamedTextColor.YELLOW),
                Component.text("Pick a different stake.", NamedTextColor.GRAY),
                140, this::changeBet);
        player.showDialog(GuabDialogs.build(RESULT_TITLE, body,
                List.of(again, change), GuabDialogs.closeButton("Close"), 2));
    }

    private void hit(Player player) {
        Blackjack.View view = liveView(player);
        if (view == null || view.revealing()) {
            return;
        }
        chipSound(player);
        blackjack.hit(player);
        reopenWhenLive(player);
    }

    private void stand(Player player) {
        Blackjack.View view = liveView(player);
        if (view == null || view.revealing()) {
            return;
        }
        chipSound(player);
        blackjack.stand(player);
        reopenWhenLive(player);
    }

    private void doubleDown(Player player) {
        Blackjack.View view = liveView(player);
        if (view == null) {
            return;
        }
        if (view.revealing() || !view.canDouble()) {
            error(player, "Double is only available on your first two cards.");
            return;
        }
        chipSound(player);
        blackjack.doubleDown(player);
        reopenWhenLive(player);
    }

    /**
     * Re-checks every live-hand action after the dialog has closed. The screen
     * can outlive the hand, a walk back to spawn or a world change, so the
     * click alone is never trusted.
     */
    private Blackjack.View liveView(Player player) {
        if (player == null || !player.isOnline() || !blackjack.hasHand(player)) {
            // The hand settled between the click and this callback; close
            // silently rather than scolding a screen that no longer applies.
            return null;
        }
        // The same gate the /bj hit, /bj stand and /bj double commands use:
        // table, world, death, permission, blackjack.enabled and a live hand.
        if (!blackjack.readyForAction(player)) {
            return null;
        }
        return blackjack.view(player);
    }

    /**
     * The hand keeps drawing, standing or doubling on the main thread, then one
     * tick later the dialog reopens only while the hand is still actionable. A
     * settling or revealing hand just closes and lets the felt table finish.
     */
    private void reopenWhenLive(Player player) {
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (player == null || !player.isOnline()) {
                return;
            }
            if (!blackjack.hasHand(player) || !blackjack.canStartAtTable(player)) {
                return;
            }
            Blackjack.View view = blackjack.view(player);
            if (view == null || view.revealing()) {
                return;
            }
            openLive(player);
        });
    }

    private void dealAgain(Player player) {
        if (player == null || !player.isOnline() || blackjack.hasHand(player)) {
            return;
        }
        if (!blackjack.canStartAtTable(player)) {
            error(player, "Sit at the blackjack table in the casino to play.");
            return;
        }
        if (blackjack.result(player) == null) {
            open(player);
            return;
        }
        if (!blackjack.start(player, blackjack.lastBet(player))) {
            // The ledger or config moved while the dialog was open; show the
            // stored result again so Change bet stays one click away.
            open(player);
            return;
        }
        reopenWhenLive(player);
    }

    private void changeBet(Player player) {
        if (player == null || !player.isOnline() || blackjack.hasHand(player)) {
            return;
        }
        if (!blackjack.canStartAtTable(player)) {
            error(player, "Sit at the blackjack table in the casino to play.");
            return;
        }
        blackjack.clearResult(player);
        betDialog.open(player);
    }

    private void chipSound(Player player) {
        player.playSound(player.getLocation(), "guab:chip_click",
                SoundCategory.PLAYERS, 0.45f, 1.1f);
    }

    private void error(Player player, String message) {
        player.sendMessage(Component.text("[Blackjack] ", NamedTextColor.RED)
                .append(Component.text(message, NamedTextColor.GRAY)));
    }

    /** Whole seconds left on the action clock, or zero when there is no clock. */
    static long secondsLeft(long expiresAt, long now) {
        if (expiresAt <= 0L) {
            return 0L;
        }
        long remaining = expiresAt - now;
        if (remaining <= 0L) {
            return 0L;
        }
        return remaining / 1000L + (remaining % 1000L == 0L ? 0L : 1L);
    }

    private static String signed(long net) {
        return net > 0 ? "+" + BetInput.format(net) : BetInput.format(net);
    }

    /** The final hand as text, because settling clears the felt displays. */
    private static String cards(List<Blackjack.CardView> cards) {
        StringBuilder out = new StringBuilder();
        for (Blackjack.CardView card : cards) {
            if (out.length() > 0) {
                out.append(' ');
            }
            out.append(card.hidden() ? "??" : card.label());
        }
        return out.toString();
    }
}
