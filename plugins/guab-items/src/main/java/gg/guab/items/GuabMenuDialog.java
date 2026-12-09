package gg.guab.items;

import gg.guab.core.PointsService;
import gg.guab.core.StatsService;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The native 26.3 "Dialog OS" hub. Everything is read live from the existing
 * pub, darts, points and stats services.
 */
public final class GuabMenuDialog {

    private static final String TARGET_INPUT = "darts_target";

    private final GuabItemsPlugin plugin;

    public GuabMenuDialog(GuabItemsPlugin plugin) {
        this.plugin = plugin;
    }

    public void openHome(Player player) {
        long balance = balance(player);
        String pubLine = "Pub: " + plugin.pub().pints(player.getUniqueId()) + " pints and "
                + fmt(plugin.pub().drunkUnits(player.getUniqueId())) + " units right now.";
        List<DialogBody> body = List.of(
                plain("The Guab Arms. Pick a room; every button is a native dialog.",
                        NamedTextColor.GRAY),
                plain("Balance: " + balance + " points", NamedTextColor.GOLD),
                plain(pubLine, NamedTextColor.WHITE),
                plain("Pub · Casino · Darts · Marriage · Battle Pit · Stats · Help", NamedTextColor.AQUA));

        List<ActionButton> actions = List.of(
                page("Pub", NamedTextColor.GOLD, "Beer, milk and the drunk meter.", 160,
                        this::openPub),
                page("Casino", NamedTextColor.LIGHT_PURPLE,
                        "Enter the casino or read the blackjack rules.", 160, this::openCasino),
                page("Darts", NamedTextColor.YELLOW,
                        "Beginner-friendly 101 and 1v1 challenges.", 160, this::openDarts),
                page("Marriage", NamedTextColor.LIGHT_PURPLE,
                        "Buy an Engagement Ring and use bound wedding rings.", 160,
                        this::openMarriage),
                page("Battle Pit", NamedTextColor.RED,
                        "Join, leave, check the pit or see the top streak.", 160,
                        this::openBattlePit),
                page("Stats", NamedTextColor.AQUA,
                        "Points, kills, deaths, rickrolls and darts.", 160, this::openStats),
                page("Help", NamedTextColor.WHITE,
                        "Every hub command, clickable.", 160, this::openHelp));

        player.showDialog(GuabDialogFactory.build(
                Component.text("The Guab Arms", NamedTextColor.GOLD),
                body, actions, Component.text("Close", NamedTextColor.GRAY), 2));
    }

    /**
     * The pub page is the two-step bar: four taps, then the branded pints on
     * that tap. Delegating keeps /guab pub, /guab beer and /beer menu on the
     * same dialog and avoids a second flat brand wall.
     */
    public void openPub(Player player) {
        if (plugin.getConfig().getBoolean("beer.menu.enabled", true)) {
            plugin.beerMenu().open(player);
            return;
        }

        UUID id = player.getUniqueId();
        double units = plugin.pub().drunkUnits(id);
        List<DialogBody> body = List.of(
                plain("The beer menu is chalked off tonight.", NamedTextColor.GRAY),
                plain("Balance " + balance(player) + " points   ·   Lifetime pints "
                        + plugin.pub().pints(id), NamedTextColor.GOLD),
                plain("Drunk meter: " + fmt(units) + " units   ·   "
                        + plugin.pub().tierLabel(units), NamedTextColor.AQUA),
                plain("Shift-right-click the barrel for a house pint.", NamedTextColor.WHITE));

        List<ActionButton> actions = new ArrayList<>();
        if (plugin.getConfig().getBoolean("beer.milk.enabled", true)) {
            int milkCost = Math.max(0, plugin.getConfig().getInt("beer.milk.cost", 5));
            actions.add(GuabDialogFactory.button(plugin,
                    Component.text("Milk · " + milkCost + " pt · Sober up", NamedTextColor.WHITE),
                    Component.text("Clears the drunk meter and all nausea/slowness effects."),
                    280,
                    clicker -> plugin.beerService().buyMilk(clicker, true)));
        }
        actions.add(GuabDialogFactory.button(plugin,
                Component.text("Drinking record", NamedTextColor.AQUA),
                Component.text("Lifetime pints, rank, units and your current tier."), 280,
                clicker -> plugin.beerMenu().openStats(clicker)));
        actions.add(page("Back to the hub", NamedTextColor.YELLOW, "Return to the main menu.", 180,
                this::openHome));

        player.showDialog(GuabDialogFactory.build(
                Component.text("The Wetherspoons Bar", NamedTextColor.GOLD),
                body, actions, Component.text("Close", NamedTextColor.GRAY), 2));
    }

