package gg.guab.core;

import org.bukkit.entity.Player;

import java.util.function.Consumer;

/** The Services / Settings page: every Guab preference on one screen. */
final class SettingsDialog {

    private final SettingsPageDialog all;

    SettingsDialog(GuabCorePlugin plugin, HubService hub, Consumer<Player> back) {
        this.all = new SettingsPageDialog(plugin, hub, SettingsPageDialog.Page.ALL, back);
    }

    void open(Player player) {
        all.open(player);
    }
}
