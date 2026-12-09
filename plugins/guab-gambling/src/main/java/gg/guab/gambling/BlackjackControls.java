package gg.guab.gambling;

/**
 * Pure hotbar-key mapping for the physical table. Config keys are 1-9 (the
 * numbers printed on the hotbar); any other value disables that action.
 */
final class BlackjackControls {

    enum Action {
        HIT, STAND, DOUBLE, AGAIN
    }

    private BlackjackControls() {
    }

    /**
     * The action bound to a pressed hotbar key, or {@code null} when the key is
     * unbound. Matching order is hit, stand, double, again so a duplicated
     * config value keeps the earlier action predictable.
     */
    static Action actionFor(int hotbarKey, int hitKey, int standKey, int doubleKey, int againKey) {
        if (hotbarKey < 1 || hotbarKey > 9) {
            return null;
        }
        if (hotbarKey == hitKey) {
            return Action.HIT;
        }
        if (hotbarKey == standKey) {
            return Action.STAND;
        }
        if (hotbarKey == doubleKey) {
            return Action.DOUBLE;
        }
        if (hotbarKey == againKey) {
            return Action.AGAIN;
        }
        return null;
    }

    /** Converts the config value (1-9) to a Bukkit hotbar slot (0-8), or -1. */
    static int toSlot(int key) {
        return key >= 1 && key <= 9 ? key - 1 : -1;
    }

    /** Short label printed on the felt token, e.g. {@code HIT 1}. */
    static String label(Action action, int key) {
        String name = switch (action) {
            case HIT -> "HIT";
            case STAND -> "STAND";
            case DOUBLE -> "DOUBLE";
            case AGAIN -> "DEAL";
        };
        return key >= 1 && key <= 9 ? name + " " + key : name;
    }
}
