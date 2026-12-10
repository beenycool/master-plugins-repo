package gg.guab.items;

/**
 * Pure decision table for how a tagged pint is drunk.
 *
 * <p>Vanilla is only safe when the client can actually enter the item-use
 * state. GrimAC watches that state through the server's item-use packets; if
 * the client refuses to start a use (for example because of a local item
 * cooldown) while the server still sees a CONSUMABLE item, Grim keeps
 * simulating the 0.2x slow and flags NoSlow until the player changes slot. A
 * pint without CONSUMABLE never puts the client into that state, so it has to
 * be drunk by the plugin instead.</p>
 */
public final class BeerUse {

    private BeerUse() {
    }

    /** Which code path should handle this right-click. */
    public enum Path {
        /** Not one of our pints; another listener owns the click. */
        NOT_BEER,
        /** The client can start a normal vanilla CONSUMABLE use. */
        VANILLA,
        /** The client cannot use it; consume one and apply the pint server-side. */
        MANUAL
    }

    public static Path pathFor(boolean taggedBeer, boolean hasConsumable) {
        if (!taggedBeer) {
            return Path.NOT_BEER;
        }
        return hasConsumable ? Path.VANILLA : Path.MANUAL;
    }

    /**
     * True when a genuine pint predates the current component set. A pint with
     * a USE_COOLDOWN component is deliberately included: that component is what
     * lets the client refuse a use while Grim still believes one started.
     */
    public static boolean needsUpgrade(boolean hasConsumable, boolean hasFood,
                                       boolean hasUseCooldown, boolean hasUseEffects) {
        return !hasConsumable || !hasFood || !hasUseEffects || hasUseCooldown;
    }

    /** Convert server-side cooldown millis to the rounded-up ticks the client uses. */
    public static int cooldownTicks(long millis) {
        if (millis <= 0L) {
            return 0;
        }
        long ticks = millis / 50L + (millis % 50L == 0L ? 0L : 1L);
        return (int) Math.min(Integer.MAX_VALUE, ticks);
    }
}
