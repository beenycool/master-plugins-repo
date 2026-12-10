package gg.guab.items;

/**
 * Pure visibility rules for the drunk status bar. The live meter also needs a
 * Bukkit player, but these decisions stay testable without a server.
 */
final class BeerStatusRules {

    /** Below this the pill would read "0.0u", so treat it as sober. */
    static final double MIN_UNITS = 0.05;

    /** A first pint can leave units on the meter while the tier is still SOBER. */
    static final double BUZZ_UNITS = 0.5;
    static final String BUZZ = "Buzz";
    static final String SOBER = "Sober";

    private BeerStatusRules() {
    }

    /**
     * The label the meter shows for these units. A top-of-the-glass pour can
     * leave 2.4u while the effects tier is still SOBER, and "Sober · 2.4u"
     * contradicts itself; call that sub-Tipsy state a Buzz instead.
     */
    static String label(double units, String tierLabel) {
        if (DrunkTiers.levelFor(units) != 0) {
            return tierLabel;
        }
        return units >= BUZZ_UNITS ? BUZZ : SOBER;
    }

    /** Whether the meter is in the sub-Tipsy Buzz band rather than fully sober. */
    static boolean buzzing(double units) {
        return DrunkTiers.levelFor(units) == 0 && units >= BUZZ_UNITS;
    }

    /**
     * Whether the meter should own the action bar this tick.
     *
     * @param always     {@code beer.status-bar}; refresh every tick while true
     * @param units      effective alcohol units
     * @param tierChanged whether the tier changed since the last tick
     * @param inPub      whether the player is inside the pub radius
     * @param suppressed whether Battle Pit, Darts or Cinema owns the bar
     */
    static boolean visible(boolean always, double units, boolean tierChanged,
                           boolean inPub, boolean suppressed) {
        if (suppressed || units < MIN_UNITS) {
            return false;
        }
        return always || tierChanged || inPub;
    }
}
