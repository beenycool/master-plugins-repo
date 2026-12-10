package gg.guab.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;

/** Registers the three tiles GuabCore owns: Settings, Points and Stats. */
final class CoreHubTiles {

    private final GuabCorePlugin plugin;
    private final HubService hub;

    CoreHubTiles(GuabCorePlugin plugin, HubService hub) {
        this.plugin = plugin;
        this.hub = hub;
    }

    void register() {
        hub.register(plugin, HubTile.builder("settings")
                .order(80)
                .icon(HubDialogs.named(Material.COMPARATOR, "Settings"))
                .label(Component.text("Settings", NamedTextColor.WHITE))
                .tooltip(Component.text("Sidebar, tab, sounds and rickroll options.",
                        NamedTextColor.GRAY))
                .core(this::openSettings)
                .build());

        hub.register(plugin, HubTile.builder("points")
                .order(60)
                .icon(HubDialogs.named(Material.GOLD_INGOT, "Points"))
                .label(Component.text("Points", NamedTextColor.GOLD))
                .tooltip(Component.text("Balance, top three and the payment hint.",
                        NamedTextColor.GRAY))
                .core(player -> new HubPointsDialog(hub).open(player))
                .build());

        hub.register(plugin, HubTile.builder("stats")
                .order(70)
                .icon(HubDialogs.named(Material.IRON_SWORD, "Stats"))
                .label(Component.text("Stats", NamedTextColor.AQUA))
                .tooltip(Component.text("Kills, deaths, void deaths and rickrolls.",
                        NamedTextColor.GRAY))
                .core(player -> new HubStatsDialog(hub).open(player))
                .build());
    }

    private void openSettings(Player player) {
        new HubSettingsDialog(plugin, hub).open(player);
    }
}
