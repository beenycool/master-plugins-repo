package gg.guab.marriage;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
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
import java.util.function.Consumer;

/**
 * The mid-ceremony vow picker. Three short lines, one click, no commands. If the
 * player closes it their default vow is used when the scene times out.
 */
final class WeddingVowDialog {

    private WeddingVowDialog() {
    }

    static void open(GuabMarriagePlugin plugin, Player player, String partnerName,
                     List<String> vows, Consumer<String> onChoice, int timeoutSeconds) {
        if (vows == null || vows.isEmpty()) {
            return;
        }
        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(Component.text(
                "You are marrying " + partnerName + ". Pick the line you will say. "
                        + "The pub is listening.", NamedTextColor.WHITE), 300));
        for (int index = 0; index < vows.size(); index++) {
            body.add(DialogBody.plainMessage(Component.text(
                    (index + 1) + ". \"" + vows.get(index) + "\"", NamedTextColor.GRAY), 300));
        }

        List<ActionButton> actions = new ArrayList<>();
        for (int index = 0; index < vows.size(); index++) {
            String vow = vows.get(index);
            actions.add(ActionButton.builder(Component.text("Say vow " + (index + 1),
                            NamedTextColor.LIGHT_PURPLE))
                    .width(200)
                    .tooltip(Component.text(vow, NamedTextColor.GRAY))
                    .action(DialogAction.customClick(
                            (DialogResponseView response, Audience audience) -> {
                                if (audience instanceof Player clicker
                                        && clicker.getUniqueId().equals(player.getUniqueId())) {
                                    Bukkit.getScheduler().runTask(plugin, () -> onChoice.accept(vow));
                                }
                            },
                            options(timeoutSeconds)))
                    .build());
        }

        Component title = Component.text("Your vow", NamedTextColor.LIGHT_PURPLE);
        ActionButton exit = ActionButton.builder(Component.text("Say nothing", NamedTextColor.GRAY))
                .width(160)
                .tooltip(Component.text("The officiant will use the default vow if you take too long.",
                        NamedTextColor.GRAY))
                .action(DialogAction.customClick(
                        (DialogResponseView response, Audience audience) -> audience.closeDialog(),
                        options(timeoutSeconds)))
                .build();

        DialogBase base = DialogBase.builder(title)
                .externalTitle(title)
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .body(body)
                .build();

        player.showDialog(Dialog.create(factory -> factory.empty()
                .base(base)
                .type(DialogType.multiAction(actions, exit, 1))));
    }

    private static ClickCallback.Options options(int timeoutSeconds) {
        return ClickCallback.Options.builder()
                .uses(1)
                .lifetime(Duration.ofSeconds(Math.max(1, timeoutSeconds)))
                .build();
    }
}
