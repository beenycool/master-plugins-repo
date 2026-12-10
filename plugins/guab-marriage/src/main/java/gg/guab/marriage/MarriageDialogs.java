package gg.guab.marriage;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.body.PlainMessageDialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Every player marriage screen is a native dialog. Buttons call the service
 * directly; none of them runs a command. The only command is the separate admin
 * ring-recovery surface in {@link MarriageRingCommand}.
 */
public final class MarriageDialogs {

    private final GuabMarriagePlugin plugin;
    private final MarriageService service;
    private final MarriageItems items;

    MarriageDialogs(GuabMarriagePlugin plugin, MarriageService service, MarriageItems items) {
        this.plugin = plugin;
        this.service = service;
        this.items = items;
    }

    /** The proposal dialog the target sees when the ring is used on them. */
    public void showProposal(Player target, Player proposer) {
        if (target == null || proposer == null) {
            return;
        }
        List<DialogBody> body = new ArrayList<>();
        body.add(plain(proposer.getName() + " is on one knee. The pub has gone quiet.",
                NamedTextColor.WHITE));
        body.add(DialogBody.item(items.createEngagementRing(),
                plain("The Engagement Ring", NamedTextColor.GOLD), true, true, 16, 16));
        body.add(plain("Accept and the ring is used. You both get a Bound Wedding Ring.",
                NamedTextColor.GRAY));
        addFee(body, config().weddingCostLong(), proposer.getName(),
                proposer.getUniqueId(), proposer.getName());
        body.add(plain("Decline or close and nothing is used.", NamedTextColor.DARK_GRAY));

        ActionButton accept = button(Component.text("Accept", NamedTextColor.GREEN),
                Component.text("Marry " + proposer.getName() + "."), 200,
                (clicker, response) -> {
                    // The click is handled on the next tick; neither party may
                    // still be here by then.
                    if (clicker.isOnline() && proposer.isOnline()) {
                        service.acceptProposal(clicker, proposer.getUniqueId());
                    }
                },
                config().proposalTimeoutSeconds());
        ActionButton decline = button(Component.text("Decline", NamedTextColor.RED),
                Component.text("Say no. The ring stays with them."), 200,
                (clicker, response) -> {
                    if (clicker.isOnline() && proposer.isOnline()) {
                        service.declineProposal(clicker, proposer.getUniqueId());
                    }
                },
                config().proposalTimeoutSeconds());

        show(target, build(Component.text("A proposal", NamedTextColor.LIGHT_PURPLE),
                body, List.of(accept), decline, 1));
    }

    /**
     * The read-only status page opened by the {@code /guab} marriage tile. It
     * never runs a command and never changes the marriage; the ring dialog is
     * still the only place for ping, home and divorce.
     */
    public void openStatus(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        MarriageRecord record = plugin.store().find(player.getUniqueId());
        List<DialogBody> body = new ArrayList<>();
        if (record == null) {
            body.add(plain("You are not married yet.", NamedTextColor.WHITE));
            body.add(DialogBody.item(items.createEngagementRing(),
                    plain("The Engagement Ring", NamedTextColor.GOLD), true, true, 16, 16));
            body.add(plain("Buy an Engagement Ring in /shop, then right-click the player you want to marry.",
                    NamedTextColor.GRAY));
            body.add(plain("They still have to accept the proposal.", NamedTextColor.DARK_GRAY));
        } else {
            UUID partnerId = record.other(player.getUniqueId());
            String partnerName = record.otherName(player.getUniqueId());
            Player partner = partnerId == null ? null : Bukkit.getPlayer(partnerId);
            String home = record.home() == null ? "not set yet"
                    : record.home().world() + " " + String.format(java.util.Locale.ROOT,
                    "%.1f, %.1f, %.1f", record.home().x(), record.home().y(), record.home().z());
            body.add(plain("Partner: " + (partnerName.isBlank() ? "unknown" : partnerName)
                    + (partner == null ? " (offline)" : " (online)"), NamedTextColor.LIGHT_PURPLE));
            body.add(plain("Wedding date: " + MarriageRecord.formatDate(record.since())
                    + " · " + record.daysLabel(System.currentTimeMillis()) + " together",
                    NamedTextColor.WHITE));
            body.add(plain("Shared home: " + home, NamedTextColor.AQUA));
            body.add(plain("Spouse PvP: " + (MarriagePvp.spouseCombatZone(player)
                    ? "allowed here (minigame zone)" : "peaceful"), NamedTextColor.GRAY));
            body.add(plain("Use your Bound Ring for ping/home/divorce.",
                    NamedTextColor.DARK_GRAY));
        }
        show(player, buildNotice(Component.text("Marriage Status", NamedTextColor.GOLD),
                body, close()));
    }

