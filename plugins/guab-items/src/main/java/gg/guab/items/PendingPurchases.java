package gg.guab.items;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Paid pints that are still waiting for their pour animation to finish.
 *
 * <p>The ledger charge happens immediately; the item arrives a few ticks later
 * so the pint can land on the bar. If the buyer disconnects in that window the
 * pour must become a refund instead of a silent loss. This class is pure state
 * so the "refund on quit" path can be tested without a live server.</p>
 */
final class PendingPurchases {

    /** One charged pint awaiting delivery. {@code paid} is the exact ledger charge. */
    record Purchase(long id, UUID player, BeerBrand brand, int amount, long paid) {
    }

    private final Map<UUID, List<Purchase>> pending = new HashMap<>();
    private long nextId = 1L;

    /** Records a pour that has already been charged and returns its receipt. */
    Purchase hold(UUID player, BeerBrand brand, int amount, long paid) {
        Purchase purchase = new Purchase(nextId++, player, brand, amount, paid);
        pending.computeIfAbsent(player, id -> new ArrayList<>()).add(purchase);
        return purchase;
    }

    /**
     * Removes and returns every pour waiting for a player. Used on quit so the
     * ledger can refund each one; the later delivery task then finds nothing.
     */
    List<Purchase> take(UUID player) {
        List<Purchase> held = pending.remove(player);
        return held == null ? List.of() : held;
    }

    /**
     * Removes one exact pour before delivery. Returns false when it was already
     * refunded by quit/shutdown, so the task cannot hand out a free pint.
     */
    boolean release(Purchase purchase) {
        List<Purchase> held = pending.get(purchase.player());
        if (held == null) {
            return false;
        }
        boolean removed = held.removeIf(candidate -> candidate.id() == purchase.id());
        if (!removed) {
            return false;
        }
        if (held.isEmpty()) {
            pending.remove(purchase.player());
        }
        return true;
    }

    /** Drains every outstanding pour, for plugin disable. */
    List<Purchase> drainAll() {
        List<Purchase> all = new ArrayList<>();
        for (List<Purchase> held : pending.values()) {
            all.addAll(held);
        }
        pending.clear();
        return all;
    }

    int size(UUID player) {
        List<Purchase> held = pending.get(player);
        return held == null ? 0 : held.size();
    }
}
