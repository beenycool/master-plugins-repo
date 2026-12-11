package gg.guab.gambling;

import gg.guab.core.HudChannel;
import gg.guab.core.PointsService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * The blackjack table. Hands are settled against the Guab points ledger, so the
 * casino's Vault balance and the blackjack table always agree. The compact
 * dialog and the chat commands stay available, while the physical felt table
 * draws the live hand.
 */
public final class Blackjack implements Listener {

    private static final int HISTORY_LIMIT = 5;
    private static final long RESULT_TTL_MILLIS = 5 * 60_000L;

    /**
     * A card as the UI should draw it. Hidden cards are the dealer's hole card;
     * {@code value} is the pip value used for the item stack amount (1 for an
     * ace, 10 for face cards).
     */
    public record CardView(String label, boolean red, boolean hidden, int value) {
    }

    /** A read-only snapshot of an active hand for the inventory UI. */
    public record View(List<CardView> dealer, List<CardView> player, int dealerTotal,
                       int playerTotal, long bet, boolean canDouble, long expiresAt,
                       boolean revealing) {
    }

    /** The final state of a hand, kept briefly so the UI can show the result screen. */
    public record Result(String outcome, long bet, long payout, int playerTotal, int dealerTotal,
                         List<CardView> dealerCards, List<CardView> playerCards,
                         String message, long at) {
    }

    /** Called on the main thread whenever the visible table state changes. */
    public interface ViewListener {
        void onViewChanged(Player player);
    }

    private static final String[] RANKS = {"A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K"};

    private static final String[] GREETINGS = {
            "Evening. The house is only slightly rigged.",
            "Take a seat. The carpet has seen worse.",
            "Cards are fresh. The odds are not.",
            "Table's open. Luck is optional.",
            "No rush. We have all night and your points."
    };

    private static final String[] HITS = {
            "Another one.",
            "Bold.",
            "Card.",
            "That's how it goes.",
            "The house thanks you."
    };

    private static final String[] BUSTS = {
            "Over. The house will take those.",
            "Bust. Happens to the optimistic.",
            "Too many. Next time, perhaps less.",
            "Gone."
    };

    private static final String[] NATURALS = {
            "Blackjack. Even a stopped clock.",
            "Twenty-one. The house pays, reluctantly.",
            "Natural. Enjoy it while it lasts."
    };

    private static final String[] WINS = {
            "Paid. Don't spend it all on the pub.",
            "The house can afford it. Barely.",
            "You win. We'll remember that.",
            "Nicely done. The ledger is lighter."
    };

    private static final String[] LOSSES = {
            "Dealer takes it.",
            "The house thanks you for your contribution.",
            "Close, but the house stands.",
            "Another round? The house is feeling generous."
    };

    private static final String[] PUSHES = {
            "Push. Nobody's happy.",
            "Same total. Your points go back.",
            "A draw. The house breaks even.",
            "Push. The carpet stays."
    };

    private final GuabGamblingPlugin plugin;
    private final Map<UUID, Hand> hands = new HashMap<>();
    private final Map<UUID, Deque<HandRecord>> history = new HashMap<>();
    private final Map<UUID, Result> lastResults = new HashMap<>();
    private final Deque<Card> shoe = new ArrayDeque<>();
    private final Map<UUID, Long> lastBets = new HashMap<>();
    private final Set<UUID> quiet = new HashSet<>();
    private final Random random = new Random();
    private ViewListener viewListener;
    private BukkitTask task;

    public Blackjack(GuabGamblingPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        PointsService points = points();
        for (Hand hand : hands.values()) {
            if (points != null) {
                // The hand never settled: return the stake as a push.
                points.add(hand.player, hand.bet, BlackjackReason.PUSH.reason());
            }
            releaseLease(hand.player);
            releaseSeat(hand.player);
        }
        hands.clear();
        TableSeats seats = plugin.seats();
        if (seats != null) {
            seats.clear();
        }
        lastBets.clear();
        history.clear();
        lastResults.clear();
        quiet.clear();
        viewListener = null;
    }

    /**
     * The table UI sets this while it owns the screen so routine dealer chatter
     * and the clickable chat buttons are not printed on top of it. Chat play
     * outside the table is never quiet.
     */
    public void setQuiet(Player player, boolean value) {
        if (player == null) {
            return;
        }
        if (value) {
            quiet.add(player.getUniqueId());
        } else {
            quiet.remove(player.getUniqueId());
        }
    }

    public boolean isQuiet(Player player) {
        return player != null && quiet.contains(player.getUniqueId());
    }

    public boolean hasHand(Player player) {
        return player != null && hasHand(player.getUniqueId());
    }

    /** Whether the player id has a live hand, even if the entity is offline. */
    public boolean hasHand(UUID player) {
        return player != null && hands.containsKey(player);
    }

