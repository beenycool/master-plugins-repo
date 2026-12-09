package gg.guab.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * One-line welcome for first-time players. Returning players get no join chat at
 * all, so a relog stays quiet. Registered independently of the HUD so admins can
 * turn the sidebar off and still keep the "where do I go" hint.
 */
final class JoinGuideListener implements Listener {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private static final String DEFAULT_FIRST_JOIN =
            "&6&lWelcome to Guab, &f%player%&6! &7You start with &6%points% &7points.";

    private final GuabCorePlugin plugin;

    JoinGuideListener(GuabCorePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        plugin.getServer().getScheduler().runTask(plugin, () -> send(event.getPlayer()));
    }

    private void send(Player player) {
        if (!player.isOnline()
                || !plugin.getConfig().getBoolean("hud.join-message.enabled", true)) {
            return;
        }
        // Same first-join detection as before, evaluated one tick after the join.
        if (player.hasPlayedBefore()) {
            return;
        }
        String template = firstJoinLine();
        Component message = LEGACY.deserialize(replace(template, player));
        if (template.contains("%points%")) {
            message = GuabGlyphs.withIcon(
                    plugin.getConfig().getBoolean("hud.font-icons", true),
                    player, GuabGlyphs.COIN, NamedTextColor.GOLD, message);
        }
        if (!template.contains("/guab")) {
            message = message.append(Component.text("  "))
                    .append(Component.text("[/guab]", NamedTextColor.GOLD)
                            .clickEvent(ClickEvent.runCommand("/guab"))
                            .hoverEvent(HoverEvent.showText(
                                    Component.text("Open the Guab menu", NamedTextColor.GRAY))));
        }
        player.sendMessage(message);
    }

    /** Prefer the single configured line, then the old multi-line config's first line. */
    private String firstJoinLine() {
        String line = plugin.getConfig().getString("hud.join-message.first-join.line", "");
        if (line != null && !line.isBlank()) {
            return line;
        }
        List<String> lines = plugin.getConfig()
                .getStringList("hud.join-message.first-join.lines");
        for (String candidate : lines) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate;
            }
        }
        return DEFAULT_FIRST_JOIN;
    }

    private String replace(String raw, Player player) {
        UUID id = player.getUniqueId();
        return raw
                .replace("%player%", player.getName())
                .replace("%points%", String.format(Locale.ROOT, "%,d",
                        plugin.points().get(id)))
                .replace("%online%", String.valueOf(Bukkit.getOnlinePlayers().size()));
    }
}