    public void openCasino(Player player) {
        List<DialogBody> body = List.of(
                plain("The casino is next door to the pub, on the same Guab points.",
                        NamedTextColor.GRAY),
                plain("Balance: " + balance(player) + " points", NamedTextColor.GOLD),
                plain("Right-click the dealer or a seat to open the bet dialog: Last bet, "
                        + "Min, All in, then Deal.", NamedTextColor.WHITE),
                plain("At the felt table, hotbar 1 / 2 / 3 is HIT / STAND / DOUBLE; 9 deals "
                        + "another hand. The HIT, STAND and DOUBLE tokens on the felt do the same.",
                        NamedTextColor.AQUA));

        List<ActionButton> actions = new ArrayList<>();
        actions.add(page("Enter the casino", NamedTextColor.GOLD,
                "Run /casino and teleport to the casino.", 200,
                clicker -> clicker.performCommand("casino")));
        if (player.hasPermission("guab.casino.admin")) {
            actions.add(page("Casino status", NamedTextColor.YELLOW,
                    "Staff: inspect the casino venue and table state.", 200,
                    clicker -> clicker.performCommand("casino status")));
        }
        actions.add(page("Blackjack · /bj", NamedTextColor.LIGHT_PURPLE,
                "How the blackjack table works.", 200, this::openBlackjack));
        actions.add(page("Back to the hub", NamedTextColor.YELLOW,
                "Return to the main menu.", 200, this::openHome));

        player.showDialog(GuabDialogFactory.build(
                Component.text("The Guab Casino", NamedTextColor.GOLD),
                body, actions, Component.text("Close", NamedTextColor.GRAY), 2));
    }

    public void openBlackjack(Player player) {
        List<DialogBody> body = List.of(
                plain("Blackjack pays 3:2 and the dealer stands on 17.", NamedTextColor.GRAY),
                plain("Right-click the dealer or a seat. The bet dialog has a slider, Last bet, "
                        + "Min, All in and Deal; the hand then plays on the felt table.",
                        NamedTextColor.WHITE),
                plain("Hotbar 1 = HIT, 2 = STAND, 3 = DOUBLE, 9 = deal again after a hand. "
                        + "The HIT, STAND and DOUBLE tokens on the felt do the same.",
                        NamedTextColor.AQUA),
                plain("/bj gui opens the chest table; /bj <bet> also starts a hand from chat.",
                        NamedTextColor.GRAY),
                plain("Balance: " + balance(player) + " points", NamedTextColor.GOLD));

        List<ActionButton> actions = List.of(
                page("Enter the casino", NamedTextColor.GOLD,
                        "Run /casino and walk to the table.", 200,
                        clicker -> clicker.performCommand("casino")),
                page("Chest table · /bj gui", NamedTextColor.LIGHT_PURPLE,
                        "Open the chest blackjack table.", 200,
                        clicker -> clicker.performCommand("bj gui")),
                page("Back to the casino page", NamedTextColor.YELLOW,
                        "Return to the casino hub.", 220, this::openCasino));

        player.showDialog(GuabDialogFactory.build(
                Component.text("Blackjack", NamedTextColor.LIGHT_PURPLE),
                body, actions, Component.text("Close", NamedTextColor.GRAY), 1));
    }

