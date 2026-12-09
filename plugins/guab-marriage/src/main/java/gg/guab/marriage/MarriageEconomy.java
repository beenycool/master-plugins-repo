package gg.guab.marriage;

import gg.guab.core.PointsService;

import java.util.UUID;

/**
 * Tiny bridge between marriage fees and the shared points ledger. Kept separate
 * so affordability can be tested with a fake {@link PointsService} and no server.
 */
public final class MarriageEconomy {

    private MarriageEconomy() {
    }

    /** Whether the player currently has enough points for the fee. */
    public static boolean canAfford(PointsService points, UUID player, long cost) {
        if (cost <= 0L) {
            return true;
        }
        if (points == null) {
            // GuabCore is a hard dependency, but degrade to free rather than block weddings.
            return true;
        }
        return player != null && points.get(player) >= cost;
    }

    /**
     * Atomically takes the fee. A missing ledger or zero fee means free; a null
     * player with a real fee never succeeds.
     */
    public static boolean charge(PointsService points, UUID player, long cost) {
        return charge(points, player, cost, null);
    }

    /** Same as {@link #charge(PointsService, UUID, long)}, with a ledger reason. */
    public static boolean charge(PointsService points, UUID player, long cost, String reason) {
        if (cost <= 0L) {
            return true;
        }
        if (points == null) {
            return true;
        }
        return player != null && points.take(player, cost, reason);
    }

    /**
     * The fee line shown in a dialog. Empty for a free action so callers can
     * append it unconditionally. A payer name makes it clear who is charged.
     */
    public static String feeLine(long cost) {
        return feeLine(cost, null);
    }

    public static String feeLine(long cost, String payer) {
        if (cost <= 0L) {
            return "";
        }
        String line = "Costs " + cost + " points";
        if (payer != null && !payer.isBlank()) {
            line += ", paid by " + payer.trim();
        }
        return line + ".";
    }

    /**
     * An explicit shortfall line for the dialog body, so an unaffordable fee is
     * visible before the button is clicked. Empty when the fee is affordable or
     * free. {@code subject} is "You" or the paying player's name.
     */
    public static String affordabilityLine(PointsService points, UUID player, long cost, String subject) {
        if (canAfford(points, player, cost)) {
            return "";
        }
        long balance = points == null || player == null ? 0L : Math.max(0L, points.get(player));
        String who = subject == null || subject.isBlank() ? "You" : subject.trim();
        return who + " cannot afford the fee yet (" + balance + " of " + cost + " points).";
    }
}
