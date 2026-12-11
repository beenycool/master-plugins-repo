package gg.guab.core;

import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** The single settings page: every display and feedback toggle in one place. */
final class SettingsPageDialog {

    enum Page {
        ALL("Settings", "Every Guab preference on one page.", Material.COMPARATOR,
                HubSettings.TOGGLES);

        private final String title;
        private final String description;
        private final Material icon;
        private final List<PlayerPreferencesStore.Toggle> toggles;

        List<PlayerPreferencesStore.Toggle> toggles() {
            return toggles;
        }

        Page(String title, String description, Material icon,
             List<PlayerPreferencesStore.Toggle> toggles) {
            this.title = title;
            this.description = description;
            this.icon = icon;
            this.toggles = toggles;
        }
    }

    private final GuabCorePlugin plugin;
    private final HubService hub;
    private final Page page;
    private final Consumer<Player> back;

    SettingsPageDialog(GuabCorePlugin plugin, HubService hub, Page page, Consumer<Player> back) {
        this.plugin = plugin;
        this.hub = hub;
        this.page = page;
        this.back = back;
    }

    void open(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        PlayerPreferencesStore.Preferences snapshot =
                plugin.preferences().snapshot(player.getUniqueId());
        List<DialogInput> inputs = HubSettings.inputs(page.toggles, snapshot);

        ActionButton save = GuabDialogs.button(plugin,
                Component.text("Save", NamedTextColor.GREEN),
                Component.text("Apply these settings now."), 120,
                (clicker, response) -> save(clicker, response, snapshot));

        List<DialogBody> body = List.of(
                GuabDialogs.item(GuabDialogs.named(page.icon, page.title),
                        Component.text(page.description, NamedTextColor.GRAY)),
                GuabDialogs.plain(Component.text(
                        "Changes apply when you save.", NamedTextColor.GRAY)));

        player.showDialog(GuabDialogs.build(
                Component.text(page.title, NamedTextColor.GOLD),
                body, inputs, List.of(save),
                GuabDialogs.closeButton("Cancel"), 1));
    }

    private void save(Player player, DialogResponseView response,
                      PlayerPreferencesStore.Preferences snapshot) {
        if (player == null || !player.isOnline()) {
            return;
        }
        Map<String, Boolean> values = new HashMap<>();
        for (PlayerPreferencesStore.Toggle toggle : page.toggles) {
            String key = HubSettings.inputKey(toggle);
            values.put(key, response.getBoolean(key));
        }
        Map<PlayerPreferencesStore.Toggle, Boolean> changes;
        try {
            changes = HubSettings.changed(snapshot, values, page.toggles);
        } catch (RuntimeException exception) {
            player.sendMessage(GuabMessages.error("Settings", "Could not read those settings."));
            return;
        }
        if (changes.isEmpty()) {
            player.sendMessage(GuabMessages.info("Settings", "No settings changed."));
            back.accept(player);
            return;
        }
        try {
            changes.forEach((toggle, value) ->
                    plugin.preferences().set(player.getUniqueId(), toggle, value));
            hub.refreshHud(player);
        } catch (RuntimeException exception) {
            player.sendMessage(GuabMessages.error("Settings", "Could not save those settings."));
            return;
        }
        player.sendMessage(GuabMessages.info("Settings", "Settings saved."));
        back.accept(player);
    }
}
