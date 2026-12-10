package gg.guab.items;

/**
 * The labels, tooltips and live status text for the {@code pub} and
 * {@code darts} hub tiles. Kept free of Bukkit types so the wording can be
 * tested without a running server; the tile callbacks only add colours.
 */
final class ItemsHubText {

    static final String PUB_LABEL = "Pub";
    static final String PUB_TOOLTIP = "Beer, rounds, milk and the drunk meter.";
    static final String DARTS_LABEL = "Darts";
    static final String DARTS_TOOLTIP = "101, 1v1 and the oche.";

    static final String SOBER = BeerStatusRules.SOBER;
    static final String IN_A_LEG = "In a leg";
    static final String FREE = "Free";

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

    /** The darts tile's status strip. */
    static String dartsStatus(boolean inLeg) {
        return inLeg ? IN_A_LEG : FREE;
    }

    /** The darts tooltip carries the live leg state, not just the venue blurb. */
    static String dartsTooltip(boolean inLeg) {
        return DARTS_TOOLTIP + " " + dartsStatus(inLeg) + ".";
    }
}
