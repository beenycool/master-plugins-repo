package gg.guab.core;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The native {@code /guab} hub: a player-head header, one status line and one
 * prefixed live-state strip, with up to eight tiles in a two-column dialog. Tiles
 * are rendered only when visible; if more than eight are visible the first eight
 * are shown and {@link HubService} logs a single warning. The tile buttons carry
 * their own icons, labels and tooltips, so the dialog does not repeat them as
 * body rows.
 */
public final class GuabHubDialog {

    private final HubService hub;

    GuabHubDialog(HubService hub) {
        this.hub = hub;
    }

    public void open(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        List<HubTile> visible = hub.visible(player);
        List<HubTile> tiles = pageTiles(visible);
        if (tiles.size() < visible.size()) {
            hub.warnTileOverflow(visible.size());
        }

        List<DialogBody> body = new ArrayList<>();
        body.add(head(player));
        body.add(DialogBody.plainMessage(statusLine(player), 300));
        List<Component> liveStates = HubStatus.liveStates(tiles, player);
        if (!liveStates.isEmpty()) {
            body.add(DialogBody.plainMessage(HubDialogs.join(liveStates), 300));
        }

        List<ActionButton> actions = new ArrayList<>();
        for (HubTile tile : tiles) {
            actions.add(tileButton(player, tile));
        }
        ActionButton close = HubDialogs.closeButton();

        Component title = Component.text("Guab", NamedTextColor.GOLD);
        DialogBase base = DialogBase.builder(title)
                .externalTitle(title)
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .body(body)
                .build();

        player.showDialog(Dialog.create(factory -> factory.empty()
                .base(base)
                .type(DialogType.multiAction(actions, close, 2))));
    }

    private DialogBody head(Player player) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        ItemMeta meta = head.getItemMeta();
        if (meta instanceof SkullMeta skull) {
            skull.setOwningPlayer(player);
            skull.displayName(Component.text(player.getName(), NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false));
            head.setItemMeta(skull);
        }
        return DialogBody.item(head)
                .description(DialogBody.plainMessage(
                        Component.text("Welcome back", NamedTextColor.GRAY), 120))
                .showDecorations(false)
                .showTooltip(false)
                .width(24)
                .height(24)
                .build();
    }

    private Component statusLine(Player player) {
        PointsService points = hub.points();
        long balance = points == null ? 0L : points.get(player.getUniqueId());
        String area = HubStatus.area(hub.plugin(), hub.activity(), player);
        int online = Bukkit.getOnlinePlayers().size();
        return HubDialogs.join(List.of(
                Component.text("Points ", NamedTextColor.GRAY)
                        .append(Component.text(number(balance), NamedTextColor.GOLD)),
                Component.text("Area ", NamedTextColor.GRAY)
                        .append(Component.text(area, NamedTextColor.AQUA)),
                Component.text("Online ", NamedTextColor.GRAY)
                        .append(Component.text(Integer.toString(online), NamedTextColor.WHITE))));
    }

    /** The dialog fits one screen; extra visible tiles are logged and dropped. */
    static List<HubTile> pageTiles(List<HubTile> tiles) {
        if (tiles == null || tiles.isEmpty()) {
            return List.of();
        }
        if (tiles.size() <= HubService.MAX_TILES) {
            return List.copyOf(tiles);
        }
        return List.copyOf(tiles.subList(0, HubService.MAX_TILES));
    }

    private ActionButton tileButton(Player player, HubTile tile) {
        Component label = HubStatus.label(tile, player);
        Component tooltip = tileTooltip(player, tile);
        var builder = ActionButton.builder(label).width(150);
        if (!tooltip.equals(Component.empty())) {
            builder.tooltip(tooltip);
        }
        DialogAction action;
        if (tile.action() instanceof HubAction.CustomClick custom) {
            action = DialogAction.customClick(custom.key(), custom.payload());
        } else {
            action = DialogAction.customClick(HubService.HUB_KEY,
                    HubPayload.encode(tile.id(), "open"));
        }
        return builder.action(action).build();
    }

    private Component tileTooltip(Player player, HubTile tile) {
        try {
            Component tooltip = tile.tooltip(player);
            return tooltip == null ? Component.empty() : tooltip;
        } catch (RuntimeException exception) {
            return Component.empty();
        }
    }

    private static String number(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }
}
