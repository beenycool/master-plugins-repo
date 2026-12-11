package gg.guab.core;

import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;

/** The Services page: one Profile page and one Settings page. */
final class ServicesDialog {

    private final GuabCorePlugin plugin;
    private final ProfileDialog profile;
    private final SettingsDialog settings;

    ServicesDialog(GuabCorePlugin plugin, HubService hub, ProfileService profiles) {
        this.plugin = plugin;
        this.profile = new ProfileDialog(plugin, hub, profiles, this::open);
        this.settings = new SettingsDialog(plugin, hub, this::open);
    }

    void open(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        List<DialogBody> body = List.of(
                GuabDialogs.item(GuabDialogs.named(Material.BOOK, "Services"),
                        Component.text("Your record and your interface", NamedTextColor.GRAY)),
                GuabDialogs.plain(Component.text(
                        "Profile is read-only. Settings changes what you see and hear.",
                        NamedTextColor.GRAY)));

        List<ActionButton> actions = List.of(
                GuabDialogs.button(plugin,
                        Component.text("Profile", NamedTextColor.GOLD),
                        Component.text("Points, stats, pub and marriage."),
                        150, profile::open),
                GuabDialogs.button(plugin,
                        Component.text("Settings", NamedTextColor.AQUA),
                        Component.text("Display and feedback toggles."),
                        150, settings::open));

        player.showDialog(GuabDialogs.build(
                Component.text("Services", NamedTextColor.GOLD),
                body, actions, GuabDialogs.closeButton(), 2));
    }

    void openSettings(Player player) {
        settings.open(player);
    }
}
