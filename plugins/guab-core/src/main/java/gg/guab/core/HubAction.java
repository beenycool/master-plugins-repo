package gg.guab.core;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import org.bukkit.entity.Player;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * What a hub tile does when it is clicked or selected from {@code /guab <tile>}.
 *
 * <p>A core tile carries a static handler. A feature tile carries a custom-click
 * key and payload instead, so the feature plugin can own the code and this
 * module never references it.</p>
 */
public sealed interface HubAction permits HubAction.Core, HubAction.CustomClick {

    /** A tile handled inside GuabCore (services, spleens, hub-owned screens). */
    record Core(Consumer<Player> handler) implements HubAction {

        public Core {
            Objects.requireNonNull(handler, "handler");
        }
    }

    /**
     * A tile routed through {@code PlayerCustomClickEvent}. The key and payload
     * are static dialog data, not per-player callbacks.
     */
    record CustomClick(Key key, BinaryTagHolder payload) implements HubAction {

        public CustomClick {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(payload, "payload");
        }
    }

    static HubAction core(Consumer<Player> handler) {
        return new Core(handler);
    }

    static HubAction custom(Key key, BinaryTagHolder payload) {
        return new CustomClick(key, payload);
    }
}
