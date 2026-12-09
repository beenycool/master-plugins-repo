package gg.guab.items;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Per-owner bookkeeping for temporary display entities (poured pints, dart
 * labels, wall darts). Every display is tracked from the tick it spawns so a
 * visit end, world change, plugin disable or server {@code /reload} can remove
 * exactly the entities this feature created instead of leaking ghosts.
 *
 * <p>Removal is identity-based: two equal but distinct display references never
 * remove each other.</p>
 */
final class DisplayTracker<T> {

    private final Map<UUID, List<T>> owned = new LinkedHashMap<>();

    /** Starts tracking a display for its owner. */
    void track(UUID owner, T display) {
        if (owner == null || display == null) {
            return;
        }
        owned.computeIfAbsent(owner, id -> new ArrayList<>()).add(display);
    }

    /** Stops tracking one display without removing it. Returns true when it was tracked. */
    boolean drop(UUID owner, T display) {
        if (owner == null || display == null) {
            return false;
        }
        List<T> displays = owned.get(owner);
        if (displays == null) {
            return false;
        }
        for (int index = 0; index < displays.size(); index++) {
            if (displays.get(index) == display) {
                displays.remove(index);
                if (displays.isEmpty()) {
                    owned.remove(owner);
                }
                return true;
            }
        }
        return false;
    }

    /** Hands back every display owned by the player and forgets them. */
    List<T> removeAll(UUID owner) {
        if (owner == null) {
            return List.of();
        }
        List<T> displays = owned.remove(owner);
        return displays == null ? List.of() : displays;
    }

    /** Hands back every tracked display, in insertion order, and clears the tracker. */
    List<T> drain() {
        List<T> displays = new ArrayList<>();
        for (List<T> ownedDisplays : owned.values()) {
            displays.addAll(ownedDisplays);
        }
        owned.clear();
        return displays;
    }

    /** Number of displays currently tracked for one owner. */
    int count(UUID owner) {
        List<T> displays = owned.get(owner);
        return displays == null ? 0 : displays.size();
    }

    /** Number of displays currently tracked across every owner. */
    int size() {
        int total = 0;
        for (List<T> displays : owned.values()) {
            total += displays.size();
        }
        return total;
    }
}
