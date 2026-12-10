package gg.guab.items;

import gg.guab.core.ProfileService;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ItemsProfileTest {

    private static String plain(net.kyori.adventure.text.Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    @Test
    void thePubLineNamesPintsUnitsAndTier() {
        assertEquals("3 pints · 2.4u · Tipsy", ItemsProfile.pubLine(3, 2.4, "Tipsy"));
        assertEquals("1 pint · 0.0u · Sober", ItemsProfile.pubLine(1, 0.0, null));
        assertEquals("0 pints · 0.0u · Sober", ItemsProfile.pubLine(-2, -1.0, " "));
    }

    @Test
    void thePubSectionKeepsItsOrderAndTitle() {
        ProfileService.Section pub = ItemsProfile.pubSection(3, 2.4, "Tipsy");
        assertEquals(20, pub.order());
        assertEquals("Pub", plain(pub.title()));
        assertEquals(List.of("3 pints · 2.4u · Tipsy"),
                pub.lines().stream().map(ItemsProfileTest::plain).toList());
    }
}