    /** Players with a live hand, for the physical table's lease prune. */
    public Set<UUID> handPlayers() {
        return Set.copyOf(hands.keySet());
    }

    /**
     * True when the player is online and standing at the live felt table. The
     * table lives in the configured casino world, so this also covers the
     * world requirement for starting a hand.
     */
    public boolean atTable(Player player) {
        if (player == null || !player.isOnline()) {
            return false;
        }
        BlackjackDealer dealer = plugin.dealer();
        return dealer != null && dealer.isAtTable(player);
    }

    /**
     * True when a new hand may be started from the table right now: online,
     * in the casino world, near the dealer/seat and not owned by another
     * activity (cinema, battle pit or wedding).
     */
    public boolean canStartAtTable(Player player) {
        return atTable(player) && !busyWithOtherActivity(player);
    }

    /** True when another activity (cinema, battle pit or wedding) owns the player. */
    boolean busyWithOtherActivity(Player player) {
        CasinoTableLeases leases = plugin.leases();
        return leases != null && leases.foreignActivity(player.getUniqueId()) != null;
    }

    /** Number of hands currently waiting on a player action. */
    public int activeHands() {
        return hands.size();
    }

    /** Register the UI that should be refreshed whenever the visible table changes. */
    public void setViewListener(ViewListener listener) {
        this.viewListener = listener;
    }

    /** Current balance for the UI, or zero when the points ledger is unavailable. */
    public long balance(Player player) {
        PointsService points = points();
        return points == null ? 0L : points.get(player.getUniqueId());
    }

    /**
     * A snapshot of the active hand for the felt table and dialogs. The dealer's
     * second card is hidden, and the dealer total only counts the visible first
     * card.
     */
    public View view(Player player) {
        Hand hand = hands.get(player.getUniqueId());
        if (hand == null) {
            return null;
        }
        int visible = hand.revealing ? hand.revealed : Math.min(1, hand.dealer.size());
        List<CardView> dealer = new ArrayList<>(hand.dealer.size());
        for (int index = 0; index < hand.dealer.size(); index++) {
            Card card = hand.dealer.get(index);
            if (index >= visible) {
                dealer.add(new CardView("??", false, true, 0));
            } else {
                dealer.add(new CardView(card.label(), isRed(card), false, pip(card)));
            }
        }
        List<CardView> mine = new ArrayList<>(hand.cards.size());
        for (Card card : hand.cards) {
            mine.add(new CardView(card.label(), isRed(card), false, pip(card)));
        }
        int dealerVisible = visible <= 0
                ? 0
                : total(hand.dealer.subList(0, Math.min(visible, hand.dealer.size())));
        return new View(
                List.copyOf(dealer),
                List.copyOf(mine),
                dealerVisible,
                total(hand.cards),
                hand.bet,
                hand.cards.size() == 2 && BetMath.canDouble(hand.bet) && !hand.revealing,
                hand.expiresAt,
                hand.revealing);
    }

    /** The most recent finished hand, kept for five minutes so the UI can show it. */
    public Result result(Player player) {
        Result stored = lastResults.get(player.getUniqueId());
        if (stored == null) {
            return null;
        }
        if (System.currentTimeMillis() - stored.at() > RESULT_TTL_MILLIS) {
            lastResults.remove(player.getUniqueId());
            return null;
        }
        return stored;
    }

    /** Drop the stored result, e.g. when the player returns to the bet screen. */
    public void clearResult(Player player) {
        lastResults.remove(player.getUniqueId());
    }

    /** The player's last blackjack bet, or the table minimum when they have not played yet. */
    public long lastBet(Player player) {
        long fallback = BlackjackRules.minBet(
                plugin.getConfig().getLong("blackjack.min-bet", 10L));
        return lastBets.getOrDefault(player.getUniqueId(), fallback);
    }

    public boolean start(Player player, long bet) {
        return startResult(player, bet) == StartResult.ACCEPTED;
    }

