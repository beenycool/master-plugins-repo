package gg.guab.core;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * One button in the Guab hub. Tiles are immutable records, so a plugin can
 * safely re-register the same ids after a reload.
 *
 * <p>Icons, labels, tooltips and visibility are resolved live for the player who
 * opens the hub. Icons may return {@code null}, in which case the dialog uses a
 * neutral paper icon.</p>
 */
public record HubTile(
        String id,
        int order,
        Function<Player, ItemStack> icon,
        Function<Player, Component> label,
        Function<Player, Component> tooltip,
        Predicate<Player> visible,
        Function<Player, Component> status,
        HubAction action) {

    private static final Pattern VALID_ID = Pattern.compile("[a-z0-9][a-z0-9._-]{0,47}");

    public HubTile {
        String normalized = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
        if (!VALID_ID.matcher(normalized).matches()) {
            throw new IllegalArgumentException("Invalid hub tile id: " + id);
        }
        id = normalized;
        icon = icon == null ? player -> null : icon;
        label = label == null
                ? player -> Component.text(normalized) : label;
        tooltip = tooltip == null ? player -> Component.empty() : tooltip;
        visible = visible == null ? player -> true : visible;
        status = status == null ? player -> null : status;
        action = Objects.requireNonNull(action, "action");
    }

    public static Builder builder(String id) {
        return new Builder(id);
    }

    public ItemStack icon(Player player) {
        return icon.apply(player);
    }

    public Component label(Player player) {
        return label.apply(player);
    }

    public Component tooltip(Player player) {
        return tooltip.apply(player);
    }

    public boolean visible(Player player) {
        return visible.test(player);
    }

    public Component status(Player player) {
        return status.apply(player);
    }

    /** Fluent construction for feature plugins and the core tiles. */
    public static final class Builder {

        private final String id;
        private int order;
        private Function<Player, ItemStack> icon;
        private Function<Player, Component> label;
        private Function<Player, Component> tooltip;
        private Predicate<Player> visible;
        private Function<Player, Component> status;
        private HubAction action;

        private Builder(String id) {
            this.id = id;
        }

        /** Lower values render first; ties are sorted by id. */
        public Builder order(int order) {
            this.order = order;
            return this;
        }

        /** A fixed icon; every player gets a defensive copy. */
        public Builder icon(ItemStack icon) {
            ItemStack template = icon == null ? null : icon.clone();
            this.icon = player -> template == null ? null : template.clone();
            return this;
        }

        public Builder icon(Function<Player, ItemStack> icon) {
            this.icon = icon;
            return this;
        }

        public Builder label(Component label) {
            this.label = player -> label;
            return this;
        }

        public Builder label(String label) {
            this.label = player -> Component.text(label);
            return this;
        }

        public Builder label(Function<Player, Component> label) {
            this.label = label;
            return this;
        }

        public Builder tooltip(Component tooltip) {
            this.tooltip = player -> tooltip;
            return this;
        }

        public Builder tooltip(String tooltip) {
            this.tooltip = player -> Component.text(tooltip);
            return this;
        }

        public Builder tooltip(Function<Player, Component> tooltip) {
            this.tooltip = tooltip;
            return this;
        }

        public Builder visible(Predicate<Player> visible) {
            this.visible = visible;
            return this;
        }

        public Builder visible(boolean visible) {
            this.visible = player -> visible;
            return this;
        }

        /** Optional one-line live state, e.g. the player's pit or casino status. */
        public Builder status(Function<Player, Component> status) {
            this.status = status;
            return this;
        }

        /** Handles the tile inside GuabCore. */
        public Builder core(Consumer<Player> handler) {
            this.action = HubAction.core(handler);
            return this;
        }

        /** Routes the tile through a feature plugin's own custom-click key. */
        public Builder action(HubAction action) {
            this.action = action;
            return this;
        }

        public HubTile build() {
            return new HubTile(id, order, icon, label, tooltip, visible, status, action);
        }
    }
}
