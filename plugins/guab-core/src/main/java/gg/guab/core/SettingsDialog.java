package gg.guab.core;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/** The Services / Settings entry page: Display, Feedback or the chat summary. */
final class SettingsDialog {

    private final GuabCorePlugin plugin;
    private final HubService hub;
    private final SettingsPageDialog display;
    private final SettingsPageDialog feedback;

    SettingsDialog(GuabCorePlugin plugin, HubService hub) {
        this.plugin = plugin;
        this.hub = hub;
        this.display = new SettingsPageDialog(plugin, hub, SettingsPageDialog.Page.DISPLAY, this::open);
        this.feedback = new SettingsPageDialog(plugin, hub, SettingsPageDialog.Page.FEEDBACK, this::open);
    }

    void open(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        List<DialogBody> body = List.of(
                GuabDialogs.item(GuabDialogs.named(Material.COMPARATOR, "Interface"),
                        Component.text("Your Guab interface", NamedTextColor.GRAY)),
                GuabDialogs.plain(Component.text(
                        "Display controls what you see; Feedback controls sounds and pranks.",
                        NamedTextColor.GRAY)));

        List<ActionButton> actions = List.of(
                GuabDialogs.button(plugin,
                        Component.text("Display", NamedTextColor.AQUA),
                        Component.text("Sidebar, tab list, nametag, action bar and titles."),
                        150, display::open),
                GuabDialogs.button(plugin,
                        Component.text("Feedback", NamedTextColor.LIGHT_PURPLE),
                        Component.text("Sounds, rickroll motion and rickroll opt-out."),
                        150, feedback::open),
                GuabDialogs.button(plugin,
                        Component.text("Chat summary", NamedTextColor.GRAY),
                        Component.text("Print the old clickable summary in chat."),
                        150, this::summary));

        player.showDialog(GuabDialogs.build(
                Component.text("Settings", NamedTextColor.GOLD),
                body, actions, GuabDialogs.closeButton(), 2));
    }

    private void summary(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        PlayerPreferencesStore.Preferences prefs =
                plugin.preferences().snapshot(player.getUniqueId());
        player.sendMessage(Component.text("[Settings]", NamedTextColor.GOLD)
                .append(Component.text(" Click a button to toggle it.", NamedTextColor.GRAY)));
        for (PlayerPreferencesStore.Toggle toggle : HubSettings.TOGGLES) {
            player.sendMessage(toggleButton(toggle, prefs.get(toggle)));
        }
    }

    private Component toggleButton(PlayerPreferencesStore.Toggle toggle, boolean enabled) {
        String label = HubSettings.labelText(toggle);
        String state = enabled ? "ON" : "OFF";
        return Component.text("  " + label + ": ", NamedTextColor.GRAY)
                .append(Component.text("[" + state + "]", enabled
                                ? NamedTextColor.GREEN : NamedTextColor.RED)
                        .clickEvent(ClickEvent.runCommand(
                                "/hud " + toggle.key() + " toggle"))
                        .hoverEvent(HoverEvent.showText(
                                Component.text("Click to turn "
                                        + label.toLowerCase(Locale.ROOT)
                                        + (enabled ? " off" : " on"), NamedTextColor.GRAY))));
    }
}