    /**
     * Starts a hand and reports why it was refused. The dialog uses the reason
     * for callers that need a reason; gameplay callers keep the boolean wrapper.
     */
    StartResult startResult(Player player, long bet) {
        if (player == null || !player.isOnline()) {
            return StartResult.OFFLINE;
        }
        if (!player.hasPermission("guab.casino.use")) {
            msg(player, "&cYou need guab.casino.use to play blackjack.", NamedTextColor.RED);
            return StartResult.NO_PERMISSION;
        }
        if (!plugin.getConfig().getBoolean("blackjack.enabled", true)) {
            msg(player, "&cBlackjack is closed.", NamedTextColor.RED);
            return StartResult.BLACKJACK_CLOSED;
        }
        if (player.isDead()) {
            msg(player, "&cYou cannot play blackjack while dead.", NamedTextColor.RED);
            return StartResult.DEAD;
        }
        if (hands.containsKey(player.getUniqueId())) {
            msg(player, "&eYou already have a hand. Use &f/bj hit&e, &f/bj stand&e or &f/bj double&e.", NamedTextColor.YELLOW);
            return StartResult.HAND_IN_PLAY;
        }
        if (!atTable(player)) {
            msg(player, "&cSit at the blackjack table in the casino to play.", NamedTextColor.RED);
            return StartResult.NOT_AT_TABLE;
        }
        if (busyWithOtherActivity(player)) {
            msg(player, "&cFinish what you are doing first.", NamedTextColor.RED);
            return StartResult.BUSY_ELSEWHERE;
        }
        long configuredMin = plugin.getConfig().getLong("blackjack.min-bet", 10L);
        long min = BlackjackRules.minBet(configuredMin);
        long max = BlackjackRules.maxBet(configuredMin,
                plugin.getConfig().getLong("blackjack.max-bet", -1L));
        if (bet <= 0) {
            msg(player, "&cBet a positive number of points.", NamedTextColor.RED);
            return StartResult.BET_NOT_POSITIVE;
        }
        if (!BetMath.validBet(bet, min, max)) {
            msg(player, "&cBet between &6" + min + "&c and &6" + (max > 0 ? max : "no limit") + "&c points.", NamedTextColor.RED);
            return StartResult.BET_OUT_OF_RANGE;
        }
        TableSeats seats = plugin.seats();
        if (seats != null && !seats.reserve(player.getUniqueId())) {
            msg(player, "&eEvery seat is taken. Wait for a hand to finish.", NamedTextColor.YELLOW);
            return StartResult.NO_SEAT;
        }
        PointsService points = points();
        if (points == null) {
            releaseSeat(player.getUniqueId());
            msg(player, "&cThe points ledger is unavailable.", NamedTextColor.RED);
            return StartResult.NO_LEDGER;
        }
        if (!points.take(player.getUniqueId(), bet, BlackjackReason.BET.reason())) {
            releaseSeat(player.getUniqueId());
            msg(player, "&cYou do not have enough points.", NamedTextColor.RED);
            return StartResult.INSUFFICIENT_POINTS;
        }
        lastBets.put(player.getUniqueId(), bet);
        Hand hand = new Hand(player.getUniqueId(), player.getName(), bet);
        hand.cards.add(draw());
        hand.dealer.add(draw());
        hand.cards.add(draw());
        hand.dealer.add(draw());
        hand.expiresAt = System.currentTimeMillis() + timeoutMillis();
        hands.put(player.getUniqueId(), hand);
        holdLease(player);
        // The felt table owns the hand now, so keep routine chatter and the
        // clickable chat buttons off the screen until it settles. The result
        // line always prints.
        setQuiet(player, true);
        // Let the felt table deal the cards before a natural settles the hand.
        notifyView(player);

        if (!isQuiet(player)) {
            msg(player, "&6Blackjack &7— bet &6" + bet + " &7points", NamedTextColor.GRAY);
            player.sendMessage(handLine("Dealer: ", hand.dealer, true, total(hand.dealer.subList(0, 1))));
            player.sendMessage(handLine("You: ", hand.cards, false, total(hand.cards)));
            msg(player, "&7Dealer: &f" + voice(GREETINGS), NamedTextColor.GRAY);
        }
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, SoundCategory.PLAYERS, 0.7f, 1.2f);