    /** Sneak + right-click air with the bound ring. */
    public void openRingMenu(Player player) {
        // Do not hand a mid-match player the home and divorce buttons.
        if (MarriagePvp.travelBlocked(player)) {
            MarriageMessages.error(player, "The ring refuses while you are in a minigame.");
            return;
        }
        MarriageRecord record = plugin.store().find(player.getUniqueId());
        if (record == null) {
            MarriageMessages.error(player, "You are not married.");
            return;
        }
        String partnerName = record.otherName(player.getUniqueId());
        Player partner = Bukkit.getPlayer(record.other(player.getUniqueId()));
        String home = record.home() == null ? "not set yet"
                : record.home().world() + " " + String.format(java.util.Locale.ROOT,
                "%.1f, %.1f, %.1f", record.home().x(), record.home().y(), record.home().z());

        List<DialogBody> body = List.of(
                plain("Partner: " + (partnerName.isBlank() ? "unknown" : partnerName)
                        + (partner == null ? " (offline)" : " (online)"), NamedTextColor.LIGHT_PURPLE),
                plain("Married since " + MarriageRecord.formatDate(record.since())
                        + " — " + record.daysLabel(System.currentTimeMillis()), NamedTextColor.WHITE),
                plain("Couple home: " + home, NamedTextColor.AQUA));

        List<ActionButton> actions = new ArrayList<>();
        actions.add(button(Component.text("Ping Partner", NamedTextColor.LIGHT_PURPLE),
                Component.text("Pink waypoint on their locator bar for ten seconds."), 200,
                (clicker, response) -> service.pingPartner(clicker)));
        actions.add(button(Component.text("Couple Home", NamedTextColor.GREEN),
                Component.text("Set or travel to your shared home."), 200,
                (clicker, response) -> openCoupleHome(clicker)));
        actions.add(button(Component.text("Divorce", NamedTextColor.DARK_RED),
                Component.text("Two-step confirmation. This ends the marriage."), 200,
                (clicker, response) -> openDivorceConfirm(clicker)));

        show(player, build(Component.text("Bound Wedding Ring", NamedTextColor.GOLD),
                body, actions, close(), 2));
    }

    private void openCoupleHome(Player player) {
        MarriageRecord record = plugin.store().find(player.getUniqueId());
        if (record == null) {
            MarriageMessages.error(player, "You are not married.");
            return;
        }
        String home = record.home() == null ? "No home set yet."
                : record.home().world() + " " + String.format(java.util.Locale.ROOT,
                "%.1f, %.1f, %.1f", record.home().x(), record.home().y(), record.home().z());

        List<DialogBody> body = List.of(
                plain("Couple home: " + home, NamedTextColor.AQUA),
                plain("Set Here saves where you are standing.", NamedTextColor.GRAY));

        List<ActionButton> actions = List.of(
                button(Component.text("Set Here", NamedTextColor.GREEN),
                        Component.text("Save this spot as the couple home."), 200,
                        (clicker, response) -> service.setCoupleHome(clicker)),
                button(Component.text("Teleport Home", NamedTextColor.AQUA),
                        Component.text("Travel to the saved couple home."), 200,
                        (clicker, response) -> service.teleportHome(clicker)),
                button(Component.text("Back", NamedTextColor.YELLOW),
                        Component.text("Return to the ring menu."), 160,
                        (clicker, response) -> openRingMenu(clicker)));

        show(player, build(Component.text("Couple Home", NamedTextColor.GREEN),
                body, actions, close(), 2));
    }

