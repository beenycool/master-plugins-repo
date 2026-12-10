package gg.guab.marriage;

import gg.guab.core.GuabDialogs;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Every player marriage screen is a native dialog. Buttons call the service
 * directly; none of them runs a command.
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
        body.add(GuabDialogs.plain(Component.text(
                proposer.getName() + " is on one knee. The pub has gone quiet.",
                NamedTextColor.WHITE)));
        body.add(GuabDialogs.item(items.createEngagementRing(),
                Component.text("The Engagement Ring", NamedTextColor.GOLD)));
        body.add(GuabDialogs.plain(
                "Accept and the ring is used. You both get a Bound Wedding Ring.",
                NamedTextColor.GRAY));
        addFee(body, config().weddingCostLong(), proposer.getName(),
                proposer.getUniqueId(), proposer.getName());
        body.add(GuabDialogs.plain("Decline or close and nothing is used.",
                NamedTextColor.DARK_GRAY));

        // The proposal expiry task closes this dialog; the service remains the
        // source of truth for whether the offer is still live.
        ActionButton accept = GuabDialogs.button(plugin,
                Component.text("Accept", NamedTextColor.GREEN),
                Component.text("Marry " + proposer.getName() + "."), 200,
                clicker -> {
                    if (proposer.isOnline()) {
                        service.acceptProposal(clicker, proposer.getUniqueId());
                    }
                });
        ActionButton decline = GuabDialogs.button(plugin,
                Component.text("Decline", NamedTextColor.RED),
                Component.text("Say no. The ring stays with them."), 200,
                clicker -> {
                    if (proposer.isOnline()) {
                        service.declineProposal(clicker, proposer.getUniqueId());
                    }
                });

        show(target, GuabDialogs.build(Component.text("A proposal", NamedTextColor.LIGHT_PURPLE),
                body, List.of(accept), decline, 1));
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
        UUID partnerId = record.other(player.getUniqueId());
        Player partner = partnerId == null ? null : Bukkit.getPlayer(partnerId);
        String home = record.home() == null ? "not set yet" : formatHome(record.home());

        List<DialogBody> body = List.of(
                GuabDialogs.plain(Component.text("Partner: ", NamedTextColor.GRAY)
                        .append(Component.text(partnerName.isBlank() ? "unknown" : partnerName,
                                NamedTextColor.LIGHT_PURPLE))
                        .append(Component.text(partner == null ? " (offline)" : " (online)",
                                NamedTextColor.GRAY))),
                GuabDialogs.plain(Component.text("Married since ", NamedTextColor.GRAY)
                        .append(Component.text(MarriageRecord.formatDate(record.since()),
                                NamedTextColor.WHITE))
                        .append(Component.text(" — " + record.daysLabel(System.currentTimeMillis()),
                                NamedTextColor.LIGHT_PURPLE))),
                GuabDialogs.plain(Component.text("Couple home: ", NamedTextColor.GRAY)
                        .append(Component.text(home, NamedTextColor.AQUA))));

        List<ActionButton> actions = new ArrayList<>();
        actions.add(GuabDialogs.button(plugin,
                Component.text("Ping Partner", NamedTextColor.LIGHT_PURPLE),
                Component.text("Pink waypoint on their locator bar for ten seconds."), 200,
                service::pingPartner));
        actions.add(GuabDialogs.button(plugin,
                Component.text("Couple Home", NamedTextColor.GREEN),
                Component.text("Set or travel to your shared home."), 200,
                this::openCoupleHome));
        actions.add(GuabDialogs.button(plugin,
                Component.text("Divorce", NamedTextColor.DARK_RED),
                Component.text("Two-step confirmation. This ends the marriage."), 200,
                this::openDivorceConfirm));

        show(player, GuabDialogs.build(Component.text("Bound Wedding Ring", NamedTextColor.GOLD),
                body, actions, GuabDialogs.closeButton(), 2));
    }

    private void openCoupleHome(Player player) {
        MarriageRecord record = plugin.store().find(player.getUniqueId());
        if (record == null) {
            MarriageMessages.error(player, "You are not married.");
            return;
        }
        String home = record.home() == null ? "No home set yet." : formatHome(record.home());

        List<DialogBody> body = List.of(
                GuabDialogs.plain(Component.text("Couple home: ", NamedTextColor.GRAY)
                        .append(Component.text(home, NamedTextColor.AQUA))),
                GuabDialogs.plain("Set Here saves where you are standing.",
                        NamedTextColor.GRAY));

        List<ActionButton> actions = List.of(
                GuabDialogs.button(plugin,
                        Component.text("Set Here", NamedTextColor.GREEN),
                        Component.text("Save this spot as the couple home."), 200,
                        service::setCoupleHome),
                GuabDialogs.button(plugin,
                        Component.text("Teleport Home", NamedTextColor.AQUA),
                        Component.text("Travel to the saved couple home."), 200,
                        service::teleportHome),
                GuabDialogs.button(plugin,
                        Component.text("Back", NamedTextColor.YELLOW),
                        Component.text("Return to the ring menu."), 160,
                        this::openRingMenu));

        show(player, GuabDialogs.build(Component.text("Couple Home", NamedTextColor.GREEN),
                body, actions, GuabDialogs.closeButton(), 2));
    }

    private void openDivorceConfirm(Player player) {
        MarriageRecord record = plugin.store().find(player.getUniqueId());
        if (record == null) {
            MarriageMessages.error(player, "You are not married.");
            return;
        }
        String partnerName = record.otherName(player.getUniqueId());
        List<DialogBody> body = new ArrayList<>();
        body.add(GuabDialogs.plain(Component.text(
                "Divorce " + partnerName + "? This cannot be undone.",
                NamedTextColor.DARK_RED)));
        body.add(GuabDialogs.plain(
                "Both rings are destroyed. An offline partner's ring goes on their next login.",
                NamedTextColor.GRAY));
        addFee(body, config().divorceCostLong(), "you",
                player.getUniqueId(), "You");

        List<ActionButton> actions = List.of(
                GuabDialogs.button(plugin,
                        Component.text("Confirm Divorce", NamedTextColor.DARK_RED),
                        Component.text("End the marriage now."), 220,
                        service::divorceNow),
                GuabDialogs.button(plugin,
                        Component.text("Keep the Ring", NamedTextColor.GREEN),
                        Component.text("Go back without changing anything."), 220,
                        this::openRingMenu));

        show(player, GuabDialogs.build(Component.text("Confirm Divorce",
                NamedTextColor.DARK_RED), body, actions, GuabDialogs.closeButton(), 2));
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
            body.add(GuabDialogs.plain(fee, NamedTextColor.GOLD));
        }
        String shortfall = MarriageEconomy.affordabilityLine(
                service.points(), payerId, cost, subject);
        if (!shortfall.isBlank()) {
            body.add(GuabDialogs.plain(shortfall, NamedTextColor.RED));
        }
    }

    private static String formatHome(MarriageRecord.Home home) {
        return home.world() + " " + String.format(Locale.ROOT,
                "%.1f, %.1f, %.1f", home.x(), home.y(), home.z());
    }
}
