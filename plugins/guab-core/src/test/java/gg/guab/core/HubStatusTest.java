package gg.guab.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HubStatusTest {

    /** The status suppliers in these tests never touch the player. */
    private static Player player() {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(),
                new Class<?>[] { Player.class },
                (proxy, method, args) -> null);
    }

    private static HubTile tile(String id, String label, Component status) {
        HubTile.Builder builder = HubTile.builder(id)
                .label(label)
                .core(player -> {
                });
        if (status != null) {
            builder.status(player -> status);
        }
        return builder.build();
    }

    private static List<String> text(List<Component> components) {
        return components.stream()
                .map(component -> PlainTextComponentSerializer.plainText().serialize(component))
                .toList();
    }

    @Test
    void liveStatesArePrefixedWithTheirLabelsAndIncludeEveryTile() {
        List<HubTile> tiles = List.of(
                tile("pub", "Pub", Component.text("Sober")),
                tile("casino", "Casino", Component.text("Closed")),
                tile("creeper", "Creeper PvP", Component.text("Open")),
                tile("darts", "Darts", Component.text("Idle")),
                tile("marriage", "Marriage", Component.text("Single")),
                tile("points", "Points", null));

        assertEquals(List.of(
                        "Pub: Sober",
                        "Casino: Closed",
                        "Creeper PvP: Open",
                        "Darts: Idle",
                        "Marriage: Single"),
                text(HubStatus.liveStates(tiles, player())));
    }

    @Test
    void blankMissingAndBrokenStatusesAreSkipped() {
        HubTile empty = HubTile.builder("empty")
                .label("Empty")
                .status(player -> Component.empty())
                .core(player -> {
                })
                .build();
        HubTile broken = HubTile.builder("broken")
                .label("Broken")
                .status(player -> {
                    throw new IllegalStateException("no status");
                })
                .core(player -> {
                })
                .build();
        HubTile missing = tile("missing", "Missing", null);

        assertTrue(HubStatus.liveStates(List.of(empty, broken, missing), player()).isEmpty());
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

        assertEquals(List.of("creeper: Open"),
                text(HubStatus.liveStates(List.of(tile), player())));
    }
}
