package gg.guab.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class HubStatusTest {

    /** The status suppliers in these tests never touch the player. */
    private static Player player() {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(),
                new Class<?>[] { Player.class },
                (proxy, method, args) -> null);
    }

    private static String text(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    @Test
    void aBrokenLabelFallsBackToTheTileId() {
        HubTile tile = HubTile.builder("creeper")
                .label(player -> {
                    throw new IllegalStateException("no label");
                })
                .status(player -> Component.text("Open"))
                .core(player -> {
                })
                .build();

        assertEquals("creeper", text(HubStatus.label(tile, player())));
    }

    @Test
    void aWorkingLabelIsReturnedAsIs() {
        HubTile tile = HubTile.builder("pub")
                .label("Pub")
                .core(player -> {
                })
                .build();

        assertEquals("Pub", text(HubStatus.label(tile, player())));
    }

    @Test
    void aBrokenStatusIsNullRatherThanThrowing() {
        HubTile tile = HubTile.builder("casino")
                .status(player -> {
                    throw new IllegalStateException("no status");
                })
                .core(player -> {
                })
                .build();

        assertNull(HubStatus.status(tile, player()));
    }
}
