package gg.guab.items;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

/**
 * The Wetherspoons beer tap. It is flavour now: right-clicking the barrel points
 * the player at SShop instead of pouring a pint from this plugin.
 */
public final class BeerTapListener implements Listener {

    private final GuabItemsPlugin plugin;

    public BeerTapListener(GuabItemsPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK
                || event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block == null || !isTap(block)) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        player.sendMessage(Component.text("[Spoons] ", NamedTextColor.GOLD)
                .append(Component.text("The landlord takes orders at /shop.", NamedTextColor.GRAY)));
    }

    private boolean isTap(Block block) {
        if (block.getType() != Material.BARREL) {
            return false;
        }
        var centre = plugin.pub().centre();
        if (centre != null && block.getWorld().equals(centre.getWorld())) {
            double radius = Math.max(4.0, plugin.getConfig().getDouble("beer.tap.radius", 12.0));
            return block.getLocation().distanceSquared(centre) <= radius * radius;
        }
        String world = plugin.getConfig().getString("beer.tap.world", "guab_casino");
        int x = plugin.getConfig().getInt("beer.tap.x", -20);
        int y = plugin.getConfig().getInt("beer.tap.y", 66);
        int z = plugin.getConfig().getInt("beer.tap.z", -14);
        return block.getWorld().getName().equals(world)
                && block.getX() == x
                && block.getY() == y
                && block.getZ() == z;
    }

    /** Used by /guabitems tapinfo so staff can check where the tap is. */
    public Location tapLocation() {
        var world = Bukkit.getWorld(plugin.getConfig().getString("beer.tap.world", "guab_casino"));
        if (world == null) {
            return null;
        }
        return new Location(world,
                plugin.getConfig().getInt("beer.tap.x", -20),
                plugin.getConfig().getInt("beer.tap.y", 66),
                plugin.getConfig().getInt("beer.tap.z", -14));
    }
}