    public void openDarts(Player player) {
        DartsStatsStore.Stats stats = plugin.darts().stats(player.getUniqueId());
        boolean beginner = plugin.darts().config().beginnerAssist();
        List<DialogBody> body = List.of(
                plain("Three arrows per visit. "
                        + (beginner ? "Beginner assist is on: no busts and any dart can finish."
                                    : "Finish on a double.")
                        + " Pick a leg below; the board teleports you to the darts room.",
                        NamedTextColor.GRAY),
                plain("Record: legs " + stats.legsWon() + "/" + stats.legsPlayed()
                        + "   ·   180s " + stats.oneEighties()
                        + "   ·   checkouts " + stats.checkouts(), NamedTextColor.GOLD),
                plain("101 is the quickest game for new players. "
                        + "1v1 challenges use the online player list below.", NamedTextColor.WHITE));

        List<ActionButton> actions = new ArrayList<>();
        for (int mode : new int[]{101, 301, 501}) {
            actions.add(GuabDialogFactory.button(plugin,
                    Component.text(mode + " · " + modeName(mode), modeColour(mode)),
                    Component.text("Start a " + mode + " leg. "
                            + (beginner ? "No busts; any dart can finish."
                                        : "Three arrows per visit, double out.")),
                    160,
                    clicker -> plugin.darts().startGame(clicker, mode,
                            plugin.darts().config().legsToWin())));
        }

        List<DialogInput> inputs = List.of();
        List<SingleOptionDialogInput.OptionEntry> opponents = new ArrayList<>();
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (!online.getUniqueId().equals(player.getUniqueId())) {
                opponents.add(SingleOptionDialogInput.OptionEntry.create(
                        online.getName(), Component.text(online.getName()), opponents.isEmpty()));
            }
        }
        if (!opponents.isEmpty()) {
            DialogInput targetInput = DialogInput.singleOption(TARGET_INPUT, 220, opponents,
                    Component.text("Challenge a player"), true);
            inputs = List.of(targetInput);
            actions.add(GuabDialogFactory.button(plugin,
                    Component.text("Challenge 1v1", NamedTextColor.GREEN),
                    Component.text("Send a 1v1 invite to the selected online player."),
                    200, this::challengeSelected));
        }

        actions.add(page("Detailed darts record", NamedTextColor.AQUA,
                "Legs, 180s, checkouts and your best leg.", 200,
                clicker -> DartsDialog.openStats(plugin, clicker)));
        actions.add(page("Back to the hub", NamedTextColor.YELLOW,
                "Return to the main menu.", 200, this::openHome));

