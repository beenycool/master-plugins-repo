package gg.guab.minigames;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.UseCooldown;
import net.kyori.adventure.key.Key;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The Creeper Pit loadout. Every slot is deliberately laid out so the kit can
 * be rebuilt identically after a death or a kill restock.
 */
final class CreeperKit {

    private static final String TAG = "creeper-kit-item";
    private static final float COOLDOWN_SECONDS = 0.25f;

    /** Slots that hold one Wind Charged splash potion each. */
    static final Set<Integer> WIND_SLOTS = Set.of(
            11, 12, 14, 15, 16, 17,
            20, 21, 22, 23, 24, 25, 26,
            29, 34);

    /** Slots that are topped up after a kill. TNT, buckets and cobblestone stay out. */
    private static final Set<Integer> RESTOCK_SLOTS = Set.of(
            1, 3, 4, 7, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19,
            20, 21, 22, 23, 24, 25, 26, 28, 29, 32, 34);

    private CreeperKit() {
    }

    static NamespacedKey tagKey(GuabMinigamesPlugin plugin) {
        return new NamespacedKey(plugin, TAG);
    }

    /**
     * Wipes the inventory, applies the permanent effects and hands out the kit.
     *
     * <p>Bound wedding rings are carried across the wipe: GuabMarriage restores
     * them on respawn, and this used to clear them one tick later. The ring is
     * only put back into a genuinely free, non-essential slot; if the full kit
     * leaves no room it stays in the pre-pit saved inventory, which
     * {@link BattlePit#join} captured before this call and applies on leave.
     * Never change this to overwrite a kit slot or drop the ring.</p>
     */
    static void resetAndGive(GuabMinigamesPlugin plugin, Player player) {
        List<KitCarryOver.Carried> carried = KitCarryOver.extract(player.getInventory(),
                KitCarryOver::isWeddingRing);
        clear(player);
        applyEffects(player);
        fill(plugin, player, true);
        KitCarryOver.restore(player, carried);
    }

    static void clear(Player player) {
        PlayerInventory inventory = player.getInventory();
        inventory.clear();
        inventory.setArmorContents(new ItemStack[4]);
        inventory.setItemInOffHand(null);
        player.setItemOnCursor(null);
        inventory.setHeldItemSlot(0);
        // The 2x2 crafting grid sits outside the inventory and used to survive
        // the wipe, which let kit gear ride out of the pit in it.
        clearCraftingGrid(player);
    }

    /**
     * Empties the open crafting matrix and returns true when it held anything.
     * Works for the player's own 2x2 grid and a 3x3 workbench view.
     */
    static boolean clearCraftingGrid(Player player) {
        if (player == null) {
            return false;
        }
        Inventory top = player.getOpenInventory().getTopInventory();
        if (!(top instanceof CraftingInventory crafting)) {
            return false;
        }
        ItemStack[] matrix = crafting.getMatrix();
        boolean any = false;
        for (ItemStack item : matrix) {
            if (item != null && !item.getType().isAir()) {
                any = true;
                break;
            }
        }
        if (any) {
            crafting.setMatrix(new ItemStack[matrix.length]);
        }
        return any;
    }

