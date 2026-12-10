package gg.guab.core;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

import java.time.Duration;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * The one dialog style for the whole suite.
 *
 * <p>Every player-facing screen uses the same builder, button widths, close
 * behaviour and one-tick main-thread dispatch. Feature plugins depend on
 * GuabCore, so they can use this class directly instead of carrying their own
 * copy of the dialog boilerplate.</p>
 */
public final class GuabDialogs {

    private static final int BODY_WIDTH = 300;

    private GuabDialogs() {
    }

    public static ClickCallback.Options options() {
        return ClickCallback.Options.builder()
                .uses(1)
                .lifetime(Duration.ofMinutes(10))
                .build();
    }

    public static Dialog build(Component title, List<DialogBody> body,
                               List<ActionButton> actions, Component exitLabel, int columns) {
        return build(title, body, List.of(), actions, closeButton(exitLabel), columns);
    }

    public static Dialog build(Component title, List<DialogBody> body,
                               List<ActionButton> actions, ActionButton exit, int columns) {
        return build(title, body, List.of(), actions, exit, columns);
    }

    public static Dialog build(Component title, List<DialogBody> body, List<DialogInput> inputs,
                               List<ActionButton> actions, Component exitLabel, int columns) {
        return build(title, body, inputs, actions, closeButton(exitLabel), columns);
    }

    public static Dialog build(Component title, List<DialogBody> body, List<DialogInput> inputs,
                               List<ActionButton> actions, ActionButton exit, int columns) {
        DialogBase base = DialogBase.builder(title)
                .externalTitle(title)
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

    /** A read-only page with one close button. */
    public static Dialog notice(Component title, List<DialogBody> body, ActionButton button) {
        DialogBase base = DialogBase.builder(title)
                .externalTitle(title)
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .body(body)
                .build();
        return Dialog.create(factory -> factory.empty()
                .base(base)
                .type(DialogType.notice(button)));
    }

    /** A button whose click runs on the main thread. */
    public static ActionButton button(Plugin plugin, Component label, Component tooltip,
                                      int width, Consumer<Player> action) {
        return button(plugin, label, tooltip, width,
                (player, response) -> action.accept(player));
    }

    /**
     * A button that can read its dialog input. The response is consumed on the
     * main thread one tick after the click, after the player is re-checked.
     */
    public static ActionButton button(Plugin plugin, Component label, Component tooltip,
                                      int width, BiConsumer<Player, DialogResponseView> action) {
        var builder = ActionButton.builder(label).width(width);
        if (tooltip != null && !tooltip.equals(Component.empty())) {
            builder.tooltip(tooltip);
        }
        return builder.action(DialogAction.customClick(
                        (response, audience) -> {
                            if (!(audience instanceof Player player)) {
                                return;
                            }
                            Runnable task = () -> {
                                if (player.isOnline()
                                        && (plugin == null || plugin.isEnabled())) {
                                    action.accept(player, response);
                                }
                            };
                            // Always let the current dialog close before the next
                            // screen opens; afterAction(CLOSE) runs after this
                            // callback and would otherwise close the new dialog.
                            if (plugin == null) {
                                task.run();
                            } else if (plugin.isEnabled()) {
                                plugin.getServer().getScheduler().runTask(plugin, task);
                            }
                        },
                        options()))
                .build();
    }

    public static ActionButton closeButton() {
        return closeButton("Close");
    }

    public static ActionButton closeButton(String label) {
        return closeButton(Component.text(label == null ? "Close" : label, NamedTextColor.GRAY));
    }

    public static ActionButton closeButton(Component label) {
        return ActionButton.builder(label == null
                        ? Component.text("Close", NamedTextColor.GRAY) : label)
                .width(120)
                .action(DialogAction.customClick(
                        (response, audience) -> audience.closeDialog(), options()))
                .build();
    }

    public static ActionButton backButton(Plugin plugin, Component label, Consumer<Player> action) {
        return button(plugin, label, Component.text("Go back one screen.", NamedTextColor.GRAY),
                150, action);
    }

    public static DialogBody plain(Component text) {
        return DialogBody.plainMessage(text == null ? Component.empty() : text, BODY_WIDTH);
    }

    public static DialogBody plain(String text, NamedTextColor colour) {
        return plain(Component.text(text == null ? "" : text, colour));
    }

    public static DialogBody item(ItemStack icon) {
        return item(icon, null);
    }

    public static DialogBody item(ItemStack icon, Component description) {
        ItemStack safeIcon = icon == null || icon.getType().isAir()
                ? new ItemStack(Material.PAPER) : icon;
        var builder = DialogBody.item(safeIcon)
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20);
        if (description != null && !description.equals(Component.empty())) {
            builder.description(DialogBody.plainMessage(description, 220));
        }
        return builder.build();
    }

    public static ItemStack named(Material material, String name) {
        ItemStack stack = new ItemStack(material == null ? Material.PAPER : material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(name == null ? "" : name, NamedTextColor.WHITE)
                    .decoration(TextDecoration.ITALIC, false));
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public static ItemStack modelled(Material fallback, String modelId, String name,
                                     NamedTextColor colour) {
        ItemStack stack = new ItemStack(fallback == null ? Material.PAPER : fallback);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(name == null ? "" : name, colour)
                    .decoration(TextDecoration.ITALIC, false));
            NamespacedKey model = NamespacedKey.fromString(modelId);
            if (model != null) {
                meta.setItemModel(model);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public static Component join(List<Component> parts) {
        Component result = Component.empty();
        if (parts == null) {
            return result;
        }
        for (int index = 0; index < parts.size(); index++) {
            if (index > 0) {
                result = result.append(Component.text("  ·  ", NamedTextColor.DARK_GRAY));
            }
            result = result.append(parts.get(index));
        }
        return result;
    }

    /** A one-line section heading for the Profile page. */
    public static Component heading(String text) {
        return heading(Component.text(text == null ? "" : text, NamedTextColor.GOLD));
    }

    public static Component heading(Component text) {
        return (text == null ? Component.empty() : text)
                .decoration(TextDecoration.BOLD, true);
    }
}
