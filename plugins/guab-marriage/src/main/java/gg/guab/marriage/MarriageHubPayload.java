package gg.guab.marriage;

import net.kyori.adventure.nbt.api.BinaryTagHolder;

import java.util.regex.Pattern;

/**
 * The custom-click payload sent by the {@code marriage} hub tile.
 *
 * <p>The key already identifies the feature, so the payload only has to say
 * which page to open: {@code {action:"status"}}. Keeping the encoder and the
 * check together lets the listener reject a stale or foreign payload without a
 * second parser.</p>
 */
final class MarriageHubPayload {

    static final String STATUS = "status";

    private static final Pattern STATUS_PAYLOAD = Pattern.compile(
            "^\\{\\s*action\\s*:\\s*[\"']status[\"']\\s*}$");

    private MarriageHubPayload() {
    }

    /** The static payload baked into the tile's dialog button. */
    static BinaryTagHolder status() {
        return BinaryTagHolder.binaryTagHolder("{action:\"" + STATUS + "\"}");
    }

    static boolean isStatus(BinaryTagHolder holder) {
        if (holder == null) {
            return false;
        }
        try {
            return isStatus(holder.string());
        } catch (RuntimeException exception) {
            return false;
        }
    }

    /** Exposed separately so the payload shape can be unit-tested. */
    static boolean isStatus(String raw) {
        return raw != null && STATUS_PAYLOAD.matcher(raw.trim()).matches();
    }
}
