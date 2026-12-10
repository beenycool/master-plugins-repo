package gg.guab.core;

import net.kyori.adventure.nbt.api.BinaryTagHolder;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Encodes the small SNBT payload attached to hub buttons. The payload is static
 * data baked into the dialog, so it survives plugin reloads and never needs a
 * per-player callback map.
 *
 * <p>The shape is deliberately tiny: {@code {tile:"services",action:"open"}}.
 * Only the tile id is required; the action is optional.</p>
 */
public final class HubPayload {

    private static final Pattern TILE = Pattern.compile("[a-z0-9][a-z0-9._-]{0,47}");
    private static final Pattern ACTION = Pattern.compile("[a-z0-9][a-z0-9._-]{0,31}");

    private HubPayload() {
    }

    /** Encodes a tile id and optional action as SNBT for a custom click button. */
    public static BinaryTagHolder encode(String tile, String action) {
        String safeTile = normalize(tile);
        if (!TILE.matcher(safeTile).matches()) {
            throw new IllegalArgumentException("Invalid hub tile id: " + tile);
        }
        String safeAction = action == null || action.isBlank()
                ? null : action.trim().toLowerCase(Locale.ROOT);
        if (safeAction != null && !ACTION.matcher(safeAction).matches()) {
            throw new IllegalArgumentException("Invalid hub action: " + action);
        }
        StringBuilder snbt = new StringBuilder("{tile:\"").append(escape(safeTile)).append('"');
        if (safeAction != null) {
            snbt.append(",action:\"").append(escape(safeAction)).append('"');
        }
        return BinaryTagHolder.binaryTagHolder(snbt.append('}').toString());
    }

    /** Decodes a click payload; empty means the payload was malformed. */
    public static Optional<Data> decode(BinaryTagHolder holder) {
        if (holder == null) {
            return Optional.empty();
        }
        try {
            return decode(holder.string());
        } catch (RuntimeException exception) {
            return Optional.empty();
        }
    }

    /** Decodes raw SNBT; exposed separately so the format can be unit-tested. */
    public static Optional<Data> decode(String raw) {
        Map<String, String> fields = parseCompound(raw);
        if (fields == null) {
            return Optional.empty();
        }
        String tile = fields.get("tile");
        if (tile == null || !TILE.matcher(tile).matches()) {
            return Optional.empty();
        }
        String action = fields.get("action");
        if (action != null && !ACTION.matcher(action).matches()) {
            return Optional.empty();
        }
        return Optional.of(new Data(tile, action));
    }

    /** The static payload data carried by a hub button. */
    public record Data(String tile, String action) {
    }

    private static Map<String, String> parseCompound(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        if (text.length() < 2 || text.charAt(0) != '{'
                || text.charAt(text.length() - 1) != '}') {
            return null;
        }
        String body = text.substring(1, text.length() - 1);
        Map<String, String> fields = new LinkedHashMap<>();
        int index = 0;
        int length = body.length();
        while (true) {
            index = skipWhitespace(body, index);
            if (index >= length) {
                break;
            }
            if (body.charAt(index) == ',') {
                index++;
                continue;
            }
            ParsedKey key = parseKey(body, index);
            if (key == null) {
                return null;
            }
            index = skipWhitespace(body, key.next());
            if (index >= length || body.charAt(index) != ':') {
                return null;
            }
            index = skipWhitespace(body, index + 1);
            if (index >= length || (body.charAt(index) != '"' && body.charAt(index) != '\'')) {
                return null;
            }
            ParsedString value = parseString(body, index);
            if (value == null) {
                return null;
            }
            index = skipWhitespace(body, value.next());
            if (fields.put(key.value(), value.value()) != null) {
                return null;
            }
            if (index < length) {
                if (body.charAt(index) != ',') {
                    return null;
                }
                index++;
            }
        }
        return fields;
    }

    private static ParsedKey parseKey(String text, int index) {
        if (index >= text.length()) {
            return null;
        }
        if (text.charAt(index) == '"' || text.charAt(index) == '\'') {
            ParsedString value = parseString(text, index);
            return value == null ? null : new ParsedKey(value.value(), value.next());
        }
        int start = index;
        while (index < text.length()) {
            char character = text.charAt(index);
            if (Character.isLetterOrDigit(character) || character == '_'
                    || character == '-' || character == '.') {
                index++;
            } else {
                break;
            }
        }
        return index == start ? null : new ParsedKey(text.substring(start, index), index);
    }

    private static ParsedString parseString(String text, int index) {
        char quote = text.charAt(index);
        int cursor = index + 1;
        StringBuilder value = new StringBuilder();
        while (cursor < text.length()) {
            char character = text.charAt(cursor++);
            if (character == '\\') {
                if (cursor >= text.length()) {
                    return null;
                }
                value.append(text.charAt(cursor++));
                continue;
            }
            if (character == quote) {
                return new ParsedString(value.toString(), cursor);
            }
            value.append(character);
        }
        return null;
    }

    private static int skipWhitespace(String text, int index) {
        while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
            index++;
        }
        return index;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private record ParsedKey(String value, int next) {
    }

    private record ParsedString(String value, int next) {
    }
}
