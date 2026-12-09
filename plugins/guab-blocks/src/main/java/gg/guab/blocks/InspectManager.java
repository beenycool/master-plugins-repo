package gg.guab.blocks;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Admin-only inspector overlay.
 *
 * <p>Markers are {@link BlockDisplay} cubes spawned with
 * {@code setVisibleByDefault(false)} and then shown to the inspecting admin via
 * {@link Player#showEntity}. No other player ever receives the entity, so the
 * overlay is genuinely per-viewer rather than a glow that leaks.</p>
 */
final class InspectManager {

    private static final int MAX_MARKERS = 512;

    private final GuabBlocksPlugin plugin;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final BukkitTask refreshTask;

    InspectManager(GuabBlocksPlugin plugin) {
        this.plugin = plugin;
        int ticks = Math.max(10, plugin.config().inspectRefreshTicks());
        this.refreshTask = Bukkit.getScheduler().runTaskTimer(plugin, this::refreshAll, ticks, ticks);
    }

    boolean isInspecting(Player player) {
        return player != null && sessions.containsKey(player.getUniqueId());
    }

    /** Toggles the overlay and returns true when it was switched on. */
    boolean toggle(Player player) {
        if (player == null) {
            return false;
        }
        if (sessions.containsKey(player.getUniqueId())) {
            forget(player);
            return false;
        }
        Session session = new Session(player.getWorld().getName());
        sessions.put(player.getUniqueId(), session);
        refresh(player);
        return true;
    }

    void refresh(Player player) {
        Session session = player == null ? null : sessions.get(player.getUniqueId());
        if (session == null || !player.isOnline()) {
            return;
        }
        String worldName = player.getWorld().getName();
        if (!session.world.equals(worldName)) {
            clearMarkers(player, session);
            session.world = worldName;
        }

        double range = plugin.config().inspectRangeBlocks();
        double rangeSquared = range * range;
        Location eye = player.getLocation();
        Map<String, BlockDisplay> keep = new HashMap<>();

        for (PrankBlock entry : plugin.blocks().all()) {
            if (!BlockStore.normalizeWorld(entry.world()).equals(BlockStore.normalizeWorld(worldName))) {
                continue;
            }
            Location center = new Location(player.getWorld(),
                    entry.x() + 0.5, entry.y() + 0.5, entry.z() + 0.5);
            if (center.distanceSquared(eye) > rangeSquared) {
                continue;
            }
            if (!player.getWorld().isChunkLoaded(entry.x() >> 4, entry.z() >> 4)) {
                continue;
            }
            Block block = center.getBlock();

            BlockDisplay marker = session.markers.get(entry.key());
            if (marker != null && marker.isValid()) {
                marker.setBlock(displayData(block));
                keep.put(entry.key(), marker);
                continue;
            }

            if (keep.size() >= MAX_MARKERS) {
                continue;
            }
            BlockDisplay spawned = spawnMarker(player, center, displayData(block), entry.type());
            if (spawned != null) {
                keep.put(entry.key(), spawned);
            }
        }

        for (Map.Entry<String, BlockDisplay> entry : List.copyOf(session.markers.entrySet())) {
            if (!keep.containsKey(entry.getKey())) {
                remove(entry.getValue());
            }
        }
        session.markers.clear();
        session.markers.putAll(keep);
    }

    void refreshAll() {
        for (UUID id : List.copyOf(sessions.keySet())) {
            Player player = Bukkit.getPlayer(id);
            if (player == null || !player.isOnline()) {
                continue;
            }
            refresh(player);
        }
    }

    private BlockDisplay spawnMarker(Player viewer, Location center, BlockData data, PrankType type) {
        BlockDisplay display = center.getWorld().spawn(center, BlockDisplay.class, entity -> {
            entity.setBlock(data);
            entity.setPersistent(false);
            entity.setInvulnerable(true);
            entity.setGravity(false);
            entity.setSilent(true);
            entity.setBillboard(Display.Billboard.FIXED);
            entity.setBrightness(new Display.Brightness(15, 15));
            entity.setViewRange(2.0f);
            entity.setShadowRadius(0.0f);
            entity.setShadowStrength(0.0f);
            entity.setGlowing(true);
            entity.setGlowColorOverride(color(type));
            entity.setVisibleByDefault(false);
            entity.setTransformation(new Transformation(
                    new Vector3f(), new AxisAngle4f(),
                    new Vector3f(1.03f, 1.03f, 1.03f), new AxisAngle4f()));
        });
        if (display == null) {
            return null;
        }
        // Only the inspecting admin ever sees this marker.
        viewer.showEntity(plugin, display);
        return display;
    }

    private static BlockData displayData(Block block) {
        if (block.getType().isAir()) {
            return Material.GLASS.createBlockData();
        }
        return block.getBlockData();
    }

    private static Color color(PrankType type) {
        return switch (type) {
            case FAKE -> Color.ORANGE;
            case JINX -> Color.PURPLE;
            case SWAP -> Color.AQUA;
        };
    }

    void forget(Player player) {
        if (player == null) {
            return;
        }
        Session session = sessions.remove(player.getUniqueId());
        if (session != null) {
            clearMarkers(player, session);
        }
    }

    private void clearMarkers(Player player, Session session) {
        for (BlockDisplay display : session.markers.values()) {
            if (player != null && player.isOnline() && display.isValid()) {
                player.hideEntity(plugin, display);
            }
            remove(display);
        }
        session.markers.clear();
    }

    private void remove(BlockDisplay display) {
        if (display != null && display.isValid()) {
            display.remove();
        }
    }

    void shutdown() {
        refreshTask.cancel();
        for (Session session : new ArrayList<>(sessions.values())) {
            for (BlockDisplay display : session.markers.values()) {
                remove(display);
            }
            session.markers.clear();
        }
        sessions.clear();
    }

    private static final class Session {

        private String world;
        private final Map<String, BlockDisplay> markers = new HashMap<>();

        private Session(String world) {
            this.world = world;
        }
    }
}
