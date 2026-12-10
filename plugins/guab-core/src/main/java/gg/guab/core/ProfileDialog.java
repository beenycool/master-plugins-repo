package gg.guab.core;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The single Profile page: points, combat counters and every feature section
 * registered through {@link ProfileService}. Read-only; ring actions stay on
 * the items and commands stay on their existing surfaces.
 */
final class ProfileDialog {

    private final GuabCorePlugin plugin;
    private final HubService hub;
    private final ProfileService profiles;
    private final java.util.function.Consumer<Player> back;

    ProfileDialog(GuabCorePlugin plugin, HubService hub, ProfileService profiles,
                  java.util.function.Consumer<Player> back) {
        this.plugin = plugin;
        this.hub = hub;
        this.profiles = profiles;
        this.back = back;
    }

    void open(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        PointsService points = hub.points();
        StatsService stats = hub.stats();
        UUID id = player.getUniqueId();
        long balance = points == null ? 0L : points.get(id);
        int rank = points == null ? 0 : points.rank(id);
        int kills = stats == null ? 0 : stats.get(id, StatsService.KILLS);
        int deaths = stats == null ? 0 : stats.get(id, StatsService.DEATHS);
        int voidDeaths = stats == null ? 0 : stats.get(id, StatsService.VOID_DEATHS);
        int rickrolls = stats == null ? 0 : stats.get(id, StatsService.RICKROLLS);

        List<DialogBody> body = new ArrayList<>();
        body.add(GuabDialogs.item(head(player),
                Component.text("Your Guab record", NamedTextColor.GRAY)));

        Component pointsLine = Component.text("Balance ", NamedTextColor.GRAY)
                .append(Component.text(number(balance) + " points", NamedTextColor.GOLD));
        if (rank > 0) {
            pointsLine = pointsLine.append(Component.text("  ·  rank #" + rank,
                    NamedTextColor.GRAY));
        }
        body.add(GuabDialogs.plain(pointsLine));

        Component top = topLine(points == null ? List.of() : points.top(3));
        if (top != null) {
            body.add(GuabDialogs.plain(top));
        }

        body.add(GuabDialogs.plain(GuabDialogs.join(List.of(
                Component.text("Kills ", NamedTextColor.GRAY)
                        .append(Component.text(number(kills), NamedTextColor.WHITE)),
                Component.text("Deaths ", NamedTextColor.GRAY)
                        .append(Component.text(number(deaths), NamedTextColor.WHITE)),
                Component.text("Void ", NamedTextColor.GRAY)
                        .append(Component.text(number(voidDeaths), NamedTextColor.WHITE)),
                Component.text("Rickrolls ", NamedTextColor.GRAY)
                        .append(Component.text(number(rickrolls), NamedTextColor.WHITE))))));

        for (ProfileService.Section section : profiles.sections(player)) {
            body.add(GuabDialogs.plain(GuabDialogs.heading(section.title())));
            for (Component line : section.lines()) {
                body.add(GuabDialogs.plain(line));
            }
        }

        Component title = Component.text("Profile", NamedTextColor.GOLD);
        Dialog dialog = GuabDialogs.build(title, body, List.of(
                GuabDialogs.backButton(plugin, Component.text("Back", NamedTextColor.YELLOW),
                        back)), GuabDialogs.closeButton(), 2);
        player.showDialog(dialog);
    }

    private ItemStack head(Player player) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        if (head.getItemMeta() instanceof SkullMeta skull) {
            skull.setOwningPlayer(player);
            skull.displayName(Component.text(player.getName(), NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false));
            head.setItemMeta(skull);
        }
        return head;
    }

    private Component topLine(List<Map.Entry<UUID, Long>> top) {
        if (top == null || top.isEmpty()) {
            return null;
        }
        List<Component> parts = new ArrayList<>();
        int index = 1;
        for (Map.Entry<UUID, Long> entry : top) {
            parts.add(Component.text("#" + index + " ", NamedTextColor.GRAY)
                    .append(Component.text(name(entry.getKey()), NamedTextColor.WHITE))
                    .append(Component.text(" " + number(entry.getValue()),
                            NamedTextColor.GOLD)));
            index++;
        }
        return GuabDialogs.join(parts);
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
