package gg.guab.marriage;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.UseCooldown;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * The two marriage items and their PDC predicates.
 *
 * <p>The namespace is derived from the plugin name ({@code GuabMarriage} becomes
 * {@code guabmarriage}), which is what keeps the SShop entry
 * {@code guabmarriage:engagement_ring} working after a reset. Item creation needs
 * a live {@link Plugin}; the classification helpers are deliberately pure so the
 * ring-state rules can be unit-tested.</p>
 */
public final class MarriageItems {

    /** PDC namespace used by SShop and the pack item models. */
    public static final String NAMESPACE = "guabmarriage";
    public static final String ENGAGEMENT_KEY = "engagement_ring";
    public static final String WEDDING_KEY = "wedding_ring";
    public static final String PARTNER_KEY = "wedding_partner";

    static final String WEDDING_MODEL = "guab:wedding_ring";

    /** Which marriage item a stack is, if any. */
    public enum RingKind {
        NONE,
        ENGAGEMENT,
        WEDDING
    }

    private static final String PENDING_KEY = "pending_wedding_rings";
    private static final int MAX_NESTING = 4;

    private final NamespacedKey engagementKey;
    private final NamespacedKey weddingKey;
    private final NamespacedKey partnerKey;
    private final NamespacedKey pendingKey;

    public MarriageItems(Plugin plugin) {
        this.engagementKey = new NamespacedKey(plugin, ENGAGEMENT_KEY);
        this.weddingKey = new NamespacedKey(plugin, WEDDING_KEY);
        this.partnerKey = new NamespacedKey(plugin, PARTNER_KEY);
        this.pendingKey = new NamespacedKey(plugin, PENDING_KEY);
    }

    public NamespacedKey engagementKey() {
        return engagementKey;
    }

    public NamespacedKey weddingKey() {
        return weddingKey;
    }

    public NamespacedKey partnerKey() {
        return partnerKey;
    }

    /** Pure classification so the predicate table can be tested without Bukkit. */
    public static RingKind classify(boolean engagement, boolean wedding) {
        if (engagement) {
            return RingKind.ENGAGEMENT;
        }
        if (wedding) {
            return RingKind.WEDDING;
        }
        return RingKind.NONE;
    }

