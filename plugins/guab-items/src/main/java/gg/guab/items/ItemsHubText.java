package gg.guab.items;

/**
 * The label and tooltip for the {@code pub} hub tile. Kept free of Bukkit types
 * so the wording can be tested without a running server; the tile callback only
 * adds colours.
 */
final class ItemsHubText {

    static final String PUB_LABEL = "Pub";
    static final String SOBER = BeerStatusRules.SOBER;
    static final String BUSY = "Finish your current game first.";

    private static final String PUB_TELEPORT = "Teleport to the bar";
    private static final String PUB_HERE = "Open the shop";

    private ItemsHubText() {
    }

    /**
     * The pub tile's status strip: {@code 3 pints · 2.3u} while the meter is
     * running, otherwise just {@code Sober}.
     */
    static String pubStatus(int pints, double units) {
        if (units < BeerStatusRules.MIN_UNITS) {
            return SOBER;
        }
        return PubText.pints(pints) + " · " + PubText.units(units);
    }

    /**
     * The pub tile's one-line tooltip. The live pint/unit state is appended to
     * the action so the travel menu never repeats a static blurb.
     */
    static String pubTooltip(boolean inPub, int pints, double units) {
        String action = inPub ? PUB_HERE : PUB_TELEPORT;
        return action + " · " + pubState(pints, units);
    }

    /** Defaults to the travel wording; useful for the static copy tests. */
    static String pubTooltip(int pints, double units) {
        return pubTooltip(false, pints, units);
    }

    private static String pubState(int pints, double units) {
        if (units < BeerStatusRules.MIN_UNITS) {
            return PubText.pints(pints) + " · " + SOBER;
        }
        return PubText.pints(pints) + " · " + PubText.units(units);
    }

    /**
     * Whether the tile must move the player before opening the shop. A missing
     * destination is not a reason to strand the shop, so the caller still opens
     * it without a teleport.
     */
    static boolean needsTeleport(boolean inPub, boolean destinationAvailable) {
        return !inPub && destinationAvailable;
    }
}
