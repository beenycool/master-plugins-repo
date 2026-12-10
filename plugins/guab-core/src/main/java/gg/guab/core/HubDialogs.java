package gg.guab.core;

import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.time.Duration;
import java.util.List;

/** Small shared pieces for the core hub dialogs. */
final class HubDialogs {

    private HubDialogs() {
    }

    static ClickCallback.Options options() {
        return ClickCallback.Options.builder()
                .uses(1)
                .lifetime(Duration.ofMinutes(10))
                .build();
    }

    static ActionButton closeButton() {
        return closeButton("Close");
    }

    static ActionButton closeButton(String label) {
        return ActionButton.builder(Component.text(label, NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick(
                        (response, audience) -> audience.closeDialog(), options()))
                .build();
    }

    static DialogBody plain(Component text) {
        return DialogBody.plainMessage(text, 300);
    }

    static DialogBody item(ItemStack icon) {
        return item(icon, null);
    }

    static DialogBody item(ItemStack icon, Component description) {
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

    static ItemStack named(Material material, String name) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(name, NamedTextColor.WHITE)
                    .decoration(TextDecoration.ITALIC, false));
            stack.setItemMeta(meta);
        }
        return stack;
    }

    static Component join(List<Component> parts) {
        Component result = Component.empty();
        for (int index = 0; index < parts.size(); index++) {
            if (index > 0) {
                result = result.append(Component.text("  ·  ", NamedTextColor.DARK_GRAY));
            }
            result = result.append(parts.get(index));
        }
        return result;
    }
}
