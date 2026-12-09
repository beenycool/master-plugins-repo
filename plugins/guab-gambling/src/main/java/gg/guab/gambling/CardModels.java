package gg.guab.gambling;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Maps card/chip labels to the generated {@code guab:} item models. Shared by
 * the 54-slot chest UI and the physical felt table so both always draw the same
 * card for the same hand.
 */
final class CardModels {

    /** Denomination order for the felt chip stacks, largest first. */
    private static final long[] CHIP_DENOMINATIONS = {10000L, 1000L, 500L, 100L, 10L};
    private static final int MAX_PER_DENOMINATION = 4;
    private static final int MAX_CHIPS = 12;

    private CardModels() {
    }

    /** The generated model id for a card, or {@code card_back} for the hole card. */
    static String card(Blackjack.CardView card) {
        if (card == null || card.hidden()) {
            return "card_back";
        }
        String label = card.label();
        if (label == null || label.length() < 2) {
            return null;
        }
        char symbol = label.charAt(label.length() - 1);
        String suit = switch (symbol) {
            case '♠' -> "s";
            case '♥' -> "h";
            case '♦' -> "d";
            case '♣' -> "c";
            default -> null;
        };
        if (suit == null) {
            return null;
        }
        String rank = label.substring(0, label.length() - 1).toLowerCase(Locale.ROOT);
        return "card_" + rank + suit;
    }

    /** The generated model id for a chip of this denomination, or null. */
    static String chip(long amount) {
        return switch ((int) Math.min(Integer.MAX_VALUE, amount)) {
            case 10 -> "chip_10";
            case 100 -> "chip_100";
            case 500 -> "chip_500";
            case 1000 -> "chip_1000";
            case 10000 -> "chip_10000";
            default -> null;
        };
    }

    /**
     * A readable chip stack for a bet, greedily decomposed into the generated
     * denominations. Counts are capped so a huge all-in still renders a tidy
     * pile rather than hundreds of displays.
     */
    static List<String> chipStack(long bet) {
        List<String> chips = new ArrayList<>();
        long remaining = Math.max(0L, bet);
        for (long denomination : CHIP_DENOMINATIONS) {
            int count = (int) Math.min(MAX_PER_DENOMINATION, remaining / denomination);
            for (int index = 0; index < count && chips.size() < MAX_CHIPS; index++) {
                chips.add(chip(denomination));
            }
            remaining -= (long) count * denomination;
            if (chips.size() >= MAX_CHIPS) {
                break;
            }
        }
        if (chips.isEmpty() && bet > 0) {
            chips.add("chip_10");
        }
        return List.copyOf(chips);
    }
}
