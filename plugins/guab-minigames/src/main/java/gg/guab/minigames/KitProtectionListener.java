package gg.guab.minigames;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import gg.guab.core.HudChannel;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.ItemStack;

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

    /**
     * Kit gear must not be parked in the crafting grid: the grid sits outside
     * both the inventory wipe and the saved-inventory restore, so a stack there
     * could be carried out of the pit. Blocks clicks, shift-clicks and drags
     * that would put tagged gear into an open crafting matrix.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCraftClick(InventoryClickEvent event) {
        if (!plugin.getConfig().getBoolean("kit.prevent-place", true)) {
            return;
        }
        if (!(event.getWhoClicked() instanceof Player player)
                || !(event.getView().getTopInventory() instanceof CraftingInventory)) {
            return;
        }
        ItemStack moving = switch (event.getAction()) {
            case MOVE_TO_OTHER_INVENTORY, COLLECT_TO_CURSOR -> event.getCurrentItem();
            case PLACE_ALL, PLACE_ONE, PLACE_SOME, SWAP_WITH_CURSOR -> event.getCursor();
            default -> null;
        };
        if (!CreeperKit.isKitItem(plugin, moving)) {
            return;
        }
        int rawSlot = event.getRawSlot();
        boolean intoGrid = event.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY
                // Shift-click only inserts into a real crafting container; in
                // the player's own view it just moves the stack between the
                // hotbar and the backpack and must stay allowed.
                ? event.getView().getType() != InventoryType.CRAFTING
                        && event.getClickedInventory() != null
                        && event.getClickedInventory().equals(event.getView().getBottomInventory())
                : rawSlot >= 0 && rawSlot < event.getView().getTopInventory().getSize();
        if (!intoGrid) {
            return;
        }
        event.setCancelled(true);
        plugin.actionBar(player, Component.text("Kit items cannot go in the crafting grid.",
                NamedTextColor.RED), HudChannel.PRIORITY_HINT, 40);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCraftDrag(InventoryDragEvent event) {
        if (!plugin.getConfig().getBoolean("kit.prevent-place", true)) {
            return;
        }
        if (!(event.getWhoClicked() instanceof Player player)
                || !(event.getView().getTopInventory() instanceof CraftingInventory)) {
            return;
        }
        if (!CreeperKit.isKitItem(plugin, event.getOldCursor())) {
            return;
        }
        int topSize = event.getView().getTopInventory().getSize();
        boolean intoGrid = event.getRawSlots().stream()
                .anyMatch(slot -> slot >= 0 && slot < topSize);
        if (!intoGrid) {
            return;
        }
        event.setCancelled(true);
        plugin.actionBar(player, Component.text("Kit items cannot go in the crafting grid.",
                NamedTextColor.RED), HudChannel.PRIORITY_HINT, 40);
    }

    /**
     * Even if a tagged stack somehow reaches the grid, a recipe that consumes
     * it produces nothing (which also stops kit materials being laundered into
     * ordinary items).
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        for (ItemStack item : event.getInventory().getMatrix()) {
            if (CreeperKit.isKitItem(plugin, item)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }
}