        player.showDialog(GuabDialogFactory.build(
                Component.text("The Wetherspoons Dartboard", NamedTextColor.GOLD),
                body, inputs, actions, Component.text("Close", NamedTextColor.GRAY), 2));
    }

    /** Marriage is item-only in GuabMarriage: rings, not commands. */
    public void openMarriage(Player player) {
        List<DialogBody> body = List.of(
                plain("Marriage is an item: buy an Engagement Ring from the shop, "
                        + "then right-click a player with it.", NamedTextColor.WHITE),
                plain("Accept gives you both a Bound Wedding Ring. Right-click each other "
                        + "to kiss; right-click air to travel; sneak + right-click for the ring menu.",
                        NamedTextColor.GRAY));

        List<ActionButton> actions = List.of(
                page("Buy a ring · /shop", NamedTextColor.GREEN,
                        "Open the server shop and buy an Engagement Ring.", 260,
                        clicker -> clicker.performCommand("shop")),
                page("Back to the hub", NamedTextColor.YELLOW,
                        "Return to the main menu.", 200, this::openHome));

        player.showDialog(GuabDialogFactory.build(
                Component.text("Guab Marriage", NamedTextColor.LIGHT_PURPLE),
                body, List.of(), actions, Component.text("Close", NamedTextColor.GRAY), 2));
    }

    public void openStats(Player player) {
        UUID id = player.getUniqueId();
        DartsStatsStore.Stats darts = plugin.darts().stats(id);
        String bestLeg = darts.bestLegDarts() == 0 ? "—" : darts.bestLegDarts() + " darts";
        List<DialogBody> body = List.of(
                plain("Points: " + balance(player), NamedTextColor.GOLD),
                plain("Deaths: " + stat(id, StatsService.DEATHS)
                        + "   ·   Kills: " + stat(id, StatsService.KILLS), NamedTextColor.WHITE),
                plain("Rickrolls: " + stat(id, StatsService.RICKROLLS), NamedTextColor.AQUA),
                plain("Darts legs: " + darts.legsWon() + " won / " + darts.legsPlayed() + " played"
                        + "   ·   180s: " + darts.oneEighties(), NamedTextColor.YELLOW),
                plain("Checkouts: " + darts.checkouts()
                        + "   ·   Highest checkout: " + darts.highestCheckout()
                        + "   ·   Best leg: " + bestLeg, NamedTextColor.GRAY));

        List<ActionButton> actions = List.of(
                page("Detailed darts record", NamedTextColor.AQUA,
                        "Open the existing darts record dialog.", 220,
                        clicker -> DartsDialog.openStats(plugin, clicker)),
                page("Back to the hub", NamedTextColor.YELLOW,
                        "Return to the main menu.", 200, this::openHome));

        player.showDialog(GuabDialogFactory.build(
                Component.text("Your Guab record", NamedTextColor.GOLD),
                body, actions, Component.text("Close", NamedTextColor.GRAY), 1));
    }

    /** Every hub command in one place; each row is a real clickable button. */
    public void openHelp(Player player) {
        List<DialogBody> body = List.of(
                plain("Everything the Guab hub can do. Click a command to run it.",
                        NamedTextColor.GRAY),
                plain("Pub · /guab pub        Beer · /beer menu        Darts · /darts menu",
                        NamedTextColor.WHITE),
                plain("Marriage · rings        Battle Pit · /guab battlepit     "
                        + "Stats · /guab stats", NamedTextColor.WHITE),
                plain("Points · /points     Casino · /guab casino", NamedTextColor.WHITE),
                plain("Balance: " + balance(player) + " points", NamedTextColor.GOLD));

        List<ActionButton> actions = List.of(
                page("Pub · /guab pub", NamedTextColor.GOLD,
                        "Beer, milk, rounds and the drunk meter.", 220,
                        clicker -> clicker.performCommand("guab pub")),
                page("Beer · /beer menu", NamedTextColor.YELLOW,
                        "Open the Wetherspoons beer menu.", 220,
                        clicker -> clicker.performCommand("beer menu")),
                page("Darts · /darts menu", NamedTextColor.AQUA,
                        "Open the dartboard menu.", 220,
                        clicker -> clicker.performCommand("darts menu")),
                page("Marriage · Rings", NamedTextColor.LIGHT_PURPLE,
                        "Buy an Engagement Ring and right-click a player.", 220,
                        this::openMarriage),
                page("Battle Pit · /guab battlepit", NamedTextColor.RED,
                        "Join, leave or inspect the battle pit.", 220,
                        clicker -> clicker.performCommand("guab battlepit")),
                page("Stats · /guab stats", NamedTextColor.LIGHT_PURPLE,
                        "Points, kills, rickrolls and darts.", 220,
                        clicker -> clicker.performCommand("guab stats")),
                page("Points · /points", NamedTextColor.GOLD,
                        "Check your point balance.", 220,
                        clicker -> clicker.performCommand("points")),
                page("Casino · /guab casino", NamedTextColor.LIGHT_PURPLE,
                        "Enter the casino page.", 220,
                        clicker -> clicker.performCommand("guab casino")),
                page("Back to the hub", NamedTextColor.YELLOW,
                        "Return to the main menu.", 220, this::openHome));

        player.showDialog(GuabDialogFactory.build(
                Component.text("Guab hub help", NamedTextColor.GOLD),
                body, actions, Component.text("Close", NamedTextColor.GRAY), 2));
    }

    /** The Battle Pit page. Every action is the real /battlepit command. */
    public void openBattlePit(Player player) {
        List<DialogBody> body = List.of(
                plain("The pit is a free-for-all arena. Kills earn points, deaths cost points, "
                        + "and your streak is announced.", NamedTextColor.GRAY),
                plain("Join with /battlepit join, leave with /battlepit leave, "
                        + "or check who is fighting with /battlepit status.", NamedTextColor.WHITE),
                plain("Balance: " + balance(player) + " points", NamedTextColor.GOLD));

        List<ActionButton> actions = List.of(
                page("Join · /battlepit join", NamedTextColor.GREEN,
                        "Teleport into the battle pit and take the kit.", 220,
                        clicker -> clicker.performCommand("battlepit join")),
                page("Leave · /battlepit leave", NamedTextColor.RED,
                        "Leave the pit and return to the exit.", 220,
                        clicker -> clicker.performCommand("battlepit leave")),
                page("Status · /battlepit status", NamedTextColor.YELLOW,
                        "Show the pit spawn, rewards and current fighters.", 220,
                        clicker -> clicker.performCommand("battlepit status")),
                page("Top · /battlepit top", NamedTextColor.GOLD,
                        "Show the battle pit leaderboard.", 220,
                        clicker -> clicker.performCommand("battlepit top")),
                page("Back to the hub", NamedTextColor.YELLOW,
                        "Return to the main menu.", 220, this::openHome));

        player.showDialog(GuabDialogFactory.build(
                Component.text("The Battle Pit", NamedTextColor.RED),
                body, actions, Component.text("Close", NamedTextColor.GRAY), 2));
    }

    private void challengeSelected(Player player, DialogResponseView response) {
        if (!player.hasPermission("guab.pub.darts.use")) {
            message(player, "You are not allowed to play darts.", NamedTextColor.RED);
            return;
        }
        String targetName = response.getText(TARGET_INPUT);
        if (targetName == null || targetName.isBlank()) {
            message(player, "Pick an opponent first.", NamedTextColor.RED);
            return;
        }
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null || !target.isOnline()) {
            message(player, "That player is no longer online.", NamedTextColor.RED);
            return;
        }
        if (target.getUniqueId().equals(player.getUniqueId())) {
            message(player, "You cannot challenge yourself.", NamedTextColor.RED);
            return;
        }
        plugin.darts().challenge(player, target);
    }

    private ActionButton page(String label, NamedTextColor colour, String tooltip, int width,
                              Consumer<Player> action) {
        return GuabDialogFactory.button(plugin, Component.text(label, colour),
                Component.text(tooltip), width, action);
    }

    private static DialogBody plain(String text, NamedTextColor colour) {
        return DialogBody.plainMessage(Component.text(text, colour), 300);
    }

    private static void message(Player player, String text, NamedTextColor colour) {
        player.sendMessage(Component.text("[Guab] ", NamedTextColor.GOLD)
                .append(Component.text(text, colour)));
    }

    private long balance(Player player) {
        PointsService points = pointsService();
        return points == null ? 0L : points.get(player.getUniqueId());
    }

    private int stat(UUID player, String metric) {
        StatsService stats = statsService();
        return stats == null ? 0 : stats.get(player, metric);
    }

    private static PointsService pointsService() {
        var registration = Bukkit.getServicesManager().getRegistration(PointsService.class);
        return registration == null ? null : registration.getProvider();
    }

    static StatsService statsService() {
        var registration = Bukkit.getServicesManager().getRegistration(StatsService.class);
        return registration == null ? null : registration.getProvider();
    }

    private static String fmt(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static String modeName(int mode) {
        return switch (mode) {
            case 101 -> "quick pint";
            case 301 -> "proper leg";
            default -> "the full Spoons";
        };
    }

    private static NamedTextColor modeColour(int mode) {
        return switch (mode) {
            case 101 -> NamedTextColor.GREEN;
            case 301 -> NamedTextColor.YELLOW;
            default -> NamedTextColor.GOLD;
        };
    }

}
