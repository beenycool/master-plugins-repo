package gg.guab.marriage;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Admin recovery for the Engagement Ring. This is deliberately a separate root
 * command, not {@code /marry} or {@code /mc}: the rings remain the player
 * interface, while an operator can mint one or export the exact SShop entry on
 * a fresh install.
 */
public final class MarriageRingCommand implements CommandExecutor, TabCompleter {

    static final String PERMISSION = "guab.marriage.admin";

    private static final List<String> SUBCOMMANDS = List.of("give", "export");

    private final GuabMarriagePlugin plugin;

    public MarriageRingCommand(GuabMarriagePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission(PERMISSION)) {
            MarriageMessages.error(sender, "You need " + PERMISSION + ". This is above your pay grade.");
            return true;
        }
        if (plugin.items() == null) {
            MarriageMessages.error(sender, "Marriage is disabled in config.yml; no rings were registered.");
            return true;
        }
        if (args.length == 0 || args[0].isBlank()) {
            usage(sender, label);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "give" -> give(sender, label, args);
            case "export" -> export(sender);
            default -> usage(sender, label);
        }
        return true;
    }

    private void give(CommandSender sender, String label, String[] args) {
        if (args.length > 2) {
            usage(sender, label);
            return;
        }
        Player target;
        if (args.length == 2) {
            target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                MarriageMessages.error(sender, "No online player called " + args[1] + ".");
                return;
            }
        } else if (sender instanceof Player player) {
            target = player;
        } else {
            MarriageMessages.error(sender, "From console: /" + label + " give <player>.");
            return;
        }

        if (!plugin.items().give(target, plugin.items().createEngagementRing())) {
            MarriageMessages.error(sender, target.getName()
                    + " has no room in their inventory or ender chest; no ring was given.");
            return;
        }
        if (!sender.equals(target)) {
            MarriageMessages.info(sender, "Gave " + target.getName() + " an Engagement Ring.");
        }
        MarriageMessages.info(target, "An Engagement Ring appeared in your inventory. Someone is keen.");
    }

    private void export(CommandSender sender) {
        try {
            Path path = plugin.exportEngagementRingShopEntry();
            MarriageMessages.info(sender, "Wrote the SShop ring entry to " + path + ".");
        } catch (IOException | RuntimeException exception) {
            plugin.getLogger().warning("Could not write the SShop ring entry: "
                    + exception.getMessage());
            MarriageMessages.error(sender, "Could not write the SShop ring entry: "
                    + exception.getMessage());
        }
    }

    private void usage(CommandSender sender, String label) {
        MarriageMessages.info(sender, "/" + label + " give [player] - mint an Engagement Ring.");
        MarriageMessages.info(sender, "/" + label + " export - write the SShop shop.yml entry.");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission(PERMISSION)) {
            return List.of();
        }
        if (args.length == 1) {
            return matching(SUBCOMMANDS, args[0]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
            List<String> names = new ArrayList<>();
            for (Player player : Bukkit.getOnlinePlayers()) {
                names.add(player.getName());
            }
            return matching(names, args[1]);
        }
        return List.of();
    }

    private static List<String> matching(List<String> options, String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        return options.stream()
                .filter(option -> option.toLowerCase(Locale.ROOT).startsWith(lower))
                .toList();
    }
}
