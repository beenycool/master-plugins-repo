package gg.guab.items;

import gg.guab.core.ProfileService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * The Pub record on the core Profile page: pints, current units and the drunk
 * tier. Read-only; buying happens through SShop.
 */
public final class ItemsProfile implements ProfileService.Contributor {

    static final int PUB_ORDER = 20;
    static final String PUB_TITLE = "Pub";

    private final GuabItemsPlugin plugin;

    public ItemsProfile(GuabItemsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public ProfileService.Section section(Player player) {
        if (player == null) {
            return null;
        }
        PubManager pub = plugin.pub();
        if (pub == null) {
            return null;
        }
        double units = pub.drunkUnits(player.getUniqueId());
        return pubSection(pub.pints(player.getUniqueId()), units, pub.tierLabel(units));
    }

    static ProfileService.Section pubSection(int pints, double units, String tier) {
        return new ProfileService.Section(PUB_ORDER, Component.text(PUB_TITLE),
                List.of(Component.text(pubLine(pints, units, tier), NamedTextColor.WHITE)));
    }

    static String pubLine(int pints, double units, String tier) {
        String label = tier == null || tier.isBlank() ? BeerStatusRules.SOBER : tier.trim();
        return PubText.pints(pints) + " · " + PubText.units(units) + " · " + label;
    }
}
