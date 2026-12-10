package gg.guab.gambling;

/**
 * The live text for the {@code casino} hub tile and its dialog. Kept free of
 * Bukkit types so the open/closed wording and the status strip can be tested
 * without a server.
 */
final class CasinoHubStatus {

    static final String LABEL = "Casino";

    private CasinoHubStatus() {
    }

    /** The event state shown in the hub's live status strip. */
    static String state(boolean open) {
        return open ? "Open" : "Closed";
    }

    /**
     * The one-line live status: event state, how many hands are waiting on a
     * player and whether the dealer's table is placed in a loaded world.
     */
    static String status(boolean open, int activeHands, boolean dealerPresent) {
        int hands = Math.max(0, activeHands);
        String handLabel = switch (hands) {
            case 0 -> "no hands";
            case 1 -> "1 hand";
            default -> hands + " hands";
        };
        return state(open) + " · " + handLabel + " · "
                + (dealerPresent ? "dealer ready" : "dealer away");
    }

    /** The dialog's status sentence, reusing the same live figures. */
    static String dialogStatus(boolean open, int activeHands, boolean dealerPresent) {
        String detail = status(open, activeHands, dealerPresent);
        detail = Character.toLowerCase(detail.charAt(0)) + detail.substring(1);
        return LABEL + " " + detail + ".";
    }
}
