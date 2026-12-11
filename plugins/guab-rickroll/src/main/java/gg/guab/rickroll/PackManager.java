package gg.guab.rickroll;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class PackManager implements Listener {

    private final GuabRickrollPlugin plugin;
    private final PackTracker tracker = new PackTracker();
    private final Map<UUID, Long> lastReminder = new HashMap<>();
    private UUID packId;
    private boolean warnedOnSend;

    public PackManager(GuabRickrollPlugin plugin) {
        this.plugin = plugin;
        computePackId();
    }

    public void reload() {
        tracker.clear();
        computePackId();
    }

    private void computePackId() {
        RickrollConfig config = plugin.config();
        if (config == null || config.packUrl() == null || config.packUrl().isBlank()) {
            packId = null;
            return;
        }
        // A content-derived UUID keeps the pack identity stable across restarts while still changing when the
        // pack URL or hash changes. Paper echoes this UUID back on PlayerResourcePackStatusEvent.
        String identity = "guab-rickroll|" + config.packUrl().trim() + "|" + config.sha1();
        packId = UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8));
    }

    public boolean available() {
        RickrollConfig config = plugin.config();
        return config != null && config.packUsable();
    }

    public UUID packId() {
        return packId;
    }

    public boolean maybeSend(Player player) {
        if (!available() || !plugin.config().preload()) {
            return false;
        }
        if (tracker.isReady(player.getUniqueId()) || tracker.isDenied(player.getUniqueId())) {
            return false;
        }
        return send(player);
    }

    /** Sends the rickroll pack. Returns false when the pack is disabled/blank or the API call failed. */
    public boolean send(Player player) {
        RickrollConfig config = plugin.config();
        if (!available() || packId == null) {
            return false;
        }
        byte[] hash = config.packHash();
        if (hash.length != 20) {
            // Defensive: RickrollConfig logs the SEVERE once at load, but never
            // hand Paper a null/short hash that the client cannot verify.
            return false;
        }
        try {
            // Additive delivery: setResourcePack replaces the server's guab-items pack on
            // Paper 26.x, which dropped the HUD font. addResourcePack stacks rickroll.zip
            // on top and leaves the server pack in place. The UUID still tags every
            // status event so tracker keeps ignoring guab-items.zip.
            player.addResourcePack(
                    packId,
                    config.packUrl().trim(),
                    hash,
                    "Guab wants to show you something.",
                    false);
            tracker.recordRequest(player.getUniqueId(), packId, System.currentTimeMillis());
            warnedOnSend = false;
            return true;
        } catch (Throwable throwable) {
            if (!warnedOnSend) {
                warnedOnSend = true;
                plugin.getLogger().warning("Could not send the rickroll resource pack to " + player.getName()
                        + ": " + throwable.getClass().getSimpleName()
                        + (throwable.getMessage() == null ? "" : " (" + throwable.getMessage() + ")")
                        + "; shows will use the fallback screen.");
            }
            return false;
        }
    }

    /** Clears the remembered state and sends the pack again. Used by {@code /rickroll pack}. */
    public boolean resend(Player player) {
        tracker.forget(player.getUniqueId());
        return send(player);
    }

    public boolean isReady(Player player) {
        return tracker.isReady(player.getUniqueId());
    }

    public boolean isDenied(Player player) {
        return tracker.isDenied(player.getUniqueId());
    }

    /**
     * One chat reminder after the client declines the show pack. Rate-limited per player so the decline event and
     * the show-start check cannot both produce a message. The button resends the pack without revealing the joke.
     */
    public boolean remindDeclined(Player player) {
        RickrollConfig config = plugin.config();
        if (config == null || !available()) {
            return false;
        }
        long now = System.currentTimeMillis();
        long last = lastReminder.getOrDefault(player.getUniqueId(), 0L);
        if (!PackPolicy.shouldRemind(last, now, config.remindOnDecline())) {
            return false;
        }
        lastReminder.put(player.getUniqueId(), now);
        player.sendMessage(reminderMessage());
        return true;
    }

    private Component reminderMessage() {
        Component button = Component.text(PackPolicy.REMINDER_BUTTON, NamedTextColor.AQUA)
                .clickEvent(ClickEvent.runCommand("/rickroll pack"))
                .hoverEvent(HoverEvent.showText(Component.text(PackPolicy.REMINDER_HOVER, NamedTextColor.GRAY)));
        return Component.text("[Cinema] ", NamedTextColor.RED)
                .append(Component.text(PackPolicy.REMINDER_TEXT, NamedTextColor.WHITE))
                .append(Component.space())
                .append(button);
    }

    public PackTracker.State state(Player player) {
        return tracker.state(player.getUniqueId());
    }

    public void forget(Player player) {
        tracker.forget(player.getUniqueId());
    }

    @EventHandler
    public void onStatus(PlayerResourcePackStatusEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        PackTracker.State state = switch (event.getStatus()) {
            case ACCEPTED -> PackTracker.State.ACCEPTED;
            case DOWNLOADED -> PackTracker.State.DOWNLOADED;
            case SUCCESSFULLY_LOADED -> PackTracker.State.READY;
            case DECLINED, FAILED_DOWNLOAD, FAILED_RELOAD, INVALID_URL, DISCARDED -> PackTracker.State.DENIED;
        };
        boolean wasDenied = tracker.isDenied(id);
        // Ignore statuses for guab-items.zip and any other pack the server may be serving.
        if (!tracker.recordStatus(id, event.getID(), state, System.currentTimeMillis())) {
            return;
        }
        if (state == PackTracker.State.DOWNLOADED || state == PackTracker.State.READY) {
            // DOWNLOADED means the client has the bytes and applies them immediately for server packs.
            // Do not wait for SUCCESSFULLY_LOADED, which can arrive a tick later (or after a client reload).
            plugin.shows().onPackReady(player);
        } else if (state == PackTracker.State.DENIED) {
            // During a show the Show object owns the reminder, so retries cannot produce extra chat lines. Outside a
            // show (preload) this is the only chance to nudge the player. Consecutive duplicate DENIED events are
            // ignored because the tracker is already DENIED.
            if (!wasDenied && !plugin.shows().isActive(player)) {
                remindDeclined(player);
            }
            plugin.shows().onPackDenied(player);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastReminder.remove(event.getPlayer().getUniqueId());
    }

    public String statusText(Player player) {
        PackTracker.State state = state(player);
        return state.name().toLowerCase(java.util.Locale.ROOT);
    }
}
