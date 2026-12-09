package gg.guab.blocks;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Paper dialog editor for one tagged block. Chance, restore delay and cooldown
 * are exposed as number ranges; the jinx type is a single-option input. Save and
 * Delete both close the dialog and ask the inspector to redraw.
 */
final class InspectDialog {

    private static final String RANDOM = "random";

    private InspectDialog() {
    }

    static void open(GuabBlocksPlugin plugin, Player player, Block block, PrankBlock entry) {
        float chance = (float) (entry.chance() != null ? entry.chance() : plugin.config().fakeChance());
        float delay = entry.restoreDelayTicks() != null
                ? entry.restoreDelayTicks()
                : plugin.config().fakeRestoreDelayTicks();
        float cooldown = entry.cooldownSeconds() != null
                ? entry.cooldownSeconds()
                : plugin.config().perBlockCooldownSeconds();

        List<DialogInput> inputs = new ArrayList<>();
        inputs.add(DialogInput.numberRange("chance", Component.text("Open chance", NamedTextColor.GRAY),
                        0.0f, 1.0f)
                .initial(Math.clamp(chance, 0.0f, 1.0f))
                .step(0.05f)
                .width(200)
                .build());
        inputs.add(DialogInput.numberRange("delay", Component.text("Restore delay (ticks)", NamedTextColor.GRAY),
                        1.0f, 400.0f)
                .initial(Math.clamp(delay, 1.0f, 400.0f))
                .step(1.0f)
                .width(200)
                .build());
        inputs.add(DialogInput.numberRange("cooldown", Component.text("Cooldown (seconds)", NamedTextColor.GRAY),
                        0.0f, 600.0f)
                .initial(Math.clamp(cooldown, 0.0f, 600.0f))
                .step(1.0f)
                .width(200)
                .build());

        List<SingleOptionDialogInput.OptionEntry> options = new ArrayList<>();
        String current = entry.effect() == null ? RANDOM : entry.effect();
        options.add(SingleOptionDialogInput.OptionEntry.create(RANDOM,
                Component.text("Random", NamedTextColor.WHITE), RANDOM.equals(current)));
        for (JinxType type : JinxType.values()) {
            options.add(SingleOptionDialogInput.OptionEntry.create(type.id(),
                    Component.text(type.displayName(), NamedTextColor.LIGHT_PURPLE),
                    type.id().equals(current)));
        }
        inputs.add(DialogInput.singleOption("jinx", Component.text("Jinx type", NamedTextColor.GRAY),
                        options)
                .width(200)
                .labelVisible(true)
                .build());

        Component title = Component.text("Prank block", NamedTextColor.GOLD);
        Component summary = Component.text(entry.type().id().toUpperCase(java.util.Locale.ROOT) + "  "
                        + block.getWorld().getName() + " " + block.getX() + ", "
                        + block.getY() + ", " + block.getZ(), NamedTextColor.GRAY);

        ActionButton save = ActionButton.builder(Component.text("Save", NamedTextColor.GREEN))
                .width(120)
                .tooltip(Component.text("Write these values to blocks.yml"))
                .action(DialogAction.customClick((response, audience) -> {
                    if (audience instanceof Player clicker) {
                        Bukkit.getScheduler().runTask(plugin,
                                () -> save(plugin, clicker, block, response));
                    }
                }, options()))
                .build();

        ActionButton delete = ActionButton.builder(Component.text("Delete", NamedTextColor.RED))
                .width(120)
                .tooltip(Component.text("Untag this block and restore it if it is open"))
                .action(DialogAction.customClick((response, audience) -> {
                    if (audience instanceof Player clicker) {
                        Bukkit.getScheduler().runTask(plugin, () -> delete(plugin, clicker, block));
                    }
                }, options()))
                .build();

        ActionButton close = ActionButton.builder(Component.text("Cancel", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick(
                        (response, audience) -> audience.closeDialog(), options()))
                .build();

        DialogBase base = DialogBase.builder(title)
                .externalTitle(title)
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .body(List.of(DialogBody.plainMessage(summary, 200)))
                .inputs(inputs)
                .build();

        player.showDialog(Dialog.create(factory -> factory.empty()
                .base(base)
                .type(DialogType.multiAction(List.of(delete, save), close, 2))));
    }

    private static void save(GuabBlocksPlugin plugin, Player player, Block block,
                             DialogResponseView response) {
        PrankBlock current = plugin.blocks().get(block);
        if (current == null) {
            Messages.error(player, "That block is no longer tagged.");
            plugin.inspect().refresh(player);
            return;
        }

        Float chance = response.getFloat("chance");
        Float delay = response.getFloat("delay");
        Float cooldown = response.getFloat("cooldown");
        String jinx = response.getText("jinx");

        Double newChance = chance == null
                ? current.chance()
                : Math.clamp(chance.doubleValue(), 0.0, 1.0);
        Integer newDelay = delay == null || !Float.isFinite(delay)
                ? current.restoreDelayTicks()
                : Math.clamp(Math.round(delay), 1, Integer.MAX_VALUE);
        Integer newCooldown = cooldown == null || !Float.isFinite(cooldown)
                ? current.cooldownSeconds()
                : Math.clamp(Math.round(cooldown), 0, Integer.MAX_VALUE);
        String newEffect = jinx == null || jinx.isBlank() || RANDOM.equals(jinx)
                ? null
                : (JinxType.parse(jinx) == null ? current.effect() : jinx);

        PrankBlock updated = new PrankBlock(current.world(), current.x(), current.y(), current.z(),
                current.type(), newChance, newDelay, newCooldown, newEffect,
                current.durationSeconds(), current.amplifier(), current.breakSound());
        plugin.blocks().put(updated);
        plugin.inspect().refresh(player);
        Messages.info(player, "Saved " + current.type().id() + " block.");
    }

    private static void delete(GuabBlocksPlugin plugin, Player player, Block block) {
        plugin.pranks().restoreAt(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
        PrankBlock removed = plugin.blocks().remove(block);
        plugin.inspect().refresh(player);
        if (removed == null) {
            Messages.error(player, "That block is no longer tagged.");
            return;
        }
        Messages.info(player, "Deleted " + removed.type().id() + " block.");
    }

    private static ClickCallback.Options options() {
        return ClickCallback.Options.builder()
                .uses(1)
                .lifetime(Duration.ofMinutes(10))
                .build();
    }
}
