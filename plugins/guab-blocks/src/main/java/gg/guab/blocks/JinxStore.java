package gg.guab.blocks;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Bookkeeping for attribute modifiers that a jinx added and still has to remove.
 *
 * <p>Every modifier is tracked by its attribute id and modifier key. Re-applying
 * the same attribute replaces the tracked entry instead of stacking, and
 * {@link #take(UUID)} removes the record before the caller touches the player so
 * a failed restore cannot loop forever. The class is plain Java so it can be
 * unit-tested without a server.</p>
 */
public final class JinxStore {

    public record Tracked(String attribute, String modifierKey) {
    }

    private final Map<UUID, LinkedHashMap<String, Tracked>> pending = new LinkedHashMap<>();

    /** Records a modifier and returns true when it was not already tracked. */
    public boolean track(UUID player, String attribute, String modifierKey) {
        if (player == null || attribute == null || modifierKey == null) {
            return false;
        }
        LinkedHashMap<String, Tracked> entries =
                pending.computeIfAbsent(player, ignored -> new LinkedHashMap<>());
        boolean added = !entries.containsKey(modifierKey);
        entries.put(modifierKey, new Tracked(attribute, modifierKey));
        return added;
    }

    /** Removes and returns the player's tracked modifiers in insertion order. */
    public List<Tracked> take(UUID player) {
        if (player == null) {
            return List.of();
        }
        LinkedHashMap<String, Tracked> entries = pending.remove(player);
        return entries == null ? List.of() : List.copyOf(entries.values());
    }

    /** Returns a copy of the player's tracked modifiers without removing them. */
    public List<Tracked> peek(UUID player) {
        if (player == null) {
            return List.of();
        }
        LinkedHashMap<String, Tracked> entries = pending.get(player);
        return entries == null ? List.of() : new ArrayList<>(entries.values());
    }

    public boolean isEmpty() {
        return pending.isEmpty();
    }

    public int trackedPlayers() {
        return pending.size();
    }

    public int trackedModifiers() {
        int total = 0;
        for (Map<String, Tracked> entries : pending.values()) {
            total += entries.size();
        }
        return total;
    }

    public void clear() {
        pending.clear();
    }
}
