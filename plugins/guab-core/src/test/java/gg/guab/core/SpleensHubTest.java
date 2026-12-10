package gg.guab.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpleensHubTest {

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    private static List<String> labels(List<SpleensHub.Bridge> commands) {
        return commands.stream().map(SpleensHub.Bridge::label).toList();
    }

    private static List<String> commandLines(List<SpleensHub.Bridge> commands) {
        return commands.stream().map(SpleensHub.Bridge::command).toList();
    }

    @Test
    void theTileIsSpleensAtOrderFiftyFiveWithItsStatus() {
        HubTile tile = new SpleensHub(null, null).tile();

        assertEquals("spleens", tile.id());
        assertEquals(55, tile.order());
        assertEquals("Spleens", plain(tile.label(null)));
        assertEquals("Shop, roulette, parkour and Plinko.", plain(tile.tooltip(null)));
        assertEquals("Shop / Roulette / Parkour", plain(tile.status(null)));
        assertTrue(tile.visible(null));
        assertInstanceOf(HubAction.Core.class, tile.action());
    }

    @Test
    void nonAdminsGetThreeCommandsAndThePlinkoHint() {
        List<SpleensHub.Bridge> commands = SpleensHub.commands(false);

        assertEquals(List.of("Shop", "Roulette", "Parkour"), labels(commands));
        assertEquals(List.of("shop", "sroulette open", "sparkour list"),
                commandLines(commands));
        assertTrue(commands.stream().noneMatch(SpleensHub.Bridge::adminOnly));
        assertTrue(SpleensHub.showPlinkoHint(false));
        assertFalse(SpleensHub.showPlinkoHint(true));
    }

    @Test
    void adminsAlsoGetThePlinkoHelpButton() {
        List<SpleensHub.Bridge> commands = SpleensHub.commands(true);

        assertEquals(4, commands.size());
        SpleensHub.Bridge plinko = commands.getLast();
        assertEquals("Plinko help", plinko.label());
        assertEquals("splinko help", plinko.command());
        assertTrue(plinko.adminOnly());
        assertFalse(SpleensHub.showPlinkoHint(true));
    }
}
