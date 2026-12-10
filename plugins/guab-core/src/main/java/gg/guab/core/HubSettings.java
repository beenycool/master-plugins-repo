package gg.guab.core;

import io.papermc.paper.registry.data.dialog.input.DialogInput;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Pure mapping between dialog input keys and {@link PlayerPreferencesStore.Toggle}s. */
final class HubSettings {

    static final List<PlayerPreferencesStore.Toggle> TOGGLES = List.of(
            PlayerPreferencesStore.Toggle.SIDEBAR,
            PlayerPreferencesStore.Toggle.TAB,
            PlayerPreferencesStore.Toggle.NAMETAG,
            PlayerPreferencesStore.Toggle.SOUNDS,
            PlayerPreferencesStore.Toggle.ACTIONBAR,
            PlayerPreferencesStore.Toggle.TITLES,
            PlayerPreferencesStore.Toggle.RICKROLL_REDUCED_MOTION,
            PlayerPreferencesStore.Toggle.RICKROLL_OPT_OUT);

    /** Everything that changes what the player sees. */
    static final List<PlayerPreferencesStore.Toggle> DISPLAY = List.of(
            PlayerPreferencesStore.Toggle.SIDEBAR,
            PlayerPreferencesStore.Toggle.TAB,
            PlayerPreferencesStore.Toggle.NAMETAG,
            PlayerPreferencesStore.Toggle.ACTIONBAR,
            PlayerPreferencesStore.Toggle.TITLES);

    /** Everything that changes what the player hears or how pranks render. */
    static final List<PlayerPreferencesStore.Toggle> FEEDBACK = List.of(
            PlayerPreferencesStore.Toggle.SOUNDS,
            PlayerPreferencesStore.Toggle.RICKROLL_REDUCED_MOTION,
            PlayerPreferencesStore.Toggle.RICKROLL_OPT_OUT);

    private HubSettings() {
    }

    static String inputKey(PlayerPreferencesStore.Toggle toggle) {
        return switch (toggle) {
            case SIDEBAR -> "sidebar";
            case TAB -> "tab";
            case NAMETAG -> "nametag";
            case SOUNDS -> "sounds";
            case ACTIONBAR -> "actionbar";
            case TITLES -> "titles";
            case RICKROLL_REDUCED_MOTION -> "rickroll_reduced_motion";
            case RICKROLL_OPT_OUT -> "rickroll_opt_out";
        };
    }

    /** The one label shared by the dialog, chat summary and quick-flip feedback. */
    static String labelText(PlayerPreferencesStore.Toggle toggle) {
        return switch (toggle) {
            case SIDEBAR -> "Sidebar";
            case TAB -> "Tab list";
            case NAMETAG -> "Nametag points";
            case SOUNDS -> "Sounds";
            case ACTIONBAR -> "Action bar";
            case TITLES -> "Arrival titles";
            case RICKROLL_REDUCED_MOTION -> "Rickroll reduced motion";
            case RICKROLL_OPT_OUT -> "Rickroll opt-out";
        };
    }

    static Component label(PlayerPreferencesStore.Toggle toggle) {
        return Component.text(labelText(toggle), NamedTextColor.WHITE);
    }

    static List<DialogInput> inputs(PlayerPreferencesStore.Preferences preferences) {
        return inputs(TOGGLES, preferences);
    }

    static List<DialogInput> inputs(List<PlayerPreferencesStore.Toggle> toggles,
                                    PlayerPreferencesStore.Preferences preferences) {
        List<PlayerPreferencesStore.Toggle> safe = toggles == null ? List.of() : toggles;
        List<DialogInput> inputs = new ArrayList<>(safe.size());
        for (PlayerPreferencesStore.Toggle toggle : safe) {
            inputs.add(DialogInput.bool(inputKey(toggle), label(toggle))
                    .initial(preferences != null && preferences.get(toggle))
                    .onTrue("ON")
                    .onFalse("OFF")
                    .build());
        }
        return inputs;
    }

    /** Reads known booleans from a dialog response; unknown and missing keys are ignored. */
    static Map<PlayerPreferencesStore.Toggle, Boolean> read(Map<String, Boolean> values) {
        return read(TOGGLES, values);
    }

    static Map<PlayerPreferencesStore.Toggle, Boolean> read(
            List<PlayerPreferencesStore.Toggle> toggles, Map<String, Boolean> values) {
        EnumMap<PlayerPreferencesStore.Toggle, Boolean> result =
                new EnumMap<>(PlayerPreferencesStore.Toggle.class);
        if (values == null || toggles == null) {
            return result;
        }
        for (PlayerPreferencesStore.Toggle toggle : toggles) {
            Boolean value = values.get(inputKey(toggle));
            if (value != null) {
                result.put(toggle, value);
            }
        }
        return result;
    }

    /** Only the toggles whose dialog value differs from the opened snapshot. */
    static Map<PlayerPreferencesStore.Toggle, Boolean> changed(
            PlayerPreferencesStore.Preferences snapshot, Map<String, Boolean> values) {
        return changed(snapshot, values, TOGGLES);
    }

    static Map<PlayerPreferencesStore.Toggle, Boolean> changed(
            PlayerPreferencesStore.Preferences snapshot, Map<String, Boolean> values,
            List<PlayerPreferencesStore.Toggle> toggles) {
        EnumMap<PlayerPreferencesStore.Toggle, Boolean> changes =
                new EnumMap<>(PlayerPreferencesStore.Toggle.class);
        if (snapshot == null) {
            return changes;
        }
        for (Map.Entry<PlayerPreferencesStore.Toggle, Boolean> entry
                : read(toggles, values).entrySet()) {
            if (entry.getValue() != snapshot.get(entry.getKey())) {
                changes.put(entry.getKey(), entry.getValue());
            }
        }
        return changes;
    }
}