    /**
     * Removes every kit-tagged stack from a player: main storage, armour,
     * offhand, cursor and the open crafting grid. Used when a session ends so
     * arena gear can never be carried out of the pit. Returns how many stacks
     * were removed.
     */
    static int stripKitGear(GuabMinigamesPlugin plugin, Player player) {
        if (plugin == null || player == null) {
            return 0;
        }
        int removed = 0;
        PlayerInventory inventory = player.getInventory();
        int mainSlots = Math.min(SavedInventory.INVENTORY_SLOTS, inventory.getSize());
        for (int slot = 0; slot < mainSlots; slot++) {
            if (isKitItem(plugin, inventory.getItem(slot))) {
                inventory.setItem(slot, null);
                removed++;
            }
        }
        ItemStack[] armor = inventory.getArmorContents();
        boolean armorChanged = false;
        for (int index = 0; index < armor.length; index++) {
            if (isKitItem(plugin, armor[index])) {
                armor[index] = null;
                armorChanged = true;
                removed++;
            }
        }
        if (armorChanged) {
            inventory.setArmorContents(armor);
        }
        if (isKitItem(plugin, inventory.getItemInOffHand())) {
            inventory.setItemInOffHand(null);
            removed++;
        }
        if (isKitItem(plugin, player.getItemOnCursor())) {
            player.setItemOnCursor(null);
            removed++;
        }
        Inventory top = player.getOpenInventory().getTopInventory();
        if (top instanceof CraftingInventory crafting) {
            ItemStack[] matrix = crafting.getMatrix();
            ItemStack[] cleaned = new ItemStack[matrix.length];
            boolean gridChanged = false;
            for (int index = 0; index < matrix.length; index++) {
                if (isKitItem(plugin, matrix[index])) {
                    gridChanged = true;
                    removed++;
                } else {
                    cleaned[index] = matrix[index];
                }
            }
            if (gridChanged) {
                crafting.setMatrix(cleaned);
            }
        }
        return removed;
    }

