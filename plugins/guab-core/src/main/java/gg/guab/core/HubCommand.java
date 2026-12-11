package gg.guab.core;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * {@code /guab}, {@code /menu} and {@code /hub}: open the travel menu or jump straight
 * to one tile. Clicks use the same tile activation path.
 */
public final class HubCommand implements CommandExecutor, TabCompleter {

    private static final String PERMISSION = HubService.PERMISSION;

    private final HubService hub;

    public HubCommand(HubService hub) {
        this.hub = hub;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(GuabMessages.info("Guab",
                    "The Guab menu is for players only."));
            return true;
        }
        if (!player.hasPermission(PERMISSION)) {
            player.sendMessage(GuabMessages.error("Guab",
                    "You need " + PERMISSION + " to open the menu."));
            return true;
        }
        if (args.length == 0) {
            hub.open(player);
            return true;
        }
        String id = args[0].toLowerCase(Locale.ROOT);
        Optional<HubTile> tile = hub.tile(player, id);
        if (tile.isEmpty()) {
            player.sendMessage(GuabMessages.error("Guab",
                    "No menu button called " + id + "."));
            return true;
        }
        if (!hub.activate(player, tile.get())) {
            player.sendMessage(GuabMessages.error("Guab",
                    "That menu button is not available right now."));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias,
                                      String[] args) {
        if (!(sender instanceof Player player) || args.length != 1
                || !player.hasPermission(PERMISSION)) {
            return List.of();
        }
        String prefix = args[0].toLowerCase(Locale.ROOT);
        return hub.visible(player).stream()
                .map(HubTile::id)
                .filter(id -> id.startsWith(prefix))
                .sorted()
                .toList();
    }
}