    public RingKind kindOf(ItemStack stack) {
        if (stack == null || stack.getType().isAir() || !stack.hasItemMeta()) {
            return RingKind.NONE;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return RingKind.NONE;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        return classify(pdc.has(engagementKey, PersistentDataType.BYTE),
                pdc.has(weddingKey, PersistentDataType.BYTE));
    }

    public boolean isEngagementRing(ItemStack stack) {
        return kindOf(stack) == RingKind.ENGAGEMENT;
    }

    public boolean isWeddingRing(ItemStack stack) {
        return kindOf(stack) == RingKind.WEDDING;
    }

    /** The partner UUID stored on a bound ring, or null for an unbound item. */
    public UUID weddingPartner(ItemStack stack) {
        if (!isWeddingRing(stack)) {
            return null;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return null;
        }
        String raw = meta.getPersistentDataContainer().get(partnerKey, PersistentDataType.STRING);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim().toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    public ItemStack createEngagementRing() {
        ItemStack ring = new ItemStack(Material.GOLD_NUGGET);
        ItemMeta meta = ring.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Engagement Ring", NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(
                    line("For the player you intend to marry.", NamedTextColor.GRAY),
                    line("Right-click them to ask.", NamedTextColor.WHITE),
                    line("They still have to say yes.", NamedTextColor.DARK_GRAY)));
            applyModel(meta);
            meta.setMaxStackSize(1);
            meta.setEnchantmentGlintOverride(true);
            meta.getPersistentDataContainer().set(engagementKey, PersistentDataType.BYTE, (byte) 1);
            ring.setItemMeta(meta);
        }
        return ring;
    }

    /**
     * A bound ring. A null partner id is allowed for the ceremony display, which
     * only needs the model and name and never enters an inventory.
     */
    public ItemStack createWeddingRing(String partnerName, UUID partnerId, float useCooldownSeconds) {
        ItemStack ring = new ItemStack(Material.GOLD_NUGGET);
        ItemMeta meta = ring.getItemMeta();
        if (meta != null) {
            String name = partnerName == null || partnerName.isBlank() ? "unknown" : partnerName.trim();
            meta.displayName(Component.text("Bound Wedding Ring", NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(
                    line("Bound to " + name, NamedTextColor.LIGHT_PURPLE),
                    line("Right-click your partner to kiss.", NamedTextColor.GRAY),
                    line("Right-click air to travel to them.", NamedTextColor.GRAY),
                    line("Sneak + right-click for the ring menu.", NamedTextColor.DARK_GRAY)));
            applyModel(meta);
            meta.setMaxStackSize(1);
            meta.setEnchantmentGlintOverride(true);
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            pdc.set(weddingKey, PersistentDataType.BYTE, (byte) 1);
            if (partnerId != null) {
                pdc.set(partnerKey, PersistentDataType.STRING, partnerId.toString());
            }
            ring.setItemMeta(meta);
        }
        withUseCooldown(ring, useCooldownSeconds);
        return ring;
    }

    /** Writes the native {@code minecraft:use_cooldown} component on the stack. */
    public static void withUseCooldown(ItemStack stack, float seconds) {
        if (stack == null || stack.getType().isAir() || seconds <= 0.0f) {
            return;
        }
        try {
            stack.setData(DataComponentTypes.USE_COOLDOWN, UseCooldown.useCooldown(seconds).build());
        } catch (RuntimeException ignored) {
            // A server without the data component API still gets the internal cooldown.
        }
    }

    public boolean hasEngagementRing(Player player) {
        for (ItemStack stack : inventoryRings(player)) {
            if (isEngagementRing(stack)) {
                return true;
            }
        }
        return false;
    }

    public boolean hasWeddingRing(Player player) {
        for (ItemStack stack : storedRings(player)) {
            if (countRings(stack, 0) > 0) {
                return true;
            }
        }
        return false;
    }

    public boolean hasWeddingRingBoundTo(Player player, UUID partnerId) {
        if (partnerId == null) {
            return false;
        }
        for (ItemStack stack : storedRings(player)) {
            if (isBoundRing(stack, partnerId, 0)) {
                return true;
            }
        }
        return false;
    }

    /** Counts wedding rings in the inventory, offhand, crafting grid and ender chest. */
    public int countWeddingRings(Player player) {
        return countWeddingRings(storedRings(player));
    }

    /** Counts wedding rings in the inventory, offhand, crafting grid and nested containers. */
    public int countWeddingRingsInInventory(Player player) {
        return countWeddingRings(inventoryRings(player));
    }

    /**
     * Counts wedding rings stashed in the ender chest. They are not usable from
     * there, but they are not lost either, so auto-repair must see them.
     */
    public int countWeddingRingsInEnderChest(Player player) {
        return countWeddingRings(enderChestRings(player));
    }

    /**
     * Auto-repair rule. A marriage is complete when exactly one ring bound to
     * the partner is reachable across the inventory/offhand and the ender
     * chest.
     *
     * <p>A ring left in a normal chest (or any storage the server does not
     * scan) is outside this guarantee: it looks missing on join and the player
     * gets a replacement, leaving the stashed copy in place.</p>
     */
    public static boolean needsReplacement(int inventoryRings, int enderChestRings,
                                           boolean boundToPartner) {
        return !boundToPartner || inventoryRings + enderChestRings != 1;
    }

    /**
     * Auto-repair decision with the Battle Pit guard. A live pit session owns
     * the player's inventory: the bound ring is kept in the pre-pit saved
     * inventory and restored when the session ends, so an absent live ring is
     * expected and must never be replaced mid-session. Outside the pit this is
     * exactly {@link #needsReplacement(int, int, boolean)}.
     */
    public static boolean shouldAutoRepair(boolean inBattlePit, int inventoryRings,
                                           int enderChestRings, boolean boundToPartner) {
        return !inBattlePit && needsReplacement(inventoryRings, enderChestRings, boundToPartner);
    }

    private int countWeddingRings(List<ItemStack> stacks) {
        int count = 0;
        for (ItemStack stack : stacks) {
            count += countRings(stack, 0);
        }
        return count;
    }

    /**
     * Counts a ring at the top level or nested inside a bundle/shulker box.
     * The depth cap is only a guard against an impossible cyclic item tree.
     */
    private int countRings(ItemStack stack, int depth) {
        if (stack == null || stack.getType().isAir()) {
            return 0;
        }
        if (isWeddingRing(stack)) {
            return 1;
        }
        if (depth >= MAX_NESTING) {
            return 0;
        }
        int count = 0;
        for (ItemStack nested : nestedContents(stack)) {
            count += countRings(nested, depth + 1);
        }
        return count;
    }

    private boolean isBoundRing(ItemStack stack, UUID partnerId, int depth) {
        if (stack == null || stack.getType().isAir()) {
            return false;
        }
        if (isWeddingRing(stack)) {
            return partnerId.equals(weddingPartner(stack));
        }
        if (depth >= MAX_NESTING) {
            return false;
        }
        for (ItemStack nested : nestedContents(stack)) {
            if (isBoundRing(nested, partnerId, depth + 1)) {
                return true;
            }
        }
        return false;
    }

    /** Bundle contents, or a shulker/container block's inventory snapshot. */
    private static List<ItemStack> nestedContents(ItemStack stack) {
        if (stack == null || stack.getType().isAir() || !stack.hasItemMeta()) {
            return List.of();
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta instanceof BundleMeta bundle) {
            return bundle.getItems();
        }
        if (meta instanceof BlockStateMeta blockStateMeta && blockStateMeta.hasBlockState()) {
            BlockState state = blockStateMeta.getBlockState();
            if (state instanceof Container container) {
                List<ItemStack> items = new ArrayList<>();
                for (ItemStack item : container.getInventory().getContents()) {
                    if (item != null) {
                        items.add(item);
                    }
                }
                return items;
            }
        }
        return List.of();
    }

    /** Removes one engagement ring from anywhere in the inventory. */
    public boolean consumeEngagementRing(Player player) {
        if (player == null) {
            return false;
        }
        Inventory inventory = player.getInventory();
        ItemStack[] contents = inventory.getContents();
        for (int slot = 0; slot < contents.length; slot++) {
            if (isEngagementRing(contents[slot])) {
                inventory.setItem(slot, null);
                return true;
            }
        }
        return false;
    }

    /**
     * Removes every bound ring from the inventory, offhand, crafting grid,
     * nested bundle/shulker contents, ender chest and any held pending ring.
     * Returns true if any went.
     */
    public boolean stripWeddingRings(Player player) {
        return stripWeddingRings(player, stack -> true, true, true);
    }

    /**
     * Removes bound rings from the carried inventory, offhand and crafting grid
     * only. Used on death: the ender chest survives and must keep its rings.
     */
    public boolean stripCarriedWeddingRings(Player player) {
        return stripWeddingRings(player, stack -> true, false, false);
    }

    /**
     * Removes bound rings that are not bound to {@code partnerId}, leaving the
     * correct ring alone. Used while the Battle Pit owns the live inventory: a
     * missing ring there is expected, but a ring bound to someone else is not.
     */
    public boolean stripWeddingRingsNotBoundTo(Player player, UUID partnerId) {
        return stripWeddingRings(player,
                stack -> !Objects.equals(weddingPartner(stack), partnerId), true, true);
    }

    private boolean stripWeddingRings(Player player, Predicate<ItemStack> selected,
                                      boolean includeEnderChest, boolean includePending) {
        if (player == null) {
            return false;
        }
        boolean removed = false;
        PlayerInventory inventory = player.getInventory();
        ItemStack[] contents = inventory.getStorageContents();
        for (int slot = 0; slot < contents.length; slot++) {
            removed |= stripSlot(contents[slot], selected, slot, inventory);
        }
        ItemStack offHand = inventory.getItemInOffHand();
        if (isWeddingRing(offHand) && selected.test(offHand)) {
            inventory.setItemInOffHand(null);
            removed = true;
        } else if (stripNestedWeddingRings(offHand, selected)) {
            inventory.setItemInOffHand(offHand);
            removed = true;
        }

        // The 2x2 crafting grid lives in the open view, not in the player's
        // storage array. A ring parked there is still owned and must be seen.
        InventoryView view = player.getOpenInventory();
        if (view.getType() == InventoryType.CRAFTING) {
            Inventory grid = view.getTopInventory();
            int slots = Math.min(4, grid.getSize());
            for (int slot = 0; slot < slots; slot++) {
                ItemStack stack = grid.getItem(slot);
                if (isWeddingRing(stack) && selected.test(stack)) {
                    grid.setItem(slot, null);
                    removed = true;
                } else if (stripNestedWeddingRings(stack, selected)) {
                    grid.setItem(slot, stack);
                    removed = true;
                }
            }
        }

        if (includeEnderChest) {
            Inventory enderChest = player.getEnderChest();
            ItemStack[] stashed = enderChest.getContents();
            for (int slot = 0; slot < stashed.length; slot++) {
                removed |= stripSlot(stashed[slot], selected, slot, enderChest);
            }
        }

        if (includePending) {
            List<ItemStack> pending = pendingWeddingRings(player);
            if (!pending.isEmpty()) {
                List<ItemStack> kept = new ArrayList<>();
                boolean changed = false;
                for (ItemStack stack : pending) {
                    if (isWeddingRing(stack) && selected.test(stack)) {
                        changed = true;
                        removed = true;
                    } else {
                        kept.add(stack);
                    }
                }
                if (changed) {
                    setPendingWeddingRings(player, kept);
                }
            }
        }
        return removed;
    }

    private boolean stripSlot(ItemStack stack, Predicate<ItemStack> selected,
                              int slot, Inventory inventory) {
        if (stack == null) {
            return false;
        }
        if (isWeddingRing(stack) && selected.test(stack)) {
            inventory.setItem(slot, null);
            return true;
        }
        if (stripNestedWeddingRings(stack, selected)) {
            inventory.setItem(slot, stack);
            return true;
        }
        return false;
    }

    /**
     * Removes matching wedding rings nested inside bundle or shulker contents
     * and writes the modified item back. The stack itself is left alone.
     *
     * @return true when a nested ring was removed
     */
    public boolean stripNestedWeddingRings(ItemStack stack, Predicate<ItemStack> selected) {
        if (stack == null || stack.getType().isAir() || !stack.hasItemMeta()) {
            return false;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta instanceof BundleMeta bundle) {
            List<ItemStack> items = new ArrayList<>(bundle.getItems());
            boolean changed = false;
            for (int index = 0; index < items.size(); index++) {
                ItemStack item = items.get(index);
                if (item == null) {
                    continue;
                }
                if (isWeddingRing(item) && selected.test(item)) {
                    items.remove(index);
                    index--;
                    changed = true;
                } else if (stripNestedWeddingRings(item, selected)) {
                    items.set(index, item);
                    changed = true;
                }
            }
            if (changed) {
                bundle.setItems(items);
                stack.setItemMeta(bundle);
            }
            return changed;
        }
        if (meta instanceof BlockStateMeta blockStateMeta && blockStateMeta.hasBlockState()) {
            BlockState state = blockStateMeta.getBlockState();
            if (state instanceof Container container) {
                Inventory inventory = container.getInventory();
                boolean changed = false;
                for (int slot = 0; slot < inventory.getSize(); slot++) {
                    ItemStack item = inventory.getItem(slot);
                    if (item == null) {
                        continue;
                    }
                    if (isWeddingRing(item) && selected.test(item)) {
                        inventory.setItem(slot, null);
                        changed = true;
                    } else if (stripNestedWeddingRings(item, selected)) {
                        inventory.setItem(slot, item);
                        changed = true;
                    }
                }
                if (changed) {
                    blockStateMeta.setBlockState(state);
                    stack.setItemMeta(blockStateMeta);
                }
                return changed;
            }
        }
        return false;
    }

    /** Moves every wedding ring nested in {@code stack} into {@code collected}. */
    public boolean extractNestedWeddingRings(ItemStack stack, List<ItemStack> collected) {
        return stripNestedWeddingRings(stack, ring -> {
            collected.add(ring.clone());
            return true;
        });
    }

    /**
     * Adds the item to the inventory, then the ender chest, and never drops it
     * on the ground. Returns false when both are full so the caller can park
     * the ring for recovery instead of duplicating or destroying it.
     */
    public boolean give(Player player, ItemStack stack) {
        if (player == null || stack == null || stack.getType().isAir()) {
            return true;
        }
        Map<Integer, ItemStack> leftovers = player.getInventory().addItem(stack);
        if (leftovers.isEmpty()) {
            return true;
        }
        List<ItemStack> stillLeft = new ArrayList<>();
        for (ItemStack leftover : leftovers.values()) {
            Map<Integer, ItemStack> enderLeft = player.getEnderChest().addItem(leftover);
            stillLeft.addAll(enderLeft.values());
        }
        return stillLeft.isEmpty();
    }

    /** Rings held back because both the inventory and ender chest were full. */
    public List<ItemStack> pendingWeddingRings(Player player) {
        if (player == null) {
            return List.of();
        }
        byte[] data = player.getPersistentDataContainer()
                .get(pendingKey, PersistentDataType.BYTE_ARRAY);
        if (data == null || data.length == 0) {
            return List.of();
        }
        try {
            List<ItemStack> rings = new ArrayList<>();
            for (ItemStack stack : ItemStack.deserializeItemsFromBytes(data)) {
                if (stack != null && isWeddingRing(stack)) {
                    rings.add(stack);
                }
            }
            return rings;
        } catch (RuntimeException exception) {
            return List.of();
        }
    }

    public void addPendingWeddingRing(Player player, ItemStack ring) {
        if (player == null || ring == null) {
            return;
        }
        List<ItemStack> pending = new ArrayList<>(pendingWeddingRings(player));
        pending.add(ring.clone());
        setPendingWeddingRings(player, pending);
    }

    public void clearPendingWeddingRings(Player player) {
        if (player != null) {
            player.getPersistentDataContainer().remove(pendingKey);
        }
    }

    private void setPendingWeddingRings(Player player, List<ItemStack> rings) {
        if (player == null) {
            return;
        }
        if (rings == null || rings.isEmpty()) {
            player.getPersistentDataContainer().remove(pendingKey);
            return;
        }
        try {
            player.getPersistentDataContainer().set(pendingKey, PersistentDataType.BYTE_ARRAY,
                    ItemStack.serializeItemsAsBytes(rings));
        } catch (RuntimeException ignored) {
            // The player entity is being removed; there is nowhere to persist it.
        }
    }

    /**
     * Stacks in the inventory and offhand. {@code getStorageContents()} excludes
     * armour and the offhand, which is why the offhand is added once by hand.
     */
    private static List<ItemStack> inventoryRings(Player player) {
        if (player == null) {
            return List.of();
        }
        List<ItemStack> rings = new ArrayList<>();
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack != null) {
                rings.add(stack);
            }
        }
        ItemStack offhand = player.getInventory().getItemInOffHand();
        if (offhand != null) {
            rings.add(offhand);
        }
        InventoryView view = player.getOpenInventory();
        if (view.getType() == InventoryType.CRAFTING) {
            Inventory grid = view.getTopInventory();
            int slots = Math.min(4, grid.getSize());
            for (int slot = 0; slot < slots; slot++) {
                ItemStack stack = grid.getItem(slot);
                if (stack != null) {
                    rings.add(stack);
                }
            }
        }
        return rings;
    }

    /** Stacks in the ender chest, which survives death and is not a normal chest. */
    private static List<ItemStack> enderChestRings(Player player) {
        if (player == null) {
            return List.of();
        }
        List<ItemStack> rings = new ArrayList<>();
        for (ItemStack stack : player.getEnderChest().getContents()) {
            if (stack != null) {
                rings.add(stack);
            }
        }
        return rings;
    }

    private static List<ItemStack> storedRings(Player player) {
        List<ItemStack> rings = new ArrayList<>(inventoryRings(player));
        rings.addAll(enderChestRings(player));
        return rings;
    }

    private static void applyModel(ItemMeta meta) {
        NamespacedKey model = NamespacedKey.fromString(WEDDING_MODEL);
        if (model != null) {
            meta.setItemModel(model);
        }
    }

    private static Component line(String text, NamedTextColor colour) {
        return Component.text(text, colour).decoration(TextDecoration.ITALIC, false);
    }
}
