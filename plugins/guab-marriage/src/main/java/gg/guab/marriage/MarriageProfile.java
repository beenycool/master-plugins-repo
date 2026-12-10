package gg.guab.marriage;

import gg.guab.core.ProfileService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * The read-only Marriage section on the core Profile page. It never runs a
 * command; the rings remain the only player entry point.
 */
final class MarriageProfile implements ProfileService.Contributor {

    static final int ORDER = 40;
    static final String TITLE = "Marriage";
    static final String UNMARRIED_LINE = "Not married. Buy an Engagement Ring in /shop.";

    private final GuabMarriagePlugin plugin;

    MarriageProfile(GuabMarriagePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public ProfileService.Section section(Player player) {
        if (player == null || !player.isOnline() || plugin == null || plugin.store() == null) {
            return null;
        }
        MarriageRecord record;
        try {
            record = plugin.store().find(player.getUniqueId());
        } catch (RuntimeException exception) {
            return null;
        }
        boolean partnerOnline = false;
        boolean spousePvpAllowed = false;
        if (record != null) {
            try {
                UUID partnerId = record.other(player.getUniqueId());
                Player partner = partnerId == null ? null : Bukkit.getPlayer(partnerId);
                partnerOnline = partner != null && partner.isOnline();
                spousePvpAllowed = MarriagePvp.spouseCombatZone(player);
            } catch (RuntimeException exception) {
                // A cosmetic section must never block the rest of the Profile page.
            }
        }
        return buildSection(player.getUniqueId(), record, partnerOnline,
                System.currentTimeMillis(), ZoneId.systemDefault(), spousePvpAllowed);
    }

    /** Pure formatting so the section can be checked without a running server. */
    static ProfileService.Section buildSection(UUID playerId, MarriageRecord record,
                                               boolean partnerOnline, long now, ZoneId zone,
                                               boolean spousePvpAllowed) {
        List<Component> lines = new ArrayList<>();
        if (record == null) {
            lines.add(Component.text(UNMARRIED_LINE, NamedTextColor.GRAY));
            return new ProfileService.Section(ORDER, Component.text(TITLE), lines);
        }

        String partnerName = clean(record.otherName(playerId));
        lines.add(Component.text("Partner: ", NamedTextColor.GRAY)
                .append(Component.text(partnerName.isEmpty() ? "unknown" : partnerName,
                        NamedTextColor.LIGHT_PURPLE))
                .append(Component.text(partnerOnline ? " (online)" : " (offline)",
                        NamedTextColor.GRAY)));

        lines.add(Component.text("Married since ", NamedTextColor.GRAY)
                .append(Component.text(MarriageRecord.formatDate(record.since(), zone),
                        NamedTextColor.WHITE))
                .append(Component.text(" · ", NamedTextColor.DARK_GRAY))
                .append(Component.text(record.daysLabel(now), NamedTextColor.LIGHT_PURPLE)));

        lines.add(Component.text("Home: ", NamedTextColor.GRAY)
                .append(Component.text(homeLabel(record.home()), NamedTextColor.AQUA)));

        lines.add(Component.text("Spouse PvP: ", NamedTextColor.GRAY)
                .append(Component.text(spousePvpAllowed ? "allowed here" : "peaceful",
                        spousePvpAllowed ? NamedTextColor.GREEN : NamedTextColor.WHITE)));

        return new ProfileService.Section(ORDER, Component.text(TITLE), lines);
    }

    static String homeLabel(MarriageRecord.Home home) {
        if (home == null || home.world() == null || home.world().isBlank()) {
            return "not set";
        }
        return home.world() + " " + String.format(Locale.ROOT,
                "%.1f, %.1f, %.1f", home.x(), home.y(), home.z());
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
