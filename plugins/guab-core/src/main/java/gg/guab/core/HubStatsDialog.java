package gg.guab.core;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

/** The core Stats tile: the four shared counters. */
final class HubStatsDialog {

    private final HubService hub;

    HubStatsDialog(HubService hub) {
        this.hub = hub;
    }

    void open(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        StatsService stats = hub.stats();
        UUID id = player.getUniqueId();
        int kills = stats == null ? 0 : stats.get(id, StatsService.KILLS);
        int deaths = stats == null ? 0 : stats.get(id, StatsService.DEATHS);
        int voidDeaths = stats == null ? 0 : stats.get(id, StatsService.VOID_DEATHS);
        int rickrolls = stats == null ? 0 : stats.get(id, StatsService.RICKROLLS);

        Component killsAndDeaths = HubDialogs.join(List.of(
                Component.text("Kills ", NamedTextColor.GRAY)
                        .append(Component.text(kills, NamedTextColor.WHITE)),
                Component.text("Deaths ", NamedTextColor.GRAY)
                        .append(Component.text(deaths, NamedTextColor.WHITE))));
        Component voidAndRickrolls = HubDialogs.join(List.of(
                Component.text("Void deaths ", NamedTextColor.GRAY)
                        .append(Component.text(voidDeaths, NamedTextColor.WHITE)),
                Component.text("Rickrolls ", NamedTextColor.GRAY)
                        .append(Component.text(rickrolls, NamedTextColor.WHITE))));

        List<DialogBody> body = List.of(
                HubDialogs.item(HubDialogs.named(Material.IRON_SWORD, "Stats"),
                        Component.text("Your counters", NamedTextColor.GRAY)),
                HubDialogs.plain(killsAndDeaths),
                HubDialogs.plain(voidAndRickrolls));

        Component title = Component.text("Stats", NamedTextColor.GOLD);
        DialogBase base = DialogBase.builder(title)
                .externalTitle(title)
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .body(body)
                .build();
        ActionButton close = HubDialogs.closeButton();

        player.showDialog(Dialog.create(factory -> factory.empty()
                .base(base)
                .type(DialogType.notice(close))));
    }
}
