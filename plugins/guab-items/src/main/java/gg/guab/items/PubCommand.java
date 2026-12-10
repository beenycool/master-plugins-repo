package gg.guab.items;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class PubCommand implements CommandExecutor, TabCompleter {

    private static final String QUIZ_ADMIN = "guab.pub.quiz.admin";
    private static final String PUB_ADMIN = "guab.pub.admin";

    private final GuabItemsPlugin plugin;

    public PubCommand(GuabItemsPlugin plugin) {
        this.plugin = plugin;
        // /pub is optional in plugin.yml; bind it here so the happy-hour toggle
        // works as soon as the command is declared, without another wiring edit.
        PluginCommand pubCommand = plugin.getCommand("pub");
        if (pubCommand != null) {
            pubCommand.setExecutor(this);
            pubCommand.setTabCompleter(this);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (command.getName().toLowerCase(Locale.ROOT)) {
            case "pints" -> pints(sender, args);
            case "quiz" -> quiz(sender, args);
            case "beer" -> beer(sender, args);
            case "pub" -> pub(sender, args);
            default -> {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------
    // /pints
    // ------------------------------------------------------------------

    private void pints(CommandSender sender, String[] args) {
        PubManager pub = plugin.pub();
        if (sender instanceof Player player) {
            double units = pub.drunkUnits(player.getUniqueId());
            info(sender, "You have drunk " + PubText.pints(pub.pints(player.getUniqueId())) + " ("
                    + String.format(Locale.ROOT, "%.1f", units) + " units right now, "
                    + pub.tierLabel(units) + ").");
            topButtons(player);
        }
        String metric = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "top";
        List<Map.Entry<String, Integer>> top = metric.equals("units")
                ? pub.topUnits(10) : pub.top(10);
        if (top.isEmpty()) {
            info(sender, "Nobody has drunk a pint yet. The bar is right there.");
            return;
        }
        info(sender, metric.equals("units") ? "Units drunk:" : "Pints drunk:");
        for (int i = 0; i < top.size(); i++) {
            sender.sendMessage(Component.text("  " + (i + 1) + ". ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(top.get(i).getKey(), NamedTextColor.WHITE))
                    .append(Component.text(" — ", NamedTextColor.DARK_GRAY))
                    .append(Component.text(top.get(i).getValue(), NamedTextColor.GOLD)));
        }
    }

    private void topButtons(Player player) {
        player.sendMessage(Component.text("[Top pints]", NamedTextColor.AQUA)
                .clickEvent(ClickEvent.runCommand("/pints top"))
                .hoverEvent(HoverEvent.showText(Component.text("Show the pint leaderboard.")))
                .append(Component.text("   "))
                .append(Component.text("[Top units]", NamedTextColor.AQUA)
                        .clickEvent(ClickEvent.runCommand("/pints units"))
                        .hoverEvent(HoverEvent.showText(Component.text("Sort by lifetime units.")))));
    }

    // ------------------------------------------------------------------
    // /beer
    // ------------------------------------------------------------------

    private void beer(CommandSender sender, String[] args) {
        if (args.length == 0) {
            list(sender);
            return;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "list" -> list(sender);
            case "stats", "record" -> {
                if (!(sender instanceof Player player)) {
                    error(sender, "Only players have a drinking record.");
                    return;
                }
                stats(sender, player);
            }
            default -> error(sender, "Use /beer [list|stats]. Beer is sold in the shop (/shop).");
        }
    }

    private void stats(CommandSender sender, Player player) {
        PubManager pub = plugin.pub();
        double units = pub.drunkUnits(player.getUniqueId());
        int rank = pub.rank(player.getUniqueId());
        String rankText = rank == 0 ? "unranked" : "rank " + rank + " of " + pub.pintsCount();
        info(sender, "Lifetime pints: " + pub.pints(player.getUniqueId())
                + "   ·   " + rankText);
        info(sender, "Right now: " + String.format(Locale.ROOT, "%.1f", units)
                + " units   ·   " + pub.tierLabel(units));
        info(sender, "The drunk meter burns off over time. Beer is sold at /shop.");
    }

    private void list(CommandSender sender) {
        info(sender, "The Wetherspoons beer list (pints are sold at /shop):");
        if (plugin.pub().happyHourActive()) {
            info(sender, "Happy hour: double units and double quiz prizes right now.");
        }
        for (BeerBrand brand : plugin.beer().allBrands()) {
            BeerStyle style = brand.style();
            Component line = Component.text("  " + brand.displayName(), style.colour())
                    .append(Component.text("  ·  " + style.displayName() + "  ·  "
                                    + String.format(Locale.ROOT, "%.1f", brand.abv()) + "%  ·  "
                                    + brand.unitsLabel() + " units",
                            NamedTextColor.GRAY))
                    .append(style.lethal()
                            ? Component.text("  ·  Lethal", NamedTextColor.RED)
                            : Component.empty());
            sender.sendMessage(line);
        }
    }

    // ------------------------------------------------------------------
    // /quiz
    // ------------------------------------------------------------------

    private void quiz(CommandSender sender, String[] args) {
        String sub = args.length == 0 ? "start" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "start" -> {
                if (!sender.hasPermission("guab.pub.quiz.start")) {
                    error(sender, "You need guab.pub.quiz.start to start the quiz.");
                    return;
                }
                plugin.quiz().begin(sender);
            }
            case "stop" -> {
                if (!requireQuizAdmin(sender)) {
                    return;
                }
                plugin.quiz().stopBy(sender, senderName(sender));
            }
            case "skip" -> {
                if (!requireQuizAdmin(sender)) {
                    return;
                }
                plugin.quiz().skip(sender);
            }
            case "status" -> {
                if (!requireQuizAdmin(sender)) {
                    return;
                }
                plugin.quiz().status(sender);
            }
            default -> error(sender, "Use /quiz [start|stop|skip|status].");
        }
    }

    private boolean requireQuizAdmin(CommandSender sender) {
        if (!sender.hasPermission(QUIZ_ADMIN)) {
            error(sender, "You need " + QUIZ_ADMIN + " to manage the quiz.");
            return false;
        }
        return true;
    }

    private String senderName(CommandSender sender) {
        return sender instanceof Player player ? player.getName() : "Console";
    }

    // ------------------------------------------------------------------
    // /pub
    // ------------------------------------------------------------------

    private void pub(CommandSender sender, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (!sub.equals("happyhour")) {
            info(sender, "Use /pub happyhour <minutes|off>.");
            return;
        }
        if (!sender.hasPermission(QUIZ_ADMIN) && !sender.hasPermission(PUB_ADMIN)) {
            error(sender, "You need " + QUIZ_ADMIN + " or " + PUB_ADMIN
                    + " to run happy hour.");
            return;
        }
        PubManager pub = plugin.pub();
        if (args.length < 2) {
            if (pub.happyHourActive()) {
                long remaining = seconds(pub.happyHourRemainingMillis());
                info(sender, "Happy hour is on: " + (remaining / 60) + "m "
                        + (remaining % 60) + "s left. Double units and "
                        + "double quiz prizes.");
            } else {
                info(sender, "Happy hour is off. Start it with /pub happyhour <minutes>.");
            }
            return;
        }
        String value = args[1].toLowerCase(Locale.ROOT);
        if (value.equals("off") || value.equals("stop") || value.equals("end")) {
            boolean wasActive = pub.happyHourActive();
            pub.setHappyHour(0);
            if (wasActive) {
                Bukkit.broadcast(prefix().append(Component.text(
                        "Happy hour is over. Normal units and quiz prizes return.",
                        NamedTextColor.GRAY)));
            } else {
                info(sender, "Happy hour is already off.");
            }
            return;
        }
        int minutes;
        try {
            minutes = Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            error(sender, "Minutes must be a number from 1 to 1440, or off.");
            return;
        }
        if (minutes < 1 || minutes > 24 * 60) {
            error(sender, "Minutes must be a number from 1 to 1440, or off.");
            return;
        }
        pub.setHappyHour(minutes);
        Bukkit.broadcast(prefix().append(Component.text(
                "Happy hour! Double units and double quiz prizes for the next "
                        + minutes + " minute" + (minutes == 1 ? "" : "s") + ".",
                NamedTextColor.GOLD)));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private Component prefix() {
        return Component.text("[Spoons] ", NamedTextColor.GOLD);
    }

    private void info(CommandSender sender, String message) {
        sender.sendMessage(Component.text("[Spoons] ", NamedTextColor.GOLD)
                .append(Component.text(message, NamedTextColor.GRAY)));
    }

    private void error(CommandSender sender, String message) {
        sender.sendMessage(Component.text("[Spoons] ", NamedTextColor.RED)
                .append(Component.text(message, NamedTextColor.GRAY)));
    }

    private static long seconds(long millis) {
        return Math.max(1L, (millis + 999L) / 1000L);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        if (name.equals("pub")) {
            if (args.length == 1) {
                return matching(List.of("happyhour"), args[0]);
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("happyhour")) {
                return matching(List.of("15", "30", "60", "off"), args[1]);
            }
            return List.of();
        }
        if (name.equals("pints") && args.length == 1) {
            return matching(List.of("top", "units"), args[0]);
        }
        if (name.equals("quiz") && args.length == 1) {
            return matching(List.of("start", "stop", "skip", "status"), args[0]);
        }
        if (name.equals("beer") && args.length == 1) {
            return matching(List.of("list", "stats"), args[0]);
        }
        return List.of();
    }

    private List<String> matching(List<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return options.stream()
                .filter(option -> option.toLowerCase(Locale.ROOT).startsWith(lower))
                .toList();
    }
}
