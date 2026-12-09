package gg.guab.gambling;

import gg.guab.core.HudContextService;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * A compact casino HUD section. While a hand is live it shows only the table
 * status — hand total and stake — and nothing at all otherwise, so the sidebar
 * never nags about balances or commands.
 */
public final class CasinoHudContext implements HudContextService {

    private final GuabGamblingPlugin plugin;

    public CasinoHudContext(GuabGamblingPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public int priority() {
        return 10;
    }

    @Override
    public String area(Player player) {
        if (player.getWorld().getName().equals(plugin.config().worldName())) {
            return "Casino";
        }
        return null;
    }

    @Override
    public List<String> lines(Player player) {
        if (!player.getWorld().getName().equals(plugin.config().worldName())) {
            return List.of();
        }
        Blackjack blackjack = plugin.blackjack();
        if (blackjack == null) {
            return List.of();
        }
        return linesFor(blackjack.view(player));
    }

    /**
     * The sidebar section for a hand snapshot. Only the live hand is shown —
     * no balance, no commands and no last result — and a settled hand (a
     * {@code null} view) clears the section completely so nothing stale
     * remains after the payout.
     */
    static List<String> linesFor(Blackjack.View view) {
        if (view == null) {
            return List.of();
        }
        String hand = "&7Hand: &f" + view.playerTotal() + " &8· &7Bet &6" + view.bet();
        if (view.revealing()) {
            return List.of("&8Blackjack", hand, "&7Dealer is revealing…");
        }
        boolean hidden = view.dealer().stream().anyMatch(Blackjack.CardView::hidden);
        return List.of(
                "&8Blackjack",
                hand,
                "&7Dealer: &f" + view.dealerTotal() + (hidden ? " &8+ &7?" : ""));
    }
}
