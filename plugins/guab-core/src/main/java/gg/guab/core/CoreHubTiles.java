package gg.guab.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;

/** Registers the core-owned Services tile. Spleens is registered separately. */
final class CoreHubTiles {

    private final GuabCorePlugin plugin;
    private final HubService hub;
    private final ServicesDialog services;

    CoreHubTiles(GuabCorePlugin plugin, HubService hub, ProfileService profiles) {
        this.plugin = plugin;
        this.hub = hub;
        this.services = new ServicesDialog(plugin, hub, profiles);
    }

    void register() {
        hub.register(plugin, HubTile.builder("services")
                .order(50)
                .icon(GuabDialogs.named(Material.BOOK, "Services"))
                .label(Component.text("Services", NamedTextColor.AQUA))
                .tooltip(Component.text("Profile, points, stats and settings.",
                        NamedTextColor.GRAY))
                .visible(player -> true)
                .core(services::open)
                .build());
    }

    ServicesDialog services() {
        return services;
    }
}
