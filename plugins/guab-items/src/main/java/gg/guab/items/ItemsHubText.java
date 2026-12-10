package gg.guab.items;

/**
 * The label and tooltip for the {@code pub} hub tile. Kept free of Bukkit types
 * so the wording can be tested without a running server; the tile callback only
 * adds colours.
 */
final class ItemsHubText {

    static final String PUB_LABEL = "Pub";
    static final String SOBER = BeerStatusRules.SOBER;

    private static final String PUB_ACTION = "Open the shop";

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
     * The pub tile's one-line tooltip. The tile is a shortcut only: it opens
     * SShop from wherever the player is and never teleports them.
     */
    static String pubTooltip(int pints, double units) {
        return PUB_ACTION + " · " + pubState(pints, units);
    }

    private static String pubState(int pints, double units) {
        if (units < BeerStatusRules.MIN_UNITS) {
            return PubText.pints(pints) + " · " + SOBER;
        }
        return PubText.pints(pints) + " · " + PubText.units(units);
    }
}
