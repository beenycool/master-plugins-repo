package gg.guab.core;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * The core Spleens tile: a deliberate command bridge to the third-party Spleens
 * plugins (SShop, SpleensUtils and SPlinko).
 *
 * <p>None of those plugins exposes a Bukkit service or API, so the only stable
 * integration is asking the server to run their commands for the player. If a
 * plugin is missing, {@link Player#performCommand(String)} returns {@code false}
 * (and the player gets the server's unknown-command reply); the tile stays
 * usable and the rest of the hub is unaffected.</p>
 */
final class SpleensHub {

    static final String TILE_ID = "spleens";
    static final String PLINKO_PERMISSION = "splinko.admin";
    static final String PLINKO_HINT = "Plinko boards are in the casino.";

    private final GuabCorePlugin plugin;
    private final HubService hub;

    SpleensHub(GuabCorePlugin plugin, HubService hub) {
        this.plugin = plugin;
        this.hub = hub;
    }

    /** Registers the tile; safe when the hub is unavailable. */
    void register() {
        if (hub == null || plugin == null) {
            return;
        }
        try {
            hub.register(plugin, tile());
        } catch (RuntimeException exception) {
            plugin.getLogger().warning("Could not register the /guab spleens tile: "
                    + exception.getMessage());
        }
    }

    /** Removes the core-owned tiles; the hub drops them by owner. */
    void unregister() {
        if (hub == null || plugin == null) {
            return;
        }
        hub.unregister(plugin);
    }

    HubTile tile() {
        return HubTile.builder(TILE_ID)
                .order(55)
                .icon(player -> HubDialogs.named(Material.EMERALD, "Spleens"))
                .label(Component.text("Spleens", NamedTextColor.GREEN))
                .tooltip(Component.text("Shop, roulette, parkour and Plinko.",
                        NamedTextColor.GRAY))
                .visible(player -> true)
                .status(player -> Component.text("Shop / Roulette / Parkour",
                        NamedTextColor.GREEN))
                .core(this::openDialog)
                .build();
    }

    void openDialog(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        boolean admin = isAdmin(player);

        List<DialogBody> body = new ArrayList<>();
        body.add(HubDialogs.item(HubDialogs.named(Material.EMERALD, "Spleens"),
                Component.text("Third-party Spleens plugins", NamedTextColor.GRAY)));
        body.add(HubDialogs.plain(Component.text(
                "Shop, roulette, parkour and Plinko are third-party Spleens plugins,"
                        + " not Guab features.",
                NamedTextColor.GRAY)));
        body.add(HubDialogs.plain(Component.text(
                "Plinko, baccarat and roulette boards are physical in the casino.",
                NamedTextColor.GRAY)));
        if (showPlinkoHint(admin)) {
            body.add(HubDialogs.plain(Component.text(PLINKO_HINT, NamedTextColor.DARK_GRAY)));
        }

        List<ActionButton> actions = new ArrayList<>();
        for (Bridge bridge : commands(admin)) {
            Component label = Component.text(bridge.label(),
                    bridge.adminOnly() ? NamedTextColor.AQUA : NamedTextColor.GREEN);
            actions.add(ActionButton.builder(label)
                    .width(150)
                    .tooltip(Component.text("/" + bridge.command(), NamedTextColor.DARK_GRAY))
                    .action(DialogAction.customClick((response, audience) -> {
                        audience.closeDialog();
                        if (audience instanceof Player clicker) {
                            run(clicker, bridge);
                        }
                    }, HubDialogs.options()))
                    .build());
        }
        ActionButton close = HubDialogs.closeButton();

        Component title = Component.text("Spleens", NamedTextColor.GOLD);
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

    static boolean isAdmin(Player player) {
        return player != null && player.hasPermission(PLINKO_PERMISSION);
    }

    /** The bridged commands, with Plinko help unlocked for SPlinko admins. */
    static List<Bridge> commands(boolean admin) {
        List<Bridge> commands = new ArrayList<>(List.of(
                new Bridge("Shop", "shop", false),
                new Bridge("Roulette", "sroulette open", false),
                new Bridge("Parkour", "sparkour list", false)));
        if (admin) {
            commands.add(new Bridge("Plinko help", "splinko help", true));
        }
        return List.copyOf(commands);
    }

    /** Non-admins get a pointer to the physical boards instead of the help button. */
    static boolean showPlinkoHint(boolean admin) {
        return !admin;
    }

    private void run(Player player, Bridge bridge) {
        if (player == null || !player.isOnline()) {
            return;
        }
        Runnable command = () -> execute(player, bridge);
        if (plugin == null || Bukkit.isPrimaryThread()) {
            command.run();
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin, command);
    }

    private void execute(Player player, Bridge bridge) {
        if (!player.isOnline()) {
            return;
        }
        try {
            if (!player.performCommand(bridge.command())) {
                player.sendMessage(GuabMessages.info("Spleens",
                        "That command is not available right now."));
            }
        } catch (RuntimeException exception) {
            if (plugin != null) {
                plugin.getLogger().warning("Bridged command '" + bridge.command()
                        + "' failed: " + exception.getMessage());
            }
            player.sendMessage(GuabMessages.error("Spleens",
                    "That command is not available right now."));
        }
    }

    /** One third-party command surfaced as a dialog button. */
    record Bridge(String label, String command, boolean adminOnly) {
    }
}