    private void openDivorceConfirm(Player player) {
        MarriageRecord record = plugin.store().find(player.getUniqueId());
        if (record == null) {
            MarriageMessages.error(player, "You are not married.");
            return;
        }
        String partnerName = record.otherName(player.getUniqueId());
        List<DialogBody> body = new ArrayList<>();
        body.add(plain("Divorce " + partnerName + "? This cannot be undone.",
                NamedTextColor.DARK_RED));
        body.add(plain("Both rings are destroyed. An offline partner's ring goes on their next login.",
                NamedTextColor.GRAY));
        addFee(body, config().divorceCostLong(), "you",
                player.getUniqueId(), "You");

        List<ActionButton> actions = List.of(
                button(Component.text("Confirm Divorce", NamedTextColor.DARK_RED),
                        Component.text("End the marriage now."), 220,
                        (clicker, response) -> {
                            if (clicker.isOnline()) {
                                service.divorceNow(clicker);
                            }
                        }),
                button(Component.text("Keep the Ring", NamedTextColor.GREEN),
                        Component.text("Go back without changing anything."), 220,
                        (clicker, response) -> {
                            if (clicker.isOnline()) {
                                openRingMenu(clicker);
                            }
                        }));

        show(player, build(Component.text("Confirm Divorce", NamedTextColor.DARK_RED),
                body, actions, close(), 2));
    }

    // ------------------------------------------------------------------ dialog

    private Dialog build(Component title, List<DialogBody> body, List<ActionButton> actions,
                         ActionButton exit, int columns) {
        DialogBase base = base(title, body);
        return Dialog.create(factory -> factory.empty()
                .base(base)
                .type(DialogType.multiAction(actions, exit, columns)));
    }

    /** A read-only page with one close button, matching the core hub dialogs. */
    private Dialog buildNotice(Component title, List<DialogBody> body, ActionButton button) {
        DialogBase base = base(title, body);
        return Dialog.create(factory -> factory.empty()
                .base(base)
                .type(DialogType.notice(button)));
    }

    private DialogBase base(Component title, List<DialogBody> body) {
        return DialogBase.builder(title)
                .externalTitle(title)
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .body(body)
                .build();
    }

    private ActionButton button(Component label, Component tooltip, int width,
                                BiConsumer<Player, DialogResponseView> action) {
        return button(label, tooltip, width, action, 600);
    }

    private ActionButton button(Component label, Component tooltip, int width,
                                BiConsumer<Player, DialogResponseView> action, int lifetimeSeconds) {
        var builder = ActionButton.builder(label).width(width);
        if (tooltip != null) {
            builder.tooltip(tooltip);
        }
        return builder.action(DialogAction.customClick(
                        (DialogResponseView response, Audience audience) -> {
                            if (audience instanceof Player player) {
                                plugin.getServer().getScheduler().runTask(plugin,
                                        () -> action.accept(player, response));
                            }
                        },
                        ClickCallback.Options.builder()
                                .uses(1)
                                .lifetime(Duration.ofSeconds(Math.max(1, lifetimeSeconds)))
                                .build()))
                .build();
    }

    private ActionButton close() {
        return button(Component.text("Close", NamedTextColor.GRAY), null, 120,
                (clicker, response) -> clicker.closeDialog());
    }

    private void show(Player player, Dialog dialog) {
        if (player != null && player.isOnline()) {
            player.showDialog(dialog);
        }
    }

    private MarriageConfig config() {
        return plugin.config();
    }

    /**
     * Appends the fee and, when the payer cannot afford it, an explicit
     * shortfall so the dialog never hides the price or the blocker.
     */
    private void addFee(List<DialogBody> body, long cost, String payerName,
                        UUID payerId, String subject) {
        String fee = MarriageEconomy.feeLine(cost, payerName);
        if (!fee.isBlank()) {
            body.add(plain(fee, NamedTextColor.GOLD));
        }
        String shortfall = MarriageEconomy.affordabilityLine(
                service.points(), payerId, cost, subject);
        if (!shortfall.isBlank()) {
            body.add(plain(shortfall, NamedTextColor.RED));
        }
    }

    private static PlainMessageDialogBody plain(String text, NamedTextColor colour) {
        return DialogBody.plainMessage(Component.text(text, colour), 300);
    }
}
