package gg.guab.items;

import net.kyori.adventure.text.format.NamedTextColor;

import java.util.Locale;

/**
 * Short labels for the floating text above a dart impact. Kept pure so the
 * exact strings ("T20", "BULL 50", "BUST") are covered by a unit test.
 */
public final class DartImpact {

    private DartImpact() {
    }

    /** The floating label for a throw, or null when there is nothing to show. */
    public static String label(DartsGeometry.Hit hit, DartsGame.Kind kind) {
        if (kind == DartsGame.Kind.BUST) {
            return "BUST";
        }
        if (kind == DartsGame.Kind.CHECKOUT) {
            return "CHECKOUT";
        }
        if (hit == null || hit.score() == 0) {
            return "MISS";
        }
        if (hit.score() == 50) {
            return "BULL 50";
        }
        if (hit.number() == 25) {
            return "BULL 25";
        }
        return hit.label() == null ? String.valueOf(hit.score()) : hit.label().toUpperCase(Locale.ROOT);
    }

    public static NamedTextColor colour(String label) {
        if (label == null) {
            return NamedTextColor.GRAY;
        }
        return switch (label) {
            case "BUST" -> NamedTextColor.RED;
            case "MISS" -> NamedTextColor.GRAY;
            case "CHECKOUT", "BULL 50" -> NamedTextColor.GOLD;
            case "BULL 25" -> NamedTextColor.YELLOW;
            default -> NamedTextColor.WHITE;
        };
    }
}
