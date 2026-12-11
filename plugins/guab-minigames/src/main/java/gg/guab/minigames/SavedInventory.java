package gg.guab.minigames;

import org.bukkit.GameMode;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Locale;

/**
 * A snapshot of everything a fighter owned and was before they joined the
 * battle pit. The arrays are cloned on capture and restore so the live
 * inventory can never mutate a stored snapshot.
 *
 * <p>The pre-pit gamemode and flight state travel with the inventory so a
 * server crash cannot leave a Creative player stranded in forced Survival.
 * {@code mode} is {@code null} for entries written before this was recorded;
 * callers must leave the live mode alone in that case.</p>
 *
 * <p>The snapshot also carries the player's crafting grid (the four 2x2 slots),
 * health, food, saturation, fire ticks and the tracked potion effects
 * (Speed/Resistance/Absorption). Without those a join/leave cycle would be a
 * free heal or a free state reset, and anything parked in the crafting grid
 * would be lost when the kit wiped the inventory. {@code savedAt} is the epoch
 * millisecond the snapshot was taken, so effect durations can have the session
 * time subtracted when they are restored. Legacy entries default to an empty
 * grid, a normal full-health player and no timestamp.</p>
 */
record SavedInventory(
        ItemStack[] contents,
        ItemStack[] armor,
        ItemStack offHand,
        ItemStack cursor,
        int heldSlot,
        int level,
        float exp,
        GameMode mode,
        boolean allowFlight,
        boolean flying,
        ItemStack[] grid,
        double health,
        int foodLevel,
        float saturation,
        int fireTicks,
        List<SavedEffect> effects,
        long savedAt) {

    /** Main storage slots in a player inventory. */
    static final int INVENTORY_SLOTS = 36;
    /** Armour slots in a player inventory. */
    static final int ARMOR_SLOTS = 4;
    /** The player's own 2x2 crafting grid. */
    static final int GRID_SIZE = 4;
    static final int MAX_FOOD = 20;
    /** Legacy entries and fresh snapshots start from a normal full player. */
    static final double DEFAULT_HEALTH = 20.0;
    static final int DEFAULT_FOOD = MAX_FOOD;
    static final float DEFAULT_SATURATION = 5.0f;
    /** The vanilla ids of the effects a snapshot preserves. */
    static final List<String> TRACKED_EFFECT_KEYS = List.of("speed", "resistance", "absorption");

    SavedInventory {
        contents = contents == null ? new ItemStack[INVENTORY_SLOTS] : contents;
        armor = armor == null ? new ItemStack[ARMOR_SLOTS] : armor;
        grid = grid == null ? emptyGrid() : grid;
        effects = effects == null ? List.of() : List.copyOf(effects);
        foodLevel = Math.clamp(foodLevel, 0, MAX_FOOD);
        saturation = Math.max(0.0f, saturation);
        fireTicks = Math.max(0, fireTicks);
    }

    /**
     * Backwards-compatible entry for snapshots that predate the crafting grid
     * and vitals. Keeps the old call shape compiling without inventing state.
     */
    SavedInventory(ItemStack[] contents, ItemStack[] armor, ItemStack offHand, ItemStack cursor,
                   int heldSlot, int level, float exp, GameMode mode,
                   boolean allowFlight, boolean flying) {
        this(contents, armor, offHand, cursor, heldSlot, level, exp, mode, allowFlight, flying,
                emptyGrid(), DEFAULT_HEALTH, DEFAULT_FOOD, DEFAULT_SATURATION, 0, List.of(), 0L);
    }

    SavedInventory copy() {
        return new SavedInventory(clone(contents), clone(armor),
                offHand == null ? null : offHand.clone(),
                cursor == null ? null : cursor.clone(),
                heldSlot, level, exp, mode, allowFlight, flying, clone(grid),
                health, foodLevel, saturation, fireTicks, List.copyOf(effects), savedAt);
    }

    static ItemStack[] emptyGrid() {
        return new ItemStack[GRID_SIZE];
    }

    /** Pure lookup for the vanilla id of an effect the snapshot preserves. */
    static String trackedKey(org.bukkit.potion.PotionEffectType type) {
        if (type == null) {
            return null;
        }
        if (type.equals(org.bukkit.potion.PotionEffectType.SPEED)) {
            return "speed";
        }
        if (type.equals(org.bukkit.potion.PotionEffectType.RESISTANCE)) {
            return "resistance";
        }
        if (type.equals(org.bukkit.potion.PotionEffectType.ABSORPTION)) {
            return "absorption";
        }
        return null;
    }

    /** The potion effect behind a stored key, or {@code null} when unknown. */
    static org.bukkit.potion.PotionEffectType trackedType(String key) {
        if (key == null) {
            return null;
        }
        return switch (key.toLowerCase(Locale.ROOT)) {
            case "speed" -> org.bukkit.potion.PotionEffectType.SPEED;
            case "resistance" -> org.bukkit.potion.PotionEffectType.RESISTANCE;
            case "absorption" -> org.bukkit.potion.PotionEffectType.ABSORPTION;
            default -> null;
        };
    }

    private static ItemStack[] clone(ItemStack[] items) {
        ItemStack[] copy = new ItemStack[items.length];
        for (int index = 0; index < items.length; index++) {
            copy[index] = items[index] == null ? null : items[index].clone();
        }
        return copy;
    }

    /** A pre-pit potion effect, stored by its vanilla id so YAML stays plain. */
    record SavedEffect(String key, int duration, int amplifier) {

        SavedEffect {
            key = key == null ? "" : key.trim().toLowerCase(Locale.ROOT);
            amplifier = Math.max(0, amplifier);
        }
    }
}
