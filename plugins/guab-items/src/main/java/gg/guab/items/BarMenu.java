package gg.guab.items;

import java.util.List;

/**
 * The four taps on the bar dialog. Styles are grouped once, in pure Java, so the
 * dialog never has to guess where a pint belongs and a unit test can pin the
 * grouping down.
 */
public final class BarMenu {

    /** A page of the two-step bar menu. */
    public enum Group {
        LAGERS("Draught lagers", "Cold, fizzy and on every table."),
        STOUTS_ALES_CIDER("Stouts, ales & cider", "The proper pints, served warm where required."),
        SPECIALS("Specials & milk", "Alcohol-free, the cursed cocktail and a sober-up."),
        ROUNDS("Rounds & contracts", "Buy for the room or hire a rickroll.");

        private final String label;
        private final String blurb;

        Group(String label, String blurb) {
            this.label = label;
            this.blurb = blurb;
        }

        public String label() {
            return label;
        }

        public String blurb() {
            return blurb;
        }
    }

    private static final List<String> LAGERS = List.of("lager");
    private static final List<String> STOUTS_ALES_CIDER = List.of("stout", "ale", "cider");
    private static final List<String> SPECIALS = List.of("alcohol_free", "baileys_lime");

    private BarMenu() {
    }

    /** The page a style belongs to. Unknown styles fall back to the lager tap. */
    public static Group groupOf(String styleId) {
        String id = styleId == null ? "" : styleId.trim().toLowerCase(java.util.Locale.ROOT)
                .replace('-', '_')
                .replace(' ', '_');
        if (STOUTS_ALES_CIDER.contains(id)) {
            return Group.STOUTS_ALES_CIDER;
        }
        if (SPECIALS.contains(id)) {
            return Group.SPECIALS;
        }
        return Group.LAGERS;
    }

    /** Style ids listed on a page, in tap order. Rounds has no beer styles. */
    public static List<String> styles(Group group) {
        return switch (group) {
            case LAGERS -> LAGERS;
            case STOUTS_ALES_CIDER -> STOUTS_ALES_CIDER;
            case SPECIALS -> SPECIALS;
            case ROUNDS -> List.of();
        };
    }

    /** The label used by the one-click "same again" button. */
    public static String againLabel(String brandName, int amount) {
        String name = brandName == null || brandName.isBlank() ? "house pint" : brandName;
        return "Same again · " + amount + "x " + name;
    }
}