    static void applyEffects(Player player) {
        // Ambient + particles gives the translucent cyan-looking border swirl.
        player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED,
                PotionEffect.INFINITE_DURATION, 1, true, true, true));
        player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE,
                PotionEffect.INFINITE_DURATION, 0, true, true, true));
    }

    static void clearEffects(Player player) {
        player.removePotionEffect(PotionEffectType.SPEED);
        player.removePotionEffect(PotionEffectType.RESISTANCE);
    }

    /**
     * Writes the kit into free slots only, without clearing; used by `/kit`
     * when {@code kit.clear-inventory} is false. Existing stacks, including a
     * bound wedding ring, are never overwritten, so nothing needs extracting
     * and the ring cannot be lost or duplicated.
     */
    static void give(GuabMinigamesPlugin plugin, Player player) {
        fill(plugin, player, false);
    }

    /**
     * Writes the kit layout. In clearing mode every slot is written; in
     * free-slot mode (non-clearing `/kit`) occupied armour, offhand and main
     * slots are left untouched so owned gear and the bound ring survive.
     */
    private static void fill(GuabMinigamesPlugin plugin, Player player, boolean overwriteOccupied) {
        PlayerInventory inventory = player.getInventory();

        ItemStack helmet = tag(plugin, armour(Material.CHAINMAIL_HELMET,
                new Enchantment[]{Enchantment.PROTECTION},
                new int[]{3}));
        if (canWriteSlot(overwriteOccupied, isEmpty(inventory.getHelmet()))) {
            inventory.setHelmet(helmet);
        }
        ItemStack chestplate = tag(plugin, armour(Material.CHAINMAIL_CHESTPLATE,
                new Enchantment[]{Enchantment.PROTECTION},
                new int[]{3}));
        if (canWriteSlot(overwriteOccupied, isEmpty(inventory.getChestplate()))) {
            inventory.setChestplate(chestplate);
        }
        ItemStack leggings = tag(plugin, armour(Material.CHAINMAIL_LEGGINGS,
                new Enchantment[]{Enchantment.PROTECTION},
                new int[]{3}));
        if (canWriteSlot(overwriteOccupied, isEmpty(inventory.getLeggings()))) {
            inventory.setLeggings(leggings);
        }
        ItemStack boots = tag(plugin, armour(Material.CHAINMAIL_BOOTS,
                new Enchantment[]{Enchantment.PROTECTION},
                new int[]{3}));
        if (canWriteSlot(overwriteOccupied, isEmpty(inventory.getBoots()))) {
            inventory.setBoots(boots);
        }
        if (canWriteSlot(overwriteOccupied, isEmpty(inventory.getItemInOffHand()))) {
            inventory.setItemInOffHand(tag(plugin, new ItemStack(Material.TOTEM_OF_UNDYING)));
        }

        for (int slot = 0; slot <= 35; slot++) {
            if (!canWriteSlot(overwriteOccupied, isEmpty(inventory.getItem(slot)))) {
                continue;
            }
            ItemStack item = build(plugin, slot);
            if (item != null) {
                inventory.setItem(slot, item);
            }
        }
    }

    /**
     * Pure fill rule: clearing mode writes every layout slot, free-slot mode
     * only writes when nothing is there. Exposed so the safety rule can be
     * tested without a live player inventory.
     */
    static boolean canWriteSlot(boolean overwriteOccupied, boolean occupied) {
        return overwriteOccupied || !occupied;
    }

    private static boolean isEmpty(ItemStack item) {
        return item == null || item.getType().isAir();
    }

    /** Slots that stay unbreakable; utility weapons/tools wear out. */
    static boolean unbreakableSlot(int slot) {
        return slot == 0 || slot == 6;
    }

    private static ItemStack armour(Material material, Enchantment[] enchantments, int[] levels) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            // Protection III only and deliberately breakable; the sword and
            // shield in unbreakableSlot(...) are the protected pieces.
            for (int index = 0; index < enchantments.length; index++) {
                meta.addEnchant(enchantments[index], levels[index], true);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    /** Builds the exact item for a slot, or {@code null} for an empty slot. */
    static ItemStack build(GuabMinigamesPlugin plugin, int slot) {
        return switch (slot) {
            case 0 -> tool(plugin, Material.NETHERITE_SWORD, unbreakableSlot(0),
                    new Enchantment[]{Enchantment.SHARPNESS, Enchantment.KNOCKBACK,
                            Enchantment.SWEEPING_EDGE, Enchantment.UNBREAKING},
                    new int[]{4, 1, 2, 2});
            case 1 -> cooldown(tag(plugin, new ItemStack(Material.CREEPER_SPAWN_EGG, 64)), "creeper_egg");
            case 2 -> cooldown(tag(plugin, new ItemStack(Material.TNT, 32)), "creeper_tnt");
            case 3 -> tag(plugin, new ItemStack(Material.ENDER_PEARL, 16));
            case 4 -> tag(plugin, new ItemStack(Material.GOLDEN_APPLE, 64));
            case 5 -> tag(plugin, new ItemStack(Material.COBBLESTONE, 64));
            case 6 -> tool(plugin, Material.SHIELD, unbreakableSlot(6),
                    new Enchantment[0], new int[0]);
            case 7 -> tag(plugin, new ItemStack(Material.COBWEB, 32));
            case 8 -> tool(plugin, Material.BOW, unbreakableSlot(8),
                    new Enchantment[]{Enchantment.POWER, Enchantment.PUNCH, Enchantment.FLAME,
                            Enchantment.UNBREAKING},
                    new int[]{4, 1, 1, 2});
            case 9 -> potion(plugin, Material.TIPPED_ARROW, PotionType.SLOWNESS, 10);
            case 10 -> cooldown(tag(plugin, new ItemStack(Material.CREEPER_SPAWN_EGG, 64)), "creeper_egg");
            case 11, 12, 14, 15, 16, 17, 20, 21, 22, 23, 24, 25, 26, 29, 34 ->
                    potion(plugin, Material.SPLASH_POTION, PotionType.WIND_CHARGED, 1);
            case 13 -> tag(plugin, new ItemStack(Material.TOTEM_OF_UNDYING));
            case 18 -> potion(plugin, Material.TIPPED_ARROW, PotionType.STRONG_HARMING, 9);
            case 19 -> cooldown(tag(plugin, new ItemStack(Material.CREEPER_SPAWN_EGG, 64)), "creeper_egg");
            case 27 -> tag(plugin, new ItemStack(Material.WATER_BUCKET));
            case 28 -> cooldown(tag(plugin, new ItemStack(Material.CREEPER_SPAWN_EGG, 64)), "creeper_egg");
            case 30 -> tool(plugin, Material.GOLDEN_PICKAXE, unbreakableSlot(30),
                    new Enchantment[]{Enchantment.EFFICIENCY, Enchantment.UNBREAKING},
                    new int[]{3, 2});
            case 31 -> tool(plugin, Material.CROSSBOW, unbreakableSlot(31),
                    new Enchantment[]{Enchantment.QUICK_CHARGE, Enchantment.MULTISHOT,
                            Enchantment.UNBREAKING},
                    new int[]{2, 1, 2});
            case 32 -> tag(plugin, new ItemStack(Material.ENDER_PEARL, 16));
            case 33 -> tool(plugin, Material.NETHERITE_AXE, unbreakableSlot(33),
                    new Enchantment[]{Enchantment.SHARPNESS, Enchantment.EFFICIENCY,
                            Enchantment.UNBREAKING},
                    new int[]{4, 3, 2});
            case 35 -> tag(plugin, new ItemStack(Material.COBBLESTONE, 64));
            default -> null;
        };
    }

    private static ItemStack tool(GuabMinigamesPlugin plugin, Material material, boolean unbreakable,
                                  Enchantment[] enchantments, int[] levels) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setUnbreakable(unbreakable);
            for (int index = 0; index < enchantments.length; index++) {
                meta.addEnchant(enchantments[index], levels[index], true);
            }
            stack.setItemMeta(meta);
        }
        return tag(plugin, stack);
    }

    private static ItemStack potion(GuabMinigamesPlugin plugin, Material material,
                                    PotionType type, int amount) {
        ItemStack stack = new ItemStack(material, amount);
        ItemMeta meta = stack.getItemMeta();
        if (meta instanceof PotionMeta potionMeta) {
            potionMeta.setBasePotionType(type);
            stack.setItemMeta(potionMeta);
        }
        return tag(plugin, stack);
    }

    private static ItemStack tag(GuabMinigamesPlugin plugin, ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().set(tagKey(plugin), PersistentDataType.BYTE, (byte) 1);
            item.setItemMeta(meta);
        }
        return item;
    }

    private static ItemStack cooldown(ItemStack item, String group) {
        item.setData(DataComponentTypes.USE_COOLDOWN,
                UseCooldown.useCooldown(COOLDOWN_SECONDS)
                        .cooldownGroup(Key.key("guab", group))
                        .build());
        return item;
    }

    static boolean isKitItem(GuabMinigamesPlugin plugin, ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return false;
        }
        ItemMeta meta = item.getItemMeta();
        return meta != null && meta.getPersistentDataContainer()
                .has(tagKey(plugin), PersistentDataType.BYTE);
    }

    /**
     * Tops genuinely empty layout slots back up after a kill, capped by the
     * intended total for that material across the whole inventory. A slot that
     * still holds anything is never touched: the old code set a moved partial
     * stack back to the table amount, which let a fighter move a stack to a free
     * slot, kill someone and end up with more than the kit ever gave them.
     */
    static void restock(GuabMinigamesPlugin plugin, Player player) {
        PlayerInventory inventory = player.getInventory();
        Map<Material, Integer> held = countMaterials(player);
        for (int slot : RESTOCK_SLOTS) {
            Material expected = expectedMaterial(slot);
            if (expected == null) {
                continue;
            }
            ItemStack current = inventory.getItem(slot);
            boolean empty = current == null || current.getType().isAir();
            int add = restockAmount(slot, empty,
                    held.getOrDefault(expected, 0), intendedTotal(expected));
            if (add <= 0) {
                continue;
            }
            ItemStack item = build(plugin, slot);
            if (item == null) {
                continue;
            }
            item.setAmount(add);
            inventory.setItem(slot, item);
            held.merge(expected, add, Integer::sum);
        }
        ItemStack offHand = inventory.getItemInOffHand();
        boolean offHandNeedsTotem = offHand == null || offHand.getType().isAir()
                || (isKitItem(plugin, offHand) && offHand.getType() != Material.TOTEM_OF_UNDYING);
        if (offHandNeedsTotem && held.getOrDefault(Material.TOTEM_OF_UNDYING, 0) == 0) {
            // Only hand out the offhand totem when the player has none at all:
            // replacing a moved or owned offhand item used to mint a free one.
            // A carried wedding ring (or any other owned item) is never touched.
            inventory.setItemInOffHand(tag(plugin, new ItemStack(Material.TOTEM_OF_UNDYING)));
        }
        heal(player, 8.0);
    }

    /**
     * Pure restock decision: how many items to write into {@code slot}, or zero
     * for "leave it alone". Only a genuinely empty slot is refilled, and never
     * past the layout's intended total for that material.
     */
    static int restockAmount(int slot, boolean empty, int totalHeld, int totalIntended) {
        if (!empty || !RESTOCK_SLOTS.contains(slot)) {
            return 0;
        }
        int wanted = expectedAmount(slot);
        if (wanted <= 0) {
            return 0;
        }
        int headroom = Math.max(0, totalIntended - Math.max(0, totalHeld));
        return Math.min(wanted, headroom);
    }

    /** The total the kit layout intends for a material across its restock slots. */
    static int intendedTotal(Material material) {
        if (material == null) {
            return 0;
        }
        int total = 0;
        for (int slot : RESTOCK_SLOTS) {
            if (expectedMaterial(slot) == material) {
                total += expectedAmount(slot);
            }
        }
        return total;
    }

    /**
     * Counts every stack of a material the player is carrying: main storage,
     * offhand, cursor and the open crafting grid. Counting the grid and cursor
     * matters because a stack parked there must still count against the layout
     * total, or restocking an emptied layout slot would mint extra ordnance.
     */
    private static Map<Material, Integer> countMaterials(Player player) {
        PlayerInventory inventory = player.getInventory();
        Map<Material, Integer> counts = new HashMap<>();
        int slots = Math.min(SavedInventory.INVENTORY_SLOTS, inventory.getSize());
        for (int slot = 0; slot < slots; slot++) {
            merge(counts, inventory.getItem(slot));
        }
        merge(counts, inventory.getItemInOffHand());
        merge(counts, player.getItemOnCursor());
        Inventory top = player.getOpenInventory().getTopInventory();
        if (top instanceof CraftingInventory crafting) {
            for (ItemStack item : crafting.getMatrix()) {
                merge(counts, item);
            }
        }
        return counts;
    }

    private static void merge(Map<Material, Integer> counts, ItemStack item) {
        if (item != null && !item.getType().isAir()) {
            counts.merge(item.getType(), item.getAmount(), Integer::sum);
        }
    }

    static void heal(Player player, double amount) {
        var maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        double max = maxHealth == null ? 20.0 : maxHealth.getValue();
        player.setHealth(Math.min(max, player.getHealth() + amount));
    }

    static boolean isKitSlot(int slot) {
        return slot >= 0 && slot <= 35 && expectedMaterial(slot) != null;
    }

    static boolean isRestockSlot(int slot) {
        return RESTOCK_SLOTS.contains(slot);
    }

    /** Pure slot table used by the kit builder and by unit tests. */
    static Material expectedMaterial(int slot) {
        return switch (slot) {
            case 0 -> Material.NETHERITE_SWORD;
            case 1, 10, 19, 28 -> Material.CREEPER_SPAWN_EGG;
            case 2 -> Material.TNT;
            case 3, 32 -> Material.ENDER_PEARL;
            case 4 -> Material.GOLDEN_APPLE;
            case 5, 35 -> Material.COBBLESTONE;
            case 6 -> Material.SHIELD;
            case 7 -> Material.COBWEB;
            case 8 -> Material.BOW;
            case 9, 18 -> Material.TIPPED_ARROW;
            case 13 -> Material.TOTEM_OF_UNDYING;
            case 11, 12, 14, 15, 16, 17, 20, 21, 22, 23, 24, 25, 26, 29, 34 ->
                    Material.SPLASH_POTION;

            case 27 -> Material.WATER_BUCKET;
            case 30 -> Material.GOLDEN_PICKAXE;
            case 31 -> Material.CROSSBOW;
            case 33 -> Material.NETHERITE_AXE;
            default -> null;
        };
    }

    static int expectedAmount(int slot) {
        return switch (slot) {
            case 0, 6, 8, 11, 12, 13, 14, 15, 16, 17, 20, 21, 22, 23, 24, 25, 26,
                    27, 29, 30, 31, 33, 34 -> 1;
            case 1, 4, 5, 10, 19, 28, 35 -> 64;
            case 2, 7 -> 32;
            case 3, 32 -> 16;
            case 9 -> 10;
            case 18 -> 9;
            default -> 0;
        };
    }
}
