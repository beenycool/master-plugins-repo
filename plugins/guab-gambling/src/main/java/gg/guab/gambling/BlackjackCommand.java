package gg.guab.gambling;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class BlackjackCommand implements CommandExecutor, TabCompleter {

    private final GuabGamblingPlugin plugin;
    private final Blackjack blackjack;
    private final BlackjackDealer dealer;

    public BlackjackCommand(GuabGamblingPlugin plugin, Blackjack blackjack, BlackjackDealer dealer) {
        this.plugin = plugin;
        this.blackjack = blackjack;
        this.dealer = dealer;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            error(sender, "Blackjack is played in game.");
            return true;
        }
        if (args.length == 0) {
            if (!openForPlay(player)) {
                return true;
            }
            dealer.open(player);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            // Live actions are gated inside Blackjack.readyForAction, so chat,
            // the felt dialog and the hotbar keys share one table check.
            case "hit", "h" -> blackjack.hit(player);
            case "stand", "s", "stay" -> blackjack.stand(player);
            case "double", "d", "dd" -> blackjack.doubleDown(player);
            case "history", "log" -> {
                for (String line : blackjack.history(player)) {
                    player.sendMessage(LegacyComponentSerializer.legacyAmpersand().deserialize(line));
                }
            }
            case "dealer", "setdealer" -> {
                if (!player.hasPermission("guab.casino.admin")) {
                    error(player, "You need guab.casino.admin to move the dealer.");
                    return true;
                }
                dealer.moveTo(player);
            }
            case "again", "repeat" -> {
                if (!openForPlay(player)) {
                    return true;
                }
                newHand(player, java.util.Arrays.copyOfRange(args, 1, args.length));
            }
            default -> {
                long bet;
                try {
                    bet = Long.parseLong(args[0]);
                } catch (NumberFormatException exception) {
                    error(sender, "Usage: /bj [<bet>|again|hit|stand|double|history|setdealer]");
                    return true;
                }
                if (!openForPlay(player)) {
                    return true;
                }
                blackjack.start(player, bet);
            }
        }
        return true;
    }

    /** /bj again starts another hand at the same bet without retyping the amount. */
    private void newHand(Player player, String[] args) {
        if (blackjack.hasHand(player)) {
            info(player, "Finish this hand first: /bj hit, /bj stand or /bj double.");
            return;
        }
        long bet = blackjack.lastBet(player);
        if (args.length > 0) {
            try {
                bet = Long.parseLong(args[0]);
            } catch (NumberFormatException exception) {
                error(player, "Usage: /bj again [bet]");
                return;
            }
        }
        blackjack.start(player, bet);
    }

    /**
     * New hands only need {@code blackjack.enabled}; the retired venue gate no
     * longer applies. An idle player is walked to the first seat, while a live
     * hand, a dead player and another activity are never moved.
     */
    private boolean openForPlay(Player player) {
        if (!player.hasPermission("guab.casino.use")) {
            error(player, "You need guab.casino.use to play blackjack.");
            return false;
        }
        if (!plugin.getConfig().getBoolean("blackjack.enabled", true)) {
            error(player, "Blackjack is closed.");
            return false;
        }
        SeatDecision decision = decideSeat(player.isOnline(), dealer.isAtTable(player),
                blackjack.hasHand(player), player.isDead(),
                blackjack.busyWithOtherActivity(player));
        return switch (decision) {
            case ALREADY_THERE, MID_HAND -> true;
            case SEAT -> dealer.seat(player);
            case OFFLINE -> false;
            case DEAD -> {
                error(player, "You cannot play blackjack while dead.");
                yield false;
            }
            case BUSY -> {
                error(player, "Finish what you are doing first.");
                yield false;
            }
        };
    }

    /** What {@code /blackjack} should do before opening or starting a hand. */
    enum SeatDecision {
        ALREADY_THERE,
        SEAT,
        MID_HAND,
        OFFLINE,
        DEAD,
        BUSY
    }

    /** Pure seating decision: only an online, idle player away from the table moves. */
    static SeatDecision decideSeat(boolean online, boolean atTable, boolean hasHand,
                                   boolean dead, boolean busyElsewhere) {
        if (!online) {
            return SeatDecision.OFFLINE;
        }
        if (dead) {
            return SeatDecision.DEAD;
        }
        if (hasHand) {
            return SeatDecision.MID_HAND;
        }
        if (busyElsewhere) {
            return SeatDecision.BUSY;
        }
        return atTable ? SeatDecision.ALREADY_THERE : SeatDecision.SEAT;
    }

    private void info(CommandSender sender, String message) {
        sender.sendMessage(Component.text("[Blackjack] ", NamedTextColor.GOLD)
                .append(Component.text(message, NamedTextColor.WHITE)));
    }

    private void error(CommandSender sender, String message) {
        sender.sendMessage(Component.text("[Blackjack] ", NamedTextColor.RED)
                .append(Component.text(message, NamedTextColor.GRAY)));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            if (sender instanceof Player player && blackjack.hasHand(player)) {
                out.addAll(List.of("hit", "stand", "double"));
            } else {
                out.add("10");
                out.add("again");
            }
            out.add("history");
            if (sender.hasPermission("guab.casino.admin")) {
                out.add("setdealer");
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("again")
                && sender instanceof Player player) {
            out.add(String.valueOf(blackjack.lastBet(player)));
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(value -> !value.startsWith(prefix));
        return out;
    }
}
