package gg.guab.items;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The two-step bar. Page one is four taps plus "same again"; page two lists the
 * branded pints on that tap with a 3D preview of each, and the contracts page
 * keeps the round and rickroll sinks out of the way.
 */
public final class BeerMenuDialog {

    private static final String RICKROLL_INPUT = "rickroll_target";
    private static final int MAX_PREVIEWS = 10;

    private final GuabItemsPlugin plugin;

    public BeerMenuDialog(GuabItemsPlugin plugin) {
        this.plugin = plugin;
    }

    public void open(Player player) {
        if (!menuOpen()) {
            player.sendMessage(Component.text("[Spoons] ", NamedTextColor.GOLD)
                    .append(Component.text("The menu is chalked off tonight.", NamedTextColor.RED)));
            return;
        }

        long balance = plugin.pub().balance(player.getUniqueId());
        double units = plugin.pub().drunkUnits(player.getUniqueId());
        String tier = plugin.pub().tierLabel(units);

        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(Component.text(
                "Four taps. Pick a tap, then pick a pint. No table service, no app.",
                NamedTextColor.GRAY), 300));
        body.add(DialogBody.plainMessage(pill(balance, units, tier), 300));

        List<ActionButton> actions = new ArrayList<>();
        BeerService.LastOrder last = plugin.beerService().lastOrder(player.getUniqueId());
        if (last != null) {
            BeerBrand brand = plugin.beer().findBrand(last.brandId());
            String name = brand == null ? null : brand.displayName();
            actions.add(GuabDialogFactory.button(plugin,
                    Component.text(BarMenu.againLabel(name, last.amount()), NamedTextColor.GREEN),
                    Component.text("One click, same pint, same price."), 220,
                    clicker -> {
                        if (plugin.beerService().purchaseAgain(clicker, null) && menuOpen()) {
                            later(clicker, () -> open(clicker));
                        }
                    }));
        }
        for (BarMenu.Group group : BarMenu.Group.values()) {
            actions.add(GuabDialogFactory.button(plugin,
                    Component.text(group.label(), NamedTextColor.GOLD),
                    Component.text(group.blurb()), 180,
                    clicker -> later(clicker, () -> openGroup(clicker, group))));
        }
        actions.add(GuabDialogFactory.button(plugin,
                Component.text("My drinking record", NamedTextColor.AQUA),
                Component.text("Lifetime pints, units and the house ranking."), 180,
                clicker -> later(clicker, () -> openStats(clicker))));
        actions.add(backToHub());

