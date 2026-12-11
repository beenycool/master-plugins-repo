package gg.guab.core;

import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Registry and entry point for the {@code /guab} hub. Feature plugins register
 * immutable {@link HubTile}s here from {@code onEnable}; the registry is
 * thread-safe and the service drops every tile owned by a plugin when that
 * plugin disables.
 *
 * <p>Feature plugins should fetch this through Bukkit's services manager:
 * {@code getServer().getServicesManager().load(HubService.class)}.</p>
 */
public final class HubService {

    /** Every hub-owned custom-click key lives under this namespace. */
    public static final String NAMESPACE = "guab";

    /** The core hub key used for its own tiles. */
    public static final Key HUB_KEY = Key.key(NAMESPACE, "hub");

    /** Permission required to open the hub and to activate any tile. */
    public static final String PERMISSION = "guab.menu.use";

    /**
     * The travel menu shows at most six tiles: the three venue tiles, Services
     * and Spleens. Visible tiles are sorted by order then id; extras are dropped
     * with one warning.
     */
    public static final int MAX_TILES = 6;

    private final Plugin plugin;
    private final PointsService points;
    private final StatsService stats;
    private final PlayerPreferencesStore preferences;
    private final ActivityService activity;
    private final Consumer<Player> hudRefresh;
    private final Map<String, Registration> tiles = new ConcurrentHashMap<>();
    /** Owner identity, not equals: two plugin instances with the same name stay separate. */
    private final Map<Plugin, Set<String>> owners = new IdentityHashMap<>();
    private final AtomicBoolean overflowWarned = new AtomicBoolean();

    public HubService(GuabCorePlugin plugin, Consumer<Player> hudRefresh) {
        this(plugin, plugin.points(), plugin.stats(), plugin.preferences(), plugin.activity(),
                hudRefresh);
    }

    HubService(Plugin plugin, PointsService points, StatsService stats,
               PlayerPreferencesStore preferences, ActivityService activity,
               Consumer<Player> hudRefresh) {
        this.plugin = plugin;
        this.points = points;
        this.stats = stats;
        this.preferences = preferences;
        this.activity = activity;
        this.hudRefresh = hudRefresh;
    }

