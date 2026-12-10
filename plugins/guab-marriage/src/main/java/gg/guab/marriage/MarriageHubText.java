package gg.guab.marriage;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import java.time.ZoneId;
import java.util.Locale;
import java.util.UUID;

/**
 * The live text behind the {@code marriage} hub tile.
 *
 * <p>The strings are deliberately free of Bukkit types so the label, tooltip
 * and status strip can be tested without a running server. The tile callbacks
 * only add colours and the current clock.</p>
 */
final class MarriageHubText {

    static final String LABEL = "Marriage";
    static final String UNMARRIED_TOOLTIP =
            "Buy an Engagement Ring from the shop and right-click a player.";

    private MarriageHubText() {
    }

    /** {@code Marriage · Partner} when married, otherwise just {@code Marriage}. */
    static String labelText(String partnerName) {
        String partner = clean(partnerName);
        return partner.isEmpty() ? LABEL : LABEL + " · " + partner;
    }

    static Component label(MarriageRecord record, UUID player) {
        String partner = record == null ? null : record.otherName(player);
        if (clean(partner).isEmpty()) {
            return Component.text(LABEL, NamedTextColor.LIGHT_PURPLE);
        }
        return Component.text(LABEL, NamedTextColor.LIGHT_PURPLE)
                .append(Component.text(" · ", NamedTextColor.DARK_GRAY))
                .append(Component.text(clean(partner), NamedTextColor.WHITE));
    }

    /**
     * Married: wedding date, days together and the home state. Unmarried: the
     * one line that leads the player to the shop.
     */
    static String tooltipText(MarriageRecord record, long now, ZoneId zone) {
        if (record == null) {
            return UNMARRIED_TOOLTIP;
        }
        return "Married " + MarriageRecord.formatDate(record.since(), zone)
                + " · " + record.daysLabel(now) + " · " + homeLabel(record.home());
    }

    static Component tooltip(MarriageRecord record, long now, ZoneId zone) {
        return Component.text(tooltipText(record, now, zone), NamedTextColor.GRAY);
    }

    /** The compact status strip: {@code Single} or {@code Together N days}. */
    static String statusText(MarriageRecord record, long now) {
        return record == null ? "Single" : "Together " + record.daysLabel(now);
    }

    static Component status(MarriageRecord record, long now) {
        if (record == null) {
            return Component.text("Single", NamedTextColor.GRAY);
        }
        return Component.text("Together ", NamedTextColor.GRAY)
                .append(Component.text(record.daysLabel(now), NamedTextColor.LIGHT_PURPLE));
    }

    static String homeLabel(MarriageRecord.Home home) {
        if (home == null || home.world() == null || home.world().isBlank()) {
            return "No home yet";
        }
        return "Home " + home.world() + " " + String.format(Locale.ROOT,
                "%.1f, %.1f, %.1f", home.x(), home.y(), home.z());
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
