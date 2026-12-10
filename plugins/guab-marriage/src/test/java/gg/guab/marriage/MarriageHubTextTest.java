package gg.guab.marriage;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The hub tile wording is pure, so it is checked without a running server. */
class MarriageHubTextTest {

    private static final long DAY = 86_400_000L;
    private static final UUID LOW = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID HIGH = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
    private static final long SINCE = Instant.parse("2020-01-01T12:00:00Z").toEpochMilli();

    private static MarriageRecord record(MarriageRecord.Home home) {
        return new MarriageRecord(LOW, HIGH, "Low", "High", SINCE, true, home);
    }

    @Test
    void labelNamesThePartnerOnlyWhenMarried() {
        assertEquals("Marriage", MarriageHubText.labelText(null));
        assertEquals("Marriage", MarriageHubText.labelText("  "));
        assertEquals("Marriage · High", MarriageHubText.labelText("High"));
    }

    @Test
    void unmarriedTooltipPointsAtTheShop() {
        assertEquals("Buy an Engagement Ring from the shop and right-click a player.",
                MarriageHubText.tooltipText(null, SINCE + 3L * DAY, ZoneOffset.UTC));
    }

    @Test
    void marriedTooltipShowsDateDaysAndHomeState() {
        assertEquals("Married 1 Jan 2020 · 3 days · No home yet",
                MarriageHubText.tooltipText(record(null), SINCE + 3L * DAY, ZoneOffset.UTC));

        MarriageRecord.Home home = new MarriageRecord.Home(
                "world", 1.5, 64.0, -3.5, 0.0f, 0.0f);
        assertEquals("Married 1 Jan 2020 · 1 day · Home world 1.5, 64.0, -3.5",
                MarriageHubText.tooltipText(record(home), SINCE + DAY, ZoneOffset.UTC));
    }

    @Test
    void statusIsSingleOrTogether() {
        assertEquals("Single", MarriageHubText.statusText(null, SINCE));
        assertEquals("Together 0 days", MarriageHubText.statusText(record(null), SINCE));
        assertEquals("Together 3 days",
                MarriageHubText.statusText(record(null), SINCE + 3L * DAY));
    }
}
