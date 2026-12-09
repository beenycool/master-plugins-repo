package gg.guab.blocks;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class TriggerListener implements Listener {

    private final GuabBlocksPlugin plugin;

    public TriggerListener(GuabBlocksPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!plugin.config().enabled()) {
            return;
        }
        Player player = event.getPlayer();
        if (player.hasPermission("guab.blocks.bypass")) {
            return;
        }
        if (plugin.pranks().isExcluded(player)) {
            return;
        }

        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getWorld() == null || to.getWorld() == null || !from.getWorld().equals(to.getWorld())) {
            return;
        }
        if (from.getBlockX() == to.getBlockX()
                && from.getBlockY() == to.getBlockY()
                && from.getBlockZ() == to.getBlockZ()) {
            return;
        }

        // Sample the whole path instead of only the destination block: a
        // sprinting player can cross two or three floor blocks between events.
        for (Block block : blocksUnder(from, to)) {
            PrankBlock entry = plugin.blocks().get(block);
            if (entry == null) {
                continue;
            }
            if (plugin.pranks().trigger(player, block, entry)) {
                break;
            }
        }
    }

    /** Right-clicking a tagged block in inspect mode opens its editor dialog. */
    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        if (event.getHand() != null && event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Block clicked = event.getClickedBlock();
        if (clicked == null) {
            return;
        }
        Player player = event.getPlayer();
        if (!plugin.inspect().isInspecting(player)) {
            return;
        }
        PrankBlock entry = plugin.blocks().get(clicked);
        if (entry == null) {
            return;
        }
        event.setCancelled(true);
        InspectDialog.open(plugin, player, clicked, entry);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        plugin.jinx().clear(event.getEntity());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        plugin.pranks().forget(player);
        plugin.jinx().clear(player);
        plugin.inspect().forget(player);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        plugin.inspect().refresh(event.getPlayer());
    }

    /**
     * Unique blocks whose Y layer is directly under the player at sampled points
     * along the movement path. Four samples per block keeps a sprint from
     * skipping a 1-block trap.
     */
    static List<Block> blocksUnder(Location from, Location to) {
        int steps = Math.max(1, (int) Math.ceil(from.distance(to) * 4.0));
        Set<String> seen = new LinkedHashSet<>();
        List<Block> out = new ArrayList<>();
        double dx = to.getX() - from.getX();
        double dy = to.getY() - from.getY();
        double dz = to.getZ() - from.getZ();
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            Location point = from.clone().add(dx * t, dy * t, dz * t);
            Block below = point.getBlock().getRelative(BlockFace.DOWN);
            if (seen.add(BlockStore.key(below))) {
                out.add(below);
            }
        }
        return out;
    }
}
