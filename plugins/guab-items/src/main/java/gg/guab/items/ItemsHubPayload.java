package gg.guab.items;

import net.kyori.adventure.nbt.api.BinaryTagHolder;

import java.util.regex.Pattern;

/**
 * The custom-click payload shared by the {@code pub} and {@code darts} hub
 * tiles. The key already identifies the feature, so the payload only has to
 * say what to open: {@code {action:"open"}}. Keeping the encoder and check
 * together lets the listener reject a stale or foreign payload without a
 * second parser.
 */
final class ItemsHubPayload {

    static final String OPEN = "open";

    private static final Pattern OPEN_PAYLOAD = Pattern.compile(
            "^\\{\\s*action\\s*:\\s*[\"']open[\"']\\s*}$");

    private ItemsHubPayload() {
    }

    /** The static payload baked into both tiles' dialog buttons. */
    static BinaryTagHolder open() {
        return BinaryTagHolder.binaryTagHolder("{action:\"" + OPEN + "\"}");
    }

    static boolean isOpen(BinaryTagHolder holder) {
        if (holder == null) {
            return false;
        }
        try {
            return isOpen(holder.string());
        } catch (RuntimeException exception) {
            return false;
        }
    }

    /** Exposed separately so the payload shape can be unit-tested. */
    static boolean isOpen(String raw) {
        return raw != null && OPEN_PAYLOAD.matcher(raw.trim()).matches();
    }
}
