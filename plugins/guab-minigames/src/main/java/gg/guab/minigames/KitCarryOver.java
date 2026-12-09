package gg.guab.minigames;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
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
 */
final class KitCarryOver {

    /** {@code guabmarriage:wedding_ring}, the PDC byte GuabMarriage writes. */
    static final NamespacedKey WEDDING_RING = new NamespacedKey("guabmarriage", "wedding_ring");

    /** Main storage of a player inventory: 36 slots, hotbar first. */
    static final int INVENTORY_SLOTS = 36;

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
     * stacks go to a free slot first and fall back to their original slot; an
     * offhand ring always returns to the offhand. Anything that still has no
     * home is dropped, never deleted.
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
            Carried entry = main.get(index);
            int slot = plan[index];
            if (slot >= 0) {
                inventory.setItem(slot, entry.stack());
            } else {
                player.getWorld().dropItemNaturally(player.getLocation(), entry.stack());
            }
        }
        for (Carried entry : offHand(carried)) {
            inventory.setItemInOffHand(entry.stack());
        }
    }

    /**
     * Pure slot planner: each carried stack goes to the first free slot, or back
     * to its original slot when the kit filled the inventory. A negative result
     * means the caller must drop the stack rather than delete it. The
     * {@code occupied} array is updated in place so two stacks never share a slot.
     */
    static int[] planSlots(int[] preferredSlots, boolean[] occupied) {
        if (preferredSlots == null || occupied == null) {
            return new int[0];
        }
        int[] plan = new int[preferredSlots.length];
        for (int index = 0; index < preferredSlots.length; index++) {
            int slot = firstFree(occupied);
            if (slot < 0) {
                int preferred = preferredSlots[index];
                slot = preferred >= 0 && preferred < occupied.length ? preferred : -1;
            }
            plan[index] = slot;
            if (slot >= 0) {
                occupied[slot] = true;
            }
        }
        return plan;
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

    /** A stack and the slot it came from, so a full kit cannot lose it. */
    record Carried(ItemStack stack, int slot) {
    }
}
