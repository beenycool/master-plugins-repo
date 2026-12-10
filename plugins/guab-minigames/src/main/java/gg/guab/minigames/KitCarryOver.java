package gg.guab.minigames;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Keeps a short list of player-owned stacks (today: the bound wedding ring)
 * across the Creeper kit's inventory clear.
 *
 * <p>GuabMarriage restores its bound ring on respawn, then the kit wiped the
 * inventory a tick later. This helper takes tagged stacks out before the wipe
 * and writes them back afterwards, so guab-minigames never depends on
 * guab-marriage: the PDC key and its byte payload are a stable data contract.
 * The slot planning is pure Java and unit-tested without a server.</p>
 *
 * <p><b>Saved-inventory contract:</b> the kit fills every layout slot, so a
 * restored ring may find no safe home. In that case it is deliberately left
 * out of the live inventory, never dropped into sword/shield/tool slots.
 * {@link BattlePit#join(org.bukkit.entity.Player)} captures the complete
 * pre-pit inventory before calling {@code CreeperKit.resetAndGive}, and that
 * saved copy (ring included) is applied again on leave, so omitting the live
 * ring loses nothing and can never duplicate it (the restore clears first).</p>
 */
final class KitCarryOver {

    /** {@code guabmarriage:wedding_ring}, the PDC byte GuabMarriage writes. */
    static final NamespacedKey WEDDING_RING = new NamespacedKey("guabmarriage", "wedding_ring");

    /** Main storage of a player inventory: 36 slots, hotbar first. */
    static final int INVENTORY_SLOTS = 36;

    /**
     * Slots that hold the kit's permanent weapons and tools: sword (0), shield
     * (6), bow (8), golden pickaxe (30), crossbow (31) and axe (33). A carried
     * stack must never be restored into one of these, even if the slot looks
     * empty at that instant; the restock or respawn kit would then overwrite
     * the ring, or the ring would overwrite the fighter's only weapon.
     */
    static final Set<Integer> ESSENTIAL_SLOTS = Set.of(0, 6, 8, 30, 31, 33);

    /**
     * Sentinel slot for the offhand. Negative so it can never collide with a
     * main-storage index and never reaches {@link #planSlots(int[], boolean[])}.
     */
    static final int OFFHAND_SLOT = -2;

    private KitCarryOver() {
    }

    /** True when the stack carries the bound wedding ring tag. */
    static boolean isWeddingRing(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) {
            return false;
        }
        ItemMeta meta = stack.getItemMeta();
        return meta != null && meta.getPersistentDataContainer()
                .has(WEDDING_RING, PersistentDataType.BYTE);
    }

    /** Copies matching stacks out of main storage and the offhand, remembering each slot. */
    static List<Carried> extract(PlayerInventory inventory, Predicate<ItemStack> keep) {
        List<Carried> carried = new ArrayList<>();
        if (inventory == null || keep == null) {
            return carried;
        }
        int slots = Math.min(INVENTORY_SLOTS, inventory.getSize());
        for (int slot = 0; slot < slots; slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item != null && !item.getType().isAir() && keep.test(item)) {
                carried.add(new Carried(item.clone(), slot));
            }
        }
        ItemStack offHand = inventory.getItemInOffHand();
        if (offHand != null && !offHand.getType().isAir() && keep.test(offHand)) {
            carried.add(new Carried(offHand.clone(), OFFHAND_SLOT));
        }
        return carried;
    }

    /** Carried stacks that belong in main storage (hotbar/backpack). */
    static List<Carried> mainStorage(List<Carried> carried) {
        List<Carried> main = new ArrayList<>();
        if (carried == null) {
            return main;
        }
        for (Carried entry : carried) {
            if (entry != null && entry.slot() != OFFHAND_SLOT) {
                main.add(entry);
            }
        }
        return main;
    }

    /** Carried stacks that belong in the offhand. */
    static List<Carried> offHand(List<Carried> carried) {
        List<Carried> offHand = new ArrayList<>();
        if (carried == null) {
            return offHand;
        }
        for (Carried entry : carried) {
            if (entry != null && entry.slot() == OFFHAND_SLOT) {
                offHand.add(entry);
            }
        }
        return offHand;
    }

    /**
     * Puts the carried stacks back after the kit has been applied. Main-storage
     * stacks go to their original slot when it is free and safe, otherwise to
     * the first genuinely free slot that is not an essential kit slot; an
     * offhand ring always returns to the offhand. A stack with no safe home is
     * left out on purpose: the pre-pit saved inventory still owns it and is
     * restored on leave. It is never overwritten and never dropped.
     */
    static void restore(Player player, List<Carried> carried) {
        if (player == null || carried == null || carried.isEmpty()) {
            return;
        }
        PlayerInventory inventory = player.getInventory();
        List<Carried> main = mainStorage(carried);
        int slots = Math.min(INVENTORY_SLOTS, inventory.getSize());
        boolean[] occupied = new boolean[slots];
        for (int slot = 0; slot < slots; slot++) {
            ItemStack item = inventory.getItem(slot);
            occupied[slot] = item != null && !item.getType().isAir();
        }
        int[] preferred = new int[main.size()];
        for (int index = 0; index < main.size(); index++) {
            preferred[index] = main.get(index).slot();
        }
        int[] plan = planSlots(preferred, occupied);
        for (int index = 0; index < main.size(); index++) {
            int slot = plan[index];
            if (slot < 0) {
                // The kit filled every safe slot. The ring stays in the saved
                // pre-pit inventory and comes back through BattlePit#restore;
                // dropping it here would duplicate it, and overwriting a kit
                // slot would delete a weapon or tool.
                continue;
            }
            inventory.setItem(slot, main.get(index).stack());
        }
        for (Carried entry : offHand(carried)) {
            inventory.setItemInOffHand(entry.stack());
        }
    }

    /**
     * Pure slot planner: each carried stack goes back to its original slot only
     * when that slot is genuinely free and not essential, otherwise to the first
     * free non-essential slot. A negative result means "leave it out"; the
     * caller must never overwrite a kit slot or drop the stack. The
     * {@code occupied} array is updated in place so two stacks never share a
     * slot.
     */
    static int[] planSlots(int[] preferredSlots, boolean[] occupied) {
        if (preferredSlots == null) {
            return new int[0];
        }
        int[] plan = new int[preferredSlots.length];
        if (occupied == null) {
            Arrays.fill(plan, -1);
            return plan;
        }
        for (int index = 0; index < preferredSlots.length; index++) {
            int preferred = preferredSlots[index];
            int slot = restorable(preferred, occupied)
                    ? preferred
                    : firstRestorable(occupied);
            plan[index] = slot;
            if (slot >= 0) {
                occupied[slot] = true;
            }
        }
        return plan;
    }

    /** True when the slot exists, is free, and is not an essential kit slot. */
    static boolean restorable(int slot, boolean[] occupied) {
        return occupied != null
                && slot >= 0
                && slot < occupied.length
                && !occupied[slot]
                && !isEssentialSlot(slot);
    }

    /** True for sword, shield, bow, pickaxe, crossbow and axe slots. */
    static boolean isEssentialSlot(int slot) {
        return ESSENTIAL_SLOTS.contains(slot);
    }

    /** Index of the first unoccupied slot (hotbar first), or -1. */
    static int firstFree(boolean[] occupied) {
        if (occupied == null) {
            return -1;
        }
        for (int slot = 0; slot < occupied.length; slot++) {
            if (!occupied[slot]) {
                return slot;
            }
        }
        return -1;
    }

    /** Index of the first free, non-essential slot (hotbar first), or -1. */
    static int firstRestorable(boolean[] occupied) {
        if (occupied == null) {
            return -1;
        }
        for (int slot = 0; slot < occupied.length; slot++) {
            if (!occupied[slot] && !isEssentialSlot(slot)) {
                return slot;
            }
        }
        return -1;
    }

    /** A stack and the slot it came from, so a full kit cannot lose it. */
    record Carried(ItemStack stack, int slot) {
    }
}
