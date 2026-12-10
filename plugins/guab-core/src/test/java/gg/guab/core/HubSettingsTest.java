package gg.guab.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HubSettingsTest {

    @Test
    void everyToggleHasAUniqueInputKey() {
        Set<String> keys = new HashSet<>();
        for (PlayerPreferencesStore.Toggle toggle : HubSettings.TOGGLES) {
            assertTrue(keys.add(HubSettings.inputKey(toggle)),
                    "duplicate input key for " + toggle);
        }
        assertEquals(PlayerPreferencesStore.Toggle.values().length,
                HubSettings.TOGGLES.size());
    }

    @Test
    void everyToggleHasAUniqueLabelSharedByTheDialogAndSummary() {
        Set<String> labels = new HashSet<>();
        for (PlayerPreferencesStore.Toggle toggle : HubSettings.TOGGLES) {
            assertTrue(labels.add(HubSettings.labelText(toggle)),
                    "duplicate label for " + toggle);
        }
    }

    @Test
    void displayAndFeedbackPagesPartitionEveryToggleWithoutOverlap() {
        Set<PlayerPreferencesStore.Toggle> pageToggles = new HashSet<>();
        pageToggles.addAll(HubSettings.DISPLAY);
        pageToggles.addAll(HubSettings.FEEDBACK);

        assertEquals(Set.copyOf(HubSettings.TOGGLES), pageToggles);
        assertEquals(HubSettings.TOGGLES.size(),
                HubSettings.DISPLAY.size() + HubSettings.FEEDBACK.size());
        assertTrue(HubSettings.DISPLAY.stream().noneMatch(HubSettings.FEEDBACK::contains));
    }

    @Test
    void readingIgnoresUnknownAndMissingKeys() {
        Map<String, Boolean> values = Map.of(
                HubSettings.inputKey(PlayerPreferencesStore.Toggle.SIDEBAR), false,
                "bogus", true);

        Map<PlayerPreferencesStore.Toggle, Boolean> read = HubSettings.read(values);

        assertEquals(Map.of(PlayerPreferencesStore.Toggle.SIDEBAR, false), read);
    }

    @Test
    void changedOnlyReturnsDifferencesFromTheSnapshot(@TempDir Path temp) {
        PlayerPreferencesStore store = new PlayerPreferencesStore(temp);
        UUID player = UUID.randomUUID();
        PlayerPreferencesStore.Preferences snapshot = store.snapshot(player);

        Map<String, Boolean> values = new HashMap<>();
        for (PlayerPreferencesStore.Toggle toggle : HubSettings.TOGGLES) {
            values.put(HubSettings.inputKey(toggle), snapshot.get(toggle));
        }
        values.put(HubSettings.inputKey(PlayerPreferencesStore.Toggle.SIDEBAR), false);
        values.put(HubSettings.inputKey(PlayerPreferencesStore.Toggle.SOUNDS), false);
        values.put("bogus", true);
        values.remove(HubSettings.inputKey(PlayerPreferencesStore.Toggle.TAB));

        Map<PlayerPreferencesStore.Toggle, Boolean> changes =
                HubSettings.changed(snapshot, values);

        assertEquals(Map.of(
                PlayerPreferencesStore.Toggle.SIDEBAR, false,
                PlayerPreferencesStore.Toggle.SOUNDS, false), changes);
    }

    @Test
    void changedHandlesNullSnapshotsAndResponses(@TempDir Path temp) {
        UUID player = UUID.randomUUID();
        PlayerPreferencesStore.Preferences snapshot =
                new PlayerPreferencesStore(temp).snapshot(player);

        assertTrue(HubSettings.changed(null, Map.of()).isEmpty());
        assertTrue(HubSettings.changed(snapshot, null).isEmpty());
    }
}
