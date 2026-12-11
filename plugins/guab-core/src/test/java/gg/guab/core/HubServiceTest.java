package gg.guab.core;

import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HubServiceTest {

    private static Plugin plugin() {
        return (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
                new Class<?>[] { Plugin.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "test-plugin";
                    default -> null;
                });
    }

    private static HubTile tile(String id, int order, boolean visible) {
        return HubTile.builder(id)
                .order(order)
                .visible(visible)
                .core(player -> {
                })
                .build();
    }

    private static HubService service() {
        return new HubService(null, null, null, null, null, null);
    }

    private static Player player(boolean mayUseMenu) {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(),
                new Class<?>[] { Player.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "isOnline" -> true;
                    case "hasPermission" -> mayUseMenu;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "test-player";
                    default -> null;
                });
    }

    private static List<String> ids(HubService service) {
        return service.visible(null).stream().map(HubTile::id).toList();
    }

    @Test
    void visibleTilesSortByOrderThenIdAndHideInvisibleOnes() {
        HubService service = service();
        Plugin owner = plugin();
        Plugin other = plugin();

        service.register(owner, tile("zeta", 20, true));
        service.register(owner, tile("alpha", 20, true));
        service.register(owner, tile("hidden", 10, false));
        service.register(other, tile("beta", 10, true));

        assertEquals(List.of("beta", "alpha", "zeta"), ids(service));
    }

    @Test
    void unregisterRemovesOnlyThatOwnersTiles() {
        HubService service = service();
        Plugin first = plugin();
        Plugin second = plugin();

        service.register(first, tile("settings", 10, true));
        service.register(first, tile("points", 20, true));
        service.register(second, tile("casino", 30, true));

        service.unregister(first);
        assertEquals(List.of("casino"), ids(service));

        service.unregister(first);
        assertEquals(List.of("casino"), ids(service));
        assertTrue(service.tile(null, "settings").isEmpty());
    }

    @Test
    void theSameOwnerCanReplaceATileOnReload() {
        HubService service = service();
        Plugin owner = plugin();

        service.register(owner, tile("points", 20, true));
        service.register(owner, tile("points", 5, true));

        assertEquals(List.of("points"), ids(service));
        assertEquals(5, service.visible(null).getFirst().order());
    }

    @Test
    void anotherOwnerCannotStealATileId() {
        HubService service = service();
        Plugin first = plugin();
        Plugin second = plugin();

        service.register(first, tile("points", 20, true));

        assertThrows(IllegalArgumentException.class,
                () -> service.register(second, tile("points", 10, true)));
        assertEquals(List.of("points"), ids(service));
    }

    @Test
    void activationRequiresMenuPermission() {
        HubService service = service();
        AtomicBoolean ran = new AtomicBoolean();
        HubTile tile = HubTile.builder("points").core(target -> ran.set(true)).build();

        assertFalse(service.activate(player(false), tile),
                "a forged click without guab.menu.use must not activate a tile");
        assertFalse(ran.get());

        assertTrue(service.activate(player(true), tile));
        assertTrue(ran.get());
    }

    @Test
    void hiddenTilesAreNotAvailableById() {
        HubService service = service();
        Plugin owner = plugin();

        service.register(owner, tile("secret", 10, false));

        assertTrue(service.tile(null, "secret").isEmpty());
        assertTrue(service.tile(null, "missing").isEmpty());
        assertTrue(service.tile(null, "  ").isEmpty());
    }
}