    /**
     * Registers (or replaces) a tile for the owner. Registering an id that is
     * already owned by a different plugin is rejected so one feature cannot
     * silently steal another's button.
     */
    public void register(Plugin owner, HubTile tile) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(tile, "tile");
        Registration registration = new Registration(owner, tile);
        synchronized (owners) {
            while (true) {
                Registration existing = tiles.putIfAbsent(tile.id(), registration);
                if (existing == null) {
                    break;
                }
                if (existing.owner() != owner) {
                    throw new IllegalArgumentException("Hub tile id is already registered: "
                            + tile.id());
                }
                if (tiles.replace(tile.id(), existing, registration)) {
                    break;
                }
            }
            owners.computeIfAbsent(owner, key -> new HashSet<>()).add(tile.id());
        }
    }

    /** Removes every tile owned by the plugin. Safe to call more than once. */
    public void unregister(Plugin owner) {
        if (owner == null) {
            return;
        }
        synchronized (owners) {
            Set<String> ids = owners.remove(owner);
            if (ids == null) {
                return;
            }
            for (String id : ids) {
                Registration registration = tiles.get(id);
                if (registration != null && registration.owner() == owner) {
                    tiles.remove(id, registration);
                }
            }
        }
    }

    /** Visible tiles for this player, sorted by order and then id. */
    public List<HubTile> visible(Player player) {
        List<HubTile> visible = new ArrayList<>();
        for (Registration registration : tiles.values()) {
            HubTile tile = registration.tile();
            try {
                if (tile.visible(player)) {
                    visible.add(tile);
                }
            } catch (RuntimeException exception) {
                warn("Hub tile '" + tile.id() + "' visibility failed: "
                        + exception.getMessage());
            }
        }
        visible.sort(Comparator.comparingInt(HubTile::order).thenComparing(HubTile::id));
        return List.copyOf(visible);
    }

    /** A visible tile by id, or empty when it is unknown or hidden. */
    public Optional<HubTile> tile(Player player, String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        Registration registration = tiles.get(id.trim().toLowerCase(Locale.ROOT));
        if (registration == null) {
            return Optional.empty();
        }
        HubTile tile = registration.tile();
        try {
            return tile.visible(player) ? Optional.of(tile) : Optional.empty();
        } catch (RuntimeException exception) {
            warn("Hub tile '" + tile.id() + "' visibility failed: " + exception.getMessage());
            return Optional.empty();
        }
    }

    /** Opens the hub for the player; main-thread safe. */
    public void open(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        if (!player.hasPermission(PERMISSION)) {
            player.sendMessage(GuabMessages.error("Guab",
                    "You need " + PERMISSION + " to open the menu."));
            return;
        }
        onMainThread(() -> new GuabHubDialog(this).open(player));
    }

    /**
     * Activates a tile. Core tiles run their handler; custom tiles dispatch the
     * static key and payload so {@code /guab <tile>} and a real button click use
     * exactly the same path.
     */
    public boolean activate(Player player, HubTile tile) {
        if (player == null || tile == null || !player.isOnline()) {
            return false;
        }
        // A client can forge any guab:* custom click, so activation never trusts
        // the fact that a dialog was shown: the permission is checked again here.
        if (!player.hasPermission(PERMISSION)) {
            return false;
        }
        if (plugin != null && !Bukkit.isPrimaryThread()) {
            plugin.getServer().getScheduler().runTask(plugin, () -> activate(player, tile));
            return true;
        }
        HubAction action = tile.action();
        if (action instanceof HubAction.Core core) {
            onMainThread(() -> core.handler().accept(player));
            return true;
        }
        if (action instanceof HubAction.CustomClick custom) {
            return dispatchCustom(player, custom);
        }
        return false;
    }

    /** Refreshes the HUD after the settings dialog saves. */
    public void refreshHud(Player player) {
        if (hudRefresh != null) {
            hudRefresh.accept(player);
        }
    }

    Plugin plugin() {
        return plugin;
    }

    PointsService points() {
        return points;
    }

    StatsService stats() {
        return stats;
    }

    PlayerPreferencesStore preferences() {
        return preferences;
    }

    ActivityService activity() {
        return activity;
    }

    private boolean dispatchCustom(Player player, HubAction.CustomClick action) {
        if (HUB_KEY.equals(action.key())) {
            Optional<HubPayload.Data> payload = HubPayload.decode(action.payload());
            if (payload.isEmpty()) {
                warn("Ignored a malformed core hub payload.");
                return false;
            }
            Optional<HubTile> target = tile(player, payload.get().tile());
            if (target.isEmpty() || !(target.get().action() instanceof HubAction.Core)) {
                warn("Ignored a hub payload for unavailable core tile '"
                        + payload.get().tile() + "'.");
                return false;
            }
            return activate(player, target.get());
        }
        if (plugin == null) {
            return false;
        }
        try {
            PlayerCustomClickEvent event = new SyntheticClick(player, action.key(),
                    action.payload());
            plugin.getServer().getPluginManager().callEvent(event);
            return true;
        } catch (RuntimeException exception) {
            warn("Could not route hub tile '" + action.key() + "': "
                    + exception.getMessage());
            return false;
        }
    }

    private void onMainThread(Runnable task) {
        if (plugin == null || Bukkit.isPrimaryThread()) {
            task.run();
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin, task);
    }

    /** Logs one warning per service lifetime when the dialog overflows. */
    void warnTileOverflow(int visibleCount) {
        if (!overflowWarned.compareAndSet(false, true)) {
            return;
        }
        warn("The hub has " + visibleCount + " visible tiles; only the first "
                + MAX_TILES + " are shown. Reorder or unregister the extras.");
    }

    private void warn(String message) {
        if (plugin != null) {
            plugin.getLogger().warning(message);
        }
    }

    private record Registration(Plugin owner, HubTile tile) {
    }

    /**
     * A synthetic click used only by {@code /guab <tile>} for feature-owned
     * tiles. The payload is the one the feature registered, so its listener sees
     * exactly the same data as a real button press.
     */
    private static final class SyntheticClick extends PlayerCustomClickEvent {

        private final BinaryTagHolder tag;
        private final DialogResponseView response;

        private SyntheticClick(Player player, Key key, BinaryTagHolder tag) {
            super(key, player.getConnection());
            this.tag = tag;
            this.response = EmptyResponse.INSTANCE;
        }

        @Override
        public BinaryTagHolder getTag() {
            return tag;
        }

        @Override
        public DialogResponseView getDialogResponseView() {
            return response;
        }
    }

    private enum EmptyResponse implements DialogResponseView {
        INSTANCE;

        @Override
        public BinaryTagHolder payload() {
            return BinaryTagHolder.binaryTagHolder("{}");
        }

        @Override
        public String getText(String key) {
            return null;
        }

        @Override
        public Boolean getBoolean(String key) {
            return null;
        }

        @Override
        public Float getFloat(String key) {
            return null;
        }
    }
}
