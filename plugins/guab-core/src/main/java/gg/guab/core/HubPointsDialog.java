package gg.guab.core;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** The core Points tile: balance, top three and a one-line command hint. */
final class HubPointsDialog {

    private final HubService hub;

    HubPointsDialog(HubService hub) {
        this.hub = hub;
    }

    void open(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        PointsService points = hub.points();
        long balance = points == null ? 0L : points.get(player.getUniqueId());
        int rank = points == null ? 0 : points.rank(player.getUniqueId());
        List<Map.Entry<UUID, Long>> top = points == null
                ? List.of() : points.top(3);

        Component balanceLine = Component.text("Balance ", NamedTextColor.GRAY)
                .append(Component.text(number(balance) + " points", NamedTextColor.GOLD));
        if (rank > 0) {
            balanceLine = balanceLine.append(Component.text("  ·  rank #" + rank,
                    NamedTextColor.GRAY));
        }

        List<DialogBody> body = List.of(
                HubDialogs.item(HubDialogs.named(Material.GOLD_INGOT, "Points"),
                        Component.text("Your balance", NamedTextColor.GRAY)),
                HubDialogs.plain(balanceLine),
                HubDialogs.plain(topLine(top)),
                HubDialogs.plain(Component.text(
                        "Send points with /points pay <player> <amount>.",
                        NamedTextColor.DARK_GRAY)));

        Component title = Component.text("Points", NamedTextColor.GOLD);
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

    private Component topLine(List<Map.Entry<UUID, Long>> top) {
        if (top.isEmpty()) {
            return Component.text("No one has points yet.", NamedTextColor.DARK_GRAY);
        }
        List<Component> parts = new ArrayList<>();
        int rank = 1;
        for (Map.Entry<UUID, Long> entry : top) {
            parts.add(Component.text("#" + rank + " ", NamedTextColor.GRAY)
                    .append(Component.text(name(entry.getKey()), NamedTextColor.WHITE))
                    .append(Component.text(" " + number(entry.getValue()),
                            NamedTextColor.GOLD)));
            rank++;
        }
        return HubDialogs.join(parts);
    }

    private String name(UUID player) {
        Player online = Bukkit.getPlayer(player);
        if (online != null) {
            return online.getName();
        }
        StatsService stats = hub.stats();
        if (stats != null) {
            String name = stats.name(player);
            if (name != null && !name.isBlank() && !"unknown".equalsIgnoreCase(name)) {
                return name;
            }
        }
        return player.toString().substring(0, 8);
    }

    private static String number(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }
}
