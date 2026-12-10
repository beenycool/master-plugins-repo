package gg.guab.minigames;

import net.kyori.adventure.nbt.api.BinaryTagHolder;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The custom-click payload sent by the {@code creeper} hub tile. The key
 * already identifies the feature, so the payload only has to say which way the
 * player wants to move: {@code {action:"join"}} or {@code {action:"leave"}}.
 *
 * <p>The hub button payload is static, so the listener also checks the live pit
 * state when the click arrives; a stale {@code join} then leaves instead of
 * trying to join twice.</p>
 */
final class CreeperHubPayload {

    static final String JOIN = "join";
    static final String LEAVE = "leave";

    private static final Pattern ACTION_PAYLOAD = Pattern.compile(
            "^\\{\\s*action\\s*:\\s*[\"'](join|leave)[\"']\\s*}$");

    private CreeperHubPayload() {
    }

    /** The static payload baked into the tile's dialog button. */
    static BinaryTagHolder join() {
        return BinaryTagHolder.binaryTagHolder("{action:\"" + JOIN + "\"}");
    }

    static BinaryTagHolder leave() {
        return BinaryTagHolder.binaryTagHolder("{action:\"" + LEAVE + "\"}");
    }

    /** {@code join}, {@code leave}, or {@code null} for a foreign payload. */
    static String action(BinaryTagHolder holder) {
        if (holder == null) {
            return null;
        }
        try {
            return action(holder.string());
        } catch (RuntimeException exception) {
            return null;
        }
    }

    /** Exposed separately so the payload shape can be unit-tested. */
    static String action(String raw) {
        if (raw == null) {
            return null;
        }
        Matcher matcher = ACTION_PAYLOAD.matcher(raw.trim());
        return matcher.matches() ? matcher.group(1) : null;
    }
}