        player.showDialog(build("The Wetherspoons Bar", body, List.of(), actions,
                Component.text("Close", NamedTextColor.GRAY), 2));
    }

    private void openGroup(Player player, BarMenu.Group group) {
        if (group == BarMenu.Group.ROUNDS) {
            openContracts(player);
            return;
        }
        if (!menuOpen()) {
            return;
        }

        List<BeerBrand> brands = plugin.beer().allBrands().stream()
                .filter(brand -> BarMenu.groupOf(brand.style().id()) == group)
                .toList();

        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(Component.text(group.blurb(), NamedTextColor.GRAY), 300));
        int previews = 0;
        for (BeerBrand brand : brands) {
            if (previews++ >= MAX_PREVIEWS) {
                break;
            }
            body.add(itemPreview(brand));
        }
        if (group == BarMenu.Group.SPECIALS) {
            body.add(itemPreview(plugin.items().createMilk(), "Pint of milk",
                    "Sober up and clear the meter."));
        }

        List<ActionButton> actions = new ArrayList<>();
        for (BeerBrand brand : brands) {
            BeerStyle style = brand.style();
            actions.add(GuabDialogFactory.button(plugin,
                    Component.text("Pour " + brand.displayName() + " · " + style.price() + " pt",
                            style.colour()),
                    Component.text(style.displayName() + ", " + brand.unitsLabel() + " units, "
                            + String.format(Locale.ROOT, "%.1f", brand.abv()) + "% ABV"
                            + (style.lethal() ? " · ☠ Kills you." : "")), 190,
                    clicker -> {
                        if (plugin.beerService().purchase(clicker, brand, 1, style.price(), true)
                                && menuOpen()) {
                            later(clicker, () -> openGroup(clicker, group));
                        }
                    }));
        }
        if (group == BarMenu.Group.SPECIALS && plugin.getConfig().getBoolean("beer.milk.enabled", true)) {
            int milkCost = Math.max(0, plugin.getConfig().getInt("beer.milk.cost", 5));
            actions.add(GuabDialogFactory.button(plugin,
                    Component.text("Milk · " + milkCost + " pt · Sober up", NamedTextColor.WHITE),
                    Component.text("Clears the drunk meter and all nausea/slowness effects."), 190,
                    clicker -> {
                        if (plugin.beerService().buyMilk(clicker, true) && menuOpen()) {
                            later(clicker, () -> openGroup(clicker, group));
                        }
                    }));
        }
        actions.add(backToBar());

        player.showDialog(build(group.label(), body, List.of(), actions,
                Component.text("Close", NamedTextColor.GRAY), 2));
    }

    private void openContracts(Player player) {
        if (!menuOpen()) {
            return;
        }
        int goldenCost = Math.max(0, plugin.getConfig().getInt("pub.golden-round.cost", 500));
        int rickrollCost = Math.max(0, plugin.getConfig().getInt("pub.rickroll.cost", 1500));
        long balance = plugin.pub().balance(player.getUniqueId());

        List<DialogBody> body = List.of(
                DialogBody.plainMessage(Component.text(
                        "Spend it on the room, or on someone else's afternoon.", NamedTextColor.GRAY), 300),
                DialogBody.plainMessage(Component.text(
                        "Balance " + balance + " points", NamedTextColor.GOLD), 300));

        List<ActionButton> actions = new ArrayList<>();
        actions.add(GuabDialogFactory.button(plugin,
                Component.text("Golden round · " + goldenCost + " pt", NamedTextColor.GOLD),
                Component.text("Buys every eligible player online a random house pint, with fireworks."),
                200,
                clicker -> {
                    if (plugin.beerService().buyGoldenRound(clicker, goldenCost)) {
                        later(clicker, () -> openContracts(clicker));
                    }
                }));
        actions.add(ActionButton.builder(Component.text("Rickroll contract · " + rickrollCost + " pt",
                        NamedTextColor.LIGHT_PURPLE))
                .tooltip(Component.text("Pay to rickroll the named online player. Five-minute buyer cooldown."))
                .width(200)
                .action(inputButton((clicker, response) -> {
                    boolean hired = plugin.beerService().hireRickroll(clicker,
                            response.getText(RICKROLL_INPUT), rickrollCost);
                    if (hired && clicker.isOnline() && menuOpen()) {
                        later(clicker, () -> openContracts(clicker));
                    }
                }))
                .build());
        actions.add(backToBar());

        List<DialogInput> inputs = List.of(DialogInput.text(RICKROLL_INPUT,
                        Component.text("Rickroll target (online player name)"))
                .maxLength(16)
                .build());

        player.showDialog(build(BarMenu.Group.ROUNDS.label(), body, inputs, actions,
                Component.text("Close", NamedTextColor.GRAY), 2));
    }

    public void openStats(Player player) {
        int pints = plugin.pub().pints(player.getUniqueId());
        double units = plugin.pub().drunkUnits(player.getUniqueId());
        String tier = plugin.pub().tierLabel(units);
        int rank = plugin.pub().rank(player.getUniqueId());
        String rankText = rank == 0 ? "unranked" : "rank " + rank + " of " + plugin.pub().pintsCount();
        List<DialogBody> body = List.of(
                DialogBody.plainMessage(Component.text(
                        "Lifetime pints: " + pints + "   ·   " + rankText,
                        NamedTextColor.WHITE), 300),
                DialogBody.plainMessage(Component.text(
                        "Right now: " + String.format(Locale.ROOT, "%.1f", units)
                                + " units   ·   " + tier,
                        NamedTextColor.GOLD), 300),
                DialogBody.plainMessage(Component.text(
                        "The drunk meter burns off over time. Darts get harder before they get easier.",
                        NamedTextColor.GRAY), 300));

        List<ActionButton> actions = new ArrayList<>();
        actions.add(backToBar());
        actions.add(backToHub());
        player.showDialog(build("Your Spoons record", body, List.of(), actions,
                Component.text("Close", NamedTextColor.GRAY), 2));
    }

    private ActionButton backToBar() {
        return GuabDialogFactory.button(plugin,
                Component.text("Back to the bar", NamedTextColor.YELLOW),
                Component.text("Return to the four taps."), 160,
                clicker -> later(clicker, () -> open(clicker)));
    }

    private ActionButton backToHub() {
        return GuabDialogFactory.button(plugin,
                Component.text("Back to hub", NamedTextColor.YELLOW),
                Component.text("Return to the main Guab menu."), 160,
                clicker -> later(clicker, () -> {
                    var hub = plugin.hubService();
                    if (hub != null) {
                        hub.open(clicker);
                    }
                }));
    }

    private DialogBody itemPreview(BeerBrand brand) {
        BeerStyle style = brand.style();
        return itemPreview(plugin.items().createBeer(brand, 1), brand.displayName(),
                style.displayName() + " · " + brand.unitsLabel() + " units · "
                        + style.price() + " pt");
    }

    private DialogBody itemPreview(ItemStack stack, String title, String description) {
        return DialogBody.item(stack)
                .description(DialogBody.plainMessage(Component.text(title, NamedTextColor.GOLD)
                        .append(Component.newline())
                        .append(Component.text(description, NamedTextColor.GRAY)), 220))
                .showDecorations(false)
                .width(16)
                .height(16)
                .build();
    }

    private Component pill(long balance, double units, String tier) {
        return Component.text(balance + " points", NamedTextColor.GOLD)
                .append(Component.text("  ·  ", NamedTextColor.DARK_GRAY))
                .append(Component.text(tier + " · "
                        + String.format(Locale.ROOT, "%.1f", units) + "u", NamedTextColor.AQUA));
    }

    private boolean menuOpen() {
        return plugin.getConfig().getBoolean("beer.menu.enabled", true);
    }

    /** Replace the dialog one tick after the click has closed the old one. */
    private void later(Player player, Runnable action) {
        plugin.getServer().getScheduler().runTask(plugin,
                () -> {
                    if (plugin.isEnabled() && player.isOnline()) {
                        action.run();
                    }
                });
    }

    /** Like a purchase button, but reads the dialog response (e.g. a player name). */
    private DialogAction inputButton(
            java.util.function.BiConsumer<Player, DialogResponseView> action) {
        return DialogAction.customClick(
                (DialogResponseView response, Audience audience) -> {
                    if (audience instanceof Player clicker) {
                        plugin.getServer().getScheduler().runTask(plugin,
                                () -> {
                                    if (plugin.isEnabled() && clicker.isOnline()) {
                                        action.accept(clicker, response);
                                    }
                                });
                    }
                },
                options());
    }

    private Dialog build(String title, List<DialogBody> body, List<DialogInput> inputs,
                         List<ActionButton> actions, Component exitLabel, int columns) {
        Component titleComponent = Component.text(title, NamedTextColor.GOLD);
        ActionButton exit = ActionButton.builder(exitLabel)
                .width(140)
                .action(DialogAction.customClick(
                        (DialogResponseView response, Audience audience) -> audience.closeDialog(),
                        options()))
                .build();

        DialogBase base = DialogBase.builder(titleComponent)
                .externalTitle(titleComponent)
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .body(body)
                .inputs(inputs)
                .build();

        return Dialog.create(factory -> factory.empty()
                .base(base)
                .type(DialogType.multiAction(actions, exit, columns)));
    }

    private ClickCallback.Options options() {
        return ClickCallback.Options.builder()
                .uses(1)
                .lifetime(Duration.ofMinutes(10))
                .build();
    }
}