        int playerTotal = total(hand.cards);
        int dealerTotal = total(hand.dealer);
        if (playerTotal == 21) {
            msg(player, "&6Blackjack!", NamedTextColor.GOLD);
            revealNatural(hand);
            return StartResult.ACCEPTED;
        }
        // Peek for a dealer natural immediately, as a real table does. Without
        // this the player is invited to hit/double into an already-dead hand.
        if (dealerTotal == 21) {
            msg(player, "&cDealer has blackjack.", NamedTextColor.RED);
            revealNatural(hand);
            return StartResult.ACCEPTED;
        }
        buttons(player, hand);
        notifyView(player);
        return StartResult.ACCEPTED;
    }

    /**
     * Show the dealt cards, then settle a natural after the same short beat the
     * staged reveal uses. {@code revealing} blocks hit/stand/double meanwhile.
     */
    private void revealNatural(Hand hand) {
        hand.revealing = true;
        hand.revealed = hand.dealer.size();
        hand.dealerDone = true;
        notifyView(Bukkit.getPlayer(hand.player));
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (hands.get(hand.player) == hand) {
                settle(hand);
            }
        }, 30L);
    }

    /**
     * The one gate every live-hand action shares: the chat command, the felt
     * dialog and the hotbar keys all pass through it. A stale dialog click, a
     * command typed from another world or a dead player can never act on a
     * hand, and the table stays closed while {@code blackjack.enabled} is off.
     */
    boolean readyForAction(Player player) {
        if (player == null) {
            return false;
        }
        ActionDecision decision = decideAction(
                player.isOnline(),
                player.hasPermission("guab.casino.use"),
                plugin.getConfig().getBoolean("blackjack.enabled", true),
                player.isDead(),
                hasHand(player),
                atTable(player),
                busyWithOtherActivity(player));
        switch (decision) {
            case READY -> {
                return true;
            }
            case OFFLINE -> {
                return false;
            }
            case NO_PERMISSION -> msg(player,
                    "&cYou need guab.casino.use to play blackjack.", NamedTextColor.RED);
            case BLACKJACK_CLOSED -> msg(player, "&cBlackjack is closed.", NamedTextColor.RED);
            case DEAD -> msg(player, "&cYou cannot play blackjack while dead.", NamedTextColor.RED);
            case NO_HAND -> msg(player,
                    "&cStart a hand with &f/bj <bet>&c.", NamedTextColor.RED);
            case NOT_AT_TABLE -> msg(player,
                    "&cSit at the blackjack table in the casino to play.", NamedTextColor.RED);
            case BUSY_ELSEWHERE -> msg(player,
                    "&cFinish what you are doing first.", NamedTextColor.RED);
        }
        return false;
    }

    public void hit(Player player) {
        if (!readyForAction(player)) {
            return;
        }
        Hand hand = hands.get(player.getUniqueId());
        if (hand == null) {
            return;
        }
        if (hand.revealing) {
            msg(player, "&7The dealer is revealing the cards.", NamedTextColor.GRAY);
            return;
        }
        hand.cards.add(draw());
        refreshTimeout(hand);
        if (!isQuiet(player)) {
            player.sendMessage(handLine("You: ", hand.cards, false, total(hand.cards)));
            msg(player, "&7Dealer: &f" + voice(HITS), NamedTextColor.GRAY);
        }
        int total = total(hand.cards);
        if (total > 21) {
            msg(player, "&cBust with " + total + ".", NamedTextColor.RED);
            beginReveal(hand);
            return;
        }
        if (total == 21) {
            stand(player);
            return;
        }
        buttons(player, hand);
        notifyView(player);
    }

    public void doubleDown(Player player) {
        if (!readyForAction(player)) {
            return;
        }
        Hand hand = hands.get(player.getUniqueId());
        if (hand == null) {
            return;
        }
        if (hand.revealing) {
            msg(player, "&7The dealer is revealing the cards.", NamedTextColor.GRAY);
            return;
        }
        if (hand.cards.size() != 2) {
            msg(player, "&cYou can only double on your first two cards.", NamedTextColor.RED);
            return;
        }
        if (!BetMath.canDouble(hand.bet)) {
            msg(player, "&cThat bet is too large to double.", NamedTextColor.RED);
            return;
        }
        PointsService points = points();
        if (points == null || !points.take(player.getUniqueId(), hand.bet, BlackjackReason.DOUBLE.reason())) {
            msg(player, "&cYou do not have enough points to double.", NamedTextColor.RED);
            return;
        }
        hand.doubled = true;
        hand.bet = BetMath.winPayout(hand.bet);
        hand.cards.add(draw());
        refreshTimeout(hand);
        if (!isQuiet(player)) {
            msg(player, "&6Doubled to " + hand.bet + " points.", NamedTextColor.GOLD);
            player.sendMessage(handLine("You: ", hand.cards, false, total(hand.cards)));
        }
        if (total(hand.cards) > 21) {
            msg(player, "&cBust with " + total(hand.cards) + ".", NamedTextColor.RED);
            beginReveal(hand);
            return;
        }
        stand(player);
    }

    public void stand(Player player) {
        if (!readyForAction(player)) {
            return;
        }
        Hand hand = hands.get(player.getUniqueId());
        if (hand == null) {
            return;
        }
        if (hand.revealing) {
            return;
        }
        beginReveal(hand);
    }

    /** Every action gets the full timeout window again, not one shared deadline. */
    private void refreshTimeout(Hand hand) {
        hand.expiresAt = System.currentTimeMillis() + timeoutMillis();
        hand.warned20 = false;
        hand.warned10 = false;
    }

    private static boolean isRed(Card card) {
        return card.suit == Suit.HEARTS || card.suit == Suit.DIAMONDS;
    }

    /** The pip value shown as the card item's stack amount. */
    private static int pip(Card card) {
        return switch (card.rank) {
            case "A" -> 1;
            case "J", "Q", "K" -> 10;
            default -> Integer.parseInt(card.rank);
        };
    }

    private static List<CardView> cardViews(List<Card> cards) {
        List<CardView> views = new ArrayList<>(cards.size());
        for (Card card : cards) {
            views.add(new CardView(card.label(), isRed(card), false, pip(card)));
        }
        return List.copyOf(views);
    }

    private void notifyView(Player player) {
        ViewListener listener = viewListener;
        if (listener == null || player == null) {
            return;
        }
        if (Bukkit.isPrimaryThread()) {
            listener.onViewChanged(player);
        } else {
            Bukkit.getScheduler().runTask(plugin, () -> listener.onViewChanged(player));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        quiet.remove(id);
        Hand hand = hands.remove(id);
        if (hand != null) {
            settleSilently(hand);
            // The abandoned hand had no visible result; never resurface an
            // older hand's result screen when the player logs back in.
            lastResults.remove(id);
        }
        releaseLease(id);
        releaseSeat(id);
    }

    private void tick() {
        long now = System.currentTimeMillis();
        lastResults.entrySet().removeIf(entry -> now - entry.getValue().at() > RESULT_TTL_MILLIS);
        for (UUID id : new ArrayList<>(hands.keySet())) {
            Hand hand = hands.get(id);
            if (hand == null) {
                continue;
            }
            if (hand.revealing) {
                // The reveal owns this hand until it settles; the timeout must not
                // stand or settle it out from under the staged animation.
                continue;
            }
            Player player = Bukkit.getPlayer(id);
            long remaining = hand.expiresAt - now;
            if (remaining > 0) {
                if (player != null && player.isOnline()) {
                    if (remaining <= 20_000 && remaining > 10_000 && !hand.warned20) {
                        hand.warned20 = true;
                        actionBar(player, Component.text("20s to act", NamedTextColor.YELLOW),
                                HudChannel.PRIORITY_TIMER, 30);
                    } else if (remaining <= 10_000 && !hand.warned10) {
                        hand.warned10 = true;
                        actionBar(player, Component.text("10s to act", NamedTextColor.RED),
                                HudChannel.PRIORITY_TIMER, 30);
                    }
                }
                continue;
            }
            if (player != null) {
                msg(player, "&eTime is up — standing automatically.", NamedTextColor.YELLOW);
            }
            settle(hand);
        }
    }

    /**
     * Starts the short dealer-reveal beat. The dealer's final hand is drawn now
     * (so settlement is unchanged), but only a couple of cards become visible
     * every 0.4s. The player cannot act while {@code hand.revealing} is set.
     */
    private void beginReveal(Hand hand) {
        hand.revealing = true;
        hand.revealed = Math.min(1, hand.dealer.size());
        hand.warned20 = true;
        hand.warned10 = true;
        drawDealer(hand);
        hand.dealerDone = true;
        notifyView(Bukkit.getPlayer(hand.player));
        // Let the table settle on "revealing", then turn cards over two at a time.
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> revealStep(hand), 8L);
    }

    private void revealStep(Hand hand) {
        if (hands.get(hand.player) != hand) {
            return;
        }
        Player player = Bukkit.getPlayer(hand.player);
        if (hand.revealed >= hand.dealer.size()) {
            // One last pause so the final card lands before the result screen.
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (hands.get(hand.player) == hand) {
                    settle(hand);
                }
            });
            return;
        }
        hand.revealed = Math.min(hand.dealer.size(), hand.revealed + 2);
        if (player != null) {
            player.playSound(player.getLocation(), "guab:card_flip",
                    SoundCategory.PLAYERS, 0.6f, 1.1f);
        }
        notifyView(player);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> revealStep(hand), 8L);
    }

    /** Draw the dealer to its standing total (idempotent through {@code dealerDone}). */
    private void drawDealer(Hand hand) {
        int playerTotal = total(hand.cards);
        boolean natural = hand.cards.size() == 2 && playerTotal == 21;
        if (!natural && playerTotal <= 21) {
            int standsOn = BlackjackRules.dealerStandsOn(
                    plugin.getConfig().getInt("blackjack.dealer-stands-on", 17));
            while (total(hand.dealer) < standsOn) {
                hand.dealer.add(draw());
            }
        }
    }

    private void settle(Hand hand) {
        hands.remove(hand.player);
        Player player = Bukkit.getPlayer(hand.player);
        int playerTotal = total(hand.cards);
        boolean natural = hand.cards.size() == 2 && playerTotal == 21;
        if (!hand.dealerDone) {
            drawDealer(hand);
            hand.dealerDone = true;
        }
        boolean dealerNatural = hand.dealer.size() == 2 && total(hand.dealer) == 21;

        int dealerTotal = total(hand.dealer);
        long payout;
        String outcome;
        String result;
        String[] voice;
        if (playerTotal > 21) {
            payout = 0;
            outcome = "Bust";
            result = "&cBust — you lost " + hand.bet + " points.";
            voice = BUSTS;
        } else if (natural && !dealerNatural) {
            payout = BetMath.naturalPayout(hand.bet, plugin.getConfig().getDouble("blackjack.blackjack-payout", 1.5));
            outcome = "Blackjack";
            result = "&6Blackjack! You won " + (payout - hand.bet) + " points.";
            voice = NATURALS;
        } else if (dealerTotal > 21) {
            payout = BetMath.winPayout(hand.bet);
            outcome = "Win";
            result = "&aDealer bust — you won " + hand.bet + " points.";
            voice = WINS;
        } else if (playerTotal > dealerTotal) {
            payout = BetMath.winPayout(hand.bet);
            outcome = "Win";
            result = "&aYou won " + hand.bet + " points.";
            voice = WINS;
        } else if (playerTotal == dealerTotal) {
            payout = hand.bet;
            outcome = "Push";
            result = "&ePush — your " + hand.bet + " points are returned.";
            voice = PUSHES;
        } else {
            payout = 0;
            outcome = "Loss";
            result = "&cDealer wins — you lost " + hand.bet + " points.";
            voice = LOSSES;
        }
        boolean won = payout > hand.bet;

        if (payout > 0) {
            PointsService points = points();
            if (points != null) {
                points.add(hand.player, payout, BlackjackReason.forOutcome(outcome).reason());
            }
        }
        recordHistory(hand, outcome, payout);
        lastResults.put(hand.player, new Result(
                outcome, hand.bet, payout, playerTotal, dealerTotal,
                cardViews(hand.dealer), cardViews(hand.cards), result, System.currentTimeMillis()));
        // The hand is over, so the table no longer owns the player. Release
        // after the payout and result are recorded so the next prank or HUD
        // update sees a settled state.
        releaseLease(hand.player);
        releaseSeat(hand.player);
        if (player != null) {
            // The result itself always prints; the dealer flavour and the balance
            // reminder are only for chat play, not when the table owns the screen.
            if (!isQuiet(player)) {
                player.sendMessage(handLine("Dealer: ", hand.dealer, false, dealerTotal));
            }
            msg(player, result, NamedTextColor.WHITE);
            if (!isQuiet(player)) {
                msg(player, "&7Dealer: &f" + voice(voice), NamedTextColor.GRAY);
                msg(player, "&7Balance: &6" + (points() == null ? "?" : points().get(hand.player)) + " &7| &f/bj <bet> &7to play again", NamedTextColor.GRAY);
            }
            if (won) {
                player.playSound(player.getLocation(), "guab:blackjack",
                        SoundCategory.PLAYERS, 0.75f, 1.0f);
                player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, SoundCategory.PLAYERS, 0.7f, 1.2f);
            } else if (payout == hand.bet) {
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, SoundCategory.PLAYERS, 0.6f, 1.0f);
            } else {
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, SoundCategory.PLAYERS, 0.7f, 0.8f);
            }
        }
        if (won) {
            var world = Bukkit.getWorld(plugin.config().worldName());
            if (world != null) {
                Component broadcast = Component.text(hand.name, NamedTextColor.GOLD)
                        .append(Component.text(" won " + (payout - hand.bet) + " points at blackjack", NamedTextColor.GRAY));
                for (Player witness : world.getPlayers()) {
                    witness.sendMessage(broadcast);
                }
            }
        }
        notifyView(player);
        // The hand is over, so the table no longer owns the chat screen.
        quiet.remove(hand.player);
    }

    private void settleSilently(Hand hand) {
        hands.remove(hand.player);
        int playerTotal = total(hand.cards);
        boolean natural = hand.cards.size() == 2 && playerTotal == 21;
        if (!hand.dealerDone) {
            drawDealer(hand);
            hand.dealerDone = true;
        }
        int dealerTotal = total(hand.dealer);
        long payout = 0;
        String outcome;
        if (playerTotal > 21) {
            payout = 0;
            outcome = "Bust";
        } else if (natural && !(hand.dealer.size() == 2 && dealerTotal == 21)) {
            payout = BetMath.naturalPayout(hand.bet, plugin.getConfig().getDouble("blackjack.blackjack-payout", 1.5));
            outcome = "Blackjack";
        } else if (dealerTotal > 21 || playerTotal > dealerTotal) {
            payout = BetMath.winPayout(hand.bet);
            outcome = "Win";
        } else if (playerTotal == dealerTotal) {
            payout = hand.bet;
            outcome = "Push";
        } else {
            outcome = "Loss";
        }
        if (payout > 0 && points() != null) {
            points().add(hand.player, payout, BlackjackReason.forOutcome(outcome).reason());
        }
        recordHistory(hand, outcome, payout);
        releaseLease(hand.player);
        releaseSeat(hand.player);
        quiet.remove(hand.player);
    }

    private void recordHistory(Hand hand, String outcome, long payout) {
        Deque<HandRecord> records = history.computeIfAbsent(hand.player, id -> new ArrayDeque<>());
        records.addFirst(new HandRecord(outcome, hand.bet, payout, System.currentTimeMillis()));
        while (records.size() > HISTORY_LIMIT) {
            records.removeLast();
        }
    }

    /** The player's recent hands, newest first, in legacy {@code &} formatting. */
    public List<String> history(Player player) {
        Deque<HandRecord> records = history.get(player.getUniqueId());
        if (records == null || records.isEmpty()) {
            return List.of("&7No hands yet this session.");
        }
        List<String> out = new ArrayList<>(records.size());
        for (HandRecord record : records) {
            out.add(historyLine(record.outcome(), record.bet(), record.payout()));
        }
        return out;
    }

    /**
     * One history line. The net stays a {@code long} and is grouped: a hand can
     * win or lose more than an int can hold, so the old int clamp lied about
     * what the ledger actually did.
     */
    static String historyLine(String outcome, long bet, long payout) {
        long net = payout - bet;
        String colour = net > 0 ? "&a" : net < 0 ? "&c" : "&7";
        String sign = net > 0 ? "+" : "";
        return "&6" + outcome + " &7· bet &f" + BetInput.format(bet)
                + " &7· " + colour + sign + BetInput.format(net);
    }

    private void buttons(Player player, Hand hand) {
        if (isQuiet(player)) {
            // The felt table's action dialog already has the buttons; do not
            // stack chat command links on top of the open screen.
            return;
        }
        Component hit = Component.text("[Hit]", NamedTextColor.GREEN)
                .clickEvent(ClickEvent.runCommand("/bj hit"))
                .hoverEvent(HoverEvent.showText(Component.text("Draw another card", NamedTextColor.GRAY)));
        Component stand = Component.text("[Stand]", NamedTextColor.YELLOW)
                .clickEvent(ClickEvent.runCommand("/bj stand"))
                .hoverEvent(HoverEvent.showText(Component.text("Hold your total", NamedTextColor.GRAY)));
        Component line = Component.text("Actions: ", NamedTextColor.GOLD)
                .append(hit)
                .append(Component.text("  ", NamedTextColor.GRAY))
                .append(stand);
        if (hand.cards.size() == 2) {
            line = line.append(Component.text("  ", NamedTextColor.GRAY))
                    .append(Component.text("[Double]", NamedTextColor.AQUA)
                            .clickEvent(ClickEvent.runCommand("/bj double"))
                            .hoverEvent(HoverEvent.showText(Component.text("Double your bet for one more card", NamedTextColor.GRAY))));
        }
        player.sendMessage(line);
    }

    private Card draw() {
        if (shoe.size() < 15) {
            refill();
        }
        return shoe.pop();
    }

    private void refill() {
        List<Card> cards = new ArrayList<>();
        int decks = BlackjackRules.decks(plugin.getConfig().getInt("blackjack.decks", 6));
        for (int deck = 0; deck < decks; deck++) {
            for (String rank : RANKS) {
                for (Suit suit : Suit.values()) {
                    cards.add(new Card(rank, suit));
                }
            }
        }
        Collections.shuffle(cards, random);
        shoe.clear();
        shoe.addAll(cards);
    }

    private int total(List<Card> cards) {
        int total = 0;
        int aces = 0;
        for (Card card : cards) {
            if (card.rank.equals("A")) {
                total += 11;
                aces++;
            } else if (card.rank.equals("J") || card.rank.equals("Q") || card.rank.equals("K")) {
                total += 10;
            } else {
                total += Integer.parseInt(card.rank);
            }
        }
        while (total > 21 && aces > 0) {
            total -= 10;
            aces--;
        }
        return total;
    }

    private Component handLine(String label, List<Card> cards, boolean hideHole, int total) {
        return Component.text(label, NamedTextColor.GRAY)
                .append(cards(cards, hideHole))
                .append(Component.text(" (" + total + ")", NamedTextColor.DARK_GRAY));
    }

    private Component cards(List<Card> cards, boolean hideHole) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < cards.size(); i++) {
            if (i > 0) {
                out.append(' ');
            }
            if (hideHole && i == 1) {
                out.append("??");
            } else {
                out.append(cards.get(i).label());
            }
        }
        boolean red = cards.stream().anyMatch(card -> card.suit == Suit.HEARTS || card.suit == Suit.DIAMONDS);
        return Component.text(out.toString(), red ? NamedTextColor.RED : NamedTextColor.WHITE);
    }

    private long timeoutMillis() {
        return BlackjackRules.timeoutMillis(
                plugin.getConfig().getInt("blackjack.timeout-seconds", 120));
    }

    private PointsService points() {
        var registration = Bukkit.getServicesManager().getRegistration(PointsService.class);
        return registration == null ? null : registration.getProvider();
    }

    /** Claim the casino-table activity lease; no-op when core is older or missing. */
    private void holdLease(Player player) {
        CasinoTableLeases leases = plugin.leases();
        if (leases != null) {
            leases.hold(player.getUniqueId());
        }
    }

    /** Drop the casino-table lease on settle, quit, leave or disable. */
    private void releaseLease(UUID player) {
        CasinoTableLeases leases = plugin.leases();
        if (leases != null) {
            leases.release(player);
        }
    }

    /** Free the felt seat once the hand is over; the view never owns a seat. */
    private void releaseSeat(UUID player) {
        TableSeats seats = plugin.seats();
        if (seats != null) {
            seats.release(player);
        }
    }

    private String voice(String[] lines) {
        return lines[random.nextInt(lines.length)];
    }

    /** Countdowns outrank points and hints but never a critical game message. */
    private void actionBar(Player player, Component message, int priority, int durationTicks) {
        HudChannel channel = Bukkit.getServicesManager().load(HudChannel.class);
        if (channel != null) {
            channel.send(player, message, priority, durationTicks);
            return;
        }
        player.sendActionBar(message);
    }

    private void msg(Player player, String legacy, NamedTextColor fallback) {
        player.sendMessage(net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
                .legacyAmpersand().deserialize(legacy));
    }

    private enum Suit {
        SPADES("♠"), HEARTS("♥"), DIAMONDS("♦"), CLUBS("♣");

        private final String symbol;

        Suit(String symbol) {
            this.symbol = symbol;
        }
    }

    private record Card(String rank, Suit suit) {
        private String label() {
            return rank + suit.symbol;
        }
    }

    private record HandRecord(String outcome, long bet, long payout, long at) {
    }

    /** Why a live-hand action is allowed or refused. */
    enum ActionDecision {
        READY,
        OFFLINE,
        NO_PERMISSION,
        BLACKJACK_CLOSED,
        DEAD,
        NO_HAND,
        NOT_AT_TABLE,
        BUSY_ELSEWHERE
    }

    /**
     * Pure action gate shared by the chat command, the felt dialog and the
     * hotbar keys. Offline comes before every player-facing message; a missing
     * hand is checked before seating so the message stays actionable.
     */
    static ActionDecision decideAction(boolean online, boolean permitted, boolean enabled,
                                       boolean dead, boolean hasHand, boolean atTable,
                                       boolean busyElsewhere) {
        if (!online) {
            return ActionDecision.OFFLINE;
        }
        if (!permitted) {
            return ActionDecision.NO_PERMISSION;
        }
        if (!enabled) {
            return ActionDecision.BLACKJACK_CLOSED;
        }
        if (dead) {
            return ActionDecision.DEAD;
        }
        if (!hasHand) {
            return ActionDecision.NO_HAND;
        }
        if (!atTable) {
            return ActionDecision.NOT_AT_TABLE;
        }
        if (busyElsewhere) {
            return ActionDecision.BUSY_ELSEWHERE;
        }
        return ActionDecision.READY;
    }

    /** Why a hand started or was refused. */
    enum StartResult {
        ACCEPTED("accepted"),
        OFFLINE("player is offline"),
        NO_PERMISSION("missing guab.casino.use"),
        BLACKJACK_CLOSED("blackjack is disabled"),
        DEAD("player is dead"),
        HAND_IN_PLAY("hand already in play"),
        NOT_AT_TABLE("not at the table"),
        BUSY_ELSEWHERE("busy with another activity"),
        BET_NOT_POSITIVE("bet is not positive"),
        BET_OUT_OF_RANGE("bet is outside the table limits"),
        NO_SEAT("no seat available"),
        NO_LEDGER("points ledger unavailable"),
        INSUFFICIENT_POINTS("not enough points");

        private final String reason;

        StartResult(String reason) {
            this.reason = reason;
        }

        String reason() {
            return reason;
        }
    }

    private static final class Hand {
        private final UUID player;
        private final String name;
        private final List<Card> cards = new ArrayList<>();
        private final List<Card> dealer = new ArrayList<>();
        private long bet;
        private boolean doubled;
        private boolean warned20;
        private boolean warned10;
        private long expiresAt;
        /** True while the staged dealer reveal is running; the player cannot act. */
        private boolean revealing;
        /** How many dealer cards are visible during the reveal. */
        private int revealed;
        /** Set once the dealer's final hand has been drawn, so settle never redraws. */
        private boolean dealerDone;

        private Hand(UUID player, String name, long bet) {
            this.player = player;
            this.name = name;
            this.bet = bet;
        }
    }
}
