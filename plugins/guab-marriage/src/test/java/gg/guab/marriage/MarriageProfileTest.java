package gg.guab.marriage;

import gg.guab.core.ProfileService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The Profile section is pure formatting, so it is checked without a server. */
class MarriageProfileTest {

    private static final long DAY = 86_400_000L;
    private static final UUID LOW = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID HIGH = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
    private static final long SINCE = Instant.parse("2020-01-01T12:00:00Z").toEpochMilli();
    private static final ZoneOffset ZONE = ZoneOffset.UTC;

    private static MarriageRecord record(MarriageRecord.Home home) {
        return new MarriageRecord(LOW, HIGH, "Low", "High", SINCE, true, home);
    }

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    private static List<String> lines(ProfileService.Section section) {
        return section.lines().stream()
                .map(MarriageProfileTest::plain)
                .toList();
    }

    @Test
    void unmarriedSectionHasOneShopLine() {
        ProfileService.Section section = MarriageProfile.buildSection(
                LOW, null, false, SINCE + 9L * DAY, ZONE, false);

        assertEquals(40, section.order());
        assertEquals("Marriage", plain(section.title()));
        assertEquals(List.of("Not married. Buy an Engagement Ring in /shop."),
                lines(section));
    }

    @Test
    void marriedSectionShowsPartnerOnlineAndHome() {
        MarriageRecord.Home home = new MarriageRecord.Home(
                "world", 1.5, 64.0, -3.5, 0.0f, 0.0f);
        ProfileService.Section section = MarriageProfile.buildSection(
                LOW, record(home), true, SINCE + 3L * DAY, ZONE, false);

        assertEquals(40, section.order());
        assertEquals("Marriage", plain(section.title()));
        assertEquals(List.of(
                "Partner: High (online)",
                "Married since 1 Jan 2020 · 3 days",
                "Home: world 1.5, 64.0, -3.5",
                "Spouse PvP: peaceful"), lines(section));
    }

    @Test
    void marriedSectionShowsOfflinePartnerNoHomeAndAllowedPvp() {
        ProfileService.Section section = MarriageProfile.buildSection(
                HIGH, record(null), false, SINCE + DAY, ZONE, true);

        assertEquals(List.of(
                "Partner: Low (offline)",
                "Married since 1 Jan 2020 · 1 day",
                "Home: not set",
                "Spouse PvP: allowed here"), lines(section));
    }

    @Test
    void blankPartnerNameAndHomeWorldStayReadable() {
        MarriageRecord.Home blankHome = new MarriageRecord.Home(
                "  ", 0.0, 0.0, 0.0, 0.0f, 0.0f);
        MarriageRecord nameless = new MarriageRecord(LOW, HIGH, " ", " ", SINCE, false, blankHome);

        assertEquals(List.of(
                "Partner: unknown (offline)",
                "Married since 1 Jan 2020 · 0 days",
                "Home: not set",
                "Spouse PvP: peaceful"),
                lines(MarriageProfile.buildSection(LOW, nameless, false, SINCE, ZONE, false)));
    }
}
