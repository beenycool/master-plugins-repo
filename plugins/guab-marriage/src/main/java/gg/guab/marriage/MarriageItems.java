package gg.guab.marriage;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.UseCooldown;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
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

    private final NamespacedKey engagementKey;
    private final NamespacedKey weddingKey;
    private final NamespacedKey partnerKey;

    public MarriageItems(Plugin plugin) {
        this.engagementKey = new NamespacedKey(plugin, ENGAGEMENT_KEY);
        this.weddingKey = new NamespacedKey(plugin, WEDDING_KEY);
        this.partnerKey = new NamespacedKey(plugin, PARTNER_KEY);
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
            if (isWeddingRing(stack)) {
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
            if (isWeddingRing(stack) && partnerId.equals(weddingPartner(stack))) {
                return true;
            }
        }
        return false;
    }

    /** Counts wedding rings in the inventory, offhand and ender chest. */
    public int countWeddingRings(Player player) {
        return countWeddingRings(storedRings(player));
    }

    /** Counts wedding rings in the inventory and offhand only. */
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
            if (isWeddingRing(stack)) {
                count++;
            }
        }
        return count;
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
     * Removes every bound ring from the inventory, offhand and ender chest.
     * Returns true if any went.
     */
    public boolean stripWeddingRings(Player player) {
        return stripWeddingRings(player, stack -> true);
    }

    /**
     * Removes bound rings that are not bound to {@code partnerId}, leaving the
     * correct ring alone. Used while the Battle Pit owns the live inventory: a
     * missing ring there is expected, but a ring bound to someone else is not.
     */
    public boolean stripWeddingRingsNotBoundTo(Player player, UUID partnerId) {
        return stripWeddingRings(player,
                stack -> !Objects.equals(weddingPartner(stack), partnerId));
    }

    private boolean stripWeddingRings(Player player, Predicate<ItemStack> selected) {
        if (player == null) {
            return false;
        }
        boolean removed = false;
        PlayerInventory inventory = player.getInventory();
        ItemStack[] contents = inventory.getStorageContents();
        for (int slot = 0; slot < contents.length; slot++) {
            if (isWeddingRing(contents[slot]) && selected.test(contents[slot])) {
                inventory.setItem(slot, null);
                removed = true;
            }
        }
        ItemStack offHand = inventory.getItemInOffHand();
        if (isWeddingRing(offHand) && selected.test(offHand)) {
            inventory.setItemInOffHand(null);
            removed = true;
        }
        Inventory enderChest = player.getEnderChest();
        ItemStack[] stashed = enderChest.getContents();
        for (int slot = 0; slot < stashed.length; slot++) {
            if (isWeddingRing(stashed[slot]) && selected.test(stashed[slot])) {
                enderChest.setItem(slot, null);
                removed = true;
            }
        }
        return removed;
    }

    public void give(Player player, ItemStack stack) {
        if (player == null || stack == null || stack.getType().isAir()) {
            return;
        }
        Map<Integer, ItemStack> leftovers = player.getInventory().addItem(stack);
        for (ItemStack leftover : leftovers.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), leftover);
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
