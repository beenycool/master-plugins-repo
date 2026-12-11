package gg.guab.minigames;

import gg.guab.core.CooldownMap;
import gg.guab.core.GuabMessages;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import gg.guab.core.HudChannel;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.UUID;

/** Gives the Creeper Pit PvP kit, with a short cooldown. */
public final class KitCommand implements CommandExecutor {

    private final GuabMinigamesPlugin plugin;
    private final BattlePit pit;
    private final CooldownMap<UUID> cooldowns = new CooldownMap<>();

    public KitCommand(GuabMinigamesPlugin plugin, BattlePit pit) {
        this.plugin = plugin;
        this.pit = pit;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            error(sender, "Only players can take a kit.");
            return true;
        }
        take(player);
        return true;
    }

    /** Shared by `/kit` and `/pit kit`; returns false when the kit was refused. */
    public boolean take(Player player) {
        if (!plugin.getConfig().getBoolean("kit.enabled", true)) {
            player.sendMessage(GuabMessages.error("Kit", "The creeper kit is disabled."));
            return false;
        }
        if (!player.hasPermission("guab.kit.use")) {
            player.sendMessage(GuabMessages.error("Kit", "You are not allowed to take a kit."));
            return false;
        }
        if (player.isDead() || player.getHealth() <= 0.0) {
            player.sendMessage(GuabMessages.error("Kit", "You cannot take a kit while dead."));
            return false;
        }
        boolean clearInventory = plugin.getConfig().getBoolean("kit.clear-inventory", true);
        boolean requirePit = requiresBattlePit(
                plugin.getConfig().getBoolean("kit.require-battlepit", true), clearInventory);
        if (requirePit && !pit.inPit(player)) {
            player.sendMessage(GuabMessages.error("Kit", clearInventory
                    ? "The kit would clear your inventory, so join the battle pit first: /battlepit join"
                    : "Join the battle pit first: /battlepit join"));
            return false;
        }

        long cooldown = Math.max(0, plugin.getConfig().getLong("kit.cooldown-seconds", 30)) * 1000L;
        cooldowns.removeExpired();
        long remaining = cooldowns.remainingMillis(player.getUniqueId());
        if (remaining > 0) {
            String seconds = GuabMessages.seconds(remaining);
            plugin.actionBar(player, Component.text("Kit ready in " + seconds + "s",
                    NamedTextColor.RED), HudChannel.PRIORITY_HINT, 40);
            player.sendMessage(GuabMessages.error("Kit", "Kit ready in " + seconds + "s."));
            return false;
        }
        cooldowns.start(player.getUniqueId(), cooldown);

        if (clearInventory) {
            CreeperKit.resetAndGive(plugin, player);
        } else {
            CreeperKit.applyEffects(player);
            CreeperKit.give(plugin, player);
        }
        plugin.actionBar(player, Component.text("Kit equipped", NamedTextColor.GREEN),
                HudChannel.PRIORITY_HINT, 40);
        player.sendMessage(Component.text("[Kit] ", NamedTextColor.GOLD)
                .append(Component.text("Creeper Pit PvP kit equipped.", NamedTextColor.WHITE)));
        return true;
    }

    /**
     * The `/kit` cooldown is deliberately not reset by joining, leaving or
     * quitting: a join/leave/reconnect cycle must not hand out a fresh kit. The
     * stale entries are pruned on the next {@code take}, so the map stays small.
     */
    static boolean requiresBattlePit(boolean configured, boolean clearInventory) {
        return configured || clearInventory;
    }

    private void error(CommandSender sender, String message) {
        sender.sendMessage(GuabMessages.error("Kit", message));
    }
}
