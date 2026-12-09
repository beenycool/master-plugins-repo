package gg.guab.minigames;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import gg.guab.core.HudChannel;
import org.bukkit.Material;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerDropItemEvent;

import java.util.Set;

/**
 * Stops fighters from dropping or placing tagged kit items. The ordnance
 * materials the kit is built around (cobblestone, TNT, cobweb and the water
 * bucket) stay placeable; TNT is converted to primed TNT by
 * {@link CreeperCombat}.
 */
public final class KitProtectionListener implements Listener {

    private static final Set<Material> PLACEABLE = Set.of(
            Material.COBBLESTONE,
            Material.TNT,
            Material.COBWEB,
            Material.WATER_BUCKET);

    private final GuabMinigamesPlugin plugin;

    public KitProtectionListener(GuabMinigamesPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (!plugin.getConfig().getBoolean("kit.prevent-drop", true)) {
            return;
        }
        if (CreeperKit.isKitItem(plugin, event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
            plugin.actionBar(event.getPlayer(), Component.text("Kit items cannot be dropped.",
                    NamedTextColor.RED), HudChannel.PRIORITY_HINT, 40);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (!plugin.getConfig().getBoolean("kit.prevent-place", true)) {
            return;
        }
        if (PLACEABLE.contains(event.getItemInHand().getType())) {
            return;
        }
        if (CreeperKit.isKitItem(plugin, event.getItemInHand())) {
            event.setCancelled(true);
            plugin.actionBar(event.getPlayer(), Component.text("Kit items cannot be placed.",
                    NamedTextColor.RED), HudChannel.PRIORITY_HINT, 40);
        }
    }
}
