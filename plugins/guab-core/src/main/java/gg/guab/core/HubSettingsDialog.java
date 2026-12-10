package gg.guab.core;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The core Settings tile: eight preference toggles with Save/Cancel. */
final class HubSettingsDialog {

    private final GuabCorePlugin plugin;
    private final HubService hub;

    HubSettingsDialog(GuabCorePlugin plugin, HubService hub) {
        this.plugin = plugin;
        this.hub = hub;
    }

    void open(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        PlayerPreferencesStore.Preferences snapshot =
                plugin.preferences().snapshot(player.getUniqueId());
        List<DialogInput> inputs = HubSettings.inputs(snapshot);

        ActionButton save = ActionButton.builder(Component.text("Save", NamedTextColor.GREEN))
                .width(120)
                .tooltip(Component.text("Apply these settings now", NamedTextColor.GRAY))
                .action(DialogAction.customClick((response, audience) -> {
                    if (audience instanceof Player clicker) {
                        plugin.getServer().getScheduler().runTask(plugin,
                                () -> save(clicker, response, snapshot));
                    }
                }, HubDialogs.options()))
                .build();
        ActionButton cancel = HubDialogs.closeButton("Cancel");

        List<DialogBody> body = List.of(
                HubDialogs.item(HubDialogs.named(Material.COMPARATOR, "Interface"),
                        Component.text("Your Guab interface", NamedTextColor.GRAY)),
                HubDialogs.plain(Component.text(
                        "Choose what you want to see. Changes apply when you save.",
                        NamedTextColor.GRAY)));

        Component title = Component.text("Settings", NamedTextColor.GOLD);
        DialogBase base = DialogBase.builder(title)
                .externalTitle(title)
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .body(body)
                .inputs(inputs)
                .build();

        // One Save action in the body and one Cancel in the footer; passing Cancel
        // in both slots rendered two identical buttons.
        player.showDialog(Dialog.create(factory -> factory.empty()
                .base(base)
                .type(DialogType.multiAction(List.of(save), cancel, 1))));
    }

    private void save(Player player, DialogResponseView response,
                      PlayerPreferencesStore.Preferences snapshot) {
        if (!player.isOnline()) {
            return;
        }
        Map<PlayerPreferencesStore.Toggle, Boolean> changes;
        try {
            changes = HubSettings.changed(snapshot, values(response));
        } catch (RuntimeException exception) {
            player.sendMessage(GuabMessages.error("Guab",
                    "Could not read those settings."));
            return;
        }
        if (changes.isEmpty()) {
            player.sendMessage(GuabMessages.info("Guab", "No settings changed."));
            return;
        }
        try {
            changes.forEach((toggle, value) ->
                    plugin.preferences().set(player.getUniqueId(), toggle, value));
            hub.refreshHud(player);
        } catch (RuntimeException exception) {
            player.sendMessage(GuabMessages.error("Guab",
                    "Could not save those settings."));
            return;
        }
        player.sendMessage(GuabMessages.info("Guab", "Settings saved."));
    }

    private static Map<String, Boolean> values(DialogResponseView response) {
        Map<String, Boolean> values = new HashMap<>();
        for (PlayerPreferencesStore.Toggle toggle : HubSettings.TOGGLES) {
            String key = HubSettings.inputKey(toggle);
            values.put(key, response.getBoolean(key));
        }
        return values;
    }
}
